package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.order.client.DronePositionClient;
import com.huynqb.laundrylocker.order.client.LockerDroneClient;
import com.huynqb.laundrylocker.order.dto.DronePositionUpdate;
import com.huynqb.laundrylocker.order.dto.DroneTelemetryFrame;
import com.huynqb.laundrylocker.order.dto.DroneTelemetryReport;
import com.huynqb.laundrylocker.order.dto.admin.LockerInfo;
import com.huynqb.laundrylocker.order.model.DroneMission;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.repository.DroneMissionRepository;
import com.huynqb.laundrylocker.order.repository.LockerOrderRepository;
import com.huynqb.laundrylocker.order.settings.OrderRules;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Biến telemetry của drone thật thành tiến trình giao hàng cho đơn STANDARD: tự đẩy chặng
 * bay theo vị trí, phát vị trí cho bản đồ trực tiếp và đồng bộ pin về đội bay.
 *
 * <p>Chặng được suy ra ở đây chứ không tin lời Pi: Pi chỉ báo số đo (toạ độ, đang bay hay
 * đã đáp), còn drone đang ở chặng nào so với tủ gửi/tủ nhận thì backend tính.
 * Đơn DEMO không đụng tới — đã có {@link DroneDeliverySimulator}. Điều phối viên vẫn xác
 * nhận tay được ({@link DroneMissionProgressService#advanceByOperator}) khi mất tín hiệu.
 */
@Slf4j
@Service
public class DroneTelemetryService {

    private static final double EARTH_RADIUS_M = 6_371_000;
    /// Pi gửi 1 bản tin/giây; chặn dày hơn thế để không dội notification-service.
    private static final long POSITION_MIN_INTERVAL_MS = 900;
    private static final long BATTERY_MIN_INTERVAL_MS = 30_000;

    private final DroneMissionRepository missionRepository;
    private final LockerOrderRepository orderRepository;
    private final DroneMissionProgressService progressService;
    private final AdminReferenceResolver references;
    private final DronePositionClient positionClient;
    private final LockerDroneClient lockerDroneClient;
    private final DroneTelemetryRegistry registry;
    private final TransactionTemplate transactions;
    /// Bán kính đã rời / đang tiếp cận / đã tới — admin chỉnh ở nhóm "Kết nối tủ & định vị drone".
    private final OrderRules rules;
    private final DroneFlightTrackRecorder trackRecorder;

    /// Toạ độ tủ không đổi trong lúc bay; nhớ lại để không gọi locker-service mỗi giây.
    private final Map<Long, double[]> lockerCoordinates = new ConcurrentHashMap<>();
    private final Map<String, Long> lastPositionAtMs = new ConcurrentHashMap<>();
    private final Map<String, BatterySync> lastBattery = new ConcurrentHashMap<>();

    /// F1-G19 — drone đáp trong bãi đáp trạm nhà khi đang bay về ⇒ tự xác nhận đã về.
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private DroneReturnFlightService returnFlight;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private DroneLiveTelemetryBlackboxService liveTelemetryBlackbox;

    void setReturnFlight(DroneReturnFlightService returnFlight) {
        this.returnFlight = returnFlight;
    }

    public DroneTelemetryService(
            DroneMissionRepository missionRepository,
            LockerOrderRepository orderRepository,
            DroneMissionProgressService progressService,
            AdminReferenceResolver references,
            DronePositionClient positionClient,
            LockerDroneClient lockerDroneClient,
            DroneTelemetryRegistry registry,
            TransactionTemplate transactions,
            OrderRules rules,
            DroneFlightTrackRecorder trackRecorder) {
        this.missionRepository = missionRepository;
        this.orderRepository = orderRepository;
        this.progressService = progressService;
        this.references = references;
        this.positionClient = positionClient;
        this.lockerDroneClient = lockerDroneClient;
        this.registry = registry;
        this.transactions = transactions;
        this.rules = rules;
        this.trackRecorder = trackRecorder;
    }

    /// Xử lý một bản tin đã qua kiểm chữ ký. Không ném lỗi ra ngoài: hỏng một bản tin
    /// không được làm chết luồng nhận MQTT.
    public void ingest(String droneCode, DroneTelemetryFrame frame) {
        long now = System.currentTimeMillis();
        if (!registry.accept(droneCode, frame, now)) {
            return;
        }
        try {
            if (liveTelemetryBlackbox != null) {
                liveTelemetryBlackbox.onTelemetry(droneCode, frame);
            }
            syncBatteryQuietly(droneCode, frame, now);
            track(droneCode, frame, now);
        } catch (Exception ex) {
            log.warn("Drone telemetry from {} not applied: {}", droneCode, ex.getMessage());
        }
    }

    private void track(String droneCode, DroneTelemetryFrame frame, long now) {
        DroneMission mission = missionRepository
                .findFirstByDroneCodeAndStatusInOrderByIdDesc(droneCode, DroneMissionProgressService.IN_FLIGHT_STAGES)
                .orElse(null);
        if (mission == null) {
            // Không còn chặng giao hàng: có thể drone đang bay về trạm sau khi thả hàng (F1-G19).
            trackReturnFlight(droneCode, frame, now);
            if (returnFlight != null) {
                returnFlight.onTelemetry(droneCode, frame);
            }
            return;
        }
        LockerOrder order = orderRepository.findById(mission.getOrderId()).orElse(null);
        if (order == null || "DEMO".equalsIgnoreCase(order.getFulfillmentMode())) {
            return;
        }
        Route route = routeOf(order, mission);
        String stage = mission.getStatus();
        if (shouldAdvance(stage, frame, route)) {
            stage = transactions.execute(status -> advanceWhileReached(order.getId(), droneCode, frame, route));
        }
        recordTrack(order.getId(), mission.getId(), droneCode, stage, frame, now);
        publishPositionQuietly(order.getId(), droneCode, stage, frame, route, now);
    }

    /// F1-G21 — drone đang bay về trạm: lưu điểm vào đường bay của đơn vừa giao và phát vị trí cho bản đồ (khách,
    /// KTV, admin vẽ drone bay về). Đơn DEMO lẫn đơn thật: drone có Pi gửi telemetry thì số đo là nguồn duy nhất.
    private void trackReturnFlight(String droneCode, DroneTelemetryFrame frame, long now) {
        if (!frame.hasPosition()) {
            return;
        }
        DroneMission mission = missionRepository
                .findFirstByDroneCodeAndReturnStatusInOrderByIdDesc(droneCode, DroneReturnFlightService.PENDING)
                .orElse(null);
        if (mission == null) {
            return;
        }
        Double altitude = frame.position() == null ? null : frame.position().relativeAltM();
        long ts = frame.observedAtMs() == null ? now : frame.observedAtMs();
        trackRecorder.record(new DroneFlightTrackRecorder.Point(
                mission.getOrderId(), mission.getId(), droneCode, DronePositionBroadcaster.RETURNING_STAGE,
                frame.lat(), frame.lng(), altitude, frame.headingDeg(), frame.groundSpeedMs(), frame.batteryPercent(),
                DroneFlightTrackRecorder.DRONE, ts));
        Long last = lastPositionAtMs.get(droneCode);
        if (last != null && now - last < POSITION_MIN_INTERVAL_MS) {
            return;
        }
        lastPositionAtMs.put(droneCode, now);
        try {
            positionClient.publish(mission.getOrderId(), new DronePositionUpdate(
                    DronePositionBroadcaster.RETURNING_STAGE.toLowerCase(), frame.lat(), frame.lng(),
                    frame.headingDeg(), null, frame.groundSpeedMs(), frame.batteryPercent(), ts));
        } catch (Exception ex) {
            log.debug("Return position of drone {} not published: {}", droneCode, ex.getMessage());
        }
    }

    /// Lưu điểm vào đường bay của đơn, kể cả khi notification-service lỗi.
    private void recordTrack(Long orderId, Long missionId, String droneCode, String stage, DroneTelemetryFrame frame, long now) {
        if (stage == null || !frame.hasPosition() || !DroneMissionProgressService.IN_FLIGHT_STAGES.contains(stage)) {
            return;
        }
        Double altitude = frame.position() == null ? null : frame.position().relativeAltM();
        trackRecorder.record(new DroneFlightTrackRecorder.Point(
                orderId, missionId, droneCode, stage, frame.lat(), frame.lng(), altitude, frame.headingDeg(),
                frame.groundSpeedMs(), frame.batteryPercent(), DroneFlightTrackRecorder.DRONE,
                frame.observedAtMs() == null ? now : frame.observedAtMs()));
    }

    /// Khoá đơn rồi mới kiểm lại điều kiện: điều phối viên có thể vừa xác nhận tay cùng chặng.
    /// Đẩy liên tiếp nếu bản tin này thoả nhiều chặng (mất tín hiệu giữa chừng rồi có lại).
    private String advanceWhileReached(Long orderId, String droneCode, DroneTelemetryFrame frame, Route route) {
        LockerOrder order = orderRepository.findByIdForUpdate(orderId).orElse(null);
        DroneMission mission = missionRepository.findByOrderId(orderId).orElse(null);
        if (order == null || mission == null || !droneCode.equals(mission.getDroneCode())) {
            return mission == null ? null : mission.getStatus();
        }
        for (int step = 0; step < DroneMissionProgressService.IN_FLIGHT_STAGES.size(); step++) {
            if (!shouldAdvance(mission.getStatus(), frame, route)) {
                break;
            }
            String next = DroneMissionProgressService.nextStage(mission.getStatus());
            progressService.advance(
                    order, mission, null, "Telemetry drone " + droneCode + ": " + DroneMissionProgressService.stageLabel(next));
        }
        return mission.getStatus();
    }

    /**
     * Bản tin này có chứng tỏ drone đã qua chặng {@code stage} không.
     *
     * <ul>
     *   <li>LAUNCHING → DEPARTED: drone đã rời mặt đất.</li>
     *   <li>DEPARTED → EN_ROUTE: đã xa tủ gửi.</li>
     *   <li>EN_ROUTE → APPROACHING: đã vào vùng tiếp cận tủ nhận.</li>
     *   <li>APPROACHING → ARRIVED: autopilot báo đã đáp, trong bán kính bãi đáp tủ nhận.</li>
     * </ul>
     * Chặng cuối (hàng vào ô, cấp mã mở ô) không tự đẩy: telemetry không biết kiện đã nằm
     * trong ô hay chưa, nên vẫn do điều phối viên xác nhận. Không có toạ độ tủ hoặc GPS
     * chưa khoá thì chỉ chặng cất cánh tự đẩy được; phần còn lại chờ xác nhận tay.
     */
    boolean shouldAdvance(String stage, DroneTelemetryFrame frame, Route route) {
        if ("LAUNCHING".equals(stage)) {
            return frame.airborne();
        }
        if (route == null || !frame.hasPosition()) {
            return false;
        }
        double fromSource = distanceM(route.source(), frame);
        double toDestination = distanceM(route.destination(), frame);
        // Tuyến ngắn hơn ngưỡng mặc định thì co ngưỡng theo chiều dài tuyến.
        double arrivalRadiusM = rules.telemetryArrivalRadiusM();
        double departed = Math.min(rules.telemetryDepartedDistanceM(), route.lengthM() / 4);
        double approach = Math.max(arrivalRadiusM, Math.min(rules.telemetryApproachDistanceM(), route.lengthM() / 3));
        return switch (stage == null ? "" : stage) {
            case "DEPARTED" -> fromSource >= departed;
            case "EN_ROUTE" -> toDestination <= approach;
            case "APPROACHING" -> frame.onGround() && toDestination <= arrivalRadiusM;
            default -> false;
        };
    }

    private void publishPositionQuietly(
            Long orderId, String droneCode, String stage, DroneTelemetryFrame frame, Route route, long now) {
        if (stage == null || !frame.hasPosition() || !DroneMissionProgressService.IN_FLIGHT_STAGES.contains(stage)) {
            return;
        }
        Long last = lastPositionAtMs.get(droneCode);
        if (last != null && now - last < POSITION_MIN_INTERVAL_MS) {
            return;
        }
        lastPositionAtMs.put(droneCode, now);
        try {
            positionClient.publish(orderId, new DronePositionUpdate(
                    stage.toLowerCase(),
                    frame.lat(),
                    frame.lng(),
                    frame.headingDeg(),
                    etaMinutes(stage, frame, route),
                    frame.groundSpeedMs(),
                    frame.batteryPercent(),
                    frame.observedAtMs() == null ? now : frame.observedAtMs()));
        } catch (Exception ex) {
            // Bản đồ chỉ là phần hiển thị; chặng bay vẫn đúng khi notification-service lỗi.
            log.debug("Drone position for order {} not published: {}", orderId, ex.getMessage());
        }
    }

    /// Thời gian còn lại theo quãng đường và tốc độ đo được; drone đứng yên thì ước theo chặng.
    static Integer etaMinutes(String stage, DroneTelemetryFrame frame, Route route) {
        if ("ARRIVED".equals(stage)) {
            return 0;
        }
        if (route != null && frame.groundSpeedMs() != null && frame.groundSpeedMs() >= 1.0) {
            double seconds = distanceM(route.destination(), frame) / frame.groundSpeedMs();
            return (int) Math.ceil(seconds / 60);
        }
        return switch (stage) {
            case "LAUNCHING" -> 9;
            case "DEPARTED" -> 8;
            case "EN_ROUTE" -> 6;
            case "APPROACHING" -> 2;
            default -> 0;
        };
    }

    /// Pin thật để bước kiểm tra trước khi phóng không dựa vào số nhập tay. Chỉ gửi khi đổi
    /// và cách lần trước đủ lâu; drone chưa khai báo trên admin thì locker-service trả lỗi, bỏ qua.
    private void syncBatteryQuietly(String droneCode, DroneTelemetryFrame frame, long now) {
        Integer battery = frame.batteryPercent();
        String mavlink = frame.link() != null && frame.link().mavlink() != null ? frame.link().mavlink() : "DISCONNECTED";
        String publicCamUrl = frame.pi() != null && DroneCameraLinkSigner.isPublicHttps(frame.pi().cameraPublicUrl())
                ? frame.pi().cameraPublicUrl().trim() : null;
        String camUrl = publicCamUrl != null
                ? publicCamUrl
                : (frame.pi() != null ? frame.pi().cameraStreamUrl() : null);
        BatterySync last = lastBattery.get(droneCode);
        boolean batteryChanged = last == null || !java.util.Objects.equals(last.percent(), battery);
        boolean mavlinkChanged = last == null || !java.util.Objects.equals(last.mavlink(), mavlink);
        boolean camUrlChanged = last == null || !java.util.Objects.equals(last.cameraUrl(), camUrl);
        boolean intervalElapsed = last == null || (now - last.atMs() >= 3000);

        if (!batteryChanged && !mavlinkChanged && !camUrlChanged && !intervalElapsed) {
            return;
        }
        lastBattery.put(droneCode, new BatterySync(battery, mavlink, camUrl, now));
        try {
            java.math.BigDecimal voltage = frame.battery() != null && frame.battery().voltageV() != null
                    ? java.math.BigDecimal.valueOf(frame.battery().voltageV()) : null;
            java.math.BigDecimal current = frame.battery() != null && frame.battery().currentA() != null
                    ? java.math.BigDecimal.valueOf(frame.battery().currentA()) : null;
            String mac = frame.pi() != null ? frame.pi().macAddress() : null;
            String ip = frame.pi() != null ? frame.pi().ipAddress() : null;
            String fw = frame.pi() != null ? frame.pi().firmware() : null;
            String camStatus = frame.pi() != null ? frame.pi().cameraStatus() : (camUrl != null ? "LIVE" : "OFFLINE");
            String mode = frame.flight() != null && frame.flight().mode() != null ? frame.flight().mode() : "UNKNOWN";
            Boolean armed = frame.flight() != null && frame.flight().armed() != null ? frame.flight().armed() : Boolean.FALSE;
            String landed = frame.landed() != null && frame.landed().landedState() != null ? frame.landed().landedState() : "ON_GROUND";
            Integer fixType = frame.gps() != null && frame.gps().fixType() != null ? frame.gps().fixType() : Integer.valueOf(0);
            Integer satellites = frame.gps() != null && frame.gps().satellites() != null ? frame.gps().satellites() : Integer.valueOf(0);

            // F1-G25 — vị trí lúc drone đứng yên cũng được lưu (admin xem drone đang ở đâu); không gửi độ cao.
            boolean located = frame.hasPosition();
            lockerDroneClient.reportTelemetry(new DroneTelemetryReport(
                    droneCode, battery, voltage, current, mac, ip, fw, mavlink, mode, armed, landed, fixType, satellites, camStatus, camUrl,
                    located ? frame.lat() : null, located ? frame.lng() : null, frame.groundSpeedMs(),
                    frame.batteryPercentSource()
            ));
        } catch (Exception ex) {
            log.debug("Telemetry of drone {} not synced: {}", droneCode, ex.getMessage());
        }
    }

    private Route routeOf(LockerOrder order, DroneMission mission) {
        Long sourceId = mission.getSourceLockerId() != null ? mission.getSourceLockerId() : order.getSourceLockerId();
        Long destinationId =
                order.getDestinationLockerId() != null ? order.getDestinationLockerId() : order.getLockerId();
        double[] source = coordinates(sourceId);
        double[] destination = coordinates(destinationId);
        if (source == null || destination == null) {
            return null;
        }
        return new Route(source, destination, distanceM(source, destination[0], destination[1]));
    }

    private double[] coordinates(Long lockerId) {
        if (lockerId == null) {
            return null;
        }
        double[] cached = lockerCoordinates.get(lockerId);
        if (cached != null) {
            return cached;
        }
        LockerInfo locker = references.lockers(List.of(lockerId)).get(lockerId);
        if (locker == null || locker.latitude() == null || locker.longitude() == null) {
            return null;
        }
        double[] coordinates = {locker.latitude(), locker.longitude()};
        lockerCoordinates.put(lockerId, coordinates);
        return coordinates;
    }

    private static double distanceM(double[] point, DroneTelemetryFrame frame) {
        return distanceM(point, frame.lat(), frame.lng());
    }

    /// Khoảng cách mặt đất (haversine), mét.
    static double distanceM(double[] from, double lat, double lng) {
        double lat1 = Math.toRadians(from[0]);
        double lat2 = Math.toRadians(lat);
        double deltaLat = lat2 - lat1;
        double deltaLng = Math.toRadians(lng - from[1]);
        double a = Math.sin(deltaLat / 2) * Math.sin(deltaLat / 2)
                + Math.cos(lat1) * Math.cos(lat2) * Math.sin(deltaLng / 2) * Math.sin(deltaLng / 2);
        return 2 * EARTH_RADIUS_M * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    /// Tuyến tủ gửi → tủ nhận: toạ độ `{lat, lng}` và chiều dài đường thẳng.
    record Route(double[] source, double[] destination, double lengthM) {
    }

    private record BatterySync(Integer percent, String mavlink, String cameraUrl, long atMs) {
    }
}
