package com.huynqb.laundrylocker.iot.service;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.iot.client.LockerClient;
import com.huynqb.laundrylocker.iot.client.OrderClient;
import com.huynqb.laundrylocker.iot.dto.OrderLookupResponse;
import com.huynqb.laundrylocker.iot.dto.UnlockRequest;
import com.huynqb.laundrylocker.iot.dto.UnlockWithCodeRequest;
import com.huynqb.laundrylocker.iot.model.AccessAttempt;
import com.huynqb.laundrylocker.iot.model.BoxAccessLog;
import com.huynqb.laundrylocker.iot.repository.AccessAttemptRepository;
import com.huynqb.laundrylocker.iot.repository.BoxAccessLogRepository;
import com.huynqb.laundrylocker.iot.repository.BoxHardwareStatusRepository;
import com.huynqb.laundrylocker.iot.repository.DeviceStatusRepository;
import com.huynqb.laundrylocker.iot.settings.TestIotRules;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cloud.client.circuitbreaker.NoFallbackAvailableException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IotServiceTest {

    @Mock
    DeviceStatusRepository repository;
    @Mock
    BoxAccessLogRepository accessLogRepository;
    @Mock
    BoxHardwareStatusRepository boxHardwareStatusRepository;
    @Mock
    AccessAttemptRepository accessAttemptRepository;
    @Mock
    org.springframework.amqp.rabbit.core.RabbitTemplate rabbitTemplate;
    @Mock
    OrderClient orderClient;
    @Mock
    LockerClient lockerClient;
    @Mock
    LockerMqttService lockerMqttService;
    @Mock
    com.huynqb.laundrylocker.iot.repository.GatewayDeviceRepository gatewayDeviceRepository;

    IotService iotService;
    /// Đồng hồ của chống dò mã (đợi giữa các lần kiểm lúc đang khoá).
    Instant guardNow = Instant.parse("2026-12-09T08:00:00Z");

    @BeforeEach
    void setUp() {
        CodeGuessGuard guard = new CodeGuessGuard(TestIotRules.of(
                Map.of("app.iot.lockout.max-attempts", 5, "app.iot.lockout.minutes", 15)));
        guard.setClock(new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneId.of("UTC");
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return guardNow;
            }
        });
        iotService = new IotService(
                repository,
                accessLogRepository,
                boxHardwareStatusRepository,
                accessAttemptRepository,
                rabbitTemplate,
                orderClient,
                lockerClient,
                lockerMqttService,
                TestIotRules.of(Map.of("app.iot.lockout.max-attempts", 5, "app.iot.lockout.minutes", 15)),
                gatewayDeviceRepository,
                guard);
    }

    @Test
    void unlockWithCodeRejectsCodeAtWrongLocker() {
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(
                new OrderLookupResponse(51L, 44L, 9L, 9002L, null, "STORING", "112233", null)));

        Map<String, Object> result = iotService.unlockWithCode(new UnlockWithCodeRequest(7L, "PIN-123"));

        assertFalse(Boolean.TRUE.equals(result.get("accepted")));
        assertEquals("Mã không hợp lệ hoặc đã hết hạn", result.get("message"));
        assertFalse(result.containsKey("boxId"));
        verify(accessAttemptRepository, never()).countFailure(anyLong(), anyInt(), any(), any());
        verify(lockerMqttService, never()).sendUnlockCommandAsync(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyLong());
        verify(lockerClient, never()).openBox(org.mockito.ArgumentMatchers.anyLong());
    }

    @Test
    void lockoutAttemptsAndDurationFollowAdminSettings() {
        IotService strict = new IotService(
                repository, accessLogRepository, boxHardwareStatusRepository, accessAttemptRepository,
                rabbitTemplate, orderClient, lockerClient, lockerMqttService,
                TestIotRules.of(Map.of("app.iot.lockout.max-attempts", 2, "app.iot.lockout.minutes", 60)),
                gatewayDeviceRepository, new CodeGuessGuard(TestIotRules.defaults()));
        when(accessAttemptRepository.findById(9002L)).thenReturn(Optional.empty());
        when(accessAttemptRepository.countFailure(eq(9002L), eq(2), any(), any())).thenReturn(2);
        when(orderClient.getByAccess("WRONG")).thenThrow(orderServiceError(404));

        var result = strict.verifyAccess(9002L, "WRONG");

        assertFalse(Boolean.TRUE.equals(result.valid()));
        assertEquals("E_IOT_PIN_LOCKED", result.reasonCode());
        ArgumentCaptor<LocalDateTime> lockUntil = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(accessAttemptRepository).countFailure(eq(9002L), eq(2), lockUntil.capture(), any());
        // Khoá theo cấu hình 60 phút (mặc định chỉ 15 phút và cần 5 lần sai).
        assertTrue(lockUntil.getValue().isAfter(LocalDateTime.now().plusMinutes(55)));
    }

    /// Feign của iot-service chạy qua circuit breaker: lỗi 4xx của order-service tới đây nằm trong
    /// NoFallbackAvailableException. Không nhìn vào bên trong thì mọi mã sai bị coi là sự cố và không được đếm.
    @Test
    void wrongCodeWrappedByCircuitBreakerIsCounted() {
        when(accessAttemptRepository.findById(9002L)).thenReturn(Optional.empty());
        when(orderClient.getByAccess("WRONG")).thenThrow(
                new NoFallbackAvailableException("No fallback available.", orderServiceError(400)));

        var result = iotService.verifyAccess(9002L, "WRONG");

        assertEquals("Invalid access code", result.message());
        verify(accessAttemptRepository).countFailure(eq(9002L), eq(5), any(), any());
    }

    @Test
    void outageWrappedByCircuitBreakerIsNotCounted() {
        when(accessAttemptRepository.findById(9002L)).thenReturn(Optional.empty());
        when(orderClient.getByAccess("PIN-123")).thenThrow(
                new NoFallbackAvailableException("No fallback available.", orderServiceError(503)));

        var result = iotService.verifyAccess(9002L, "PIN-123");

        assertEquals(IotService.ORDER_LOOKUP_UNAVAILABLE, result.reasonCode());
        verify(accessAttemptRepository, never()).countFailure(anyLong(), anyInt(), any(), any());
    }

    @Test
    void rightCodeIsRefusedWhenParallelWrongCodesJustLockedTheBox() {
        AccessAttempt lockedMeanwhile = new AccessAttempt();
        lockedMeanwhile.setBoxId(9002L);
        lockedMeanwhile.setLockedUntil(LocalDateTime.now().plusMinutes(15));
        when(accessAttemptRepository.findById(9002L)).thenReturn(Optional.empty(), Optional.of(lockedMeanwhile));
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(
                new OrderLookupResponse(51L, 44L, 7L, 9002L, null, "STORING", "112233", null)));

        var result = iotService.verifyAccess(9002L, "PIN-123");

        assertFalse(Boolean.TRUE.equals(result.valid()));
        assertEquals("E_IOT_PIN_LOCKED", result.reasonCode());
    }

    /// F2-G15: ô bị khoá vì ai đó nhập sai nhiều lần — chủ đơn có mã đúng vẫn mở được.
    @Test
    void rightCodeStillOpensABoxLockedByWrongGuesses() {
        when(accessAttemptRepository.findById(9002L)).thenReturn(Optional.of(lockedBox(9002L)));
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(
                new OrderLookupResponse(51L, 44L, 7L, 9002L, null, "STORING", "112233", null)));

        var result = iotService.verifyAccess(9002L, "PIN-123");

        assertTrue(Boolean.TRUE.equals(result.valid()));
    }

    /// Ô đang khoá: mỗi lần sai bắt lần kiểm sau đợi 20 giây (kể cả mã đúng), để dò mã chỉ được vài mã mỗi phút.
    @Test
    void wrongCodeOnALockedBoxMakesTheNextTryWait() {
        when(accessAttemptRepository.findById(9002L)).thenReturn(Optional.of(lockedBox(9002L)));
        when(orderClient.getByAccess("WRONG")).thenThrow(orderServiceError(404));
        when(accessAttemptRepository.countFailure(eq(9002L), eq(5), any(), any())).thenReturn(6);

        var wrong = iotService.verifyAccess(9002L, "WRONG");
        assertEquals("E_IOT_PIN_LOCKED", wrong.reasonCode());
        assertTrue(wrong.message().contains("Mã đúng vẫn mở được"), wrong.message());
        assertTrue(wrong.message().contains("20 giây"), wrong.message());

        var tooSoon = iotService.verifyAccess(9002L, "PIN-123");
        assertEquals("E_IOT_PIN_LOCKED", tooSoon.reasonCode());
        verify(orderClient, never()).getByAccess("PIN-123");
    }

    /// F2-G15: một người nhập bừa 5 mã làm kiosk bị khoá; người có đơn thật tới sau vẫn mở được bằng mã đúng.
    @Test
    void kioskStillOpensForARealCodeWhileLocked() {
        when(orderClient.getByAccess(startsWith("00000"))).thenThrow(
                new NoFallbackAvailableException("No fallback available.", orderServiceError(400)));
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(
                new OrderLookupResponse(51L, 44L, 7L, null, 9002L, "STORING", "PIN-123", null)));
        when(accessAttemptRepository.findById(9002L)).thenReturn(Optional.empty());
        when(lockerMqttService.sendUnlockCommandAsync(7L, 9002L))
                .thenReturn(CompletableFuture.completedFuture(JsonNodeFactory.instance.objectNode()));
        for (int i = 1; i <= 5; i++) {
            iotService.unlockWithCode(new UnlockWithCodeRequest(7L, "00000" + i), "203.0.113.5");
        }

        // Ngay sau lần sai thứ 5 thì phải đợi, mã chưa được tra.
        Map<String, Object> tooSoon = iotService.unlockWithCode(new UnlockWithCodeRequest(7L, "PIN-123"), "203.0.113.5");
        assertEquals("E_IOT_PIN_LOCKED", tooSoon.get("reasonCode"));
        assertTrue(String.valueOf(tooSoon.get("message")).contains("20 giây"), String.valueOf(tooSoon.get("message")));
        verify(orderClient, never()).getByAccess("PIN-123");

        guardNow = guardNow.plusSeconds(20);
        Map<String, Object> opened = iotService.unlockWithCode(new UnlockWithCodeRequest(7L, "PIN-123"), "203.0.113.5");

        assertTrue(Boolean.TRUE.equals(opened.get("accepted")), String.valueOf(opened));
        verify(lockerClient).openBox(9002L);
    }

    private static AccessAttempt lockedBox(Long boxId) {
        AccessAttempt locked = new AccessAttempt();
        locked.setBoxId(boxId);
        locked.setFailedCount(5);
        locked.setLockedUntil(LocalDateTime.now().plusMinutes(10));
        return locked;
    }

    /// Kiosk chỉ gửi mã: mã không khớp đơn nào thì không thuộc ô nào, nên đếm theo nơi gọi.
    @Test
    void kioskIsBlockedAfterTooManyWrongCodes() {
        when(orderClient.getByAccess(any())).thenThrow(
                new NoFallbackAvailableException("No fallback available.", orderServiceError(400)));

        for (int i = 1; i <= 4; i++) {
            Map<String, Object> result = iotService.unlockWithCode(new UnlockWithCodeRequest(7L, "00000" + i), "203.0.113.5");
            assertEquals("Mã không hợp lệ hoặc đã hết hạn", result.get("message"));
            assertFalse(result.containsKey("reasonCode"));
        }
        Map<String, Object> fifth = iotService.unlockWithCode(new UnlockWithCodeRequest(7L, "000005"), "203.0.113.5");
        assertEquals("E_IOT_PIN_LOCKED", fifth.get("reasonCode"));

        // Đổi tủ, đổi đường gọi hay đổi số ô đều không tra mã thêm được.
        for (Map<String, Object> result : java.util.List.of(
                iotService.unlockWithCode(new UnlockWithCodeRequest(8L, "000006"), "203.0.113.5"),
                iotService.confirmDropWithCode(new UnlockWithCodeRequest(7L, "000006"), "203.0.113.5"),
                iotService.endRentalWithCode(new UnlockWithCodeRequest(7L, "000006"), "203.0.113.5"))) {
            assertEquals("E_IOT_PIN_LOCKED", result.get("reasonCode"));
        }
        assertEquals("E_IOT_PIN_LOCKED", iotService.verifyAccess(1L, "000006", "203.0.113.5").reasonCode());
        verify(orderClient, times(5)).getByAccess(any());

        // Nơi gọi khác không bị ảnh hưởng.
        Map<String, Object> other = iotService.unlockWithCode(new UnlockWithCodeRequest(7L, "000007"), "203.0.113.9");
        assertEquals("Mã không hợp lệ hoặc đã hết hạn", other.get("message"));
    }

    @Test
    void codeOfAnotherLockerCountsAsWrongForTheCaller() {
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(
                new OrderLookupResponse(51L, 44L, 9L, 9002L, null, "STORING", "112233", null)));

        Map<String, Object> last = Map.of();
        for (int i = 0; i < 5; i++) {
            last = iotService.unlockWithCode(new UnlockWithCodeRequest(7L, "PIN-123"), "203.0.113.5");
        }

        assertEquals("E_IOT_PIN_LOCKED", last.get("reasonCode"));
        assertFalse(last.containsKey("boxId"));
    }

    @Test
    void changingTheBoxNumberDoesNotEscapeTheLockout() {
        when(accessAttemptRepository.findById(anyLong())).thenReturn(Optional.empty());
        when(orderClient.getByAccess(any())).thenThrow(orderServiceError(400));

        String reason = null;
        for (long box = 1; box <= 5; box++) {
            reason = iotService.verifyAccess(box, "000000", "203.0.113.5").reasonCode();
        }

        assertEquals("E_IOT_PIN_LOCKED", reason);
    }

    @Test
    void verifyAccessRejectsCanceledCredential() {
        when(accessAttemptRepository.findById(9002L)).thenReturn(Optional.empty());
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(
                new OrderLookupResponse(51L, 44L, 9L, 9002L, null, "CANCELED", "112233", LocalDateTime.now())));

        var result = iotService.verifyAccess(9002L, "PIN-123");

        assertFalse(Boolean.TRUE.equals(result.valid()));
        assertEquals("Access code is no longer active", result.message());
        verify(accessAttemptRepository, never()).countFailure(anyLong(), anyInt(), any(), any());
    }

    // F2-G01: mở khoá LẤY đồ (đơn đang STORING) phải tự hoàn tất đơn — không còn để
    // khách tự bấm "hoàn tất" trên app hay đơn treo mãi ở STORING.

    @Test
    void unlockWithCodeCompletesOrderWhenPickingUpFromStoring() {
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(
                new OrderLookupResponse(51L, 44L, 7L, null, 9002L, "STORING", "PIN-123", null)));
        when(accessAttemptRepository.findById(9002L)).thenReturn(Optional.empty());
        when(lockerMqttService.sendUnlockCommandAsync(7L, 9002L))
                .thenReturn(CompletableFuture.completedFuture(JsonNodeFactory.instance.objectNode()));

        Map<String, Object> result = iotService.unlockWithCode(new UnlockWithCodeRequest(7L, "PIN-123"));

        assertTrue(Boolean.TRUE.equals(result.get("accepted")));
        verify(lockerClient).openBox(9002L);
        verify(orderClient).complete(51L, 44L);
    }

    @Test
    void unlockWithCodeDoesNotCompleteOrderWhenDroppingOffAtInitialized() {
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(
                new OrderLookupResponse(51L, 44L, 7L, 9002L, null, "INITIALIZED", "PIN-123", null)));
        when(accessAttemptRepository.findById(9002L)).thenReturn(Optional.empty());
        when(lockerMqttService.sendUnlockCommandAsync(7L, 9002L))
                .thenReturn(CompletableFuture.completedFuture(JsonNodeFactory.instance.objectNode()));

        Map<String, Object> result = iotService.unlockWithCode(new UnlockWithCodeRequest(7L, "PIN-123"));

        assertTrue(Boolean.TRUE.equals(result.get("accepted")));
        verify(lockerClient).openBox(9002L);
        verify(orderClient, never()).complete(anyLong(), anyLong());
    }

    @Test
    void unlockCompletesOrderWhenPickingUpFromReturned() {
        when(accessAttemptRepository.findById(9002L)).thenReturn(Optional.empty());
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(
                new OrderLookupResponse(51L, 44L, 7L, null, 9002L, "RETURNED", "PIN-123", null)));
        when(lockerMqttService.sendUnlockCommandAsync(7L, 9002L))
                .thenReturn(CompletableFuture.completedFuture(JsonNodeFactory.instance.objectNode()));

        Map<String, Object> result = iotService.unlock(new UnlockRequest(7L, 9002L, "PIN-123"), 44L);

        assertTrue(Boolean.TRUE.equals(result.get("accepted")));
        verify(orderClient).complete(51L, 44L);
    }

    @Test
    void unlockKeepsDoorOpenResultEvenWhenAutoCompleteFails() {
        when(accessAttemptRepository.findById(9002L)).thenReturn(Optional.empty());
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(
                new OrderLookupResponse(51L, 44L, 7L, null, 9002L, "STORING", "PIN-123", null)));
        when(lockerMqttService.sendUnlockCommandAsync(7L, 9002L))
                .thenReturn(CompletableFuture.completedFuture(JsonNodeFactory.instance.objectNode()));
        when(orderClient.complete(eq(51L), eq(44L))).thenThrow(new RuntimeException("ORDER_PAYMENT_REQUIRED"));

        Map<String, Object> result = iotService.unlock(new UnlockRequest(7L, 9002L, "PIN-123"), 44L);

        // Cửa đã mở thật — một lỗi hoàn tất không được biến phản hồi thành "thất bại".
        assertTrue(Boolean.TRUE.equals(result.get("accepted")));
        verify(lockerClient).openBox(9002L);
    }

    // Thuê ô dùng PIN nhiều lần tới hạn: mở lại ô không được kết thúc lượt thuê.

    @Test
    void unlockWithCodeDoesNotCompleteRentalOnReopen() {
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(
                new OrderLookupResponse(51L, 44L, 7L, 9002L, null, "STORING", "PIN-123", null, "RENTAL")));
        when(accessAttemptRepository.findById(9002L)).thenReturn(Optional.empty());
        when(lockerMqttService.sendUnlockCommandAsync(7L, 9002L))
                .thenReturn(CompletableFuture.completedFuture(JsonNodeFactory.instance.objectNode()));

        Map<String, Object> result = iotService.unlockWithCode(new UnlockWithCodeRequest(7L, "PIN-123"));

        assertTrue(Boolean.TRUE.equals(result.get("accepted")));
        verify(lockerClient).openBox(9002L);
        verify(orderClient, never()).complete(anyLong(), anyLong());
    }

    @Test
    void unlockDoesNotCompleteRentalOnReopen() {
        when(accessAttemptRepository.findById(9002L)).thenReturn(Optional.empty());
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(
                new OrderLookupResponse(51L, 44L, 7L, 9002L, null, "STORING", "PIN-123", null, "RENTAL")));
        when(lockerMqttService.sendUnlockCommandAsync(7L, 9002L))
                .thenReturn(CompletableFuture.completedFuture(JsonNodeFactory.instance.objectNode()));

        Map<String, Object> result = iotService.unlock(new UnlockRequest(7L, 9002L, "PIN-123"), 44L);

        assertTrue(Boolean.TRUE.equals(result.get("accepted")));
        verify(lockerClient).openBox(9002L);
        verify(orderClient, never()).complete(anyLong(), anyLong());
    }

    // ---- Mã đúng nhưng đơn tạm chưa mở được (order-service báo accessBlockReason) ----

    @Test
    void unlockWithCodeDeniesUnpaidDropOffWithoutLockingTheBox() {
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(
                lookup("INITIALIZED", "SEND", "ORDER_UNPAID")));
        when(accessAttemptRepository.findById(9002L)).thenReturn(Optional.empty());

        Map<String, Object> result = iotService.unlockWithCode(new UnlockWithCodeRequest(7L, "PIN-123"));

        assertFalse(Boolean.TRUE.equals(result.get("accepted")));
        assertEquals("ORDER_UNPAID", result.get("reasonCode"));
        verify(accessAttemptRepository, never()).countFailure(anyLong(), anyInt(), any(), any());
        verify(lockerMqttService, never()).sendUnlockCommandAsync(anyLong(), anyLong());
    }

    @Test
    void unlockWithCodeDeniesExpiredRental() {
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(
                lookup("STORING", "RENTAL", "RENTAL_EXPIRED")));
        when(accessAttemptRepository.findById(9002L)).thenReturn(Optional.empty());

        Map<String, Object> result = iotService.unlockWithCode(new UnlockWithCodeRequest(7L, "PIN-123"));

        assertFalse(Boolean.TRUE.equals(result.get("accepted")));
        assertEquals("RENTAL_EXPIRED", result.get("reasonCode"));
        verify(lockerMqttService, never()).sendUnlockCommandAsync(anyLong(), anyLong());
    }

    // ---- Mở ô bỏ hàng: ghi mốc cho order-service và báo kiosk bước xác nhận ----

    @Test
    void unlockWithCodeAtDropOffRecordsOpeningAndAsksForConfirmation() {
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(lookup("INITIALIZED", "SEND", null)));
        when(accessAttemptRepository.findById(9002L)).thenReturn(Optional.empty());
        when(lockerMqttService.sendUnlockCommandAsync(7L, 9002L))
                .thenReturn(CompletableFuture.completedFuture(JsonNodeFactory.instance.objectNode()));

        Map<String, Object> result = iotService.unlockWithCode(new UnlockWithCodeRequest(7L, "PIN-123"));

        assertTrue(Boolean.TRUE.equals(result.get("accepted")));
        assertEquals("CONFIRM_DROP", result.get("nextStep"));
        verify(orderClient).dropOpened(51L);
        verify(orderClient, never()).complete(anyLong(), anyLong());
    }

    @Test
    void unlockWithCodeOnActiveRentalReportsRentalAccess() {
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(lookup("STORING", "RENTAL", null)));
        when(accessAttemptRepository.findById(9002L)).thenReturn(Optional.empty());
        when(lockerMqttService.sendUnlockCommandAsync(7L, 9002L))
                .thenReturn(CompletableFuture.completedFuture(JsonNodeFactory.instance.objectNode()));

        Map<String, Object> result = iotService.unlockWithCode(new UnlockWithCodeRequest(7L, "PIN-123"));

        assertEquals("RENTAL_ACCESS", result.get("nextStep"));
        verify(orderClient, never()).dropOpened(anyLong());
    }

    /// order-service sập (gateway nội bộ không còn instance ⇒ 503) hay mất kết nối không phải khách
    /// nhập sai: kiosk báo "hệ thống bận" và không tính lần thử, nếu không mã đúng cũng làm khoá ô.
    @Test
    void orderServiceOutageIsNotCountedAsWrongCode() {
        for (Exception outage : new Exception[]{
                orderServiceError(503),
                new feign.RetryableException(-1, "Connection refused", feign.Request.HttpMethod.GET,
                        (Long) null, feignRequest())}) {
            org.mockito.Mockito.doThrow(outage).when(orderClient).getByAccess("PIN-123");

            var verify = iotService.verifyAccess(9002L, "PIN-123");
            Map<String, Object> unlock = iotService.unlockWithCode(new UnlockWithCodeRequest(7L, "PIN-123"));
            Map<String, Object> drop = iotService.confirmDropWithCode(new UnlockWithCodeRequest(7L, "PIN-123"));
            Map<String, Object> end = iotService.endRentalWithCode(new UnlockWithCodeRequest(7L, "PIN-123"));

            assertFalse(Boolean.TRUE.equals(verify.valid()));
            assertEquals(IotService.ORDER_LOOKUP_UNAVAILABLE, verify.reasonCode());
            for (Map<String, Object> result : java.util.List.of(unlock, drop, end)) {
                assertFalse(Boolean.TRUE.equals(result.get("accepted")));
                assertEquals(IotService.ORDER_LOOKUP_UNAVAILABLE, result.get("reasonCode"));
                assertEquals(IotService.ORDER_LOOKUP_UNAVAILABLE_MESSAGE, result.get("message"));
            }
        }
        verify(accessAttemptRepository, never()).countFailure(anyLong(), anyInt(), any(), any());
        verify(lockerClient, never()).openBox(anyLong());
    }

    @Test
    void wrongCodeAtKioskStillReadsAsInvalid() {
        when(orderClient.getByAccess("WRONG")).thenThrow(orderServiceError(400));

        Map<String, Object> unlock = iotService.unlockWithCode(new UnlockWithCodeRequest(7L, "WRONG"));
        Map<String, Object> drop = iotService.confirmDropWithCode(new UnlockWithCodeRequest(7L, "WRONG"));

        assertEquals("Mã không hợp lệ hoặc đã hết hạn", unlock.get("message"));
        assertEquals("Mã không hợp lệ hoặc đã hết hạn", drop.get("message"));
        assertFalse(unlock.containsKey("reasonCode"));
    }

    private static feign.Request feignRequest() {
        return feign.Request.create(feign.Request.HttpMethod.GET, "/internal/orders/by-access",
                Map.of(), null, java.nio.charset.StandardCharsets.UTF_8, null);
    }

    private static feign.FeignException orderServiceError(int status) {
        feign.Response response = feign.Response.builder()
                .status(status)
                .reason("order-service")
                .request(feignRequest())
                .headers(Map.of())
                .build();
        return feign.FeignException.errorStatus("OrderClient#getByAccess(String)", response);
    }

    // ---- Kiosk: xác nhận bỏ hàng / kết thúc thuê bằng mã ----

    @Test
    void confirmDropWithCodeConfirmsOnBehalfOfOwnerAfterRecentOpen() {
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(lookup("INITIALIZED", "SEND", null)));
        when(accessLogRepository.existsByOrderIdAndResultAndCreatedAtAfter(eq(51L), eq("SUCCESS"), any()))
                .thenReturn(true);
        when(orderClient.confirm(51L, 44L)).thenReturn(ApiResponse.ok(lookup("STORING", "SEND", null)));

        Map<String, Object> result = iotService.confirmDropWithCode(new UnlockWithCodeRequest(7L, "PIN-123"));

        assertTrue(Boolean.TRUE.equals(result.get("accepted")));
        assertEquals("STORING", result.get("orderStatus"));
        assertFalse(result.containsKey("pinCode"));
        verify(orderClient).confirm(51L, 44L);
    }

    @Test
    void confirmDropWithCodeRequiresARecentOpening() {
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(lookup("INITIALIZED", "SEND", null)));
        when(accessLogRepository.existsByOrderIdAndResultAndCreatedAtAfter(eq(51L), eq("SUCCESS"), any()))
                .thenReturn(false);

        Map<String, Object> result = iotService.confirmDropWithCode(new UnlockWithCodeRequest(7L, "PIN-123"));

        assertFalse(Boolean.TRUE.equals(result.get("accepted")));
        assertEquals("NOT_OPENED_RECENTLY", result.get("reasonCode"));
        verify(orderClient, never()).confirm(anyLong(), anyLong());
    }

    @Test
    void confirmDropWithCodeRejectsCodeFromAnotherLocker() {
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(lookup("INITIALIZED", "SEND", null)));

        Map<String, Object> result = iotService.confirmDropWithCode(new UnlockWithCodeRequest(8L, "PIN-123"));

        assertFalse(Boolean.TRUE.equals(result.get("accepted")));
        verify(orderClient, never()).confirm(anyLong(), anyLong());
    }

    @Test
    void confirmDropWithCodeRejectsOrderPastDropOff() {
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(lookup("STORING", "SEND", null)));

        Map<String, Object> result = iotService.confirmDropWithCode(new UnlockWithCodeRequest(7L, "PIN-123"));

        assertEquals("ORDER_STATUS_INVALID", result.get("reasonCode"));
        verify(orderClient, never()).confirm(anyLong(), anyLong());
    }

    @Test
    void endRentalWithCodeReleasesRentalAfterRecentOpen() {
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(lookup("STORING", "RENTAL", null)));
        when(accessLogRepository.existsByOrderIdAndResultAndCreatedAtAfter(eq(51L), eq("SUCCESS"), any()))
                .thenReturn(true);
        when(orderClient.pickupStorage(51L, 44L)).thenReturn(ApiResponse.ok(lookup("COMPLETED", "RENTAL", null)));

        Map<String, Object> result = iotService.endRentalWithCode(new UnlockWithCodeRequest(7L, "PIN-123"));

        assertTrue(Boolean.TRUE.equals(result.get("accepted")));
        assertEquals("COMPLETED", result.get("orderStatus"));
        verify(orderClient).pickupStorage(51L, 44L);
    }

    /// Ô đang chờ KTV: mã (PIN/QR/ủy quyền) không mở ô, cũng không kết thúc thuê — kết thúc sẽ nhả ô
    /// trong khi đồ còn kẹt bên trong, dù lần mở thành công gần nhất còn trong cửa sổ cho phép.
    @Test
    void stuckBoxCannotBeOpenedOrReleasedWithTheCode() {
        when(orderClient.getByAccess("PIN-123"))
                .thenReturn(ApiResponse.ok(lookup("STORING", "RENTAL", "BOX_INCIDENT_OPEN")));
        when(accessAttemptRepository.findById(9002L)).thenReturn(Optional.empty());

        Map<String, Object> open = iotService.unlockWithCode(new UnlockWithCodeRequest(7L, "PIN-123"));
        Map<String, Object> end = iotService.endRentalWithCode(new UnlockWithCodeRequest(7L, "PIN-123"));

        assertFalse(Boolean.TRUE.equals(open.get("accepted")));
        assertEquals("BOX_INCIDENT_OPEN", open.get("reasonCode"));
        assertEquals("BOX_INCIDENT_OPEN", end.get("reasonCode"));
        verify(lockerMqttService, never()).sendUnlockCommandAsync(anyLong(), anyLong());
        verify(orderClient, never()).pickupStorage(anyLong(), anyLong());
    }

    @Test
    void endRentalWithCodeRejectsNonRentalOrder() {
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(lookup("STORING", "SEND", null)));

        Map<String, Object> result = iotService.endRentalWithCode(new UnlockWithCodeRequest(7L, "PIN-123"));

        assertEquals("ORDER_TYPE_INVALID", result.get("reasonCode"));
        verify(orderClient, never()).pickupStorage(anyLong(), anyLong());
    }

    private static OrderLookupResponse lookup(String status, String type, String blockReason) {
        return new OrderLookupResponse(
                51L, 44L, 7L, 9002L, null, status, "PIN-123", null, type, "PAID", null, blockReason);
    }

    @Test
    void unlockWithCodeStillCompletesSendPickup() {
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(
                new OrderLookupResponse(51L, 44L, 7L, null, 9002L, "STORING", "PIN-123", null, "SEND")));
        when(accessAttemptRepository.findById(9002L)).thenReturn(Optional.empty());
        when(lockerMqttService.sendUnlockCommandAsync(7L, 9002L))
                .thenReturn(CompletableFuture.completedFuture(JsonNodeFactory.instance.objectNode()));

        Map<String, Object> result = iotService.unlockWithCode(new UnlockWithCodeRequest(7L, "PIN-123"));

        assertTrue(Boolean.TRUE.equals(result.get("accepted")));
        verify(orderClient).complete(51L, 44L);
    }

    // Trước đây mọi lỗi khi chờ tủ đều ghi "timeout" (cả lỗi gửi lệnh) và nhật ký cũ còn
    // in thẳng java.util.concurrent.TimeoutException — admin không biết chuyện gì đã xảy ra.

    @Test
    void unlockWithCodeLogsClearTimeoutWhenCabinetNeverAnswers() {
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(
                new OrderLookupResponse(51L, 44L, 7L, null, 9002L, "STORING", "PIN-123", null)));
        when(accessAttemptRepository.findById(9002L)).thenReturn(Optional.empty());
        when(lockerMqttService.sendUnlockCommandAsync(7L, 9002L))
                .thenReturn(CompletableFuture.failedFuture(new java.util.concurrent.TimeoutException()));

        Map<String, Object> result = iotService.unlockWithCode(new UnlockWithCodeRequest(7L, "PIN-123"));

        assertFalse(Boolean.TRUE.equals(result.get("accepted")));
        assertEquals(IotService.UNLOCK_TIMEOUT_MESSAGE, result.get("message"));
        BoxAccessLog entry = savedAccessLog();
        assertEquals("TIMEOUT", entry.getResult());
        assertTrue(entry.getMessage().startsWith("Tủ không phản hồi lệnh mở sau "), entry.getMessage());
        assertFalse(entry.getMessage().contains("java."), entry.getMessage());
        verify(lockerClient, never()).openBox(anyLong());
    }

    @Test
    void unlockWithCodeLogsSendFailureSeparatelyFromTimeout() {
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(
                new OrderLookupResponse(51L, 44L, 7L, null, 9002L, "STORING", "PIN-123", null)));
        when(accessAttemptRepository.findById(9002L)).thenReturn(Optional.empty());
        when(lockerMqttService.sendUnlockCommandAsync(7L, 9002L))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker down")));

        Map<String, Object> result = iotService.unlockWithCode(new UnlockWithCodeRequest(7L, "PIN-123"));

        assertEquals(IotService.UNLOCK_SEND_FAILED_MESSAGE, result.get("message"));
        BoxAccessLog entry = savedAccessLog();
        assertEquals("FAILED", entry.getResult());
        assertTrue(entry.getMessage().startsWith("Không gửi được lệnh mở tới bộ điều khiển tủ"), entry.getMessage());
    }

    @Test
    void unlockDeniesCreatorWhenOrderAccessPolicyForbidsUser() {
        when(accessAttemptRepository.findById(9002L)).thenReturn(Optional.empty());
        when(orderClient.getByAccess("PIN-123")).thenReturn(ApiResponse.ok(
                new OrderLookupResponse(51L, 44L, 7L, null, 9002L, "STORING", "PIN-123", null, "SEND")));
        when(orderClient.bleAccess(51L, 44L)).thenReturn(ApiResponse.ok(
                new com.huynqb.laundrylocker.iot.dto.OrderBleAccessView(
                        51L, 44L, 7L, 9002L, "STORING", "SEND", null,
                        "BLE_ORDER_FORBIDDEN", "Tài khoản này không được mở ô của đơn lúc này.", 403)));

        Map<String, Object> result = iotService.unlock(new UnlockRequest(7L, 9002L, "PIN-123"), 44L);

        assertFalse(Boolean.TRUE.equals(result.get("accepted")));
        assertEquals("BLE_ORDER_FORBIDDEN", result.get("reasonCode"));
        verify(lockerMqttService, never()).sendUnlockCommandAsync(anyLong(), anyLong());
    }

    private BoxAccessLog savedAccessLog() {
        ArgumentCaptor<BoxAccessLog> captor = ArgumentCaptor.forClass(BoxAccessLog.class);
        verify(accessLogRepository).save(captor.capture());
        return captor.getValue();
    }
}
