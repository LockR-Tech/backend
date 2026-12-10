package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.order.client.DronePositionClient;
import com.huynqb.laundrylocker.order.dto.DronePositionUpdate;
import com.huynqb.laundrylocker.order.dto.admin.LockerInfo;
import com.huynqb.laundrylocker.order.model.DroneMission;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Phát vị trí drone của đơn DEMO cho bản đồ trực tiếp.
 *
 * <p>Đơn DEMO không có drone thật nên vị trí là điểm nội suy trên đoạn thẳng tủ gửi →
 * tủ nhận, theo chặng hiện tại và thời gian đã trôi trong chặng. Đơn STANDARD không
 * phát gì ở đây: vị trí thật phải đến từ telemetry của drone.
 */
@Component
@RequiredArgsConstructor
public class DronePositionBroadcaster {

    /// Phần quãng đường đã đi khi BẮT ĐẦU mỗi chặng (0 = tại tủ gửi, 1 = tại tủ nhận).
    private static final Map<String, double[]> STAGE_PROGRESS = Map.of(
            "LAUNCHING", new double[] {0.0, 0.0},
            "DEPARTED", new double[] {0.0, 0.25},
            "EN_ROUTE", new double[] {0.25, 0.80},
            "APPROACHING", new double[] {0.80, 1.0},
            "ARRIVED", new double[] {1.0, 1.0});

    private final AdminReferenceResolver references;
    private final DronePositionClient positionClient;
    private final DroneFlightTrackRecorder trackRecorder;

    /// Nhớ toạ độ tủ để không gọi locker-service mỗi giây, nhưng chỉ trong một phút: admin dời tủ
    /// (sửa toạ độ) thì chuyến bay mô phỏng kế tiếp phải bay tới chỗ mới mà không cần khởi động lại.
    static final long LOCKER_COORDINATES_TTL_MS = 60_000;

    private final Map<Long, CachedCoordinates> lockerCoordinates = new ConcurrentHashMap<>();

    private record CachedCoordinates(double[] coordinates, long fetchedAtMs) {
    }

    /// Lỗi tra toạ độ hay lỗi gửi đều bị nuốt: bản đồ chỉ là phần hiển thị, không được
    /// làm chậm hay làm hỏng việc đẩy chặng.
    public void broadcast(LockerOrder order, DroneMission mission, LocalDateTime now, long stageDelayMs) {
        try {
            DronePositionUpdate position = positionOf(order, mission, now, stageDelayMs);
            if (position != null) {
                // F1-G25 — không ghi độ cao (admin chỉ xem tốc độ và pin).
                trackRecorder.record(new DroneFlightTrackRecorder.Point(
                        order.getId(), mission.getId(), mission.getDroneCode(), mission.getStatus(),
                        position.lat(), position.lng(), null, position.heading(), position.speed(), position.battery(),
                        DroneFlightTrackRecorder.DRONE_SIMULATED, position.ts()));
                positionClient.publish(order.getId(), position);
            }
        } catch (Exception ignored) {
            // Xem chú thích trên.
        }
    }

    DronePositionUpdate positionOf(LockerOrder order, DroneMission mission, LocalDateTime now, long stageDelayMs) {
        double[] range = STAGE_PROGRESS.get(mission.getStatus());
        if (range == null) {
            return null;
        }
        Long sourceId = mission.getSourceLockerId() != null ? mission.getSourceLockerId() : order.getSourceLockerId();
        Long destinationId =
                order.getDestinationLockerId() != null ? order.getDestinationLockerId() : order.getLockerId();
        double[] source = coordinates(sourceId);
        double[] destination = coordinates(destinationId);
        if (source == null || destination == null) {
            return null;
        }

        double[] point = interpolate(mission.getStatus(), mission.getUpdatedAt(), now, stageDelayMs, source, destination);
        return new DronePositionUpdate(
                mission.getStatus().toLowerCase(),
                point[0],
                point[1],
                bearing(source, destination),
                etaMinutes(mission.getStatus()),
                simulatedSpeedMs(mission.getStatus()),
                mission.getBatteryPercentAtLaunch(),
                System.currentTimeMillis());
    }

    /// F1-G25 — tốc độ drone DEMO theo chặng (m/s). Đơn DEMO nén cả chuyến vào vài nhịp 15 giây nên lấy
    /// quãng đường / thời gian sẽ ra số vô lý (hàng trăm m/s); dùng tốc độ bay thường của S550 cho từng chặng.
    /// Pin DEMO = pin drone lúc cất cánh (không có số đo dọc đường).
    static Double simulatedSpeedMs(String stage) {
        return switch (stage == null ? "" : stage) {
            case "LAUNCHING", "ARRIVED" -> 0.0;
            case "DEPARTED" -> 4.0;
            case "EN_ROUTE" -> RETURN_FALLBACK_SPEED_MS;
            case "APPROACHING" -> 3.0;
            default -> null;
        };
    }

    /// Điểm drone DEMO trên đoạn thẳng tủ gửi → tủ nhận: phần quãng đường của chặng + thời gian đã trôi
    /// trong chặng. Dùng chung cho luồng STOMP và API chi tiết đơn, để bản đồ và ô toạ độ cùng một số.
    /// null khi chặng không phải chặng bay.
    static double[] interpolate(
            String stage, LocalDateTime stageStartedAt, LocalDateTime now, long stageDelayMs,
            double[] source, double[] destination) {
        double[] range = STAGE_PROGRESS.get(stage);
        if (range == null || source == null || destination == null) {
            return null;
        }
        double inStage = 0;
        if (stageStartedAt != null && stageDelayMs > 0) {
            long elapsed = Duration.between(stageStartedAt, now).toMillis();
            inStage = Math.max(0, Math.min(1, (double) elapsed / stageDelayMs));
        }
        double progress = range[0] + (range[1] - range[0]) * inStage;
        return new double[] {
            source[0] + (destination[0] - source[0]) * progress,
            source[1] + (destination[1] - source[1]) * progress
        };
    }

    // ------------------------------------------------------------------ chặng bay về (F1-G21)

    /// Tên chặng bay về trên luồng vị trí và đường bay đã lưu.
    public static final String RETURNING_STAGE = "RETURNING";

    /// Ước tính (không có số đo) không bao giờ đặt drone đúng vào trạm: chỉ xác nhận "đã về" mới đưa drone về đó.
    static final double RETURN_ESTIMATE_CAP = 0.95;
    /// Không biết thời gian chuyến bay đi thì ước theo quãng đường với tốc độ bay hành trình này.
    static final double RETURN_FALLBACK_SPEED_MS = 8.0;
    static final long RETURN_MIN_DURATION_MS = 60_000;

    /// Bộ giả lập đơn DEMO: phát vị trí drone đang bay từ tủ nhận về trạm nhà (cùng nhịp với chặng bay đi).
    public void broadcastReturn(LockerOrder order, DroneMission mission, LocalDateTime now, long stageDelayMs) {
        try {
            Long destinationId =
                    order.getDestinationLockerId() != null ? order.getDestinationLockerId() : order.getLockerId();
            Long stationId = mission.getReturnStationId() != null
                    ? mission.getReturnStationId()
                    : (mission.getSourceLockerId() != null ? mission.getSourceLockerId() : order.getSourceLockerId());
            double[] from = coordinates(destinationId);
            double[] station = coordinates(stationId);
            double[] point = returnPoint(order, mission, from, station, now, stageDelayMs);
            if (point == null) {
                return;
            }
            long durationMs = returnDurationMs(order, mission, from, station, stageDelayMs);
            long elapsedMs = mission.getReturnStartedAt() == null
                    ? 0 : Duration.between(mission.getReturnStartedAt(), now).toMillis();
            int eta = (int) Math.max(0, Math.ceil((durationMs - elapsedMs) / 60_000.0));
            long ts = System.currentTimeMillis();
            double heading = bearing(from, station);
            Double speed = returnSpeedMs(mission);
            Integer battery = mission.getBatteryPercentAtLaunch();
            trackRecorder.record(new DroneFlightTrackRecorder.Point(
                    order.getId(), mission.getId(), mission.getDroneCode(), RETURNING_STAGE,
                    point[0], point[1], null, heading, speed, battery,
                    DroneFlightTrackRecorder.DRONE_SIMULATED, ts));
            positionClient.publish(order.getId(), new DronePositionUpdate(
                    RETURNING_STAGE.toLowerCase(), point[0], point[1], heading, eta, speed, battery, ts));
        } catch (Exception ignored) {
            // Bản đồ chỉ là phần hiển thị.
        }
    }

    /**
     * Vị trí drone trong chặng bay về khi không có số đo thật: điểm trên đoạn thẳng tủ nhận → trạm, theo thời gian
     * đã bay về so với thời gian dự kiến của chặng ({@link #returnDurationMs}). Đã xác nhận về ⇒ đúng toạ độ trạm.
     * null khi chặng bay về đã đóng (drone đổi trạng thái ở nơi khác) hoặc thiếu toạ độ.
     */
    static double[] returnPoint(
            LockerOrder order, DroneMission mission, double[] from, double[] station, LocalDateTime now,
            long stageDelayMs) {
        if (mission == null || mission.getReturnStatus() == null || station == null) {
            return null;
        }
        if (DroneReturnFlightService.RETURNED.equals(mission.getReturnStatus())) {
            return station;
        }
        if (!DroneReturnFlightService.isPending(mission.getReturnStatus()) || from == null) {
            return null;
        }
        long durationMs = returnDurationMs(order, mission, from, station, stageDelayMs);
        long elapsedMs = mission.getReturnStartedAt() == null
                ? 0 : Math.max(0, Duration.between(mission.getReturnStartedAt(), now).toMillis());
        double progress = Math.min((double) elapsedMs / durationMs, RETURN_ESTIMATE_CAP);
        return new double[] {
            from[0] + (station[0] - from[0]) * progress,
            from[1] + (station[1] - from[1]) * progress
        };
    }

    /// Thời gian dự kiến của chặng bay về: đơn DEMO = ba nhịp chặng (khớp bộ giả lập tự xác nhận); đơn thật = thời
    /// gian chuyến bay đi (phóng → đáp tủ nhận), không có thì quãng đường / tốc độ hành trình. Ít nhất 1 phút.
    static long returnDurationMs(
            LockerOrder order, DroneMission mission, double[] from, double[] station, long stageDelayMs) {
        if (order != null && "DEMO".equalsIgnoreCase(order.getFulfillmentMode()) && stageDelayMs > 0) {
            return Math.max(1, DroneReturnFlightService.DEMO_RETURN_STAGES * stageDelayMs);
        }
        LocalDateTime launched = mission.getLaunchingAt();
        LocalDateTime landed = mission.getLandedAt() != null ? mission.getLandedAt() : mission.getDepositedAt();
        if (launched != null && landed != null && landed.isAfter(launched)) {
            return Math.max(RETURN_MIN_DURATION_MS, Duration.between(launched, landed).toMillis());
        }
        if (from != null && station != null) {
            long byDistance = (long) (distanceM(from, station) / RETURN_FALLBACK_SPEED_MS * 1000);
            return Math.max(RETURN_MIN_DURATION_MS, byDistance);
        }
        return RETURN_MIN_DURATION_MS;
    }

    /// F1-G25 — tốc độ drone DEMO chặng bay về: tốc độ hành trình khi đang bay, 0 khi đã về trạm.
    static Double returnSpeedMs(DroneMission mission) {
        if (mission == null || mission.getReturnStatus() == null) {
            return null;
        }
        return DroneReturnFlightService.RETURNED.equals(mission.getReturnStatus()) ? 0.0 : RETURN_FALLBACK_SPEED_MS;
    }

    static double distanceM(double[] a, double[] b) {
        double dLat = Math.toRadians(b[0] - a[0]);
        double dLng = Math.toRadians(b[1] - a[1]);
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(a[0])) * Math.cos(Math.toRadians(b[0])) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 6_371_000 * 2 * Math.atan2(Math.sqrt(h), Math.sqrt(1 - h));
    }

    double[] coordinates(Long lockerId) {
        if (lockerId == null) {
            return null;
        }
        long nowMs = System.currentTimeMillis();
        CachedCoordinates cached = lockerCoordinates.get(lockerId);
        if (cached != null && nowMs - cached.fetchedAtMs() < LOCKER_COORDINATES_TTL_MS) {
            return cached.coordinates();
        }
        LockerInfo locker = references.lockers(List.of(lockerId)).get(lockerId);
        if (locker == null || locker.latitude() == null || locker.longitude() == null) {
            return null;
        }
        double[] coordinates = {locker.latitude(), locker.longitude()};
        lockerCoordinates.put(lockerId, new CachedCoordinates(coordinates, nowMs));
        return coordinates;
    }

    /// Hướng mũi drone, độ (0 = Bắc, thuận kim đồng hồ).
    static double bearing(double[] from, double[] to) {
        double lat1 = Math.toRadians(from[0]);
        double lat2 = Math.toRadians(to[0]);
        double deltaLng = Math.toRadians(to[1] - from[1]);
        double y = Math.sin(deltaLng) * Math.cos(lat2);
        double x = Math.cos(lat1) * Math.sin(lat2) - Math.sin(lat1) * Math.cos(lat2) * Math.cos(deltaLng);
        return (Math.toDegrees(Math.atan2(y, x)) + 360) % 360;
    }

    private static Integer etaMinutes(String stage) {
        return switch (stage) {
            case "LAUNCHING" -> 9;
            case "DEPARTED" -> 8;
            case "EN_ROUTE" -> 6;
            case "APPROACHING" -> 2;
            default -> 0;
        };
    }
}
