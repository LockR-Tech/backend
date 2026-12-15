package com.huynqb.laundrylocker.order.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/// F1-G29 — một sự kiện trong hộp đen (arm/disarm, đổi chế độ, mất GPS, pin yếu, cảnh báo autopilot, mốc giao hàng…).
@Entity
@Table(name = "drone_flight_log_events")
@Getter
@Setter
public class DroneFlightLogEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "flight_log_id", nullable = false)
    private Long flightLogId;

    @Column(name = "occurred_at", nullable = false)
    private LocalDateTime occurredAt;

    @Column(name = "event_type", nullable = false, length = 40)
    private String eventType;

    /// INFO | WARNING | CRITICAL
    @Column(nullable = false, length = 10)
    private String severity;

    @Column(length = 500)
    private String message;

    /// Chi tiết sự kiện (JSON) đúng như Pi ghi.
    @Column(columnDefinition = "TEXT")
    private String data;
}
