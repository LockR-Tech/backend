package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.common.dto.UserSummary;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.order.client.LockerCellClient;
import com.huynqb.laundrylocker.order.client.LockerClient;
import com.huynqb.laundrylocker.order.client.LockerLookupClient;
import com.huynqb.laundrylocker.order.client.LoyaltyClient;
import com.huynqb.laundrylocker.order.client.NotificationClient;
import com.huynqb.laundrylocker.order.client.UserClient;
import com.huynqb.laundrylocker.order.dto.OrderResponse;
import com.huynqb.laundrylocker.order.dto.SendOrderRequest;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.repository.*;
import com.huynqb.laundrylocker.order.settings.OrderRules;
import com.huynqb.laundrylocker.order.settings.TestOrderRules;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/// Gửi hàng qua tủ: người gửi chọn số giờ giữ hàng (phí gửi đã gồm 48 giờ, giờ vượt tính như thuê ô) và gia hạn
/// sau khi bỏ hàng — gia hạn của đơn đã trả chỉ có hiệu lực khi trả tiền, chưa trả thì người nhận vẫn lấy hàng.
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OrderServiceSendStorageTest {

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

    private static final Long RECEIVER = 55L;

    private OrderService orderService;
    private final AtomicReference<LockerOrder> stored = new AtomicReference<>();

    @BeforeEach
    void setUp() {
        // 48 giờ đã gồm trong 15.000đ; giờ vượt: 5.000đ/giờ, trần 50.000đ/ngày.
        OrderRules rules = TestOrderRules.of(Map.of(
                "app.order.send-base-fee", 15000,
                "app.order.send-base-fee-xl", 30000,
                "app.order.send-pickup-hours-limit", 48,
                "app.order.send-storage-max-hours", 168,
                "app.order.rental-rate-standard", 5000,
                "app.order.rental-daily-rate-standard", 50000,
                "app.order.rental-rate-xl", 10000,
                "app.order.rental-daily-rate-xl", 80000));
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

        when(orderRepository.save(any(LockerOrder.class))).thenAnswer(inv -> {
            LockerOrder order = inv.getArgument(0);
            if (order.getId() == null) {
                order.setId(21L);
            }
            stored.set(order);
            return order;
        });
        when(orderRepository.findById(21L)).thenAnswer(inv -> Optional.ofNullable(stored.get()));
        when(orderRepository.findByIdForUpdate(21L)).thenAnswer(inv -> Optional.ofNullable(stored.get()));
        when(lockerLookupClient.getLockers(any())).thenReturn(ApiResponse.ok(List.of(
                OrderBenefitServiceTest.locker(7L, "TU07", "Tủ Thư viện"))));
        // Ô 301 là ô thường, 302 là ô vali, 303 là ô drone.
        when(lockerCellClient.getCell(301L)).thenReturn(ApiResponse.ok(cell(301L, "STANDARD")));
        when(lockerCellClient.getCell(302L)).thenReturn(ApiResponse.ok(cell(302L, "XL")));
        when(lockerCellClient.getCell(303L)).thenReturn(ApiResponse.ok(cell(303L, "DRONE")));
    }

    /// F2-G18: gửi hàng vào ô vali — phí gửi như ô thường, giờ vượt mức đã gồm tính theo giá thuê ô vali.
    @Test
    void sendingIntoALuggageCellChargesExtraHoursAtTheLuggageRate() {
        OrderResponse included = orderService.createSend(send(302L, null), 44L);
        // Ô vali có phí gửi riêng, đắt hơn ô thường (30.000 so với 15.000).
        assertEquals(0, new BigDecimal("30000").compareTo(included.totalPrice()));
        assertEquals("XL", stored.get().getRentalCellType());
        assertEquals("XL", included.rentalCellType());

        stored.set(null);
        OrderResponse longer = orderService.createSend(send(302L, 72), 44L);
        // 30.000 + 24 giờ vượt ở ô vali (10.000 × 24 = 240.000, trần ngày 80.000).
        assertEquals(0, new BigDecimal("110000").compareTo(longer.totalPrice()));
    }

    @Test
    void sendingIntoAStandardCellKeepsTheStandardRate() {
        OrderResponse response = orderService.createSend(send(301L, 72), 44L);
        assertEquals(0, new BigDecimal("65000").compareTo(response.totalPrice()));
        assertEquals("STANDARD", stored.get().getRentalCellType());
    }

    @Test
    void luggageSizeWithoutABoxPicksALuggageCell() {
        when(lockerCellClient.findAvailable(5L, null, "XL")).thenReturn(ApiResponse.ok(cell(302L, "XL")));
        SendOrderRequest request = new SendOrderRequest(5L, null, "XL", "0901234567", "Người nhận",
                "nhan@example.com", null, null, null, null, 72);

        OrderResponse response = orderService.createSend(request, 44L);

        assertEquals(0, new BigDecimal("110000").compareTo(response.totalPrice()));
        assertEquals(302L, stored.get().getSendBoxId());
    }

    @Test
    void droneCellsStillCannotTakeASendOrder() {
        BusinessException ex = assertThrows(BusinessException.class, () -> orderService.createSend(send(303L, null), 44L));
        assertEquals("DRONE_CELL_RESTRICTED", ex.getCode());
    }

    @Test
    void extendingALuggageSendChargesTheLuggageRate() {
        storingPaidOrder(LocalDateTime.now().plusHours(10).truncatedTo(ChronoUnit.SECONDS));
        stored.get().setSendBoxId(302L);
        stored.get().setRentalCellType("XL");

        OrderResponse extended = orderService.extendSend(21L, 44L, 24);

        // 24 giờ thêm ở ô vali: 10.000 × 24 = 240.000, trần ngày 80.000.
        assertEquals(0, new BigDecimal("80000").compareTo(extended.pendingExtensionFee()));
    }

    @Test
    void storageHoursAbove48AreChargedLikeRentingTheCell() {
        OrderResponse response = orderService.createSend(send(72), 44L);

        // 15.000 + 24 giờ vượt (5.000 × 24 = 120.000, trần ngày 50.000).
        assertEquals(0, new BigDecimal("65000").compareTo(response.totalPrice()));
        assertEquals(72, stored.get().getRentalDurationHours());
    }

    /// Cụm "Giả lập & demo" (F3-G14): tủ demo đã ẩn với khách thì không tạo được đơn gửi mới.
    @Test
    void hiddenDemoLockerRejectsNewSendOrder() {
        when(lockerLookupClient.customerVisible(5L, 44L))
                .thenReturn(ApiResponse.ok(java.util.Map.of("lockerId", 5L, "visible", false)));
        BusinessException ex = assertThrows(BusinessException.class, () -> orderService.createSend(send(null), 44L));
        assertEquals("LOCKER_NOT_AVAILABLE", ex.getCode());
    }

    /// F3-G16: tủ chưa có KTV phụ trách thì không nhận đơn gửi mới (kiosk và app cùng đi qua createSend).
    @Test
    void lockerWithoutTechnicianRejectsNewSendOrder() {
        when(lockerLookupClient.customerVisible(5L, 44L)).thenReturn(ApiResponse.ok(java.util.Map.of(
                "lockerId", 5L, "visible", true, "acceptingOrders", false, "orderPauseReason", "NO_TECHNICIAN")));
        BusinessException ex = assertThrows(BusinessException.class, () -> orderService.createSend(send(null), 44L));
        assertEquals("LOCKER_NO_TECHNICIAN", ex.getCode());
    }

    @Test
    void appWithoutHoursKeepsTheIncluded48AndFlatFee() {
        OrderResponse response = orderService.createSend(send(null), 44L);

        assertEquals(0, new BigDecimal("15000").compareTo(response.totalPrice()));
        assertEquals(48, stored.get().getRentalDurationHours());
    }

    @Test
    void hoursOutsideIncludedToMaxAreRejected() {
        BusinessException tooShort = assertThrows(BusinessException.class, () -> orderService.createSend(send(24), 44L));
        assertEquals("SEND_STORAGE_HOURS_INVALID", tooShort.getCode());
        assertThrows(BusinessException.class, () -> orderService.createSend(send(200), 44L));
    }

    @Test
    void paidExtensionWaitsForPaymentAndDoesNotBlockTheReceiver() {
        LocalDateTime deadline = LocalDateTime.now().plusHours(10).truncatedTo(ChronoUnit.SECONDS);
        storingPaidOrder(deadline);

        OrderResponse extended = orderService.extendSend(21L, 44L, 24);

        assertEquals(24, extended.pendingExtensionHours());
        assertEquals(0, new BigDecimal("50000").compareTo(extended.pendingExtensionFee()));
        assertEquals(0, new BigDecimal("50000").compareTo(extended.amountDue()));
        assertEquals(deadline, stored.get().getPickupDeadline());
        assertEquals(48, stored.get().getRentalDurationHours());

        // Người nhận lấy hàng khi người gửi chưa trả gia hạn: được, và phần gia hạn bị bỏ.
        OrderResponse completed = orderService.complete(21L, RECEIVER);
        assertEquals("COMPLETED", completed.status());
        assertEquals("PAID", completed.paymentStatus());
        assertEquals(0, new BigDecimal("15000").compareTo(completed.totalPrice()));
        assertNull(stored.get().getPendingExtensionHours());
    }

    @Test
    void paymentAppliesTheExtensionToTheDeadline() {
        LocalDateTime deadline = LocalDateTime.now().plusHours(10).truncatedTo(ChronoUnit.SECONDS);
        storingPaidOrder(deadline);
        orderService.extendSend(21L, 44L, 24);

        LockerOrder order = stored.get();
        order.setPaymentStatus("PAID");
        order.setPaidAmount(order.getTotalPrice());
        orderService.applyPaidSendExtension(order);

        assertEquals(deadline.plusHours(24), stored.get().getPickupDeadline());
        assertEquals(72, stored.get().getRentalDurationHours());
        assertNull(stored.get().getPendingExtensionHours());
    }

    @Test
    void secondExtensionWaitsForThePreviousPayment() {
        storingPaidOrder(LocalDateTime.now().plusHours(10));
        orderService.extendSend(21L, 44L, 24);

        BusinessException ex = assertThrows(BusinessException.class, () -> orderService.extendSend(21L, 44L, 12));
        assertEquals("SEND_EXTENSION_PENDING", ex.getCode());
    }

    @Test
    void unpaidOrderIsExtendedRightAwayInThePrice() {
        orderService.createSend(send(null), 44L);

        OrderResponse extended = orderService.extendSend(21L, 44L, 24);

        assertNull(extended.pendingExtensionHours());
        assertEquals(72, stored.get().getRentalDurationHours());
        assertEquals(0, new BigDecimal("65000").compareTo(extended.totalPrice()));
    }

    @Test
    void pendingExtensionOnPaidInitializedOrderStillAllowsDropOff() {
        orderService.createSend(send(null), 44L);
        LockerOrder order = stored.get();
        order.setPaymentStatus("PAID");
        order.setPaidAmount(order.getTotalPrice());
        order.setDropOpenedAt(LocalDateTime.now());

        orderService.extendSend(21L, 44L, 24);
        OrderResponse dropped = orderService.confirm(21L, 44L);

        assertEquals("STORING", dropped.status());
        assertNull(dropped.accessBlockReason());
        assertEquals(24, dropped.pendingExtensionHours());
    }

    /// F2-G14: gửi hàng là gửi cho người khác — email / SĐT người nhận trùng tài khoản người gửi thì từ chối trước
    /// khi giữ ô hay ghi đơn.
    @Test
    void sendingToYourOwnAccountIsRejectedBeforeAnythingIsReserved() {
        when(userClient.getUserByEmail("nhan@example.com")).thenReturn(ApiResponse.ok(self()));

        BusinessException ex = assertThrows(BusinessException.class, () -> orderService.createSend(send(null), 44L));

        assertEquals("SEND_TO_SELF", ex.getCode());
        verify(orderRepository, never()).save(any(LockerOrder.class));
        verifyNoInteractions(lockerCellClient);
    }

    @Test
    void receiverPhoneOfYourOwnAccountIsRejectedToo() {
        when(userClient.getUserByPhone("0901234567")).thenReturn(ApiResponse.ok(self()));

        BusinessException ex = assertThrows(BusinessException.class, () -> orderService.createSend(send(null), 44L));

        assertEquals("SEND_TO_SELF", ex.getCode());
    }

    @Test
    void receiverEmailCannotBeChangedToTheSendersOwnAccount() {
        storingPaidOrder(LocalDateTime.now().plusHours(10));
        stored.get().setReceiverEmail("nhan@example.com");
        when(userClient.getUserByEmail("toi@example.com")).thenReturn(ApiResponse.ok(self()));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> orderService.sendReceiverEmail(21L, 44L, "toi@example.com"));

        assertEquals("SEND_TO_SELF", ex.getCode());
        assertEquals("nhan@example.com", stored.get().getReceiverEmail());
    }

    /// F2-G14: hàng đã bàn giao — người gửi không chốt "đã lấy" thay người nhận (đóng đơn, nhả ô khi kiện còn trong).
    @Test
    void senderCannotCompleteAParcelHandedOverToTheReceiver() {
        storingPaidOrder(LocalDateTime.now().plusHours(10));

        BusinessException ex = assertThrows(BusinessException.class, () -> orderService.complete(21L, 44L));

        assertEquals("ORDER_FORBIDDEN", ex.getCode());
        assertEquals("STORING", stored.get().getStatus());
    }

    /// Người nhận mở ô bằng mã ở kiosk (hay Bluetooth, tem QR) ⇒ iot-service chốt đơn qua đường nội bộ. Trước đây
    /// iot-service chốt bằng tài khoản người gửi nên bị chặn trên và đơn kẹt "Đang trong tủ". Người nhận không có
    /// tài khoản cũng phải chốt được.
    @Test
    void parcelPickedUpAtTheLockerWithTheCodeClosesTheOrderEvenWithoutAReceiverAccount() {
        storingPaidOrder(LocalDateTime.now().plusHours(10));
        stored.get().setReceiverId(null);

        OrderResponse completed = orderService.completeAfterLockerPickup(21L);

        assertEquals("COMPLETED", completed.status());
        assertEquals("COMPLETED", stored.get().getStatus());
        assertNull(stored.get().getPinCode(), "Mã lấy hàng hết hiệu lực sau khi lấy");
        assertNotNull(stored.get().getCompletedAt());
    }

    @Test
    void reopeningARentalAtTheLockerDoesNotEndTheRental() {
        storingPaidOrder(LocalDateTime.now().plusHours(10));
        stored.get().setType("RENTAL");

        BusinessException ex = assertThrows(BusinessException.class, () -> orderService.completeAfterLockerPickup(21L));

        assertEquals("ORDER_STATUS_INVALID", ex.getCode());
        assertEquals("STORING", stored.get().getStatus());
    }

    /// F2-G14: mã lấy hàng sinh lúc bỏ hàng chỉ dành cho người nhận — bản trả cho người gửi không kèm PIN / QR.
    @Test
    void senderNoLongerSeesThePickupCodeAfterDropOff() {
        orderService.createSend(send(null), 44L);
        LockerOrder order = stored.get();
        order.setPaymentStatus("PAID");
        order.setPaidAmount(order.getTotalPrice());
        order.setDropOpenedAt(LocalDateTime.now());
        String dropPin = order.getPinCode();

        OrderResponse beforeDrop = orderService.get(21L);
        assertEquals(dropPin, beforeDrop.forViewer(44L).pinCode(), "Trước khi bỏ hàng người gửi cần mã gửi hàng");

        OrderResponse dropped = orderService.confirm(21L, 44L);

        assertEquals("STORING", dropped.status());
        assertNotNull(dropped.pinCode());
        assertNotEquals(dropPin, dropped.pinCode());
        assertNull(dropped.forViewer(44L).pinCode());
        assertNull(dropped.forViewer(44L).qrToken());
        assertEquals(dropped.pinCode(), dropped.forViewer(RECEIVER).pinCode());
        assertEquals(dropped.pinCode(), dropped.forViewer(null).pinCode());
        assertNull(orderService.status(21L, 44L).pinCode());
        assertEquals(dropped.pinCode(), orderService.status(21L, RECEIVER).pinCode());
    }

    private static UserSummary self() {
        return new UserSummary(44L, "toi@example.com", "0901234567", "Người gửi", "ACTIVE");
    }

    private void storingPaidOrder(LocalDateTime deadline) {
        LockerOrder order = new LockerOrder();
        order.setId(21L);
        order.setOrderCode("ORD-21");
        order.setUserId(44L);
        order.setReceiverId(RECEIVER);
        order.setLockerId(5L);
        order.setSendBoxId(301L);
        order.setType("SEND");
        order.setServiceCategory("PARCEL");
        order.setStatus("STORING");
        order.setRentalDurationHours(48);
        order.setPickupDeadline(deadline);
        order.setPinCode("123456");
        order.setOriginalPrice(new BigDecimal("15000"));
        order.setTotalPrice(new BigDecimal("15000"));
        order.setPaidAmount(new BigDecimal("15000"));
        order.setPaymentStatus("PAID");
        order.setPaidAt(LocalDateTime.now().minusHours(1));
        order.setCreatedAt(LocalDateTime.now().minusHours(2));
        stored.set(order);
    }

    private static SendOrderRequest send(Integer storageHours) {
        return send(301L, storageHours);
    }

    private static SendOrderRequest send(Long boxId, Integer storageHours) {
        return new SendOrderRequest(5L, boxId, null, "0901234567", "Người nhận", "nhan@example.com", null, null,
                null, null, storageHours);
    }

    private static com.huynqb.laundrylocker.order.dto.CellDto cell(Long id, String cellType) {
        return new com.huynqb.laundrylocker.order.dto.CellDto(id, id.intValue() - 300, "MEDIUM", cellType, 1, 1,
                "AVAILABLE", null, 5L);
    }
}
