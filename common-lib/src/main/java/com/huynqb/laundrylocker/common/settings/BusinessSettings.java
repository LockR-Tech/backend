package com.huynqb.laundrylocker.common.settings;

import com.huynqb.laundrylocker.common.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/// Quy tắc nghiệp vụ admin chỉnh được (ADR-0005).
///
/// Thứ tự ưu tiên khi đọc: giá trị admin lưu trong DB → property/biến môi trường cùng tên key
/// → mặc định trong catalog. Giá trị DB được cache và làm mới sau mỗi lần ghi hoặc sau 30 giây,
/// nên đọc trên luồng nghiệp vụ không chạm DB. DB lỗi ⇒ dùng cache cũ/mặc định, không làm hỏng nghiệp vụ.
@Slf4j
@Component
@ConditionalOnProperty(name = "app.settings.scope")
public class BusinessSettings {

    static final Duration CACHE_TTL = Duration.ofSeconds(30);
    private static final int MAX_STRING_LENGTH = 2000;

    private final String scope;
    private final List<SettingsCatalog> catalogs;
    private final Map<String, SettingDefinition> definitions;
    private final SettingsStore store;
    private final Environment environment;
    private final Clock clock;

    private volatile Map<String, SettingsStore.StoredSetting> cache = Map.of();
    private volatile Instant loadedAt = Instant.EPOCH;
    /// Giá trị đã báo log "bỏ phần tử không hỗ trợ" — mỗi giá trị chỉ báo một lần, không lặp mỗi lần đọc.
    private final Set<String> reportedDroppedItems = ConcurrentHashMap.newKeySet();

    @Autowired
    public BusinessSettings(
            @Value("${app.settings.scope}") String scope,
            List<SettingsCatalog> catalogs,
            SettingsStore store,
            Environment environment) {
        this(scope, catalogs, store, environment, Clock.systemUTC());
    }

    BusinessSettings(
            String scope, List<SettingsCatalog> catalogs, SettingsStore store, Environment environment, Clock clock) {
        this.scope = scope;
        this.catalogs = List.copyOf(catalogs);
        this.store = store;
        this.environment = environment;
        this.clock = clock;
        Map<String, SettingDefinition> byKey = new LinkedHashMap<>();
        for (SettingsCatalog catalog : catalogs) {
            for (SettingDefinition definition : catalog.definitions()) {
                if (byKey.put(definition.key(), definition) != null) {
                    throw new IllegalStateException("Duplicate business setting key: " + definition.key());
                }
                // Mặc định sai kiểu là lỗi lập trình — phát hiện ngay khi khởi động.
                normalize(definition, definition.defaultValue());
            }
        }
        this.definitions = Collections.unmodifiableMap(byKey);
    }

    /// Bản dùng cho unit test: store trong bộ nhớ, không đọc biến môi trường; `overrides` như admin đã sửa.
    public static BusinessSettings inMemory(String scope, SettingsCatalog catalog, Map<String, ?> overrides) {
        BusinessSettings settings = new BusinessSettings(
                scope, List.of(catalog), new InMemorySettingsStore(),
                new org.springframework.core.env.AbstractEnvironment() { }, Clock.systemUTC());
        if (overrides != null && !overrides.isEmpty()) {
            settings.update(overrides, null);
        }
        return settings;
    }

    public String scope() {
        return scope;
    }

    // ---- Đọc trên luồng nghiệp vụ ----

    public int getInt(String key) {
        return Integer.parseInt(resolve(key, SettingType.INTEGER));
    }

    public long getLong(String key) {
        return Long.parseLong(resolve(key, SettingType.INTEGER));
    }

    public BigDecimal getDecimal(String key) {
        return new BigDecimal(resolve(key, SettingType.DECIMAL));
    }

    public boolean getBoolean(String key) {
        return Boolean.parseBoolean(resolve(key, SettingType.BOOLEAN));
    }

    public String getString(String key) {
        return resolve(key, SettingType.STRING);
    }

    public List<Integer> getIntList(String key) {
        String raw = resolve(key, SettingType.INTEGER_LIST);
        return Arrays.stream(raw.split(",")).map(String::trim).map(Integer::valueOf).toList();
    }

    // ---- Admin ----

    public List<SettingView> list() {
        Map<String, SettingsStore.StoredSetting> stored = current();
        List<SettingView> views = new ArrayList<>(definitions.size());
        for (SettingDefinition definition : definitions.values()) {
            SettingsStore.StoredSetting override = stored.get(definition.key());
            String effective = effectiveValue(definition, override);
            boolean overridden = override != null && effective.equals(readStored(definition, override.value()));
            views.add(new SettingView(
                    scope,
                    definition.key(),
                    definition.group(),
                    definition.label(),
                    definition.description(),
                    definition.type(),
                    effective,
                    defaultValue(definition),
                    overridden,
                    definition.min(),
                    definition.max(),
                    definition.unit(),
                    definition.allowedValues(),
                    definition.allowedItems(),
                    definition.publicValue(),
                    overridden ? override.updatedByUserId() : null,
                    overridden ? override.updatedAt() : null));
        }
        return views;
    }

    /// Kiểm tra toàn bộ trước rồi mới ghi — một giá trị sai thì không ghi giá trị nào.
    public List<SettingView> update(Map<String, ?> values, Long actorUserId) {
        if (values == null || values.isEmpty()) {
            throw new BusinessException("SETTINGS_EMPTY", "Chưa có quy tắc nào được thay đổi");
        }
        Map<String, String> normalized = new LinkedHashMap<>();
        for (Map.Entry<String, ?> entry : values.entrySet()) {
            SettingDefinition definition = require(entry.getKey());
            normalized.put(definition.key(), normalize(definition, toRaw(entry.getValue())));
        }
        Map<String, SettingsStore.StoredSetting> before = loadFresh();
        Map<String, String> linked = new LinkedHashMap<>();
        normalized.forEach((key, value) -> {
            if (!value.equals(effectiveValue(definitions.get(key), before.get(key)))) {
                linked.putAll(linkedChanges(key, value));
            }
        });
        normalized.forEach((key, value) -> {
            SettingDefinition definition = definitions.get(key);
            String oldValue = effectiveValue(definition, before.get(key));
            if (before.containsKey(key) && value.equals(before.get(key).value())) {
                return;
            }
            store.upsert(key, value, actorUserId);
            store.audit(key, oldValue, value, actorUserId);
        });
        // Giá trị admin gửi trong cùng lần lưu được ưu tiên hơn giá trị đổi theo.
        normalized.keySet().forEach(linked::remove);
        writeLinked(linked, before, actorUserId);
        refresh();
        return list();
    }

    /// Xoá giá trị admin ⇒ quay về property/mặc định.
    public List<SettingView> reset(String key, Long actorUserId) {
        SettingDefinition definition = require(key);
        Map<String, SettingsStore.StoredSetting> before = loadFresh();
        if (before.containsKey(key)) {
            store.delete(key);
            store.audit(key, before.get(key).value(), null, actorUserId);
            String restored = effectiveValue(definition, null);
            if (!restored.equals(effectiveValue(definition, before.get(key)))) {
                Map<String, String> linked = new LinkedHashMap<>(linkedChanges(key, restored));
                linked.remove(key);
                writeLinked(linked, before, actorUserId);
            }
        }
        refresh();
        return list().stream().filter(view -> view.key().equals(definition.key())).toList();
    }

    /// Quy tắc đổi theo khi `key` vừa đổi sang `value` ([SettingsCatalog#linkedChanges]), đã kiểm kiểu + giới hạn.
    private Map<String, String> linkedChanges(String key, String value) {
        Map<String, String> linked = new LinkedHashMap<>();
        for (SettingsCatalog catalog : catalogs) {
            catalog.linkedChanges(key, value).forEach((linkedKey, linkedValue) ->
                    linked.put(linkedKey, normalize(require(linkedKey), linkedValue)));
        }
        return linked;
    }

    /// Ghi các quy tắc đổi theo; quy tắc đang có đúng giá trị đó rồi thì bỏ qua (không thêm nhật ký thừa).
    private void writeLinked(Map<String, String> linked, Map<String, SettingsStore.StoredSetting> before, Long actorUserId) {
        linked.forEach((key, value) -> {
            String oldValue = effectiveValue(definitions.get(key), before.get(key));
            if (value.equals(oldValue)) {
                return;
            }
            store.upsert(key, value, actorUserId);
            store.audit(key, oldValue, value, actorUserId);
        });
    }

    public List<SettingAuditView> audits(String key, int limit) {
        if (key != null) {
            require(key);
        }
        return store.audits(key, Math.max(1, Math.min(limit, 500)));
    }

    /// Giá trị đã ép kiểu của các quy tắc công khai (giá, giới hạn hiển thị cho khách).
    public Map<String, Object> publicValues() {
        Map<String, Object> result = new LinkedHashMap<>();
        for (SettingDefinition definition : definitions.values()) {
            if (!definition.publicValue()) {
                continue;
            }
            String key = definition.key();
            result.put(key, switch (definition.type()) {
                case INTEGER -> getLong(key);
                case DECIMAL -> getDecimal(key);
                case BOOLEAN -> getBoolean(key);
                case STRING -> getString(key);
                case INTEGER_LIST -> getIntList(key);
            });
        }
        return result;
    }

    // ---- Nội bộ ----

    private String resolve(String key, SettingType expected) {
        SettingDefinition definition = require(key);
        if (definition.type() != expected) {
            throw new IllegalStateException("Setting " + key + " is " + definition.type() + ", not " + expected);
        }
        return effectiveValue(definition, current().get(key));
    }

    private String effectiveValue(SettingDefinition definition, SettingsStore.StoredSetting override) {
        if (override != null) {
            String value = readStored(definition, override.value());
            if (value != null) {
                return value;
            }
            log.warn("Ignoring invalid stored value for setting {}: {}", definition.key(), override.value());
        }
        return defaultValue(definition);
    }

    private String defaultValue(SettingDefinition definition) {
        String fromEnvironment = environment.getProperty(definition.key());
        if (fromEnvironment != null) {
            String value = readStored(definition, fromEnvironment);
            if (value != null) {
                return value;
            }
            log.warn("Ignoring invalid property value for setting {}: {}", definition.key(), fromEnvironment);
        }
        return normalize(definition, definition.defaultValue());
    }

    private Map<String, SettingsStore.StoredSetting> current() {
        if (Duration.between(loadedAt, clock.instant()).compareTo(CACHE_TTL) >= 0) {
            refresh();
        }
        return cache;
    }

    private synchronized void refresh() {
        try {
            cache = Map.copyOf(store.loadAll());
        } catch (RuntimeException ex) {
            log.warn("Could not load business settings for {}, keeping previous values: {}", scope, ex.getMessage());
        }
        loadedAt = clock.instant();
    }

    private Map<String, SettingsStore.StoredSetting> loadFresh() {
        return store.loadAll();
    }

    private SettingDefinition require(String key) {
        SettingDefinition definition = key == null ? null : definitions.get(key);
        if (definition == null) {
            throw new BusinessException(
                    "SETTING_UNKNOWN", "Không có quy tắc " + key + " trong nhóm " + scope, HttpStatus.NOT_FOUND);
        }
        return definition;
    }

    private static String toRaw(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Iterable<?> iterable) {
            List<String> parts = new ArrayList<>();
            iterable.forEach(item -> parts.add(String.valueOf(item)));
            return String.join(",", parts);
        }
        return String.valueOf(value);
    }

    /// Đọc giá trị đã lưu (DB/biến môi trường): sai ⇒ null để dùng mặc định. Riêng danh sách có
    /// `allowedItems`: chỉ bỏ các phần tử nay không còn hỗ trợ, giữ phần còn lại; bỏ hết ⇒ null.
    private String readStored(SettingDefinition definition, String raw) {
        if (!isItemList(definition) || raw == null || raw.length() > MAX_STRING_LENGTH) {
            return safeNormalize(definition, raw);
        }
        List<String> items = new ArrayList<>();
        List<String> dropped = new ArrayList<>();
        for (String token : splitItems(raw)) {
            String item = matchItem(definition, token);
            if (item == null) {
                dropped.add(token);
            } else if (!items.contains(item)) {
                items.add(item);
            }
        }
        if (!dropped.isEmpty() && reportedDroppedItems.add(definition.key() + "=" + raw)) {
            log.warn("Ignoring unsupported items {} in setting {} (allowed: {})",
                    dropped, definition.key(), definition.allowedItems());
        }
        if (items.isEmpty() && !dropped.isEmpty()) {
            return null;
        }
        return String.join(",", items);
    }

    private static boolean isItemList(SettingDefinition definition) {
        return definition.type() == SettingType.STRING && !definition.allowedItems().isEmpty();
    }

    private static List<String> splitItems(String raw) {
        return Arrays.stream(raw.split(",")).map(String::trim).filter(part -> !part.isEmpty()).toList();
    }

    /// Phần tử khớp không phân biệt hoa thường, trả đúng cách viết trong `allowedItems`; không khớp ⇒ null.
    private static String matchItem(SettingDefinition definition, String token) {
        return definition.allowedItems().stream().filter(item -> item.equalsIgnoreCase(token)).findFirst().orElse(null);
    }

    private static String safeNormalize(SettingDefinition definition, String raw) {
        try {
            return normalize(definition, raw);
        } catch (BusinessException ex) {
            return null;
        }
    }

    /// Kiểm tra kiểu + giới hạn và trả dạng chuẩn để lưu; sai ⇒ `400 SETTING_INVALID`.
    static String normalize(SettingDefinition definition, String raw) {
        String value = raw == null ? null : raw.trim();
        if (value == null || value.isEmpty()) {
            // Chuỗi tự do được phép rỗng (ví dụ danh sách user id rỗng = cho tất cả).
            if (definition.type() == SettingType.STRING && definition.allowedValues().isEmpty()) {
                return "";
            }
            throw invalid("«%s» không được để trống".formatted(definition.label()));
        }
        return switch (definition.type()) {
            case INTEGER -> String.valueOf(checkRange(definition, parseLong(definition, value)));
            case DECIMAL -> {
                BigDecimal decimal;
                try {
                    decimal = new BigDecimal(value);
                } catch (NumberFormatException ex) {
                    throw invalid("«%s» phải là số".formatted(definition.label()));
                }
                if (definition.min() != null && decimal.compareTo(new BigDecimal(definition.min())) < 0) {
                    throw invalid("«%s» phải ≥ %s".formatted(definition.label(), definition.min()));
                }
                if (definition.max() != null && decimal.compareTo(new BigDecimal(definition.max())) > 0) {
                    throw invalid("«%s» phải ≤ %s".formatted(definition.label(), definition.max()));
                }
                yield decimal.stripTrailingZeros().toPlainString();
            }
            case BOOLEAN -> {
                String lower = value.toLowerCase(Locale.ROOT);
                if (!lower.equals("true") && !lower.equals("false")) {
                    throw invalid("«%s» chỉ nhận bật hoặc tắt".formatted(definition.label()));
                }
                yield lower;
            }
            case STRING -> {
                if (value.length() > MAX_STRING_LENGTH) {
                    throw invalid("«%s» quá dài".formatted(definition.label()));
                }
                if (!definition.allowedValues().isEmpty() && !definition.allowedValues().contains(value)) {
                    throw invalid("«%s» chỉ nhận: %s".formatted(
                            definition.label(), String.join(", ", definition.allowedValues())));
                }
                if (isItemList(definition)) {
                    Set<String> items = new LinkedHashSet<>();
                    for (String token : splitItems(value)) {
                        String item = matchItem(definition, token);
                        if (item == null) {
                            throw invalid("«%s» có giá trị không được hỗ trợ: %s (chỉ nhận: %s)".formatted(
                                    definition.label(), token, String.join(", ", definition.allowedItems())));
                        }
                        items.add(item);
                    }
                    yield String.join(",", items);
                }
                yield value;
            }
            case INTEGER_LIST -> {
                List<Long> items = Arrays.stream(value.split(","))
                        .map(String::trim)
                        .filter(part -> !part.isEmpty())
                        .map(part -> checkRange(definition, parseLong(definition, part)))
                        .toList();
                if (items.isEmpty()) {
                    throw invalid("«%s» cần ít nhất một số".formatted(definition.label()));
                }
                yield items.stream().map(String::valueOf).collect(Collectors.joining(","));
            }
        };
    }

    private static long parseLong(SettingDefinition definition, String value) {
        try {
            long parsed = Long.parseLong(value);
            if (parsed > Integer.MAX_VALUE || parsed < Integer.MIN_VALUE) {
                throw invalid("«%s» vượt giới hạn cho phép".formatted(definition.label()));
            }
            return parsed;
        } catch (NumberFormatException ex) {
            throw invalid("«%s» phải là số nguyên".formatted(definition.label()));
        }
    }

    private static long checkRange(SettingDefinition definition, long value) {
        if (definition.min() != null && value < Long.parseLong(definition.min())) {
            throw invalid("«%s» phải ≥ %s".formatted(definition.label(), definition.min()));
        }
        if (definition.max() != null && value > Long.parseLong(definition.max())) {
            throw invalid("«%s» phải ≤ %s".formatted(definition.label(), definition.max()));
        }
        return value;
    }

    /// Câu lỗi mở đầu bằng «tên quy tắc» — đặt trong «» để mẫu dịch tiếng Anh (`server-text-en.json`) khớp
    /// đúng cả khi tên có ngoặc đơn.
    private static BusinessException invalid(String message) {
        return new BusinessException("SETTING_INVALID", message);
    }
}
