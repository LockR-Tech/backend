package com.huynqb.laundrylocker.payment.service;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.common.dto.OrderSummary;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.common.event.DomainEventNames;
import com.huynqb.laundrylocker.payment.client.OrderClient;
import com.huynqb.laundrylocker.payment.dto.CheckoutRequest;
import com.huynqb.laundrylocker.payment.dto.CreatePaymentRequest;
import com.huynqb.laundrylocker.payment.dto.PaymentResponse;
import com.huynqb.laundrylocker.payment.model.PaymentRecord;
import com.huynqb.laundrylocker.payment.repository.PaymentRepository;
import com.huynqb.laundrylocker.payment.repository.RefundRepository;
import com.huynqb.laundrylocker.payment.settings.PaymentRules;
import com.huynqb.laundrylocker.payment.settings.TestPaymentRules;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentServiceCheckoutTest {

    @Mock private PaymentRepository repository;
    @Mock private RefundRepository refundRepository;
    @Mock private com.huynqb.laundrylocker.payment.repository.UserBankAccountRepository userBankAccountRepository;
    @Mock private RabbitTemplate rabbitTemplate;
    @Mock private OrderClient orderClient;
    @Mock private com.huynqb.laundrylocker.payment.client.NotificationClient notificationClient;
    @Mock private SepayService sepayService;

    private PaymentService paymentService;

    @BeforeEach
    void setUp() {
        paymentService = new PaymentService(
                repository,
                refundRepository,
                userBankAccountRepository,
                rabbitTemplate,
                orderClient,
                notificationClient,
                sepayService,
                TestPaymentRules.of(ALL_METHODS));
    }

    // Mặc định production chỉ bật SePay; các ca kiểm thử tiền mặt bật tường minh cả hai.
    private static final Map<String, Object> ALL_METHODS =
            Map.of(com.huynqb.laundrylocker.payment.settings.PaymentSettingsCatalog.ENABLED_METHODS, "CASH,SEPAY");

    /// Ô của đơn đang chờ KTV xử lý sự cố: khách chưa lấy được đồ thì không tạo mã thu tiền.
    @Test
    void checkoutIsRefusedWhileTheOrderBoxIsBeingFixed() {
        when(orderClient.getOrder(55L)).thenReturn(ApiResponse.ok(
                new OrderSummary(55L, 44L, "STORING", BigDecimal.valueOf(15000), "RENTAL", "ORD-55", true)));

        com.huynqb.laundrylocker.common.exception.BusinessException error = org.junit.jupiter.api.Assertions.assertThrows(
                com.huynqb.laundrylocker.common.exception.BusinessException.class,
                () -> paymentService.checkout(44L, new CheckoutRequest(55L, "SEPAY", null, null)));

        assertEquals("ORDER_BOX_INCIDENT_OPEN", error.getCode());
        verify(repository, org.mockito.Mockito.never()).save(any(PaymentRecord.class));
    }

    @Test
    void checkoutChargesOnlyOutstandingBalanceAfterRentalExtension() {
        when(orderClient.getOrder(55L)).thenReturn(ApiResponse.ok(new OrderSummary(55L, 44L, "STORING", BigDecimal.valueOf(15000))));

        PaymentRecord completed = new PaymentRecord();
        completed.setOrderId(55L);
        completed.setAmount(BigDecimal.valueOf(10000));
        completed.setStatus("COMPLETED");
        when(repository.findByOrderId(55L)).thenReturn(List.of(completed));
        when(repository.save(any(PaymentRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PaymentResponse response = paymentService.checkout(44L, new CheckoutRequest(55L, "CASH", null, null));

        assertEquals(BigDecimal.valueOf(5000), response.amount());

        ArgumentCaptor<PaymentRecord> captor = ArgumentCaptor.forClass(PaymentRecord.class);
        verify(repository).save(captor.capture());
        assertEquals(BigDecimal.valueOf(5000), captor.getValue().getAmount());
        verify(rabbitTemplate).convertAndSend(any(String.class), any(String.class), any(Object.class));
    }

    /// Thuê rồi gia hạn sinh hai PaymentRecord trên cùng một đơn. Trước đây cả hai mang
    /// mô tả y hệt "Thanh toán đơn #55" nên chi tiết đơn hiện hai khối tiền giống nhau,
    /// khách không biết khoản nào là tiền thuê, khoản nào là tiền gia hạn.
    @Test
    void topUpAfterExtensionIsLabelledAsAnAdditionalPayment() {
        when(orderClient.getOrder(55L)).thenReturn(ApiResponse.ok(new OrderSummary(55L, 44L, "STORING", BigDecimal.valueOf(15000))));

        PaymentRecord completed = new PaymentRecord();
        completed.setOrderId(55L);
        completed.setAmount(BigDecimal.valueOf(10000));
        completed.setStatus("COMPLETED");
        when(repository.findByOrderId(55L)).thenReturn(List.of(completed));
        when(repository.save(any(PaymentRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        paymentService.checkout(44L, new CheckoutRequest(55L, "CASH", null, null));

        ArgumentCaptor<PaymentRecord> captor = ArgumentCaptor.forClass(PaymentRecord.class);
        verify(repository).save(captor.capture());
        assertEquals("Thanh toán bổ sung đơn #55", captor.getValue().getDescription());
    }

    @Test
    void firstPaymentKeepsThePlainOrderLabel() {
        assertEquals("Thanh toán đơn #55", PaymentService.paymentPurpose(null, 55L, BigDecimal.ZERO));
    }

    /// App gửi được lý do cụ thể thì ưu tiên; chuỗi rỗng coi như không gửi.
    @Test
    void clientReasonWinsOverTheDerivedOne() {
        assertEquals("Phí quá hạn",
                PaymentService.paymentPurpose("  Phí quá hạn  ", 55L, BigDecimal.valueOf(10000)));
        assertEquals("Thanh toán đơn #55", PaymentService.paymentPurpose("   ", 55L, BigDecimal.ZERO));
    }

    /// Chuỗi do client gửi hiện thẳng lên màn hình khách nên phải có trần.
    @Test
    void clientReasonIsCappedBecauseItIsShownToTheCustomer() {
        assertEquals(120, PaymentService.paymentPurpose("x".repeat(200), 55L, BigDecimal.ZERO).length());
    }

    @Test
    void paymentResponseExposesContentAndTimestamps() {
        PaymentRecord record = new PaymentRecord();
        record.setId(9L);
        record.setOrderId(55L);
        record.setUserId(44L);
        record.setMethod("CASH");
        record.setStatus("COMPLETED");
        record.setContent("Thanh toan don 55");
        record.setCreatedAt(java.time.LocalDateTime.of(2026, 9, 15, 1, 2, 3));
        record.setUpdatedAt(java.time.LocalDateTime.of(2026, 9, 15, 1, 5, 0));
        when(repository.findById(9L)).thenReturn(java.util.Optional.of(record));

        PaymentResponse response = paymentService.get(9L);

        assertEquals("Thanh toan don 55", response.content());
        assertEquals(java.time.LocalDateTime.of(2026, 9, 15, 1, 2, 3), response.createdAt());
        assertEquals(java.time.LocalDateTime.of(2026, 9, 15, 1, 5, 0), response.updatedAt());
    }

    @Test
    void checkoutStillRejectsOrderWhenCompletedPaymentsAlreadyCoverTotal() {
        when(orderClient.getOrder(55L)).thenReturn(ApiResponse.ok(new OrderSummary(55L, 44L, "STORING", BigDecimal.valueOf(15000))));

        PaymentRecord completed = new PaymentRecord();
        completed.setOrderId(55L);
        completed.setAmount(BigDecimal.valueOf(15000));
        completed.setStatus("COMPLETED");
        when(repository.findByOrderId(55L)).thenReturn(List.of(completed));

        BusinessException error = assertThrows(
                BusinessException.class,
                () -> paymentService.checkout(44L, new CheckoutRequest(55L, "CASH", null, null)));

        assertEquals("ORDER_ALREADY_PAID", error.getCode());
    }

    @Test
    void checkoutRejectsMethodDisabledByAdminBeforeLookingUpOrder() {
        PaymentService service = serviceWith(Map.of("app.payment.enabled-methods", "sepay"));

        BusinessException error = assertThrows(
                BusinessException.class,
                () -> service.checkout(44L, new CheckoutRequest(55L, "CASH", null, null)));

        assertEquals("PAYMENT_METHOD_DISABLED", error.getCode());
        verify(orderClient, never()).getOrder(any());
    }

    @Test
    void cashStaysPendingWhenAutoCompleteIsTurnedOff() {
        PaymentService service = serviceWith(Map.of("app.payment.cash-auto-complete", false));
        when(orderClient.getOrder(55L)).thenReturn(ApiResponse.ok(new OrderSummary(55L, 44L, "STORING", BigDecimal.valueOf(15000))));
        when(repository.findByOrderId(55L)).thenReturn(List.of());
        when(repository.save(any(PaymentRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PaymentResponse response = service.checkout(44L, new CheckoutRequest(55L, "CASH", null, null));

        assertEquals("PENDING", response.status());
        verify(rabbitTemplate, never()).convertAndSend(any(String.class), any(String.class), any(Object.class));
    }

    /// VNPay/MoMo và ví Lock.R đã ngừng hỗ trợ: thanh toán đơn bằng các phương thức này bị từ chối 400 trước khi
    /// tra đơn, kể cả khi giá trị cấu hình cũ còn liệt kê chúng.
    @Test
    void checkoutRejectsRetiredMethodsBeforeLookingUpOrder() {
        for (String method : new String[]{"VNPAY", "momo", " MoMo", "WALLET", "wallet"}) {
            BusinessException error = assertThrows(
                    BusinessException.class,
                    () -> paymentService.checkout(44L, new CheckoutRequest(55L, method, null, null)),
                    method);

            assertEquals("PAYMENT_METHOD_UNSUPPORTED", error.getCode(), method);
            assertEquals(HttpStatus.BAD_REQUEST, error.getStatus(), method);
            assertTrue(error.getMessage().contains("không còn được hỗ trợ"), error.getMessage());
        }
        verify(orderClient, never()).getOrder(any());
        verify(repository, never()).save(any(PaymentRecord.class));
    }

    @Test
    void directPaymentCreationRejectsRetiredMethods() {
        for (String method : new String[]{"VNPAY", "MOMO", "vnpay_topup"}) {
            BusinessException error = assertThrows(
                    BusinessException.class,
                    () -> paymentService.create(new CreatePaymentRequest(55L, 44L, BigDecimal.TEN, method, null, null)),
                    method);

            assertEquals("PAYMENT_METHOD_UNSUPPORTED", error.getCode(), method);
            assertEquals(HttpStatus.BAD_REQUEST, error.getStatus(), method);
        }
        verify(repository, never()).save(any(PaymentRecord.class));
    }

    @Test
    void checkoutSelectsDroneReceiverOnlyForDroneDeliveryOrders() {
        when(orderClient.getOrder(55L)).thenReturn(ApiResponse.ok(
                new OrderSummary(55L, 44L, "AWAITING_DISPATCH", BigDecimal.valueOf(15000), "DRONE_DELIVERY")));
        when(repository.findByOrderId(55L)).thenReturn(List.of());
        when(repository.save(any(PaymentRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        paymentService.checkout(44L, new CheckoutRequest(55L, "SEPAY", null, null));

        verify(sepayService).createPayment(any(PaymentRecord.class), any(), org.mockito.ArgumentMatchers.eq(true));
    }

    @Test
    void checkoutKeepsDefaultReceiverForLockerOrders() {
        when(orderClient.getOrder(55L)).thenReturn(ApiResponse.ok(
                new OrderSummary(55L, 44L, "INITIALIZED", BigDecimal.valueOf(4000), "RENTAL")));
        when(repository.findByOrderId(55L)).thenReturn(List.of());
        when(repository.save(any(PaymentRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        paymentService.checkout(44L, new CheckoutRequest(55L, "SEPAY", null, null));

        verify(sepayService).createPayment(any(PaymentRecord.class), any(), org.mockito.ArgumentMatchers.eq(false));
    }

    @Test
    void refundOrderCreatesPendingBankRefund() {
        PaymentRecord paid = new PaymentRecord();
        paid.setId(7L);
        paid.setOrderId(55L);
        paid.setUserId(44L);
        paid.setAmount(BigDecimal.valueOf(15000));
        paid.setStatus("COMPLETED");
        paid.setReferenceId("PAY-55-1");
        PaymentRecord pending = new PaymentRecord();
        pending.setId(8L);
        pending.setOrderId(55L);
        pending.setUserId(44L);
        pending.setAmount(BigDecimal.valueOf(15000));
        pending.setStatus("PENDING");
        when(repository.findByOrderId(55L)).thenReturn(List.of(paid, pending));
        when(refundRepository.findByPaymentIdIn(List.of(7L))).thenReturn(List.of());

        var result = paymentService.refundOrder(55L, "Đơn drone bị huỷ", 99L);

        assertEquals(0, BigDecimal.valueOf(15000).compareTo(result.refundedAmount()));
        assertEquals(1, result.refundedPayments());
        verify(refundRepository).save(org.mockito.ArgumentMatchers.argThat(refund ->
                refund.getPaymentId().equals(7L) && "PENDING".equals(refund.getStatus())));
        // Hoàn tiền chờ admin duyệt chuyển khoản ngân hàng (không còn ví).
    }

    @Test
    void refundOrderSkipsPaymentsAlreadyRefunded() {
        PaymentRecord paid = new PaymentRecord();
        paid.setId(7L);
        paid.setOrderId(55L);
        paid.setUserId(44L);
        paid.setAmount(BigDecimal.valueOf(15000));
        paid.setStatus("COMPLETED");
        paid.setReferenceId("PAY-55-1");
        com.huynqb.laundrylocker.payment.model.RefundRecord done =
                new com.huynqb.laundrylocker.payment.model.RefundRecord();
        done.setPaymentId(7L);
        done.setStatus("COMPLETED");
        when(repository.findByOrderId(55L)).thenReturn(List.of(paid));
        when(refundRepository.findByPaymentIdIn(List.of(7L))).thenReturn(List.of(done));

        var result = paymentService.refundOrder(55L, "Đơn drone bị huỷ", 99L);

        assertEquals(0, result.refundedPayments());
        verify(refundRepository, org.mockito.Mockito.never()).save(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void checkoutOvertimeChargesOnlyOutstandingBalanceWhenOrderReportsPaidAmount() {
        when(orderClient.getOrder(328L)).thenReturn(ApiResponse.ok(new OrderSummary(
                328L, 44L, "STORING", BigDecimal.valueOf(102000), "RENTAL", "ORD-20261212-JJDHS6",
                false, BigDecimal.valueOf(8000), BigDecimal.valueOf(94000))));
        PaymentRecord stalePending = new PaymentRecord();
        stalePending.setOrderId(328L);
        stalePending.setUserId(44L);
        stalePending.setMethod("SEPAY");
        stalePending.setStatus("PENDING");
        stalePending.setAmount(BigDecimal.valueOf(102000));
        stalePending.setReferenceId("PAY-328-1");
        when(repository.findByOrderId(328L)).thenReturn(List.of(stalePending));
        when(repository.save(any(PaymentRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PaymentResponse response = paymentService.checkout(
                44L, new CheckoutRequest(328L, "SEPAY", null, "Phí quá hạn"));

        assertEquals(BigDecimal.valueOf(94000), response.amount());
        assertEquals("Phí quá hạn", response.description());
        verify(sepayService).createPayment(
                org.mockito.ArgumentMatchers.argThat(p -> BigDecimal.valueOf(94000).compareTo(p.getAmount()) == 0),
                any(),
                org.mockito.ArgumentMatchers.eq(false));
    }

    @Test
    void checkoutDoesNotDoubleSubtractWhenBothOrderAndPaymentRecordsHavePaidAmount() {
        when(orderClient.getOrder(328L)).thenReturn(ApiResponse.ok(new OrderSummary(
                328L, 44L, "STORING", BigDecimal.valueOf(102000), "RENTAL", "ORD-20261212-JJDHS6",
                false, BigDecimal.valueOf(8000), BigDecimal.valueOf(94000))));
        PaymentRecord completed = new PaymentRecord();
        completed.setOrderId(328L);
        completed.setAmount(BigDecimal.valueOf(8000));
        completed.setStatus("COMPLETED");
        when(repository.findByOrderId(328L)).thenReturn(List.of(completed));
        when(repository.save(any(PaymentRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PaymentResponse response = paymentService.checkout(
                44L, new CheckoutRequest(328L, "SEPAY", null, "Phí quá hạn"));

        assertEquals(BigDecimal.valueOf(94000), response.amount());
    }

    @Test
    void checkoutRejectsOrderWhenOrderSummaryReportsZeroAmountDue() {
        when(orderClient.getOrder(328L)).thenReturn(ApiResponse.ok(new OrderSummary(
                328L, 44L, "STORING", BigDecimal.valueOf(8000), "RENTAL", "ORD-20261212-JJDHS6",
                false, BigDecimal.valueOf(8000), BigDecimal.ZERO)));
        when(repository.findByOrderId(328L)).thenReturn(List.of());

        BusinessException error = assertThrows(
                BusinessException.class,
                () -> paymentService.checkout(44L, new CheckoutRequest(328L, "SEPAY", null, null)));

        assertEquals("ORDER_ALREADY_PAID", error.getCode());
    }

    private PaymentService serviceWith(Map<String, ?> overrides) {
        return new PaymentService(
                repository, refundRepository, userBankAccountRepository, rabbitTemplate,
                orderClient, notificationClient, sepayService, TestPaymentRules.of(withAllMethods(overrides)));
    }

    private static Map<String, Object> withAllMethods(Map<String, ?> overrides) {
        Map<String, Object> merged = new java.util.HashMap<>(ALL_METHODS);
        merged.putAll(overrides);
        return merged;
    }
}
