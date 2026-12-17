package com.huynqb.laundrylocker.order.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/// Mốc toạ độ GPS trong quá trình KTV di chuyển và tìm kiếm kiện hàng sự cố drone.
@Entity
@Table(name = "drone_recovery_track_points")
@Getter
@Setter
public class DroneRecoveryTrackPoint {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "incident_id", nullable = false)
    private Long incidentId;

    @Column(name = "technician_id", nullable = false)
    private Long technicianId;

    @Column(name = "recovery_status", nullable = false, length = 40)
    private String recoveryStatus;

    /// OFFER | ASSIGN | CLAIM | ACCEPT | START_SEARCHING | PRESENCE | SUBMIT
    @Column(nullable = false, length = 30)
    private String source;

    @Column(nullable = false)
    private Double latitude;

    @Column(nullable = false)
    private Double longitude;

    @Column(name = "accuracy_m")
    private Double accuracyM;

    @Column(name = "recorded_at", nullable = false, updatable = false)
    private LocalDateTime recordedAt;

    @PrePersist
    void onCreate() {
        if (recordedAt == null) {
            recordedAt = LocalDateTime.now();
        }
    }
}
