package com.huynqb.laundrylocker.iot.service;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.iot.client.LockerClient;
import com.huynqb.laundrylocker.iot.client.OrderClient;
import com.huynqb.laundrylocker.iot.client.PaymentClient;
import com.huynqb.laundrylocker.iot.dto.KioskOvertimeView;
import com.huynqb.laundrylocker.iot.dto.KioskPaymentView;
import com.huynqb.laundrylocker.iot.dto.OrderLookupResponse;
import com.huynqb.laundrylocker.iot.dto.OverdueFeeRequest;
import com.huynqb.laundrylocker.iot.repository.AccessAttemptRepository;
import com.huynqb.laundrylocker.iot.repository.BoxAccessLogRepository;
import com.huynqb.laundrylocker.iot.repository.BoxHardwareStatusRepository;
import com.huynqb.laundrylocker.iot.repository.DeviceStatusRepository;
import com.huynqb.laundrylocker.iot.repository.GatewayDeviceRepository;
import com.huynqb.laundrylocker.iot.settings.TestIotRules;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/// F2-G19 — trả phí quá hạn tại kiosk bằng mã lấy hàng.
@ExtendWith(MockitoExtension.class)
class KioskOverdueFeeServiceTest {

    static final long LOCKER = 7L;
    static final long ORDER = 51L;
    static final long OWNER = 44L;

    @Mock DeviceStatusRepository repository;
    @Mock BoxAccessLogRepository accessLogRepository;
    @Mock BoxHardwareStatusRepository boxHardwareStatusRepository;
    @Mock AccessAttemptRepository accessAttemptRepository;
    @Mock org.springframework.amqp.rabbit.core.RabbitTemplate rabbitTemplate;
    @Mock OrderClient orderClient;
    @Mock LockerClient lockerClient;
    @Mock LockerMqttService lockerMqttService;
    @Mock GatewayDeviceRepository gatewayDeviceRepository;
    @Mock PaymentClient paymentClient;

    KioskOverdueFeeService service;

    @BeforeEach
    void setUp() {
        IotService iotService = new IotService(
                repository, accessLogRepository, boxHardwareStatusRepository, accessAttemptRepository,
                rabbitTemplate, orderClient, lockerClient, lockerMqttService, TestIotRules.defaults(),
                gatewayDeviceRepository, new CodeGuessGuard(TestIotRules.defaults()));
        service = new KioskOverdueFeeService(iotService, orderClient, paymentClient);
    }

    private static OrderLookupResponse order(Long lockerId, String status, String blockReason) {
        return new OrderLookupResponse(ORDER, OWNER, lockerId, 9001L, 9002L, status, "112233", null,
                "SEND", "UNPAID", LocalDateTime.now().minusDays(2), blockReason);
    }

    private static OverdueFeeRequest request() {
        return new OverdueFeeRequest(LOCKER, "112233");
    }

    @Test
    void checkoutAssessesFeeAndCreatesVietQrInTheOwnersName() {
        when(orderClient.getByAccess("112233"))
                .thenReturn(ApiResponse.ok(order(LOCKER, "STORING", "OVERTIME_FEE_UNPAID")));
        when(orderClient.kioskOvertime(ORDER)).thenReturn(ApiResponse.ok(new KioskOvertimeView(
                ORDER, "ORD-1", new BigDecimal("24000"), new BigDecimal("24000"), "UNPAID", "OVERTIME_FEE_UNPAID")));
        when(paymentClient.checkout(any(), eq(OWNER))).thenReturn(ApiResponse.ok(new KioskPaymentView(
                301L, ORDER, "REF-301", new BigDecimal("24000"), "https://qr.example/img.png", null,
                "PAY-51-ORD-1", "PENDING")));

        Map<String, Object> result = service.checkout(request(), "10.0.0.5");

        assertEquals(true, result.get("accepted"));
        assertEquals(false, result.get("paid"));
        assertEquals(301L, result.get("paymentId"));
        assertEquals(new BigDecimal("24000"), result.get("amount"));
        assertEquals("https://qr.example/img.png", result.get("qrCodeUrl"));
        assertFalse(result.containsKey("pinCode"), "kiosk never receives the order's code back");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> body = ArgumentCaptor.forClass(Map.class);
        verify(paymentClient).checkout(body.capture(), eq(OWNER));
        assertEquals(ORDER, body.getValue().get("orderId"));
        assertEquals("SEPAY", body.getValue().get("method"));
        assertFalse(body.getValue().containsKey("amount"), "the amount comes from the order, not the kiosk");
    }

    @Test
    void codeOfAnotherCabinetIsRejectedLikeAWrongCode() {
        when(orderClient.getByAccess("112233"))
                .thenReturn(ApiResponse.ok(order(9L, "STORING", "OVERTIME_FEE_UNPAID")));

        Map<String, Object> result = service.checkout(request(), "10.0.0.5");

        assertEquals(false, result.get("accepted"));
        assertEquals("Mã không hợp lệ hoặc đã hết hạn", result.get("message"));
        verify(orderClient, never()).kioskOvertime(anyLong());
        verify(paymentClient, never()).checkout(any(), any());
    }

    @Test
    void orderWithoutAnOverdueFeeIsNotCharged() {
        when(orderClient.getByAccess("112233")).thenReturn(ApiResponse.ok(order(LOCKER, "STORING", null)));

        Map<String, Object> result = service.checkout(request(), "10.0.0.5");

        assertEquals(false, result.get("accepted"));
        assertEquals(KioskOverdueFeeService.NO_OVERDUE_FEE, result.get("reasonCode"));
        verify(orderClient, never()).kioskOvertime(anyLong());
        verify(paymentClient, never()).checkout(any(), any());
    }

    @Test
    void feeAlreadyCoveredAfterAssessmentSkipsCheckout() {
        when(orderClient.getByAccess("112233"))
                .thenReturn(ApiResponse.ok(order(LOCKER, "STORING", "OVERTIME_FEE_UNPAID")));
        when(orderClient.kioskOvertime(ORDER)).thenReturn(ApiResponse.ok(new KioskOvertimeView(
                ORDER, "ORD-1", BigDecimal.ZERO, BigDecimal.ZERO, "PAID", null)));

        Map<String, Object> result = service.checkout(request(), "10.0.0.5");

        assertEquals(true, result.get("paid"));
        verify(paymentClient, never()).checkout(any(), any());
    }

    @Test
    void statusTurnsPaidOnceTheCodeOpensAgain() {
        when(orderClient.getByAccess("112233"))
                .thenReturn(ApiResponse.ok(order(LOCKER, "STORING", "OVERTIME_FEE_UNPAID")))
                .thenReturn(ApiResponse.ok(order(LOCKER, "STORING", null)));

        Map<String, Object> waiting = service.status(request(), "10.0.0.5");
        Map<String, Object> done = service.status(request(), "10.0.0.5");

        assertEquals(false, waiting.get("paid"));
        assertNull(waiting.get("message"));
        assertEquals(true, done.get("paid"));
    }

    @Test
    void statusStopsWhenTheOrderIsBlockedForAnotherReason() {
        when(orderClient.getByAccess("112233"))
                .thenReturn(ApiResponse.ok(order(LOCKER, "STORING", "BOX_INCIDENT_OPEN")));

        Map<String, Object> result = service.status(request(), "10.0.0.5");

        assertEquals(false, result.get("paid"));
        assertEquals("BOX_INCIDENT_OPEN", result.get("reasonCode"));
        assertTrue(String.valueOf(result.get("message")).contains("kỹ thuật viên"));
    }

    @Test
    void simulateUsesThePaymentOfThisOrderOnly() {
        when(orderClient.getByAccess("112233"))
                .thenReturn(ApiResponse.ok(order(LOCKER, "STORING", "OVERTIME_FEE_UNPAID")));
        when(paymentClient.checkout(any(), eq(OWNER))).thenReturn(ApiResponse.ok(new KioskPaymentView(
                301L, ORDER, "REF-301", new BigDecimal("24000"), null, null, null, "PENDING")));

        Map<String, Object> result = service.simulate(request(), "10.0.0.5");

        assertEquals(true, result.get("accepted"));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> body = ArgumentCaptor.forClass(Map.class);
        verify(paymentClient).simulate(body.capture(), eq(OWNER));
        assertEquals(301L, body.getValue().get("paymentId"));
    }
}
