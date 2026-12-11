package com.huynqb.laundrylocker.iot.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/// Wi-Fi và màn kiosk của Pi tủ, điều khiển từ admin web (Điều khiển tủ › Mạng & màn hình).
///
/// Gửi lệnh MQTT `cabinet/{lockerId}/command/wifi|kiosk` rồi chờ kết quả như các lệnh điều khiển khác
/// (mqtt-contract § 2.1). Xem trạng thái: ADMIN hoặc KTV phụ trách tủ. Đổi Wi-Fi, bật tự chuyển, đổi màn kiosk:
/// chỉ ADMIN — đổi sai mạng là tủ mất kết nối (Pi tự quay về mạng cũ nếu mạng mới không lên).
///
/// Mật khẩu Wi-Fi không đi qua broker dạng rõ: lấy khoá công khai RSA của Pi trong kết quả `status`, mã hoá
/// RSA-OAEP (SHA-256 / MGF1 SHA-256) rồi gửi `passwordEnc`. Mật khẩu không ghi vào nhật ký.
@Service
@RequiredArgsConstructor
public class CabinetNetworkService {

    static final List<String> WIFI_ACTIONS = List.of("scan", "switch", "add", "delete", "priority", "auto");
    static final List<String> KIOSK_MODES = List.of("customer", "status", "maintenance");
    static final List<String> KIOSK_ACTIONS = List.of("reload", "home", "lang");
    static final List<String> AUTO_KEYS = List.of("enabled", "marginPercent", "minSignal", "intervalSeconds");
    static final int KIOSK_MESSAGE_MAX = 200;

    private final CabinetControlService control;
    private final LockerMqttService mqtt;
    private final CabinetControlLogService controlLogs;
    private final CabinetNetworkCache cache;
    private final ObjectMapper objectMapper;

    /// Wi-Fi hỏi trực tiếp tủ (`live`) + bản tủ báo trong heartbeat gần nhất (`lastReport`, còn khi tủ mất kết nối).
    public Map<String, Object> network(Long lockerId, Long userId, String roles) {
        control.requireLockerInScope(lockerId, userId, roles);
        Map<String, Object> live = statusFromCabinet(lockerId);
        Object result = live.get("result");
        if (result instanceof ObjectNode node && node.path("result").isObject()) {
            ObjectNode copy = node.deepCopy();
            ((ObjectNode) copy.get("result")).remove("publicKey");   // web không cần khoá
            live.put("result", copy);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("live", live);
        out.put("lastReport", cache.latest(lockerId));
        return out;
    }

    public Map<String, Object> wifi(Long lockerId, String action, Map<String, Object> body, Long userId, String roles) {
        CabinetControlService.requireAdmin(roles, "đổi Wi-Fi của tủ");
        control.requireLockerInScope(lockerId, userId, roles);
        String act = action == null ? "" : action.trim().toLowerCase(Locale.ROOT);
        if (!WIFI_ACTIONS.contains(act)) {
            throw new BusinessException("WIFI_ACTION_INVALID",
                    "Lệnh Wi-Fi phải là một trong " + String.join(", ", WIFI_ACTIONS));
        }
        Map<String, Object> in = body == null ? Map.of() : body;
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("action", act);
        String detail;
        switch (act) {
            case "scan" -> detail = "Quét Wi-Fi quanh tủ";
            case "switch" -> {
                String name = requireName(in);
                payload.put("name", name);
                detail = "Chuyển Wi-Fi sang " + name;
            }
            case "delete" -> {
                String name = requireName(in);
                payload.put("name", name);
                detail = "Xoá Wi-Fi " + name;
            }
            case "priority" -> {
                String name = requireName(in);
                int priority = priority(in.get("priority"), null);
                payload.put("name", name);
                payload.put("priority", priority);
                detail = "Độ ưu tiên Wi-Fi " + name + " = " + priority;
            }
            case "add" -> {
                String ssid = ssid(in.get("ssid"));
                String password = in.get("password") == null ? "" : String.valueOf(in.get("password"));
                int priority = priority(in.get("priority"), 10);
                payload.put("ssid", ssid);
                payload.put("priority", priority);
                if (!password.isEmpty()) {
                    if (password.length() < 8 || password.length() > 63) {
                        throw new BusinessException("WIFI_PASSWORD_INVALID", "Mật khẩu Wi-Fi WPA phải từ 8 tới 63 ký tự");
                    }
                    Map<String, Object> status = statusFromCabinet(lockerId);
                    if (!Boolean.TRUE.equals(status.get("accepted"))) {
                        return logged(lockerId, userId, "WIFI_ADD", "Lưu Wi-Fi " + ssid, status);
                    }
                    String key = publicKey(status.get("result"));
                    if (key == null) {
                        throw new BusinessException("WIFI_KEY_MISSING",
                                "Phần mềm tủ chưa hỗ trợ nhận mật khẩu Wi-Fi mã hoá — cập nhật bộ điều khiển trước",
                                HttpStatus.CONFLICT);
                    }
                    payload.put("passwordEnc", encryptPassword(key, password));
                }
                detail = "Lưu Wi-Fi " + ssid + " (ưu tiên " + priority + (password.isEmpty() ? ", mạng mở)" : ")");
            }
            default -> {   // auto
                ObjectNode auto = objectMapper.createObjectNode();
                Object src = in.get("auto") instanceof Map<?, ?> m ? m : in;
                for (Map.Entry<?, ?> e : ((Map<?, ?>) src).entrySet()) {
                    String k = String.valueOf(e.getKey());
                    if (!AUTO_KEYS.contains(k)) {
                        throw new BusinessException("WIFI_AUTO_INVALID", "Không có thiết lập " + k);
                    }
                    auto.set(k, objectMapper.valueToTree(e.getValue()));
                }
                if (auto.isEmpty()) {
                    throw new BusinessException("WIFI_AUTO_INVALID", "Thiếu thiết lập tự chuyển Wi-Fi");
                }
                payload.set("auto", auto);
                detail = "Tự chuyển Wi-Fi " + (auto.has("enabled")
                        ? (auto.get("enabled").asBoolean() ? "bật" : "tắt") : "đổi ngưỡng") + " " + auto;
            }
        }
        Map<String, Object> response = control.await("Wi-Fi " + act,
                () -> mqtt.sendWifiCommandAsync(lockerId, payload));
        return "scan".equals(act) ? response
                : logged(lockerId, userId, "WIFI_" + act.toUpperCase(Locale.ROOT), detail, response);
    }

    /// Đổi màn kiosk (`mode` + `message`) và/hoặc lệnh một lần (`action` reload | home | lang + `lang`).
    public Map<String, Object> kiosk(Long lockerId, Map<String, Object> body, Long userId, String roles) {
        CabinetControlService.requireAdmin(roles, "điều khiển màn kiosk");
        control.requireLockerInScope(lockerId, userId, roles);
        Map<String, Object> in = body == null ? Map.of() : body;
        String mode = text(in.get("mode"));
        String action = text(in.get("action"));
        String lang = text(in.get("lang"));
        Object message = in.get("message");
        if (mode == null && action == null) {
            throw new BusinessException("KIOSK_COMMAND_INVALID", "Chọn màn kiosk hoặc lệnh cần làm");
        }
        if (mode != null && !KIOSK_MODES.contains(mode)) {
            throw new BusinessException("KIOSK_MODE_INVALID", "Màn kiosk phải là " + String.join(", ", KIOSK_MODES));
        }
        if (action != null && !KIOSK_ACTIONS.contains(action)) {
            throw new BusinessException("KIOSK_ACTION_INVALID", "Lệnh kiosk phải là " + String.join(", ", KIOSK_ACTIONS));
        }
        if ("lang".equals(action) && !"vi".equals(lang) && !"en".equals(lang)) {
            throw new BusinessException("KIOSK_LANG_INVALID", "Ngôn ngữ phải là vi hoặc en");
        }
        if (message != null && (!(message instanceof String s) || s.length() > KIOSK_MESSAGE_MAX)) {
            throw new BusinessException("KIOSK_MESSAGE_INVALID", "Lời nhắn tối đa " + KIOSK_MESSAGE_MAX + " ký tự");
        }
        ObjectNode payload = objectMapper.createObjectNode();
        if (mode != null) payload.put("mode", mode);
        if (message != null) payload.put("message", (String) message);
        if (action != null) payload.put("action", action);
        if ("lang".equals(action)) payload.put("lang", lang);
        String logAction = "KIOSK_" + (action != null ? action : mode).toUpperCase(Locale.ROOT);
        String detail = mode != null
                ? "Màn kiosk: " + mode + (message instanceof String s && !s.isBlank() ? " — \"" + s.trim() + "\"" : "")
                : "lang".equals(action) ? "Kiosk đổi ngôn ngữ " + lang : "Kiosk " + action;
        return logged(lockerId, userId, logAction, detail,
                control.await("màn kiosk", () -> mqtt.sendKioskCommandAsync(lockerId, payload)));
    }

    // ─── nội bộ ───

    private Map<String, Object> statusFromCabinet(Long lockerId) {
        ObjectNode status = objectMapper.createObjectNode();
        status.put("action", "status");
        return control.await("Wi-Fi", () -> mqtt.sendWifiCommandAsync(lockerId, status));
    }

    private Map<String, Object> logged(Long lockerId, Long userId, String action, String detail,
                                       Map<String, Object> response) {
        controlLogs.recordWeb(lockerId, userId, action, null, null, null,
                String.valueOf(response.get("status")), detail + " — " + response.get("message"));
        return response;
    }

    private static String publicKey(Object result) {
        if (result instanceof JsonNode node) {
            JsonNode key = node.path("result").path("publicKey");
            if (key.isTextual() && !key.asText().isBlank()) {
                return key.asText();
            }
        }
        return null;
    }

    /// RSA-OAEP SHA-256 / MGF1 SHA-256 — khớp `WifiSecret.decrypt` trên Pi (Java mặc định MGF1 SHA-1 nên phải ghi rõ).
    static String encryptPassword(String publicKeyB64, String password) {
        try {
            PublicKey key = KeyFactory.getInstance("RSA")
                    .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(publicKeyB64)));
            Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new OAEPParameterSpec("SHA-256", "MGF1",
                    MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT));
            return Base64.getEncoder().encodeToString(cipher.doFinal(password.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new BusinessException("WIFI_KEY_INVALID",
                    "Khoá của tủ không hợp lệ, không mã hoá được mật khẩu Wi-Fi", HttpStatus.CONFLICT);
        }
    }

    private static String requireName(Map<String, Object> in) {
        String name = text(in.get("name"));
        if (name == null) {
            throw new BusinessException("WIFI_NAME_REQUIRED", "Thiếu tên mạng Wi-Fi đã lưu");
        }
        return name;
    }

    private static String ssid(Object value) {
        String ssid = value == null ? "" : String.valueOf(value);
        int bytes = ssid.getBytes(StandardCharsets.UTF_8).length;
        if (bytes < 1 || bytes > 32 || ssid.chars().anyMatch(c -> c < 0x20 || c == 0x7f)) {
            throw new BusinessException("WIFI_SSID_INVALID", "Tên Wi-Fi (SSID) phải từ 1 tới 32 byte");
        }
        return ssid;
    }

    private static int priority(Object value, Integer fallback) {
        if (value == null && fallback != null) {
            return fallback;
        }
        if (!(value instanceof Number n) || n.doubleValue() != Math.rint(n.doubleValue())
                || n.intValue() < -999 || n.intValue() > 999) {
            throw new BusinessException("WIFI_PRIORITY_INVALID", "Độ ưu tiên phải là số nguyên từ -999 tới 999");
        }
        return n.intValue();
    }

    private static String text(Object value) {
        if (value == null) {
            return null;
        }
        String s = String.valueOf(value).trim();
        return s.isEmpty() ? null : s;
    }
}
