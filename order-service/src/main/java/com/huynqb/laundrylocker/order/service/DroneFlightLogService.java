package com.huynqb.laundrylocker.order.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.huynqb.laundrylocker.common.dto.PageResponse;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.common.exception.NotFoundException;
import com.huynqb.laundrylocker.order.dto.DroneFlightLogViews;
import com.huynqb.laundrylocker.order.dto.DroneFlightLogViews.FileInfo;
import com.huynqb.laundrylocker.order.dto.DroneFlightLogViews.FlightLogDetail;
import com.huynqb.laundrylocker.order.dto.DroneFlightLogViews.FlightLogEventView;
import com.huynqb.laundrylocker.order.dto.DroneFlightLogViews.FlightLogItem;
import com.huynqb.laundrylocker.order.dto.DroneFlightLogViews.FlightLogStats;
import com.huynqb.laundrylocker.order.dto.DroneFlightLogViews.Manifest;
import com.huynqb.laundrylocker.order.dto.DroneFlightLogViews.TrackPoint;
import com.huynqb.laundrylocker.order.dto.DroneFlightLogViews.UploadResult;
import com.huynqb.laundrylocker.order.model.DroneFlightLog;
import com.huynqb.laundrylocker.order.model.DroneFlightLogEvent;
import com.huynqb.laundrylocker.order.model.DroneMission;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.repository.DroneFlightLogEventRepository;
import com.huynqb.laundrylocker.order.repository.DroneFlightLogRepository;
import com.huynqb.laundrylocker.order.repository.DroneMissionRepository;
import com.huynqb.laundrylocker.order.repository.LockerOrderRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;

/// F1-G29 — hộp đen chuyến bay: nhận bản Pi tải lên (kiểm chữ ký + băm), lưu file + tóm tắt + sự kiện, cho admin tra.
///
/// Chữ ký giống telemetry (docs/01-overview/drone-telemetry-contract.md § 7):
/// `sig = hex(HMAC-SHA256(deviceKey, "lockr/drones/{droneId}/flight-log" + "\n" + manifest))`, deviceKey suy từ
/// `DRONE_TELEMETRY_SECRET`. Manifest mang SHA-256 từng file nên ký manifest là ký cả file.
@Slf4j
@Service
public class DroneFlightLogService {

    public static final String KIND_TLOG = "tlog";
    public static final String KIND_EVENTS = "events";
    public static final String KIND_TRACK = "track";
    static final int MAX_EVENTS = 5_000;
    static final int MAX_TRACK_POINTS = 20_000;
    /// Pi gắn nhiệm vụ nó nhận; không có thì tìm nhiệm vụ phóng trong khoảng này trước lúc arm.
    static final long LAUNCH_BEFORE_ARM_MINUTES = 15;

    private final DroneFlightLogRepository logRepository;
    private final DroneFlightLogEventRepository eventRepository;
    private final DroneMissionRepository missionRepository;
    private final LockerOrderRepository orderRepository;
    private final DroneFlightLogStorage storage;
    private final TransactionTemplate transactions;
    private final ObjectMapper objectMapper;
    private final String secret;
    private final long maxClockSkewMs;
    private final long maxFileBytes;

    public DroneFlightLogService(
            DroneFlightLogRepository logRepository,
            DroneFlightLogEventRepository eventRepository,
            DroneMissionRepository missionRepository,
            LockerOrderRepository orderRepository,
            DroneFlightLogStorage storage,
            TransactionTemplate transactions,
            ObjectMapper objectMapper,
            @Value("${app.drone.telemetry.secret:}") String secret,
            @Value("${app.drone.flight-log.max-clock-skew-seconds:600}") long maxClockSkewSeconds,
            @Value("${app.drone.flight-log.max-file-bytes:26214400}") long maxFileBytes) {
        this.logRepository = logRepository;
        this.eventRepository = eventRepository;
        this.missionRepository = missionRepository;
        this.orderRepository = orderRepository;
        this.storage = storage;
        this.transactions = transactions;
        this.objectMapper = objectMapper;
        this.secret = secret;
        this.maxClockSkewMs = maxClockSkewSeconds * 1000;
        this.maxFileBytes = maxFileBytes;
    }

    public static String signingTopic(String droneCode) {
        return "lockr/drones/" + droneCode + "/flight-log";
    }

    // ------------------------------------------------------------------ tải lên (Pi)

    public UploadResult ingest(String droneHeader, String signature, String manifestJson,
                               MultipartFile tlog, MultipartFile events, MultipartFile track) {
        if (!StringUtils.hasText(secret)) {
            throw new BusinessException("FLIGHT_LOG_DISABLED",
                    "Flight log upload needs DRONE_TELEMETRY_SECRET on order-service", HttpStatus.SERVICE_UNAVAILABLE);
        }
        String droneCode = droneHeader == null ? null : droneHeader.trim();
        if (!DroneFlightLogStorage.validDroneCode(droneCode) || !StringUtils.hasText(manifestJson)) {
            throw new BusinessException("FLIGHT_LOG_INVALID", "Missing drone id or manifest", HttpStatus.BAD_REQUEST);
        }
        if (!DroneTelemetrySigner.verify(secret, droneCode, signingTopic(droneCode), manifestJson, signature)) {
            throw new BusinessException("FLIGHT_LOG_SIGNATURE", "Bad flight log signature", HttpStatus.UNAUTHORIZED);
        }
        Manifest manifest = parseManifest(manifestJson);
        if (!droneCode.equals(manifest.droneId()) || !DroneFlightLogStorage.validSessionId(manifest.sessionId())) {
            throw new BusinessException("FLIGHT_LOG_INVALID", "Manifest drone or session id is invalid",
                    HttpStatus.UNPROCESSABLE_ENTITY);
        }
        Instant signedAt = instant(manifest.signedAt());
        if (signedAt == null || Math.abs(System.currentTimeMillis() - signedAt.toEpochMilli()) > maxClockSkewMs) {
            throw new BusinessException("FLIGHT_LOG_CLOCK_SKEW",
                    "Manifest signedAt is missing or too far from server time", HttpStatus.UNAUTHORIZED);
        }
        Optional<DroneFlightLog> existing = logRepository.findByDroneCodeAndSessionId(droneCode, manifest.sessionId());
        if (existing.isPresent()) {
            return result(existing.get(), true);
        }
        Instant ended = instant(manifest.endedAt());
        if (ended == null || !StringUtils.hasText(manifest.endReason())) {
            throw new BusinessException("FLIGHT_LOG_INVALID", "Manifest endedAt / endReason missing",
                    HttpStatus.UNPROCESSABLE_ENTITY);
        }

        Path incoming = storage.newIncoming();
        boolean committed = false;
        String storageKey = DroneFlightLogStorage.storageKey(droneCode, manifest.sessionId());
        try {
            Map<String, DroneFlightLogStorage.Written> written = new LinkedHashMap<>();
            written.put(KIND_TLOG, store(tlog, incoming.resolve(DroneFlightLogStorage.TLOG), manifest, KIND_TLOG));
            written.put(KIND_EVENTS, store(events, incoming.resolve(DroneFlightLogStorage.EVENTS), manifest, KIND_EVENTS));
            written.put(KIND_TRACK, store(track, incoming.resolve(DroneFlightLogStorage.TRACK), manifest, KIND_TRACK));
            List<DroneFlightLogEvent> parsedEvents = readEvents(incoming.resolve(DroneFlightLogStorage.EVENTS));

            DroneFlightLog row = toEntity(manifest, manifestJson, droneCode, storageKey, written, parsedEvents);
            linkMission(row, manifest);

            storage.commit(incoming, storageKey);
            committed = true;
            List<DroneFlightLog> supersededDemos = new ArrayList<>();
            DroneFlightLog saved = transactions.execute(status -> {
                if (row.getMissionId() != null && !isSyntheticSession(row.getSessionId())) {
                    for (DroneFlightLog prior : logRepository.findByMissionId(row.getMissionId())) {
                        if (isSyntheticSession(prior.getSessionId())) {
                            eventRepository.deleteByFlightLogId(prior.getId());
                            logRepository.delete(prior);
                            supersededDemos.add(prior);
                        }
                    }
                }
                DroneFlightLog entity = logRepository.save(row);
                for (DroneFlightLogEvent event : parsedEvents) {
                    event.setFlightLogId(entity.getId());
                }
                eventRepository.saveAll(parsedEvents);
                return entity;
            });
            for (DroneFlightLog demo : supersededDemos) {
                storage.discard(storage.resolve(demo.getStorageKey()));
            }
            log.info("Flight log {} of drone {} stored: {} s, {} m, {} events ({} warnings, {} critical), order {}",
                    saved.getSessionId(), droneCode, saved.getDurationS(), saved.getDistanceM(), saved.getEventCount(),
                    saved.getWarningCount(), saved.getCriticalCount(), saved.getOrderId());
            return result(saved, false);
        } catch (DataIntegrityViolationException duplicate) {
            // Cùng phiên vừa được lưu bởi một lần gửi song song: file giống hệt (băm đã khớp manifest đã ký).
            return logRepository.findByDroneCodeAndSessionId(droneCode, manifest.sessionId())
                    .map(row -> result(row, true))
                    .orElseThrow(() -> duplicate);
        } catch (DroneFlightLogStorage.FileTooLargeException e) {
            throw new BusinessException("FLIGHT_LOG_TOO_LARGE", e.getMessage(), HttpStatus.PAYLOAD_TOO_LARGE);
        } catch (IOException e) {
            throw new BusinessException("FLIGHT_LOG_UNREADABLE", "Flight log files cannot be read: " + e.getMessage(),
                    HttpStatus.UNPROCESSABLE_ENTITY);
        } catch (RuntimeException e) {
            if (committed) {
                storage.discard(storage.resolve(storageKey));
            }
            throw e;
        } finally {
            if (!committed) {
                storage.discard(incoming);
            }
        }
    }

    private Manifest parseManifest(String json) {
        try {
            return objectMapper.readValue(json, Manifest.class);
        } catch (IOException e) {
            throw new BusinessException("FLIGHT_LOG_INVALID", "Manifest is not valid JSON", HttpStatus.BAD_REQUEST);
        }
    }

    private DroneFlightLogStorage.Written store(MultipartFile file, Path target, Manifest manifest, String kind)
            throws IOException {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("FLIGHT_LOG_INVALID", "Missing file part: " + kind, HttpStatus.BAD_REQUEST);
        }
        FileInfo expected = manifest.files() == null ? null : manifest.files().get(kind);
        if (expected == null || !StringUtils.hasText(expected.sha256())) {
            throw new BusinessException("FLIGHT_LOG_INVALID", "Manifest has no hash for " + kind,
                    HttpStatus.UNPROCESSABLE_ENTITY);
        }
        DroneFlightLogStorage.Written written;
        try (InputStream in = file.getInputStream()) {
            written = DroneFlightLogStorage.write(in, target, maxFileBytes);
        }
        if (!written.sha256().equalsIgnoreCase(expected.sha256())) {
            throw new BusinessException("FLIGHT_LOG_HASH_MISMATCH", "SHA-256 of " + kind + " does not match manifest",
                    HttpStatus.UNPROCESSABLE_ENTITY);
        }
        // Phải giải nén được (file hỏng thì từ chối ngay, không lưu rác).
        try (InputStream gz = new GZIPInputStream(Files.newInputStream(target))) {
            gz.transferTo(java.io.OutputStream.nullOutputStream());
        }
        return written;
    }

    private List<DroneFlightLogEvent> readEvents(Path gz) throws IOException {
        List<DroneFlightLogEvent> events = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new GZIPInputStream(Files.newInputStream(gz)), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null && events.size() < MAX_EVENTS) {
                if (line.isBlank()) {
                    continue;
                }
                JsonNode node;
                try {
                    node = objectMapper.readTree(line);
                } catch (IOException e) {
                    continue;
                }
                LocalDateTime at = node.hasNonNull("t") ? fromEpochSeconds(node.get("t").asDouble())
                        : local(instant(node.path("at").asText(null)));
                String type = node.path("type").asText("");
                if (at == null || type.isBlank()) {
                    continue;
                }
                DroneFlightLogEvent event = new DroneFlightLogEvent();
                event.setOccurredAt(at);
                event.setEventType(truncate(type, 40));
                event.setSeverity(severity(node.path("severity").asText("INFO")));
                event.setMessage(truncate(node.path("message").asText(null), 500));
                JsonNode data = node.get("data");
                event.setData(data == null || data.isNull() ? null : truncate(data.toString(), 4000));
                events.add(event);
            }
        }
        return events;
    }

    private DroneFlightLog toEntity(Manifest m, String manifestJson, String droneCode, String storageKey,
                                    Map<String, DroneFlightLogStorage.Written> written,
                                    List<DroneFlightLogEvent> events) {
        DroneFlightLogViews.Summary s = m.summary() != null ? m.summary()
                : new DroneFlightLogViews.Summary(null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null);
        DroneFlightLog row = new DroneFlightLog();
        row.setDroneCode(droneCode);
        row.setSessionId(m.sessionId());
        LocalDateTime ended = local(instant(m.endedAt()));
        LocalDateTime started = local(instant(m.startedAt()));
        row.setStartedAt(started != null ? started : ended);
        row.setArmedAt(local(instant(m.armedAt())));
        row.setDisarmedAt(local(instant(m.disarmedAt())));
        row.setEndedAt(ended);
        row.setEndReason(truncate(m.endReason(), 30));
        row.setDurationS(s.durationS());
        row.setAirborneS(s.airborneS());
        row.setDistanceM(s.distanceM());
        row.setMaxRelativeAltM(s.maxRelativeAltM());
        row.setMaxGroundSpeedMs(s.maxGroundSpeedMs());
        row.setMaxClimbMs(s.maxClimbMs());
        row.setMaxTiltDeg(s.maxTiltDeg());
        row.setBatteryStartPercent(s.batteryStartPercent());
        row.setBatteryEndPercent(s.batteryEndPercent());
        row.setBatteryMinPercent(s.batteryMinPercent());
        row.setVoltageMinV(s.voltageMinV());
        row.setCurrentMaxA(s.currentMaxA());
        row.setMinSatellites(s.minSatellites());
        row.setStartLatitude(s.startLat());
        row.setStartLongitude(s.startLng());
        row.setEndLatitude(s.endLat());
        row.setEndLongitude(s.endLng());
        row.setModes(s.modes() == null ? null : truncate(String.join(",", s.modes()), 500));
        row.setMessageCount(s.messageCount());
        row.setTrackPoints(s.trackPoints());
        // Đếm từ chính file sự kiện (nguồn sự thật), không tin số trong manifest.
        row.setEventCount(events.size());
        row.setWarningCount((int) events.stream().filter(e -> "WARNING".equals(e.getSeverity())).count());
        row.setCriticalCount((int) events.stream().filter(e -> "CRITICAL".equals(e.getSeverity())).count());
        row.setStorageKey(storageKey);
        DroneFlightLogStorage.Written tlog = written.get(KIND_TLOG);
        row.setTlogBytes(tlog.bytes());
        FileInfo tlogInfo = m.files().get(KIND_TLOG);
        row.setTlogRawBytes(tlogInfo == null ? null : tlogInfo.rawBytes());
        row.setTlogSha256(tlog.sha256());
        row.setEventsSha256(written.get(KIND_EVENTS).sha256());
        row.setTrackSha256(written.get(KIND_TRACK).sha256());
        row.setRecorderVersion(m.recorderVersion());
        row.setManifest(manifestJson);
        row.setUploadedAt(LocalDateTime.now());
        return row;
    }

    /// Gắn chuyến bay với nhiệm vụ: ưu tiên nhiệm vụ Pi báo (đúng drone); không có thì nhiệm vụ của drone này được
    /// phóng trong 15 phút trước lúc arm tới lúc đóng phiên và chưa kết thúc trước lúc arm.
    void linkMission(DroneFlightLog row, Manifest manifest) {
        if (manifest.missionId() != null) {
            Optional<DroneMission> reported = missionRepository.findById(manifest.missionId())
                    .filter(mission -> row.getDroneCode().equalsIgnoreCase(mission.getDroneCode()));
            if (reported.isPresent()) {
                row.setMissionId(reported.get().getId());
                row.setOrderId(reported.get().getOrderId());
                row.setMissionLink(DroneFlightLog.LINK_REPORTED);
                return;
            }
        }
        LocalDateTime armed = row.getArmedAt() != null ? row.getArmedAt() : row.getStartedAt();
        List<DroneMission> candidates = missionRepository.findFlightCandidates(
                row.getDroneCode(), armed.minusMinutes(LAUNCH_BEFORE_ARM_MINUTES), row.getEndedAt(), armed);
        if (!candidates.isEmpty()) {
            DroneMission mission = candidates.get(0);
            row.setMissionId(mission.getId());
            row.setOrderId(mission.getOrderId());
            row.setMissionLink(DroneFlightLog.LINK_MATCHED);
            return;
        }
        row.setMissionLink(DroneFlightLog.LINK_NONE);
    }

    private static UploadResult result(DroneFlightLog row, boolean duplicate) {
        return new UploadResult(row.getId(), row.getDroneCode(), row.getSessionId(), row.getMissionId(),
                row.getOrderId(), row.getMissionLink(), duplicate);
    }

    // ------------------------------------------------------------------ admin

    public record Filter(String droneCode, Long orderId, String severity, String link, String endReason,
                         LocalDate from, LocalDate to) {
    }

    public PageResponse<FlightLogItem> search(Filter filter, int page, int size) {
        Page<DroneFlightLog> result = logRepository.findAll(spec(filter),
                PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 100),
                        Sort.by(Sort.Direction.DESC, "startedAt", "id")));
        List<FlightLogItem> items = toItems(result.getContent());
        return new PageResponse<>(items, result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages());
    }

    /// Thẻ tổng quan, cùng bộ lọc với danh sách (trừ mức cảnh báo / gắn đơn — chính là các thẻ).
    public FlightLogStats stats(Filter filter) {
        Filter base = new Filter(filter.droneCode(), filter.orderId(), null, null, filter.endReason(),
                filter.from(), filter.to());
        List<DroneFlightLog> rows = logRepository.findAll(spec(base));
        return new FlightLogStats(
                rows.size(),
                rows.stream().filter(r -> r.getWarningCount() + r.getCriticalCount() > 0).count(),
                rows.stream().filter(r -> r.getCriticalCount() > 0).count(),
                rows.stream().filter(r -> DroneFlightLog.LINK_NONE.equals(r.getMissionLink())).count(),
                rows.stream().mapToDouble(r -> r.getDistanceM() == null ? 0 : r.getDistanceM()).sum(),
                rows.stream().mapToDouble(r -> r.getAirborneS() == null ? 0 : r.getAirborneS()).sum(),
                logRepository.findDistinctDroneCodes());
    }

    public List<FlightLogItem> forOrder(Long orderId) {
        return toItems(logRepository.findByOrderIdOrderByStartedAtAscIdAsc(orderId));
    }

    public FlightLogDetail detail(Long id) {
        DroneFlightLog row = find(id);
        FlightLogItem item = toItems(List.of(row)).get(0);
        List<FlightLogEventView> events = eventRepository.findByFlightLogIdOrderByOccurredAtAscIdAsc(id).stream()
                .map(e -> new FlightLogEventView(e.getId(), e.getOccurredAt(), e.getEventType(), e.getSeverity(),
                        e.getMessage(), json(e.getData())))
                .toList();
        return new FlightLogDetail(item, row.getMaxClimbMs(), row.getVoltageMinV(), row.getCurrentMaxA(),
                row.getMinSatellites(), row.getStartLatitude(), row.getStartLongitude(), row.getEndLatitude(),
                row.getEndLongitude(), row.getMessageCount(), row.getTrackPoints(), row.getTlogRawBytes(),
                row.getTlogSha256(), row.getEventsSha256(), row.getTrackSha256(), row.getRecorderVersion(), events);
    }

    public List<TrackPoint> track(Long id) {
        DroneFlightLog row = find(id);
        Path file = storage.file(row.getStorageKey(), DroneFlightLogStorage.TRACK);
        if (!Files.isRegularFile(file)) {
            throw new BusinessException("FLIGHT_LOG_FILE_MISSING", "Track file is missing on the server",
                    HttpStatus.GONE);
        }
        List<TrackPoint> points = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new GZIPInputStream(Files.newInputStream(file)), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                JsonNode n;
                try {
                    n = objectMapper.readTree(line);
                } catch (IOException e) {
                    continue;
                }
                if (!n.hasNonNull("lat") || !n.hasNonNull("lng") || !n.hasNonNull("t")) {
                    continue;
                }
                String fallbackSource = row.getSessionId() != null && row.getSessionId().startsWith("demo-")
                        ? "DEMO" : "REAL_DRONE";
                points.add(new TrackPoint(
                        fromEpochSeconds(n.get("t").asDouble()),
                        n.get("lat").asDouble(),
                        n.get("lng").asDouble(),
                        dbl(n, "altM"),
                        dbl(n, "headingDeg"),
                        dbl(n, "speedMs"),
                        intVal(n, "battery"),
                        str(n, "mode"),
                        str(n, "landed"),
                        n.hasNonNull("armed") ? n.get("armed").asBoolean() : null,
                        dbl(n, "airspeedMs"),
                        dbl(n, "climbMs"),
                        dbl(n, "rollDeg"),
                        dbl(n, "pitchDeg"),
                        dbl(n, "voltageV"),
                        dbl(n, "currentA"),
                        intVal(n, "satellites"),
                        intVal(n, "gpsFixType"),
                        dbl(n, "gpsHdop"),
                        intList(n, "motorPwms"),
                        intList(n, "motorRpms"),
                        dbl(n, "escTempC"),
                        str(n, "escStatus"),
                        intList(n, "rcChannels"),
                        intVal(n, "rcRssi"),
                        dbl(n, "gyroX"),
                        dbl(n, "gyroY"),
                        dbl(n, "gyroZ"),
                        dbl(n, "accelX"),
                        dbl(n, "accelY"),
                        dbl(n, "accelZ"),
                        dbl(n, "pressureHpa"),
                        dbl(n, "baroTempC"),
                        n.hasNonNull("dataSource") ? n.get("dataSource").asText() : fallbackSource));
            }
        } catch (IOException e) {
            throw new BusinessException("FLIGHT_LOG_UNREADABLE", "Track file cannot be read", HttpStatus.INTERNAL_SERVER_ERROR);
        }
        if (points.size() <= MAX_TRACK_POINTS) {
            return points;
        }
        int step = (int) Math.ceil(points.size() / (double) MAX_TRACK_POINTS);
        List<TrackPoint> thinned = new ArrayList<>();
        for (int i = 0; i < points.size(); i += step) {
            thinned.add(points.get(i));
        }
        thinned.add(points.get(points.size() - 1));
        return thinned;
    }

    /// File gốc đã giải nén để tải về: `.tlog` mở thẳng bằng Mission Planner / UAV Log Viewer.
    public Download download(Long id, String kind) {
        DroneFlightLog row = find(id);
        String stored;
        String suffix;
        String contentType;
        switch (kind == null ? "" : kind) {
            case KIND_TLOG -> {
                stored = DroneFlightLogStorage.TLOG;
                suffix = ".tlog";
                contentType = "application/octet-stream";
            }
            case KIND_EVENTS -> {
                stored = DroneFlightLogStorage.EVENTS;
                suffix = ".events.jsonl";
                contentType = "application/x-ndjson";
            }
            case KIND_TRACK -> {
                stored = DroneFlightLogStorage.TRACK;
                suffix = ".track.jsonl";
                contentType = "application/x-ndjson";
            }
            default -> throw new BusinessException("FLIGHT_LOG_KIND", "kind must be tlog, events or track",
                    HttpStatus.BAD_REQUEST);
        }
        Path file = storage.file(row.getStorageKey(), stored);
        if (!Files.isRegularFile(file)) {
            throw new BusinessException("FLIGHT_LOG_FILE_MISSING", "File is missing on the server", HttpStatus.GONE);
        }
        return new Download(file, row.getDroneCode() + "_" + row.getSessionId() + suffix, contentType);
    }

    public record Download(Path gzipFile, String filename, String contentType) {
    }

    private DroneFlightLog find(Long id) {
        return logRepository.findById(id).orElseThrow(() -> new NotFoundException("Flight log", id));
    }

    private List<FlightLogItem> toItems(List<DroneFlightLog> rows) {
        Set<Long> orderIds = rows.stream().map(DroneFlightLog::getOrderId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, String> codes = orderIds.isEmpty() ? Map.of()
                : orderRepository.findAllById(orderIds).stream()
                .filter(o -> o.getOrderCode() != null)
                .collect(Collectors.toMap(LockerOrder::getId, LockerOrder::getOrderCode, (a, b) -> a));
        return rows.stream().map(r -> new FlightLogItem(
                r.getId(), r.getDroneCode(), r.getSessionId(), r.getMissionId(), r.getOrderId(),
                r.getOrderId() == null ? null : codes.get(r.getOrderId()), r.getMissionLink(),
                r.getStartedAt(), r.getArmedAt(), r.getDisarmedAt(), r.getEndedAt(), r.getEndReason(),
                r.getDurationS(), r.getAirborneS(), r.getDistanceM(), r.getMaxRelativeAltM(), r.getMaxGroundSpeedMs(),
                r.getMaxTiltDeg(), r.getBatteryStartPercent(), r.getBatteryEndPercent(), r.getBatteryMinPercent(),
                r.getModes() == null || r.getModes().isBlank() ? List.of() : Arrays.asList(r.getModes().split(",")),
                r.getEventCount(), r.getWarningCount(), r.getCriticalCount(), r.getTlogBytes(), r.getUploadedAt()))
                .toList();
    }

    private static Specification<DroneFlightLog> spec(Filter f) {
        return (root, query, cb) -> {
            List<Predicate> where = new ArrayList<>();
            if (StringUtils.hasText(f.droneCode())) {
                where.add(cb.equal(cb.upper(root.get("droneCode")), f.droneCode().trim().toUpperCase()));
            }
            if (f.orderId() != null) {
                where.add(cb.equal(root.get("orderId"), f.orderId()));
            }
            if ("WARNING".equalsIgnoreCase(f.severity())) {
                where.add(cb.or(cb.gt(root.get("warningCount"), 0), cb.gt(root.get("criticalCount"), 0)));
            } else if ("CRITICAL".equalsIgnoreCase(f.severity())) {
                where.add(cb.gt(root.get("criticalCount"), 0));
            }
            if ("LINKED".equalsIgnoreCase(f.link())) {
                where.add(cb.isNotNull(root.get("orderId")));
            } else if ("UNLINKED".equalsIgnoreCase(f.link())) {
                where.add(cb.equal(root.get("missionLink"), DroneFlightLog.LINK_NONE));
            }
            if (StringUtils.hasText(f.endReason())) {
                where.add(cb.equal(root.get("endReason"), f.endReason().trim().toUpperCase()));
            }
            if (f.from() != null) {
                where.add(cb.greaterThanOrEqualTo(root.get("startedAt"), f.from().atStartOfDay()));
            }
            if (f.to() != null) {
                where.add(cb.lessThan(root.get("startedAt"), f.to().plusDays(1).atStartOfDay()));
            }
            return cb.and(where.toArray(Predicate[]::new));
        };
    }

    // ------------------------------------------------------------------ tiện ích

    private static boolean isSyntheticSession(String sessionId) {
        return sessionId != null && (sessionId.startsWith("demo-") || sessionId.startsWith("live-"));
    }

    private JsonNode json(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return objectMapper.readTree(raw);
        } catch (IOException e) {
            return objectMapper.getNodeFactory().textNode(raw);
        }
    }

    private static Double dbl(JsonNode n, String field) {
        return n.hasNonNull(field) && n.get(field).isNumber() ? n.get(field).asDouble() : null;
    }

    private static Integer intVal(JsonNode n, String field) {
        return n.hasNonNull(field) && n.get(field).isNumber() ? n.get(field).asInt() : null;
    }

    private static String str(JsonNode n, String field) {
        return n.hasNonNull(field) ? n.get(field).asText() : null;
    }

    private static List<Integer> intList(JsonNode n, String field) {
        JsonNode node = n.get(field);
        if (node == null || !node.isArray() || node.isEmpty()) {
            return null;
        }
        List<Integer> values = new ArrayList<>(node.size());
        for (JsonNode item : node) {
            if (item != null && item.isNumber()) {
                values.add(item.asInt());
            }
        }
        return values.isEmpty() ? null : values;
    }

    static Instant instant(String iso) {
        if (!StringUtils.hasText(iso)) {
            return null;
        }
        try {
            return Instant.parse(iso);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /// Cùng múi giờ với LocalDateTime.now() ở các cột thời gian khác của order-service.
    static LocalDateTime local(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneId.systemDefault());
    }

    static LocalDateTime fromEpochSeconds(double seconds) {
        return local(Instant.ofEpochMilli(Math.round(seconds * 1000)));
    }

    private static String severity(String raw) {
        String value = raw == null ? "" : raw.trim().toUpperCase();
        return switch (value) {
            case "WARNING", "CRITICAL" -> value;
            default -> "INFO";
        };
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
