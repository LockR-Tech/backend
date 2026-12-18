package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.order.dto.DroneFlightLogViews;
import com.huynqb.laundrylocker.order.dto.DroneFlightTrackPointResponse;
import com.huynqb.laundrylocker.order.dto.admin.LockerInfo;
import com.huynqb.laundrylocker.order.model.DroneFlightLog;
import com.huynqb.laundrylocker.order.model.DroneIncidentStates;
import com.huynqb.laundrylocker.order.model.DroneMission;
import com.huynqb.laundrylocker.order.model.DroneParcelIncident;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.repository.DroneFlightLogRepository;
import com.huynqb.laundrylocker.order.repository.LockerOrderRepository;
import com.huynqb.laundrylocker.order.settings.OrderRules;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/// Điều phối ghi hộp đen khi kết thúc chuyến hoặc có sự cố:
/// 1) Ưu tiên tuyệt đối dữ liệu thật từ `.tlog` của Pi hoặc từ chuỗi snapshot telemetry live (`live-*`);
/// 2) Chỉ khi không có drone thật kết nối và quy tắc cho phép (`demo-auto-record-enabled`), mới sinh hộp đen DEMO.
@Slf4j
@Service
@RequiredArgsConstructor
public class DroneDemoFlightLogService {

    private static final double FALLBACK_START_LAT = 10.897767;
    private static final double FALLBACK_START_LNG = 106.397321;
    private static final double FALLBACK_END_LAT = 10.900390;
    private static final double FALLBACK_END_LNG = 106.397321;
    private static final DateTimeFormatter SESSION_TS =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneId.of("UTC"));

    private final DroneFlightLogRepository logRepository;
    private final LockerOrderRepository orderRepository;
    private final DroneTelemetryRegistry telemetryRegistry;
    private final DroneFlightTrackRecorder trackRecorder;
    private final DroneFlightLogService flightLogService;
    private final DroneBlackboxWriter writer;
    private final OrderRules rules;

    @Autowired(required = false)
    private DroneLiveTelemetryBlackboxService liveTelemetryBlackbox;

    @Autowired(required = false)
    private AdminReferenceResolver references;

    // REQUIRES_NEW: lỗi I/O khi ghi file hộp đen không được đánh dấu rollback-only lên transaction đơn/sự cố của caller.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordForIncidentIfOffline(DroneParcelIncident incident, DroneMission mission, LockerOrder order) {
        if (incident == null) {
            return;
        }
        String droneCode = resolveDroneCode(mission != null ? mission.getDroneCode() : incident.getDroneCode());
        Long missionId = mission != null ? mission.getId() : incident.getMissionId();
        boolean isStall = DroneIncidentStates.KIND_DRONE_STALLED.equals(incident.getIncidentKind());
        String endReason = isStall ? "STALL_DETECTED" : "DROP_REPORTED";

        if (liveTelemetryBlackbox != null && liveTelemetryBlackbox.flushIfAvailable(droneCode, mission, order, endReason)) {
            return;
        }
        if (shouldPreferRealDrone(droneCode, missionId) || !rules.droneBlackboxDemoAutoRecordEnabled()) {
            return;
        }
        String sessionId = missionId != null
                ? "demo-mission-" + missionId + "-incident"
                : "demo-incident-" + incident.getId();
        if (logRepository.findByDroneCodeAndSessionId(droneCode, sessionId).isPresent()) {
            return;
        }
        Long orderId = order != null ? order.getId() : incident.getOrderId();
        List<Coord> route = buildRoute(order, mission, orderId, incident.getDropLatitude(), incident.getDropLongitude());
        String incidentDetail = StringUtils.hasText(incident.getReason())
                ? incident.getReason()
                : (isStall ? "Drone dừng bất thường trên tuyến" : "Phát hiện sự cố rơi kiện khi đang bay");
        persistDemoSession(droneCode, sessionId, missionId, orderId,
                missionId != null ? DroneFlightLog.LINK_MATCHED : DroneFlightLog.LINK_NONE,
                route, true, endReason, incident.getIncidentCode(), incidentDetail);
    }

    // REQUIRES_NEW: lỗi I/O khi ghi file hộp đen không được đánh dấu rollback-only lên transaction hoàn tất đơn của caller.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordForCompletedDemoFlightIfOffline(LockerOrder order, DroneMission mission) {
        if (mission == null) {
            return;
        }
        String droneCode = resolveDroneCode(mission.getDroneCode());
        if (liveTelemetryBlackbox != null && liveTelemetryBlackbox.flushIfAvailable(droneCode, mission, order, "DISARMED")) {
            return;
        }
        if (shouldPreferRealDrone(droneCode, mission.getId()) || !rules.droneBlackboxDemoAutoRecordEnabled()) {
            return;
        }
        String sessionId = "demo-mission-" + mission.getId() + "-completed";
        if (logRepository.findByDroneCodeAndSessionId(droneCode, sessionId).isPresent()) {
            return;
        }
        Long orderId = order != null ? order.getId() : mission.getOrderId();
        List<Coord> route = buildRoute(order, mission, orderId, null, null);
        persistDemoSession(droneCode, sessionId, mission.getId(), orderId,
                DroneFlightLog.LINK_MATCHED, route, false, "DISARMED",
                order != null ? order.getOrderCode() : null, "Hoàn thành chặng giao hàng demo");
    }

    @Transactional
    public DroneFlightLogViews.FlightLogDetail generateDemoForAdmin(
            String requestedDroneCode, Long orderId, boolean withIncident) {
        String droneCode = resolveDroneCode(requestedDroneCode);
        if (telemetryRegistry != null && telemetryRegistry.isPiActive(droneCode)) {
            throw new BusinessException(
                    "REAL_DRONE_CONNECTED",
                    "Drone " + droneCode + " đang kết nối trực tiếp qua Pi — ưu tiên dữ liệu hộp đen từ drone thật, không tạo log demo.",
                    HttpStatus.CONFLICT);
        }
        LockerOrder order = orderId == null ? null : orderRepository.findById(orderId).orElse(null);
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        String sessionId = "demo-" + SESSION_TS.format(Instant.now()) + "-" + suffix;
        List<Coord> route = buildRoute(order, null, orderId, null, null);
        DroneFlightLog saved = persistDemoSession(
                droneCode,
                sessionId,
                null,
                order != null ? order.getId() : orderId,
                order != null ? DroneFlightLog.LINK_MATCHED : DroneFlightLog.LINK_NONE,
                route,
                withIncident,
                withIncident ? "DROP_REPORTED" : "DISARMED",
                withIncident ? "INC-DEMO" : null,
                withIncident
                        ? "Mô phỏng sự cố giữa chặng: mất ổn định thái độ bay, giảm tín hiệu GPS/RC và kích hoạt hạ khẩn"
                        : "Chuyến bay kiểm thử demo đầy đủ 9 nhóm thông số");
        return flightLogService.detail(saved.getId());
    }

    private boolean shouldPreferRealDrone(String droneCode, Long missionId) {
        if (telemetryRegistry != null && telemetryRegistry.isPiActive(droneCode)) {
            log.info("Skip demo blackbox for {}: Pi telemetry is live (real drone prioritized)", droneCode);
            return true;
        }
        if (missionId != null && logRepository.existsRealByMissionId(missionId)) {
            log.info("Skip demo blackbox for mission {}: real flight log already recorded", missionId);
            return true;
        }
        return false;
    }

    private List<Coord> buildRoute(
            LockerOrder order, DroneMission mission, Long orderId, Double preferredEndLat, Double preferredEndLng) {
        List<Coord> coords = new ArrayList<>();
        if (orderId != null && trackRecorder != null) {
            for (DroneFlightTrackPointResponse pt : trackRecorder.track(orderId)) {
                if (Double.isFinite(pt.latitude()) && Double.isFinite(pt.longitude())) {
                    coords.add(new Coord(pt.latitude(), pt.longitude()));
                }
            }
        }
        if (coords.size() >= 18) {
            return coords;
        }
        Coord lockerStart = lookupLockerCoord(mission != null ? mission.getSourceLockerId()
                : (order != null ? order.getSourceLockerId() : null));
        Coord lockerEnd = lookupLockerCoord(mission != null ? mission.getDestinationLockerId()
                : (order != null ? order.getDestinationLockerId() : null));

        double startLat = !coords.isEmpty() ? coords.get(0).lat()
                : (lockerStart != null ? lockerStart.lat() : FALLBACK_START_LAT);
        double startLng = !coords.isEmpty() ? coords.get(0).lng()
                : (lockerStart != null ? lockerStart.lng() : FALLBACK_START_LNG);
        double endLat = preferredEndLat != null ? preferredEndLat
                : (coords.size() > 1 ? coords.get(coords.size() - 1).lat()
                : (lockerEnd != null ? lockerEnd.lat() : FALLBACK_END_LAT));
        double endLng = preferredEndLng != null ? preferredEndLng
                : (coords.size() > 1 ? coords.get(coords.size() - 1).lng()
                : (lockerEnd != null ? lockerEnd.lng() : FALLBACK_END_LNG));

        if (Math.abs(endLat - startLat) < 1e-6 && Math.abs(endLng - startLng) < 1e-6) {
            startLat = FALLBACK_START_LAT;
            startLng = FALLBACK_START_LNG;
            endLat = FALLBACK_END_LAT;
            endLng = FALLBACK_END_LNG;
        }
        int steps = 36;
        List<Coord> interpolated = new ArrayList<>(steps);
        for (int i = 0; i < steps; i++) {
            double ratio = (double) i / (steps - 1);
            interpolated.add(new Coord(
                    round6(startLat + (endLat - startLat) * ratio),
                    round6(startLng + (endLng - startLng) * ratio)));
        }
        return interpolated;
    }

    private Coord lookupLockerCoord(Long lockerId) {
        if (references == null || lockerId == null) {
            return null;
        }
        try {
            LockerInfo info = references.lockers(List.of(lockerId)).get(lockerId);
            if (info != null && info.latitude() != null && info.longitude() != null) {
                return new Coord(info.latitude(), info.longitude());
            }
        } catch (Exception ignored) {
            // Fall back to tracked coordinates or offline test defaults.
        }
        return null;
    }

    private DroneFlightLog persistDemoSession(
            String droneCode,
            String sessionId,
            Long missionId,
            Long orderId,
            String missionLink,
            List<Coord> route,
            boolean withIncident,
            String endReason,
            String refCode,
            String incidentDetail) {
        int count = Math.max(route.size(), 20);
        Instant startInstant = Instant.now().minusSeconds(count);
        long startEpoch = startInstant.getEpochSecond();

        double extremeTilt = rules.droneBlackboxExtremeTiltDeg();
        double impactThreshold = rules.droneBlackboxImpactThresholdMs2();
        double totalDistance = 0.0;
        double maxAlt = 0.0;
        double maxSpeed = 0.0;
        double maxClimb = 0.0;
        double maxTilt = 0.0;
        double voltageMin = 99.0;
        double currentMax = 0.0;
        int minSats = 99;

        int incidentIndex = withIncident ? Math.max(6, (int) (count * 0.65)) : -1;
        List<Map<String, Object>> trackPayloads = new ArrayList<>(count);
        List<Map<String, Object>> eventPayloads = new ArrayList<>();

        eventPayloads.add(writer.eventMap(startEpoch + 1, "ARMED", "INFO",
                "Drone arm (chế độ GUIDED) [DEMO]", Map.of("mode", "GUIDED", "batteryPercent", 92, "source", "DEMO")));
        eventPayloads.add(writer.eventMap(startEpoch + 3, "LANDED_STATE", "INFO",
                "Đang cất cánh", Map.of("from", "ON_GROUND", "to", "TAKEOFF")));
        eventPayloads.add(writer.eventMap(startEpoch + 5, "MODE_CHANGED", "INFO",
                "Đổi chế độ bay GUIDED → AUTO", Map.of("from", "GUIDED", "to", "AUTO")));
        eventPayloads.add(writer.eventMap(startEpoch + 6, "LANDED_STATE", "INFO",
                "Đang bay", Map.of("from", "TAKEOFF", "to", "IN_AIR")));

        Coord prev = null;
        double heading = headingBetween(route.get(0), route.get(route.size() - 1));
        for (int i = 0; i < count; i++) {
            Coord c = route.get(Math.min(i, route.size() - 1));
            if (prev != null) {
                totalDistance += DroneBlackboxWriter.haversineM(prev.lat(), prev.lng(), c.lat(), c.lng());
            }
            prev = c;
            double ratio = (double) i / (count - 1);
            boolean incidentAtStep = withIncident && i >= incidentIndex && i <= incidentIndex + 2;
            boolean postIncident = withIncident && i > incidentIndex + 2;

            double alt = i < 4 ? 8.0 * (i + 1)
                    : (postIncident ? Math.max(2.0, 32.0 * (1.0 - (ratio - 0.65) / 0.35))
                    : (i > count - 5 ? 32.0 * ((double) (count - 1 - i) / 4.0) : 32.0 + Math.sin(i * 0.4) * 1.4));
            double speed = i < 2 || i == count - 1 ? 0.2 : (incidentAtStep ? 13.8 : 9.6 + Math.cos(i * 0.35) * 0.9);
            double airspeed = round2(speed + 1.1);
            double climb = i < 4 ? 2.4 : (incidentAtStep ? -5.8 : (i > count - 5 ? -1.9 : round2(Math.sin(i * 0.5) * 0.35)));
            double roll = incidentAtStep ? round1(extremeTilt + 4.5) : round1(Math.sin(i * 0.45) * 6.5);
            double pitch = incidentAtStep ? -38.0 : round1(-8.5 + Math.cos(i * 0.3) * 2.1);
            int battery = Math.max(15, 92 - (int) Math.round(ratio * (withIncident ? 24 : 16)));
            double voltage = round2(16.4 - ratio * 1.15 - (incidentAtStep ? 0.45 : 0.0));
            double current = round2(i < 2 ? 2.4 : (incidentAtStep ? 42.6 : 21.8 + Math.sin(i * 0.5) * 2.3));
            int sats = incidentAtStep ? 5 : 15;
            int gpsFix = incidentAtStep ? 2 : 3;
            double hdop = incidentAtStep ? 3.8 : 0.85;
            int basePwm = i == count - 1 ? 1000 : (incidentAtStep ? 1890 : 1560);
            List<Integer> pwms = List.of(basePwm, basePwm + 14, basePwm - 8, basePwm + 18);
            List<Integer> rpms = i == count - 1
                    ? List.of(0, 0, 0, 0)
                    : List.of(basePwm * 4, (basePwm + 14) * 4, (basePwm - 8) * 4, (basePwm + 18) * 4);
            double escTemp = round1(39.0 + ratio * 8.5 + (incidentAtStep ? 11.0 : 0.0));
            String escStatus = escTemp >= 55.0 ? "TEMP_ELEVATED" : "OK";
            List<Integer> rcChans = List.of(
                    1500 + (int) Math.round(roll * 4),
                    1500 + (int) Math.round(pitch * 4),
                    i == count - 1 ? 1050 : 1620,
                    1502);
            int rcRssi = incidentAtStep ? 0 : (postIncident ? 42 : 94);
            double gyroX = round3(incidentAtStep ? 2.85 : Math.sin(i * 0.5) * 0.14);
            double gyroY = round3(incidentAtStep ? -1.94 : Math.cos(i * 0.4) * 0.11);
            double gyroZ = round3(0.03 + Math.sin(i * 0.3) * 0.05);
            double accelX = round2(incidentAtStep ? impactThreshold * 0.85 : Math.sin(i * 0.4) * 1.1);
            double accelY = round2(incidentAtStep ? -18.2 : Math.cos(i * 0.5) * 0.8);
            double accelZ = round2(incidentAtStep ? -impactThreshold * 0.65 : -9.81);
            double pressure = round2(1013.2 - alt * 0.12);
            String mode = withIncident && i >= incidentIndex ? "RTL" : (i >= count - 4 ? "LAND" : "AUTO");
            String landed = i < 2 || i == count - 1 ? "ON_GROUND" : (i < 4 ? "TAKEOFF" : (i > count - 4 ? "LANDING" : "IN_AIR"));

            maxAlt = Math.max(maxAlt, alt);
            maxSpeed = Math.max(maxSpeed, speed);
            maxClimb = Math.max(maxClimb, climb);
            maxTilt = Math.max(maxTilt, Math.max(Math.abs(roll), Math.abs(pitch)));
            voltageMin = Math.min(voltageMin, voltage);
            currentMax = Math.max(currentMax, current);
            minSats = Math.min(minSats, sats);

            Map<String, Object> pt = new LinkedHashMap<>();
            pt.put("t", startEpoch + i);
            pt.put("lat", c.lat());
            pt.put("lng", c.lng());
            pt.put("altM", round2(alt));
            pt.put("headingDeg", round1(heading));
            pt.put("speedMs", round2(speed));
            pt.put("airspeedMs", airspeed);
            pt.put("climbMs", round2(climb));
            pt.put("rollDeg", roll);
            pt.put("pitchDeg", pitch);
            pt.put("battery", battery);
            pt.put("voltageV", voltage);
            pt.put("currentA", current);
            pt.put("satellites", sats);
            pt.put("gpsFixType", gpsFix);
            pt.put("gpsHdop", hdop);
            pt.put("motorPwms", pwms);
            pt.put("motorRpms", rpms);
            pt.put("escTempC", escTemp);
            pt.put("escStatus", escStatus);
            pt.put("rcChannels", rcChans);
            pt.put("rcRssi", rcRssi);
            pt.put("gyroX", gyroX);
            pt.put("gyroY", gyroY);
            pt.put("gyroZ", gyroZ);
            pt.put("accelX", accelX);
            pt.put("accelY", accelY);
            pt.put("accelZ", accelZ);
            pt.put("pressureHpa", pressure);
            pt.put("baroTempC", 31.4);
            pt.put("mode", mode);
            pt.put("landed", landed);
            pt.put("armed", i < count - 1);
            pt.put("dataSource", "DEMO");
            trackPayloads.add(pt);
        }

        if (withIncident) {
            long incTs = startEpoch + incidentIndex;
            eventPayloads.add(writer.eventMap(incTs, "GPS_LOST", "WARNING",
                    "Suy giảm GPS 3D (fix 2, 5 vệ tinh) [DEMO]", Map.of("fixType", 2, "satellites", 5)));
            eventPayloads.add(writer.eventMap(incTs, "RC_LOST", "CRITICAL",
                    "Mất tín hiệu điều khiển RC tạm thời (RSSI 0%) [DEMO]", Map.of("rssi", 0)));
            eventPayloads.add(writer.eventMap(incTs + 1, "ATTITUDE_EXTREME", "CRITICAL",
                    String.format("Drone nghiêng %.0f° khi đang arm [DEMO]", extremeTilt + 4.5),
                    Map.of("rollDeg", round1(extremeTilt + 4.5), "pitchDeg", -38.0)));
            eventPayloads.add(writer.eventMap(incTs + 1, "IMPACT_DETECTED", "CRITICAL",
                    String.format("Phát hiện xung lực va chạm / rơi kiện (%.1f m/s²) — %s",
                            impactThreshold + 5.0, incidentDetail),
                    Map.of("accelMs2", round1(impactThreshold + 5.0),
                            "reference", refCode == null ? "DEMO" : refCode)));
            eventPayloads.add(writer.eventMap(incTs + 2, "MODE_CHANGED", "WARNING",
                    "Chuyển khẩn AUTO → RTL", Map.of("from", "AUTO", "to", "RTL")));
        } else {
            eventPayloads.add(writer.eventMap(startEpoch + count - 5, "LANDED_STATE", "INFO",
                    "Đang hạ cánh", Map.of("from", "IN_AIR", "to", "LANDING")));
        }
        eventPayloads.add(writer.eventMap(startEpoch + count - 1, "DISARMED", "INFO",
                "Drone disarm (" + endReason + ")", Map.of("mode", withIncident ? "RTL" : "LAND")));

        return writer.persist(new DroneBlackboxWriter.Spec(
                droneCode,
                sessionId,
                missionId,
                orderId,
                missionLink,
                "DEMO",
                refCode == null ? "ADMIN_DEMO" : refCode,
                endReason,
                startInstant,
                startInstant.plusSeconds(1),
                startInstant.plusSeconds(count - 1),
                startInstant.plusSeconds(count - 1),
                Math.max(10, count - 4),
                round1(totalDistance),
                round2(maxAlt),
                round2(maxSpeed),
                round2(maxClimb),
                round1(maxTilt),
                92,
                withIncident ? 68 : 76,
                withIncident ? 68 : 76,
                round2(voltageMin),
                round2(currentMax),
                minSats,
                route.get(0).lat(),
                route.get(0).lng(),
                route.get(route.size() - 1).lat(),
                route.get(route.size() - 1).lng(),
                withIncident ? "GUIDED,AUTO,RTL" : "GUIDED,AUTO,LAND",
                count * 9,
                trackPayloads,
                eventPayloads));
    }

    private String resolveDroneCode(String droneCode) {
        if (StringUtils.hasText(droneCode)) {
            return droneCode.trim();
        }
        String configured = rules.droneBlackboxDefaultDroneCode();
        return StringUtils.hasText(configured) ? configured.trim() : "DRONE-S550-07";
    }

    private static double headingBetween(Coord a, Coord b) {
        double dLon = Math.toRadians(b.lng() - a.lng());
        double lat1 = Math.toRadians(a.lat());
        double lat2 = Math.toRadians(b.lat());
        double y = Math.sin(dLon) * Math.cos(lat2);
        double x = Math.cos(lat1) * Math.sin(lat2) - Math.sin(lat1) * Math.cos(lat2) * Math.cos(dLon);
        double deg = Math.toDegrees(Math.atan2(y, x));
        return (deg + 360.0) % 360.0;
    }

    private static double round1(double v) { return Math.round(v * 10.0) / 10.0; }
    private static double round2(double v) { return Math.round(v * 100.0) / 100.0; }
    private static double round3(double v) { return Math.round(v * 1000.0) / 1000.0; }
    private static double round6(double v) { return Math.round(v * 1_000_000.0) / 1_000_000.0; }

    private record Coord(double lat, double lng) {
    }
}
