package com.huynqb.laundrylocker.gateway;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class JwtGatewayFilterTest {

    private static final String SECRET = "test-jwt-secret-at-least-32-bytes-long";

    private JwtGatewayFilter filter;

    @BeforeEach
    void setUp() {
        filter = newFilter(AccountStatusChecker.allowAll());
    }

    @Test
    void blocksInternalEndpointsBeforeAuthentication() {
        MockServerWebExchange exchange =
                MockServerWebExchange.from(MockServerHttpRequest.get("/internal/orders/123").build());
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.filter(exchange, chainThatMarks(chainCalled)).block();

        assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());
        assertFalse(chainCalled.get());
    }

    @Test
    void blocksDiscoveryLocatorBypassToAdminApi() {
        // Regression: with the discovery locator on, /user-service/api/admin/users
        // reached the admin API with a plain CUSTOMER token because the RBAC check
        // only matches a leading /api/admin.
        MockServerWebExchange exchange =
                exchangeWithBearer(
                        MockServerHttpRequest.get("/user-service/api/admin/users"),
                        token("access", "CUSTOMER"));
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.filter(exchange, chainThatMarks(chainCalled)).block();

        assertEquals(HttpStatus.NOT_FOUND, exchange.getResponse().getStatusCode());
        assertFalse(chainCalled.get());
    }

    @Test
    void blocksDiscoveryLocatorBypassToInternalApi() {
        MockServerWebExchange exchange =
                exchangeWithBearer(
                        MockServerHttpRequest.get("/user-service/internal/users/1"),
                        token("access", "CUSTOMER"));
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.filter(exchange, chainThatMarks(chainCalled)).block();

        assertEquals(HttpStatus.NOT_FOUND, exchange.getResponse().getStatusCode());
        assertFalse(chainCalled.get());
    }

    @Test
    void blocksInternalSegmentThatIsNotAtTheStart() {
        MockServerWebExchange exchange =
                MockServerWebExchange.from(MockServerHttpRequest.get("/api/internal/users/1").build());
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.filter(exchange, chainThatMarks(chainCalled)).block();

        assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());
        assertFalse(chainCalled.get());
    }

    // Trợ lý: mọi vai trò hỏi được nhưng phải có JWT (vai trò lọc tài liệu); kho tri thức chỉ ADMIN.
    @Test
    void assistantNeedsJwtAndKnowledgeAdminNeedsAdmin() {
        MockServerWebExchange anonymous =
                MockServerWebExchange.from(MockServerHttpRequest.post("/api/assistant/ask").build());
        AtomicBoolean anonymousForwarded = new AtomicBoolean(false);
        filter.filter(anonymous, chainThatMarks(anonymousForwarded)).block();
        assertEquals(HttpStatus.UNAUTHORIZED, anonymous.getResponse().getStatusCode());
        assertFalse(anonymousForwarded.get());

        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
        filter.filter(
                exchangeWithBearer(MockServerHttpRequest.post("/api/assistant/ask"), token("access", "CUSTOMER")),
                captureExchange(forwarded)).block();
        assertEquals("CUSTOMER", forwarded.get().getRequest().getHeaders().getFirst("X-User-Roles"));

        MockServerWebExchange knowledge = exchangeWithBearer(
                MockServerHttpRequest.get("/api/admin/knowledge/documents"), token("access", "LOCKER_TECHNICIAN"));
        AtomicBoolean knowledgeForwarded = new AtomicBoolean(false);
        filter.filter(knowledge, chainThatMarks(knowledgeForwarded)).block();
        assertEquals(HttpStatus.FORBIDDEN, knowledge.getResponse().getStatusCode());
        assertFalse(knowledgeForwarded.get());

        MockServerWebExchange bypass = exchangeWithBearer(
                MockServerHttpRequest.get("/assistant-service/api/admin/knowledge/documents"), token("access", "CUSTOMER"));
        filter.filter(bypass, chainThatMarks(new AtomicBoolean(false))).block();
        assertEquals(HttpStatus.NOT_FOUND, bypass.getResponse().getStatusCode());
    }

    @Test
    void rejectsRefreshTokenForBusinessApi() {
        MockServerWebExchange exchange =
                exchangeWithBearer(MockServerHttpRequest.get("/api/orders/my-orders"), token("refresh", "CUSTOMER"));
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.filter(exchange, chainThatMarks(chainCalled)).block();

        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        assertFalse(chainCalled.get());
    }

    @Test
    void requiresAdminForAdminApi() {
        MockServerWebExchange exchange =
                exchangeWithBearer(MockServerHttpRequest.get("/api/admin/orders"), token("access", "CUSTOMER"));
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.filter(exchange, chainThatMarks(chainCalled)).block();

        assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());
        assertFalse(chainCalled.get());
    }

    @Test
    void revenueReportsRequireAdminRole() {
        for (String path : new String[]{"/api/admin/revenue/summary", "/api/admin/payments/stats"}) {
            MockServerWebExchange customer =
                    exchangeWithBearer(MockServerHttpRequest.get(path), token("access", "CUSTOMER"));
            AtomicBoolean customerForwarded = new AtomicBoolean(false);
            filter.filter(customer, chainThatMarks(customerForwarded)).block();
            assertEquals(HttpStatus.FORBIDDEN, customer.getResponse().getStatusCode(), path);
            assertFalse(customerForwarded.get(), path);

            MockServerWebExchange anonymous = MockServerWebExchange.from(MockServerHttpRequest.get(path).build());
            AtomicBoolean anonymousForwarded = new AtomicBoolean(false);
            filter.filter(anonymous, chainThatMarks(anonymousForwarded)).block();
            assertEquals(HttpStatus.UNAUTHORIZED, anonymous.getResponse().getStatusCode(), path);

            MockServerWebExchange admin =
                    exchangeWithBearer(MockServerHttpRequest.get(path), token("access", "ADMIN"));
            AtomicBoolean adminForwarded = new AtomicBoolean(false);
            filter.filter(admin, chainThatMarks(adminForwarded)).block();
            assertTrue(adminForwarded.get(), path);
        }
    }

    @Test
    void forwardsIdentityHeadersForAuthenticatedCustomer() {
        MockServerWebExchange exchange =
                exchangeWithBearer(MockServerHttpRequest.get("/api/orders/my-orders"), token("access", "CUSTOMER"));
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();

        filter.filter(exchange, captureExchange(forwarded)).block();

        assertEquals("42", forwarded.get().getRequest().getHeaders().getFirst("X-User-Id"));
        assertEquals("7", forwarded.get().getRequest().getHeaders().getFirst("X-Account-Id"));
        assertEquals("CUSTOMER", forwarded.get().getRequest().getHeaders().getFirst("X-User-Roles"));
    }

    // Chi tiết đơn phía người nhận: phải đăng nhập, và order-service đọc người xem từ X-User-Id.
    @Test
    void receiverOrderDetailNeedsJwtAndForwardsTheCaller() {
        for (String path : List.of("/api/orders/incoming/21", "/api/orders/delegated-to-me/21")) {
            MockServerWebExchange anonymous = MockServerWebExchange.from(MockServerHttpRequest.get(path).build());
            AtomicBoolean anonymousForwarded = new AtomicBoolean(false);
            filter.filter(anonymous, chainThatMarks(anonymousForwarded)).block();
            assertEquals(HttpStatus.UNAUTHORIZED, anonymous.getResponse().getStatusCode(), path);
            assertFalse(anonymousForwarded.get(), path);

            AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
            filter.filter(
                    exchangeWithBearer(MockServerHttpRequest.get(path), token("access", "CUSTOMER")),
                    captureExchange(forwarded)).block();
            assertEquals("42", forwarded.get().getRequest().getHeaders().getFirst("X-User-Id"), path);
        }
    }

    // Trước khi tách prefix, KTV drone vào được cả việc của tủ (lỗ hổng F3.02).
    @Test
    void blocksDroneTechnicianFromLockerTechnicianApi() {
        MockServerWebExchange exchange =
                exchangeWithBearer(
                        MockServerHttpRequest.get("/api/locker-technician/reports"),
                        token("access", "DRONE_TECHNICIAN"));
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.filter(exchange, chainThatMarks(chainCalled)).block();

        assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());
        assertFalse(chainCalled.get());
    }

    // KTV drone được giao thu hồi kiện rơi phải nhận việc/nộp kết quả được; phần còn lại của prefix vẫn chặn.
    @Test
    void allowsDroneTechnicianForDroneRecoveryApi() {
        for (String path : java.util.List.of(
                "/api/locker-technician/drone-recoveries",
                "/api/locker-technician/drone-recoveries/7/actions")) {
            MockServerWebExchange exchange =
                    exchangeWithBearer(MockServerHttpRequest.post(path), token("access", "DRONE_TECHNICIAN"));
            AtomicBoolean chainCalled = new AtomicBoolean(false);

            filter.filter(exchange, chainThatMarks(chainCalled)).block();

            assertTrue(chainCalled.get(), path);
        }
        MockServerWebExchange other =
                exchangeWithBearer(
                        MockServerHttpRequest.get("/api/locker-technician/drone-recoveries-export"),
                        token("access", "DRONE_TECHNICIAN"));
        AtomicBoolean otherCalled = new AtomicBoolean(false);

        filter.filter(other, chainThatMarks(otherCalled)).block();

        assertEquals(HttpStatus.FORBIDDEN, other.getResponse().getStatusCode());
        assertFalse(otherCalled.get());
    }

    @Test
    void allowsLockerTechnicianForLockerTechnicianApi() {
        MockServerWebExchange exchange =
                exchangeWithBearer(
                        MockServerHttpRequest.get("/api/locker-technician/reports"),
                        token("access", "LOCKER_TECHNICIAN"));
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.filter(exchange, chainThatMarks(chainCalled)).block();

        assertTrue(chainCalled.get());
    }

    @Test
    void allowsLockerTechnicianForIotDevices() {
        MockServerWebExchange exchange =
                exchangeWithBearer(
                        MockServerHttpRequest.get("/api/locker-technician/devices"),
                        token("access", "LOCKER_TECHNICIAN"));
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.filter(exchange, chainThatMarks(chainCalled)).block();

        assertTrue(chainCalled.get());
    }

    @Test
    void blocksLockerTechnicianFromDroneFleetApi() {
        MockServerWebExchange exchange =
                exchangeWithBearer(
                        MockServerHttpRequest.get("/api/drone-technician/drones"),
                        token("access", "LOCKER_TECHNICIAN"));
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.filter(exchange, chainThatMarks(chainCalled)).block();

        assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());
        assertFalse(chainCalled.get());
    }

    @Test
    void blocksLockerTechnicianFromDroneDeliveryQueue() {
        MockServerWebExchange exchange =
                exchangeWithBearer(
                        MockServerHttpRequest.get("/api/drone-technician/drone-deliveries"),
                        token("access", "LOCKER_TECHNICIAN"));
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.filter(exchange, chainThatMarks(chainCalled)).block();

        assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());
        assertFalse(chainCalled.get());
    }

    @Test
    void allowsDroneTechnicianForDroneDeliveryQueue() {
        MockServerWebExchange exchange =
                exchangeWithBearer(
                        MockServerHttpRequest.get("/api/drone-technician/drone-deliveries"),
                        token("access", "DRONE_TECHNICIAN"));
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.filter(exchange, chainThatMarks(chainCalled)).block();

        assertTrue(chainCalled.get());
    }

    @Test
    void allowsDroneTechnicianForDroneFleetApi() {
        MockServerWebExchange exchange =
                exchangeWithBearer(
                        MockServerHttpRequest.get("/api/drone-technician/drones"),
                        token("access", "DRONE_TECHNICIAN"));
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.filter(exchange, chainThatMarks(chainCalled)).block();

        assertTrue(chainCalled.get());
    }

    // Lịch bảo trì dùng chung: cả hai KTV đều phải vào được.
    @Test
    void allowsBothTechniciansForSharedScheduleApi() {
        for (String role : new String[] {"LOCKER_TECHNICIAN", "DRONE_TECHNICIAN"}) {
            MockServerWebExchange exchange =
                    exchangeWithBearer(
                            MockServerHttpRequest.get("/api/maintenance/schedules"),
                            token("access", role));
            AtomicBoolean chainCalled = new AtomicBoolean(false);

            filter.filter(exchange, chainThatMarks(chainCalled)).block();

            assertTrue(chainCalled.get(), role + " phải vào được lịch bảo trì dùng chung");
        }
    }

    // KTV tủ chỉ đọc danh sách phiếu bản admin; giao/đóng/gia hạn bản admin chỉ ADMIN.
    @Test
    void lockerTechnicianOnlyReadsAdminReportList() {
        assertForwarded(MockServerHttpRequest.get("/api/admin/lockers/reports"), "LOCKER_TECHNICIAN", true);
        assertForwarded(MockServerHttpRequest.put("/api/admin/lockers/reports/9/assign"), "LOCKER_TECHNICIAN", false);
        assertForwarded(MockServerHttpRequest.put("/api/admin/lockers/reports/9/resolve"), "LOCKER_TECHNICIAN", false);
        assertForwarded(MockServerHttpRequest.put("/api/admin/lockers/reports/9/extend-sla"), "LOCKER_TECHNICIAN", false);
        assertForwarded(MockServerHttpRequest.get("/api/admin/lockers/reports"), "DRONE_TECHNICIAN", false);
        assertForwarded(MockServerHttpRequest.put("/api/admin/lockers/reports/9/assign"), "ADMIN", true);
    }

    // Sửa lịch/đổi KTV phụ trách lịch là việc của ADMIN; KTV vẫn hoàn tất kiểm tra được.
    @Test
    void scheduleEditsNeedAdminButTechniciansCompleteInspections() {
        for (String role : new String[] {"LOCKER_TECHNICIAN", "DRONE_TECHNICIAN"}) {
            assertForwarded(MockServerHttpRequest.put("/api/maintenance/schedules/3"), role, false);
            assertForwarded(MockServerHttpRequest.put("/api/maintenance/schedules/3/assign"), role, false);
            assertForwarded(MockServerHttpRequest.post("/api/maintenance/schedules"), role, true);
            assertForwarded(MockServerHttpRequest.post("/api/maintenance/schedules/3/complete"), role, true);
        }
        assertForwarded(MockServerHttpRequest.put("/api/maintenance/schedules/3/assign"), "ADMIN", true);
    }

    @Test
    void onlyAdminAssignsLockerTechnician() {
        assertForwarded(MockServerHttpRequest.put("/api/admin/lockers/5/technician"), "LOCKER_TECHNICIAN", false);
        assertForwarded(MockServerHttpRequest.put("/api/admin/lockers/5/technician"), "ADMIN", true);
    }

    @Test
    void allowsCustomerToRateResolvedReport() {
        MockServerWebExchange exchange =
                exchangeWithBearer(
                        MockServerHttpRequest.post("/api/lockers/reports/9/rate"), token("access", "CUSTOMER"));
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.filter(exchange, chainThatMarks(chainCalled)).block();

        assertTrue(chainCalled.get());
    }

    @Test
    void allowsCustomerToAddPhotosToOwnReportButNotOtherLockerMutations() {
        MockServerWebExchange photos =
                exchangeWithBearer(
                        MockServerHttpRequest.post("/api/lockers/reports/9/attachments"), token("access", "CUSTOMER"));
        AtomicBoolean photosForwarded = new AtomicBoolean(false);
        filter.filter(photos, chainThatMarks(photosForwarded)).block();
        assertTrue(photosForwarded.get());

        MockServerWebExchange structure =
                exchangeWithBearer(
                        MockServerHttpRequest.post("/api/lockers/9/attachments"), token("access", "CUSTOMER"));
        AtomicBoolean structureForwarded = new AtomicBoolean(false);
        filter.filter(structure, chainThatMarks(structureForwarded)).block();
        assertEquals(HttpStatus.FORBIDDEN, structure.getResponse().getStatusCode());
        assertFalse(structureForwarded.get());
    }

    /// SEC-06: báo ô hỏng trực tiếp (khoá ô, mở phiếu) và đẩy trạng thái thiết bị/ô là việc vận
    /// hành. Khách báo hỏng qua đơn của mình (/api/orders/{id}/report-box-fault).
    @Test
    void boxFaultAndIotStatusPushNeedLockerTechnicianOrAdmin() {
        for (String path : new String[]{"/api/boxes/5/fault", "/api/iot/device-status", "/api/iot/box-status"}) {
            assertForwarded(MockServerHttpRequest.post(path), "CUSTOMER", false);
            assertForwarded(MockServerHttpRequest.post(path), "DRONE_TECHNICIAN", false);
            assertForwarded(MockServerHttpRequest.post(path), "LOCKER_TECHNICIAN", true);
            assertForwarded(MockServerHttpRequest.post(path), "ADMIN", true);
        }
        assertForwarded(MockServerHttpRequest.post("/api/orders/5/report-box-fault"), "CUSTOMER", true);
    }

    @Test
    void onlyActuatorHealthAndInfoArePublic() {
        assertPublicGet("/actuator/health");
        assertPublicGet("/actuator/health/liveness");
        assertPublicGet("/actuator/info");

        MockServerWebExchange exchange =
                MockServerWebExchange.from(MockServerHttpRequest.post("/actuator/gateway/routes/x").build());
        AtomicBoolean chainCalled = new AtomicBoolean(false);
        filter.filter(exchange, chainThatMarks(chainCalled)).block();
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        assertFalse(chainCalled.get());
    }

    @Test
    void keepsOpenApiAndSwaggerUiPublic() {
        assertPublicGet("/v3/api-docs");
        assertPublicGet("/v3/api-docs/order-service");
        assertPublicGet("/swagger-ui/index.html");
    }

    @Test
    void keepsPromotionCatalogPublicButVoucherWalletProtected() {
        assertPublicGet("/api/promotions/active");
        assertPublicGet("/api/promotions/validate/SUMMER20");

        MockServerWebExchange exchange =
                MockServerWebExchange.from(MockServerHttpRequest.get("/api/promotions/vouchers/my").build());
        AtomicBoolean chainCalled = new AtomicBoolean(false);
        filter.filter(exchange, chainThatMarks(chainCalled)).block();
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        assertFalse(chainCalled.get());
    }

    @Test
    void allowsKioskUnlockEndpointsWithoutJwtButKeepsOtherIotProtected() {
        for (String path :
                new String[]{
                        "/api/iot/verify-pin", "/api/iot/verify-access", "/api/iot/unlock", "/api/iot/unlock-with-code",
                        "/api/iot/confirm-drop-with-code", "/api/iot/end-rental-with-code",
                        "/api/iot/overdue-fee/checkout", "/api/iot/overdue-fee/status", "/api/iot/overdue-fee/simulate"
                }) {
            MockServerWebExchange exchange =
                    MockServerWebExchange.from(MockServerHttpRequest.post(path).build());
            AtomicBoolean chainCalled = new AtomicBoolean(false);
            filter.filter(exchange, chainThatMarks(chainCalled)).block();
            assertTrue(chainCalled.get(), path + " should be public for the kiosk");
        }

        MockServerWebExchange exchange =
                MockServerWebExchange.from(MockServerHttpRequest.post("/api/iot/pickup").build());
        AtomicBoolean chainCalled = new AtomicBoolean(false);
        filter.filter(exchange, chainThatMarks(chainCalled)).block();
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        assertFalse(chainCalled.get());
    }

    /// Pi tải khoá công khai kiểm mã mở ô qua Bluetooth không cần JWT; xin mã và cấp quyền thì cần.
    @Test
    void blePublicKeyIsPublicButTokenAndGrantsAreNot() {
        assertPublicGet("/api/iot/ble/public-key");

        for (MockServerHttpRequest.BaseBuilder<?> request : List.<MockServerHttpRequest.BaseBuilder<?>>of(
                MockServerHttpRequest.post("/api/iot/ble/public-key"),
                MockServerHttpRequest.post("/api/iot/ble-test/lockers/7/boxes/3/token"),
                MockServerHttpRequest.post("/api/iot/ble/orders/21/token"),
                MockServerHttpRequest.get("/api/iot/ble-test/lockers"))) {
            MockServerWebExchange exchange = MockServerWebExchange.from(request.build());
            AtomicBoolean chainCalled = new AtomicBoolean(false);
            filter.filter(exchange, chainThatMarks(chainCalled)).block();
            assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
            assertFalse(chainCalled.get());
        }

        MockServerWebExchange customerToken = exchangeWithBearer(
                MockServerHttpRequest.post("/api/iot/ble-test/lockers/7/boxes/3/token"), token("access", "CUSTOMER"));
        AtomicBoolean tokenForwarded = new AtomicBoolean(false);
        filter.filter(customerToken, chainThatMarks(tokenForwarded)).block();
        assertTrue(tokenForwarded.get(), "customer may ask for a BLE token; iot-service checks the grant");

        MockServerWebExchange orderToken = exchangeWithBearer(
                MockServerHttpRequest.post("/api/iot/ble/orders/21/token"), token("access", "CUSTOMER"));
        AtomicBoolean orderTokenForwarded = new AtomicBoolean(false);
        filter.filter(orderToken, chainThatMarks(orderTokenForwarded)).block();
        assertTrue(orderTokenForwarded.get(), "customer asks for a BLE token of an order; order-service checks access");

        MockServerWebExchange customerGrant = exchangeWithBearer(
                MockServerHttpRequest.post("/api/admin/iot/ble-test/lockers/7/users"), token("access", "CUSTOMER"));
        AtomicBoolean grantForwarded = new AtomicBoolean(false);
        filter.filter(customerGrant, chainThatMarks(grantForwarded)).block();
        assertEquals(HttpStatus.FORBIDDEN, customerGrant.getResponse().getStatusCode());
        assertFalse(grantForwarded.get());
    }

    /// F1-G29 — Pi trên drone tải hộp đen bằng chữ ký HMAC (order-service kiểm), không có JWT: chỉ POST đúng đường
    /// tải lên là công khai; trang admin xem hộp đen vẫn cần ADMIN.
    @Test
    void droneFlightLogUploadIsPublicButAdminViewsAreNot() {
        MockServerWebExchange upload =
                MockServerWebExchange.from(MockServerHttpRequest.post("/api/drone-flight-logs").build());
        AtomicBoolean uploadForwarded = new AtomicBoolean(false);
        filter.filter(upload, chainThatMarks(uploadForwarded)).block();
        assertTrue(uploadForwarded.get(), "drone upload carries no JWT; order-service checks the HMAC signature");

        for (MockServerHttpRequest.BaseBuilder<?> request : List.<MockServerHttpRequest.BaseBuilder<?>>of(
                MockServerHttpRequest.get("/api/drone-flight-logs"),
                MockServerHttpRequest.post("/api/drone-flight-logs/1"),
                MockServerHttpRequest.get("/api/admin/drone-flight-logs"),
                MockServerHttpRequest.get("/api/admin/drone-flight-logs/1/files/tlog"))) {
            MockServerWebExchange exchange = MockServerWebExchange.from(request.build());
            AtomicBoolean chainCalled = new AtomicBoolean(false);
            filter.filter(exchange, chainThatMarks(chainCalled)).block();
            assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
            assertFalse(chainCalled.get());
        }

        MockServerWebExchange customer = exchangeWithBearer(
                MockServerHttpRequest.get("/api/admin/drone-flight-logs"), token("access", "CUSTOMER"));
        AtomicBoolean customerForwarded = new AtomicBoolean(false);
        filter.filter(customer, chainThatMarks(customerForwarded)).block();
        assertEquals(HttpStatus.FORBIDDEN, customer.getResponse().getStatusCode());
        assertFalse(customerForwarded.get());
    }

    /// Webhook và trang quay về của SePay không mang JWT nên phải mở; đường VNPay/MoMo đã gỡ
    /// (ngừng hỗ trợ) nên không còn công khai — gọi không token ⇒ 401, không tới payment-service.
    @Test
    void onlySepayPaymentCallbacksArePublic() {
        assertPublicGet("/payments/sepay/callback");
        assertPublicGet("/api/payments/sepay/return");
        assertPublicGet("/api/payments/sepay/pay");
        MockServerWebExchange webhook =
                MockServerWebExchange.from(MockServerHttpRequest.post("/api/payments/sepay/webhook").build());
        AtomicBoolean webhookForwarded = new AtomicBoolean(false);
        filter.filter(webhook, chainThatMarks(webhookForwarded)).block();
        assertTrue(webhookForwarded.get());

        for (String path : new String[]{
                "/api/payments/vnpay/return", "/api/payments/vnpay/ipn", "/payments/vnpay/callback",
                "/api/payments/momo/return", "/api/payments/momo/callback"}) {
            MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get(path).build());
            AtomicBoolean chainCalled = new AtomicBoolean(false);
            filter.filter(exchange, chainThatMarks(chainCalled)).block();
            assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode(), path);
            assertFalse(chainCalled.get(), path);
        }
    }

    @Test
    void keepsCatalogueGetPublicButRequiresJwtForCatalogueMutation() {
        assertPublicGet("/api/lockers/2/layout");

        MockServerWebExchange exchange =
                MockServerWebExchange.from(MockServerHttpRequest.post("/api/lockers").build());
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.filter(exchange, chainThatMarks(chainCalled)).block();

        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        assertFalse(chainCalled.get());
    }

    @Test
    void publicSettingsAreAnonymousButAdminSettingsNeedAdmin() {
        assertPublicGet("/api/settings/order/public");

        MockServerWebExchange anonymousAdmin =
                MockServerWebExchange.from(MockServerHttpRequest.get("/api/admin/settings/order").build());
        AtomicBoolean anonymousForwarded = new AtomicBoolean(false);
        filter.filter(anonymousAdmin, chainThatMarks(anonymousForwarded)).block();
        assertEquals(HttpStatus.UNAUTHORIZED, anonymousAdmin.getResponse().getStatusCode());
        assertFalse(anonymousForwarded.get());

        MockServerWebExchange customerAdmin = exchangeWithBearer(
                MockServerHttpRequest.put("/api/admin/settings/order"), token("access", "CUSTOMER"));
        AtomicBoolean customerForwarded = new AtomicBoolean(false);
        filter.filter(customerAdmin, chainThatMarks(customerForwarded)).block();
        assertEquals(HttpStatus.FORBIDDEN, customerAdmin.getResponse().getStatusCode());
        assertFalse(customerForwarded.get());

        MockServerWebExchange notPublic =
                MockServerWebExchange.from(MockServerHttpRequest.get("/api/settings/order/public/../x").build());
        AtomicBoolean notPublicForwarded = new AtomicBoolean(false);
        filter.filter(notPublic, chainThatMarks(notPublicForwarded)).block();
        assertFalse(notPublicForwarded.get());
    }

    @Test
    void lockedAccountTokenIsRejectedWith401() {
        filter = newFilter(checkerReturning(false));
        MockServerWebExchange exchange =
                exchangeWithBearer(MockServerHttpRequest.get("/api/orders/my-orders"), token("access", "CUSTOMER"));
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.filter(exchange, chainThatMarks(chainCalled)).block();

        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        assertFalse(chainCalled.get());
    }

    @Test
    void activeAccountTokenIsForwardedWithUserHeaders() {
        filter = newFilter(checkerReturning(true));
        MockServerWebExchange exchange =
                exchangeWithBearer(MockServerHttpRequest.get("/api/orders/my-orders"), token("access", "CUSTOMER"));
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();

        filter.filter(exchange, captureExchange(forwarded)).block();

        assertNotNull(forwarded.get());
        assertEquals("42", forwarded.get().getRequest().getHeaders().getFirst("X-User-Id"));
        assertEquals("7", forwarded.get().getRequest().getHeaders().getFirst("X-Account-Id"));
    }

    @Test
    void publicPathDropsClientSuppliedUserHeaders() {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/stores")
                .header("X-User-Id", "1")
                .header("X-Account-Id", "1")
                .header("X-User-Roles", "ADMIN")
                .build());
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();

        filter.filter(exchange, captureExchange(forwarded)).block();

        HttpHeaders headers = forwarded.get().getRequest().getHeaders();
        assertNull(headers.getFirst("X-User-Id"));
        assertNull(headers.getFirst("X-Account-Id"));
        assertNull(headers.getFirst("X-User-Roles"));
    }

    @Test
    void publicPathTreatsLockedAccountAsAnonymous() {
        filter = newFilter(checkerReturning(false));
        MockServerWebExchange exchange =
                exchangeWithBearer(MockServerHttpRequest.get("/api/stores"), token("access", "CUSTOMER"));
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();

        filter.filter(exchange, captureExchange(forwarded)).block();

        assertNotNull(forwarded.get());
        assertNull(forwarded.get().getRequest().getHeaders().getFirst("X-User-Id"));
    }

    // Đăng nhập kiosk bằng QR: kiosk tạo/poll phiên không cần JWT; bước xác nhận của app khách chỉ có
    // X-User-Id khi gửi kèm access token hợp lệ (auth-service từ chối khi thiếu header).
    @Test
    void kioskQrLoginIsPublicButConfirmCarriesIdentityOnlyFromToken() {
        assertPublicGet("/api/auth/kiosk/qr-sessions/abc");

        MockServerWebExchange spoofed = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/auth/kiosk/qr-sessions/abc/confirm").header("X-User-Id", "1").build());
        AtomicReference<ServerWebExchange> anonymous = new AtomicReference<>();
        filter.filter(spoofed, captureExchange(anonymous)).block();
        assertNull(anonymous.get().getRequest().getHeaders().getFirst("X-User-Id"));

        MockServerWebExchange signedIn = exchangeWithBearer(
                MockServerHttpRequest.post("/api/auth/kiosk/qr-sessions/abc/confirm"), token("access", "CUSTOMER"));
        AtomicReference<ServerWebExchange> customer = new AtomicReference<>();
        filter.filter(signedIn, captureExchange(customer)).block();
        assertEquals("42", customer.get().getRequest().getHeaders().getFirst("X-User-Id"));
    }

    @Test
    void allowsPublicGetNotificationSseStreamWithoutJwtAndBlocksPrivateOrPost() {
        assertPublicGet("/api/notifications/public/lockers/7/events");

        MockServerWebExchange privateNotifs =
                MockServerWebExchange.from(MockServerHttpRequest.get("/api/notifications").build());
        AtomicBoolean privateCalled = new AtomicBoolean(false);
        filter.filter(privateNotifs, chainThatMarks(privateCalled)).block();
        assertEquals(HttpStatus.UNAUTHORIZED, privateNotifs.getResponse().getStatusCode());
        assertFalse(privateCalled.get());

        MockServerWebExchange publicPost = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/notifications/public/lockers/7/events").build());
        AtomicBoolean postCalled = new AtomicBoolean(false);
        filter.filter(publicPost, chainThatMarks(postCalled)).block();
        assertEquals(HttpStatus.UNAUTHORIZED, publicPost.getResponse().getStatusCode());
        assertFalse(postCalled.get());
    }

    private JwtGatewayFilter newFilter(AccountStatusChecker checker) {
        JwtGatewayFilter created = new JwtGatewayFilter(new MockEnvironment(), checker);
        ReflectionTestUtils.setField(created, "secret", SECRET);
        created.init();
        return created;
    }

    private static AccountStatusChecker checkerReturning(boolean active) {
        return new AccountStatusChecker(
                id -> Mono.just(active), true, Duration.ofSeconds(30), Duration.ofSeconds(1), Clock.systemUTC());
    }

    private void assertPublicGet(String path) {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get(path).build());
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.filter(exchange, chainThatMarks(chainCalled)).block();

        assertTrue(chainCalled.get());
    }

    private void assertForwarded(MockServerHttpRequest.BaseBuilder<?> request, String role, boolean expected) {
        MockServerWebExchange exchange = exchangeWithBearer(request, token("access", role));
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.filter(exchange, chainThatMarks(chainCalled)).block();

        String call = exchange.getRequest().getMethod() + " " + exchange.getRequest().getPath() + " as " + role;
        assertEquals(expected, chainCalled.get(), call);
        if (!expected) {
            assertEquals(HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode(), call);
        }
    }

    private MockServerWebExchange exchangeWithBearer(MockServerHttpRequest.BaseBuilder<?> request, String token) {
        return MockServerWebExchange.from(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token).build());
    }

    private GatewayFilterChain chainThatMarks(AtomicBoolean called) {
        return exchange -> {
            called.set(true);
            return Mono.empty();
        };
    }

    private GatewayFilterChain captureExchange(AtomicReference<ServerWebExchange> forwarded) {
        return exchange -> {
            forwarded.set(exchange);
            return Mono.empty();
        };
    }

    private String token(String tokenUse, String... roles) {
        Instant now = Instant.now();
        SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        return Jwts.builder()
                .subject("42")
                .claim("accountId", 7L)
                .claim("roles", List.of(roles))
                .claim("tokenUse", tokenUse)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(3600)))
                .signWith(key)
                .compact();
    }
}
