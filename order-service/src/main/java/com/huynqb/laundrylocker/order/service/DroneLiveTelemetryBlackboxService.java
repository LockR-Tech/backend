package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.order.dto.DroneTelemetryFrame;
import com.huynqb.laundrylocker.order.model.DroneFlightLog;
import com.huynqb.laundrylocker.order.model.DroneMission;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.repository.DroneFlightLogRepository;
import com.huynqb.laundrylocker.order.repository.DroneMissionRepository;
import com.huynqb.laundrylocker.order.settings.OrderRules;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/// Đệm snapshot 9 nhóm telemetry từ drone thật qua MQTT theo chu kỳ admin cấu hình (mặc định 3 giây).
/// Khi drone thật kết thúc bay hoặc xảy ra sự cố mà Pi chưa kịp upload `.tlog`, dịch vụ dựng ngay
/// một phiên hộp đen thật (`live-*`, `dataSource = REAL_DRONE`) từ chuỗi snapshot đã thu được. Nếu
/// Pi upload file `.tlog` đầy đủ sau đó, {@link DroneFlightLogService} sẽ tự thay thế bản dự phòng.
@Slf4j
@Service
@RequiredArgsConstructor
public class DroneLiveTelemetryBlackboxService {

    private final DroneFlightLogRepository logRepository;
    private final DroneMissionRepository missionRepository;
    private final DroneBlackboxWriter writer;
    private final OrderRules rules;

    private final Map<String, DroneBuffer> buffers = new ConcurrentHashMap<>();

    public void onTelemetry(String droneCode, DroneTelemetryFrame frame) {
        if (!StringUtils.hasText(droneCode) || frame == null || !rules.droneBlackboxTelemetrySnapshotEnabled()) {
            return;
        }
        long nowMs = frame.observedAtMs() != null ? frame.observedAtMs() : System.currentTimeMillis();
        long intervalMs = Math.max(1, rules.droneBlackboxTelemetrySnapshotIntervalSeconds()) * 1000L;
        int maxPoints = Math.max(10, rules.droneBlackboxTelemetrySnapshotMaxPoints());
        double impactThreshold = rules.droneBlackboxImpactThresholdMs2();
        double extremeTiltDeg = rules.droneBlackboxExtremeTiltDeg();

        DroneBuffer buffer = buffers.computeIfAbsent(droneCode, k -> new DroneBuffer());
        boolean disarmedTransition = false;
        synchronized (buffer) {
            boolean armed = frame.flight() != null && Boolean.TRUE.equals(frame.flight().armed());
            long prevEpochMs = buffer.lastSnapshotMs;

            boolean anomaly = detectEventsLocked(buffer, frame, nowMs, armed, impactThreshold, extremeTiltDeg);
            boolean stateChanged = buffer.lastArmed != null && buffer.lastArmed != armed;
            if (buffer.lastArmed != null && buffer.lastArmed && !armed && buffer.snapshots.size() >= 2) {
                disarmedTransition = true;
            }
            buffer.lastArmed = armed;

            if (frame.lat() != null && frame.lng() != null
                    && (prevEpochMs == 0L || anomaly || stateChanged || nowMs - prevEpochMs >= intervalMs)) {
                buffer.snapshots.addLast(toSnapshot(frame, nowMs, armed));
                buffer.lastSnapshotMs = nowMs;
                while (buffer.snapshots.size() > maxPoints) {
                    buffer.snapshots.removeFirst();
                }
            }
        }

        if (disarmedTransition) {
            DroneMission activeMission = missionRepository
                    .findFirstByDroneCodeAndStatusInOrderByIdDesc(droneCode, DroneMissionProgressService.IN_FLIGHT_STAGES)
                    .orElse(null);
            if (activeMission == null) {
                activeMission = missionRepository
                        .findFirstByDroneCodeAndReturnStatusInOrderByIdDesc(droneCode, DroneReturnFlightService.PENDING)
                        .orElse(null);
            }
            flushIfAvailable(droneCode, activeMission, null, "DISARMED");
        }
    }

    /// Dựng hộp đen từ chuỗi telemetry thật nếu đã có ít nhất 1 snapshot GPS và mission chưa có `.tlog` từ Pi.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean flushIfAvailable(String droneCode, DroneMission mission, LockerOrder order, String endReason) {
        if (!StringUtils.hasText(droneCode) || !rules.droneBlackboxTelemetrySnapshotEnabled()) {
            return false;
        }
        Long missionId = mission != null ? mission.getId() : null;
        if (missionId != null && logRepository.existsRealByMissionId(missionId)) {
            return true;
        }
        String sessionId = missionId != null
                ? "live-mission-" + missionId + "-" + endReason.toLowerCase()
                : "live-" + System.currentTimeMillis() + "-" + UUID.randomUUID().toString().substring(0, 6);
        if (logRepository.findByDroneCodeAndSessionId(droneCode, sessionId).isPresent()) {
            return true;
        }

        List<Snapshot> points;
        List<Map<String, Object>> events;
        DroneBuffer buffer = buffers.get(droneCode);
        if (buffer == null) {
            return false;
        }
        synchronized (buffer) {
            if (buffer.snapshots.isEmpty()) {
                return false;
            }
            points = new ArrayList<>(buffer.snapshots);
            events = new ArrayList<>(buffer.events);
            buffer.snapshots.clear();
            buffer.events.clear();
            buffer.lastSnapshotMs = 0L;
        }

        if (events.isEmpty() || !"DISARMED".equals(endReason)) {
            long endEpoch = points.get(points.size() - 1).tsMs / 1000L;
            String sev = "DISARMED".equals(endReason) ? "INFO" : "CRITICAL";
            events.add(writer.eventMap(endEpoch, endReason, sev,
                    "Chốt hộp đen từ telemetry live (" + points.size() + " điểm · chu kỳ "
                            + rules.droneBlackboxTelemetrySnapshotIntervalSeconds() + "s)",
                    Map.of("source", "LIVE_TELEMETRY_FALLBACK", "intervalSeconds",
                            rules.droneBlackboxTelemetrySnapshotIntervalSeconds())));
        }

        List<Map<String, Object>> trackPayloads = new ArrayList<>(points.size());
        Set<String> modes = new LinkedHashSet<>();
        double distanceM = 0.0;
        Double maxAlt = null;
        Double maxSpeed = null;
        Double maxClimb = null;
        Double maxTilt = null;
        Integer batteryStart = null;
        Integer batteryEnd = null;
        Integer batteryMin = null;
        Double voltageMin = null;
        Double currentMax = null;
        Integer minSats = null;
        Snapshot prev = null;
        Instant armedAt = null;
        Instant disarmedAt = null;

        for (Snapshot s : points) {
            if (prev != null) {
                distanceM += DroneBlackboxWriter.haversineM(prev.lat, prev.lng, s.lat, s.lng);
            }
            prev = s;
            Instant ts = Instant.ofEpochMilli(s.tsMs);
            if (Boolean.TRUE.equals(s.armed) && armedAt == null) armedAt = ts;
            if (!Boolean.TRUE.equals(s.armed) && armedAt != null) disarmedAt = ts;
            if (StringUtils.hasText(s.mode)) modes.add(s.mode);
            if (s.altM != null) maxAlt = maxAlt == null ? s.altM : Math.max(maxAlt, s.altM);
            if (s.speedMs != null) maxSpeed = maxSpeed == null ? s.speedMs : Math.max(maxSpeed, s.speedMs);
            if (s.climbMs != null) maxClimb = maxClimb == null ? Math.abs(s.climbMs) : Math.max(maxClimb, Math.abs(s.climbMs));
            if (s.rollDeg != null || s.pitchDeg != null) {
                double tilt = Math.max(s.rollDeg == null ? 0.0 : Math.abs(s.rollDeg),
                        s.pitchDeg == null ? 0.0 : Math.abs(s.pitchDeg));
                maxTilt = maxTilt == null ? tilt : Math.max(maxTilt, tilt);
            }
            if (s.battery != null) {
                if (batteryStart == null) batteryStart = s.battery;
                batteryEnd = s.battery;
                batteryMin = batteryMin == null ? s.battery : Math.min(batteryMin, s.battery);
            }
            if (s.voltageV != null && s.voltageV >= 1.0) {
                voltageMin = voltageMin == null ? s.voltageV : Math.min(voltageMin, s.voltageV);
            }
            if (s.currentA != null) {
                currentMax = currentMax == null ? s.currentA : Math.max(currentMax, s.currentA);
            }
            if (s.satellites != null) {
                minSats = minSats == null ? s.satellites : Math.min(minSats, s.satellites);
            }
            trackPayloads.add(s.toJsonMap());
        }

        Instant start = Instant.ofEpochMilli(points.get(0).tsMs);
        Instant end = Instant.ofEpochMilli(points.get(points.size() - 1).tsMs);
        long orderId = order != null ? order.getId() : (mission != null ? mission.getOrderId() : 0L);

        DroneBlackboxWriter.Spec spec = new DroneBlackboxWriter.Spec(
                droneCode,
                sessionId,
                missionId,
                orderId > 0 ? orderId : null,
                missionId != null ? DroneFlightLog.LINK_MATCHED : DroneFlightLog.LINK_NONE,
                "REAL_DRONE",
                order != null ? order.getOrderCode() : "MQTT_LIVE",
                endReason,
                start,
                armedAt == null ? start : armedAt,
                disarmedAt == null ? end : disarmedAt,
                end,
                Math.max(0.0, (end.toEpochMilli() - start.toEpochMilli()) / 1000.0),
                Math.round(distanceM * 10.0) / 10.0,
                maxAlt,
                maxSpeed,
                maxClimb,
                maxTilt,
                batteryStart,
                batteryEnd,
                batteryMin,
                voltageMin,
                currentMax,
                minSats,
                points.get(0).lat,
                points.get(0).lng,
                points.get(points.size() - 1).lat,
                points.get(points.size() - 1).lng,
                String.join(",", modes),
                points.size(),
                trackPayloads,
                events);
        writer.persist(spec);
        log.info("Stored live telemetry blackbox {} for {} ({} snapshots @ {}s)",
                sessionId, droneCode, points.size(), rules.droneBlackboxTelemetrySnapshotIntervalSeconds());
        return true;
    }

    private boolean detectEventsLocked(
            DroneBuffer buffer,
            DroneTelemetryFrame frame,
            long nowMs,
            boolean armed,
            double impactThreshold,
            double extremeTiltDeg) {
        boolean triggered = false;
        double ts = nowMs / 1000.0;
        String mode = frame.flight() == null ? null : frame.flight().mode();

        if (buffer.lastArmed != null && buffer.lastArmed != armed) {
            buffer.events.add(writer.eventMap(ts, armed ? "ARMED" : "DISARMED", "INFO",
                    armed ? "Drone arm (" + mode + ")" : "Drone disarm",
                    Map.of("mode", mode == null ? "" : mode)));
            triggered = true;
        }

        if (frame.gps() != null && frame.gps().fixType() != null) {
            boolean gpsOk = frame.gps().fixType() >= 3;
            if (Boolean.TRUE.equals(buffer.lastGpsOk) && !gpsOk) {
                buffer.events.add(writer.eventMap(ts, "GPS_LOST", armed ? "CRITICAL" : "WARNING",
                        "Mất GPS 3D (fix " + frame.gps().fixType() + ")",
                        Map.of("fixType", frame.gps().fixType())));
                triggered = true;
            } else if (Boolean.FALSE.equals(buffer.lastGpsOk) && gpsOk) {
                buffer.events.add(writer.eventMap(ts, "GPS_RESTORED", "INFO", "Có lại GPS 3D", Map.of()));
            }
            buffer.lastGpsOk = gpsOk;
        }

        DroneTelemetryFrame.Blackbox bb = frame.blackbox();
        if (bb != null) {
            if (armed && (bb.rollDeg() != null || bb.pitchDeg() != null)) {
                double tilt = Math.max(bb.rollDeg() == null ? 0.0 : Math.abs(bb.rollDeg()),
                        bb.pitchDeg() == null ? 0.0 : Math.abs(bb.pitchDeg()));
                if (tilt >= extremeTiltDeg && nowMs - buffer.lastTiltEventMs >= 10_000L) {
                    buffer.lastTiltEventMs = nowMs;
                    buffer.events.add(writer.eventMap(ts, "ATTITUDE_EXTREME", "CRITICAL",
                            String.format("Drone nghiêng %.0f° khi đang arm", tilt),
                            Map.of("rollDeg", bb.rollDeg() == null ? 0 : bb.rollDeg(),
                                    "pitchDeg", bb.pitchDeg() == null ? 0 : bb.pitchDeg())));
                    triggered = true;
                }
            }
            if (armed && bb.accelX() != null && bb.accelY() != null && bb.accelZ() != null) {
                double mag = Math.sqrt(bb.accelX() * bb.accelX() + bb.accelY() * bb.accelY() + bb.accelZ() * bb.accelZ());
                if (mag >= impactThreshold && nowMs - buffer.lastImpactEventMs >= 10_000L) {
                    buffer.lastImpactEventMs = nowMs;
                    buffer.events.add(writer.eventMap(ts, "IMPACT_DETECTED", "CRITICAL",
                            String.format("Phát hiện xung lực va chạm mạnh (%.1f m/s²)", mag),
                            Map.of("accelMs2", Math.round(mag * 100.0) / 100.0)));
                    triggered = true;
                }
            }
            if (bb.rcRssi() != null) {
                boolean rcOk = bb.rcRssi() > 0;
                if (Boolean.TRUE.equals(buffer.lastRcOk) && !rcOk) {
                    buffer.events.add(writer.eventMap(ts, "RC_LOST", armed ? "CRITICAL" : "WARNING",
                            "Mất tín hiệu điều khiển RC", Map.of("rssi", 0)));
                    triggered = true;
                } else if (Boolean.FALSE.equals(buffer.lastRcOk) && rcOk) {
                    buffer.events.add(writer.eventMap(ts, "RC_RESTORED", "INFO",
                            "Có lại tín hiệu RC", Map.of("rssi", bb.rcRssi())));
                }
                buffer.lastRcOk = rcOk;
            }
        }
        return triggered;
    }

    private Snapshot toSnapshot(DroneTelemetryFrame frame, long tsMs, boolean armed) {
        DroneTelemetryFrame.Blackbox bb = frame.blackbox();
        return new Snapshot(
                tsMs,
                frame.lat(),
                frame.lng(),
                frame.position() == null ? null : frame.position().relativeAltM(),
                frame.headingDeg(),
                frame.groundSpeedMs(),
                bb == null ? null : bb.airspeedMs(),
                frame.velocity() == null ? null : frame.velocity().climbMs(),
                bb == null ? null : bb.rollDeg(),
                bb == null ? null : bb.pitchDeg(),
                frame.batteryPercent(),
                frame.battery() == null ? null : frame.battery().voltageV(),
                frame.battery() == null ? null : frame.battery().currentA(),
                frame.gps() == null ? null : frame.gps().satellites(),
                frame.gps() == null ? null : frame.gps().fixType(),
                bb == null ? null : bb.hdop(),
                bb == null ? null : bb.motorPwms(),
                bb == null ? null : bb.motorRpms(),
                bb == null ? null : bb.escTempC(),
                bb == null ? null : bb.escStatus(),
                bb == null ? null : bb.rcChannels(),
                bb == null ? null : bb.rcRssi(),
                bb == null ? null : bb.gyroX(),
                bb == null ? null : bb.gyroY(),
                bb == null ? null : bb.gyroZ(),
                bb == null ? null : bb.accelX(),
                bb == null ? null : bb.accelY(),
                bb == null ? null : bb.accelZ(),
                bb == null ? null : bb.pressureHpa(),
                bb == null ? null : bb.baroTempC(),
                frame.flight() == null ? null : frame.flight().mode(),
                frame.landed() == null ? null : frame.landed().landedState(),
                armed);
    }

    private static final class DroneBuffer {
        final Deque<Snapshot> snapshots = new ArrayDeque<>();
        final List<Map<String, Object>> events = new ArrayList<>();
        long lastSnapshotMs;
        long lastTiltEventMs;
        long lastImpactEventMs;
        Boolean lastArmed;
        Boolean lastGpsOk;
        Boolean lastRcOk;
    }

    private record Snapshot(
            long tsMs,
            Double lat,
            Double lng,
            Double altM,
            Double headingDeg,
            Double speedMs,
            Double airspeedMs,
            Double climbMs,
            Double rollDeg,
            Double pitchDeg,
            Integer battery,
            Double voltageV,
            Double currentA,
            Integer satellites,
            Integer gpsFixType,
            Double gpsHdop,
            List<Integer> motorPwms,
            List<Integer> motorRpms,
            Double escTempC,
            String escStatus,
            List<Integer> rcChannels,
            Integer rcRssi,
            Double gyroX,
            Double gyroY,
            Double gyroZ,
            Double accelX,
            Double accelY,
            Double accelZ,
            Double pressureHpa,
            Double baroTempC,
            String mode,
            String landed,
            Boolean armed) {

        Map<String, Object> toJsonMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("t", tsMs / 1000.0);
            m.put("lat", lat);
            m.put("lng", lng);
            if (altM != null) m.put("altM", altM);
            if (headingDeg != null) m.put("headingDeg", headingDeg);
            if (speedMs != null) m.put("speedMs", speedMs);
            if (airspeedMs != null) m.put("airspeedMs", airspeedMs);
            if (climbMs != null) m.put("climbMs", climbMs);
            if (rollDeg != null) m.put("rollDeg", rollDeg);
            if (pitchDeg != null) m.put("pitchDeg", pitchDeg);
            if (battery != null) m.put("battery", battery);
            if (voltageV != null) m.put("voltageV", voltageV);
            if (currentA != null) m.put("currentA", currentA);
            if (satellites != null) m.put("satellites", satellites);
            if (gpsFixType != null) m.put("gpsFixType", gpsFixType);
            if (gpsHdop != null) m.put("gpsHdop", gpsHdop);
            if (motorPwms != null) m.put("motorPwms", motorPwms);
            if (motorRpms != null) m.put("motorRpms", motorRpms);
            if (escTempC != null) m.put("escTempC", escTempC);
            if (escStatus != null) m.put("escStatus", escStatus);
            if (rcChannels != null) m.put("rcChannels", rcChannels);
            if (rcRssi != null) m.put("rcRssi", rcRssi);
            if (gyroX != null) m.put("gyroX", gyroX);
            if (gyroY != null) m.put("gyroY", gyroY);
            if (gyroZ != null) m.put("gyroZ", gyroZ);
            if (accelX != null) m.put("accelX", accelX);
            if (accelY != null) m.put("accelY", accelY);
            if (accelZ != null) m.put("accelZ", accelZ);
            if (pressureHpa != null) m.put("pressureHpa", pressureHpa);
            if (baroTempC != null) m.put("baroTempC", baroTempC);
            if (mode != null) m.put("mode", mode);
            if (landed != null) m.put("landed", landed);
            if (armed != null) m.put("armed", armed);
            m.put("dataSource", "REAL_DRONE");
            return m;
        }
    }
}
