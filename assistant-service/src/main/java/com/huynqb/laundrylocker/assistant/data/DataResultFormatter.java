package com.huynqb.laundrylocker.assistant.data;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/// Biến body JSON của một API thành kết quả công cụ gửi mô hình (F4-G12):
/// - bỏ vỏ `ApiResponse` (lấy `data`);
/// - bỏ hẳn trường bí mật (mã PIN/QR, mã lấy hàng, OTP, token, mật khẩu, số tài khoản), đường dẫn ảnh/tệp,
///   toạ độ, địa chỉ IP/MAC; che số điện thoại và email;
/// - đổi thời gian lưu trữ (giờ JVM, UTC ở production) sang giờ Việt Nam;
/// - bỏ trường null, cắt chuỗi dài, cắt danh sách dài kèm ghi chú `_ghiChu` để vừa ngân sách ký tự.
final class DataResultFormatter {

    static final String NOTE = "_ghiChu";
    private static final int MAX_STRING = 600;
    private static final Pattern LOCAL_TIME = Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(:\\d{2}(\\.\\d{1,9})?)?");
    private static final Pattern OFFSET_TIME =
            Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(:\\d{2}(\\.\\d{1,9})?)?(Z|[+-]\\d{2}:\\d{2})");
    private static final DateTimeFormatter OUT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    /// Mã số đi sau "PIN", "OTP", "mã mở ô", "mã lấy hàng"… trong câu chữ (nội dung thông báo, ghi chú):
    /// lớp chặn thứ hai, phòng khi một nội dung nào đó có chép mã.
    /// Cho phép tối đa 5 chữ chen giữa ("Mã mở ô của bạn là 482913"). Mã đơn `ORD-…`, số tiền "150000đ"
    /// và mã giảm giá chữ-số không bị đụng.
    private static final Pattern CODE_IN_TEXT = Pattern.compile(
            "\\b(PIN|OTP|mã)((?:\\s+\\p{L}+){0,5}?)(\\s*:?\\s*)\\d{4,8}\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS);
    /// Số điện thoại Việt Nam trong câu chữ (vd ghi chú "đã gửi mã cho người nhận 0912345678").
    private static final Pattern PHONE_IN_TEXT = Pattern.compile("(?<!\\d)(?:\\+?84|0)\\d{8,10}(?!\\d)");
    private static final Set<String> SECRET_KEYS = Set.of(
            "pin", "pickupcode", "confirmcode", "sealcode", "accesscode", "unlockcode", "opencode",
            "sharecode", "verificationcode", "signature", "key", "apikey", "ipaddress", "macaddress",
            "controllermac", "accountno", "accountnumber", "bankbin", "emailbody", "emailhtml", "base64",
            "lat", "lng", "latitude", "longitude", "photos", "images", "image");

    private final ObjectMapper mapper;
    private final ZoneId storageZone;
    private final ZoneId businessZone;
    private final int maxItems;
    private final int maxChars;

    DataResultFormatter(ObjectMapper mapper, ZoneId storageZone, ZoneId businessZone, int maxItems, int maxChars) {
        this.mapper = mapper;
        this.storageZone = storageZone;
        this.businessZone = businessZone;
        this.maxItems = maxItems;
        this.maxChars = maxChars;
    }

    /// Ném [IllegalStateException] khi body là ApiResponse báo lỗi (`success: false`).
    String format(String body) {
        JsonNode root;
        try {
            root = body == null || body.isBlank() ? mapper.nullNode() : mapper.readTree(body);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Response is not JSON", ex);
        }
        if (root.isObject() && root.has("success") && root.has("data")) {
            if (!root.path("success").asBoolean(true)) {
                throw new IllegalStateException(root.path("message").asText("unsuccessful response"));
            }
            root = root.get("data");
        }
        if (root == null || root.isNull() || root.isMissingNode()) {
            return "{\"ketQua\":\"Không có dữ liệu.\"}";
        }
        // Thu nhỏ dần số mục mỗi danh sách tới khi vừa ngân sách ký tự.
        for (int limit = maxItems; ; limit = Math.max(1, limit / 2)) {
            String text = write(clean(root, null, limit));
            if (text.length() <= maxChars) {
                return text;
            }
            if (limit == 1) {
                return text.substring(0, maxChars) + " …(" + NOTE + ": dữ liệu quá dài, đã cắt)";
            }
        }
    }

    /// Phần `message` của ApiResponse lỗi, nếu đọc được.
    String errorMessage(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            JsonNode message = mapper.readTree(body).path("message");
            return message.isTextual() && !message.asText().isBlank() ? truncate(message.asText()) : null;
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    private JsonNode clean(JsonNode node, String key, int limit) {
        if (node.isObject()) {
            ObjectNode out = mapper.createObjectNode();
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                JsonNode value = field.getValue();
                if (value == null || value.isNull() || dropped(field.getKey())) {
                    continue;
                }
                JsonNode cleaned = clean(value, field.getKey(), limit);
                if (cleaned != null) {
                    out.set(field.getKey(), cleaned);
                }
            }
            return out;
        }
        if (node.isArray()) {
            ArrayNode items = mapper.createArrayNode();
            int index = 0;
            for (JsonNode item : node) {
                if (index++ >= limit) {
                    break;
                }
                JsonNode cleaned = clean(item, key, limit);
                if (cleaned != null) {
                    items.add(cleaned);
                }
            }
            if (node.size() <= limit) {
                return items;
            }
            ObjectNode wrapped = mapper.createObjectNode();
            wrapped.put(NOTE, "Danh sách có " + node.size() + " mục, chỉ gửi " + limit
                    + " mục đầu; dùng tham số lọc để thu hẹp nếu cần.");
            wrapped.set("danhSach", items);
            return wrapped;
        }
        if (node.isTextual()) {
            return TextNode.valueOf(text(key, node.asText()));
        }
        return node;
    }

    private String text(String key, String value) {
        String lower = key == null ? "" : key.toLowerCase(Locale.ROOT);
        if (lower.contains("phone")) {
            return maskPhone(value);
        }
        if (lower.contains("email")) {
            return maskEmail(value);
        }
        String time = time(value);
        return time != null ? time : truncate(redactText(value));
    }

    static String redactText(String value) {
        String out = CODE_IN_TEXT.matcher(value).replaceAll("$1$2$3••••••");
        return PHONE_IN_TEXT.matcher(out).replaceAll(match -> maskPhone(match.group()));
    }

    /// Thời gian trần ⇒ hiểu theo múi giờ lưu trữ; có offset ⇒ đúng thời điểm đó. Đều ra giờ Việt Nam.
    String time(String value) {
        try {
            if (LOCAL_TIME.matcher(value).matches()) {
                return LocalDateTime.parse(value).atZone(storageZone).withZoneSameInstant(businessZone).format(OUT);
            }
            if (OFFSET_TIME.matcher(value).matches()) {
                return OffsetDateTime.parse(value).atZoneSameInstant(businessZone).format(OUT);
            }
        } catch (DateTimeParseException ignored) {
            // Không phải thời gian hợp lệ ⇒ giữ nguyên chuỗi.
        }
        return null;
    }

    static boolean dropped(String key) {
        String k = key.toLowerCase(Locale.ROOT);
        return SECRET_KEYS.contains(k)
                || k.endsWith("url") || k.endsWith("urls")
                || k.contains("password") || k.contains("secret") || k.contains("token") || k.contains("otp")
                || k.contains("pincode") || k.startsWith("qr")
                || k.endsWith("latitude") || k.endsWith("longitude");
    }

    static String maskPhone(String value) {
        String digits = value.replaceAll("\\D", "");
        return digits.length() < 6 ? "•••" : "•••" + digits.substring(digits.length() - 3);
    }

    static String maskEmail(String value) {
        int at = value.indexOf('@');
        if (at <= 0) {
            return "•••";
        }
        return value.charAt(0) + "•••" + value.substring(at);
    }

    private static String truncate(String value) {
        return value.length() <= MAX_STRING ? value : value.substring(0, MAX_STRING) + "…";
    }

    private String write(JsonNode node) {
        try {
            return mapper.writeValueAsString(node);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Could not serialise tool result", ex);
        }
    }
}
