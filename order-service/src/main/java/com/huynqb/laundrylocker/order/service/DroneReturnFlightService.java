package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.audit.ActionLog;
import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.common.dto.NotificationRequest;
import com.huynqb.laundrylocker.common.dto.UserSummary;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.common.exception.NotFoundException;
import com.huynqb.laundrylocker.order.client.LockerDroneClient;
import com.huynqb.laundrylocker.order.client.NotificationClient;
import com.huynqb.laundrylocker.order.client.UserClient;
import com.huynqb.laundrylocker.order.dto.DroneStatusTransitionRequest;
import com.huynqb.laundrylocker.order.dto.DroneTelemetryFrame;
import com.huynqb.laundrylocker.order.dto.DroneUnitDto;
import com.huynqb.laundrylocker.order.dto.StationDroneReturnView;
import com.huynqb.laundrylocker.order.dto.admin.LockerInfo;
import com.huynqb.laundrylocker.order.model.DroneMission;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.model.OrderStatusHistory;
import com.huynqb.laundrylocker.order.repository.DroneMissionRepository;
import com.huynqb.laundrylocker.order.repository.LockerOrderRepository;
import com.huynqb.laundrylocker.order.repository.OrderStatusHistoryRepository;
import com.huynqb.laundrylocker.order.settings.OrderRules;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * F1-G19 — chặng drone bay về trạm nhà sau khi thả hàng.
 *
 * <p>Hàng vào ô tủ nhận ⇒ drone {@code IN_FLIGHT → RETURNING} (chưa nhận việc mới), nhiệm vụ ghi
 * {@code return_status = RETURNING}. Chặng này kết thúc khi:
 * <ul>
 *   <li>KTV đã phóng nhiệm vụ bấm "Drone đã về trạm" và nhập mức pin (pin thấp ⇒ CHARGING, đủ ⇒ IDLE);</li>
 *   <li>KTV tủ phụ trách trạm về (tủ nhà của drone) xác nhận thay trên app KTV tủ (F1-G23);</li>
 *   <li>admin xác nhận thay (KTV hết ca, mất liên lạc);</li>
 *   <li>drone thật gửi telemetry: đã đáp trong bán kính bãi đáp của trạm nhà (đơn STANDARD).</li>
 * </ul>
 * F1-G24 — đơn DEMO cũng phải có người bấm như đơn thật: bộ giả lập chỉ vẽ drone bay về trên bản đồ, không còn tự
 * xác nhận "đã về" (trước đây nhật ký ghi "Hệ thống" làm người xem tưởng KTV đã bấm).
 * Quá {@code drone-return-timeout-minutes} chưa ai xác nhận ⇒ drone {@code RETURNING → FAULT} kèm phiếu sự cố,
 * báo admin + KTV; vẫn xác nhận "đã về" được sau đó (drone giữ FAULT tới khi phiếu được xử lý).
 *
 * <p>Đơn của khách không đổi: kiện đã nằm trong ô, người nhận vẫn lấy hàng như cũ.
 */
@Slf4j
@Service
public class DroneReturnFlightService {

    public static final String RETURNING = "RETURNING";
    public static final String RETURNED = "RETURNED";
    public static final String OVERDUE = "OVERDUE";
    public static final String CLOSED = "CLOSED";
    /// Còn chờ xác nhận drone đã về trạm.
    public static final Set<String> PENDING = Set.of(RETURNING, OVERDUE);

    /// Như {@code PENDING.contains}, nhưng nhận null (nhiệm vụ chưa có chặng bay về) — {@code Set.of} ném NPE.
    public static boolean isPending(String returnStatus) {
        return returnStatus != null && PENDING.contains(returnStatus);
    }

    /// Chặng đích của dòng nhật ký hành trình thuộc chặng bay về (F1-G21).
    public static final String HISTORY_STAGE = "DRONE_RETURN";

    public static final String SOURCE_TECHNICIAN = "TECHNICIAN";
    public static final String SOURCE_ADMIN = "ADMIN";
    public static final String SOURCE_TELEMETRY = "TELEMETRY";
    /// Bộ giả lập DEMO tự xác nhận — chỉ còn ở dữ liệu cũ (trước F1-G24), giữ để hiển thị đúng.
    public static final String SOURCE_SIMULATOR = "SIMULATOR";
    /// F1-G23 — KTV tủ phụ trách trạm về xác nhận (không phải KTV drone đã phóng chuyến).
    public static final String SOURCE_STATION_TECHNICIAN = "STATION_TECHNICIAN";

    /// Bản đồ đơn DEMO: drone "bay về" mất bằng ba nhịp chặng bay (chỉ để vẽ, không tự xác nhận — F1-G24).
    static final int DEMO_RETURN_STAGES = 3;

    private final DroneMissionRepository missionRepository;
    private final LockerOrderRepository orderRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final LockerDroneClient lockerDroneClient;
    private final NotificationClient notificationClient;
    private final AdminReferenceResolver references;
    private final OrderRules rules;
    private final TransactionTemplate transactions;

    @Autowired(required = false)
    private UserClient userClient;

    @Autowired(required = false)
    private ObjectProvider<ActionLog> actionLog;

    /// F1-G26 — pin Pi đọc từ Pixhawk: KTV xác nhận về trạm không phải nhập tay.
    private DroneTelemetryRegistry telemetry;

    @Autowired(required = false)
    void setTelemetry(DroneTelemetryRegistry telemetry) {
        this.telemetry = telemetry;
    }

    public DroneReturnFlightService(
            DroneMissionRepository missionRepository,
            LockerOrderRepository orderRepository,
            OrderStatusHistoryRepository historyRepository,
            LockerDroneClient lockerDroneClient,
            NotificationClient notificationClient,
            AdminReferenceResolver references,
            OrderRules rules,
            TransactionTemplate transactions) {
        this.missionRepository = missionRepository;
        this.orderRepository = orderRepository;
        this.historyRepository = historyRepository;
        this.lockerDroneClient = lockerDroneClient;
        this.notificationClient = notificationClient;
        this.references = references;
        this.rules = rules;
        this.transactions = transactions;
    }

    // ------------------------------------------------------------------ bắt đầu bay về

    /**
     * Hàng vừa vào ô tủ nhận: drone bắt đầu bay về trạm. Gọi trong giao dịch đẩy chặng "hàng vào ô";
     * locker-service lỗi không được chặn việc giao hàng — nhiệm vụ vẫn ghi RETURNING và job đối soát
     * chuyển drone sau.
     */
    public void start(LockerOrder order, DroneMission mission) {
        if (mission == null || mission.getDroneUnitId() == null || mission.getReturnStatus() != null) {
            return;
        }
        DroneUnitDto drone = fetchDroneQuietly(mission.getDroneUnitId());
        Long stationId = drone != null && drone.lockerId() != null ? drone.lockerId() : mission.getSourceLockerId();
        mission.setReturnStatus(RETURNING);
        mission.setReturnStationId(stationId);
        mission.setReturnStartedAt(LocalDateTime.now());
        missionRepository.save(mission);
        try {
            lockerDroneClient.transitionDroneStatus(
                    mission.getDroneUnitId(), new DroneStatusTransitionRequest("IN_FLIGHT", RETURNING, null));
        } catch (RuntimeException ex) {
            log.info("Drone {} not switched to RETURNING for order {} (will retry): {}",
                    mission.getDroneUnitId(), order.getId(), ex.getMessage());
        }
        String station = stationName(stationId);
        addHistory(order, null, "Drone " + droneLabel(mission) + " đã thả hàng, đang bay về trạm " + station);
        OrderActionAudit.recordOrder(actionLog, "DRONE_RETURN_STARTED", order, "IN_FLIGHT", RETURNING,
                "Bay về trạm " + station, null);
        notifyQuietly(mission.getAssignedByUserId(), "Drone đang bay về trạm",
                "Đơn " + order.getOrderCode() + ": drone " + droneLabel(mission) + " đã thả hàng và đang bay về trạm "
                        + station + ". Khi drone đáp, mở đơn và bấm \"Drone đã về trạm\".", order);
        notifyStationTechnicianQuietly(mission, "Drone đang bay về trạm " + station,
                "Drone " + droneLabel(mission) + " (đơn " + order.getOrderCode() + ") đã thả hàng và đang bay về trạm "
                        + station + ". Khi drone đáp, mở tab \"Kiểm tra tủ\" trên app KTV tủ và bấm \"Drone đã về trạm\".",
                order);
    }

    // ------------------------------------------------------------------ xác nhận đã về

    /// KTV đã phóng nhiệm vụ xác nhận drone đã đáp ở trạm, kèm mức pin đo được.
    @Transactional
    public void confirmByTechnician(Long orderId, Long userId, Integer batteryPercent, String note) {
        DroneMission mission = lockedPendingMission(orderId);
        if (!Objects.equals(mission.getAssignedByUserId(), userId)) {
            throw new BusinessException(
                    "DRONE_MISSION_NOT_ASSIGNED_TO_USER",
                    "Chỉ KTV đã phóng chuyến này (hoặc KTV tủ phụ trách trạm về) mới xác nhận được drone đã về trạm",
                    HttpStatus.FORBIDDEN);
        }
        confirm(mission, userId, SOURCE_TECHNICIAN, resolveBattery(mission, batteryPercent), note);
    }

    /// F1-G23 — KTV tủ phụ trách trạm về (tủ nhà của drone) xác nhận drone đã đáp, kèm mức pin: người đứng ở trạm
    /// thấy drone về trước, không cần chờ KTV drone đã phóng chuyến.
    @Transactional
    public void confirmByStationTechnician(Long orderId, Long userId, Integer batteryPercent, String note) {
        DroneMission mission = lockedPendingMission(orderId);
        LockerInfo station = station(mission.getReturnStationId());
        if (userId == null || station == null || !userId.equals(station.assignedTechnicianId())) {
            throw new BusinessException(
                    "DRONE_RETURN_NOT_STATION_TECHNICIAN",
                    "Chỉ KTV tủ phụ trách trạm " + stationName(mission.getReturnStationId())
                            + " mới xác nhận được drone đã về trạm này",
                    HttpStatus.FORBIDDEN);
        }
        confirm(mission, userId, SOURCE_STATION_TECHNICIAN, resolveBattery(mission, batteryPercent), note);
    }

    /// F1-G23 — drone đang bay về (hoặc quá hạn chưa về) các trạm mà KTV tủ {@code userId} phụ trách, mới nhất trước.
    /// Chỉ thông tin drone và trạm — không có dữ liệu khách của đơn.
    @Transactional(readOnly = true)
    public List<StationDroneReturnView> pendingAtStationsOf(Long userId) {
        if (userId == null) {
            return List.of();
        }
        List<DroneMission> pending = missionRepository.findByReturnStatusIn(PENDING);
        Set<Long> stationIds = pending.stream()
                .map(DroneMission::getReturnStationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (stationIds.isEmpty()) {
            return List.of();
        }
        AdminReferenceResolver.Lookup<LockerInfo> stations = references.lockers(stationIds);
        List<DroneMission> mine = pending.stream()
                .filter(mission -> {
                    LockerInfo station = stations.get(mission.getReturnStationId());
                    return station != null && userId.equals(station.assignedTechnicianId());
                })
                .sorted(Comparator.comparing(DroneMission::getReturnStartedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
        if (mine.isEmpty()) {
            return List.of();
        }
        Map<Long, String> orderCodes = new HashMap<>();
        orderRepository.findAllById(mine.stream().map(DroneMission::getOrderId).toList())
                .forEach(order -> orderCodes.put(order.getId(), order.getOrderCode()));
        AdminReferenceResolver.Lookup<UserSummary> launchers =
                references.users(mine.stream().map(DroneMission::getAssignedByUserId).toList());
        int timeout = rules.droneReturnTimeoutMinutes();
        return mine.stream().map(mission -> {
            LockerInfo station = stations.get(mission.getReturnStationId());
            UserSummary launcher = launchers.get(mission.getAssignedByUserId());
            LocalDateTime startedAt = mission.getReturnStartedAt();
            DroneTelemetryRegistry.LiveBattery live = liveBattery(mission).orElse(null);
            return new StationDroneReturnView(
                    mission.getOrderId(),
                    orderCodes.get(mission.getOrderId()),
                    mission.getDroneUnitId(),
                    mission.getDroneCode(),
                    mission.getReturnStationId(),
                    station == null ? null : station.name(),
                    mission.getReturnStatus(),
                    startedAt,
                    timeout > 0 && startedAt != null ? startedAt.plusMinutes(timeout) : null,
                    mission.getReturnOverdueAt(),
                    launcher == null ? null : launcher.fullName(),
                    live == null ? null : live.percent(),
                    live == null ? null : live.source(),
                    live == null ? null : toLocalTime(live.receivedAtMs()));
        }).toList();
    }

    /// Admin xác nhận thay khi KTV hết ca / không liên lạc được.
    @Transactional
    public void confirmByAdmin(Long orderId, Long adminUserId, Integer batteryPercent, String note) {
        DroneMission mission = lockedPendingMission(orderId);
        confirm(mission, adminUserId, SOURCE_ADMIN, resolveBattery(mission, batteryPercent), note);
    }

    /**
     * Telemetry drone thật (đơn STANDARD): drone đã đáp trong bán kính bãi đáp của trạm nhà ⇒ tự xác nhận.
     * Không ném lỗi: một bản tin hỏng không được làm chết luồng MQTT.
     */
    public void onTelemetry(String droneCode, DroneTelemetryFrame frame) {
        if (droneCode == null || frame == null || !frame.onGround() || !frame.hasPosition()) {
            return;
        }
        try {
            DroneMission candidate = missionRepository
                    .findFirstByDroneCodeAndReturnStatusInOrderByIdDesc(droneCode, PENDING)
                    .orElse(null);
            if (candidate == null || !atStation(candidate, frame)) {
                return;
            }
            transactions.executeWithoutResult(status -> {
                DroneMission mission = missionRepository.findByOrderIdForUpdate(candidate.getOrderId()).orElse(null);
                if (mission == null || !isPending(mission.getReturnStatus())) {
                    return;
                }
                LockerOrder order = orderRepository.findById(mission.getOrderId()).orElse(null);
                if (order == null || "DEMO".equalsIgnoreCase(order.getFulfillmentMode())) {
                    return;
                }
                confirm(mission, null, SOURCE_TELEMETRY, frame.batteryPercent(),
                        "Telemetry: drone đã đáp tại trạm");
            });
        } catch (RuntimeException ex) {
            log.warn("Return of drone {} not confirmed from telemetry: {}", droneCode, ex.getMessage());
        }
    }

    private void confirm(DroneMission mission, Long actorUserId, String source, Integer batteryPercent, String note) {
        LockerOrder order = orderRepository.findById(mission.getOrderId())
                .orElseThrow(() -> new NotFoundException("Order", mission.getOrderId()));
        String previous = mission.getReturnStatus();
        String droneStatus = null;
        if (RETURNING.equals(previous) && mission.getDroneUnitId() != null) {
            String target = batteryPercent != null && batteryPercent <= rules.droneMinPreflightBatteryPercent()
                    ? "CHARGING" : "IDLE";
            droneStatus = releaseDrone(mission, target, batteryPercent, actorUserId);
        }
        String trimmed = StringUtils.hasText(note) ? note.trim() : null;
        mission.setReturnStatus(RETURNED);
        mission.setReturnedAt(LocalDateTime.now());
        mission.setReturnedByUserId(actorUserId);
        mission.setReturnConfirmSource(source);
        mission.setReturnBatteryPercent(batteryPercent);
        mission.setReturnNote(trimmed);
        missionRepository.save(mission);

        StringBuilder text = new StringBuilder("Drone ").append(droneLabel(mission))
                .append(" đã về trạm ").append(stationName(mission.getReturnStationId()))
                .append(" (").append(sourceLabel(source)).append(")");
        if (batteryPercent != null) {
            text.append(" · pin ").append(batteryPercent).append(" %");
        }
        if ("CHARGING".equals(droneStatus)) {
            text.append(" · chuyển sạc pin");
        }
        if (OVERDUE.equals(previous)) {
            text.append(" · về trễ, drone giữ trạng thái lỗi tới khi phiếu sự cố được xử lý");
        }
        if (trimmed != null) {
            text.append(" · ").append(trimmed);
        }
        addHistory(order, actorUserId, text.toString());
        OrderActionAudit.recordOrder(actionLog, "DRONE_RETURN_CONFIRMED", order, previous, RETURNED,
                text.toString(), actorUserId);
        if (!SOURCE_TECHNICIAN.equals(source)) {
            notifyQuietly(mission.getAssignedByUserId(), "Drone đã về trạm",
                    "Đơn " + order.getOrderCode() + ": " + text + ".", order);
        }
    }

    /// RETURNING → IDLE/CHARGING. Drone đã bị đổi ở nơi khác (ví dụ KTV báo FAULT) thì vẫn ghi nhận đã về,
    /// không ép trạng thái. locker-service không trả lời ⇒ báo lỗi để người bấm thử lại.
    private String releaseDrone(DroneMission mission, String target, Integer batteryPercent, Long actorUserId) {
        try {
            ApiResponse<DroneUnitDto> response = lockerDroneClient.transitionDroneStatus(
                    mission.getDroneUnitId(),
                    new DroneStatusTransitionRequest(RETURNING, target, null, true, actorUserId, batteryPercent));
            return response == null || response.data() == null ? target : response.data().status();
        } catch (RuntimeException ex) {
            DroneUnitDto drone = fetchDroneQuietly(mission.getDroneUnitId());
            if (drone != null && !RETURNING.equals(drone.status()) && !"IN_FLIGHT".equals(drone.status())) {
                return drone.status();
            }
            if (drone != null && "IN_FLIGHT".equals(drone.status())) {
                // Lượt chuyển IN_FLIGHT → RETURNING lúc thả hàng bị lỡ: làm nốt rồi thả drone.
                try {
                    lockerDroneClient.transitionDroneStatus(
                            mission.getDroneUnitId(), new DroneStatusTransitionRequest("IN_FLIGHT", RETURNING, null));
                    lockerDroneClient.transitionDroneStatus(
                            mission.getDroneUnitId(),
                            new DroneStatusTransitionRequest(RETURNING, target, null, true, actorUserId, batteryPercent));
                    return target;
                } catch (RuntimeException retry) {
                    log.info("Drone {} still not released: {}", mission.getDroneUnitId(), retry.getMessage());
                }
            }
            throw new BusinessException(
                    "DRONE_STATUS_SYNC_FAILED",
                    "Chưa cập nhật được trạng thái drone, vui lòng thử lại sau ít phút",
                    HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    // ------------------------------------------------------------------ job định kỳ

    /**
     * Mỗi 30 giây: quá hạn chưa ai xác nhận thì báo động (đơn DEMO như đơn thật — F1-G24); drone đã bị đổi ở nơi khác thì
     * đóng chặng bay về; lượt chuyển RETURNING bị lỡ lúc thả hàng thì làm lại.
     */
    @Scheduled(fixedDelayString = "${app.drone.return.sweep-delay-ms:30000}",
            initialDelayString = "${app.drone.return.sweep-initial-delay-ms:45000}")
    public void sweep() {
        sweep(LocalDateTime.now());
    }

    void sweep(LocalDateTime now) {
        for (DroneMission pending : missionRepository.findByReturnStatusIn(Set.of(RETURNING))) {
            try {
                transactions.executeWithoutResult(status -> sweepOne(pending.getOrderId(), now));
            } catch (RuntimeException ex) {
                log.warn("Return flight of order {} not swept: {}", pending.getOrderId(), ex.getMessage());
            }
        }
    }

    private void sweepOne(Long orderId, LocalDateTime now) {
        DroneMission mission = missionRepository.findByOrderIdForUpdate(orderId).orElse(null);
        if (mission == null || !RETURNING.equals(mission.getReturnStatus()) || mission.getReturnStartedAt() == null) {
            return;
        }
        LockerOrder order = orderRepository.findById(orderId).orElse(null);
        if (order == null) {
            return;
        }
        DroneUnitDto drone = fetchDroneQuietly(mission.getDroneUnitId());
        if (drone != null && "IN_FLIGHT".equals(drone.status())) {
            try {
                lockerDroneClient.transitionDroneStatus(
                        mission.getDroneUnitId(), new DroneStatusTransitionRequest("IN_FLIGHT", RETURNING, null));
                drone = fetchDroneQuietly(mission.getDroneUnitId());
            } catch (RuntimeException ex) {
                log.info("Drone {} still not RETURNING: {}", mission.getDroneUnitId(), ex.getMessage());
            }
        }
        if (drone != null && !RETURNING.equals(drone.status()) && !"IN_FLIGHT".equals(drone.status())) {
            close(order, mission, "Drone chuyển " + drone.status() + " khi đang bay về — chặng bay về kết thúc");
            return;
        }
        Duration elapsed = Duration.between(mission.getReturnStartedAt(), now);
        int timeout = rules.droneReturnTimeoutMinutes();
        if (timeout > 0 && elapsed.toMinutes() >= timeout) {
            markOverdue(order, mission, timeout);
        }
    }

    private void markOverdue(LockerOrder order, DroneMission mission, int timeout) {
        String reason = "Drone " + droneLabel(mission) + " chưa về trạm " + stationName(mission.getReturnStationId())
                + " sau " + timeout + " phút kể từ khi thả hàng đơn " + order.getOrderCode();
        raiseFault(order, mission, reason, "DRONE_RETURN_OVERDUE", "Drone chưa về trạm",
                reason + ". Drone đã chuyển \"Lỗi\" kèm phiếu sự cố — kiểm tra vị trí drone. "
                        + "Khi drone về, vẫn bấm \"Drone đã về trạm\" ở đơn.");
    }

    /**
     * F1-G30 — bộ quét thấy drone đứng yên / mất tín hiệu quá số phút admin đặt khi đang bay về trạm: không chờ hết
     * hạn bay về (30 phút) mà chuyển drone "Lỗi" kèm phiếu kiểm tra cho KTV drone ngay, báo KTV đã phóng chuyến, KTV
     * tủ ở trạm về và admin. Không đụng tới khách hay đơn (hàng đã vào tủ). {@code reason} có toạ độ drone dừng.
     *
     * @return true khi đã chuyển lỗi; false khi chặng bay về đã đổi hoặc locker-service chưa trả lời (quét lại sau)
     */
    public boolean markStalled(Long orderId, String reason) {
        Boolean raised = transactions.execute(status -> {
            DroneMission mission = missionRepository.findByOrderIdForUpdate(orderId).orElse(null);
            if (mission == null || !RETURNING.equals(mission.getReturnStatus())) {
                return false;
            }
            LockerOrder order = orderRepository.findById(orderId).orElse(null);
            if (order == null) {
                return false;
            }
            mission.setReturnNote(reason.length() <= 500 ? reason : reason.substring(0, 500));
            return raiseFault(order, mission, reason, "DRONE_RETURN_STALLED", "Drone dừng bất thường khi bay về",
                    reason + ". Drone đã chuyển \"Lỗi\" kèm phiếu kiểm tra cho KTV drone — tới vị trí drone để xử lý. "
                            + "Khi drone về, vẫn bấm \"Drone đã về trạm\" ở đơn.");
        });
        return Boolean.TRUE.equals(raised);
    }

    /// RETURNING → FAULT kèm phiếu sự cố bên locker-service, chặng bay về OVERDUE, báo KTV + admin.
    private boolean raiseFault(LockerOrder order, DroneMission mission, String reason, String auditAction,
            String title, String message) {
        try {
            lockerDroneClient.transitionDroneStatus(
                    mission.getDroneUnitId(), new DroneStatusTransitionRequest(RETURNING, "FAULT", reason, true, null));
        } catch (RuntimeException ex) {
            DroneUnitDto drone = fetchDroneQuietly(mission.getDroneUnitId());
            if (drone == null || RETURNING.equals(drone.status())) {
                // locker-service chưa trả lời: lượt quét sau thử lại, chưa đánh dấu quá hạn.
                log.info("Drone {} not switched to FAULT yet: {}", mission.getDroneUnitId(), ex.getMessage());
                return false;
            }
        }
        mission.setReturnStatus(OVERDUE);
        mission.setReturnOverdueAt(LocalDateTime.now());
        missionRepository.save(mission);
        addHistory(order, null, reason + " — drone chuyển lỗi, đã mở phiếu sự cố");
        OrderActionAudit.recordOrder(actionLog, auditAction, order, RETURNING, OVERDUE, reason, null);
        notifyQuietly(mission.getAssignedByUserId(), title, message, order);
        notifyStationTechnicianQuietly(mission, title,
                reason + ". Drone đã chuyển \"Lỗi\" kèm phiếu sự cố. Nếu thấy drone đáp ở trạm, "
                        + "mở tab \"Kiểm tra tủ\" trên app KTV tủ và bấm \"Drone đã về trạm\".", order);
        notifyAdminsQuietly(title, message, order);
        return true;
    }

    private void close(LockerOrder order, DroneMission mission, String note) {
        mission.setReturnStatus(CLOSED);
        mission.setReturnNote(note);
        missionRepository.save(mission);
        addHistory(order, null, note);
        OrderActionAudit.recordOrder(actionLog, "DRONE_RETURN_CLOSED", order, RETURNING, CLOSED, note, null);
    }

    // ------------------------------------------------------------------ tiện ích

    private DroneMission lockedPendingMission(Long orderId) {
        LockerOrder order = orderRepository.findById(orderId).orElseThrow(() -> new NotFoundException("Order", orderId));
        if (!"DRONE_DELIVERY".equals(order.getType())) {
            throw new BusinessException("DRONE_ORDER_REQUIRED", "Order is not a drone delivery order");
        }
        DroneMission mission = missionRepository.findByOrderIdForUpdate(orderId)
                .orElseThrow(() -> new NotFoundException("DroneMission", orderId));
        if (!isPending(mission.getReturnStatus())) {
            throw new BusinessException(
                    "DRONE_RETURN_NOT_PENDING",
                    RETURNED.equals(mission.getReturnStatus())
                            ? "Drone của đơn này đã được xác nhận về trạm"
                            : "Đơn này không có drone đang chờ xác nhận về trạm",
                    HttpStatus.CONFLICT);
        }
        return mission;
    }

    /// Pin người xác nhận nhập; bỏ trống ⇒ pin Pi đọc từ Pixhawk (F1-G26); drone không gửi pin ⇒ phải nhập tay.
    private Integer resolveBattery(DroneMission mission, Integer batteryPercent) {
        if (batteryPercent != null) {
            if (batteryPercent < 0 || batteryPercent > 100) {
                throw new BusinessException("DRONE_RETURN_BATTERY_REQUIRED", "Nhập mức pin của drone (0–100 %)");
            }
            return batteryPercent;
        }
        return liveBattery(mission)
                .map(DroneTelemetryRegistry.LiveBattery::percent)
                .orElseThrow(() -> new BusinessException(
                        "DRONE_RETURN_BATTERY_REQUIRED",
                        "Không đọc được pin từ drone (Pi chưa gửi số pin) — nhập mức pin của drone (0–100 %)"));
    }

    private Optional<DroneTelemetryRegistry.LiveBattery> liveBattery(DroneMission mission) {
        return telemetry == null ? Optional.empty() : telemetry.liveBattery(mission.getDroneCode());
    }

    static LocalDateTime toLocalTime(long epochMs) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMs), ZoneId.systemDefault());
    }

    private boolean atStation(DroneMission mission, DroneTelemetryFrame frame) {
        if (mission.getReturnStationId() == null) {
            return false;
        }
        LockerInfo station = references.lockers(List.of(mission.getReturnStationId())).get(mission.getReturnStationId());
        if (station == null || station.latitude() == null || station.longitude() == null) {
            return false;
        }
        double distance = DroneTelemetryService.distanceM(
                new double[] {station.latitude(), station.longitude()}, frame.lat(), frame.lng());
        return distance <= rules.telemetryArrivalRadiusM();
    }

    private String stationName(Long lockerId) {
        if (lockerId == null) {
            return "nhà";
        }
        LockerInfo locker = station(lockerId);
        return locker != null && StringUtils.hasText(locker.name()) ? locker.name() : "#" + lockerId;
    }

    /// Tủ làm trạm về của drone; null khi không có hoặc locker-service lỗi.
    private LockerInfo station(Long lockerId) {
        if (lockerId == null) {
            return null;
        }
        try {
            return references.lockers(List.of(lockerId)).get(lockerId);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static String droneLabel(DroneMission mission) {
        return StringUtils.hasText(mission.getDroneCode()) ? mission.getDroneCode() : "#" + mission.getDroneUnitId();
    }

    static String sourceLabel(String source) {
        return switch (source == null ? "" : source) {
            case SOURCE_TECHNICIAN -> "KTV xác nhận";
            case SOURCE_STATION_TECHNICIAN -> "KTV tủ ở trạm xác nhận";
            case SOURCE_ADMIN -> "admin xác nhận";
            case SOURCE_TELEMETRY -> "telemetry tự xác nhận";
            // Dữ liệu cũ (trước F1-G24): ghi rõ không có người bấm, để không bị đọc nhầm là KTV đã xác nhận.
            case SOURCE_SIMULATOR -> "đơn DEMO — hệ thống mô phỏng tự xác nhận, không phải KTV bấm";
            default -> "hệ thống";
        };
    }

    private DroneUnitDto fetchDroneQuietly(Long droneUnitId) {
        if (droneUnitId == null) {
            return null;
        }
        try {
            ApiResponse<DroneUnitDto> response = lockerDroneClient.getDroneUnit(droneUnitId);
            return response == null ? null : response.data();
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /// Dòng nhật ký hành trình của chặng bay về: chặng đơn không đổi, chặng đích ghi {@link #HISTORY_STAGE} để
    /// không lẫn với dòng "đã gửi mã nhận hàng" (cũng ghi READY_FOR_PICKUP → READY_FOR_PICKUP).
    private void addHistory(LockerOrder order, Long actorUserId, String note) {
        OrderStatusHistory history = new OrderStatusHistory();
        history.setOrderId(order.getId());
        history.setOldStatus(order.getDeliveryStage());
        history.setNewStatus(HISTORY_STAGE);
        history.setChangedByUserId(actorUserId);
        history.setNote(note);
        historyRepository.save(history);
    }

    /// F1-G22 — loại riêng của chặng bay về: hộp thư KTV drone lọc theo loại, mà loại cũ
    /// `DRONE_DELIVERY_STATUS_CHANGED` thuộc nhóm của khách nên KTV chỉ thấy push, không thấy trong app.
    static final String NOTIFICATION_TYPE = "DRONE_RETURN_FLIGHT";

    private void notifyQuietly(Long userId, String title, String message, LockerOrder order) {
        if (userId == null) {
            return;
        }
        try {
            notificationClient.requestNotification(new NotificationRequest(
                    userId, title, message, NOTIFICATION_TYPE, order.getId(), "ORDER"));
        } catch (RuntimeException ignored) {
            // Trạng thái nhiệm vụ là nguồn sự thật; thông báo chỉ là kênh báo nhanh.
        }
    }

    /// F1-G23 — loại riêng cho KTV tủ phụ trách trạm về: hộp thư KTV tủ hiện loại này, KTV drone và khách thì không.
    static final String STATION_NOTIFICATION_TYPE = "DRONE_RETURN_STATION";

    /// Báo KTV tủ phụ trách trạm về (bỏ qua nếu trạm chưa có KTV, hoặc KTV đó cũng là người đã phóng chuyến).
    private void notifyStationTechnicianQuietly(DroneMission mission, String title, String message, LockerOrder order) {
        LockerInfo station = station(mission.getReturnStationId());
        Long technicianId = station == null ? null : station.assignedTechnicianId();
        if (technicianId == null || technicianId.equals(mission.getAssignedByUserId())) {
            return;
        }
        try {
            notificationClient.requestNotification(new NotificationRequest(
                    technicianId, title, message, STATION_NOTIFICATION_TYPE, order.getId(), "ORDER"));
        } catch (RuntimeException ignored) {
            // Danh sách "Drone đang bay về trạm" trên app KTV tủ vẫn hiện chuyến này.
        }
    }

    private void notifyAdminsQuietly(String title, String message, LockerOrder order) {
        if (userClient == null) {
            return;
        }
        try {
            ApiResponse<List<UserSummary>> admins = userClient.getUsersByRole("ADMIN");
            for (UserSummary admin : admins == null || admins.data() == null ? List.<UserSummary>of() : admins.data()) {
                notifyQuietly(admin.id(), title, message, order);
            }
        } catch (RuntimeException ignored) {
            // Trang đơn drone vẫn hiện "quá hạn bay về".
        }
    }
}
