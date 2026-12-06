package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.order.client.NotificationClient;
import com.huynqb.laundrylocker.order.client.PaymentRefundClient;
import com.huynqb.laundrylocker.order.dto.OrderRefundResult;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.model.OrderStatusHistory;
import com.huynqb.laundrylocker.order.repository.LockerOrderRepository;
import com.huynqb.laundrylocker.order.repository.OrderStatusHistoryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DroneRefundServiceTest {

    @Mock
    private LockerOrderRepository orderRepository;
    @Mock
    private OrderStatusHistoryRepository historyRepository;
    @Mock
    private PaymentRefundClient paymentRefundClient;
    @Mock
    private NotificationClient notificationClient;

    private DroneRefundService service;

    @BeforeEach
    void setUp() {
        service = new DroneRefundService(orderRepository, historyRepository, paymentRefundClient, notificationClient);
    }

    @Test
    void refundsPaidDroneOrderThatWasCanceled() {
        LockerOrder order = order("CANCELED", "PAID");
        when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order));
        when(paymentRefundClient.refundOrder(eq(21L), any(), eq(99L)))
                .thenReturn(ApiResponse.ok(new OrderRefundResult(21L, BigDecimal.valueOf(15000), 1)));

        assertTrue(service.refundCanceledOrder(21L, 99L));

        // Tiền chưa về: chỉ mới có yêu cầu hoàn chờ admin chuyển khoản.
        assertEquals("REFUND_PENDING", order.getPaymentStatus());
        verify(orderRepository).save(order);
        verify(historyRepository).save(any());
        verify(notificationClient).requestNotification(any());
    }

    @Test
    void keepsOrderPaidWhenPaymentServiceFails() {
        LockerOrder order = order("CANCELED", "PAID");
        when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order));
        when(paymentRefundClient.refundOrder(eq(21L), any(), any()))
                .thenThrow(new RuntimeException("payment-service unavailable"));

        assertFalse(service.refundCanceledOrder(21L, 99L));

        // Không được đánh dấu đã hoàn khi tiền chưa về ví.
        assertEquals("PAID", order.getPaymentStatus());
        verify(orderRepository, never()).save(any());
        verify(historyRepository).save(any());
    }

    @Test
    void ignoresUnpaidOrStillActiveOrders() {
        when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order("CANCELED", "UNPAID")));
        assertFalse(service.refundCanceledOrder(21L, 99L));

        when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order("AWAITING_DISPATCH", "PAID")));
        assertFalse(service.refundCanceledOrder(21L, 99L));

        verify(paymentRefundClient, never()).refundOrder(any(), any(), any());
    }

    @Test
    void refundsWhatWasPaidWhenCanceledWhileWeightSurchargeIsStillOwed() {
        LockerOrder order = order("CANCELED", "UNPAID");
        order.setPaidAmount(BigDecimal.valueOf(15000));
        when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order));
        when(paymentRefundClient.refundOrder(eq(21L), any(), eq(99L)))
                .thenReturn(ApiResponse.ok(new OrderRefundResult(21L, BigDecimal.valueOf(15000), 1)));

        assertTrue(service.refundCanceledOrder(21L, 99L));

        assertEquals("REFUND_PENDING", order.getPaymentStatus());
    }

    @Test
    void doesNotRequestARefundAgainWhileOneIsPending() {
        when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order("CANCELED", "REFUND_PENDING")));

        assertFalse(service.refundCanceledOrder(21L, 99L));

        verify(paymentRefundClient, never()).refundOrder(any(), any(), any());
    }

    @Test
    void doesNotRefundTwice() {
        when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order("CANCELED", "REFUNDED")));

        assertFalse(service.refundCanceledOrder(21L, 99L));

        verify(paymentRefundClient, never()).refundOrder(any(), any(), any());
    }

    @Test
    void doesNotCallAnOrderRefundedWhenNothingCameBack() {
        LockerOrder order = order("CANCELED", "PAID");
        when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order));
        when(paymentRefundClient.refundOrder(eq(21L), any(), any()))
                .thenReturn(ApiResponse.ok(new OrderRefundResult(21L, BigDecimal.ZERO, 0)));

        assertFalse(service.refundCanceledOrder(21L, 99L));

        // Vẫn PAID để admin thấy đơn đã thu tiền mà chưa hoàn.
        assertEquals("PAID", order.getPaymentStatus());
        verify(orderRepository, never()).save(any());
        verify(notificationClient, never()).requestNotification(any());
    }

    @Test
    void refundsMoneyThatArrivedAfterTheOrderWasAlreadyRefunded() {
        LockerOrder order = order("CANCELED", "REFUNDED");
        when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order));
        when(paymentRefundClient.refundOrder(eq(21L), any(), any()))
                .thenReturn(ApiResponse.ok(new OrderRefundResult(21L, BigDecimal.valueOf(6000), 1)));

        assertTrue(service.refundLatePayment(21L));

        // Có khoản mới đang chờ hoàn, nên đơn không còn là "đã hoàn xong".
        assertEquals("REFUND_PENDING", order.getPaymentStatus());
        verify(notificationClient).requestNotification(any());
    }

    @Test
    void latePaymentRefundLeavesActiveOrdersAlone() {
        when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order("AWAITING_DISPATCH", "PAID")));

        assertFalse(service.refundLatePayment(21L));

        verify(paymentRefundClient, never()).refundOrder(any(), any(), any());
    }

    /// Đơn gửi hàng / thuê ô đã trả tiền rồi huỷ trước khi bỏ hàng cũng được tạo yêu cầu hoàn.
    @Test
    void refundsPaidLockerOrdersThatWereCanceledToo() {
        for (String type : new String[]{"SEND", "RENTAL"}) {
            LockerOrder order = order("CANCELED", "PAID");
            order.setType(type);
            order.setTotalPrice(BigDecimal.valueOf(15000));
            order.setPaidAmount(BigDecimal.valueOf(15000));
            when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order));
            when(paymentRefundClient.refundOrder(eq(21L), eq("Đơn ORD-21 do khách hàng chủ động huỷ đơn"), eq(44L)))
                    .thenReturn(ApiResponse.ok(new OrderRefundResult(21L, BigDecimal.valueOf(15000), 1)));

            assertTrue(service.refundCanceledOrder(21L, 44L), type);
            assertEquals("REFUND_PENDING", order.getPaymentStatus(), type);
        }
    }

    /// Phiếu hoàn nói rõ ai huỷ và vì sao đơn đóng (thay cho câu mơ hồ "Đơn … bị huỷ").
    @Test
    void refundReasonSaysWhyTheDroneOrderClosed() {
        LockerOrder failed = order("CANCELED", "PAID");
        failed.setFailureReason("WEATHER");
        failed.setStaffNote("Gió vượt ngưỡng");
        assertEquals("Đơn drone ORD-21 giao không hoàn tất: Tạm dừng bay do thời tiết hoặc lệnh điều hành (Gió vượt ngưỡng)",
                DroneRefundService.refundReason(failed));

        LockerOrder canceled = order("CANCELED", "PAID");
        canceled.setCancelReason(2);
        assertEquals("Đơn drone ORD-21 bị huỷ trước khi bay: Drone lỗi", DroneRefundService.refundReason(canceled));

        assertEquals("Đơn drone ORD-21 bị hệ thống/điều phối huỷ (chưa rõ lý do)",
                DroneRefundService.refundReason(order("CANCELED", "PAID")));
    }

    /// Giải thích rõ tác nhân và nguyên nhân khi huỷ đơn thường hoặc gặp lỗi ô tủ kiosk.
    @Test
    void refundReasonIdentifiesWhoCanceledAndKioskBoxFaults() {
        LockerOrder lockerOrder = order("CANCELED", "PAID");
        lockerOrder.setType("SEND");

        assertEquals(
                "Đơn ORD-21 do khách hàng chủ động huỷ đơn",
                DroneRefundService.refundReason(
                        lockerOrder, 44L, List.of(history("INITIALIZED", "CANCELED", 44L, "Khách hàng chủ động huỷ đơn"))));

        assertEquals(
                "Đơn ORD-21 bị quản trị viên huỷ đơn",
                DroneRefundService.refundReason(
                        lockerOrder, 1L, List.of(history("INITIALIZED", "CANCELED", 1L, "Quản trị viên huỷ đơn"))));

        assertEquals(
                "Đơn ORD-21 bị hệ thống tự hủy: không xác nhận bỏ đồ trong 24 giờ; đã nhả ô",
                DroneRefundService.refundReason(
                        lockerOrder, null,
                        List.of(history("INITIALIZED", "CANCELED", null, "Tự hủy: không xác nhận bỏ đồ trong 24 giờ; đã nhả ô"))));

        assertEquals(
                "Đơn ORD-21 do khách hàng chủ động huỷ đơn (Khách báo sự cố ô tủ kiosk: Kẹt cửa)",
                DroneRefundService.refundReason(
                        lockerOrder, 44L,
                        List.of(
                                history("INITIALIZED", "INITIALIZED", 44L, "Khách báo sự cố ô tủ kiosk: Kẹt cửa"),
                                history("INITIALIZED", "CANCELED", 44L, "Khách hàng chủ động huỷ đơn"))));

        LockerOrder kioskFaultOrder = order("CANCELED", "PAID");
        kioskFaultOrder.setType("SEND");
        kioskFaultOrder.setBoxIncidentOpenedAt(LocalDateTime.now());
        assertEquals(
                "Đơn ORD-21 bị hệ thống huỷ do sự cố ô tủ kiosk (Hệ thống/Kiosk ghi nhận sự cố ô tủ khi mở ô)",
                DroneRefundService.refundReason(
                        kioskFaultOrder, null,
                        List.of(history("INITIALIZED", "INITIALIZED", null, "Hệ thống/Kiosk ghi nhận sự cố ô tủ khi mở ô"))));
    }

    private static OrderStatusHistory history(String oldStatus, String newStatus, Long actorId, String note) {
        OrderStatusHistory item = new OrderStatusHistory();
        item.setOrderId(21L);
        item.setOldStatus(oldStatus);
        item.setNewStatus(newStatus);
        item.setChangedByUserId(actorId);
        item.setNote(note);
        return item;
    }

    private LockerOrder order(String status, String paymentStatus) {
        LockerOrder order = new LockerOrder();
        order.setId(21L);
        order.setOrderCode("ORD-21");
        order.setUserId(44L);
        order.setType("DRONE_DELIVERY");
        order.setStatus(status);
        order.setPaymentStatus(paymentStatus);
        return order;
    }
}
