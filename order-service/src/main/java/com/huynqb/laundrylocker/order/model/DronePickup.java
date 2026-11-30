package com.huynqb.laundrylocker.order.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/// Một lần KTV drone tới nhà người gửi lấy kiện cho một đơn drone. Tạo khi đơn được thanh toán.
@Entity
@EntityListeners(DroneWorkChangeListener.class)
@Table(name = "drone_pickups")
@Getter
@Setter
public class DronePickup {

    /// Chưa có KTV: đang tìm người rảnh gần người gửi nhất.
    public static final String SEARCHING = "SEARCHING";
    /// Đã mời một KTV, chờ người đó nhận hoặc từ chối trước `offerExpiresAt`.
    public static final String OFFERED = "OFFERED";
    /// KTV đã nhận việc và đang tới điểm lấy hàng.
    public static final String ACCEPTED = "ACCEPTED";
    /// KTV đã cầm kiện.
    public static final String PICKED_UP = "PICKED_UP";
    /// Tới nơi nhưng không lấy được (khách vắng, kiện sai khai báo…) — đơn giao không hoàn tất.
    public static final String FAILED = "FAILED";
    /// Đơn đóng trước khi lấy hàng.
    public static final String CANCELED = "CANCELED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false, unique = true)
    private Long orderId;

    @Column(nullable = false, length = 30)
    private String status;

    @Column(name = "technician_id")
    private Long technicianId;

    @Column(name = "technician_distance_meters")
    private Integer technicianDistanceMeters;

    /// Mã người gửi đọc cho KTV lúc giao kiện.
    @Column(name = "pickup_code", nullable = false, length = 6)
    private String pickupCode;

    @Column(name = "offered_at")
    private LocalDateTime offeredAt;

    @Column(name = "offer_expires_at")
    private LocalDateTime offerExpiresAt;

    @Column(name = "accepted_at")
    private LocalDateTime acceptedAt;

    @Column(name = "picked_up_at")
    private LocalDateTime pickedUpAt;

    @Column(name = "assigned_by_user_id")
    private Long assignedByUserId;

    @Column(name = "failed_at")
    private LocalDateTime failedAt;

    @Column(name = "failure_reason", length = 40)
    private String failureReason;

    @Column(name = "failure_note", length = 500)
    private String failureNote;

    /// Ghi chú của KTV lúc lấy hàng.
    @Column(name = "pickup_note", length = 500)
    private String pickupNote;

    @Column(name = "pickup_photo_public_id", length = 255)
    private String pickupPhotoPublicId;

    @Column(name = "pickup_photo_url", length = 1000)
    private String pickupPhotoUrl;

    @Column(name = "pickup_photo_captured_at")
    private LocalDateTime pickupPhotoCapturedAt;

    /// F1-G15 — số cân tại nhà người gửi (lần cân gần nhất), lúc cân, số lần cân (khách bớt hàng thì cân lại).
    @Column(name = "weighed_grams")
    private Integer weighedGrams;

    @Column(name = "weighed_at")
    private LocalDateTime weighedAt;

    @Column(name = "weigh_count", nullable = false)
    private int weighCount;

    /// Ảnh kiện trên cân (thấy số cân).
    @Column(name = "scale_photo_public_id", length = 255)
    private String scalePhotoPublicId;

    @Column(name = "scale_photo_url", length = 1000)
    private String scalePhotoUrl;

    /// Phụ phí cân lệch tính tại nhà (null = không lệch). Khách trả bằng QR trước khi KTV nhận kiện.
    @Column(name = "weight_surcharge", precision = 12, scale = 2)
    private java.math.BigDecimal weightSurcharge;

    /// Người giao kiện ký xác nhận trên máy KTV.
    @Column(name = "signer_name", length = 120)
    private String signerName;

    @Column(name = "signature_public_id", length = 255)
    private String signaturePublicId;

    @Column(name = "signature_url", length = 1000)
    private String signatureUrl;

    /// Điểm bất thường KTV đánh dấu, mã cách nhau dấu phẩy (xem DronePickupAnomalies).
    @Column(name = "anomalies", length = 300)
    private String anomalies;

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

    /// KTV đang bị lần lấy hàng này giữ chân (được mời hoặc đã nhận, chưa lấy xong).
    public boolean holdsTechnician() {
        return OFFERED.equals(status) || ACCEPTED.equals(status);
    }
}
