package com.huynqb.laundrylocker.order.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/// F1-G29 — một chuyến bay trong hộp đen (Pi ghi từ lúc arm tới disarm rồi tải lên). File gốc ở ổ đĩa máy chủ
/// (`storageKey` dưới `app.drone.flight-log.storage-dir`); bảng này giữ tóm tắt để tra cứu.
@Entity
@Table(name = "drone_flight_logs")
@Getter
@Setter
public class DroneFlightLog {

    public static final String LINK_REPORTED = "REPORTED";
    public static final String LINK_MATCHED = "MATCHED";
    public static final String LINK_NONE = "NONE";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "drone_code", nullable = false, length = 50)
    private String droneCode;

    @Column(name = "session_id", nullable = false, length = 80)
    private String sessionId;

    @Column(name = "mission_id")
    private Long missionId;

    @Column(name = "order_id")
    private Long orderId;

    @Column(name = "mission_link", nullable = false, length = 20)
    private String missionLink = LINK_NONE;

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;

    @Column(name = "armed_at")
    private LocalDateTime armedAt;

    @Column(name = "disarmed_at")
    private LocalDateTime disarmedAt;

    @Column(name = "ended_at", nullable = false)
    private LocalDateTime endedAt;

    @Column(name = "end_reason", nullable = false, length = 30)
    private String endReason;

    @Column(name = "duration_s")
    private Double durationS;

    @Column(name = "airborne_s")
    private Double airborneS;

    @Column(name = "distance_m")
    private Double distanceM;

    @Column(name = "max_relative_alt_m")
    private Double maxRelativeAltM;

    @Column(name = "max_ground_speed_ms")
    private Double maxGroundSpeedMs;

    @Column(name = "max_climb_ms")
    private Double maxClimbMs;

    @Column(name = "max_tilt_deg")
    private Double maxTiltDeg;

    @Column(name = "battery_start_percent")
    private Integer batteryStartPercent;

    @Column(name = "battery_end_percent")
    private Integer batteryEndPercent;

    @Column(name = "battery_min_percent")
    private Integer batteryMinPercent;

    @Column(name = "voltage_min_v")
    private Double voltageMinV;

    @Column(name = "current_max_a")
    private Double currentMaxA;

    @Column(name = "min_satellites")
    private Integer minSatellites;

    @Column(name = "start_latitude")
    private Double startLatitude;

    @Column(name = "start_longitude")
    private Double startLongitude;

    @Column(name = "end_latitude")
    private Double endLatitude;

    @Column(name = "end_longitude")
    private Double endLongitude;

    /// Các chế độ bay đã dùng, theo thứ tự, ngăn bằng dấu phẩy (GUIDED,AUTO,LAND).
    @Column(length = 500)
    private String modes;

    @Column(name = "message_count")
    private Integer messageCount;

    @Column(name = "track_points")
    private Integer trackPoints;

    @Column(name = "event_count", nullable = false)
    private int eventCount;

    @Column(name = "warning_count", nullable = false)
    private int warningCount;

    @Column(name = "critical_count", nullable = false)
    private int criticalCount;

    @Column(name = "storage_key", nullable = false, length = 200)
    private String storageKey;

    @Column(name = "tlog_bytes", nullable = false)
    private long tlogBytes;

    @Column(name = "tlog_raw_bytes")
    private Long tlogRawBytes;

    @Column(name = "tlog_sha256", nullable = false, length = 64)
    private String tlogSha256;

    @Column(name = "events_sha256", nullable = false, length = 64)
    private String eventsSha256;

    @Column(name = "track_sha256", nullable = false, length = 64)
    private String trackSha256;

    @Column(name = "recorder_version")
    private Integer recorderVersion;

    /// manifest.json đúng như Pi gửi (đã kiểm chữ ký) — để đối chiếu khi cần.
    @Column(nullable = false, columnDefinition = "TEXT")
    private String manifest;

    @Column(name = "uploaded_at", nullable = false)
    private LocalDateTime uploadedAt;
}
