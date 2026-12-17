package com.huynqb.laundrylocker.order.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.huynqb.laundrylocker.order.model.DroneFlightLog;
import com.huynqb.laundrylocker.order.model.DroneFlightLogEvent;
import com.huynqb.laundrylocker.order.repository.DroneFlightLogEventRepository;
import com.huynqb.laundrylocker.order.repository.DroneFlightLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

/// Ghi chung phiên hộp đen (gồm `.tlog.gz`, `events.jsonl.gz`, `track.jsonl.gz` + metadata DB)
/// cho cả dữ liệu telemetry trực tiếp dự phòng (`live-*`) và dữ liệu kiểm thử (`demo-*`).
@Component
@RequiredArgsConstructor
class DroneBlackboxWriter {

    private static final long MAX_SYNTHETIC_FILE_BYTES = 8L * 1024 * 1024;

    private final DroneFlightLogRepository logRepository;
    private final DroneFlightLogEventRepository eventRepository;
    private final DroneFlightLogStorage storage;
    private final ObjectMapper objectMapper;

    record Spec(
            String droneCode,
            String sessionId,
            Long missionId,
            Long orderId,
            String missionLink,
            String dataSource,
            String generatedFor,
            String endReason,
            Instant startedAt,
            Instant armedAt,
            Instant disarmedAt,
            Instant endedAt,
            double airborneSeconds,
            double distanceM,
            Double maxAltM,
            Double maxSpeedMs,
            Double maxClimbMs,
            Double maxTiltDeg,
            Integer batteryStart,
            Integer batteryEnd,
            Integer batteryMin,
            Double voltageMin,
            Double currentMax,
            Integer minSatellites,
            Double startLat,
            Double startLng,
            Double endLat,
            Double endLng,
            String modes,
            int messageCount,
            List<Map<String, Object>> trackPayloads,
            List<Map<String, Object>> eventPayloads) {
    }

    DroneFlightLog persist(Spec spec) {
        StringBuilder trackJsonl = new StringBuilder();
        for (Map<String, Object> pt : spec.trackPayloads()) {
            appendJsonLine(trackJsonl, pt);
        }
        StringBuilder eventsJsonl = new StringBuilder();
        int warningCount = 0;
        int criticalCount = 0;
        List<DroneFlightLogEvent> eventEntities = new ArrayList<>(spec.eventPayloads().size());
        for (Map<String, Object> ev : spec.eventPayloads()) {
            appendJsonLine(eventsJsonl, ev);
            String sev = String.valueOf(ev.get("severity"));
            if ("WARNING".equals(sev)) warningCount++;
            if ("CRITICAL".equals(sev)) criticalCount++;

            DroneFlightLogEvent entity = new DroneFlightLogEvent();
            entity.setOccurredAt(local(((Number) ev.get("t")).doubleValue()));
            entity.setEventType(String.valueOf(ev.get("kind")));
            entity.setSeverity(sev);
            entity.setMessage(String.valueOf(ev.get("message")));
            entity.setData(writeJson(ev.get("data")));
            eventEntities.add(entity);
        }

        String storageKey = DroneFlightLogStorage.storageKey(spec.droneCode(), spec.sessionId());
        Path incoming = storage.newIncoming();
        try {
            byte[] trackGz = gzip(trackJsonl.toString().getBytes(StandardCharsets.UTF_8));
            byte[] eventsGz = gzip(eventsJsonl.toString().getBytes(StandardCharsets.UTF_8));
            byte[] tlogGz = gzip((spec.dataSource() + "-TLOG " + spec.droneCode() + " " + spec.sessionId() + "\n")
                    .getBytes(StandardCharsets.UTF_8));
            DroneFlightLogStorage.Written wTlog = DroneFlightLogStorage.write(
                    new ByteArrayInputStream(tlogGz), incoming.resolve(DroneFlightLogStorage.TLOG), MAX_SYNTHETIC_FILE_BYTES);
            DroneFlightLogStorage.Written wEvents = DroneFlightLogStorage.write(
                    new ByteArrayInputStream(eventsGz), incoming.resolve(DroneFlightLogStorage.EVENTS), MAX_SYNTHETIC_FILE_BYTES);
            DroneFlightLogStorage.Written wTrack = DroneFlightLogStorage.write(
                    new ByteArrayInputStream(trackGz), incoming.resolve(DroneFlightLogStorage.TRACK), MAX_SYNTHETIC_FILE_BYTES);
            storage.commit(incoming, storageKey);

            DroneFlightLog row = new DroneFlightLog();
            row.setDroneCode(spec.droneCode());
            row.setSessionId(spec.sessionId());
            row.setMissionId(spec.missionId());
            row.setOrderId(spec.orderId());
            row.setMissionLink(spec.missionLink());
            row.setStartedAt(local(spec.startedAt()));
            row.setArmedAt(local(spec.armedAt()));
            row.setDisarmedAt(local(spec.disarmedAt()));
            row.setEndedAt(local(spec.endedAt()));
            row.setEndReason(spec.endReason());
            long durationS = Math.max(0L, spec.endedAt().getEpochSecond() - spec.startedAt().getEpochSecond());
            row.setDurationS((double) durationS);
            row.setAirborneS(spec.airborneSeconds());
            row.setDistanceM(spec.distanceM());
            row.setMaxRelativeAltM(spec.maxAltM());
            row.setMaxGroundSpeedMs(spec.maxSpeedMs());
            row.setMaxClimbMs(spec.maxClimbMs());
            row.setMaxTiltDeg(spec.maxTiltDeg());
            row.setBatteryStartPercent(spec.batteryStart());
            row.setBatteryEndPercent(spec.batteryEnd());
            row.setBatteryMinPercent(spec.batteryMin());
            row.setVoltageMinV(spec.voltageMin());
            row.setCurrentMaxA(spec.currentMax());
            row.setMinSatellites(spec.minSatellites());
            row.setStartLatitude(spec.startLat());
            row.setStartLongitude(spec.startLng());
            row.setEndLatitude(spec.endLat());
            row.setEndLongitude(spec.endLng());
            row.setModes(spec.modes());
            row.setMessageCount(spec.messageCount());
            row.setTrackPoints(spec.trackPayloads().size());
            row.setEventCount(eventEntities.size());
            row.setWarningCount(warningCount);
            row.setCriticalCount(criticalCount);
            row.setStorageKey(storageKey);
            row.setTlogBytes(wTlog.bytes());
            row.setTlogRawBytes((long) tlogGz.length);
            row.setTlogSha256(wTlog.sha256());
            row.setEventsSha256(wEvents.sha256());
            row.setTrackSha256(wTrack.sha256());
            row.setRecorderVersion(0);
            Map<String, Object> manifest = new LinkedHashMap<>();
            manifest.put("schemaVersion", 1);
            manifest.put("recorderVersion", 0);
            manifest.put("droneId", spec.droneCode());
            manifest.put("sessionId", spec.sessionId());
            manifest.put("dataSource", spec.dataSource());
            manifest.put("generatedFor", spec.generatedFor() == null ? spec.dataSource() : spec.generatedFor());
            row.setManifest(writeJson(manifest));
            row.setUploadedAt(LocalDateTime.now());

            DroneFlightLog saved = logRepository.save(row);
            for (DroneFlightLogEvent event : eventEntities) {
                event.setFlightLogId(saved.getId());
            }
            eventRepository.saveAll(eventEntities);
            return saved;
        } catch (IOException ex) {
            storage.discard(incoming);
            throw new UncheckedIOException("Cannot persist blackbox session " + spec.sessionId(), ex);
        } catch (RuntimeException ex) {
            storage.discard(incoming);
            throw ex;
        }
    }

    Map<String, Object> eventMap(double tsEpochSeconds, String kind, String severity, String message, Map<String, Object> data) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("t", tsEpochSeconds);
        m.put("kind", kind);
        m.put("severity", severity);
        m.put("message", message);
        m.put("data", data);
        return m;
    }

    static double haversineM(double lat1, double lng1, double lat2, double lng2) {
        double r = 6_371_000.0;
        double p1 = Math.toRadians(lat1);
        double p2 = Math.toRadians(lat2);
        double dp = p2 - p1;
        double dl = Math.toRadians(lng2 - lng1);
        double a = Math.pow(Math.sin(dp / 2), 2) + Math.cos(p1) * Math.cos(p2) * Math.pow(Math.sin(dl / 2), 2);
        return 2 * r * Math.asin(Math.min(1.0, Math.sqrt(a)));
    }

    private void appendJsonLine(StringBuilder sb, Object payload) {
        sb.append(writeJson(payload)).append('\n');
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static byte[] gzip(byte[] raw) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(raw);
        }
        return out.toByteArray();
    }

    private static LocalDateTime local(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneId.systemDefault());
    }

    private static LocalDateTime local(double epochSeconds) {
        return local(Instant.ofEpochMilli(Math.round(epochSeconds * 1000.0)));
    }
}
