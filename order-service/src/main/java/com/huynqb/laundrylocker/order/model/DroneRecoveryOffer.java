package com.huynqb.laundrylocker.order.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/// F1-G30 — lời mời thu hồi gửi cho một KTV đang trực trong bán kính sự cố. Ai bấm "Nhận việc" trước thì
/// thành người thu hồi (CLAIMED), lời mời của những người còn lại rút lại (WITHDRAWN).
@Entity
@EntityListeners(DroneWorkChangeListener.class)
@Table(name = "drone_recovery_offers")
@Getter
@Setter
public class DroneRecoveryOffer {
    public static final String OFFERED = "OFFERED";
    public static final String CLAIMED = "CLAIMED";
    public static final String WITHDRAWN = "WITHDRAWN";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "incident_id", nullable = false)
    private Long incidentId;
    @Column(name = "technician_id", nullable = false)
    private Long technicianId;
    /// LOCKER_TECHNICIAN | DRONE_TECHNICIAN
    @Column(name = "technician_type", nullable = false, length = 30)
    private String technicianType;
    @Column(name = "distance_m", nullable = false)
    private Integer distanceM;
    @Column(name = "radius_m", nullable = false)
    private Integer radiusM;
    /// Tủ KTV tủ phụ trách (nơi bàn giao kiện mặc định); null với KTV drone.
    @Column(name = "responsibility_locker_id")
    private Long responsibilityLockerId;
    @Column(nullable = false, length = 20)
    private String status;
    @Column(name = "offered_at", nullable = false, updatable = false)
    private LocalDateTime offeredAt;
    @Column(name = "responded_at")
    private LocalDateTime respondedAt;
    @Column(name = "offered_latitude")
    private Double offeredLatitude;
    @Column(name = "offered_longitude")
    private Double offeredLongitude;
    @Column(name = "claimed_latitude")
    private Double claimedLatitude;
    @Column(name = "claimed_longitude")
    private Double claimedLongitude;

    @PrePersist
    void onCreate() {
        if (offeredAt == null) {
            offeredAt = LocalDateTime.now();
        }
    }
}
