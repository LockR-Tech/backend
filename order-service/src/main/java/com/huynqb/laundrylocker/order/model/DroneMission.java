package com.huynqb.laundrylocker.order.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@EntityListeners(DroneWorkChangeListener.class)
@Table(name = "drone_missions")
@Getter
@Setter
public class DroneMission {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false, unique = true)
    private Long orderId;

    @Column(name = "drone_unit_id")
    private Long droneUnitId;

    @Column(name = "drone_code", length = 80)
    private String droneCode;

    @Column(name = "source_locker_id")
    private Long sourceLockerId;

    @Column(name = "destination_locker_id", nullable = false)
    private Long destinationLockerId;

    @Column(nullable = false, length = 40)
    private String status;

    @Column(name = "assigned_by_user_id")
    private Long assignedByUserId;

    @Column(name = "last_accept_idempotency_key", length = 120)
    private String lastAcceptIdempotencyKey;

    @Column(name = "last_loading_idempotency_key", length = 120)
    private String lastLoadingIdempotencyKey;

    @Column(name = "last_launch_idempotency_key", length = 120)
    private String lastLaunchIdempotencyKey;

    @Column(name = "payload_weight_grams")
    private Integer payloadWeightGrams;

    @Column(name = "seal_code", length = 80)
    private String sealCode;

    @Column(name = "parcel_matched", nullable = false)
    private boolean parcelMatched;

    @Column(name = "payload_secured", nullable = false)
    private boolean payloadSecured;

    @Column(name = "compartment_locked", nullable = false)
    private boolean compartmentLocked;

    /// Phần phí thu thêm vì kiện cân thực tế nặng hơn khối lượng khách khai báo; null
    /// khi chưa cân hoặc không lệch.
    @Column(name = "weight_surcharge", precision = 12, scale = 2)
    private java.math.BigDecimal weightSurcharge;

    @Column(name = "loading_note", length = 500)
    private String loadingNote;

    /// F1-G15 — ảnh lúc gắn kiện lên drone ở trạm.
    @Column(name = "loading_photo_public_id", length = 255)
    private String loadingPhotoPublicId;

    @Column(name = "loading_photo_url", length = 1000)
    private String loadingPhotoUrl;

    @Column(name = "loading_photo_captured_at")
    private LocalDateTime loadingPhotoCapturedAt;

    /// Lưu ý về hàng cho người vận hành kiểm tra trước khi gắn lên drone / phóng.
    @Column(name = "operator_note", length = 500)
    private String operatorNote;

    /// Cân ở trạm trừ cân tại nhà (gram), chỉ ghi khi lệch quá sai số ⇒ chặn phóng tới khi admin duyệt.
    @Column(name = "weight_mismatch_grams")
    private Integer weightMismatchGrams;

    @Column(name = "weight_mismatch_approved_by")
    private Long weightMismatchApprovedBy;

    @Column(name = "weight_mismatch_approved_at")
    private LocalDateTime weightMismatchApprovedAt;

    @Column(name = "weight_mismatch_note", length = 500)
    private String weightMismatchNote;

    @Column(name = "loaded_by_user_id")
    private Long loadedByUserId;

    @Column(name = "loaded_at")
    private LocalDateTime loadedAt;

    @Column(name = "ready_to_launch_at")
    private LocalDateTime readyToLaunchAt;

    @Column(name = "launching_at")
    private LocalDateTime launchingAt;

    @Column(name = "battery_percent_at_launch")
    private Integer batteryPercentAtLaunch;

    /// Drone tới tủ nhận (chặng ARRIVED).
    @Column(name = "landed_at")
    private LocalDateTime landedAt;

    /// Hàng vào ô nhận, và người xác nhận (null khi bộ giả lập/telemetry tự đẩy).
    @Column(name = "deposited_at")
    private LocalDateTime depositedAt;

    @Column(name = "deposited_by_user_id")
    private Long depositedByUserId;

    /// Kết thúc mà không giao được hàng: đội bay huỷ trước khi phóng (status CANCELED) hoặc
    /// chuyến bay thất bại (status FAILED). Null khi nhiệm vụ còn chạy hoặc đã giao xong.
    @Column(name = "ended_at")
    private LocalDateTime endedAt;

    @Column(name = "ended_by_user_id")
    private Long endedByUserId;

    /// Cùng bảng mã với `orders.cancel_reason` của đơn drone (1 thời tiết … 5 khác).
    @Column(name = "end_reason")
    private Integer endReason;

    @Column(name = "end_note", length = 500)
    private String endNote;

    /// Chặng bay lúc chuyến bay thất bại; null với nhiệm vụ huỷ trước khi phóng.
    @Column(name = "failed_stage", length = 40)
    private String failedStage;

    /// F1-G19 — chặng bay về trạm nhà sau khi thả hàng. Null với nhiệm vụ chưa giao xong hoặc giao
    /// trước bản này. Xem {@link com.huynqb.laundrylocker.order.service.DroneReturnFlightService}.
    @Column(name = "return_status", length = 20)
    private String returnStatus;

    /// Trạm drone bay về (trạm hoạt động của drone lúc thả hàng).
    @Column(name = "return_station_id")
    private Long returnStationId;

    @Column(name = "return_started_at")
    private LocalDateTime returnStartedAt;

    @Column(name = "return_overdue_at")
    private LocalDateTime returnOverdueAt;

    @Column(name = "returned_at")
    private LocalDateTime returnedAt;

    @Column(name = "returned_by_user_id")
    private Long returnedByUserId;

    /// TECHNICIAN / ADMIN / TELEMETRY / SIMULATOR / SYSTEM.
    @Column(name = "return_confirm_source", length = 20)
    private String returnConfirmSource;

    @Column(name = "return_battery_percent")
    private Integer returnBatteryPercent;

    @Column(name = "return_note", length = 500)
    private String returnNote;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
