package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.event.DomainEvent;
import com.huynqb.laundrylocker.common.event.DomainEventNames;
import com.huynqb.laundrylocker.order.config.RabbitConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Lưu lại các mốc toạ độ GPS của KTV đang xử lý sự cố rơi kiện/drone dừng khi locker-service phát sự kiện presence.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TechnicianPresenceEventListener {

    private final DroneParcelIncidentService incidentService;

    @RabbitListener(queues = RabbitConfig.TECHNICIAN_PRESENCE_QUEUE)
    public void onPresenceEvent(DomainEvent event) {
        if (event == null || !DomainEventNames.TECHNICIAN_PRESENCE_UPDATED.equals(event.type())) {
            return;
        }
        Map<String, Object> payload = event.payload();
        if (payload == null) {
            return;
        }
        Long userId = parseLong(payload.get("userId"));
        Double lat = parseDouble(payload.get("latitude"));
        Double lng = parseDouble(payload.get("longitude"));
        Double accuracyM = parseDouble(payload.get("accuracyM"));
        if (userId == null || lat == null || lng == null) {
            return;
        }
        try {
            incidentService.recordPresenceTrack(userId, lat, lng, accuracyM);
        } catch (RuntimeException ex) {
            log.debug("Skipped recording recovery presence track for tech #{}: {}", userId, ex.getMessage());
        }
    }

    private static Long parseLong(Object value) {
        if (value == null) return null;
        if (value instanceof Number n) return n.longValue();
        try {
            return Long.parseLong(value.toString());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static Double parseDouble(Object value) {
        if (value == null) return null;
        if (value instanceof Number n) return n.doubleValue();
        try {
            return Double.parseDouble(value.toString());
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
