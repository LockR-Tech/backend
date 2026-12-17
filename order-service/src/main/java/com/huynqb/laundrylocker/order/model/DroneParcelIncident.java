package com.huynqb.laundrylocker.order.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDateTime;

@Entity
@EntityListeners(DroneWorkChangeListener.class)
@Table(name = "drone_parcel_incidents")
@Getter
@Setter
public class DroneParcelIncident {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "incident_code", nullable = false, unique = true, length = 64)
    private String incidentCode;
    @Column(name = "order_id", nullable = false, unique = true)
    private Long orderId;
    @Column(name = "mission_id", nullable = false, unique = true)
    private Long missionId;
    @Column(name = "drone_unit_id", nullable = false)
    private Long droneUnitId;
    @Column(name = "drone_code", nullable = false, length = 80)
    private String droneCode;
    @Column(name = "reported_by_user_id", nullable = false)
    private Long reportedByUserId;
    @Column(name = "idempotency_key", nullable = false, unique = true, length = 120)
    private String idempotencyKey;
    @Column(nullable = false, length = 1000)
    private String reason;
    @Column(nullable = false, length = 50)
    private String status;
    @Column(name = "parcel_status", nullable = false, length = 40)
    private String parcelStatus;
    @Column(name = "recovery_status", nullable = false, length = 40)
    private String recoveryStatus;
    @Column(name = "inspection_status", nullable = false, length = 40)
    private String inspectionStatus;
    @Column(name = "redelivery_status", nullable = false, length = 40)
    private String redeliveryStatus;
    @Column(name = "compensation_status", nullable = false, length = 40)
    private String compensationStatus;
    @Column(name = "return_flight_status", nullable = false, length = 50)
    private String returnFlightStatus;
    @Column(name = "drop_latitude")
    private Double dropLatitude;
    @Column(name = "drop_longitude")
    private Double dropLongitude;
    @Column(name = "gps_accuracy_m")
    private Double gpsAccuracyM;
    @Column(name = "gps_source", nullable = false, length = 30)
    private String gpsSource;
    @Column(name = "telemetry_observed_at")
    private Instant telemetryObservedAt;
    @Column(name = "telemetry_stale", nullable = false)
    private boolean telemetryStale;
    @Column(name = "telemetry_json", columnDefinition = "TEXT")
    private String telemetryJson;
    @Column(name = "camera_status", nullable = false, length = 30)
    private String cameraStatus;
    @Column(name = "camera_snapshot_url", length = 1000)
    private String cameraSnapshotUrl;
    @Column(name = "inspection_report_id")
    private Long inspectionReportId;
    @Column(name = "recovery_assigned_to_user_id")
    private Long recoveryAssignedToUserId;
    @Column(name = "recovery_locker_id")
    private Long recoveryLockerId;
    // Snapshot of the drone station the found parcel was dispatched to (recoveryLockerId) at verification time.
    @Column(name = "recovery_station_dispatched_at")
    private LocalDateTime recoveryStationDispatchedAt;
    @Column(name = "recovery_station_name")
    private String recoveryStationName;
    @Column(name = "recovery_station_address", length = 500)
    private String recoveryStationAddress;
    @Column(name = "recovery_station_latitude")
    private Double recoveryStationLatitude;
    @Column(name = "recovery_station_longitude")
    private Double recoveryStationLongitude;
    @Column(name = "recovery_station_distance_m")
    private Integer recoveryStationDistanceM;
    @Column(name = "recovery_station_drone_available")
    private Boolean recoveryStationDroneAvailable;
    @Column(name = "recovery_started_at")
    private LocalDateTime recoveryStartedAt;
    @Column(name = "recovery_submitted_at")
    private LocalDateTime recoverySubmittedAt;
    @Column(name = "recovery_verified_at")
    private LocalDateTime recoveryVerifiedAt;
    @Column(name = "recovery_outcome", length = 30)
    private String recoveryOutcome;
    @Column(name = "parcel_condition", length = 30)
    private String parcelCondition;
    @Column(name = "recovery_note", length = 2000)
    private String recoveryNote;
    @Column(name = "recovered_latitude")
    private Double recoveredLatitude;
    @Column(name = "recovered_longitude")
    private Double recoveredLongitude;
    @Column(name = "recovered_gps_accuracy_m")
    private Double recoveredGpsAccuracyM;
    @Column(name = "returned_to_hub_at")
    private LocalDateTime returnedToHubAt;
    @Column(name = "returned_to_hub_by_user_id")
    private Long returnedToHubByUserId;
    @Column(name = "redelivery_order_id")
    private Long redeliveryOrderId;
    @Column(name = "compensation_reference", length = 160)
    private String compensationReference;
    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;
    @Column(name = "closed_at")
    private LocalDateTime closedAt;
    /// F1-G30 — PARCEL_DROP (KTV/admin báo rơi kiện) | DRONE_STALLED (hệ thống thấy drone dừng bất thường).
    @Column(name = "incident_kind", nullable = false, length = 30)
    private String incidentKind = DroneIncidentStates.KIND_PARCEL_DROP;
    /// STATIONARY | SIGNAL_LOST — chỉ có ở DRONE_STALLED.
    @Column(name = "stall_reason", length = 30)
    private String stallReason;
    @Column(name = "stalled_since")
    private LocalDateTime stalledSince;
    @Column(name = "auto_detected", nullable = false)
    private boolean autoDetected;
    @Column(name = "recovery_offer_radius_m")
    private Integer recoveryOfferRadiusM;
    @Column(name = "recovery_offered_at")
    private LocalDateTime recoveryOfferedAt;
    @Column(name = "recovery_box_id")
    private Long recoveryBoxId;
    @Column(name = "recovery_box_number")
    private Integer recoveryBoxNumber;
    @Column(name = "recovery_box_pin", length = 20)
    private String recoveryBoxPin;
    @Column(name = "recovery_box_deposited_at")
    private LocalDateTime recoveryBoxDepositedAt;
    @Column(name = "recovery_storage_confirmed_at")
    private LocalDateTime recoveryStorageConfirmedAt;
    @Column(name = "recovery_storage_confirmed_by")
    private Long recoveryStorageConfirmedBy;
    @Column(name = "recovery_station_hold_until")
    private LocalDateTime recoveryStationHoldUntil;
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
    @Version
    private Long version;

    @PrePersist
    void createTimestamps() {
        createdAt = LocalDateTime.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void updateTimestamp() {
        updatedAt = LocalDateTime.now();
    }
}

