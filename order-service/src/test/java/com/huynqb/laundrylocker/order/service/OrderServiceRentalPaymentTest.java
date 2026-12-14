package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.order.settings.TestOrderRules;

import com.huynqb.laundrylocker.order.client.LockerCellClient;
import com.huynqb.laundrylocker.order.client.LockerLookupClient;
import com.huynqb.laundrylocker.order.client.LockerClient;
import com.huynqb.laundrylocker.order.client.NotificationClient;
import com.huynqb.laundrylocker.order.client.UserClient;
import com.huynqb.laundrylocker.order.dto.RentalOrderRequest;
import com.huynqb.laundrylocker.order.dto.CellDto;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.repository.*;
import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.common.dto.LockerBoxSummary;
import com.huynqb.laundrylocker.common.dto.UserSummary;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceRentalPaymentTest {

    @Mock private LockerOrderRepository orderRepository;
    @Mock private OrderDetailRepository detailRepository;
    @Mock private OrderStatusHistoryRepository historyRepository;
    @Mock private OrderRatingRepository ratingRepository;
    @Mock private OrderComplaintRepository complaintRepository;
    @Mock private PromotionRepository promotionRepository;
    @Mock private PromotionUsageRepository promotionUsageRepository;
    @Mock private PromotionClaimRepository promotionClaimRepository;
    @Mock private RabbitTemplate rabbitTemplate;
    @Mock private UserClient userClient;
    @Mock private LockerClient lockerClient;
    @Mock private LockerCellClient lockerCellClient;
    @Mock private LockerLookupClient lockerLookupClient;
    @Mock private NotificationClient notificationClient;
    @Mock private QrTokenService qrTokenService;
    @Mock private OrderBenefitService benefits;
    @Mock private PromotionViews promotionViews;
    @Mock private PaidOrderEffects paidEffects;

    private OrderService orderService;

    @BeforeEach
    void setUp() {
        orderService = new OrderService(
                orderRepository,
                detailRepository,
                historyRepository,
                ratingRepository,
                complaintRepository,
                promotionRepository,
                promotionUsageRepository,
                promotionClaimRepository,
                rabbitTemplate,
                userClient,
                lockerClient,
                lockerCellClient,
                lockerLookupClient,
                notificationClient,
                qrTokenService,
                TestOrderRules.of(java.util.Map.of(
                        "app.order.rental-rate-standard", 5000,
                        // Giá ngày có test riêng (RentalPriceRulesTest); ở đây giữ giá thuần theo giờ.
                        "app.order.rental-daily-rate-standard", 0,
                        "app.order.require-payment-before-drop", true)), benefits, promotionViews, paidEffects);
    }

    @Test
    void extendRentalMarksPreviouslyPaidRentalAsUnpaidUntilExtraChargeIsSettled() {
        LockerOrder order = new LockerOrder();
        order.setId(12L);
        order.setUserId(44L);
        order.setType("RENTAL");
        order.setStatus("STORING");
        order.setSendBoxId(901L);
        LocalDateTime originalDeadline = LocalDateTime.now().plusHours(2);
        order.setPickupDeadline(originalDeadline);
        order.setTotalPrice(BigDecimal.valueOf(10000));
        order.setOriginalPrice(BigDecimal.valueOf(10000));
        order.setPaidAmount(BigDecimal.valueOf(10000));
        order.setPaymentStatus("PAID");
        order.setPaidAt(LocalDateTime.now().minusHours(1));

        when(orderRepository.findById(12L)).thenReturn(Optional.of(order));
        when(lockerCellClient.getCell(901L)).thenReturn(com.huynqb.laundrylocker.common.dto.ApiResponse.ok(
                new CellDto(901L, 1, "S", "STANDARD", 0, 0, "OCCUPIED", null)));
        when(orderRepository.save(any(LockerOrder.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var pending = orderService.extendRental(12L, 44L, 2);

        assertEquals(2, pending.pendingExtensionHours());
        assertEquals(BigDecimal.valueOf(10000), pending.pendingExtensionFee());
        assertEquals(BigDecimal.valueOf(20000), order.getTotalPrice());
        assertEquals(BigDecimal.valueOf(20000), order.getOriginalPrice());
        assertEquals("UNPAID", order.getPaymentStatus());
        assertNull(order.getPaidAt());
        assertEquals(originalDeadline, order.getPickupDeadline());

        order.setPaymentStatus("PAID");
        order.setPaidAmount(order.getTotalPrice());
        orderService.applyPaidExtension(order);

        assertNull(order.getPendingExtensionHours());
        assertEquals(originalDeadline.plusHours(2), order.getPickupDeadline());
    }

    @Test
    void pickupStorageRejectsRentalWhenExtensionBalanceIsStillUnpaid() {
        LockerOrder order = new LockerOrder();
        order.setId(13L);
        order.setUserId(44L);
        order.setType("RENTAL");
        order.setStatus("STORING");
        order.setSendBoxId(902L);
        order.setTotalPrice(BigDecimal.valueOf(15000));
        order.setPaymentStatus("UNPAID");

        when(orderRepository.findById(13L)).thenReturn(Optional.of(order));

        BusinessException error = assertThrows(
                BusinessException.class,
                () -> orderService.pickupStorage(13L, 44L));

        assertEquals("ORDER_UNPAID", error.getCode());
        verify(lockerClient, never()).releaseBox(any());
    }

    @Test
    void createRentalKeepsDeadlineEmptyUntilCustomerActuallyStartsRental() {
        final LockerOrder[] savedRef = new LockerOrder[1];
        when(userClient.getUser(44L)).thenReturn(ApiResponse.ok(new UserSummary(44L, "a@b.c", "0909", "User", "ACTIVE")));
        when(lockerClient.reserveBox(901L, null))
                .thenReturn(ApiResponse.ok(new LockerBoxSummary(5L, 901L, "CAB-05", 4, "RESERVED")));
        when(orderRepository.save(any(LockerOrder.class))).thenAnswer(invocation -> {
            LockerOrder saved = invocation.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(21L);
                saved.setOrderCode("ORD-21");
            }
            savedRef[0] = saved;
            return saved;
        });
        when(orderRepository.findById(21L)).thenAnswer(invocation -> Optional.ofNullable(savedRef[0]));
        when(lockerCellClient.getCell(901L)).thenReturn(ApiResponse.ok(
                new CellDto(901L, 1, "S", "STANDARD", 0, 0, "AVAILABLE", null)));

        var response = orderService.createRental(new RentalOrderRequest(5L, 901L, "STANDARD", 4, null, null, null), 44L);

        assertNull(response.pickupDeadline());
    }

    /// App khai ô thường nhưng ô khách chọn là ô XL ⇒ tính giá ô XL (10.000 đ/giờ mặc định).
    @Test
    void createRentalPricesByTheRealCellTypeNotTheOneTheAppSends() {
        final LockerOrder[] savedRef = new LockerOrder[1];
        when(userClient.getUser(44L)).thenReturn(ApiResponse.ok(new UserSummary(44L, "a@b.c", "0909", "User", "ACTIVE")));
        when(lockerCellClient.getCell(905L)).thenReturn(ApiResponse.ok(
                new CellDto(905L, 5, "XL", "XL", 0, 0, "AVAILABLE", null)));
        when(lockerClient.reserveBox(905L, null))
                .thenReturn(ApiResponse.ok(new LockerBoxSummary(5L, 905L, "CAB-05", 5, "RESERVED")));
        when(orderRepository.save(any(LockerOrder.class))).thenAnswer(invocation -> {
            LockerOrder saved = invocation.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(31L);
                saved.setOrderCode("ORD-31");
            }
            savedRef[0] = saved;
            return saved;
        });
        when(orderRepository.findById(31L)).thenAnswer(invocation -> Optional.ofNullable(savedRef[0]));

        var response = orderService.createRental(new RentalOrderRequest(5L, 905L, "STANDARD", 4, null, null, null), 44L);

        assertEquals(0, BigDecimal.valueOf(40000).compareTo(response.totalPrice()));
        assertEquals("XL", savedRef[0].getRentalCellType());
    }

    /// Quá hạn thuê 90 phút ⇒ tính 2 giờ theo giá thuê ô (5.000 đ/giờ), không phải 500 đ/giờ của đơn gửi hàng.
    @Test
    void overdueRentalIsChargedAtLeastTheExtensionRate() {
        LockerOrder order = overdueRental(32L, 90);
        when(orderRepository.findById(32L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any(LockerOrder.class))).thenAnswer(invocation -> invocation.getArgument(0));

        orderService.assessOvertime(32L, 44L);

        assertEquals(0, BigDecimal.valueOf(10000).compareTo(order.getExtraFee()));
        assertEquals(0, BigDecimal.valueOf(30000).compareTo(order.getTotalPrice()));
        assertEquals("UNPAID", order.getPaymentStatus());
    }

    /// Gia hạn lúc đã quá giờ: thu các giờ đã quá trước, giờ gia hạn giữ ở pending cho tới khi thanh toán.
    @Test
    void extendingAnOverdueRentalChargesTheOverdueHoursFirst() {
        LockerOrder order = overdueRental(33L, 90);
        LocalDateTime oldDeadline = order.getPickupDeadline();
        when(orderRepository.findById(33L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any(LockerOrder.class))).thenAnswer(invocation -> invocation.getArgument(0));

        orderService.extendRental(33L, 44L, 1);

        // 20.000 đã trả + 2 giờ quá (10.000) + 1 giờ gia hạn (5.000).
        assertEquals(0, BigDecimal.valueOf(35000).compareTo(order.getTotalPrice()));
        assertEquals(oldDeadline, order.getPickupDeadline());
        assertEquals(1, order.getPendingExtensionHours());
        assertEquals("UNPAID", order.getPaymentStatus());

        order.setPaymentStatus("PAID");
        order.setPaidAmount(order.getTotalPrice());
        orderService.applyPaidExtension(order);

        assertEquals(oldDeadline.plusHours(3), order.getPickupDeadline());
        assertEquals(0, BigDecimal.ZERO.compareTo(order.getExtraFee()));
        assertNull(order.getPendingExtensionHours());
    }

    /// Trần % phí quá hạn đơn gửi hàng tính trên giá đơn, không gồm phí quá hạn đã cộng: tính lại
    /// nhiều lần không làm trần tự tăng.
    @Test
    void sendOvertimeCapDoesNotGrowWithEachAssessment() {
        LockerOrder order = new LockerOrder();
        order.setId(34L);
        order.setUserId(44L);
        order.setType("SEND");
        order.setStatus("STORING");
        order.setPickupDeadline(LocalDateTime.now().minusHours(200));
        order.setTotalPrice(BigDecimal.valueOf(15000));
        order.setOriginalPrice(BigDecimal.valueOf(15000));
        order.setPaymentStatus("PAID");
        when(orderRepository.findById(34L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any(LockerOrder.class))).thenAnswer(invocation -> invocation.getArgument(0));

        orderService.assessOvertime(34L, 44L);
        orderService.assessOvertime(34L, 44L);
        orderService.assessOvertime(34L, 44L);

        // 50% của 15.000.
        assertEquals(0, BigDecimal.valueOf(7500).compareTo(order.getExtraFee()));
        assertEquals(0, BigDecimal.valueOf(22500).compareTo(order.getTotalPrice()));
    }

    private static LockerOrder overdueRental(Long id, int minutesOverdue) {
        LockerOrder order = new LockerOrder();
        order.setId(id);
        order.setUserId(44L);
        order.setOrderCode("ORD-" + id);
        order.setType("RENTAL");
        order.setServiceCategory("RENTAL");
        order.setStatus("STORING");
        order.setSendBoxId(901L);
        order.setRentalCellType("STANDARD");
        order.setRentalDurationHours(4);
        order.setPickupDeadline(LocalDateTime.now().minusMinutes(minutesOverdue));
        order.setTotalPrice(BigDecimal.valueOf(20000));
        order.setOriginalPrice(BigDecimal.valueOf(20000));
        order.setPaidAmount(BigDecimal.valueOf(20000));
        order.setPaymentStatus("PAID");
        order.setPaidAt(LocalDateTime.now().minusHours(6));
        return order;
    }

    @Test
    void confirmRejectsUnpaidRental() {
        LockerOrder order = rentalAwaitingDrop(22L, "UNPAID");
        when(orderRepository.findById(22L)).thenReturn(Optional.of(order));

        BusinessException error = assertThrows(BusinessException.class, () -> orderService.confirm(22L, 44L));

        assertEquals("ORDER_UNPAID", error.getCode());
        assertEquals("INITIALIZED", order.getStatus());
        verify(lockerClient, never()).occupyBox(any());
    }

    @Test
    void confirmPaidRentalStartsDeadlineFromConfirmTime() {
        LockerOrder order = rentalAwaitingDrop(22L, "PAID");
        when(orderRepository.findById(22L)).thenReturn(Optional.of(order));
        when(lockerClient.occupyBox(901L))
                .thenReturn(ApiResponse.ok(new LockerBoxSummary(5L, 901L, "CAB-05", 4, "OCCUPIED")));
        when(orderRepository.save(any(LockerOrder.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var before = LocalDateTime.now();
        var response = orderService.confirm(22L, 44L);
        var after = LocalDateTime.now();

        assertEquals("STORING", response.status());
        assertTrue(response.pickupDeadline() != null && !response.pickupDeadline().isBefore(before.plusHours(4)));
        assertTrue(!response.pickupDeadline().isAfter(after.plusHours(4).plusSeconds(1)));
    }

    private static LockerOrder rentalAwaitingDrop(Long id, String paymentStatus) {
        LockerOrder order = new LockerOrder();
        order.setId(id);
        order.setUserId(44L);
        order.setOrderCode("ORD-" + id);
        order.setType("RENTAL");
        order.setServiceCategory("RENTAL");
        order.setStatus("INITIALIZED");
        order.setSendBoxId(901L);
        order.setLockerId(5L);
        order.setPinCode("490912");
        order.setRentalDurationHours(4);
        order.setTotalPrice(BigDecimal.valueOf(20000));
        order.setOriginalPrice(BigDecimal.valueOf(20000));
        order.setPaymentStatus(paymentStatus);
        order.setCreatedAt(LocalDateTime.now().minusHours(2));
        return order;
    }

    /// Đường tạo đơn chung tính giá theo món: đơn không có món thành 0đ và tự PAID, nên loại đơn
    /// khác SEND/RENTAL không được đặt lại.
    @Test
    void reorderRefusesTypesWithoutABookingPath() {
        LockerOrder original = new LockerOrder();
        original.setId(30L);
        original.setUserId(44L);
        original.setType("STORAGE");
        original.setStatus("COMPLETED");
        when(orderRepository.findById(30L)).thenReturn(Optional.of(original));

        BusinessException ex = assertThrows(BusinessException.class, () -> orderService.reorder(30L, 44L));

        assertEquals("ORDER_REORDER_UNSUPPORTED", ex.getCode());
        verify(orderRepository, never()).save(any(LockerOrder.class));
    }

    /// Đơn gửi cũ (trước khi bắt buộc email người nhận) đặt lại thì báo rõ phải tạo đơn mới.
    @Test
    void reorderOfSendWithoutReceiverEmailAsksForNewOrder() {
        LockerOrder original = new LockerOrder();
        original.setId(31L);
        original.setUserId(44L);
        original.setType("SEND");
        original.setStatus("COMPLETED");
        original.setReceiverPhone("0901000002");
        when(orderRepository.findById(31L)).thenReturn(Optional.of(original));

        BusinessException ex = assertThrows(BusinessException.class, () -> orderService.reorder(31L, 44L));

        assertEquals("RECEIVER_EMAIL_REQUIRED", ex.getCode());
        assertTrue(ex.getMessage().contains("tạo đơn gửi mới"));
        verify(orderRepository, never()).save(any(LockerOrder.class));
    }

    @Test
    void reorderUsesStoredRentalDurationHoursInsteadOfCreatedAtToDeadlineGap() {
        LockerOrder original = new LockerOrder();
        original.setId(23L);
        original.setUserId(44L);
        original.setType("RENTAL");
        original.setStatus("COMPLETED");
        original.setLockerId(5L);
        original.setSendBoxId(901L);
        original.setRentalDurationHours(4);
        original.setCustomerNote("Giữ đồ ngắn hạn");
        original.setCreatedAt(LocalDateTime.of(2026, 7, 25, 10, 0));
        original.setPickupDeadline(LocalDateTime.of(2026, 7, 25, 22, 0));

        final LockerOrder[] savedRef = new LockerOrder[1];
        when(orderRepository.findById(23L)).thenReturn(Optional.of(original));
        when(userClient.getUser(44L)).thenReturn(ApiResponse.ok(new UserSummary(44L, "a@b.c", "0909", "User", "ACTIVE")));
        when(lockerCellClient.getCell(901L)).thenReturn(ApiResponse.ok(
                new CellDto(901L, 1, "S", "STANDARD", 0, 0, "AVAILABLE", null)));
        when(lockerCellClient.findAvailable(5L, null, "STANDARD")).thenReturn(ApiResponse.ok(
                new CellDto(901L, 1, "S", "STANDARD", 0, 0, "AVAILABLE", null)));
        when(lockerClient.reserveBox(901L, null))
                .thenReturn(ApiResponse.ok(new LockerBoxSummary(5L, 901L, "CAB-05", 4, "RESERVED")));
        when(orderRepository.save(any(LockerOrder.class))).thenAnswer(invocation -> {
            LockerOrder saved = invocation.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(24L);
                saved.setOrderCode("ORD-24");
            }
            savedRef[0] = saved;
            return saved;
        });
        when(orderRepository.findById(24L)).thenAnswer(invocation -> Optional.ofNullable(savedRef[0]));

        var reordered = orderService.reorder(23L, 44L);

        assertNull(reordered.pickupDeadline());
        assertEquals(BigDecimal.valueOf(20000), reordered.totalPrice());
    }

    @Test
    void reorderClampsLegacyRentalDurationToPolicyMaximum() {
        LockerOrder original = new LockerOrder();
        original.setId(25L);
        original.setUserId(44L);
        original.setType("RENTAL");
        original.setStatus("COMPLETED");
        original.setLockerId(5L);
        original.setSendBoxId(901L);
        original.setCustomerNote("Đơn cũ");
        original.setCreatedAt(LocalDateTime.of(2026, 7, 1, 0, 0));
        original.setPickupDeadline(LocalDateTime.of(2026, 8, 15, 0, 0));

        final LockerOrder[] savedRef = new LockerOrder[1];
        when(orderRepository.findById(25L)).thenReturn(Optional.of(original));
        when(userClient.getUser(44L)).thenReturn(ApiResponse.ok(new UserSummary(44L, "a@b.c", "0909", "User", "ACTIVE")));
        when(lockerCellClient.getCell(901L)).thenReturn(ApiResponse.ok(
                new CellDto(901L, 1, "S", "STANDARD", 0, 0, "AVAILABLE", null)));
        when(lockerCellClient.findAvailable(5L, null, "STANDARD")).thenReturn(ApiResponse.ok(
                new CellDto(901L, 1, "S", "STANDARD", 0, 0, "AVAILABLE", null)));
        when(lockerClient.reserveBox(901L, null))
                .thenReturn(ApiResponse.ok(new LockerBoxSummary(5L, 901L, "CAB-05", 4, "RESERVED")));
        when(orderRepository.save(any(LockerOrder.class))).thenAnswer(invocation -> {
            LockerOrder saved = invocation.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(26L);
                saved.setOrderCode("ORD-26");
            }
            savedRef[0] = saved;
            return saved;
        });
        when(orderRepository.findById(26L)).thenAnswer(invocation -> Optional.ofNullable(savedRef[0]));

        var reordered = orderService.reorder(25L, 44L);

        assertNull(reordered.pickupDeadline());
        assertEquals(BigDecimal.valueOf(5000L * 720), reordered.totalPrice());
    }

    @Test
    void getSummaryIncludesPaidAmountAndAmountDueAfterOvertimeAssessment() {
        LockerOrder order = new LockerOrder();
        order.setId(328L);
        order.setOrderCode("ORD-20261212-JJDHS6");
        order.setUserId(44L);
        order.setType("RENTAL");
        order.setStatus("STORING");
        order.setTotalPrice(BigDecimal.valueOf(102000));
        order.setExtraFee(BigDecimal.valueOf(94000));
        order.setPaidAmount(BigDecimal.valueOf(8000));
        order.setPaymentStatus("UNPAID");

        when(orderRepository.findById(328L)).thenReturn(Optional.of(order));

        var summary = orderService.getSummary(328L);

        assertEquals(BigDecimal.valueOf(102000), summary.totalPrice());
        assertEquals(BigDecimal.valueOf(8000), summary.paidAmount());
        assertEquals(BigDecimal.valueOf(94000), summary.amountDue());
    }

    @Test
    void releaseBoxesAfterCompletionNeverReleasesBoxHeldByActiveOverdueOrder() {
        LockerOrder oldCompleted = new LockerOrder();
        oldCompleted.setId(100L);
        oldCompleted.setStatus("COMPLETED");
        oldCompleted.setSendBoxId(500L);

        LockerOrder activeOverdue = new LockerOrder();
        activeOverdue.setId(328L);
        activeOverdue.setStatus("STORING");
        activeOverdue.setSendBoxId(500L);

        LockerOrder oldFreeCompleted = new LockerOrder();
        oldFreeCompleted.setId(101L);
        oldFreeCompleted.setStatus("COMPLETED");
        oldFreeCompleted.setSendBoxId(501L);

        when(orderRepository.findByStatusOrderByCreatedAtDesc("INITIALIZED")).thenReturn(List.of());
        when(orderRepository.findByStatusOrderByCreatedAtDesc("AWAITING_DISPATCH")).thenReturn(List.of());
        when(orderRepository.findByStatusOrderByCreatedAtDesc("STORING")).thenReturn(List.of(activeOverdue));
        when(orderRepository.findByStatusOrderByCreatedAtDesc("RETURNED")).thenReturn(List.of());
        when(orderRepository.findByStatusOrderByCreatedAtDesc("COMPLETED"))
                .thenReturn(List.of(oldCompleted, oldFreeCompleted));

        var result = orderService.releaseBoxesAfterCompletion();

        verify(lockerClient, never()).releaseBox(500L);
        verify(lockerClient).releaseBox(501L);
        assertEquals(1, result.get("releasedBoxes"));
        assertEquals(1, result.get("skippedHeldBoxes"));
    }

    @Test
    void heldBoxStatesForLockerMapsActiveAndAwaitingRetrievalBoxes() {
        LockerOrder storingRental = new LockerOrder();
        storingRental.setId(328L);
        storingRental.setLockerId(1L);
        storingRental.setStatus("STORING");
        storingRental.setSendBoxId(5L);

        LockerOrder initSend = new LockerOrder();
        initSend.setId(329L);
        initSend.setLockerId(1L);
        initSend.setStatus("INITIALIZED");
        initSend.setSendBoxId(4L);

        LockerOrder expiredAwaiting = new LockerOrder();
        expiredAwaiting.setId(330L);
        expiredAwaiting.setLockerId(1L);
        expiredAwaiting.setStatus("EXPIRED");
        expiredAwaiting.setStorageStage("AWAITING_RETRIEVAL");
        expiredAwaiting.setStorageRetrievalBoxId(6L);

        when(orderRepository.findHeldBoxOrdersByLockerId(1L))
                .thenReturn(List.of(storingRental, initSend, expiredAwaiting));

        Map<Long, String> states = orderService.heldBoxStatesForLocker(1L);

        assertEquals(Map.of(5L, "OCCUPIED", 4L, "RESERVED", 6L, "OCCUPIED"), states);
    }
}
