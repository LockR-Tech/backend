package com.huynqb.laundrylocker.notification.service;

import com.huynqb.laundrylocker.common.dto.NotificationRequest;
import com.huynqb.laundrylocker.notification.dto.DeliveryStatusNotificationRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/// F1-G21 — chỉ người ra tủ lấy hàng mới nhận câu "vui lòng ra nhận"; người gửi đơn cho người khác nhận câu trung tính.
class DeliveryNotificationServiceTest {

    private final NotificationService notifications = mock(NotificationService.class);
    private final DeliveryNotificationService service = new DeliveryNotificationService(notifications);

    @SuppressWarnings("unchecked")
    private Sent send(DeliveryStatusNotificationRequest request) {
        service.notifyDeliveryStatus(request);
        ArgumentCaptor<NotificationRequest> notification = ArgumentCaptor.forClass(NotificationRequest.class);
        ArgumentCaptor<Map<String, String>> data = ArgumentCaptor.forClass(Map.class);
        verify(notifications).create(notification.capture(), data.capture());
        return new Sent(notification.getValue(), data.getValue());
    }

    private record Sent(NotificationRequest notification, Map<String, String> data) {
    }

    @Test
    void receiverIsAskedToGetReady() {
        Sent sent = send(new DeliveryStatusNotificationRequest(1L, 55L, "approaching", "2 phút"));

        assertEquals("Drone sắp đến", sent.notification().title());
        assertTrue(sent.notification().message().contains("vui lòng chuẩn bị ra nhận"));
        assertFalse(sent.data().containsKey("audience"));
    }

    @Test
    void senderIsNotAskedToComeOut() {
        Sent sent = send(new DeliveryStatusNotificationRequest(1L, 44L, "approaching", "2 phút", null,
                DeliveryStatusNotificationRequest.SENDER));

        assertEquals("Drone sắp tới tủ nhận", sent.notification().title());
        assertFalse(sent.notification().message().contains("ra nhận"));
        assertEquals("SENDER", sent.data().get("audience"));
        assertEquals(sent.notification().message(), sent.data().get("message"));
    }

    @Test
    void senderArrivedAndReadyAreNeutralToo() {
        Sent arrived = send(new DeliveryStatusNotificationRequest(1L, 44L, "arrived", null, null, "sender"));
        assertFalse(arrived.notification().message().contains("ra nhận"));
    }

    @Test
    void senderReadyForPickupKeepsTheDeadlineNote() {
        Sent ready = send(new DeliveryStatusNotificationRequest(1L, 44L, "ready_for_pickup", null,
                "Người nhận cần lấy hàng trước 22:00 ngày 10/12/2026.", "SENDER"));

        assertEquals("Kiện đã vào tủ nhận", ready.notification().title());
        assertTrue(ready.notification().message().startsWith("Kiện hàng đã vào ô tủ nhận, mã lấy hàng đã gửi"));
        assertTrue(ready.notification().message().endsWith("Người nhận cần lấy hàng trước 22:00 ngày 10/12/2026."));
    }

    @Test
    void otherStagesReadTheSameForSender() {
        Sent departed = send(new DeliveryStatusNotificationRequest(1L, 44L, "departed", null, null, "SENDER"));
        assertEquals("Drone đã rời trạm", departed.notification().title());
        assertEquals("Drone đã cất cánh khỏi tủ nguồn", departed.notification().message());
    }
}
