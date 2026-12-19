package com.huynqb.laundrylocker.order.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.huynqb.laundrylocker.common.audit.ActionLog;
import com.huynqb.laundrylocker.common.audit.RequestActor;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.common.exception.NotFoundException;
import com.huynqb.laundrylocker.common.dto.NotificationRequest;
import com.huynqb.laundrylocker.common.media.CloudinaryMediaStorage;
import com.huynqb.laundrylocker.common.media.MediaPurpose;
import com.huynqb.laundrylocker.common.media.VerifiedMedia;
import com.huynqb.laundrylocker.common.security.UserRoles;
import com.huynqb.laundrylocker.order.client.LockerCellClient;
import com.huynqb.laundrylocker.order.client.LockerClient;
import com.huynqb.laundrylocker.order.client.LockerDroneClient;
import com.huynqb.laundrylocker.order.client.LockerLookupClient;
import com.huynqb.laundrylocker.order.client.NotificationClient;
import com.huynqb.laundrylocker.order.client.UserClient;
import com.huynqb.laundrylocker.order.dto.*;
import com.huynqb.laundrylocker.order.dto.admin.LockerInfo;
import com.huynqb.laundrylocker.order.model.*;
import com.huynqb.laundrylocker.order.repository.*;
import com.huynqb.laundrylocker.order.settings.OrderRules;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

@lombok.extern.slf4j.Slf4j
@Service
@RequiredArgsConstructor
public class DroneParcelIncidentService {
    static final double FPT_HCM_LATITUDE = 10.841100;
    static final double FPT_HCM_LONGITUDE = 106.809700;
    private static final Set<String> REPORTABLE_MISSION_STATES = Set.of(
            "LAUNCHING", "DEPARTED", "EN_ROUTE", "APPROACHING", "ARRIVED");
    /// F1-G30 — chặng đi giao mà drone đang ở trên không (LAUNCHING còn ở trạm, ARRIVED đã tới tủ nhận).
    static final Set<String> STALL_REPORTABLE_STATES = Set.of("DEPARTED", "EN_ROUTE", "APPROACHING");
    /// Chế độ thử sự cố đứng yên: không chờ autopilot báo đã cất cánh nên tính cả LAUNCHING (chưa tới tủ nhận).
    static final Set<String> STALL_TEST_REPORTABLE_STATES = Set.of("LAUNCHING", "DEPARTED", "EN_ROUTE", "APPROACHING");
    private static final Set<String> RECOVERY_ACTIONS = Set.of("ACCEPT", "START_SEARCHING");
    private static final Set<String> RECOVERY_OUTCOMES = Set.of("FOUND", "NOT_FOUND", "UNSAFE");
    /// Kiện hư nặng / hỏng hẳn không bay giao lại được: không điều phối về trạm bay, không đề xuất giao lại.
    private static final Set<String> NOT_REDELIVERABLE_CONDITIONS = Set.of("MAJOR_DAMAGE", "UNUSABLE");
    private static final Set<String> RESOLUTION_TYPES = Set.of(
            "FREE_REDELIVERY", "REDELIVERY_PARTIAL_COMPENSATION", "COMPENSATION_ONLY", "MANUAL_RESOLUTION");

    private final DroneParcelIncidentRepository incidentRepository;
    private final DroneIncidentEvidenceRepository evidenceRepository;
    private final DroneIncidentTimelineRepository timelineRepository;
    private final DroneIncidentResolutionProposalRepository proposalRepository;
    private final LockerOrderRepository orderRepository;
    private final DroneMissionRepository missionRepository;
    private final OrderStatusHistoryRepository orderHistoryRepository;
    private final DroneTelemetryRegistry telemetryRegistry;
    private final LockerDroneClient lockerDroneClient;
    private final LockerLookupClient lockerLookupClient;
    private final UserClient userClient;
    private final NotificationClient notificationClient;
    private final DroneReturnCommandGateway returnCommandGateway;
    private final IncidentCompensationGateway compensationGateway;
    private final IncidentRedeliveryGateway redeliveryGateway;
    private final DronePickupService dronePickupService;
    private final CloudinaryMediaStorage mediaStorage;
    private final ObjectMapper objectMapper;
    private final OrderRules rules;

    @Autowired(required = false)
    private ObjectProvider<ActionLog> actionLog;

    @Autowired(required = false)
    private DroneDemoFlightLogService demoFlightLogs;

    private void recordRecoveryAudit(
            String action, DroneParcelIncident incident, String from, String to, String note, Long actorUserId, String roles) {
        ActionLog logger = actionLog == null ? null : actionLog.getIfAvailable();
        if (logger == null) {
            return;
        }
        RequestActor actor = RequestActor.current();
        if (actor == null && actorUserId != null) {
            actor = new RequestActor(actorUserId, roles);
        }
        logger.record(
                ActionLog.Entry.of(action, "RECOVERY", incident.getId(), incident.getIncidentCode())
                        .change(from, to)
                        .note(note),
                actor);
    }
    private final LockerClient lockerClient;

    @Value("${app.drone.camera.stream-url-template:}")
    private String cameraStreamUrlTemplate;

    /// Khoá chung với Pi để ký link xem camera qua Cloudflare Tunnel (F1-G16); trống ⇒ suy từ DRONE_TELEMETRY_SECRET (DEVICE_KEY của drone).
    @Value("${app.drone.camera.stream-secret:}")
    private String cameraStreamSecret;

    @Value("${app.drone.telemetry.secret:}")
    private String telemetrySecret;

    /// Link xem camera dùng được trong bao lâu; app / web xin link mới trước khi hết hạn.
    @Value("${app.drone.camera.link-ttl-seconds:600}")
    private long cameraLinkTtlSeconds = 600;

    /// Thư cho người gửi / người nhận khi có sự cố sau lúc đã báo "đơn đang trên đường" (không bắt buộc trong test).
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private DroneDeliveryMailer mailer;

    /// Chọn trạm bay nhận kiện rơi đã tìm thấy (không có trong unit test cũ ⇒ bỏ qua bước điều phối).
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private DroneSourceLockerSelector stationSelector;

    private static final java.security.SecureRandom CUSTODY_PIN_RANDOM = new java.security.SecureRandom();

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LockerCellClient lockerCellClient;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private OrderService orderService;

    /// F1-G30 — lời mời thu hồi cho KTV trong bán kính (không có trong unit test cũ ⇒ giao thẳng như trước).
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private DroneRecoveryOfferRepository offerRepository;

    /// Mốc toạ độ GPS quá trình thu hồi (không bắt buộc trong unit test cũ).
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private DroneRecoveryTrackPointRepository trackPointRepository;

    /// Ghi nhật ký thư sau commit cần giao dịch riêng (không có trong unit test ⇒ ghi thẳng).
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private PlatformTransactionManager transactionManager;

    @Transactional
    public DroneParcelIncidentResponse report(
            Long orderId,
            Long actorUserId,
            String roles,
            String idempotencyKey,
            ReportDroppedParcelRequest request) {
        requireIdempotencyKey(idempotencyKey);
        DroneParcelIncident replay = incidentRepository.findByIdempotencyKey(idempotencyKey).orElse(null);
        if (replay != null) {
            if (!orderId.equals(replay.getOrderId())) {
                throw new BusinessException(
                        "IDEMPOTENCY_KEY_REUSED",
                        "The idempotency key was already used for another order",
                        HttpStatus.CONFLICT);
            }
            assertCanView(replay, actorUserId, roles);
            return toResponse(replay);
        }

        LockerOrder order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new NotFoundException("LockerOrder", orderId));
        if (!"DRONE_DELIVERY".equalsIgnoreCase(order.getType())) {
            throw new BusinessException("DRONE_ORDER_REQUIRED", "Dropped parcel incidents require a drone order");
        }
        DroneMission mission = missionRepository.findByOrderId(orderId)
                .orElseThrow(() -> new BusinessException("DRONE_MISSION_NOT_FOUND", "Drone mission not found"));
        assertReporter(actorUserId, roles, mission);
        if (!REPORTABLE_MISSION_STATES.contains(mission.getStatus())) {
            throw new BusinessException(
                    "DRONE_DROP_NOT_REPORTABLE",
                    "A dropped parcel can only be reported while the mission is active",
                    HttpStatus.CONFLICT);
        }
        DroneParcelIncident existing = incidentRepository.findByOrderId(orderId).orElse(null);
        if (existing != null) {
            throw new BusinessException(
                    "DRONE_DROP_INCIDENT_EXISTS",
                    "This journey already has incident " + existing.getIncidentCode(),
                    HttpStatus.CONFLICT);
        }

        DroneTelemetryFrame telemetry = telemetryRegistry.latest(mission.getDroneCode()).orElse(null);
        boolean telemetryLive = telemetryRegistry.isLive(mission.getDroneCode());
        Location location = incidentLocation(request, telemetry, telemetryLive, order, mission);
        VerifiedMedia snapshot = request.cameraSnapshot() == null
                ? null
                : mediaStorage.verify(request.cameraSnapshot(), MediaPurpose.REPORT_EVIDENCE, actorUserId);
        DroneParcelIncident incident = open(order, mission, new OpenRequest(
                actorUserId, roles, idempotencyKey.trim(), request.reason().trim(), location, telemetry, telemetryLive,
                snapshot, parseInstant(request.snapshotCapturedAt()),
                normalizeCameraStatus(request.cameraStatus(), snapshot),
                DroneIncidentStates.KIND_PARCEL_DROP, null, null));
        return toResponse(incident);
    }

    /// F1-G30 — một lần phát hiện drone dừng bất thường giữa chặng đi giao (bộ quét {@link DroneStallDetector}).
    public record StallReport(
            String stallReason, LocalDateTime stalledSince, double latitude, double longitude, String detail) {
    }

    /**
     * F1-G30 — hệ thống tự mở sự cố "Drone dừng bất thường giữa chuyến" khi drone đứng yên / mất tín hiệu quá số
     * phút admin đặt ở chặng đi giao. Cùng quy trình với báo rơi kiện (dừng nhiệm vụ, drone lỗi + phiếu kiểm tra,
     * yêu cầu quay về nếu còn bay được, báo KTV trong bán kính đi thu hồi, báo khách), chỉ khác loại và người báo
     * là hệ thống. Trả về {@code null} khi chuyến không còn mở được sự cố (đã có sự cố, đã tới tủ, đã kết thúc).
     */
    @Transactional
    public DroneParcelIncidentResponse reportStall(Long orderId, StallReport stall) {
        return reportStall(orderId, stall, STALL_REPORTABLE_STATES);
    }

    /// Như trên, chỉ mở khi nhiệm vụ đang ở một trong {@code reportableStates} (chế độ thử tính cả LAUNCHING).
    @Transactional
    public DroneParcelIncidentResponse reportStall(Long orderId, StallReport stall, Set<String> reportableStates) {
        String idempotencyKey = "auto-stall-order-" + orderId;
        if (incidentRepository.findByIdempotencyKey(idempotencyKey).isPresent()
                || incidentRepository.findByOrderId(orderId).isPresent()) {
            return null;
        }
        LockerOrder order = orderRepository.findByIdForUpdate(orderId).orElse(null);
        if (order == null || !"DRONE_DELIVERY".equalsIgnoreCase(order.getType())) {
            return null;
        }
        DroneMission mission = missionRepository.findByOrderId(orderId).orElse(null);
        if (mission == null || !reportableStates.contains(mission.getStatus())
                || incidentRepository.findByOrderId(orderId).isPresent()) {
            return null;
        }
        DroneTelemetryFrame telemetry = telemetryRegistry.latest(mission.getDroneCode()).orElse(null);
        boolean telemetryLive = telemetryRegistry.isLive(mission.getDroneCode());
        boolean signalLost = DroneIncidentStates.STALL_SIGNAL_LOST.equals(stall.stallReason());
        Location location = new Location(stall.latitude(), stall.longitude(), null,
                signalLost ? "LAST_TELEMETRY" : "TELEMETRY");
        DroneParcelIncident incident = open(order, mission, new OpenRequest(
                null, null, idempotencyKey, stall.detail(), location, telemetry, telemetryLive && !signalLost,
                null, null, "UNAVAILABLE",
                DroneIncidentStates.KIND_DRONE_STALLED, stall.stallReason(), stall.stalledSince()));
        return toResponse(incident);
    }

    /// Đủ dữ liệu để mở một sự cố. {@code actorUserId == null} ⇒ hệ thống tự mở (người báo ghi
    /// {@link DroneIncidentStates#SYSTEM_USER_ID}).
    private record OpenRequest(
            Long actorUserId, String roles, String idempotencyKey, String reason, Location location,
            DroneTelemetryFrame telemetry, boolean telemetryLive, VerifiedMedia snapshot, Instant snapshotCapturedAt,
            String cameraStatus, String kind, String stallReason, LocalDateTime stalledSince) {
        boolean automatic() {
            return actorUserId == null;
        }

        boolean stalled() {
            return DroneIncidentStates.KIND_DRONE_STALLED.equals(kind);
        }
    }

    private DroneParcelIncident open(LockerOrder order, DroneMission mission, OpenRequest req) {
        Long orderId = order.getId();
        Long actorUserId = req.actorUserId();
        Location location = req.location();
        DroneTelemetryFrame telemetry = req.telemetry();
        boolean telemetryLive = req.telemetryLive();
        VerifiedMedia snapshot = req.snapshot();
        String kindLabel = req.stalled() ? "Drone dừng bất thường" : "Sự cố rơi kiện";

        DroneParcelIncident incident = new DroneParcelIncident();
        incident.setIncidentCode("DPI-" + orderId + "-" + System.currentTimeMillis());
        incident.setOrderId(orderId);
        incident.setMissionId(mission.getId());
        incident.setDroneUnitId(mission.getDroneUnitId());
        incident.setDroneCode(mission.getDroneCode());
        incident.setReportedByUserId(req.automatic() ? DroneIncidentStates.SYSTEM_USER_ID : actorUserId);
        incident.setIdempotencyKey(req.idempotencyKey());
        incident.setReason(req.reason().length() <= 1000 ? req.reason() : req.reason().substring(0, 1000));
        incident.setIncidentKind(req.kind());
        incident.setStallReason(req.stallReason());
        incident.setStalledSince(req.stalledSince());
        incident.setAutoDetected(req.automatic());
        incident.setStatus("REPORTED");
        incident.setParcelStatus("DROP_REPORTED");
        incident.setRecoveryStatus("OPEN");
        incident.setInspectionStatus("OPEN");
        incident.setRedeliveryStatus("NOT_REQUIRED");
        incident.setCompensationStatus("NOT_REQUIRED");
        incident.setReturnFlightStatus("RETURN_REQUESTED");
        incident.setDropLatitude(location.latitude());
        incident.setDropLongitude(location.longitude());
        incident.setGpsAccuracyM(location.accuracyM());
        incident.setGpsSource(location.source());
        incident.setTelemetryStale(!telemetryLive);
        incident.setTelemetryObservedAt(telemetry == null || telemetry.observedAtMs() == null
                ? null : Instant.ofEpochMilli(telemetry.observedAtMs()));
        incident.setTelemetryJson(json(telemetry));
        incident.setCameraStatus(req.cameraStatus());
        incident.setCameraSnapshotUrl(snapshot == null ? null : snapshot.secureUrl());
        incident = incidentRepository.saveAndFlush(incident);

        if (snapshot != null) {
            saveEvidence(incident.getId(), "REPORT", snapshot, "Ảnh camera tại thời điểm báo rơi",
                    location.latitude(), location.longitude(), location.accuracyM(),
                    req.snapshotCapturedAt(), actorUserId);
        }

        // Stop the delivery state machine before any external action. It can no
        // longer advance to DEPOSITED/DELIVERED from telemetry or operator input.
        String oldMissionStatus = mission.getStatus();
        mission.setStatus("DROP_REPORTED");
        mission.setEndedAt(LocalDateTime.now());
        mission.setEndedByUserId(actorUserId);
        mission.setEndNote(kindLabel + " " + incident.getIncidentCode());
        mission.setFailedStage(oldMissionStatus);
        missionRepository.save(mission);
        String oldOrderStage = order.getDeliveryStage();
        order.setDeliveryStage("DROP_REPORTED");
        orderRepository.save(order);
        addOrderHistory(orderId, oldOrderStage, "DROP_REPORTED", actorUserId,
                req.stalled()
                        ? "Hệ thống tự mở sự cố drone dừng bất thường " + incident.getIncidentCode() + ": " + req.reason()
                        : "Báo sự cố rơi kiện " + incident.getIncidentCode());

        try {
            lockerDroneClient.transitionDroneStatus(
                    mission.getDroneUnitId(),
                    new DroneStatusTransitionRequest(
                            "IN_FLIGHT", "FAULT", kindLabel + " " + incident.getIncidentCode(), false));
        } catch (Exception ignored) {
            // Fleet state may already be FAULT/offline. The incident remains the
            // source of truth and the drone is never set back to IDLE here.
        }

        // locker-service lỗi không được chặn việc báo rơi: drone đã mất kiện, sự cố và việc dừng nhiệm vụ phải ghi
        // được. Không có phiếu ⇒ thu hồi chờ admin phân công tay (AWAITING_ASSIGNMENT).
        IncidentTicketBundle tickets = null;
        try {
            var ticketResponse = lockerDroneClient.createIncidentTickets(new CreateIncidentTicketsCommand(
                    incident.getId(), incident.getIncidentCode(), order.getId(), order.getOrderCode(),
                    mission.getDroneUnitId(), mission.getDroneCode(), incident.getReportedByUserId(), req.reason(),
                    location.latitude(), location.longitude(), location.accuracyM(), incident.getCameraSnapshotUrl(),
                    req.kind()));
            tickets = ticketResponse == null ? null : ticketResponse.data();
        } catch (RuntimeException ex) {
            log.warn("Incident {} reported without locker tickets: {}", incident.getIncidentCode(), ex.getMessage());
        }
        if (tickets != null) {
            incident.setInspectionReportId(tickets.inspectionReportId());
            incident.setInspectionStatus(tickets.inspectionTechnicianId() == null ? "AWAITING_ASSIGNMENT" : "ASSIGNED");
        }
        incident.setParcelStatus("RECOVERY_PENDING");
        // F1-G30 — báo mọi KTV đang trực trong bán kính, ai nhận trước thì đi. Không tra được danh sách (locker-service
        // lỗi) ⇒ giữ cách cũ: giao thẳng KTV locker-service đã chọn kèm phiếu.
        List<DroneRecoveryOffer> offers = offerRecovery(incident, location);
        if (offers != null && !offers.isEmpty()) {
            incident.setRecoveryStatus(DroneIncidentStates.RECOVERY_OFFERED);
        } else if (offers == null && tickets != null && tickets.recoveryTechnicianId() != null) {
            incident.setRecoveryAssignedToUserId(tickets.recoveryTechnicianId());
            incident.setRecoveryLockerId(tickets.recoveryLockerId());
            incident.setRecoveryStatus("ASSIGNED");
        } else {
            incident.setRecoveryStatus("AWAITING_ASSIGNMENT");
        }

        DroneReturnCommandGateway.CommandResult rtl = canRequestReturn(telemetry, telemetryLive)
                ? returnCommandGateway.requestReturnToLaunch(mission.getDroneCode(), incident.getIncidentCode())
                : new DroneReturnCommandGateway.CommandResult(false, "Dữ liệu bay đã cũ hoặc chưa xác định được an toàn bay");
        incident.setReturnFlightStatus(rtl.requested()
                ? "RETURN_REQUESTED" : "MANUAL_INTERVENTION_REQUIRED");
        // Drone không nhận lệnh quay về chỉ là việc của bước "drone quay về" (đội bay đưa về rồi admin xác nhận tay);
        // sự cố vẫn đi tiếp luồng thu hồi. Trước đây cả sự cố mang nhãn "Cần can thiệp thủ công" ngay khi báo — ở
        // DEMO (không telemetry) là mọi sự cố.
        incident.setStatus("INVESTIGATING");
        incident = incidentRepository.save(incident);
        timeline(incident, req.stalled() ? "DRONE_STALL_DETECTED" : "INCIDENT_REPORTED", null, incident.getStatus(),
                actorUserId, req.reason(),
                req.stalled() ? json(stallMetadata(req, location)) : null);
        recordRecoveryAudit(req.stalled() ? "DRONE_STALL_INCIDENT_OPENED" : "DROP_INCIDENT_REPORTED", incident,
                oldMissionStatus, "DROP_REPORTED", req.reason(), actorUserId, req.roles());
        timeline(incident, "RETURN_REQUEST", null, incident.getReturnFlightStatus(), actorUserId, rtl.detail(), null);
        if (tickets == null) {
            timeline(incident, "RECOVERY_TICKETS_UNAVAILABLE", null, incident.getRecoveryStatus(), null,
                    "Chưa tạo được phiếu kiểm tra/thu hồi bên tủ — admin phân công KTV thu hồi bằng tay", null);
        }
        recordOfferTimeline(incident, offers);
        if (demoFlightLogs != null) {
            try {
                demoFlightLogs.recordForIncidentIfOffline(incident, mission, order);
            } catch (Exception ignored) {
                // Demo blackbox logging must never block incident creation.
            }
        }
        DroneParcelIncident created = incident;
        IncidentTicketBundle createdTickets = tickets;
        List<DroneRecoveryOffer> createdOffers = offers == null ? List.of() : offers;
        afterCommit(() -> notifyIncidentCreatedQuietly(created, order, createdTickets, createdOffers));
        mailDropReported(order, mission, incident);
        return incident;
    }

    private Map<String, Object> stallMetadata(OpenRequest req, Location location) {
        Map<String, Object> metadata = new java.util.LinkedHashMap<>();
        metadata.put("stallReason", req.stallReason());
        metadata.put("stalledSince", req.stalledSince() == null ? "" : req.stalledSince().toString());
        metadata.put("latitude", location.latitude());
        metadata.put("longitude", location.longitude());
        metadata.put("stallMinutes", rules.droneStallMinutes());
        return metadata;
    }

    public Map<String, Object> camera(Long orderId, Long actorUserId, String roles) {
        LockerOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new NotFoundException("LockerOrder", orderId));
        DroneMission mission = missionRepository.findByOrderId(orderId)
                .orElseThrow(() -> new BusinessException("DRONE_MISSION_NOT_FOUND", "Drone mission not found"));
        boolean assignedDroneTechnician = UserRoles.parse(roles).contains("DRONE_TECHNICIAN")
                && actorUserId.equals(mission.getAssignedByUserId());
        if (!UserRoles.isAdmin(roles) && !assignedDroneTechnician) {
            throw new BusinessException("DRONE_JOURNEY_FORBIDDEN", "Only the assigned technician or Admin may view camera", HttpStatus.FORBIDDEN);
        }
        return cameraView(order, mission);
    }

    /**
     * Người gửi / người nhận xem camera drone của đơn mình (F1-G16) — chỉ trong lúc drone đang bay tới tủ nhận
     * (LAUNCHING … ARRIVED). Ngoài khoảng đó không cấp link, để không ai xem được camera khi drone đang ở trạm.
     */
    public Map<String, Object> cameraForCustomer(Long orderId, Long actorUserId) {
        LockerOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new NotFoundException("LockerOrder", orderId));
        Long receiverUserId = order.getReceiverUserId() != null ? order.getReceiverUserId() : order.getReceiverId();
        boolean party = actorUserId != null
                && (actorUserId.equals(order.getUserId()) || actorUserId.equals(receiverUserId));
        if (!"DRONE_DELIVERY".equals(order.getType()) || !party) {
            throw new BusinessException("DRONE_JOURNEY_FORBIDDEN", "Only the sender or receiver may view this camera",
                    HttpStatus.FORBIDDEN);
        }
        if (!DroneMissionProgressService.IN_FLIGHT_STAGES.contains(order.getDeliveryStage())) {
            throw new BusinessException("DRONE_CAMERA_NOT_LIVE", "Camera chỉ xem được khi drone đang bay", HttpStatus.CONFLICT);
        }
        DroneMission mission = missionRepository.findByOrderId(orderId)
                .orElseThrow(() -> new BusinessException("DRONE_MISSION_NOT_FOUND", "Drone mission not found"));
        return cameraView(order, mission);
    }

    private Map<String, Object> cameraView(LockerOrder order, DroneMission mission) {
        DroneTelemetryFrame frame = telemetryRegistry.latest(mission.getDroneCode()).orElse(null);
        boolean telemetryLive = telemetryRegistry.isLive(mission.getDroneCode());
        // Số đo bay luôn đi kèm, kể cả khi chưa cấu hình luồng camera: KTV vẫn cần pin, chế độ bay
        // và toạ độ để quyết định báo rơi kiện. Giữ quy ước cũ: -1 / "UNKNOWN" / 0 / "" khi thiếu.
        Map<String, Object> result = new HashMap<>();
        result.put("droneCode", mission.getDroneCode());
        result.put("journeyStatus", String.valueOf(order.getDeliveryStage()));
        result.put("telemetryLive", telemetryLive);
        result.put("telemetryAvailable", frame != null);
        boolean simulatedLocation = !telemetryLive
                && "DEMO".equalsIgnoreCase(order.getFulfillmentMode());
        result.put("batteryPercent", frame == null || frame.batteryPercent() == null ? -1 : frame.batteryPercent());
        result.put("flightMode", frame == null || frame.flight() == null || frame.flight().mode() == null
                ? "UNKNOWN" : frame.flight().mode());
        double[] routePos = calculateRouteCoordinates(order, mission);
        double fallbackLat = routePos != null ? routePos[0] : FPT_HCM_LATITUDE;
        double fallbackLng = routePos != null ? routePos[1] : FPT_HCM_LONGITUDE;
        result.put("latitude", frame != null && frame.hasPosition()
                ? frame.lat() : simulatedLocation ? fallbackLat : 0D);
        result.put("longitude", frame != null && frame.hasPosition()
                ? frame.lng() : simulatedLocation ? fallbackLng : 0D);
        result.put("locationSource", frame != null && frame.hasPosition()
                ? "TELEMETRY" : simulatedLocation ? "FLIGHT_PATH" : "UNAVAILABLE");
        result.put("observedAt", frame == null || frame.observedAt() == null ? "" : frame.observedAt());
        result.put("gpsFix", frame != null && frame.hasPosition());
        result.put("gpsFixType", frame == null || frame.gps() == null ? null : frame.gps().fixType());
        result.put("satellites", frame == null || frame.gps() == null ? null : frame.gps().satellites());
        result.put("altitudeM", frame == null || frame.position() == null ? null : frame.position().relativeAltM());
        result.put("headingDeg", frame == null ? null : frame.headingDeg());
        result.put("groundSpeedMs", frame == null ? null : frame.groundSpeedMs());
        putArucoHeight(result, mission.getDroneCode(), frame);
        // Địa chỉ camera: tên miền cố định của tunnel (cấu hình) — hoặc địa chỉ https Pi tự báo khi chạy quick tunnel.
        String reported = frame == null || frame.pi() == null ? null
                : DroneCameraLinkSigner.isPublicHttps(frame.pi().cameraPublicUrl())
                ? frame.pi().cameraPublicUrl() : frame.pi().cameraStreamUrl();
        String streamBase = StringUtils.hasText(cameraStreamUrlTemplate)
                ? cameraStreamUrlTemplate.replace("{droneCode}", mission.getDroneCode())
                : DroneCameraLinkSigner.isPublicHttps(reported) ? reported.trim() : null;
        if (streamBase == null) {
            result.put("status", "UNAVAILABLE");
            result.put("integrationAvailable", false);
            return result;
        }
        DroneCameraLinkSigner.SignedLink link = DroneCameraLinkSigner.sign(
                streamBase, mission.getDroneCode(), effectiveCameraSecret(mission.getDroneCode()), cameraLinkTtlSeconds, Instant.now());
        result.put("status", "CONNECTING");
        result.put("integrationAvailable", true);
        result.put("streamType", streamBase.toLowerCase().contains(".m3u8") ? "HLS" : "MJPEG");
        result.put("streamUrl", link.url());
        result.put("streamSigned", link.expiresAt() != null);
        // Giờ UTC (ISO-8601): client xin link mới trước lúc này.
        if (link.expiresAt() != null) {
            result.put("streamExpiresAt", link.expiresAt().toString());
        }
        return result;
    }

    /// Admin xem camera trực tiếp của một drone (trang chi tiết phần cứng drone, không cần đơn đang bay).
    /// Luôn trả link HTTPS đã ký qua Cloudflare Tunnel khi Pi đã báo `cameraPublicUrl` hoặc có cấu hình template.
    @Transactional(readOnly = true)
    public Map<String, Object> adminDroneCamera(String droneCode) {
        String code = droneCode == null ? "" : droneCode.trim();
        DroneTelemetryFrame frame = StringUtils.hasText(code)
                ? telemetryRegistry.latest(code).orElse(null)
                : null;
        boolean piOnline = StringUtils.hasText(code) && telemetryRegistry.isPiOnline(code, 60_000L);
        boolean telemetryLive = StringUtils.hasText(code) && telemetryRegistry.isLive(code);

        Map<String, Object> result = new HashMap<>();
        result.put("droneCode", code);
        result.put("piOnline", piOnline);
        result.put("telemetryLive", telemetryLive);
        result.put("mavlinkStatus", frame != null && frame.link() != null && frame.link().mavlink() != null
                ? frame.link().mavlink() : "DISCONNECTED");
        result.put("observedAt", frame == null || frame.observedAt() == null ? "" : frame.observedAt());
        putArucoHeight(result, code, frame);

        String reported = frame == null || frame.pi() == null ? null
                : DroneCameraLinkSigner.isPublicHttps(frame.pi().cameraPublicUrl())
                ? frame.pi().cameraPublicUrl() : frame.pi().cameraStreamUrl();
        String streamBase = StringUtils.hasText(cameraStreamUrlTemplate)
                ? cameraStreamUrlTemplate.replace("{droneCode}", code)
                : DroneCameraLinkSigner.isPublicHttps(reported) ? reported.trim() : null;
        if (streamBase == null) {
            result.put("status", piOnline ? "UNAVAILABLE" : "OFFLINE");
            result.put("integrationAvailable", false);
            return result;
        }
        DroneCameraLinkSigner.SignedLink link = DroneCameraLinkSigner.sign(
                streamBase, code, effectiveCameraSecret(code), cameraLinkTtlSeconds, Instant.now());
        result.put("status", piOnline ? "CONNECTING" : "OFFLINE");
        result.put("integrationAvailable", true);
        result.put("streamType", streamBase.toLowerCase().contains(".m3u8") ? "HLS" : "MJPEG");
        result.put("streamUrl", link.url());
        result.put("streamSigned", link.expiresAt() != null);
        if (link.expiresAt() != null) {
            result.put("streamExpiresAt", link.expiresAt().toString());
        }
        return result;
    }

    /// Pi còn gửi telemetry trong khoảng này thì độ cao tới mã ArUco còn là số đo hiện tại.
    static final long ARUCO_FRESH_WINDOW_MS = 10_000;

    /// Độ cao tới mã ArUco camera Pi đang đo (nhóm `aruco` của telemetry) cho mọi khung camera: hành trình drone, chi
    /// tiết drone, app KTV. Không gắn với autopilot: bàn thử chỉ có Pi + camera vẫn hiện được. Pi im quá
    /// {@link #ARUCO_FRESH_WINDOW_MS} hoặc không thấy mã ⇒ `arucoVisible = false`, `arucoHeightM = null`.
    private void putArucoHeight(Map<String, Object> result, String droneCode, DroneTelemetryFrame frame) {
        DroneTelemetryFrame.Aruco aruco = frame == null ? null : frame.aruco();
        boolean fresh = aruco != null && telemetryRegistry.isPiOnline(droneCode, ARUCO_FRESH_WINDOW_MS);
        // Độ cao ≤ 0 là số đo hỏng (Pi cũ dùng sai ma trận camera) — không hiện, càng không coi là "đủ thấp".
        boolean visible = fresh && Boolean.TRUE.equals(aruco.visible()) && aruco.heightM() != null
                && aruco.heightM() > 0;
        // Ngưỡng lấy từ cấu hình admin (nguồn gốc; Pi nhận cùng số này qua lệnh giao hàng). 0 = tắt điều kiện.
        double maxHeight = Math.max(0, rules.droneReleaseMaxHeightCm()) / 100.0;
        // Có nhiệm vụ thì chỉ mã ô đích được tính; chưa có nhiệm vụ (bàn thử, trang chi tiết drone) thì mã đang thấy.
        boolean countsForRelease = visible && (Boolean.TRUE.equals(aruco.isTarget()) || aruco.targetMarkerId() == null);
        result.put("arucoAvailable", aruco != null);
        result.put("arucoVisible", visible);
        result.put("arucoMarkerId", visible ? aruco.markerId() : null);
        result.put("arucoTargetMarkerId", aruco == null ? null : aruco.targetMarkerId());
        result.put("arucoIsTarget", visible && Boolean.TRUE.equals(aruco.isTarget()));
        result.put("arucoHeightM", visible ? aruco.heightM() : null);
        result.put("arucoHeightOk", countsForRelease && maxHeight > 0 && aruco.heightM() <= maxHeight);
        result.put("releaseMaxHeightM", maxHeight);
        result.put("arucoReleaseHeightM", fresh ? aruco.releaseHeightM() : null);
        result.put("arucoDeliveryState", fresh ? aruco.deliveryState() : null);
    }

    private String effectiveCameraSecret(String droneCode) {
        if (StringUtils.hasText(cameraStreamSecret)) {
            return cameraStreamSecret.trim();
        }
        if (StringUtils.hasText(telemetrySecret) && StringUtils.hasText(droneCode)) {
            return DroneTelemetrySigner.deviceKey(telemetrySecret.trim(), droneCode);
        }
        return "";
    }

    public List<DroneParcelIncidentResponse> list(Long actorUserId, String roles, boolean recoveryQueue) {
        List<String> parsedRoles = UserRoles.parse(roles);
        List<DroneParcelIncident> incidents;
        if (UserRoles.isAdmin(roles)) {
            incidents = incidentRepository.findAllByOrderByUpdatedAtDesc();
        } else if (recoveryQueue || parsedRoles.contains("LOCKER_TECHNICIAN")) {
            incidents = withOffered(
                    incidentRepository.findByRecoveryAssignedToUserIdOrderByUpdatedAtDesc(actorUserId), actorUserId);
        } else if (parsedRoles.contains("DRONE_TECHNICIAN")) {
            incidents = incidentRepository.findByReportedByUserIdOrRecoveryAssignedToUserIdOrderByUpdatedAtDesc(
                    actorUserId, actorUserId);
        } else {
            // Khách không cần (và không nên) thấy tên, ảnh, khoảng cách các KTV được báo đi thu hồi.
            return toResponses(
                    incidentRepository.findVisibleToCustomer(actorUserId, customerPhonesQuietly(actorUserId)), true);
        }
        return toResponses(incidents);
    }

    private static final Set<String> NO_PHONE = Set.of("#");

    private Set<String> customerPhonesQuietly(Long customerUserId) {
        if (customerUserId == null || userClient == null) {
            return NO_PHONE;
        }
        try {
            var response = userClient.getUser(customerUserId);
            var user = response == null ? null : response.data();
            Set<String> variants = PhoneNumbers.variants(user == null ? null : user.phoneNumber());
            return variants.isEmpty() ? NO_PHONE : variants;
        } catch (Exception ex) {
            log.debug("Could not load phone number of customer {}: {}", customerUserId, ex.getMessage());
            return NO_PHONE;
        }
    }

    private boolean isCustomerOrReceiver(LockerOrder order, Long customerUserId) {
        if (order == null || customerUserId == null) {
            return false;
        }
        if (customerUserId.equals(order.getUserId())
                || customerUserId.equals(order.getReceiverUserId())
                || customerUserId.equals(order.getReceiverId())) {
            return true;
        }
        String storedPhone = PhoneNumbers.stripSeparators(order.getReceiverPhone());
        return storedPhone != null && customerPhonesQuietly(customerUserId).contains(storedPhone);
    }

    /// Sự cố trên đơn của chính khách (người gửi / người nhận) cho app khách — không xét vai trò: tài khoản vừa là
    /// khách vừa là KTV tủ trước đây đi nhánh KTV nên thấy hàng thu hồi của mình thay vì sự cố của đơn mình.
    @Transactional(readOnly = true)
    public List<DroneParcelIncidentResponse> listForCustomer(Long customerUserId) {
        return toResponses(
                incidentRepository.findVisibleToCustomer(customerUserId, customerPhonesQuietly(customerUserId)), true);
    }

    /// Chi tiết một sự cố cho app khách: chỉ người gửi / người nhận của đơn; bản cho khách (không PIN ô, không
    /// danh sách KTV được báo, không hành trình GPS của KTV).
    @Transactional(readOnly = true)
    public DroneParcelIncidentResponse getForCustomer(Long incidentId, Long customerUserId) {
        DroneParcelIncident incident = find(incidentId);
        LockerOrder order = orderRepository.findById(incident.getOrderId()).orElse(null);
        if (!isCustomerOrReceiver(order, customerUserId)) {
            throw new BusinessException("INCIDENT_FORBIDDEN", "You cannot view this incident", HttpStatus.FORBIDDEN);
        }
        return toResponses(List.of(incident), true).get(0);
    }

    /// Danh sách sự cố cho app KTV drone: sự cố mình báo, mình được giao thu hồi, hoặc xảy ra trên
    /// chuyến bay mình đã tiếp nhận (kể cả khi admin báo thay). Chỉ vai trò DRONE_TECHNICIAN.
    public List<DroneParcelIncidentResponse> listForDroneTechnician(Long actorUserId, String roles) {
        requireDroneTechnician(roles);
        return toResponses(withOffered(incidentRepository.findVisibleToDroneTechnician(actorUserId), actorUserId));
    }

    /// F1-G30 — thêm (lên đầu) các sự cố đang mời KTV này đi thu hồi mà chưa ai nhận.
    private List<DroneParcelIncident> withOffered(List<DroneParcelIncident> incidents, Long technicianId) {
        if (offerRepository == null || technicianId == null) {
            return incidents;
        }
        Set<Long> present = new java.util.HashSet<>();
        incidents.forEach(incident -> present.add(incident.getId()));
        List<Long> offeredIds = offerRepository.findByTechnicianIdAndStatus(technicianId, DroneRecoveryOffer.OFFERED)
                .stream()
                .map(DroneRecoveryOffer::getIncidentId)
                .filter(id -> !present.contains(id))
                .distinct()
                .toList();
        if (offeredIds.isEmpty()) {
            return incidents;
        }
        List<DroneParcelIncident> result = new java.util.ArrayList<>(incidentRepository.findAllById(offeredIds).stream()
                .filter(incident -> DroneIncidentStates.RECOVERY_OFFERED.equals(incident.getRecoveryStatus()))
                .sorted(java.util.Comparator.comparing(DroneParcelIncident::getCreatedAt,
                        java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder())))
                .toList());
        result.addAll(incidents);
        return result;
    }

    /// KTV từng được báo đi thu hồi sự cố này (kể cả lời mời đã rút — mở thông báo "đã có người nhận" vẫn xem được).
    private boolean wasOffered(DroneParcelIncident incident, Long technicianId) {
        return offerRepository != null && technicianId != null
                && offerRepository.findByIncidentIdAndTechnicianId(incident.getId(), technicianId).isPresent();
    }

    public DroneParcelIncidentResponse getForDroneTechnician(Long incidentId, Long actorUserId, String roles) {
        requireDroneTechnician(roles);
        DroneParcelIncident incident = find(incidentId);
        boolean involved = actorUserId.equals(incident.getReportedByUserId())
                || actorUserId.equals(incident.getRecoveryAssignedToUserId())
                || (incident.getMissionId() != null && missionRepository.findById(incident.getMissionId())
                        .map(mission -> actorUserId.equals(mission.getAssignedByUserId()))
                        .orElse(false))
                || wasOffered(incident, actorUserId);
        if (!involved) {
            throw new BusinessException(
                    "INCIDENT_FORBIDDEN", "Sự cố này không thuộc chuyến bay của bạn", HttpStatus.FORBIDDEN);
        }
        return toResponse(incident);
    }

    public DroneParcelIncidentResponse get(Long incidentId, Long actorUserId, String roles) {
        DroneParcelIncident incident = find(incidentId);
        assertCanView(incident, actorUserId, roles);
        return toResponse(incident);
    }

    @Transactional
    public DroneParcelIncidentResponse recoveryAction(
            Long incidentId, Long actorUserId, DroneRecoveryUpdateRequest request) {
        DroneParcelIncident incident = locked(incidentId);
        assertRecoveryAssignee(incident, actorUserId);
        String action = request.action().trim().toUpperCase(Locale.ROOT);
        if (!RECOVERY_ACTIONS.contains(action)) {
            throw new BusinessException("RECOVERY_ACTION_INVALID", "Unsupported recovery action");
        }
        String previous = incident.getRecoveryStatus();
        if ("ACCEPT".equals(action)) {
            requireState(previous, Set.of("ASSIGNED"), "RECOVERY_NOT_ACCEPTABLE");
            incident.setRecoveryStatus("ACCEPTED");
        } else {
            requireState(previous, Set.of("ACCEPTED"), "RECOVERY_NOT_STARTABLE");
            incident.setRecoveryStatus("SEARCHING");
            incident.setRecoveryStartedAt(LocalDateTime.now());
            incident.setStatus("RECOVERY_IN_PROGRESS");
        }
        incidentRepository.save(incident);
        TechnicianPresenceDto actionPresence = resolveTechPresence(actorUserId, null);
        if (actionPresence != null) {
            recordTrackPoint(incident.getId(), actorUserId, incident.getRecoveryStatus(),
                    "ACCEPT".equals(action) ? "ACCEPT" : "START_SEARCHING",
                    actionPresence.latitude(), actionPresence.longitude(), actionPresence.accuracyM());
        }
        timeline(incident, "RECOVERY_" + action, previous, incident.getRecoveryStatus(), actorUserId, null, null);
        recordRecoveryAudit("ACCEPT".equals(action) ? "RECOVERY_ACCEPTED" : "RECOVERY_STARTED",
                incident, previous, incident.getRecoveryStatus(), null, actorUserId, null);
        return toResponse(incident);
    }

    @Transactional
    public DroneParcelIncidentResponse submitRecovery(
            Long incidentId, Long actorUserId, DroneRecoverySubmitRequest request) {
        DroneParcelIncident incident = locked(incidentId);
        assertRecoveryAssignee(incident, actorUserId);
        requireState(incident.getRecoveryStatus(), Set.of("SEARCHING"), "RECOVERY_NOT_SEARCHING");
        String outcome = request.outcome().trim().toUpperCase(Locale.ROOT);
        if (!RECOVERY_OUTCOMES.contains(outcome)) {
            throw new BusinessException("RECOVERY_OUTCOME_INVALID", "Outcome must be FOUND, NOT_FOUND or UNSAFE");
        }
        String condition = request.parcelCondition() == null
                ? "UNKNOWN" : request.parcelCondition().trim().toUpperCase(Locale.ROOT);
        if ("FOUND".equals(outcome) && !DroneIncidentStates.CONDITIONS.contains(condition)) {
            throw new BusinessException("PARCEL_CONDITION_INVALID", "Unknown parcel condition");
        }
        if (request.evidence() == null || request.evidence().isEmpty()) {
            throw new BusinessException("RECOVERY_EVIDENCE_REQUIRED", "Recovery result requires at least one photo");
        }
        for (DroneIncidentEvidenceRequest item : request.evidence()) {
            VerifiedMedia media = mediaStorage.verify(item.media(), MediaPurpose.REPORT_EVIDENCE, actorUserId);
            saveEvidence(incidentId, "RECOVERY", media, item.caption(), item.latitude(), item.longitude(),
                    item.gpsAccuracyM(), parseInstant(item.capturedAt()), actorUserId);
        }
        incident.setRecoveryOutcome(outcome);
        incident.setParcelCondition(condition);
        incident.setRecoveryNote(trim(request.note()));
        incident.setRecoveredLatitude(request.latitude());
        incident.setRecoveredLongitude(request.longitude());
        incident.setRecoveredGpsAccuracyM(request.gpsAccuracyM());
        incident.setRecoverySubmittedAt(LocalDateTime.now());
        incident.setRecoveryStatus("SUBMITTED");
        incident.setParcelStatus("FOUND".equals(outcome)
                ? (Set.of("MINOR_DAMAGE", "MAJOR_DAMAGE", "UNUSABLE").contains(condition) ? "DAMAGED" : "FOUND")
                : "NOT_FOUND".equals(outcome) ? "LOST" : "RECOVERY_PENDING");
        incident.setStatus("AWAITING_ADMIN_REVIEW");
        incidentRepository.save(incident);
        recordTrackPoint(incident.getId(), actorUserId, "SUBMITTED", "SUBMIT",
                request.latitude(), request.longitude(), request.gpsAccuracyM());
        timeline(incident, "RECOVERY_SUBMITTED", "SEARCHING", "SUBMITTED", actorUserId, request.note(), null);
        recordRecoveryAudit("RECOVERY_SUBMITTED", incident, "SEARCHING", outcome, request.note(), actorUserId, null);
        String code = incident.getIncidentCode();
        Long submittedId = incident.getId();
        String result = "FOUND".equals(outcome) ? "đã tìm thấy kiện"
                : "NOT_FOUND".equals(outcome) ? "không tìm thấy kiện" : "không tiếp cận được khu vực";
        afterCommit(() -> notifyAdminsQuietly("Kết quả thu hồi chờ xác minh",
                "KTV báo " + result + " cho sự cố " + code + ". Vui lòng xác minh kết quả.",
                "DRONE_INCIDENT_RECOVERY_SUBMITTED", submittedId));
        return toResponse(incident);
    }

    @Transactional
    public DroneParcelIncidentResponse verifyRecovery(Long incidentId, Long adminUserId) {
        DroneParcelIncident incident = locked(incidentId);
        requireState(incident.getRecoveryStatus(), Set.of("SUBMITTED"), "RECOVERY_NOT_SUBMITTED");
        incident.setRecoveryStatus("VERIFIED");
        incident.setRecoveryVerifiedAt(LocalDateTime.now());
        incident.setStatus("AWAITING_ADMIN_REVIEW");
        incidentRepository.save(incident);
        timeline(incident, "RECOVERY_VERIFIED", "SUBMITTED", "VERIFIED", adminUserId, null, null);
        if ("FOUND".equals(incident.getRecoveryOutcome())
                && !notRedeliverable(incident)) {
            dispatchToRecoveryStation(incident, adminUserId);
        }
        announceRecoveryVerified(incident);
        return toResponse(incident);
    }

    /// Kiện đã tìm thấy và admin đã xác minh ⇒ điều phối về trạm bay gần nơi tìm thấy nhất còn drone, để đơn giao
    /// lại (khi khách đồng ý) bay thẳng từ trạm đó. KTV thu hồi thấy tên, địa chỉ, toạ độ trạm để chỉ đường.
    /// Hết drone ⇒ trạm gần nhất có bãi đáp sẵn sàng và báo admin; không có trạm ⇒ giữ nơi bàn giao cũ, báo admin
    /// (đơn giao lại khi đó bay từ tủ gửi cũ, ghi chú mang kiện từ kho tới trạm).
    private void dispatchToRecoveryStation(DroneParcelIncident incident, Long adminUserId) {
        if (stationSelector == null) {
            return;
        }
        LockerOrder order = orderRepository.findById(incident.getOrderId()).orElse(null);
        Double latitude = incident.getRecoveredLatitude() != null ? incident.getRecoveredLatitude()
                : incident.getDropLatitude();
        Double longitude = incident.getRecoveredLongitude() != null ? incident.getRecoveredLongitude()
                : incident.getDropLongitude();
        Long destinationId = order == null ? null
                : order.getDestinationLockerId() != null ? order.getDestinationLockerId() : order.getLockerId();
        var station = latitude == null || longitude == null || destinationId == null
                ? java.util.Optional.<DroneSourceLockerSelector.RecoveryStation>empty()
                : stationSelector.recoveryStation(latitude, longitude, destinationId);
        String code = incident.getIncidentCode();
        Long incidentId = incident.getId();
        if (station.isEmpty()) {
            timeline(incident, "RECOVERY_STATION_UNAVAILABLE", null, null, adminUserId,
                    "Không có trạm bay nào nhận được kiện (bãi đáp sẵn sàng, trong tầm bay tới tủ nhận) — "
                            + "giữ nơi bàn giao cũ", null);
            afterCommit(() -> notifyAdminsQuietly("Chưa điều phối được trạm cho kiện tìm thấy",
                    "Sự cố " + code + ": không có trạm bay nào nhận được kiện, kiện giữ ở nơi bàn giao cũ.",
                    "DRONE_INCIDENT_STATION_UNAVAILABLE", incidentId));
            return;
        }
        DroneSourceLockerSelector.RecoveryStation selected = station.get();
        LockerInfo locker = selected.locker();
        Long previousLocker = incident.getRecoveryLockerId();
        incident.setRecoveryLockerId(locker.id());
        incident.setRecoveryStationDispatchedAt(LocalDateTime.now());
        incident.setRecoveryStationName(StringUtils.hasText(locker.name()) ? locker.name() : locker.code());
        incident.setRecoveryStationAddress(locker.address());
        incident.setRecoveryStationLatitude(locker.latitude());
        incident.setRecoveryStationLongitude(locker.longitude());
        incident.setRecoveryStationDistanceM(selected.distanceMeters());
        incident.setRecoveryStationDroneAvailable(selected.droneAvailable());
        allocateRecoveryBox(incident, locker, adminUserId);
        incidentRepository.save(incident);
        String stationName = incident.getRecoveryStationName();
        String distance = String.format(Locale.ROOT, "%.1f km", selected.distanceMeters() / 1000.0);
        String boxHint = incident.getRecoveryBoxNumber() != null
                ? " · Ô tủ #" + incident.getRecoveryBoxNumber() + " (PIN: " + incident.getRecoveryBoxPin() + ")"
                : "";
        timeline(incident, "RECOVERY_STATION_DISPATCHED", null, null, adminUserId,
                "Điều phối kiện về trạm " + stationName + " (cách nơi tìm thấy ~" + distance + ")" + boxHint
                        + (selected.droneAvailable() ? "" : " — trạm đang hết drone, kiện chờ drone tại trạm"),
                json(Map.of("previousLockerId", previousLocker == null ? "" : previousLocker,
                        "stationLockerId", locker.id(), "distanceMeters", selected.distanceMeters(),
                        "droneAvailable", selected.droneAvailable(),
                        "recoveryBoxId", incident.getRecoveryBoxId() == null ? "" : incident.getRecoveryBoxId(),
                        "recoveryBoxNumber", incident.getRecoveryBoxNumber() == null ? "" : incident.getRecoveryBoxNumber())));
        Long technicianId = incident.getRecoveryAssignedToUserId();
        String address = StringUtils.hasText(locker.address()) ? " — " + locker.address() : "";
        boolean droneAvailable = selected.droneAvailable();
        afterCommit(() -> {
            notifyStaffQuietly(technicianId, "Mang kiện tới trạm " + stationName,
                    "Sự cố " + code + ": mang kiện tới trạm " + stationName + address + " (~" + distance
                            + ")" + boxHint + ", rồi xác nhận bàn giao tại trạm.",
                    "DRONE_PARCEL_RECOVERY_STATION", incidentId);
            if (!droneAvailable) {
                notifyAdminsQuietly("Trạm nhận kiện đang hết drone",
                        "Sự cố " + code + ": kiện được điều phối về trạm " + stationName
                                + " nhưng trạm chưa có drone sẵn sàng — cần đưa drone về trạm để giao lại.",
                        "DRONE_INCIDENT_STATION_NO_DRONE", incidentId);
            }
        });
    }

    @Transactional
    public DroneParcelIncidentResponse assignRecovery(
            Long incidentId, Long adminUserId, String roles, AssignDroneRecoveryRequest request) {
        requireAdmin(roles);
        DroneParcelIncident incident = locked(incidentId);
        requireState(incident.getRecoveryStatus(),
                Set.of("OPEN", "AWAITING_ASSIGNMENT", DroneIncidentStates.RECOVERY_OFFERED, "ASSIGNED"),
                "RECOVERY_NOT_ASSIGNABLE");
        boolean isLockerTech = false;
        boolean isDroneTech = false;
        try {
            var user = userClient.getUser(request.technicianId()).data();
            if (user != null && "ACTIVE".equalsIgnoreCase(user.status()) && user.roles() != null) {
                isLockerTech = user.roles().contains("LOCKER_TECHNICIAN");
                isDroneTech = user.roles().contains("DRONE_TECHNICIAN");
            }
        } catch (RuntimeException error) {
            throw new BusinessException("TECHNICIAN_DIRECTORY_UNAVAILABLE",
                    "Không thể kiểm tra thông tin KTV được chọn", HttpStatus.SERVICE_UNAVAILABLE);
        }
        if (!isLockerTech && !isDroneTech) {
            throw new BusinessException("RECOVERY_TECHNICIAN_INVALID",
                    "Người dùng được chọn không phải là KTV tủ hoặc KTV drone đang hoạt động");
        }
        if (isDroneTech && dronePickupService.busy(request.technicianId())) {
            throw new BusinessException("DRONE_TECHNICIAN_BUSY",
                    "KTV drone này đang có đơn hàng hoặc chuyến bay đang vận hành, không thể nhận nhiệm vụ tìm hàng");
        }
        Long previousAssignee = incident.getRecoveryAssignedToUserId();
        incident.setRecoveryAssignedToUserId(request.technicianId());
        incident.setRecoveryLockerId(request.responsibilityLockerId());
        incident.setRecoveryStatus("ASSIGNED");
        incidentRepository.save(incident);
        DroneRecoveryOffer existingOffer = offerRepository == null ? null
                : offerRepository.findByIncidentIdAndTechnicianId(incident.getId(), request.technicianId()).orElse(null);
        TechnicianPresenceDto assignedPresence = resolveTechPresence(request.technicianId(), existingOffer);
        if (assignedPresence != null) {
            recordTrackPoint(incident.getId(), request.technicianId(), "ASSIGNED", "ASSIGN",
                    assignedPresence.latitude(), assignedPresence.longitude(), assignedPresence.accuracyM());
        }
        // F1-G30 — admin chọn người trên bản đồ ⇒ lời mời còn treo của các KTV khác rút lại.
        List<Long> withdrawn = withdrawOffers(incident.getId(), request.technicianId());
        timeline(incident, "RECOVERY_ASSIGNED", null, "ASSIGNED", adminUserId, request.note(),
                json(Map.of("previousAssigneeId", previousAssignee == null ? "" : previousAssignee,
                        "technicianId", request.technicianId())));
        Long technicianId = request.technicianId();
        String code = incident.getIncidentCode();
        Long assignedId = incident.getId();
        String kindText = kindText(incident);
        afterCommit(() -> {
            notifyStaffQuietly(technicianId, "Nhiệm vụ thu hồi kiện drone",
                    "Bạn được phân công thu hồi kiện cho sự cố " + code + ".",
                    "DRONE_PARCEL_RECOVERY_ASSIGNED", assignedId);
            notifyWithdrawnQuietly(withdrawn, code, kindText, assignedId);
        });
        // Đổi người thu hồi thì khách đã biết có KTV đi tìm — chỉ báo lần đầu có người nhận.
        if (previousAssignee == null) {
            announceTechnicianOnTheWay(incident);
        }
        return toResponse(incident);
    }

    /**
     * F1-G30 — KTV được báo bấm "Nhận việc": người nhận trước thành người thu hồi (đi thẳng tới ACCEPTED — đã nhận
     * việc, bấm "Bắt đầu tìm" khi tới nơi), lời mời của người khác rút lại. Khoá dòng sự cố nên hai người bấm cùng
     * lúc chỉ một người được; người sau nhận lỗi "đã có KTV khác nhận".
     */
    @Transactional
    public DroneParcelIncidentResponse claimRecovery(Long incidentId, Long actorUserId) {
        DroneParcelIncident incident = locked(incidentId);
        DroneRecoveryOffer offer = offerRepository == null ? null
                : offerRepository.findByIncidentIdAndTechnicianId(incidentId, actorUserId).orElse(null);
        if (offer == null) {
            throw new BusinessException("RECOVERY_OFFER_NOT_FOUND",
                    "Bạn không nằm trong danh sách KTV được báo cho sự cố này", HttpStatus.FORBIDDEN);
        }
        if (actorUserId.equals(incident.getRecoveryAssignedToUserId())) {
            return toResponse(incident);
        }
        if (!DroneIncidentStates.RECOVERY_OFFERED.equals(incident.getRecoveryStatus())
                || !DroneRecoveryOffer.OFFERED.equals(offer.getStatus())) {
            throw new BusinessException("RECOVERY_ALREADY_CLAIMED",
                    "Việc thu hồi này đã có KTV khác nhận hoặc admin đã phân công", HttpStatus.CONFLICT);
        }
        if ("DRONE_TECHNICIAN".equals(offer.getTechnicianType()) && dronePickupService.busy(actorUserId)) {
            throw new BusinessException("DRONE_TECHNICIAN_BUSY",
                    "Bạn đang có đơn hàng hoặc chuyến bay đang vận hành, chưa nhận được việc thu hồi");
        }
        offer.setStatus(DroneRecoveryOffer.CLAIMED);
        offer.setRespondedAt(LocalDateTime.now());
        TechnicianPresenceDto claimPresence = resolveTechPresence(actorUserId, offer);
        if (claimPresence != null) {
            offer.setClaimedLatitude(claimPresence.latitude());
            offer.setClaimedLongitude(claimPresence.longitude());
        }
        offerRepository.save(offer);
        List<Long> withdrawn = withdrawOffers(incidentId, actorUserId);
        String previous = incident.getRecoveryStatus();
        incident.setRecoveryAssignedToUserId(actorUserId);
        incident.setRecoveryLockerId(offer.getResponsibilityLockerId());
        incident.setRecoveryStatus("ACCEPTED");
        incidentRepository.save(incident);
        if (claimPresence != null) {
            recordTrackPoint(incident.getId(), actorUserId, "ACCEPTED", "CLAIM",
                    claimPresence.latitude(), claimPresence.longitude(), claimPresence.accuracyM());
        }
        String distance = String.format(Locale.ROOT, "%.1f km", offer.getDistanceM() / 1000.0);
        timeline(incident, "RECOVERY_CLAIMED", previous, "ACCEPTED", actorUserId,
                "KTV nhận việc thu hồi (cách điểm sự cố ~" + distance + ")",
                json(Map.of("technicianId", actorUserId, "distanceM", offer.getDistanceM(),
                        "withdrawnOffers", withdrawn.size())));
        recordRecoveryAudit("RECOVERY_CLAIMED", incident, previous, "ACCEPTED", null, actorUserId, null);
        String code = incident.getIncidentCode();
        String kindText = kindText(incident);
        Long claimedId = incident.getId();
        afterCommit(() -> {
            notifyWithdrawnQuietly(withdrawn, code, kindText, claimedId);
            notifyAdminsQuietly("KTV đã nhận thu hồi",
                    "Sự cố " + code + " (" + kindText + "): một KTV cách ~" + distance + " đã nhận đi thu hồi.",
                    "DRONE_PARCEL_RECOVERY_CLAIMED", claimedId);
        });
        announceTechnicianOnTheWay(incident);
        return toResponse(incident);
    }

    /// Rút mọi lời mời còn treo của sự cố (trừ {@code keepTechnicianId}); trả về các KTV bị rút để báo họ.
    private List<Long> withdrawOffers(Long incidentId, Long keepTechnicianId) {
        if (offerRepository == null) {
            return List.of();
        }
        LocalDateTime now = LocalDateTime.now();
        List<DroneRecoveryOffer> open = offerRepository.findByIncidentIdOrderByDistanceMAscIdAsc(incidentId).stream()
                .filter(offer -> DroneRecoveryOffer.OFFERED.equals(offer.getStatus()))
                .filter(offer -> !offer.getTechnicianId().equals(keepTechnicianId))
                .toList();
        open.forEach(offer -> {
            offer.setStatus(DroneRecoveryOffer.WITHDRAWN);
            offer.setRespondedAt(now);
        });
        offerRepository.saveAll(open);
        return open.stream().map(DroneRecoveryOffer::getTechnicianId).toList();
    }

    private void notifyWithdrawnQuietly(List<Long> technicianIds, String code, String kindText, Long incidentId) {
        for (Long technicianId : technicianIds) {
            notifyStaffQuietly(technicianId, "Việc thu hồi đã có người nhận",
                    "Sự cố " + code + " (" + kindText + ") đã có KTV khác nhận hoặc admin đã phân công. "
                            + "Bạn không cần tới hiện trường.",
                    "DRONE_PARCEL_RECOVERY_OFFER_WITHDRAWN", incidentId);
        }
    }

    /**
     * F1-G30 — báo mọi KTV đang trực trong bán kính {@code drone-recovery-offer-radius-km} (5 km) quanh điểm sự cố,
     * không ai thì mở rộng tới {@code drone-recovery-offer-max-radius-km} (10 km). Danh sách rỗng ⇒ không có ai,
     * chờ admin phân công; {@code null} ⇒ không tra được (locker-service lỗi), người gọi giữ cách giao cũ.
     */
    private List<DroneRecoveryOffer> offerRecovery(DroneParcelIncident incident, Location location) {
        if (offerRepository == null || location.latitude() == null || location.longitude() == null) {
            return null;
        }
        int radius = rules.droneRecoveryOfferRadiusM();
        int maxRadius = rules.droneRecoveryOfferMaxRadiusM();
        List<RecoveryCandidate> candidates;
        try {
            candidates = recoveryCandidates(location, radius);
            if (candidates.isEmpty() && maxRadius > radius) {
                radius = maxRadius;
                candidates = recoveryCandidates(location, radius);
            }
        } catch (RuntimeException ex) {
            log.warn("Recovery candidates of incident {} unavailable: {}", incident.getIncidentCode(), ex.getMessage());
            return null;
        }
        incident.setRecoveryOfferRadiusM(radius);
        incident.setRecoveryOfferedAt(LocalDateTime.now());
        Set<Long> seen = new java.util.HashSet<>();
        List<DroneRecoveryOffer> offers = new java.util.ArrayList<>();
        for (RecoveryCandidate candidate : candidates) {
            if (candidate.technicianId() == null || !seen.add(candidate.technicianId())) {
                continue;
            }
            DroneRecoveryOffer offer = new DroneRecoveryOffer();
            offer.setIncidentId(incident.getId());
            offer.setTechnicianId(candidate.technicianId());
            offer.setTechnicianType("DRONE_TECHNICIAN".equals(candidate.technicianType())
                    ? "DRONE_TECHNICIAN" : "LOCKER_TECHNICIAN");
            offer.setDistanceM(candidate.distanceM() == null ? 0 : candidate.distanceM());
            offer.setRadiusM(radius);
            offer.setResponsibilityLockerId(candidate.responsibilityLockerId());
            offer.setOfferedLatitude(candidate.latitude());
            offer.setOfferedLongitude(candidate.longitude());
            offer.setStatus(DroneRecoveryOffer.OFFERED);
            offers.add(offer);
        }
        return offerRepository.saveAll(offers);
    }

    private List<RecoveryCandidate> recoveryCandidates(Location location, int radiusMeters) {
        var response = lockerDroneClient.recoveryCandidates(location.latitude(), location.longitude(), radiusMeters);
        List<RecoveryCandidate> data = response == null ? null : response.data();
        return data == null ? List.of() : data;
    }

    private void recordOfferTimeline(DroneParcelIncident incident, List<DroneRecoveryOffer> offers) {
        if (offers == null) {
            return;
        }
        String radius = radiusText(incident.getRecoveryOfferRadiusM());
        if (offers.isEmpty()) {
            timeline(incident, "RECOVERY_NO_CANDIDATES", null, incident.getRecoveryStatus(), null,
                    "Không có KTV đang trực trong bán kính " + radius + " quanh điểm sự cố — chờ admin phân công "
                            + "trên bản đồ", null);
            return;
        }
        timeline(incident, "RECOVERY_OFFERED", null, DroneIncidentStates.RECOVERY_OFFERED, null,
                "Đã báo " + offers.size() + " KTV đang trực trong bán kính " + radius
                        + " — ai nhận trước sẽ đi thu hồi",
                json(Map.of("radiusM", incident.getRecoveryOfferRadiusM(),
                        "technicianIds", offers.stream().map(DroneRecoveryOffer::getTechnicianId).toList())));
    }

    private static String radiusText(Integer radiusM) {
        if (radiusM == null) {
            return "—";
        }
        return radiusM % 1000 == 0
                ? (radiusM / 1000) + " km"
                : String.format(Locale.ROOT, "%.1f km", radiusM / 1000.0);
    }

    /// "rơi kiện" / "drone dừng bất thường giữa chuyến" — chèn vào câu thông báo.
    static String kindText(DroneParcelIncident incident) {
        return DroneIncidentStates.KIND_DRONE_STALLED.equals(incident.getIncidentKind())
                ? "drone dừng bất thường giữa chuyến" : "rơi kiện";
    }

    @Transactional
    public DroneParcelIncidentResponse completeRedelivery(Long incidentId, Long adminUserId, String roles) {
        requireAdmin(roles);
        DroneParcelIncident incident = locked(incidentId);
        requireState(incident.getRedeliveryStatus(), Set.of("PREPARING", "IN_PROGRESS"), "REDELIVERY_NOT_IN_PROGRESS");
        // Đơn giao lại hoàn tất thì sự cố tự đóng phần giao lại (onRedeliveryOrderCompleted). Bấm tay chỉ còn để gỡ
        // sự cố cũ (đơn giao lại đã xong trước bản tự đóng) — không cho đóng khi kiện chưa tới tay khách
        // (test 2026-10-29: nút hiện ngay lúc đơn giao lại còn chờ điều phối).
        if (incident.getRedeliveryOrderId() != null) {
            String redeliveryStatus = orderRepository.findById(incident.getRedeliveryOrderId())
                    .map(LockerOrder::getStatus).orElse(null);
            if (!"COMPLETED".equals(redeliveryStatus)) {
                throw new BusinessException("REDELIVERY_ORDER_NOT_COMPLETED",
                        "Đơn giao lại chưa hoàn tất — sự cố tự đóng khi người nhận lấy hàng", HttpStatus.CONFLICT);
            }
        }
        markRedeliveryCompleted(incident, adminUserId, "Admin xác nhận đã giao lại hàng thành công cho khách hàng");
        return toResponse(incident);
    }

    /// Drone không nhận lệnh quay về từ xa (telemetry cũ / DEMO): đội bay đưa drone về trạm rồi admin xác nhận.
    /// Trước đây `MANUAL_INTERVENTION_REQUIRED` là trạng thái cụt — không có đường nào đóng bước này.
    @Transactional
    public DroneParcelIncidentResponse confirmDroneReturned(Long incidentId, Long adminUserId, String note) {
        DroneParcelIncident incident = locked(incidentId);
        String previous = incident.getReturnFlightStatus();
        requireState(previous, Set.of("RETURN_REQUESTED", "COMMAND_ACCEPTED", "RETURNING", "FAILED",
                "MANUAL_INTERVENTION_REQUIRED"), "RETURN_FLIGHT_ALREADY_CLOSED");
        incident.setReturnFlightStatus("COMPLETED");
        if ("MANUAL_INTERVENTION_REQUIRED".equals(incident.getStatus())) {
            incident.setStatus(incident.getRecoveryStatus() != null
                    && Set.of("SUBMITTED", "VERIFIED", "CLOSED").contains(incident.getRecoveryStatus())
                    ? "AWAITING_ADMIN_REVIEW" : "INVESTIGATING");
        }
        incidentRepository.save(incident);
        timeline(incident, "RETURN_FLIGHT_CONFIRMED", previous, "COMPLETED", adminUserId,
                StringUtils.hasText(note) ? note.trim() : "Admin xác nhận drone đã về trạm", null);
        return toResponse(incident);
    }

    /// Đơn giao lại của một sự cố vừa hoàn tất (khách lấy hàng) ⇒ đóng phần giao lại của sự cố. Trước đây
    /// sự cố đứng ở "đang chuẩn bị giao lại" cho tới khi admin bấm tay (test 2026-10-29). Không phải đơn giao
    /// lại ⇒ không làm gì. Gọi sau commit của đơn (afterCommit) nên cần giao dịch mới.
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public void onRedeliveryOrderCompleted(Long redeliveryOrderId) {
        incidentRepository.findFirstByRedeliveryOrderId(redeliveryOrderId).ifPresent(found -> {
            DroneParcelIncident incident = locked(found.getId());
            if (!Set.of("PREPARING", "IN_PROGRESS").contains(incident.getRedeliveryStatus())) {
                return;
            }
            markRedeliveryCompleted(incident, null,
                    "Khách đã nhận hàng của đơn giao lại #" + redeliveryOrderId);
        });
    }

    private void markRedeliveryCompleted(DroneParcelIncident incident, Long actorUserId, String note) {
        String previous = incident.getRedeliveryStatus();
        incident.setRedeliveryStatus("COMPLETED");
        incident.setParcelStatus("REDELIVERED");
        incidentRepository.save(incident);
        timeline(incident, "REDELIVERY_COMPLETED", previous, "COMPLETED", actorUserId, note, null);
        resolveIfSettled(incident, actorUserId);
    }

    /// Sự cố đã chọn phương án (khách đồng ý) và không còn phần giao lại / chi trả nào dở ⇒ RESOLVED.
    /// Gom một chỗ để mọi nhánh (giao lại xong, chi trả xong, thoả thuận riêng không còn việc) đóng được sự
    /// cố — trước đây thiếu nhánh nên sự cố kẹt RESOLUTION_IN_PROGRESS vĩnh viễn.
    private void resolveIfSettled(DroneParcelIncident incident, Long actorUserId) {
        if (!"RESOLUTION_IN_PROGRESS".equals(incident.getStatus())) {
            return;
        }
        boolean redeliveryOpen = Set.of("AWAITING_CUSTOMER_ACCEPTANCE", "ACCEPTED", "PREPARING", "IN_PROGRESS")
                .contains(incident.getRedeliveryStatus());
        boolean compensationOpen = Set.of("AWAITING_CUSTOMER_ACCEPTANCE", "ACCEPTED", "AWAITING_APPROVAL",
                        "PAYMENT_PENDING", "PROCESSING", "PAYMENT_FAILED", "DISPUTED")
                .contains(incident.getCompensationStatus());
        if (redeliveryOpen || compensationOpen) {
            return;
        }
        incident.setStatus("RESOLVED");
        incident.setResolvedAt(LocalDateTime.now());
        if ("PAID".equals(incident.getCompensationStatus()) && !"REDELIVERED".equals(incident.getParcelStatus())) {
            incident.setParcelStatus("COMPENSATED");
        }
        incidentRepository.save(incident);
        timeline(incident, "INCIDENT_RESOLVED", "RESOLUTION_IN_PROGRESS", "RESOLVED", actorUserId,
                "Đã hoàn tất phương án xử lý", null);
        announceResolved(incident);
    }

    /// F1-G31 — phiếu khép lại ⇒ báo người gửi / người nhận như phiếu sự cố tủ (`locker.report.resolved`). Người
    /// gửi thấy cả khoản bồi thường; người nhận chỉ thấy kết quả giao hàng.
    private void announceResolved(DroneParcelIncident incident) {
        LockerOrder order = orderRepository.findById(incident.getOrderId()).orElse(null);
        if (order == null) {
            return;
        }
        String code = incident.getIncidentCode();
        String redeliveryCode = redeliveryOrderCode(incident);
        String paid = "PAID".equals(incident.getCompensationStatus()) ? latestCompensationText(incident) : null;
        String outcome;
        if (redeliveryCode != null && "COMPLETED".equals(incident.getRedeliveryStatus())) {
            outcome = "Đơn giao lại " + redeliveryCode + " đã giao xong";
        } else if (paid != null) {
            outcome = "Đã bồi thường " + paid + " cho đơn " + order.getOrderCode();
        } else {
            outcome = "Lock.R đã hoàn tất xử lý đơn " + order.getOrderCode();
        }
        String senderMessage = outcome
                + (paid != null && redeliveryCode != null ? ", kèm bồi thường " + paid : "")
                + ". Phiếu " + code + " đã khép lại.";
        String receiverMessage = (paid != null && redeliveryCode == null
                ? "Lock.R đã hoàn tất xử lý đơn " + order.getOrderCode()
                : outcome) + ". Phiếu " + code + " đã khép lại.";
        afterCommit(() -> notifyPartiesQuietly(order, "Sự cố " + code + " đã xử lý xong", senderMessage,
                receiverMessage, "DRONE_INCIDENT_RESOLVED", order.getId()));
    }

    /// F1-G31 — KTV nhận việc thu hồi (tự nhận hoặc admin phân công lần đầu) ⇒ khách biết đã có người đi tìm kiện,
    /// như phiếu tủ báo `locker.report.claimed`.
    private void announceTechnicianOnTheWay(DroneParcelIncident incident) {
        LockerOrder order = orderRepository.findById(incident.getOrderId()).orElse(null);
        if (order == null) {
            return;
        }
        String message = "Kỹ thuật viên đã nhận việc và đang tới tìm kiện của đơn " + order.getOrderCode()
                + " (" + incident.getIncidentCode() + ").";
        afterCommit(() -> notifyPartiesQuietly(order, "Kỹ thuật viên đang đi tìm kiện", message, message,
                "DRONE_INCIDENT_TECHNICIAN_ASSIGNED", order.getId()));
    }

    /// F1-G31 — đơn giao lại vừa tạo ⇒ "Đơn của bạn đang được giao lại ORD-…", mở thẳng theo dõi đơn mới.
    private void announceRedeliveryCreated(DroneParcelIncident incident, LockerOrder order, Long redeliveryOrderId) {
        String newCode = orderRepository.findById(redeliveryOrderId).map(LockerOrder::getOrderCode)
                .orElse("#" + redeliveryOrderId);
        String message = "Kiện của đơn " + order.getOrderCode() + " được giao lại miễn phí bằng đơn " + newCode
                + " (sự cố " + incident.getIncidentCode() + "). Theo dõi drone trong ứng dụng.";
        afterCommit(() -> notifyPartiesQuietly(order, "Đơn của bạn đang được giao lại " + newCode, message, message,
                "DRONE_INCIDENT_REDELIVERY_CREATED", redeliveryOrderId));
    }

    /// F1-G31 — tiền bồi thường đã chuyển mà phiếu chưa khép (đơn giao lại còn chạy): báo riêng người gửi.
    private void announceCompensationPaid(DroneParcelIncident incident) {
        LockerOrder order = orderRepository.findById(incident.getOrderId()).orElse(null);
        if (order == null) {
            return;
        }
        String amount = latestCompensationText(incident);
        String message = "Lock.R đã chuyển " + (amount == null ? "tiền bồi thường" : amount)
                + " về tài khoản của bạn cho sự cố " + incident.getIncidentCode() + " (đơn " + order.getOrderCode()
                + ").";
        afterCommit(() -> notifyCustomerQuietly(order.getUserId(),
                amount == null ? "Đã bồi thường" : "Đã bồi thường " + amount, message,
                "DRONE_INCIDENT_COMPENSATION_PAID", order.getId()));
    }

    private String redeliveryOrderCode(DroneParcelIncident incident) {
        return incident.getRedeliveryOrderId() == null ? null
                : orderRepository.findById(incident.getRedeliveryOrderId()).map(LockerOrder::getOrderCode)
                        .orElse("#" + incident.getRedeliveryOrderId());
    }

    private String latestCompensationText(DroneParcelIncident incident) {
        return proposalRepository.findFirstByIncidentIdOrderByProposalVersionDesc(incident.getId())
                .map(DroneIncidentResolutionProposal::getCompensationAmount)
                .filter(amount -> amount.signum() > 0)
                .map(PaymentIncidentCompensationGateway::formatVnd)
                .orElse(null);
    }

    @Transactional
    public DroneParcelIncidentResponse confirmHubHandover(Long incidentId, Long actorUserId, String roles) {
        DroneParcelIncident incident = locked(incidentId);
        if (!UserRoles.isAdmin(roles) && !actorUserId.equals(incident.getRecoveryAssignedToUserId())) {
            throw new BusinessException("RECOVERY_FORBIDDEN", "Only the assigned technician or Admin may confirm handover", HttpStatus.FORBIDDEN);
        }
        requireState(incident.getRecoveryStatus(), Set.of("VERIFIED"), "RECOVERY_NOT_VERIFIED");
        if (!"FOUND".equals(incident.getRecoveryOutcome())) {
            throw new BusinessException("PARCEL_NOT_FOUND", "Only a found parcel can be handed over to Hub");
        }
        incident.setReturnedToHubAt(LocalDateTime.now());
        incident.setReturnedToHubByUserId(actorUserId);
        incident.setRecoveryStatus("CLOSED");
        incident.setParcelStatus("RETURNED_TO_HUB");
        if (incident.getRecoveryBoxId() != null) {
            try {
                lockerClient.occupyBox(incident.getRecoveryBoxId());
            } catch (Exception ex) {
                log.warn("Could not occupy recovery box {} for incident {}: {}",
                        incident.getRecoveryBoxId(), incident.getIncidentCode(), ex.getMessage());
            }
            incident.setRecoveryBoxDepositedAt(LocalDateTime.now());
        }
        incidentRepository.save(incident);
        String boxNote = incident.getRecoveryBoxNumber() != null
                ? "KTV đã cất kiện vào ô #" + incident.getRecoveryBoxNumber()
                        + (incident.getRecoveryStationName() != null
                                ? " tại Kiosk " + incident.getRecoveryStationName()
                                : " tại Kiosk trạm")
                : (incident.getRecoveryStationName() != null
                        ? "KTV đã bàn giao kiện tại Kiosk " + incident.getRecoveryStationName()
                        : "KTV đã bàn giao kiện về Kho lưu trữ");
        timeline(incident, "PARCEL_RETURNED_TO_HUB", "VERIFIED", "CLOSED", actorUserId, boxNote, null);
        recordRecoveryAudit("PARCEL_RETURNED_TO_HUB", incident, "VERIFIED", "CLOSED", boxNote, actorUserId, roles);
        if (rules.droneIncidentRequireStorageReceiptConfirmation()) {
            Long idCopy = incident.getId();
            String codeCopy = incident.getIncidentCode();
            String stationCopy = incident.getRecoveryStationName();
            Integer boxNumCopy = incident.getRecoveryBoxNumber();
            String placeLabel = stationCopy != null
                    ? "Kiosk " + stationCopy + (boxNumCopy != null ? " (ô #" + boxNumCopy + ")" : "")
                    : "Kho lưu trữ" + (boxNumCopy != null ? " (ô #" + boxNumCopy + ")" : "");
            afterCommit(() -> notifyAdminsQuietly(
                    "Kiện rơi đã bàn giao tại " + placeLabel + " — chờ xác nhận giữ hàng",
                    "Sự cố " + codeCopy + ": KTV đã bàn giao kiện tại " + placeLabel
                            + ". Vào Đồ lưu kho hoặc chi tiết sự cố để xác nhận giữ hàng.",
                    "DRONE_INCIDENT_STORAGE_RECEIPT_PENDING", idCopy));
        }
        return toResponse(incident);
    }

    /// KTV thu hồi (hoặc Admin) mở khoá ô tủ được cấp tại trạm để bỏ kiện vào sau khi đã xác minh tìm thấy.
    @Transactional(readOnly = true)
    public Map<String, Object> openRecoveryBox(Long incidentId, Long actorUserId, String roles) {
        DroneParcelIncident incident = locked(incidentId);
        if (!UserRoles.isAdmin(roles) && !Objects.equals(actorUserId, incident.getRecoveryAssignedToUserId())) {
            throw new BusinessException("RECOVERY_FORBIDDEN",
                    "Only the assigned technician or Admin may open the recovery box", HttpStatus.FORBIDDEN);
        }
        if (incident.getRecoveryBoxId() == null) {
            throw new BusinessException("RECOVERY_BOX_NOT_ALLOCATED",
                    "Sự cố chưa được cấp ô tủ tại trạm thu hồi", HttpStatus.CONFLICT);
        }
        var response = lockerClient.unlockBox(
                incident.getRecoveryBoxId(),
                actorUserId,
                "DRONE_RECOVERY_OPEN_BOX",
                "Mở ô #" + (incident.getRecoveryBoxNumber() != null ? incident.getRecoveryBoxNumber() : incident.getRecoveryBoxId())
                        + " bàn giao kiện sự cố " + incident.getIncidentCode());
        return response != null && response.data() != null ? response.data() : Map.of("accepted", true);
    }

    /// Admin / Kho xác nhận đã tiếp nhận kiện / giữ ô tại Đồ lưu kho (mở khoá bước tạo phương án cho khách).
    @Transactional
    public DroneParcelIncidentResponse confirmStorageReceipt(
            Long incidentId, Long adminUserId, String roles, String note) {
        requireAdmin(roles);
        DroneParcelIncident incident = locked(incidentId);
        if (!"RETURNED_TO_HUB".equals(incident.getParcelStatus())) {
            throw new BusinessException("PARCEL_NOT_AT_HUB",
                    "KTV chưa bàn giao kiện về Kiosk trạm hoặc Kho", HttpStatus.CONFLICT);
        }
        if (incident.getRecoveryStorageConfirmedAt() != null) {
            return toResponse(incident);
        }
        LocalDateTime now = LocalDateTime.now();
        incident.setRecoveryStorageConfirmedAt(now);
        incident.setRecoveryStorageConfirmedBy(adminUserId);
        if (incident.getRecoveryBoxId() != null && incident.getRecoveryBoxDepositedAt() == null) {
            try {
                lockerClient.occupyBox(incident.getRecoveryBoxId());
            } catch (Exception ex) {
                log.warn("Could not occupy recovery box {} during storage receipt for {}: {}",
                        incident.getRecoveryBoxId(), incident.getIncidentCode(), ex.getMessage());
            }
            incident.setRecoveryBoxDepositedAt(now);
        }
        incidentRepository.save(incident);
        String boxSummary = incident.getRecoveryBoxNumber() != null
                ? " (giữ tại ô #" + incident.getRecoveryBoxNumber() + ")"
                : " (tại kho)";
        String fullNote = StringUtils.hasText(note)
                ? "Admin/Kho xác nhận đã nhận kiện" + boxSummary + ": " + note.trim()
                : "Admin/Kho xác nhận đã nhận kiện" + boxSummary;
        timeline(incident, "STORAGE_RECEIPT_CONFIRMED", null, null, adminUserId, fullNote, null);
        recordRecoveryAudit("STORAGE_RECEIPT_CONFIRMED", incident, null, null, fullNote, adminUserId, roles);
        return toResponse(incident);
    }

    /// Chuyển kiện của sự cố sang quy trình lưu kho / trao trả trực tiếp tại quầy (/admin/storage).
    @Transactional
    public DroneParcelIncidentResponse transferToStorage(
            Long incidentId, Long adminUserId, String roles, String note) {
        requireAdmin(roles);
        DroneParcelIncident incident = locked(incidentId);
        if (!"RETURNED_TO_HUB".equals(incident.getParcelStatus())) {
            throw new BusinessException("PARCEL_NOT_AT_HUB",
                    "Chỉ chuyển về kho trao trả khi kiện đã bàn giao về Kiosk trạm hoặc Kho", HttpStatus.CONFLICT);
        }
        if (incident.getRedeliveryOrderId() != null) {
            throw new BusinessException("REDELIVERY_ALREADY_CREATED",
                    "Sự cố đã có đơn giao lại — không thể chuyển về kho trao trả", HttpStatus.CONFLICT);
        }
        LockerOrder order = orderRepository.findById(incident.getOrderId())
                .orElseThrow(() -> new BusinessException("ORDER_NOT_FOUND", "Order not found"));
        String reason = StringUtils.hasText(note)
                ? note.trim()
                : "Chuyển kiện sự cố " + incident.getIncidentCode() + " về kho để trao trả trực tiếp cho khách";
        moveIncidentParcelIntoCounterStorage(incident, order, adminUserId, reason);
        if (incident.getRecoveryStorageConfirmedAt() == null) {
            incident.setRecoveryStorageConfirmedAt(LocalDateTime.now());
            incident.setRecoveryStorageConfirmedBy(adminUserId);
        }
        incidentRepository.save(incident);
        timeline(incident, "PARCEL_TRANSFERRED_TO_STORAGE", "RETURNED_TO_HUB", "TRANSFERRED_TO_STORAGE",
                adminUserId, reason, null);
        recordRecoveryAudit("PARCEL_TRANSFERRED_TO_STORAGE", incident, "RETURNED_TO_HUB", "TRANSFERRED_TO_STORAGE",
                reason, adminUserId, roles);
        return toResponse(incident);
    }

    /// Giải phóng các ô tủ ở trạm đã quá hạn giữ hàng (`station-hold-hours`) bằng cách chuyển về kho trao trả.
    @Transactional
    public Map<String, Object> releaseExpiredRecoveryHolds() {
        List<DroneParcelIncident> expired = incidentRepository
                .findByRecoveryBoxIdIsNotNullAndRecoveryStationHoldUntilBefore(LocalDateTime.now());
        int transferred = 0;
        for (DroneParcelIncident incident : expired) {
            if (incident.getRedeliveryOrderId() != null || !"RETURNED_TO_HUB".equals(incident.getParcelStatus())) {
                continue;
            }
            LockerOrder order = orderRepository.findById(incident.getOrderId()).orElse(null);
            if (order == null) {
                continue;
            }
            String note = "Quá hạn giữ kiện tại trạm (" + rules.droneIncidentStationHoldHours()
                    + " giờ) — tự động lập phiếu chuyển về kho trao trả";
            moveIncidentParcelIntoCounterStorage(incident, order, null, note);
            incidentRepository.save(incident);
            timeline(incident, "RECOVERY_HOLD_EXPIRED_TO_STORAGE", "RETURNED_TO_HUB", "TRANSFERRED_TO_STORAGE",
                    null, note, null);
            transferred++;
        }
        return Map.of("transferredToStorage", transferred);
    }

    @Transactional
    public DroneParcelIncidentResponse updateReturnFlight(
            String incidentCode, ReturnFlightUpdateRequest request) {
        DroneParcelIncident incident = incidentRepository.findByIncidentCode(incidentCode)
                .orElseThrow(() -> new BusinessException("DRONE_INCIDENT_NOT_FOUND", "Incident not found"));
        String next = request.status().trim().toUpperCase(Locale.ROOT);
        if (!DroneIncidentStates.RETURN_FLIGHT.contains(next)) {
            throw new BusinessException("RETURN_FLIGHT_STATUS_INVALID", "Unknown return-flight status");
        }
        String previous = incident.getReturnFlightStatus();
        Set<String> allowed = switch (previous) {
            case "RETURN_REQUESTED" -> Set.of("COMMAND_ACCEPTED", "FAILED", "MANUAL_INTERVENTION_REQUIRED");
            case "COMMAND_ACCEPTED" -> Set.of("RETURNING", "FAILED", "MANUAL_INTERVENTION_REQUIRED");
            case "RETURNING" -> Set.of("COMPLETED", "FAILED", "MANUAL_INTERVENTION_REQUIRED");
            // Không điều khiển được từ xa: đội bay đưa drone về rồi xác nhận tay.
            case "MANUAL_INTERVENTION_REQUIRED", "FAILED" -> Set.of("COMPLETED");
            default -> Set.of();
        };
        requireState(next, allowed, "RETURN_FLIGHT_TRANSITION_INVALID");
        incident.setReturnFlightStatus(next);
        // Chuyến bay về chỉ chặn sự cố khi còn ở bước điều tra ban đầu. Sự cố đã sang thu hồi / phương án / xử lý
        // thì giữ nguyên — bước quay về có cột riêng (returnFlightStatus), ghi đè làm mất trạng thái thật.
        if (("FAILED".equals(next) || "MANUAL_INTERVENTION_REQUIRED".equals(next))
                && Set.of("REPORTED", "INVESTIGATING").contains(incident.getStatus())) {
            incident.setStatus("MANUAL_INTERVENTION_REQUIRED");
        }
        incidentRepository.save(incident);
        timeline(incident, "RETURN_FLIGHT_UPDATED", previous, next, null, request.detail(), null);
        return toResponse(incident);
    }

    @Transactional
    public DroneParcelIncidentResponse propose(
            Long incidentId, Long adminUserId, DroneIncidentProposalRequest request) {
        DroneParcelIncident incident = locked(incidentId);
        requireState(incident.getRecoveryStatus(), Set.of("VERIFIED", "CLOSED"), "RECOVERY_NOT_VERIFIED");
        // Phương án đang chờ khách, đã được nhận hoặc sự cố đã xong ⇒ không gửi thêm phiên bản (trước đây chỉ web ẩn
        // form; gọi thẳng API vẫn mở lại sự cố đã RESOLVED và chi bồi thường lần hai).
        if (Set.of("AWAITING_CUSTOMER_RESPONSE", "RESOLUTION_IN_PROGRESS", "RESOLVED", "CLOSED")
                .contains(incident.getStatus())) {
            throw new BusinessException("INCIDENT_NOT_PROPOSABLE",
                    "Sự cố đang chờ khách phản hồi hoặc đã có phương án được chấp nhận", HttpStatus.CONFLICT);
        }
        String type = request.resolutionType().trim().toUpperCase(Locale.ROOT);
        if (!RESOLUTION_TYPES.contains(type)) {
            throw new BusinessException("RESOLUTION_TYPE_INVALID", "Unsupported resolution type");
        }
        LockerOrder order = orderRepository.findById(incident.getOrderId())
                .orElseThrow(() -> new NotFoundException("LockerOrder", incident.getOrderId()));
        boolean policyEnabled = order.getIncidentCompensationEnabled() != null
                ? order.getIncidentCompensationEnabled()
                : rules.incidentPolicy().enabled();
        if (!policyEnabled) {
            throw new BusinessException("INCIDENT_POLICY_DISABLED", "Incident compensation policy is disabled");
        }
        BigDecimal suggested = suggestedCompensation(order);
        BigDecimal amount = request.compensationAmount() == null ? BigDecimal.ZERO : request.compensationAmount();
        boolean override = amount.compareTo(suggested) > 0;
        if (override && !StringUtils.hasText(request.overrideReason())) {
            throw new BusinessException("COMPENSATION_OVERRIDE_REASON_REQUIRED", "Override reason is required");
        }
        boolean redelivery = Boolean.TRUE.equals(request.redeliveryOffered());
        boolean freeRedeliveryAllowed = order.getIncidentFreeRedelivery() != null
                ? order.getIncidentFreeRedelivery()
                : rules.incidentPolicy().freeRedelivery();
        if (redelivery && !freeRedeliveryAllowed) {
            throw new BusinessException("FREE_REDELIVERY_DISABLED", "Free redelivery is disabled by the order policy");
        }
        if (redelivery && !"RETURNED_TO_HUB".equals(incident.getParcelStatus())) {
            throw new BusinessException("PARCEL_NOT_AT_HUB",
                    "Redelivery can only be proposed after the parcel is confirmed at Hub");
        }
        if (redelivery && notRedeliverable(incident)) {
            throw new BusinessException("PARCEL_NOT_REDELIVERABLE",
                    "Kiện hư nặng không giao lại được — chọn bồi thường hoặc thoả thuận riêng", HttpStatus.CONFLICT);
        }
        if ("RETURNED_TO_HUB".equals(incident.getParcelStatus())
                && rules.droneIncidentRequireStorageReceiptConfirmation()
                && incident.getRecoveryStorageConfirmedAt() == null) {
            throw new BusinessException("STORAGE_RECEIPT_NOT_CONFIRMED",
                    "Cần Admin/Kho xác nhận đã nhận kiện / giữ ô tại Đồ lưu kho trước khi gửi phương án cho khách.",
                    HttpStatus.CONFLICT);
        }
        if ("FREE_REDELIVERY".equals(type) && (!redelivery || amount.signum() != 0)
                || "REDELIVERY_PARTIAL_COMPENSATION".equals(type) && (!redelivery || amount.signum() <= 0)
                || "COMPENSATION_ONLY".equals(type) && (redelivery || amount.signum() <= 0)) {
            throw new BusinessException("RESOLUTION_CONTENT_INVALID",
                    "Resolution type does not match redelivery and compensation values");
        }
        // Thỏa thuận riêng: khách phải đọc được thoả thuận là gì trước khi bấm Đồng ý (test 2026-10-29 khách
        // chỉ thấy "Nhân viên liên hệ xử lý riêng").
        // Web admin bản trước gửi nội dung thoả thuận qua ô "Lý do điều chỉnh / Ghi chú thỏa thuận"
        // (`overrideReason`) ⇒ dùng ô đó khi không có `resolutionNote`.
        String resolutionNote = StringUtils.hasText(request.resolutionNote())
                ? request.resolutionNote()
                : "MANUAL_RESOLUTION".equals(type) ? request.overrideReason() : null;
        if ("MANUAL_RESOLUTION".equals(type) && !StringUtils.hasText(resolutionNote)) {
            throw new BusinessException("RESOLUTION_NOTE_REQUIRED",
                    "Thỏa thuận riêng cần ghi rõ nội dung thoả thuận gửi khách");
        }
        DroneIncidentResolutionProposal previous = proposalRepository
                .findFirstByIncidentIdOrderByProposalVersionDesc(incidentId).orElse(null);
        if (previous != null && "ACCEPTED".equals(previous.getStatus())) {
            throw new BusinessException("INCIDENT_NOT_PROPOSABLE",
                    "Khách đã đồng ý phương án lần " + previous.getProposalVersion(), HttpStatus.CONFLICT);
        }
        if (previous != null && Set.of("AWAITING_CUSTOMER_ACCEPTANCE", "DISPUTED").contains(previous.getStatus())) {
            // Phương án bị khách yêu cầu xem xét được thay bằng bản mới — khách chỉ phản hồi bản mới nhất.
            previous.setStatus("SUPERSEDED");
            proposalRepository.save(previous);
        }
        int version = previous == null ? 1 : previous.getProposalVersion() + 1;
        DroneIncidentResolutionProposal proposal = new DroneIncidentResolutionProposal();
        proposal.setIncidentId(incidentId);
        proposal.setProposalVersion(version);
        proposal.setResolutionType(type);
        proposal.setRedeliveryOffered(redelivery);
        proposal.setCompensationAmount(amount);
        proposal.setRefundShippingFee(Boolean.TRUE.equals(request.refundShippingFee()));
        proposal.setPolicyVersion(StringUtils.hasText(order.getIncidentPolicyVersion())
                ? order.getIncidentPolicyVersion() : "LEGACY");
        proposal.setOverrideReason(trim(request.overrideReason()));
        proposal.setResolutionNote(trim(resolutionNote));
        proposal.setProposedByUserId(adminUserId);
        proposal.setStatus("AWAITING_CUSTOMER_ACCEPTANCE");
        proposalRepository.save(proposal);
        incident.setStatus("AWAITING_CUSTOMER_RESPONSE");
        incident.setRedeliveryStatus(redelivery ? "AWAITING_CUSTOMER_ACCEPTANCE" : "NOT_REQUIRED");
        incident.setCompensationStatus(amount.signum() > 0 ? "AWAITING_CUSTOMER_ACCEPTANCE" : "NOT_REQUIRED");
        incidentRepository.save(incident);
        timeline(incident, "RESOLUTION_PROPOSED", null, incident.getStatus(), adminUserId,
                "Gửi phương án lần " + version, json(Map.of("suggestedCompensation", suggested)));
        afterCommit(() -> notifyResolutionQuietly(order, incident));
        mailProposal(order, incident, proposal);
        return toResponse(incident);
    }

    @Transactional
    public DroneParcelIncidentResponse customerRespond(
            Long incidentId, Long customerUserId, DroneIncidentCustomerResponseRequest request) {
        DroneParcelIncident incident = locked(incidentId);
        LockerOrder order = orderRepository.findById(incident.getOrderId())
                .orElseThrow(() -> new NotFoundException("LockerOrder", incident.getOrderId()));
        // Chỉ người gửi (chủ đơn) quyết định phương án: tiền bồi thường chuyển về tài khoản người gửi. Người nhận vẫn
        // xem được sự cố nhưng không đồng ý / yêu cầu xem xét thay.
        if (!customerUserId.equals(order.getUserId())) {
            throw new BusinessException("INCIDENT_CUSTOMER_FORBIDDEN",
                    isCustomerOrReceiver(order, customerUserId)
                            ? "Chỉ người gửi đơn được phản hồi phương án xử lý"
                            : "This incident does not belong to you",
                    HttpStatus.FORBIDDEN);
        }
        DroneIncidentResolutionProposal proposal = proposalRepository
                .findFirstByIncidentIdOrderByProposalVersionDesc(incidentId)
                .orElseThrow(() -> new BusinessException("RESOLUTION_PROPOSAL_NOT_FOUND", "No proposal is awaiting response"));
        requireState(proposal.getStatus(), Set.of("AWAITING_CUSTOMER_ACCEPTANCE"), "PROPOSAL_ALREADY_RESPONDED");
        String decision = request.decision().trim().toUpperCase(Locale.ROOT);
        boolean disputeAllowed = order.getIncidentDisputeAllowed() != null
                ? order.getIncidentDisputeAllowed()
                : rules.incidentPolicy().disputeAllowed();
        if ("REQUEST_REVIEW".equals(decision)) {
            if (!disputeAllowed) {
                throw new BusinessException("INCIDENT_DISPUTE_DISABLED", "Request review is disabled by policy");
            }
            proposal.setStatus("DISPUTED");
            incident.setStatus("DISPUTED");
            // Chỉ khoản bồi thường mới bị "tranh chấp"; phương án không có tiền thì giữ NOT_REQUIRED.
            if (proposal.getCompensationAmount() != null && proposal.getCompensationAmount().signum() > 0) {
                incident.setCompensationStatus("DISPUTED");
            }
        } else if ("ACCEPT".equals(decision)) {
            proposal.setStatus("ACCEPTED");
            incident.setStatus("RESOLUTION_IN_PROGRESS");
            if (proposal.isRedeliveryOffered()) {
                incident.setRedeliveryStatus("ACCEPTED");
                requestRedelivery(incident, order, proposal, customerUserId);
            } else {
                closeOrderWithoutRedelivery(incident, order, customerUserId);
            }
            if (proposal.getCompensationAmount() != null && proposal.getCompensationAmount().signum() > 0) {
                boolean approvalRequired = order.getIncidentApprovalRequired() != null
                        ? order.getIncidentApprovalRequired()
                        : rules.incidentPolicy().approvalRequired();
                if (approvalRequired) {
                    incident.setCompensationStatus("AWAITING_APPROVAL");
                } else {
                    requestCompensation(incident, order, proposal, customerUserId);
                }
            }
        } else {
            throw new BusinessException("CUSTOMER_DECISION_INVALID", "Decision must be ACCEPT or REQUEST_REVIEW");
        }
        proposal.setCustomerResponseNote(trim(request.note()));
        proposal.setRespondedAt(LocalDateTime.now());
        proposalRepository.save(proposal);
        incidentRepository.save(incident);
        timeline(incident, "CUSTOMER_" + decision, null, incident.getStatus(), customerUserId, request.note(), null);
        if ("ACCEPT".equals(decision)) {
            // Thoả thuận riêng không giao lại, không bồi thường qua hệ thống ⇒ không còn bước nào, đóng luôn.
            resolveIfSettled(incident, customerUserId);
            mailResolutionAccepted(order, incident, proposal);
        }
        boolean accepted = "ACCEPT".equals(decision);
        String code = incident.getIncidentCode();
        Long respondedId = incident.getId();
        afterCommit(() -> notifyAdminsQuietly(
                accepted ? "Khách đồng ý phương án sự cố" : "Khách yêu cầu xem xét lại phương án",
                "Đơn " + order.getOrderCode() + " (" + code + "): "
                        + (accepted ? "khách đã đồng ý phương án." : "khách yêu cầu xem xét lại, cần gửi phương án mới."),
                accepted ? "DRONE_INCIDENT_CUSTOMER_ACCEPTED" : "DRONE_INCIDENT_CUSTOMER_DISPUTED", respondedId));
        return toResponses(List.of(incident), true).get(0);
    }

    @Transactional
    public DroneParcelIncidentResponse approveCompensation(Long incidentId, Long adminUserId, String roles) {
        requireAdmin(roles);
        DroneParcelIncident incident = locked(incidentId);
        DroneIncidentResolutionProposal proposal = proposalRepository
                .findFirstByIncidentIdOrderByProposalVersionDesc(incidentId)
                .orElseThrow(() -> new BusinessException("RESOLUTION_PROPOSAL_NOT_FOUND", "No proposal exists"));
        requireState(proposal.getStatus(), Set.of("ACCEPTED"), "COMPENSATION_NOT_ACCEPTED");
        if (proposal.getCompensationAmount() == null || proposal.getCompensationAmount().signum() <= 0) {
            throw new BusinessException("COMPENSATION_NOT_REQUIRED", "The accepted proposal has no compensation");
        }
        requireState(incident.getCompensationStatus(),
                Set.of("AWAITING_APPROVAL", "PAYMENT_PENDING", "PAYMENT_FAILED"),
                "COMPENSATION_NOT_APPROVABLE");
        LockerOrder order = orderRepository.findById(incident.getOrderId())
                .orElseThrow(() -> new NotFoundException("LockerOrder", incident.getOrderId()));
        requestCompensation(incident, order, proposal, adminUserId);
        incidentRepository.save(incident);
        return toResponse(incident);
    }

    @Transactional
    public DroneParcelIncidentResponse updateCompensation(
            String incidentCode, IncidentCompensationUpdateRequest request) {
        DroneParcelIncident incident = incidentRepository.findByIncidentCode(incidentCode)
                .orElseThrow(() -> new BusinessException("DRONE_INCIDENT_NOT_FOUND", "Incident not found"));
        String next = request.status().trim().toUpperCase(Locale.ROOT);
        if (!Set.of("PAID", "PAYMENT_FAILED").contains(next)) {
            throw new BusinessException("COMPENSATION_CALLBACK_INVALID", "Status must be PAID or PAYMENT_FAILED");
        }
        requireState(incident.getCompensationStatus(), Set.of("PROCESSING"),
                "COMPENSATION_CALLBACK_OUT_OF_ORDER");
        String previous = incident.getCompensationStatus();
        incident.setCompensationStatus(next);
        if (StringUtils.hasText(request.reference())) {
            incident.setCompensationReference(request.reference().trim());
        }
        incidentRepository.save(incident);
        timeline(incident, "COMPENSATION_" + next, previous, next, null, request.detail(),
                json(Map.of("reference", request.reference() == null ? "" : request.reference())));
        if ("PAID".equals(next)) {
            resolveIfSettled(incident, null);
            if (!"RESOLVED".equals(incident.getStatus())) {
                announceCompensationPaid(incident);
            }
        }
        return toResponse(incident);
    }

    /// Danh sách: nạp đơn một lần và nhớ KTV / phiếu kiểm tra đã hỏi, để mỗi sự cố không gọi lại
    /// user-service và locker-service (nhiều sự cố cùng một KTV thu hồi).
    private List<DroneParcelIncidentResponse> toResponses(List<DroneParcelIncident> incidents) {
        return toResponses(incidents, false);
    }

    /// [customerView]: bản cho khách — bỏ danh sách KTV được báo đi thu hồi (F1-G30), mã PIN ô cất kiện ở
    /// trạm và hành trình GPS của KTV (chỉ KTV / admin cần; lộ PIN thì người khác mở ô lấy kiện được).
    private List<DroneParcelIncidentResponse> toResponses(List<DroneParcelIncident> incidents, boolean customerView) {
        Map<Long, LockerOrder> orders = new HashMap<>();
        orderRepository.findAllById(incidents.stream()
                        .flatMap(incident -> java.util.stream.Stream.of(
                                incident.getOrderId(), incident.getRedeliveryOrderId()))
                        .filter(Objects::nonNull).distinct().toList())
                .forEach(order -> orders.put(order.getId(), order));
        Lookups lookups = new Lookups(orders, new HashMap<>(), new HashMap<>(), new HashMap<>(), customerView);
        return incidents.stream().map(incident -> toResponse(incident, lookups)).toList();
    }

    private record Lookups(Map<Long, LockerOrder> orders,
                           Map<Long, Optional<com.huynqb.laundrylocker.common.dto.UserSummary>> users,
                           Map<Long, String> inspections,
                           Map<Long, Optional<Boolean>> stationDrones,
                           boolean customerView) {
    }

    /// Đơn giao lại của sự cố (mã + trạng thái) để khách thấy "đơn của bạn đang được giao lại ORD-…".
    private LockerOrder redeliveryOrderOf(DroneParcelIncident incident, Lookups lookups) {
        Long id = incident.getRedeliveryOrderId();
        if (id == null) {
            return null;
        }
        if (lookups != null && lookups.orders().containsKey(id)) {
            return lookups.orders().get(id);
        }
        return orderRepository.findById(id).orElse(null);
    }

    private DroneParcelIncidentResponse toResponse(DroneParcelIncident incident) {
        return toResponse(incident, null);
    }

    private DroneParcelIncidentResponse toResponse(DroneParcelIncident incident, Lookups lookups) {
        LockerOrder order = lookups != null && lookups.orders().containsKey(incident.getOrderId())
                ? lookups.orders().get(incident.getOrderId())
                : orderRepository.findById(incident.getOrderId()).orElse(null);
        String inspectionStatus = lookups == null || incident.getInspectionReportId() == null
                ? synchronizedInspectionStatus(incident)
                : lookups.inspections().computeIfAbsent(incident.getInspectionReportId(),
                        ignored -> synchronizedInspectionStatus(incident));
        List<DroneIncidentEvidenceResponse> evidence = evidenceRepository
                .findByIncidentIdOrderByCreatedAtAsc(incident.getId()).stream()
                .map(value -> new DroneIncidentEvidenceResponse(
                        value.getId(), value.getStage(), value.getSecureUrl(), value.getSecureUrl(), value.getCaption(),
                        value.getLatitude(), value.getLongitude(), value.getGpsAccuracyM(),
                        value.getCapturedAt(), value.getUploadedByUserId(), value.getCreatedAt()))
                .toList();
        List<DroneIncidentTimelineResponse> timeline = timelineRepository
                .findByIncidentIdOrderByCreatedAtAsc(incident.getId()).stream()
                .map(value -> new DroneIncidentTimelineResponse(
                        value.getId(), value.getEventType(), value.getFromStatus(), value.getToStatus(),
                        value.getActorUserId(), value.getNote(), value.getMetadataJson(), value.getCreatedAt()))
                .toList();
        List<DroneIncidentProposalResponse> proposals = proposalRepository
                .findByIncidentIdOrderByProposalVersionAsc(incident.getId()).stream()
                .map(value -> new DroneIncidentProposalResponse(
                        value.getId(), value.getProposalVersion(), value.getResolutionType(),
                        value.isRedeliveryOffered(), value.getCompensationAmount(), value.isRefundShippingFee(),
                        value.getPolicyVersion(), value.getOverrideReason(), value.getProposedByUserId(),
                        value.getStatus(), value.getCustomerResponseNote(), value.getRespondedAt(), value.getCreatedAt(),
                        value.getResolutionNote()))
                .toList();
        String recoveryTechName = null;
        String recoveryTechPhone = null;
        String recoveryTechRole = null;
        if (incident.getRecoveryAssignedToUserId() != null) {
            try {
                Long techId = incident.getRecoveryAssignedToUserId();
                com.huynqb.laundrylocker.common.dto.UserSummary tech = lookups == null
                        ? userClient.getUser(techId).data()
                        : lookups.users().computeIfAbsent(techId, id -> {
                            try {
                                return Optional.ofNullable(userClient.getUser(id).data());
                            } catch (RuntimeException ex) {
                                return Optional.empty();
                            }
                        }).orElse(null);
                if (tech != null) {
                    recoveryTechName = tech.fullName();
                    recoveryTechPhone = tech.phoneNumber();
                    if (tech.roles() != null && tech.roles().contains("DRONE_TECHNICIAN")) {
                        recoveryTechRole = "DRONE_TECHNICIAN";
                    } else {
                        recoveryTechRole = "LOCKER_TECHNICIAN";
                    }
                }
            } catch (Exception ignored) {
            }
        }
        boolean policyEnabled = order != null && order.getIncidentCompensationEnabled() != null
                ? order.getIncidentCompensationEnabled()
                : rules.incidentPolicy().enabled();
        BigDecimal rate = order != null && order.getIncidentCompensationRate() != null
                ? order.getIncidentCompensationRate()
                : rules.incidentPolicy().compensationRate();
        BigDecimal cap = order != null && order.getIncidentCompensationCap() != null
                ? order.getIncidentCompensationCap()
                : rules.incidentPolicy().compensationCap();
        boolean freeRedelivery = order != null && order.getIncidentFreeRedelivery() != null
                ? order.getIncidentFreeRedelivery()
                : rules.incidentPolicy().freeRedelivery();
        boolean refundShippingFee = order != null && order.getIncidentRefundShippingFee() != null
                ? order.getIncidentRefundShippingFee()
                : rules.incidentPolicy().refundShippingFee();
        int recoverySlaHours = order != null && order.getIncidentRecoverySlaHours() != null
                ? order.getIncidentRecoverySlaHours()
                : rules.incidentPolicy().recoverySlaHours();
        boolean approvalRequired = order != null && order.getIncidentApprovalRequired() != null
                ? order.getIncidentApprovalRequired()
                : rules.incidentPolicy().approvalRequired();
        boolean disputeAllowed = order != null && order.getIncidentDisputeAllowed() != null
                ? order.getIncidentDisputeAllowed()
                : rules.incidentPolicy().disputeAllowed();
        BigDecimal suggested = policyEnabled ? suggestedCompensation(order, rate, cap) : null;
        BigDecimal declaredValue = order != null && order.getParcelDeclaredValue() != null
                ? order.getParcelDeclaredValue()
                : (order != null ? order.getTotalPrice() : null);
        boolean customerView = lookups != null && lookups.customerView();
        LockerOrder redeliveryOrder = redeliveryOrderOf(incident, lookups);
        return new DroneParcelIncidentResponse(
                incident.getId(), incident.getIncidentCode(), incident.getOrderId(),
                order == null ? null : order.getOrderCode(), incident.getMissionId(), incident.getDroneUnitId(),
                incident.getDroneCode(), order == null ? null : order.getUserId(), incident.getReportedByUserId(),
                incident.getReason(), incident.getStatus(), incident.getParcelStatus(), incident.getRecoveryStatus(),
                inspectionStatus, incident.getRedeliveryStatus(), incident.getCompensationStatus(),
                incident.getReturnFlightStatus(), incident.getDropLatitude(), incident.getDropLongitude(),
                incident.getGpsAccuracyM(), incident.getGpsSource(), incident.getTelemetryObservedAt(),
                incident.isTelemetryStale(), incident.getTelemetryJson(), incident.getCameraStatus(),
                incident.getCameraSnapshotUrl(), incident.getInspectionReportId(),
                incident.getRecoveryAssignedToUserId(), incident.getRecoveryLockerId(),
                incident.getRecoveryOutcome(), incident.getParcelCondition(), incident.getRecoveryNote(),
                incident.getRecoveredLatitude(), incident.getRecoveredLongitude(), incident.getRecoveredGpsAccuracyM(),
                incident.getReturnedToHubAt(), incident.getRedeliveryOrderId(), incident.getCompensationReference(),
                incident.getCreatedAt(), incident.getUpdatedAt(), evidence, timeline, proposals,
                suggested,
                disputeAllowed,
                order == null ? null : order.getStatus(),
                order == null ? null : order.getDeliveryStage(),
                rate,
                declaredValue,
                recoveryTechName,
                recoveryTechPhone,
                recoveryTechRole,
                cap,
                freeRedelivery,
                refundShippingFee,
                recoverySlaHours,
                approvalRequired,
                policyEnabled,
                incident.getRecoveryStationName(),
                incident.getRecoveryStationAddress(),
                incident.getRecoveryStationLatitude(),
                incident.getRecoveryStationLongitude(),
                incident.getRecoveryStationDistanceM(),
                resolveStationDroneAvailable(incident, lookups),
                incident.getRecoveryStationDispatchedAt(),
                incident.getIncidentKind(),
                incident.getStallReason(),
                incident.getStalledSince(),
                incident.isAutoDetected(),
                incident.getRecoveryOfferRadiusM(),
                incident.getRecoveryOfferedAt(),
                offerResponses(incident, lookups),
                customerView ? List.of() : trackPointResponses(incident),
                incident.getRecoveryBoxId(),
                incident.getRecoveryBoxNumber(),
                customerView ? null : incident.getRecoveryBoxPin(),
                incident.getRecoveryBoxDepositedAt(),
                incident.getRecoveryStorageConfirmedAt(),
                incident.getRecoveryStationHoldUntil(),
                redeliveryOrder == null ? null : redeliveryOrder.getOrderCode(),
                redeliveryOrder == null ? null : redeliveryOrder.getStatus(),
                redeliveryOrder == null ? null : redeliveryOrder.getDeliveryStage(),
                incident.getResolvedAt());
    }

    /// Lưu lại toạ độ GPS liên tục khi KTV di chuyển trong ca thu hồi (ASSIGNED / ACCEPTED / SEARCHING).
    @Transactional
    public void recordPresenceTrack(Long userId, Double latitude, Double longitude, Double accuracyM) {
        if (trackPointRepository == null || userId == null || !isValidCoordinate(latitude, longitude)) {
            return;
        }
        List<DroneParcelIncident> active = incidentRepository.findByRecoveryAssignedToUserIdAndRecoveryStatusIn(
                userId, Set.of("ASSIGNED", "ACCEPTED", "SEARCHING"));
        for (DroneParcelIncident incident : active) {
            recordTrackPoint(incident.getId(), userId, incident.getRecoveryStatus(), "PRESENCE",
                    latitude, longitude, accuracyM);
        }
    }

    private List<DroneRecoveryTrackPointResponse> trackPointResponses(DroneParcelIncident incident) {
        if (trackPointRepository == null || incident.getId() == null) {
            return List.of();
        }
        return trackPointRepository.findByIncidentIdOrderByRecordedAtAscIdAsc(incident.getId()).stream()
                .map(tp -> new DroneRecoveryTrackPointResponse(
                        tp.getId(), tp.getTechnicianId(), tp.getRecoveryStatus(), tp.getSource(),
                        tp.getLatitude(), tp.getLongitude(), tp.getAccuracyM(), tp.getRecordedAt()))
                .toList();
    }

    private TechnicianPresenceDto resolveTechPresence(Long technicianId, DroneRecoveryOffer offerFallback) {
        if (technicianId != null) {
            try {
                var resp = lockerDroneClient.getTechnicianPresence(technicianId);
                TechnicianPresenceDto dto = resp == null ? null : resp.data();
                if (dto != null && isValidCoordinate(dto.latitude(), dto.longitude())) {
                    return dto;
                }
            } catch (RuntimeException ignored) {
                // Service presence tạm không trả được — thử dùng toạ độ lúc offer bên dưới.
            }
        }
        if (offerFallback != null
                && isValidCoordinate(offerFallback.getOfferedLatitude(), offerFallback.getOfferedLongitude())) {
            return new TechnicianPresenceDto(
                    technicianId,
                    offerFallback.getTechnicianType(),
                    true,
                    offerFallback.getOfferedLatitude(),
                    offerFallback.getOfferedLongitude(),
                    null);
        }
        return null;
    }

    private void recordTrackPoint(
            Long incidentId, Long technicianId, String recoveryStatus, String source,
            Double latitude, Double longitude, Double accuracyM) {
        if (trackPointRepository == null || incidentId == null || technicianId == null
                || !isValidCoordinate(latitude, longitude)) {
            return;
        }
        if ("PRESENCE".equals(source)) {
            if (trackPointRepository.countByIncidentId(incidentId) >= 500) {
                return;
            }
            DroneRecoveryTrackPoint last = trackPointRepository
                    .findFirstByIncidentIdOrderByRecordedAtDescIdDesc(incidentId)
                    .orElse(null);
            if (last != null) {
                double movedMeters = distanceMeters(last.getLatitude(), last.getLongitude(), latitude, longitude);
                boolean recent = last.getRecordedAt() != null
                        && last.getRecordedAt().isAfter(LocalDateTime.now().minusSeconds(15));
                if (movedMeters < 5.0 && recent) {
                    return;
                }
            }
        }
        DroneRecoveryTrackPoint point = new DroneRecoveryTrackPoint();
        point.setIncidentId(incidentId);
        point.setTechnicianId(technicianId);
        point.setRecoveryStatus(recoveryStatus == null ? "OPEN" : recoveryStatus);
        point.setSource(source);
        point.setLatitude(latitude);
        point.setLongitude(longitude);
        point.setAccuracyM(accuracyM);
        trackPointRepository.save(point);
    }

    private static boolean isValidCoordinate(Double lat, Double lng) {
        return lat != null && lng != null
                && Double.isFinite(lat) && Double.isFinite(lng)
                && lat >= -90.0 && lat <= 90.0
                && lng >= -180.0 && lng <= 180.0
                && !(Math.abs(lat) < 1e-6 && Math.abs(lng) < 1e-6);
    }

    private static double distanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double earthR = 6_371_000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * earthR * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    /// F1-G30 — KTV được báo đi thu hồi, gần nhất trước (bản đồ admin tô người được báo, app KTV thấy lời mời của mình).
    private List<DroneRecoveryOfferResponse> offerResponses(DroneParcelIncident incident, Lookups lookups) {
        if (offerRepository == null || incident.getRecoveryOfferedAt() == null
                || (lookups != null && lookups.customerView())) {
            return List.of();
        }
        return offerRepository.findByIncidentIdOrderByDistanceMAscIdAsc(incident.getId()).stream()
                .map(offer -> {
                    com.huynqb.laundrylocker.common.dto.UserSummary user = lookupUser(offer.getTechnicianId(), lookups);
                    return new DroneRecoveryOfferResponse(
                            offer.getTechnicianId(), offer.getTechnicianType(),
                            user == null ? null : user.fullName(), user == null ? null : user.imageUrl(),
                            offer.getDistanceM(), offer.getRadiusM(),
                            offer.getStatus(), offer.getOfferedAt(), offer.getRespondedAt(),
                            offer.getOfferedLatitude(), offer.getOfferedLongitude(),
                            offer.getClaimedLatitude(), offer.getClaimedLongitude());
                })
                .toList();
    }

    private com.huynqb.laundrylocker.common.dto.UserSummary lookupUser(Long userId, Lookups lookups) {
        if (userId == null) {
            return null;
        }
        java.util.function.Function<Long, Optional<com.huynqb.laundrylocker.common.dto.UserSummary>> load = id -> {
            try {
                var response = userClient.getUser(id);
                return Optional.ofNullable(response == null ? null : response.data());
            } catch (RuntimeException ex) {
                return Optional.empty();
            }
        };
        return (lookups == null ? load.apply(userId) : lookups.users().computeIfAbsent(userId, load)).orElse(null);
    }

    private Boolean resolveStationDroneAvailable(DroneParcelIncident incident, Lookups lookups) {
        Boolean snapshot = incident.getRecoveryStationDroneAvailable();
        Long stationId = incident.getRecoveryLockerId();
        if (stationId == null || stationSelector == null
                || incident.getRedeliveryOrderId() != null
                || "TRANSFERRED_TO_STORAGE".equals(incident.getParcelStatus())
                || Set.of("RESOLVED", "CLOSED").contains(incident.getStatus())) {
            return snapshot;
        }
        Optional<Boolean> live = lookups == null
                ? stationSelector.liveDroneAvailable(stationId)
                : lookups.stationDrones().computeIfAbsent(stationId, stationSelector::liveDroneAvailable);
        return live.orElse(snapshot);
    }

    private static boolean notRedeliverable(DroneParcelIncident incident) {
        return incident.getParcelCondition() != null
                && NOT_REDELIVERABLE_CONDITIONS.contains(incident.getParcelCondition());
    }

    private void requestCompensation(DroneParcelIncident incident, LockerOrder order,
                                     DroneIncidentResolutionProposal proposal, Long actorUserId) {
        incident.setCompensationStatus("PAYMENT_PENDING");
        IncidentCompensationGateway.Submission result = compensationGateway.submit(
                incident.getId(), order.getId(), order.getUserId(), proposal.getCompensationAmount(),
                proposal.isRefundShippingFee(),
                "drone-incident-compensation-" + incident.getId() + "-v" + proposal.getProposalVersion());
        if (result.accepted()) {
            incident.setCompensationStatus("PROCESSING");
            incident.setCompensationReference(result.reference());
        }
        timeline(incident,
                result.integrationAvailable() ? "COMPENSATION_SUBMITTED" : "COMPENSATION_INTEGRATION_UNAVAILABLE",
                "PAYMENT_PENDING", incident.getCompensationStatus(), actorUserId, result.detail(),
                json(Map.of("integrationAvailable", result.integrationAvailable(), "accepted", result.accepted())));
    }

    private void requestRedelivery(DroneParcelIncident incident, LockerOrder order,
                                   DroneIncidentResolutionProposal proposal, Long actorUserId) {
        IncidentRedeliveryGateway.Submission result = redeliveryGateway.createAttempt(
                incident.getId(), order.getId(), order.getUserId(),
                "drone-incident-redelivery-" + incident.getId() + "-v" + proposal.getProposalVersion());
        if (result.accepted()) {
            incident.setRedeliveryStatus("PREPARING");
            incident.setRedeliveryOrderId(result.deliveryOrderId());
            if (result.deliveryOrderId() != null) {
                announceRedeliveryCreated(incident, order, result.deliveryOrderId());
            }
        }
        timeline(incident,
                result.integrationAvailable() ? "REDELIVERY_REQUESTED" : "REDELIVERY_INTEGRATION_UNAVAILABLE",
                "ACCEPTED", incident.getRedeliveryStatus(), actorUserId, result.detail(),
                json(Map.of("integrationAvailable", result.integrationAvailable(), "accepted", result.accepted())));
    }

    private String synchronizedInspectionStatus(DroneParcelIncident incident) {
        if (incident.getInspectionReportId() == null) {
            return incident.getInspectionStatus();
        }
        try {
            IncidentInspectionStatus report = lockerDroneClient
                    .getIncidentInspectionReport(incident.getInspectionReportId()).data();
            if (report == null || report.status() == null) {
                return incident.getInspectionStatus();
            }
            return switch (report.status().toUpperCase(Locale.ROOT)) {
                case "OPEN" -> report.assignedToUserId() == null ? "AWAITING_ASSIGNMENT" : "ASSIGNED";
                case "IN_PROGRESS" -> "INSPECTING";
                case "RESOLVED" -> "RESOLVED";
                default -> incident.getInspectionStatus();
            };
        } catch (RuntimeException ignored) {
            return incident.getInspectionStatus();
        }
    }

    private void saveEvidence(
            Long incidentId, String stage, VerifiedMedia media, String caption,
            Double latitude, Double longitude, Double accuracy, Instant capturedAt, Long actorUserId) {
        if (evidenceRepository.existsByPublicId(media.publicId())) {
            throw new BusinessException("INCIDENT_EVIDENCE_DUPLICATE", "Evidence image is already attached", HttpStatus.CONFLICT);
        }
        DroneIncidentEvidence evidence = new DroneIncidentEvidence();
        evidence.setIncidentId(incidentId);
        evidence.setStage(stage);
        evidence.setPublicId(media.publicId());
        evidence.setSecureUrl(media.secureUrl());
        evidence.setCaption(trim(caption));
        evidence.setLatitude(latitude);
        evidence.setLongitude(longitude);
        evidence.setGpsAccuracyM(accuracy);
        evidence.setCapturedAt(capturedAt);
        evidence.setUploadedByUserId(actorUserId);
        evidenceRepository.save(evidence);
    }

    private void timeline(
            DroneParcelIncident incident, String event, String from, String to,
            Long actorUserId, String note, String metadataJson) {
        DroneIncidentTimeline item = new DroneIncidentTimeline();
        item.setIncidentId(incident.getId());
        item.setEventType(event);
        item.setFromStatus(from);
        item.setToStatus(to);
        item.setActorUserId(actorUserId);
        item.setNote(trim(note));
        item.setMetadataJson(metadataJson);
        timelineRepository.save(item);
    }

    /// Khách chọn phương án không giao lại: nếu kiện đã thu hồi / đang giữ trong ô ở trạm thì chuyển sang
    /// luồng Đồ lưu kho (`EXPIRED`) để KTV lấy về quầy và trao trả trực tiếp cho khách; nếu chưa tìm thấy
    /// kiện thì huỷ đơn và nhả ô nhận như cũ.
    private void closeOrderWithoutRedelivery(DroneParcelIncident incident, LockerOrder order, Long actorUserId) {
        if (Set.of("CANCELED", "COMPLETED", "EXPIRED").contains(order.getStatus())) {
            return;
        }
        if (orderService != null
                && ("RETURNED_TO_HUB".equals(incident.getParcelStatus()) || incident.getRecoveryBoxId() != null)) {
            Long destinationReservedBox = order.getReservedBoxId();
            if (destinationReservedBox != null && !Objects.equals(destinationReservedBox, incident.getRecoveryBoxId())) {
                order.setReservedBoxId(null);
                Long closedOrderId = order.getId();
                afterCommit(() -> {
                    try {
                        lockerClient.releaseBox(destinationReservedBox);
                    } catch (RuntimeException ex) {
                        log.warn("Could not release destination reserved box {} of order {}: {}",
                                destinationReservedBox, closedOrderId, ex.getMessage());
                    }
                });
            }
            moveIncidentParcelIntoCounterStorage(
                    incident,
                    order,
                    actorUserId,
                    "Khách chọn không giao lại (" + incident.getIncidentCode() + ") — chuyển về kho để trao trả");
            incidentRepository.save(incident);
            return;
        }
        String previous = order.getStatus();
        order.setStatus("CANCELED");
        order.setStaffNote("Đóng đơn do sự cố rơi kiện (" + incident.getIncidentCode()
                + "); khách chọn phương án không giao lại");
        Long boxId = order.getReservedBoxId();
        orderRepository.save(order);
        if (boxId != null) {
            // Sau commit: giao dịch hỏng thì đơn chưa đóng, ô không được nhả cho đơn khác.
            Long closedOrderId = order.getId();
            afterCommit(() -> {
                try {
                    lockerClient.releaseBox(boxId);
                } catch (RuntimeException ex) {
                    log.warn("Could not release box {} of order {} after drop incident: {}", boxId, closedOrderId,
                            ex.getMessage());
                }
            });
        }
        addOrderHistory(order.getId(), previous, "CANCELED", actorUserId,
                "Đóng đơn do sự cố rơi kiện " + incident.getIncidentCode() + " — không giao lại, đã nhả ô nhận");
    }

    private void moveIncidentParcelIntoCounterStorage(
            DroneParcelIncident incident, LockerOrder order, Long actorUserId, String reason) {
        if (orderService == null) {
            throw new BusinessException("ORDER_SERVICE_UNAVAILABLE", "OrderService unavailable");
        }
        Long recoveryLockerId = incident.getRecoveryLockerId();
        Long recoveryBoxId = incident.getRecoveryBoxId();
        orderService.transferIncidentParcelToStorage(order, recoveryLockerId, recoveryBoxId, actorUserId, reason);
        // Quyền kiểm soát ô tủ (nếu có) và mã mở ô KTV đã chuyển sang LockerOrder.storageRetrievalBoxId / pinCode.
        incident.setRecoveryBoxId(null);
        incident.setRecoveryBoxPin(null);
        incident.setParcelStatus("TRANSFERRED_TO_STORAGE");
    }

    private void allocateRecoveryBox(DroneParcelIncident incident, LockerInfo locker, Long adminUserId) {
        if (locker == null || locker.id() == null || lockerCellClient == null) {
            return;
        }
        if (incident.getRecoveryBoxId() != null && Objects.equals(incident.getRecoveryLockerId(), locker.id())) {
            if (incident.getRecoveryStationHoldUntil() == null) {
                incident.setRecoveryStationHoldUntil(
                        LocalDateTime.now().plusHours(rules.droneIncidentStationHoldHours()));
            }
            return;
        }
        if (incident.getRecoveryBoxId() != null && !Objects.equals(incident.getRecoveryLockerId(), locker.id())) {
            try {
                lockerClient.releaseBox(incident.getRecoveryBoxId());
            } catch (Exception ex) {
                log.warn("Could not release old recovery box {} for {}: {}",
                        incident.getRecoveryBoxId(), incident.getIncidentCode(), ex.getMessage());
            }
        }
        CellDto cell = findAvailableCustodyCell(locker.id());
        if (cell == null || cell.id() == null) {
            incident.setRecoveryBoxId(null);
            incident.setRecoveryBoxNumber(null);
            incident.setRecoveryBoxPin(null);
            incident.setRecoveryBoxDepositedAt(null);
            incident.setRecoveryStationHoldUntil(null);
            timeline(incident, "RECOVERY_BOX_UNAVAILABLE", null, null, adminUserId,
                    "Trạm " + incident.getRecoveryStationName()
                            + " hiện không còn ô tủ thường trống — KTV bàn giao trực tiếp với nhân viên trạm",
                    null);
            return;
        }
        try {
            lockerClient.reserveBox(cell.id(), "STORAGE");
            String pin = generateCustodyPin();
            incident.setRecoveryBoxId(cell.id());
            incident.setRecoveryBoxNumber(cell.boxNumber());
            incident.setRecoveryBoxPin(pin);
            incident.setRecoveryBoxDepositedAt(null);
            incident.setRecoveryStationHoldUntil(
                    LocalDateTime.now().plusHours(rules.droneIncidentStationHoldHours()));
        } catch (Exception ex) {
            log.warn("Could not reserve recovery box {} at locker {} for {}: {}",
                    cell.id(), locker.id(), incident.getIncidentCode(), ex.getMessage());
            incident.setRecoveryBoxId(null);
            incident.setRecoveryBoxNumber(null);
            incident.setRecoveryBoxPin(null);
            incident.setRecoveryBoxDepositedAt(null);
            incident.setRecoveryStationHoldUntil(null);
            timeline(incident, "RECOVERY_BOX_UNAVAILABLE", null, null, adminUserId,
                    "Không thể giữ ô tủ tại trạm " + incident.getRecoveryStationName()
                            + " — KTV bàn giao trực tiếp với nhân viên trạm",
                    null);
        }
    }

    private CellDto findAvailableCustodyCell(Long lockerId) {
        for (String cellType : List.of("STANDARD", "XL")) {
            try {
                var resp = lockerCellClient.findAvailable(lockerId, null, cellType);
                if (resp != null && resp.data() != null && resp.data().id() != null
                        && !"DRONE".equalsIgnoreCase(resp.data().cellType())) {
                    return resp.data();
                }
            } catch (Exception ignored) {
                // Thử loại ô kế tiếp
            }
        }
        return null;
    }

    private String generateCustodyPin() {
        for (int attempt = 0; attempt < 15; attempt++) {
            String candidate = String.format(Locale.ROOT, "%06d", 100000 + CUSTODY_PIN_RANDOM.nextInt(900000));
            boolean takenByOrder = orderRepository.findByPinCode(candidate).isPresent();
            boolean takenByIncident = incidentRepository.findFirstByRecoveryBoxPinAndRecoveryBoxIdIsNotNull(candidate)
                    .isPresent();
            if (!takenByOrder && !takenByIncident) {
                return candidate;
            }
        }
        return String.format(Locale.ROOT, "%06d", 100000 + CUSTODY_PIN_RANDOM.nextInt(900000));
    }

    private void addOrderHistory(Long orderId, String from, String to, Long actor, String note) {
        OrderStatusHistory history = new OrderStatusHistory();
        history.setOrderId(orderId);
        history.setOldStatus(from);
        history.setNewStatus(to);
        history.setChangedByUserId(actor);
        history.setNote(note);
        orderHistoryRepository.save(history);
    }

    private Location incidentLocation(
            ReportDroppedParcelRequest request,
            DroneTelemetryFrame telemetry,
            boolean telemetryLive,
            LockerOrder order,
            DroneMission mission) {
        if (telemetryLive && telemetry != null && telemetry.hasPosition()) {
            return new Location(telemetry.lat(), telemetry.lng(), null, "TELEMETRY");
        }
        if (request.latitude() != null && request.longitude() != null) {
            validateCoordinate(request.latitude(), request.longitude());
            return new Location(request.latitude(), request.longitude(), request.gpsAccuracyM(), "MANUAL_DEVICE");
        }
        double[] route = calculateRouteCoordinates(order, mission);
        if (route != null) {
            return new Location(route[0], route[1], request.gpsAccuracyM(), "FLIGHT_PATH");
        }
        return new Location(FPT_HCM_LATITUDE, FPT_HCM_LONGITUDE, null, "FALLBACK_DEFAULT");
    }

    private double[] calculateRouteCoordinates(LockerOrder order, DroneMission mission) {
        try {
            Long sourceId = mission != null && mission.getSourceLockerId() != null
                    ? mission.getSourceLockerId() : order.getSourceLockerId();
            Long destId = order.getDestinationLockerId() != null
                    ? order.getDestinationLockerId() : order.getLockerId();
            if (sourceId == null || destId == null) {
                return null;
            }
            if (lockerLookupClient == null) {
                return null;
            }
            var response = lockerLookupClient.getLockers(List.of(sourceId, destId));
            List<LockerInfo> lockers = response == null ? null : response.data();
            if (lockers == null || lockers.isEmpty()) {
                return null;
            }
            LockerInfo sourceLocker = null;
            LockerInfo destLocker = null;
            for (LockerInfo locker : lockers) {
                if (Objects.equals(locker.id(), sourceId)) {
                    sourceLocker = locker;
                }
                if (Objects.equals(locker.id(), destId)) {
                    destLocker = locker;
                }
            }
            if (sourceLocker == null || destLocker == null) {
                return null;
            }
            Double srcLat = sourceLocker.latitude();
            Double srcLng = sourceLocker.longitude();
            Double dstLat = destLocker.latitude();
            Double dstLng = destLocker.longitude();
            if (srcLat == null || srcLng == null || dstLat == null || dstLng == null) {
                return null;
            }
            String stage = mission != null ? mission.getStatus() : order.getDeliveryStage();
            double progress = 0.5;
            if ("LAUNCHING".equalsIgnoreCase(stage)) progress = 0.05;
            else if ("DEPARTED".equalsIgnoreCase(stage)) progress = 0.2;
            else if ("EN_ROUTE".equalsIgnoreCase(stage)) progress = 0.525;
            else if ("APPROACHING".equalsIgnoreCase(stage)) progress = 0.85;
            else if ("ARRIVED".equalsIgnoreCase(stage)) progress = 0.95;

            double lat = srcLat + (dstLat - srcLat) * progress;
            double lng = srcLng + (dstLng - srcLng) * progress;
            return new double[] { lat, lng };
        } catch (Exception ex) {
            return null;
        }
    }

    /// Đủ pin theo quy tắc `drone-return-min-battery-percent`; thấp hơn thì để autopilot tự hạ cánh an toàn.
    private boolean canRequestReturn(DroneTelemetryFrame telemetry, boolean telemetryLive) {
        return telemetryLive && telemetry != null && telemetry.autopilotConnected()
                && telemetry.airborne() && telemetry.batteryPercent() != null
                && telemetry.batteryPercent() >= rules.droneReturnMinBatteryPercent();
    }

    private static void validateCoordinate(Double latitude, Double longitude) {
        if ((latitude == null) != (longitude == null)
                || latitude != null && (latitude < -90 || latitude > 90 || longitude < -180 || longitude > 180)) {
            throw new BusinessException("INCIDENT_GPS_INVALID", "Latitude and longitude are invalid");
        }
    }

    private void assertReporter(Long actorUserId, String roles, DroneMission mission) {
        boolean droneTechnician = UserRoles.parse(roles).contains("DRONE_TECHNICIAN");
        if (!UserRoles.isAdmin(roles)
                && (!droneTechnician || !actorUserId.equals(mission.getAssignedByUserId()))) {
            throw new BusinessException(
                    "DRONE_INCIDENT_REPORT_FORBIDDEN",
                    "Only the assigned drone technician or Admin may report this incident",
                    HttpStatus.FORBIDDEN);
        }
    }

    private static void requireAdmin(String roles) {
        if (!UserRoles.isAdmin(roles)) {
            throw new BusinessException("ADMIN_REQUIRED", "Admin role is required", HttpStatus.FORBIDDEN);
        }
    }

    private static void requireDroneTechnician(String roles) {
        if (!UserRoles.parse(roles).contains("DRONE_TECHNICIAN")) {
            throw new BusinessException(
                    "DRONE_TECHNICIAN_REQUIRED", "Chỉ KTV drone dùng được chức năng này", HttpStatus.FORBIDDEN);
        }
    }

    private void notifyIncidentCreatedQuietly(DroneParcelIncident incident, LockerOrder order,
            IncidentTicketBundle tickets, List<DroneRecoveryOffer> offers) {
        boolean stalled = DroneIncidentStates.KIND_DRONE_STALLED.equals(incident.getIncidentKind());
        notifyCustomerQuietly(order.getUserId(), "Sự cố giao hàng bằng drone",
                stalled
                        ? "Drone giao đơn " + order.getOrderCode() + " dừng bất thường giữa chuyến. Lock.R đang cử kỹ "
                                + "thuật viên tới kiểm tra và thu hồi kiện."
                        : "Kiện hàng của đơn " + order.getOrderCode() + " được báo rơi. Hệ thống đang điều phối thu hồi.",
                "DRONE_PARCEL_DROP_REPORTED", order.getId());
        if (order.getReceiverUserId() != null && !order.getReceiverUserId().equals(order.getUserId())) {
            notifyCustomerQuietly(order.getReceiverUserId(), "Sự cố giao hàng bằng drone",
                    stalled
                            ? "Đơn " + order.getOrderCode() + " đang được xử lý sau khi drone dừng bất thường giữa chuyến."
                            : "Đơn " + order.getOrderCode() + " đang được xử lý sau sự cố rơi kiện.",
                    "DRONE_PARCEL_DROP_REPORTED", order.getId());
        }
        String code = incident.getIncidentCode();
        if (incident.getRecoveryAssignedToUserId() != null) {
            notifyStaffQuietly(incident.getRecoveryAssignedToUserId(), "Nhiệm vụ thu hồi kiện drone",
                    "Bạn được phân công thu hồi kiện cho sự cố " + code + ".",
                    "DRONE_PARCEL_RECOVERY_ASSIGNED", incident.getId());
        }
        for (DroneRecoveryOffer offer : offers) {
            notifyStaffQuietly(offer.getTechnicianId(),
                    stalled ? "Drone dừng bất thường gần bạn" : "Kiện drone rơi gần bạn",
                    "Sự cố " + code + " (" + kindText(incident) + ") cách bạn ~"
                            + String.format(Locale.ROOT, "%.1f km", offer.getDistanceM() / 1000.0)
                            + ". Mở app và bấm \"Nhận việc\" nếu bạn đi được — ai nhận trước sẽ được giao.",
                    "DRONE_PARCEL_RECOVERY_OFFERED", incident.getId());
        }
        String dispatch;
        if (!offers.isEmpty()) {
            dispatch = " — đã báo " + offers.size() + " KTV trong bán kính "
                    + radiusText(incident.getRecoveryOfferRadiusM()) + ", chờ người nhận.";
        } else if (incident.getRecoveryAssignedToUserId() != null) {
            dispatch = ".";
        } else {
            dispatch = " — chưa có KTV thu hồi, cần phân công.";
        }
        notifyAdminsQuietly(stalled ? "Drone dừng bất thường giữa chuyến" : "Sự cố rơi kiện drone",
                stalled
                        ? "Đơn " + order.getOrderCode() + ": " + incident.getReason() + " (" + code + ")" + dispatch
                        : "Đơn " + order.getOrderCode() + " báo rơi kiện (" + code + ")" + dispatch,
                stalled ? "DRONE_STALL_INCIDENT_OPENED" : "DRONE_PARCEL_DROP_REPORTED", incident.getId());
    }
    private void notifyResolutionQuietly(LockerOrder order, DroneParcelIncident incident) {
        notifyCustomerQuietly(order.getUserId(), "Phương án xử lý sự cố drone",
                "Đơn " + order.getOrderCode() + " đã có phương án xử lý cần bạn phản hồi.",
                "DRONE_INCIDENT_RESOLUTION_PROPOSED", order.getId());
        if (order.getReceiverUserId() != null && !order.getReceiverUserId().equals(order.getUserId())) {
            notifyCustomerQuietly(order.getReceiverUserId(), "Phương án xử lý sự cố drone",
                    "Đơn " + order.getOrderCode() + " đã có phương án xử lý.",
                    "DRONE_INCIDENT_RESOLUTION_PROPOSED", order.getId());
        }
    }

    /// Báo rơi kiện: người gửi luôn được báo; người nhận chỉ khi drone đã phóng (đã nhận thư "đang trên đường").
    /// Gửi sau commit: giao dịch hỏng thì không có thư cho một sự cố không tồn tại, và không giữ khoá đơn khi chờ SMTP.
    private void mailDropReported(LockerOrder order, DroneMission mission, DroneParcelIncident incident) {
        if (mailer == null) {
            return;
        }
        boolean launched = mission != null && mission.getLaunchingAt() != null;
        String location = incident.getDropLatitude() == null || incident.getDropLongitude() == null
                ? null
                : String.format(Locale.ROOT, "%.5f, %.5f", incident.getDropLatitude(), incident.getDropLongitude());
        String stage = DroneMissionProgressService.stageLabel(mission == null ? null : mission.getFailedStage());
        String code = incident.getIncidentCode();
        Instant reportedAt = Instant.now();
        if (DroneIncidentStates.KIND_DRONE_STALLED.equals(incident.getIncidentKind())) {
            boolean signalLost = DroneIncidentStates.STALL_SIGNAL_LOST.equals(incident.getStallReason());
            afterCommit(() -> recordMail(order,
                    mailer.droneStalledReported(order, code, reportedAt, location, stage, launched, signalLost),
                    "báo drone dừng bất thường"));
            return;
        }
        afterCommit(() -> recordMail(order,
                mailer.parcelDropReported(order, code, reportedAt, location, stage, launched),
                "báo sự cố rơi kiện"));
    }

    /// Mail 2: admin đã xác minh kết quả thu hồi (tìm thấy / chưa tìm thấy) — kèm thông báo trong app.
    private void announceRecoveryVerified(DroneParcelIncident incident) {
        LockerOrder order = orderRepository.findById(incident.getOrderId()).orElse(null);
        if (order == null) {
            return;
        }
        boolean found = "FOUND".equals(incident.getRecoveryOutcome());
        String parcel = PaymentIncidentCompensationGateway.parcelLabel(incident);
        String parcelState = parcel == null ? null : Character.toUpperCase(parcel.charAt(0)) + parcel.substring(1);
        boolean launched = incident.getMissionId() != null && missionRepository.findById(incident.getMissionId())
                .map(DroneMission::getLaunchingAt).isPresent();
        String code = incident.getIncidentCode();
        String stationName = incident.getRecoveryStationName();
        Instant verifiedAt = Instant.now();
        String title = found ? "Đã tìm thấy kiện hàng" : "Chưa tìm thấy kiện hàng";
        String message = found
                ? "Kiện của đơn " + order.getOrderCode() + " đã được tìm thấy"
                        + (parcel == null ? "" : " (" + parcel + ")")
                        + (stationName == null ? "" : " và được đưa về trạm " + stationName)
                        + ". Lock.R sẽ gửi phương án xử lý."
                : "Kiện của đơn " + order.getOrderCode() + " chưa tìm thấy. Lock.R sẽ gửi phương án xử lý.";
        afterCommit(() -> {
            notifyCustomerQuietly(order.getUserId(), title, message, "DRONE_PARCEL_RECOVERY_VERIFIED", order.getId());
            if (order.getReceiverUserId() != null && !order.getReceiverUserId().equals(order.getUserId())) {
                notifyCustomerQuietly(order.getReceiverUserId(), title, message, "DRONE_PARCEL_RECOVERY_VERIFIED",
                        order.getId());
            }
            if (mailer != null) {
                recordMail(order, mailer.parcelRecoveryVerified(order, code, found, parcelState, stationName, verifiedAt,
                        launched),
                        found ? "báo đã tìm thấy kiện" : "báo chưa tìm thấy kiện");
            }
        });
    }

    private void mailProposal(LockerOrder order, DroneParcelIncident incident,
            DroneIncidentResolutionProposal proposal) {
        if (mailer == null) {
            return;
        }
        String parcel = PaymentIncidentCompensationGateway.parcelLabel(incident);
        BigDecimal amount = proposal.getCompensationAmount();
        String compensation = amount == null || amount.signum() <= 0
                ? null
                : PaymentIncidentCompensationGateway.formatVnd(amount)
                        + (proposal.isRefundShippingFee() ? " (kèm hoàn phí giao)" : "");
        String code = incident.getIncidentCode();
        String resolution = PaymentIncidentCompensationGateway.resolutionLabel(proposal.getResolutionType());
        String parcelState = parcel == null ? null : Character.toUpperCase(parcel.charAt(0)) + parcel.substring(1);
        String note = proposal.getResolutionNote();
        afterCommit(() -> recordMail(order,
                mailer.incidentProposal(order, code, resolution, parcelState, compensation, note),
                "gửi phương án xử lý sự cố"));
    }

    private void mailResolutionAccepted(LockerOrder order, DroneParcelIncident incident,
            DroneIncidentResolutionProposal proposal) {
        if (mailer == null) {
            return;
        }
        String redeliveryCode = incident.getRedeliveryOrderId() == null ? null
                : orderRepository.findById(incident.getRedeliveryOrderId()).map(LockerOrder::getOrderCode).orElse(null);
        boolean launched = incident.getMissionId() != null && missionRepository.findById(incident.getMissionId())
                .map(DroneMission::getLaunchingAt).isPresent();
        String code = incident.getIncidentCode();
        String resolution = PaymentIncidentCompensationGateway.resolutionLabel(proposal.getResolutionType());
        afterCommit(() -> recordMail(order,
                mailer.incidentResolutionAccepted(order, code, resolution, redeliveryCode, launched),
                "xác nhận phương án xử lý sự cố"));
    }

    /// Nhật ký hành trình ghi thư đã tới ai — người gửi và nhân viên cùng xem được. Chạy sau commit nên cần giao
    /// dịch riêng, nếu không bản ghi tham gia vào giao dịch đã đóng và bị bỏ.
    private void recordMail(LockerOrder order, DroneDeliveryMailer.Outcome outcome, String purpose) {
        String reached = outcome == null ? null : outcome.describe(order);
        String note = reached == null
                ? "Chưa gửi được email " + purpose + "."
                : "Đã gửi email " + purpose + " cho " + reached + ".";
        try {
            inNewTransaction(() -> addOrderHistory(
                    order.getId(), order.getDeliveryStage(), order.getDeliveryStage(), null, note));
        } catch (RuntimeException ex) {
            log.warn("Could not record mail note for order {}: {}", order.getId(), ex.getMessage());
        }
    }

    /// Người gửi và (nếu khác) người nhận của đơn, mỗi bên một nội dung; tham chiếu [referenceOrderId] (đơn gốc,
    /// hoặc đơn giao lại khi báo đơn mới).
    private void notifyPartiesQuietly(LockerOrder order, String title, String senderMessage, String receiverMessage,
            String type, Long referenceOrderId) {
        notifyCustomerQuietly(order.getUserId(), title, senderMessage, type, referenceOrderId);
        if (order.getReceiverUserId() != null && !order.getReceiverUserId().equals(order.getUserId())) {
            notifyCustomerQuietly(order.getReceiverUserId(), title, receiverMessage, type, referenceOrderId);
        }
    }

    /// Thông báo cho khách: tham chiếu là ĐƠN (app khách mở màn theo dõi đơn và tải lại theo orderId).
    private void notifyCustomerQuietly(Long userId, String title, String message, String type, Long orderId) {
        notifyQuietly(userId, title, message, type, orderId, "DRONE_ORDER");
    }

    /// Thông báo cho KTV/admin: tham chiếu là SỰ CỐ (mở thẳng chi tiết sự cố).
    private void notifyStaffQuietly(Long userId, String title, String message, String type, Long incidentId) {
        notifyQuietly(userId, title, message, type, incidentId, "DRONE_INCIDENT");
    }

    /// Việc chờ admin (phân công, xác minh kết quả, khách phản hồi): báo trong app cho mọi admin đang hoạt động.
    private void notifyAdminsQuietly(String title, String message, String type, Long incidentId) {
        try {
            var response = userClient.getUsersByRole("ADMIN");
            List<com.huynqb.laundrylocker.common.dto.UserSummary> admins = response == null ? null : response.data();
            if (admins == null) {
                return;
            }
            admins.stream()
                    .filter(admin -> admin.id() != null
                            && (admin.status() == null || "ACTIVE".equalsIgnoreCase(admin.status())))
                    .forEach(admin -> notifyStaffQuietly(admin.id(), title, message, type, incidentId));
        } catch (RuntimeException ex) {
            log.warn("Could not notify admins about incident {}: {}", incidentId, ex.getMessage());
        }
    }

    private void notifyQuietly(Long userId, String title, String message, String type, Long referenceId,
            String referenceType) {
        if (userId == null) {
            return;
        }
        try {
            notificationClient.requestNotification(
                    new NotificationRequest(userId, title, message, type, referenceId, referenceType));
        } catch (RuntimeException ignored) {
            // Incident state is authoritative; notification delivery is best effort.
        }
    }

    /// Thư, thông báo, lệnh sang service khác chỉ chạy khi giao dịch đã commit. Ngoài giao dịch (test) ⇒ chạy ngay.
    private static void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    action.run();
                } catch (RuntimeException ex) {
                    log.warn("After-commit action of a drone incident failed: {}", ex.getMessage());
                }
            }
        });
    }

    private void inNewTransaction(Runnable action) {
        if (transactionManager == null) {
            action.run();
            return;
        }
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        template.executeWithoutResult(status -> action.run());
    }

    private void assertCanView(DroneParcelIncident incident, Long actorUserId, String roles) {
        if (UserRoles.isAdmin(roles)
                || actorUserId.equals(incident.getReportedByUserId())
                || actorUserId.equals(incident.getRecoveryAssignedToUserId())
                || wasOffered(incident, actorUserId)) {
            return;
        }
        LockerOrder order = orderRepository.findById(incident.getOrderId()).orElse(null);
        if (order != null && (actorUserId.equals(order.getUserId()) || actorUserId.equals(order.getReceiverUserId()))) {
            return;
        }
        throw new BusinessException("INCIDENT_FORBIDDEN", "You cannot view this incident", HttpStatus.FORBIDDEN);
    }

    private static void assertRecoveryAssignee(DroneParcelIncident incident, Long actorUserId) {
        if (!actorUserId.equals(incident.getRecoveryAssignedToUserId())) {
            throw new BusinessException("RECOVERY_FORBIDDEN", "This recovery ticket is assigned to another technician", HttpStatus.FORBIDDEN);
        }
    }

    private static void requireState(String actual, Set<String> allowed, String code) {
        if (!allowed.contains(actual)) {
            throw new BusinessException(code, "Invalid state transition from " + actual, HttpStatus.CONFLICT);
        }
    }

    private DroneParcelIncident find(Long id) {
        return incidentRepository.findById(id).orElseThrow(() -> new NotFoundException("DroneParcelIncident", id));
    }

    private DroneParcelIncident locked(Long id) {
        return incidentRepository.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("DroneParcelIncident", id));
    }

    private static void requireIdempotencyKey(String key) {
        if (!StringUtils.hasText(key) || key.trim().length() > 120) {
            throw new BusinessException("IDEMPOTENCY_KEY_INVALID", "A valid Idempotency-Key is required");
        }
    }

    private static String normalizeCameraStatus(String status, VerifiedMedia snapshot) {
        if (snapshot != null) {
            return "SNAPSHOT_CAPTURED";
        }
        if (!StringUtils.hasText(status)) {
            return "UNAVAILABLE";
        }
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        return Set.of("CONNECTING", "LIVE", "RECONNECTING", "OFFLINE", "UNAVAILABLE", "ERROR")
                .contains(normalized) ? normalized : "UNAVAILABLE";
    }

    private BigDecimal suggestedCompensation(LockerOrder order, BigDecimal rate, BigDecimal cap) {
        BigDecimal base = order == null ? null : order.getParcelDeclaredValue();
        if ((base == null || base.signum() <= 0) && order != null && order.getTotalPrice() != null) {
            base = order.getTotalPrice();
        }
        if (base == null) {
            base = BigDecimal.ZERO;
        }
        BigDecimal resolvedRate = rate != null ? rate
                : (order != null && order.getIncidentCompensationRate() != null
                ? order.getIncidentCompensationRate() : rules.incidentPolicy().compensationRate());
        if (resolvedRate == null) {
            resolvedRate = BigDecimal.valueOf(60);
        }
        BigDecimal result = base.multiply(resolvedRate).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        BigDecimal resolvedCap = cap != null ? cap
                : (order != null ? order.getIncidentCompensationCap() : rules.incidentPolicy().compensationCap());
        return resolvedCap != null && resolvedCap.signum() > 0 ? result.min(resolvedCap) : result;
    }

    private BigDecimal suggestedCompensation(LockerOrder order) {
        return suggestedCompensation(order, null, null);
    }

    private String json(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new BusinessException("INCIDENT_METADATA_INVALID", "Could not capture incident metadata");
        }
    }

    private static Instant parseInstant(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value.trim()).toInstant();
        } catch (DateTimeParseException error) {
            throw new BusinessException("EVIDENCE_CAPTURED_AT_INVALID", "capturedAt must be ISO-8601 with timezone");
        }
    }

    private static String trim(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private record Location(Double latitude, Double longitude, Double accuracyM, String source) {
    }
}
