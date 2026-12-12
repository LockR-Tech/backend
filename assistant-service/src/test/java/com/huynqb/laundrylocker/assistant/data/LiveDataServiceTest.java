package com.huynqb.laundrylocker.assistant.data;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.huynqb.laundrylocker.assistant.data.DataTool.Param;
import com.huynqb.laundrylocker.assistant.orders.OrderContextService;
import com.huynqb.laundrylocker.assistant.provider.AnswerGenerator.ContextDocument;
import com.huynqb.laundrylocker.assistant.provider.AnswerGenerator.LiveData;
import com.huynqb.laundrylocker.assistant.provider.AnswerGenerator.ToolOutput;
import com.huynqb.laundrylocker.assistant.provider.AnswerGenerator.ToolSpec;
import com.huynqb.laundrylocker.assistant.settings.AssistantRules;
import com.huynqb.laundrylocker.assistant.settings.AssistantSettingsCatalog;
import com.huynqb.laundrylocker.common.settings.BusinessSettings;
import org.junit.jupiter.api.Test;
import org.springframework.util.MultiValueMap;

import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/// Công cụ tra dữ liệu theo vai trò (F4-G12): đúng API của vai trò, đúng người hỏi, tham số được kiểm.
class LiveDataServiceTest {

    private static final long USER = 42L;

    private record Call(String service, String path, MultiValueMap<String, String> query, Map<String, String> headers) {
    }

    private final List<Call> calls = new ArrayList<>();
    private String body = "{\"success\":true,\"data\":[]}";
    private RuntimeException failure;
    private final OrderContextService orders = mock(OrderContextService.class);

    private final ServiceCaller caller = (service, path, query, headers) -> {
        calls.add(new Call(service, path, query, headers));
        if (failure != null) {
            throw failure;
        }
        return body;
    };

    private LiveData tools(String role) {
        AssistantRules rules = new AssistantRules(
                BusinessSettings.inMemory("assistant", new AssistantSettingsCatalog(), new HashMap<>()));
        return new LiveDataService(caller, orders, rules, new ObjectMapper(), ZoneOffset.UTC)
                .forAsker(USER, 7L, role).orElseThrow();
    }

    /// Bất biến an toàn: mỗi vai trò chỉ gọi API thuộc tiền tố gateway cho phép vai trò đó.
    @Test
    void everyToolStaysInsideItsRolesApiPrefixes() {
        Map<String, List<String>> allowed = Map.of(
                "CUSTOMER", List.of("/api/orders/", "/api/payments/my-", "/api/lockers", "/api/loyalty/",
                        "/api/wallet/", "/api/promotions/", "/api/notifications", "/api/stores", "/api/user/",
                        "/api/settings/"),
                // `/api/settings/{scope}/public` công khai, không cần đăng nhập — mọi vai trò đọc được.
                "LOCKER_TECHNICIAN", List.of("/api/locker-technician/", "/api/maintenance/", "/api/settings/"),
                // Gateway cho KTV drone vào /api/locker-technician/drone-recoveries (thu hồi kiện được giao).
                "DRONE_TECHNICIAN", List.of("/api/drone-technician/", "/api/maintenance/",
                        "/api/locker-technician/drone-recoveries", "/api/settings/"),
                // Trang Điều khiển tủ của web admin gọi thẳng API tủ (gateway: ADMIN gồm mọi vai trò).
                "ADMIN", List.of("/api/admin/", "/api/locker-technician/cabinet/"));
        for (DataTool tool : DataToolCatalog.all()) {
            if (DataTool.ORDER_CONTEXT.equals(tool.service())) {
                assertEquals("CUSTOMER", tool.role());
                continue;
            }
            assertTrue(allowed.get(tool.role()).stream().anyMatch(tool.path()::startsWith),
                    tool.name() + " → " + tool.path());
        }
        // Khách không tra theo id người dùng; tra theo id đơn / phiếu / sự cố chỉ qua các API đã kiểm
        // (đọc code) là service tự chặn người không phải chủ / người tham gia.
        Set<String> ownershipChecked = Set.of(
                "/api/orders/{orderId}/timeline",            // OrderAccess.requireParticipant
                "/api/orders/{orderId}/drone-delivery",      // DroneDeliveryQueryService.get: ORDER_FORBIDDEN
                "/api/lockers/reports/{reportId}",           // LockerService.assertReporter
                "/api/lockers/reports/{reportId}/logs",      // LockerService.assertReporter
                "/api/orders/drone-incidents/{incidentId}",  // DroneParcelIncidentService.assertCanView
                "/api/lockers/{lockerId}/boxes/available",   // danh sách ô trống công khai
                "/api/promotions/validate/{code}",           // chỉ kiểm mã, readOnly
                "/api/orders/{orderId}/drone-delivery/weather", // DroneDeliveryQueryService.get: ORDER_FORBIDDEN
                "/api/settings/{scope}/public");             // quy tắc công khai, scope trong danh sách cố định
        DataToolCatalog.forRole("CUSTOMER").forEach(tool -> {
            tool.params().forEach(param ->
                    assertFalse(param.name().toLowerCase().contains("user") || param.name().equals("id"),
                            tool.name() + "." + param.name()));
            if (tool.params().stream().anyMatch(Param::inPath)) {
                assertTrue(ownershipChecked.contains(tool.path()), tool.name() + " → " + tool.path());
            }
        });
    }

    @Test
    void pathTextCannotEscapeToAnotherApi() {
        LiveData customer = tools("CUSTOMER");
        LiveData admin = tools("ADMIN");

        ToolOutput traversal = customer.call("check_voucher", Map.of("code", "../../admin/orders"));
        ToolOutput query = customer.call("check_voucher", Map.of("code", "A?x=1"));
        ToolOutput badView = admin.call("admin_revenue_report", Map.of("view", "../users"));
        ToolOutput missingCategory = admin.call("admin_drone_comm_logs", Map.of());
        customer.call("check_voucher", Map.of("code", "GIAM20", "orderTotal", 150000));
        admin.call("admin_flight_control", Map.of("view", "blocks/summary", "hours", 24));

        assertTrue(traversal.error());
        assertTrue(query.error());
        assertTrue(badView.error());
        assertTrue(missingCategory.error());
        assertEquals(2, calls.size());
        assertEquals("/api/promotions/validate/GIAM20", calls.get(0).path());
        assertEquals(List.of("150000"), calls.get(0).query().get("orderTotal"));
        assertEquals("/api/admin/drone-flight-control/blocks/summary", calls.get(1).path());
    }

    @Test
    void toolNamesAreUniqueAndValid() {
        List<String> names = DataToolCatalog.all().stream().map(DataTool::name).toList();
        assertEquals(names.size(), names.stream().distinct().count());
        names.forEach(name -> assertTrue(name.matches("[a-z_]{1,64}"), name));
    }

    @Test
    void unknownRoleHasNoTools() {
        AssistantRules rules = new AssistantRules(
                BusinessSettings.inMemory("assistant", new AssistantSettingsCatalog(), new HashMap<>()));
        LiveDataService service = new LiveDataService(caller, orders, rules, new ObjectMapper(), ZoneOffset.UTC);

        assertTrue(service.forAsker(USER, null, null).isEmpty());
        assertTrue(service.forAsker(USER, null, "STAFF").isEmpty());
    }

    @Test
    void sendsOnlyTheActiveRoleAndTheAskersId() {
        LiveData live = tools("LOCKER_TECHNICIAN");
        assertTrue(live.tools().stream().map(ToolSpec::name).allMatch(name -> name.startsWith("ktv_")));
        assertEquals(3, live.maxRounds());

        ToolOutput output = live.call("ktv_reports", Map.of("mine", true));

        assertFalse(output.error());
        Call call = calls.get(0);
        assertEquals("locker-service", call.service());
        assertEquals("/api/locker-technician/reports", call.path());
        assertEquals(List.of("true"), call.query().get("mine"));
        assertEquals(Map.of("X-User-Id", "42", "X-User-Roles", "LOCKER_TECHNICIAN", "X-Account-Id", "7"),
                call.headers());
    }

    @Test
    void fillsPathParametersFixedQueryAndPageSize() {
        LiveData live = tools("DRONE_TECHNICIAN");

        live.call("drone_flights", Map.of("droneUnitId", 15, "size", 500, "ignored", "x"));
        live.call("drone_schedules", Map.of());

        assertEquals("/api/drone-technician/drone-orders/drones/15/flights", calls.get(0).path());
        assertEquals(List.of("50"), calls.get(0).query().get("size"), "size is capped");
        assertNull(calls.get(0).query().get("ignored"));
        assertEquals(List.of("true"), calls.get(1).query().get("mine"));
        assertEquals(List.of("DRONE"), calls.get(1).query().get("target"));
    }

    @Test
    void customerSeesOnlyTheirOwnMoneyVouchersAndNotifications() {
        LiveData live = tools("CUSTOMER");

        live.call("my_spending", Map.of("period", "MONTH"));
        live.call("my_vouchers", Map.of());
        live.call("my_notifications", Map.of());
        ToolOutput badPeriod = live.call("my_spending", Map.of("period", "WEEK"));

        assertEquals("payment-service", calls.get(0).service());
        assertEquals("/api/wallet/spending-stats", calls.get(0).path());
        assertEquals(List.of("MONTH"), calls.get(0).query().get("period"));
        assertEquals("/api/promotions/vouchers/my", calls.get(1).path());
        assertEquals("notification-service", calls.get(2).service());
        calls.forEach(call -> assertEquals(
                Map.of("X-User-Id", "42", "X-User-Roles", "CUSTOMER", "X-Account-Id", "7"), call.headers()));
        assertTrue(badPeriod.error());
        assertEquals(3, calls.size());
    }

    @Test
    void settingsToolsCallTheServiceThatOwnsTheScope() {
        tools("ADMIN").call("admin_settings", Map.of("scope", "iot"));
        tools("ADMIN").call("admin_settings_audits", Map.of("scope", "assistant"));
        tools("CUSTOMER").call("public_rules", Map.of("scope", "locker"));
        tools("LOCKER_TECHNICIAN").call("ktv_rules", Map.of("scope", "order"));
        ToolOutput badScope = tools("DRONE_TECHNICIAN").call("drone_rules", Map.of("scope", "../admin"));

        assertEquals("iot-service", calls.get(0).service());
        assertEquals("/api/admin/settings/iot", calls.get(0).path());
        assertEquals("assistant-service", calls.get(1).service());
        assertEquals("/api/admin/settings/assistant/audits", calls.get(1).path());
        assertEquals("locker-service", calls.get(2).service());
        assertEquals("/api/settings/locker/public", calls.get(2).path());
        assertEquals("order-service", calls.get(3).service());
        assertTrue(badScope.error());
        assertEquals(4, calls.size());
        assertEquals(DataTool.SETTINGS_SCOPES.length, DataTool.SETTINGS_SERVICES.size());
    }

    @Test
    void invalidParametersNeverReachTheService() {
        LiveData live = tools("ADMIN");

        ToolOutput missing = live.call("admin_order_detail", Map.of());
        ToolOutput badEnum = live.call("admin_search_orders", Map.of("type", "HACK"));
        ToolOutput badNumber = live.call("admin_order_detail", Map.of("id", "1 OR 1=1"));
        ToolOutput unknown = live.call("ktv_reports", Map.of());

        assertTrue(missing.error());
        assertTrue(badEnum.error());
        assertTrue(badNumber.error());
        assertTrue(unknown.error());
        assertTrue(calls.isEmpty());
    }

    @Test
    void defaultPageSizeIsSentForPagedSearches() {
        tools("ADMIN").call("admin_search_orders", Map.of("q", "ORD-20261205-AB12", "from", "2026-12-01"));

        MultiValueMap<String, String> query = calls.get(0).query();
        assertEquals(List.of("ORD-20261205-AB12"), query.get("q"));
        assertEquals(List.of("2026-12-01"), query.get("from"));
        assertEquals(List.of("20"), query.get("size"));
    }

    @Test
    void serviceErrorsBecomeToolErrors() {
        LiveData live = tools("ADMIN");
        failure = new ServiceCaller.ServiceCallException(403, "{\"success\":false,\"message\":\"Forbidden\"}", null);
        ToolOutput forbidden = live.call("admin_dashboard", Map.of());
        failure = new ServiceCaller.ServiceCallException(404, "{\"success\":false,\"message\":\"Order 9 not found\"}",
                null);
        ToolOutput notFound = live.call("admin_order_detail", Map.of("id", 9));
        failure = null;
        body = "{\"success\":false,\"message\":\"x\",\"data\":null}";
        ToolOutput unsuccessful = live.call("admin_dashboard", Map.of());

        assertTrue(forbidden.error());
        assertTrue(forbidden.content().contains("không được xem"));
        assertTrue(notFound.error());
        assertTrue(notFound.content().contains("Order 9 not found"));
        assertTrue(unsuccessful.error());
    }

    @Test
    void customerOrdersReuseTheOrderDocument() {
        when(orders.load(eq(USER), anyString())).thenReturn(Optional.of(new ContextDocument(
                "Đơn hàng của bạn", "Dữ liệu lúc 10:00 05/12/2026 (giờ Việt Nam)", "1. Mã đơn ORD-1")));

        ToolOutput output = tools("CUSTOMER").call("my_orders", Map.of("question", "ORD-1 sao rồi?"));

        assertTrue(output.content().contains("ORD-1"));
        verify(orders).load(USER, "ORD-1 sao rồi?");
        assertTrue(calls.isEmpty());
    }

    @Test
    void customerCanReadLivePublicRefundAndOrderPolicyRules() {
        body = "{\"success\":true,\"data\":{\"app.payment.refund-rate-user-cancel\":80,\"app.payment.refund-max-days\":10}}";

        ToolOutput paymentOut = tools("CUSTOMER").call("payment_refund_rules", Map.of());
        ToolOutput orderOut = tools("CUSTOMER").call("order_policy_rules", Map.of());

        assertFalse(paymentOut.error());
        assertFalse(orderOut.error());
        assertTrue(paymentOut.content().contains("app.payment.refund-rate-user-cancel"));
        assertEquals("payment-service", calls.get(0).service());
        assertEquals("/api/settings/payment/public", calls.get(0).path());
        assertEquals("order-service", calls.get(1).service());
        assertEquals("/api/settings/order/public", calls.get(1).path());
    }
}
