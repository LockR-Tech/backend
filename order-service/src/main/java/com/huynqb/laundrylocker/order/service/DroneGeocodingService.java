package com.huynqb.laundrylocker.order.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.order.dto.GeoPlaceResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * F1-G20 — tra địa chỉ cho điểm lấy hàng drone thay cho app gọi thẳng dịch vụ bản đồ.
 *
 * <p>App khách trước đây gọi Photon (komoot) rồi Nominatim từ điện thoại: Photon miễn phí có lúc chậm / lỗi,
 * còn Nominatim (openstreetmap.org) bị nhiều nhà mạng Việt Nam chặn DNS ⇒ màn "Chọn điểm lấy hàng" hiện
 * "Chưa tra được địa chỉ". Máy chủ gọi được cả hai, có User-Agent định danh, nhớ kết quả và giữ đúng giới hạn
 * 1 yêu cầu/giây của Nominatim.
 *
 * <p>Chỉ trả địa điểm ở Việt Nam. Không tra được ⇒ rỗng (không ném lỗi) để app còn tự thử cách cũ.
 */
@Slf4j
@Service
public class DroneGeocodingService {

    public static final String PHOTON = "PHOTON";
    public static final String NOMINATIM = "NOMINATIM";

    static final int MAX_RESULTS = 6;
    static final int MIN_QUERY_LENGTH = 3;
    static final int MAX_QUERY_LENGTH = 200;
    private static final Duration REVERSE_TTL = Duration.ofHours(24);
    private static final Duration SEARCH_TTL = Duration.ofHours(1);
    private static final int MAX_CACHE_ENTRIES = 5_000;
    /// Nominatim: tối đa 1 yêu cầu/giây cho cả máy chủ.
    private static final long NOMINATIM_SPACING_MS = 1_100;
    /// Chờ lượt Nominatim quá lâu thì bỏ qua — người dùng đang đợi trên màn hình.
    private static final long NOMINATIM_MAX_WAIT_MS = 2_500;
    // Trung tâm TP.HCM — kéo kết quả gần vùng phục vụ lên trước (chỉ ưu tiên, không giới hạn).
    private static final String BIAS_LAT = "10.7769";
    private static final String BIAS_LON = "106.7009";
    private static final String HCMC_VIEWBOX = "106.35,11.15,107.05,10.35";

    private final RestClient photon;
    private final RestClient nominatim;
    private final Clock clock;
    private final Map<String, Cached<GeoPlaceResponse>> reverseCache = new ConcurrentHashMap<>();
    private final Map<String, Cached<List<GeoPlaceResponse>>> searchCache = new ConcurrentHashMap<>();
    private final Object nominatimLock = new Object();
    private long nextNominatimAt;

    @Autowired
    public DroneGeocodingService(
            RestClient.Builder builder,
            @Value("${app.drone.geocoding.photon-url:https://photon.komoot.io}") String photonUrl,
            @Value("${app.drone.geocoding.nominatim-url:https://nominatim.openstreetmap.org}") String nominatimUrl,
            @Value("${app.drone.geocoding.user-agent:LockR-DroneDelivery/1.0 (+https://github.com/LockR-Tech)}")
            String userAgent) {
        this(client(builder.clone(), photonUrl, userAgent),
                StringUtils.hasText(nominatimUrl) ? client(builder.clone(), nominatimUrl, userAgent) : null,
                Clock.systemUTC());
    }

    DroneGeocodingService(RestClient photon, RestClient nominatim, Clock clock) {
        this.photon = photon;
        this.nominatim = nominatim;
        this.clock = clock;
    }

    private static RestClient client(RestClient.Builder builder, String url, String userAgent) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(4));
        requestFactory.setReadTimeout(Duration.ofSeconds(6));
        return builder.requestFactory(requestFactory)
                .baseUrl(url)
                // Photon trả 403 và Nominatim chặn khi không có User-Agent định danh ứng dụng.
                .defaultHeader("User-Agent", userAgent)
                .defaultHeader("Accept-Language", "vi")
                .build();
    }

    // ------------------------------------------------------------------ API

    /// Địa chỉ của một điểm trên bản đồ; rỗng khi cả hai nguồn không trả lời hoặc điểm nằm ngoài Việt Nam.
    public Optional<GeoPlaceResponse> reverse(Double latitude, Double longitude) {
        if (latitude == null || longitude == null || !Double.isFinite(latitude) || !Double.isFinite(longitude)
                || Math.abs(latitude) > 90 || Math.abs(longitude) > 180) {
            throw new BusinessException("GEOCODE_INVALID_POINT", "Toạ độ không hợp lệ");
        }
        String key = String.format(Locale.ROOT, "%.5f,%.5f", latitude, longitude);
        Cached<GeoPlaceResponse> cached = reverseCache.get(key);
        if (cached != null && cached.freshAt(clock.millis())) {
            return Optional.of(cached.value());
        }
        Optional<GeoPlaceResponse> found = photonReverse(latitude, longitude)
                .or(() -> nominatimReverse(latitude, longitude));
        found.ifPresent(place -> put(reverseCache, key, place, REVERSE_TTL));
        return found;
    }

    /// Gợi ý địa chỉ cho chữ người dùng đang gõ (chỉ Việt Nam, tối đa 6). Rỗng khi quá ngắn / không có kết quả.
    public List<GeoPlaceResponse> search(String query) {
        String text = query == null ? "" : query.trim().replaceAll("\\s+", " ");
        if (text.length() < MIN_QUERY_LENGTH) {
            return List.of();
        }
        if (text.length() > MAX_QUERY_LENGTH) {
            text = text.substring(0, MAX_QUERY_LENGTH);
        }
        String key = text.toLowerCase(Locale.ROOT);
        Cached<List<GeoPlaceResponse>> cached = searchCache.get(key);
        if (cached != null && cached.freshAt(clock.millis())) {
            return cached.value();
        }
        List<GeoPlaceResponse> found = photonSearch(text);
        if (found.isEmpty()) {
            found = nominatimSearch(text);
        }
        if (!found.isEmpty()) {
            put(searchCache, key, found, SEARCH_TTL);
        }
        return found;
    }

    // ------------------------------------------------------------------ Photon

    private Optional<GeoPlaceResponse> photonReverse(double latitude, double longitude) {
        return photonCall(uri -> uri.path("/reverse")
                .queryParam("lat", latitude)
                .queryParam("lon", longitude)
                .queryParam("limit", 1)
                .build()).stream().findFirst();
    }

    private List<GeoPlaceResponse> photonSearch(String text) {
        return photonCall(uri -> uri.path("/api/")
                .queryParam("q", "{q}")
                .queryParam("lat", BIAS_LAT)
                .queryParam("lon", BIAS_LON)
                .queryParam("limit", 10)
                .build(text));
    }

    private List<GeoPlaceResponse> photonCall(java.util.function.Function<org.springframework.web.util.UriBuilder,
            java.net.URI> uri) {
        try {
            JsonNode body = photon.get().uri(uri).retrieve().body(JsonNode.class);
            return parsePhoton(body);
        } catch (RuntimeException ex) {
            log.info("Photon geocoding failed: {}", ex.getMessage());
            return List.of();
        }
    }

    static List<GeoPlaceResponse> parsePhoton(JsonNode body) {
        if (body == null || !body.path("features").isArray()) {
            return List.of();
        }
        List<GeoPlaceResponse> results = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (JsonNode feature : body.path("features")) {
            JsonNode props = feature.path("properties");
            JsonNode coords = feature.path("geometry").path("coordinates");
            if (!"VN".equalsIgnoreCase(props.path("countrycode").asText(""))
                    || !coords.isArray() || coords.size() < 2
                    || !coords.get(0).isNumber() || !coords.get(1).isNumber()) {
                continue;
            }
            String address = photonLabel(props);
            if (address.isEmpty() || !seen.add(address)) {
                continue;
            }
            results.add(new GeoPlaceResponse(coords.get(1).asDouble(), coords.get(0).asDouble(), address, PHOTON));
            if (results.size() >= MAX_RESULTS) {
                break;
            }
        }
        return results;
    }

    /// Ghép địa chỉ dễ đọc: tên địa điểm, số nhà + đường, khu phố, phường/quận, thành phố, tỉnh (giống app).
    static String photonLabel(JsonNode props) {
        String street = String.join(" ", nonEmpty(text(props, "housenumber"), text(props, "street")));
        List<String> parts = new ArrayList<>();
        for (String part : List.of(text(props, "name"), street, text(props, "locality"), text(props, "district"),
                text(props, "city"), text(props, "state"))) {
            if (!part.isEmpty() && !parts.contains(part)) {
                parts.add(part);
            }
        }
        return String.join(", ", parts);
    }

    // ------------------------------------------------------------------ Nominatim (dự phòng)

    private Optional<GeoPlaceResponse> nominatimReverse(double latitude, double longitude) {
        if (nominatim == null || !acquireNominatimSlot()) {
            return Optional.empty();
        }
        try {
            JsonNode body = nominatim.get().uri(uri -> uri.path("/reverse")
                            .queryParam("format", "jsonv2")
                            .queryParam("lat", latitude)
                            .queryParam("lon", longitude)
                            .queryParam("zoom", 18)
                            .queryParam("addressdetails", 1)
                            .queryParam("accept-language", "vi")
                            .build())
                    .retrieve().body(JsonNode.class);
            return nominatimPlace(body);
        } catch (RuntimeException ex) {
            log.info("Nominatim reverse geocoding failed: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    private List<GeoPlaceResponse> nominatimSearch(String text) {
        if (nominatim == null || !acquireNominatimSlot()) {
            return List.of();
        }
        try {
            JsonNode body = nominatim.get().uri(uri -> uri.path("/search")
                            .queryParam("format", "jsonv2")
                            .queryParam("q", "{q}")
                            .queryParam("countrycodes", "vn")
                            // left,top,right,bottom — chỉ ưu tiên, không giới hạn.
                            .queryParam("viewbox", HCMC_VIEWBOX)
                            .queryParam("addressdetails", 1)
                            .queryParam("dedupe", 1)
                            .queryParam("limit", MAX_RESULTS)
                            .queryParam("accept-language", "vi")
                            .build(text))
                    .retrieve().body(JsonNode.class);
            if (body == null || !body.isArray()) {
                return List.of();
            }
            List<GeoPlaceResponse> results = new ArrayList<>();
            for (JsonNode item : body) {
                nominatimPlace(item).ifPresent(results::add);
            }
            return results;
        } catch (RuntimeException ex) {
            log.info("Nominatim search failed: {}", ex.getMessage());
            return List.of();
        }
    }

    static Optional<GeoPlaceResponse> nominatimPlace(JsonNode item) {
        if (item == null || item.isMissingNode() || item.isNull()) {
            return Optional.empty();
        }
        String country = item.path("address").path("country_code").asText("");
        String name = item.path("display_name").asText("").trim();
        Double lat = parse(item.path("lat").asText(null));
        Double lon = parse(item.path("lon").asText(null));
        if (!"vn".equalsIgnoreCase(country) || name.isEmpty() || lat == null || lon == null) {
            return Optional.empty();
        }
        return Optional.of(new GeoPlaceResponse(lat, lon, name, NOMINATIM));
    }

    /// Giữ khoảng cách ≥ 1,1 s giữa hai lần gọi Nominatim của cả máy chủ; phải chờ quá lâu thì bỏ lượt.
    private boolean acquireNominatimSlot() {
        synchronized (nominatimLock) {
            long now = clock.millis();
            long wait = nextNominatimAt - now;
            if (wait > NOMINATIM_MAX_WAIT_MS) {
                return false;
            }
            if (wait > 0) {
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            nextNominatimAt = Math.max(now, nextNominatimAt) + NOMINATIM_SPACING_MS;
            return true;
        }
    }

    // ------------------------------------------------------------------ tiện ích

    private <T> void put(Map<String, Cached<T>> cache, String key, T value, Duration ttl) {
        if (cache.size() >= MAX_CACHE_ENTRIES) {
            long now = clock.millis();
            cache.values().removeIf(entry -> !entry.freshAt(now));
            if (cache.size() >= MAX_CACHE_ENTRIES) {
                cache.clear();
            }
        }
        cache.put(key, new Cached<>(value, clock.millis() + ttl.toMillis()));
    }

    private static String text(JsonNode node, String field) {
        return node.path(field).asText("").trim();
    }

    private static List<String> nonEmpty(String... values) {
        List<String> result = new ArrayList<>();
        for (String value : values) {
            if (!value.isEmpty()) {
                result.add(value);
            }
        }
        return result;
    }

    private static Double parse(String value) {
        if (value == null) {
            return null;
        }
        try {
            double parsed = Double.parseDouble(value);
            return Double.isFinite(parsed) ? parsed : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private record Cached<T>(T value, long expiresAtMs) {
        boolean freshAt(long nowMs) {
            return nowMs < expiresAtMs;
        }
    }
}
