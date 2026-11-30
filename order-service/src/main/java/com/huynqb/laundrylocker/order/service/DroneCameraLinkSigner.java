package com.huynqb.laundrylocker.order.service;

import org.springframework.util.StringUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.HexFormat;

/**
 * Đường dẫn xem camera drone có chữ ký và hạn dùng (F1-G16). Pi drone mở camera ra Internet qua Cloudflare Tunnel;
 * mọi lượt xem đi qua tunnel phải mang `drone`, `exp` (giây Unix) và `sig` = HMAC-SHA256 hex của
 * `"<droneCode>|<exp>"` bằng khoá chung với Pi (`DRONE_CAMERA_STREAM_SECRET`). Chỉ backend cấp link, và chỉ cho
 * người được xem đơn đó, nên lộ link chỉ dùng được tới khi hết hạn.
 *
 * <p>Pi kiểm cùng công thức trong `iot/drone-iot/lockr_drone/camera_token.py`.
 */
public final class DroneCameraLinkSigner {

    /// Link đã ký và lúc hết hạn.
    public record SignedLink(String url, Instant expiresAt) {
    }

    private DroneCameraLinkSigner() {
    }

    public static String signature(String secret, String droneCode, long expiresAtEpochSeconds) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal((droneCode + "|" + expiresAtEpochSeconds).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HmacSHA256 unavailable", ex);
        }
    }

    /// Gắn `drone`, `exp`, `sig` vào [baseUrl] (giữ query sẵn có). Không có khoá ⇒ trả nguyên link (môi trường dev).
    public static SignedLink sign(String baseUrl, String droneCode, String secret, long ttlSeconds, Instant now) {
        if (!StringUtils.hasText(secret)) {
            return new SignedLink(baseUrl, null);
        }
        // Hạn tính theo giây nguyên như Pi kiểm; giờ trả cho client đúng bằng hạn đã ký.
        long exp = now.plusSeconds(Math.max(30, ttlSeconds)).getEpochSecond();
        Instant expiresAt = Instant.ofEpochSecond(exp);
        String separator = baseUrl.contains("?") ? "&" : "?";
        String url = baseUrl + separator
                + "drone=" + URLEncoder.encode(droneCode, StandardCharsets.UTF_8)
                + "&exp=" + exp
                + "&sig=" + signature(secret, droneCode, exp);
        return new SignedLink(url, expiresAt);
    }

    /// Luồng camera công khai Pi tự báo (quick tunnel) — chỉ nhận https, không nhận địa chỉ LAN.
    static boolean isPublicHttps(String url) {
        return StringUtils.hasText(url) && url.trim().toLowerCase().startsWith("https://");
    }
}
