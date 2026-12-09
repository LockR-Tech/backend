package com.huynqb.laundrylocker.notification.service;

import com.huynqb.laundrylocker.notification.dto.NotificationResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class WebSocketNotificationService {

    private static final String USER_NOTIFICATION_DESTINATION = "/queue/notifications";
    private static final String BROADCAST_DESTINATION = "/topic/notifications";
    private static final String USER_EVENT_DESTINATION = "/queue/events";

    private final SimpMessagingTemplate messagingTemplate;

    public void sendToUser(Long userId, NotificationResponse notification) {
        try {
            messagingTemplate.convertAndSendToUser(
                    String.valueOf(userId), USER_NOTIFICATION_DESTINATION, notification);
        } catch (Exception ex) {
            log.warn("Failed to send WebSocket notification to user {}: {}", userId, ex.getMessage());
        }
    }

    public void broadcast(NotificationResponse notification) {
        try {
            messagingTemplate.convertAndSend(BROADCAST_DESTINATION, notification);
        } catch (Exception ex) {
            log.warn("Failed to broadcast WebSocket notification: {}", ex.getMessage());
        }
    }

    public void sendToDestination(String destination, Object payload) {
        try {
            messagingTemplate.convertAndSend(destination, payload);
        } catch (Exception ex) {
            log.warn("Failed to send WebSocket message to {}: {}", destination, ex.getMessage());
        }
    }

    /// Tin đồng bộ riêng một người (ví, điểm thưởng đổi) không kèm thông báo: app chỉ tải lại màn liên quan.
    public void sendUserEvent(Long userId, Object event) {
        try {
            messagingTemplate.convertAndSendToUser(String.valueOf(userId), USER_EVENT_DESTINATION, event);
        } catch (Exception ex) {
            log.warn("Failed to send user event to user {}: {}", userId, ex.getMessage());
        }
    }

    public void sendOrderUpdate(Long userId, Object orderUpdate) {
        sendToDestination("/topic/orders", orderUpdate);
        sendToDestination("/topic/notifications", orderUpdate);

        if (orderUpdate instanceof java.util.Map<?, ?> map && map.containsKey("orderId")) {
            Object orderId = map.get("orderId");
            if (orderId != null) {
                sendToDestination("/topic/orders/" + orderId, orderUpdate);
            }
        }

        sendOrderUpdateToUser(userId, orderUpdate);
    }

    /// Tin đơn đổi chỉ gửi vào kênh riêng `/user/queue/orders` của một người (vd người nhận của đơn) — F1-G22.
    public void sendOrderUpdateToUser(Long userId, Object orderUpdate) {
        if (userId != null) {
            try {
                messagingTemplate.convertAndSendToUser(
                        String.valueOf(userId), "/queue/orders", orderUpdate);
            } catch (Exception ex) {
                log.warn("Failed to send order WebSocket message to user {}: {}", userId, ex.getMessage());
            }
        }
    }
}
