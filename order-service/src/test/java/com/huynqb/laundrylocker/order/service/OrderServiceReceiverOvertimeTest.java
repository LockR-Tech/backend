package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.dto.NotificationRequest;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.common.exception.NotFoundException;
import com.huynqb.laundrylocker.order.client.LockerCellClient;
import com.huynqb.laundrylocker.order.client.LockerClient;
import com.huynqb.laundrylocker.order.client.LockerLookupClient;
import com.huynqb.laundrylocker.order.client.LoyaltyClient;
import com.huynqb.laundrylocker.order.client.NotificationClient;
import com.huynqb.laundrylocker.order.client.UserClient;
import com.huynqb.laundrylocker.order.dto.OrderResponse;
import com.huynqb.laundrylocker.order.dto.OrderStatusResponse;
import com.huynqb.laundrylocker.order.dto.KioskOvertimeResponse;
import com.huynqb.laundrylocker.order.dto.ReceiverOrderDetailResponse;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.repository.*;
import com.huynqb.laundrylocker.order.settings.OrderRules;
import com.huynqb.laundrylocker.order.settings.TestOrderRules;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/// F2-G19 — đơn gửi hàng quá hạn lấy: người nhận tự chốt và trả phí quá hạn trên app; người gửi trả thay thì
/// người nhận được báo mã cũ dùng lại được. Trước đây chỉ chủ đơn chốt được phí, mà app người gửi không có nút trả
/// ⇒ kiosk bảo "thanh toán trên ứng dụng" nhưng không ai trả được.
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OrderServiceReceiverOvertimeTest {

    private static final Long SENDER = 44L;
    private static final Long RECEIVER = 55L;
    private static final Long STRANGER = 66L;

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
    @Mock private LoyaltyClient loyaltyClient;
    @Mock private DronePickupService dronePickupService;
    @Mock private ReceiverOrderQueryService receiverOrders;

    private OrderService orderService;
    private LockerOrder order;

    @BeforeEach
    void setUp() {
        // 500đ mỗi giờ trọn sau hạn lấy, trần 50.000đ và 50 % giá đơn; ân hạn 15 phút sau khi trả.
        OrderRules rules = TestOrderRules.of(Map.of(
                "app.order.pickup-overtime-fee-per-hour", 500,
                "app.order.pickup-max-overtime-fee", 50000,
                "app.order.pickup-max-overtime-percent", 50,
                "app.order.overtime-grace-period-minutes", 15));
        PromotionViews views = new PromotionViews(lockerLookupClient);
        OrderBenefitService benefits = new OrderBenefitService(
                promotionRepository, promotionUsageRepository, promotionClaimRepository, orderRepository,
                loyaltyClient, views, rules);
        PaidOrderEffects paidEffects =
                new PaidOrderEffects(rabbitTemplate, notificationClient, dronePickupService, orderRepository);
        orderService = new OrderService(
                orderRepository, detailRepository, historyRepository, ratingRepository, complaintRepository,
                promotionRepository, promotionUsageRepository, promotionClaimRepository, rabbitTemplate,
                userClient, lockerClient, lockerCellClient, lockerLookupClient, notificationClient, qrTokenService,
                rules, benefits, views, paidEffects);
        orderService.setReceiverOrderQueryService(receiverOrders);

        order = overdueSend(5);
        when(orderRepository.findById(21L)).thenAnswer(inv -> Optional.ofNullable(order));
        when(orderRepository.save(any(LockerOrder.class))).thenAnswer(inv -> inv.getArgument(0));
        when(receiverOrders.holdsPickupCode(any(LockerOrder.class), eq(RECEIVER))).thenReturn(true);
    }

    @Test
    void receiverHoldingTheCodeAssessesTheOverdueFeeSoItCanBePaid() {
        orderService.assessOvertimeForReceiver(21L, RECEIVER);

        // 5 giờ trọn × 500đ cộng vào đơn; đơn chờ trả phần chênh lệch.
        assertEquals(0, new BigDecimal("2500").compareTo(order.getExtraFee()));
        assertEquals(0, new BigDecimal("17500").compareTo(order.getTotalPrice()));
        assertEquals("UNPAID", order.getPaymentStatus());
        verify(receiverOrders).detail(eq(RECEIVER), eq(21L), any());
    }

    @Test
    void someoneWhoIsNotTheReceiverCannotAssessAndSeesNotFound() {
        assertThrows(NotFoundException.class, () -> orderService.assessOvertimeForReceiver(21L, STRANGER));
        assertEquals(0, BigDecimal.ZERO.compareTo(order.getExtraFee()));
        assertEquals("PAID", order.getPaymentStatus());
    }

    @Test
    void rentalsAreNotPaidThroughTheReceiverPath() {
        order.setType("RENTAL");
        BusinessException error =
                assertThrows(BusinessException.class, () -> orderService.assessOvertimeForReceiver(21L, RECEIVER));
        assertEquals("ORDER_NOT_AWAITING_PICKUP", error.getCode());
    }

    @Test
    void receiverDetailCarriesTheFeeAndWhyTheCodeIsRefused() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Function<LockerOrder, ReceiverOrderDetailResponse.PickupCharge>> charges =
                ArgumentCaptor.forClass(Function.class);
        orderService.receiverDetail(RECEIVER, 21L);
        verify(receiverOrders).detail(eq(RECEIVER), eq(21L), charges.capture());

        ReceiverOrderDetailResponse.PickupCharge charge = charges.getValue().apply(order);
        assertEquals(0, new BigDecimal("2500").compareTo(charge.overtimeFee()));
        assertEquals(OrderAccessPolicy.OVERTIME_FEE_UNPAID, charge.accessBlockReason());
    }

    @Test
    void senderPayingOnBehalfTellsTheReceiverTheOldCodeWorks() {
        orderService.assessOvertime(21L, SENDER);
        order.setPaymentStatus("PAID");

        orderService.notifyPickupFeePaid(order, SENDER);

        ArgumentCaptor<NotificationRequest> sent = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(notificationClient).requestNotification(sent.capture());
        assertEquals(RECEIVER, sent.getValue().userId());
        assertEquals("ORDER_PARCEL_READY", sent.getValue().type());
        assertTrue(sent.getValue().message().contains("15 phút"));
    }

    /// F2-G20 — đơn đã chuyển về quầy: người nhận trả phí lưu kho ⇒ người gửi được báo, khỏi trả lần hai.
    @Test
    void receiverPayingTheStorageFeeTellsTheSender() {
        order.setStatus("EXPIRED");
        order.setStorageStage("IN_STORAGE");

        orderService.notifyStorageFeePaid(order, RECEIVER);

        ArgumentCaptor<NotificationRequest> sent = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(notificationClient).requestNotification(sent.capture());
        assertEquals(SENDER, sent.getValue().userId());
        assertEquals("ORDER_STORAGE_PAID", sent.getValue().type());
        assertTrue(sent.getValue().message().contains("4 số cuối"));
    }

    @Test
    void senderPayingTheStorageFeeTellsTheReceiverTheItemsAreStillOnTheWay() {
        order.setStatus("EXPIRED");
        order.setStorageStage("AWAITING_RETRIEVAL");

        orderService.notifyStorageFeePaid(order, SENDER);

        ArgumentCaptor<NotificationRequest> sent = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(notificationClient).requestNotification(sent.capture());
        assertEquals(RECEIVER, sent.getValue().userId());
        assertTrue(sent.getValue().message().contains("đang được mang về quầy"));
    }

    @Test
    void storageFeeNoticeIsOnlyForOrdersAtTheCounter() {
        orderService.notifyStorageFeePaid(order, SENDER);

        verify(notificationClient, never()).requestNotification(any());
    }

    @Test
    void receiverPayingThemselvesGetsNoExtraNotice() {
        orderService.assessOvertimeForReceiver(21L, RECEIVER);
        order.setPaymentStatus("PAID");

        orderService.notifyPickupFeePaid(order, RECEIVER);

        verify(notificationClient, never()).requestNotification(any());
    }

    @Test
    void kioskAssessesTheFeeWithoutAnyCodeOrPartyDetailsInTheAnswer() {
        KioskOvertimeResponse result = orderService.assessOvertimeForKiosk(21L);

        assertEquals(21L, result.orderId());
        assertEquals(0, new BigDecimal("2500").compareTo(result.overtimeFee()));
        assertEquals(0, new BigDecimal("2500").compareTo(result.amountDue()));
        assertEquals("UNPAID", result.paymentStatus());
        assertEquals(OrderAccessPolicy.OVERTIME_FEE_UNPAID, result.accessBlockReason());
        assertEquals("UNPAID", order.getPaymentStatus());
    }

    /// Phí đã chốt (đơn UNPAID) mà chưa trả: tra mã ở kiosk vẫn thấy đơn kèm lý do chặn, không bị coi là mã sai.
    @Test
    void codeLookupAfterTheFeeIsAssessedReturnsTheBlockReasonInsteadOfFailing() {
        order.setPinCode("232280");
        when(orderRepository.findByPinCode("232280")).thenAnswer(inv -> Optional.of(order));
        orderService.assessOvertimeForKiosk(21L);
        assertEquals("UNPAID", order.getPaymentStatus());

        OrderResponse found = orderService.getByAccess("232280");

        assertEquals(21L, found.id());
        assertEquals(OrderAccessPolicy.OVERTIME_FEE_UNPAID, found.accessBlockReason());
    }

    /// Hoàn tất đơn vẫn đòi trả đủ: chỉ đường tra mã được nới.
    @Test
    void completingTheOrderStillRequiresTheFeeToBePaid() {
        orderService.assessOvertimeForKiosk(21L);
        assertThrows(BusinessException.class, () -> orderService.completeAfterLockerPickup(21L));
    }

    @Test
    void kioskCannotChargeAnOrderThatIsNotWaitingAtTheCabinet() {
        order.setStatus("COMPLETED");
        BusinessException error =
                assertThrows(BusinessException.class, () -> orderService.assessOvertimeForKiosk(21L));
        assertEquals("ORDER_NOT_AWAITING_PICKUP", error.getCode());
        assertEquals("PAID", order.getPaymentStatus());
    }

    @Test
    void paymentStatusReadByTheReceiverDoesNotHandOutTheCode() {
        order.setPinCode("266165");
        OrderStatusResponse forReceiver = orderService.status(21L, RECEIVER, false);
        assertNull(forReceiver.pinCode());

        order.setType("DRONE_DELIVERY");
        OrderStatusResponse forOwner = orderService.status(21L, SENDER, false);
        assertNotNull(forOwner.pinCode());
    }

    private static LockerOrder overdueSend(int hoursLate) {
        LockerOrder o = new LockerOrder();
        o.setId(21L);
        o.setOrderCode("ORD-TEST-21");
        o.setUserId(SENDER);
        o.setReceiverUserId(RECEIVER);
        o.setReceiverId(RECEIVER);
        o.setReceiverName("Người nhận");
        o.setType("SEND");
        o.setStatus("STORING");
        o.setLockerId(7L);
        o.setSendBoxId(301L);
        o.setTotalPrice(new BigDecimal("15000"));
        o.setOriginalPrice(new BigDecimal("15000"));
        o.setPaidAmount(new BigDecimal("15000"));
        o.setPaymentStatus("PAID");
        o.setPaidAt(LocalDateTime.now().minusDays(3));
        o.setPickupDeadline(LocalDateTime.now().minusHours(hoursLate).minusMinutes(5));
        return o;
    }
}
