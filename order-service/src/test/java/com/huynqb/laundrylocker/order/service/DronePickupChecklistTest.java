package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.common.media.CloudinaryMediaStorage;
import com.huynqb.laundrylocker.order.client.NotificationClient;
import com.huynqb.laundrylocker.order.client.UserClient;
import com.huynqb.laundrylocker.order.model.DroneFailureReasons;
import com.huynqb.laundrylocker.order.model.DronePickup;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.repository.DroneMissionRepository;
import com.huynqb.laundrylocker.order.repository.DronePickupOfferRepository;
import com.huynqb.laundrylocker.order.repository.DronePickupRepository;
import com.huynqb.laundrylocker.order.repository.DroneTechnicianPresenceRepository;
import com.huynqb.laundrylocker.order.repository.LockerOrderRepository;
import com.huynqb.laundrylocker.order.repository.OrderStatusHistoryRepository;
import com.huynqb.laundrylocker.order.settings.OrderSettingsCatalog;
import com.huynqb.laundrylocker.order.settings.TestOrderRules;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/// Checklist lấy hàng tại nhà người gửi (F1-G15): cân + ảnh, phụ phí cân lệch trả bằng QR, bớt hàng cân lại,
/// người gửi từ chối phụ phí, chữ ký + điểm bất thường khi nhận kiện.
@ExtendWith(MockitoExtension.class)
class DronePickupChecklistTest {

    private static final Long ORDER_ID = 40L;
    private static final Long SENDER_ID = 5L;
    private static final Long TECHNICIAN_ID = 77L;

    @Mock private LockerOrderRepository orderRepository;
    @Mock private DronePickupRepository pickupRepository;
    @Mock private DronePickupOfferRepository offerRepository;
    @Mock private DroneTechnicianPresenceRepository presenceRepository;
    @Mock private DroneMissionRepository missionRepository;
    @Mock private OrderStatusHistoryRepository historyRepository;
    @Mock private NotificationClient notificationClient;
    @Mock private DroneDeliveryFailureService failureService;
    @Mock private UserClient userClient;
    @Mock private CloudinaryMediaStorage mediaStorage;

    private DronePickupService service;
    private LockerOrder order;
    private DronePickup pickup;

    @BeforeEach
    void setUp() {
        // Bảng giá mặc định: 15.000 đ tới 500 g, +3.000 đ mỗi 250 g; sai số 50 g. Tắt kiểm GPS để test chỉ xét cân.
        var rules = TestOrderRules.of(Map.of(
                OrderSettingsCatalog.DRONE_WEIGHT_TOLERANCE, 50,
                OrderSettingsCatalog.DRONE_MAX_PAYLOAD_WEIGHT, 5000,
                OrderSettingsCatalog.DRONE_PICKUP_CONFIRM_MAX_DISTANCE, 0));
        service = new DronePickupService(
                orderRepository, pickupRepository, offerRepository, presenceRepository, missionRepository,
                historyRepository, notificationClient, failureService, userClient, rules, mediaStorage);

        order = new LockerOrder();
        order.setId(ORDER_ID);
        order.setOrderCode("ORD-40");
        order.setUserId(SENDER_ID);
        order.setType("DRONE_DELIVERY");
        order.setStatus("AWAITING_DISPATCH");
        order.setDeliveryStage("PICKUP_ASSIGNED");
        order.setParcelWeightGrams(500);
        order.setTotalPrice(BigDecimal.valueOf(15000));
        order.setOriginalPrice(BigDecimal.valueOf(15000));
        order.setPaidAmount(BigDecimal.valueOf(15000));
        order.setPaymentStatus("PAID");

        pickup = new DronePickup();
        pickup.setOrderId(ORDER_ID);
        pickup.setTechnicianId(TECHNICIAN_ID);
        pickup.setStatus(DronePickup.ACCEPTED);
        pickup.setPickupCode("123456");

        lenient().when(orderRepository.findByIdForUpdate(ORDER_ID)).thenReturn(Optional.of(order));
        lenient().when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.of(order));
        lenient().when(pickupRepository.findByOrderIdForUpdate(ORDER_ID)).thenReturn(Optional.of(pickup));
        lenient().when(pickupRepository.findByOrderId(ORDER_ID)).thenReturn(Optional.of(pickup));
    }

    @Test
    void weighingWithinToleranceAddsNoSurcharge() {
        var result = service.weighAtPickup(ORDER_ID, TECHNICIAN_ID, 540, null);

        assertEquals(0, BigDecimal.ZERO.compareTo(result.amountDue()));
        assertNull(pickup.getWeightSurcharge());
        assertEquals(540, pickup.getWeighedGrams());
        assertEquals(1, pickup.getWeighCount());
        assertEquals("PAID", order.getPaymentStatus());
        verify(notificationClient, never()).requestNotification(any());
    }

    @Test
    void heavierParcelChargesTheFeeDifferenceAndWaitsForPayment() {
        // 1000 g: 15.000 + 2 nấc × 3.000 = 21.000 ⇒ phụ phí 6.000 đ.
        var result = service.weighAtPickup(ORDER_ID, TECHNICIAN_ID, 1000, null);

        assertEquals(0, BigDecimal.valueOf(6000).compareTo(result.amountDue()));
        assertEquals(0, BigDecimal.valueOf(6000).compareTo(pickup.getWeightSurcharge()));
        assertEquals(0, BigDecimal.valueOf(21000).compareTo(order.getTotalPrice()));
        assertEquals("UNPAID", order.getPaymentStatus());
        assertTrue(service.owesPickupSurcharge(ORDER_ID));
        // Người gửi được báo số tiền cần trả trên app.
        verify(notificationClient).requestNotification(any());
        // Chưa trả thì KTV chưa nhận kiện được.
        BusinessException blocked = assertThrows(BusinessException.class, () -> confirm(List.of(), null));
        assertEquals("DRONE_PICKUP_SURCHARGE_UNPAID", blocked.getCode());
    }

    @Test
    void removingItemsAndReweighingDropsTheUnpaidSurcharge() {
        service.weighAtPickup(ORDER_ID, TECHNICIAN_ID, 1000, null);

        var result = service.weighAtPickup(ORDER_ID, TECHNICIAN_ID, 520, null);

        assertEquals(0, BigDecimal.ZERO.compareTo(result.amountDue()));
        assertNull(pickup.getWeightSurcharge());
        assertEquals(0, BigDecimal.valueOf(15000).compareTo(order.getTotalPrice()));
        assertEquals("PAID", order.getPaymentStatus());
        assertEquals(2, pickup.getWeighCount());
    }

    @Test
    void paidSurchargeIsNotGivenBackWhenTheParcelGetsLighter() {
        service.weighAtPickup(ORDER_ID, TECHNICIAN_ID, 1000, null);
        payDue();
        // Nặng thêm: chỉ thu phần chênh mới.
        service.weighAtPickup(ORDER_ID, TECHNICIAN_ID, 1500, null);
        assertEquals(0, BigDecimal.valueOf(12000).compareTo(pickup.getWeightSurcharge()));
        assertEquals("UNPAID", order.getPaymentStatus());

        // Bớt về dưới khai báo: phần chưa trả bỏ, phần 6.000 đ đã trả giữ nguyên.
        var result = service.weighAtPickup(ORDER_ID, TECHNICIAN_ID, 500, null);

        assertEquals(0, BigDecimal.ZERO.compareTo(result.amountDue()));
        assertEquals(0, BigDecimal.valueOf(6000).compareTo(pickup.getWeightSurcharge()));
        assertEquals(0, BigDecimal.valueOf(21000).compareTo(order.getTotalPrice()));
        assertEquals("PAID", order.getPaymentStatus());
    }

    @Test
    void overMaxPayloadIsRejectedSoTheSenderCanRemoveItems() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.weighAtPickup(ORDER_ID, TECHNICIAN_ID, 6000, null));
        assertEquals("DRONE_PAYLOAD_TOO_HEAVY", ex.getCode());
        assertNull(pickup.getWeighedGrams());
    }

    @Test
    void senderDecliningTheSurchargeClosesTheOrderWithoutKeepingTheUnpaidPart() {
        service.weighAtPickup(ORDER_ID, TECHNICIAN_ID, 1000, null);

        service.declinePickupSurcharge(ORDER_ID, SENDER_ID, false);

        assertEquals(0, BigDecimal.valueOf(15000).compareTo(order.getTotalPrice()));
        assertEquals("PAID", order.getPaymentStatus());
        assertEquals(DronePickup.FAILED, pickup.getStatus());
        assertEquals(DroneFailureReasons.PICKUP_SURCHARGE_DECLINED, pickup.getFailureReason());
        verify(failureService).fail(eq(ORDER_ID), eq(TECHNICIAN_ID), eq(DroneDeliveryFailureService.Actor.SYSTEM),
                eq(DroneFailureReasons.PICKUP_SURCHARGE_DECLINED), any(), isNull());
    }

    @Test
    void onlyTheSenderOrTheAssignedTechnicianCanDecline() {
        service.weighAtPickup(ORDER_ID, TECHNICIAN_ID, 1000, null);

        BusinessException stranger = assertThrows(BusinessException.class,
                () -> service.declinePickupSurcharge(ORDER_ID, 999L, false));
        assertEquals("ORDER_FORBIDDEN", stranger.getCode());
        BusinessException otherTech = assertThrows(BusinessException.class,
                () -> service.declinePickupSurcharge(ORDER_ID, 999L, true));
        assertEquals("DRONE_PICKUP_NOT_ASSIGNED_TO_USER", otherTech.getCode());
    }

    @Test
    void declineIsRefusedWhenNothingIsOwed() {
        service.weighAtPickup(ORDER_ID, TECHNICIAN_ID, 500, null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.declinePickupSurcharge(ORDER_ID, SENDER_ID, false));
        assertEquals("DRONE_SURCHARGE_NOT_OWED", ex.getCode());
    }

    @Test
    void confirmRequiresWeighingFirst() {
        BusinessException ex = assertThrows(BusinessException.class, () -> confirm(List.of(), null));
        assertEquals("DRONE_PICKUP_NOT_WEIGHED", ex.getCode());
    }

    @Test
    void confirmStoresSignerAndAnomalies() {
        service.weighAtPickup(ORDER_ID, TECHNICIAN_ID, 500, null);

        confirm(List.of("BOX_DENTED", "NOT_INSPECTED"), "Góc hộp móp");

        assertEquals(DronePickup.PICKED_UP, pickup.getStatus());
        assertEquals("Nguyễn Văn A", pickup.getSignerName());
        assertEquals("BOX_DENTED,NOT_INSPECTED", pickup.getAnomalies());
        assertEquals("PICKED_UP", order.getDeliveryStage());
    }

    @Test
    void unknownAnomalyOrOtherWithoutNoteIsRejected() {
        service.weighAtPickup(ORDER_ID, TECHNICIAN_ID, 500, null);

        assertEquals("DRONE_PICKUP_ANOMALY_INVALID",
                assertThrows(BusinessException.class, () -> confirm(List.of("EXPLODED"), null)).getCode());
        assertEquals("DRONE_PICKUP_ANOMALY_NOTE_REQUIRED",
                assertThrows(BusinessException.class, () -> confirm(List.of("OTHER"), " ")).getCode());
    }

    /// Lời báo, lỗi và nhật ký mới đều có bản tiếng Anh trọn câu (ADR-0010).
    @Test
    void newMessagesHaveFullEnglishVersions() {
        var texts = new java.util.ArrayList<String>();
        var notifications = org.mockito.ArgumentCaptor.forClass(com.huynqb.laundrylocker.common.dto.NotificationRequest.class);
        var histories = org.mockito.ArgumentCaptor.forClass(com.huynqb.laundrylocker.order.model.OrderStatusHistory.class);
        texts.add(assertThrows(BusinessException.class, () -> confirm(List.of(), null)).getMessage());
        texts.add(assertThrows(BusinessException.class,
                () -> service.weighAtPickup(ORDER_ID, TECHNICIAN_ID, 6000, null)).getMessage());
        service.weighAtPickup(ORDER_ID, TECHNICIAN_ID, 1000, null);
        service.weighAtPickup(ORDER_ID, TECHNICIAN_ID, 1100, null);
        texts.add(assertThrows(BusinessException.class, () -> confirm(List.of(), null)).getMessage());
        service.declinePickupSurcharge(ORDER_ID, SENDER_ID, false);
        verify(notificationClient, org.mockito.Mockito.atLeastOnce()).requestNotification(notifications.capture());
        verify(historyRepository, org.mockito.Mockito.atLeastOnce()).save(histories.capture());
        notifications.getAllValues().forEach(n -> {
            texts.add(n.title());
            texts.add(n.message());
        });
        histories.getAllValues().forEach(h -> texts.add(h.getNote()));
        texts.add(DroneFailureReasons.label(DroneFailureReasons.PICKUP_SURCHARGE_DECLINED));
        // Đối chiếu cân ở trạm (DroneOrderMaintenanceService) — ghép đúng như service.
        String mismatch = "Cân ở trạm 1200 g, lúc lấy tại nhà 1000 g (lệch +200 g) — chờ admin duyệt mới được phóng";
        texts.add(mismatch);
        texts.add("Đơn ORD-40: " + mismatch + ".");
        texts.add("Cân ở trạm lệch so với lúc lấy tại nhà — chờ admin duyệt rồi mới phóng");
        texts.add("Admin duyệt cân lệch 200 g — cho phép phóng");
        texts.add("Admin duyệt cân lệch 200 g — cho phép phóng · Đã gọi KTV");
        texts.add("Đơn ORD-40: admin đã duyệt cân lệch, có thể phóng drone.");
        for (String code : List.of("BOX_DENTED", "BOX_TORN", "WET", "POOR_PACKAGING", "NOT_INSPECTED", "OTHER")) {
            texts.add(com.huynqb.laundrylocker.order.model.DronePickupAnomalies.label(code));
        }

        var vietnamese = java.util.regex.Pattern.compile(
                "[àáạảãâầấậẩẫăằắặẳẵèéẹẻẽêềếệểễìíịỉĩòóọỏõôồốộổỗơờớợởỡùúụủũưừứựửữỳýỵỷỹđ]",
                java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE);
        var left = texts.stream()
                .map(com.huynqb.laundrylocker.common.i18n.ServerText::toEnglish)
                // "đ" là ký hiệu tiền tệ, giữ nguyên trong bản tiếng Anh.
                // Ghi chú admin tự gõ giữ nguyên.
                .map(en -> en.replace("Đã gọi KTV", ""))
                .filter(en -> vietnamese.matcher(en.replaceAll("\\d+ đ", "")).find())
                .toList();
        assertEquals(List.of(), left);
    }

    private void confirm(List<String> anomalies, String note) {
        service.confirmPickedUp(ORDER_ID, TECHNICIAN_ID, "123456", true, note, null, "Nguyễn Văn A", null, anomalies);
    }

    /// payment-service báo đã thu phần còn thiếu.
    private void payDue() {
        order.setPaidAmount(order.getTotalPrice());
        order.setPaymentStatus("PAID");
    }
}
