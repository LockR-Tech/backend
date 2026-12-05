package com.huynqb.laundrylocker.assistant.data;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/// Kết quả công cụ gửi mô hình không bao giờ chứa bí mật, và vừa ngân sách ký tự (F4-G12).
class DataResultFormatterTest {

    private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");
    private final ObjectMapper json = new ObjectMapper();

    private DataResultFormatter formatter(int maxItems, int maxChars) {
        return new DataResultFormatter(json, ZoneOffset.UTC, VIETNAM, maxItems, maxChars);
    }

    @Test
    void unwrapsApiResponseAndStripsSecretsLinksAndCoordinates() throws Exception {
        String body = """
                {"success":true,"code":"OK","message":"ok","data":{
                  "orderCode":"ORD-20261205-AB12","status":"COMPLETED","pinCode":"123456","pickupCode":"998877",
                  "qrCodeUrl":"https://x/qr.png","qrContent":"secret","accessToken":"t","photoUrls":["https://x/a.jpg"],
                  "lockerLatitude":10.1,"longitude":106.7,"accountNumber":"0123456789","confirmCode":"42",
                  "ipAddress":"10.0.0.5","customerPhone":"0912345678","receiverEmail":"nguyen.van@gmail.com",
                  "note":null,"photoCount":2,"lockerAddress":"1 Đường A"}}
                """;

        JsonNode out = json.readTree(formatter(30, 10_000).format(body));

        assertEquals("ORD-20261205-AB12", out.path("orderCode").asText());
        assertEquals(2, out.path("photoCount").asInt());
        assertEquals("1 Đường A", out.path("lockerAddress").asText());
        for (String hidden : new String[]{"pinCode", "pickupCode", "qrCodeUrl", "qrContent", "accessToken",
                "photoUrls", "lockerLatitude", "longitude", "accountNumber", "confirmCode", "ipAddress", "note"}) {
            assertFalse(out.has(hidden), hidden + " must be removed");
        }
        assertEquals("•••678", out.path("customerPhone").asText());
        assertEquals("n•••@gmail.com", out.path("receiverEmail").asText());
        assertFalse(out.toString().contains("123456"));
        assertFalse(out.toString().contains("0912345678"));
    }

    @Test
    void codesAndPhonesInsideFreeTextAreHidden() throws Exception {
        String body = """
                {"success":true,"data":[
                  {"title":"Hàng đã vào tủ","message":"Mã mở ô của bạn là 482913, hạn lấy 20:00."},
                  {"message":"PIN: 123456 · OTP 9876 · mã nhận hàng 556677"},
                  {"note":"Đã cấp mã nhận hàng cho người nhận 0912345678 (+84987654321)"},
                  {"message":"Đơn ORD-20261205-AB12 đã thanh toán 150000đ, mã giảm GIAM20"}]}
                """;

        String out = formatter(30, 10_000).format(body);

        for (String secret : new String[]{"482913", "123456", "9876", "556677", "0912345678", "987654321"}) {
            assertFalse(out.contains(secret), secret + " must be hidden");
        }
        assertTrue(out.contains("Mã mở ô của bạn là ••••••"));
        assertTrue(out.contains("•••678"));
        assertTrue(out.contains("ORD-20261205-AB12"), "order codes stay");
        assertTrue(out.contains("150000đ"), "amounts stay");
        assertTrue(out.contains("GIAM20"), "voucher codes stay");
    }

    @Test
    void convertsStoredTimesToVietnamTime() throws Exception {
        String body = """
                {"success":true,"data":{"createdAt":"2026-12-05T03:15:30.123","expiresAt":"2026-12-05T20:00:00Z",
                  "date":"2026-12-05","label":"không phải giờ"}}
                """;

        JsonNode out = json.readTree(formatter(30, 10_000).format(body));

        assertEquals("2026-12-05 10:15", out.path("createdAt").asText());
        assertEquals("2026-12-06 03:00", out.path("expiresAt").asText());
        assertEquals("2026-12-05", out.path("date").asText());
        assertEquals("không phải giờ", out.path("label").asText());
    }

    @Test
    void longListsAreCutWithANote() throws Exception {
        String items = IntStream.range(0, 50).mapToObj(i -> "{\"id\":" + i + "}").collect(Collectors.joining(","));

        JsonNode out = json.readTree(formatter(10, 10_000).format("{\"success\":true,\"data\":[" + items + "]}"));

        assertTrue(out.path(DataResultFormatter.NOTE).asText().contains("50 mục"));
        assertEquals(10, out.path("danhSach").size());
    }

    @Test
    void shrinksListsUntilTheResultFitsTheCharacterBudget() {
        String items = IntStream.range(0, 40)
                .mapToObj(i -> "{\"id\":" + i + ",\"description\":\"" + "x".repeat(100) + "\"}")
                .collect(Collectors.joining(","));

        String out = formatter(40, 1_500).format("[" + items + "]");

        assertTrue(out.length() <= 1_500, "length " + out.length());
        assertTrue(out.contains(DataResultFormatter.NOTE));
    }

    @Test
    void unsuccessfulApiResponseIsAnError() {
        assertThrows(IllegalStateException.class,
                () -> formatter(30, 10_000).format("{\"success\":false,\"code\":\"X\",\"message\":\"Lỗi\",\"data\":null}"));
    }

    @Test
    void emptyDataSaysThereIsNoData() {
        assertTrue(formatter(30, 10_000).format("{\"success\":true,\"data\":null}").contains("Không có dữ liệu"));
    }
}
