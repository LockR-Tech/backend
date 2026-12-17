package com.huynqb.laundrylocker.locker.service;

import com.huynqb.laundrylocker.common.audit.ActionLog;
import com.huynqb.laundrylocker.common.audit.RequestActor;
import com.huynqb.laundrylocker.common.dto.LockerBoxSummary;
import com.huynqb.laundrylocker.common.dto.UserSummary;
import com.huynqb.laundrylocker.common.event.CatalogChangeEvents;
import com.huynqb.laundrylocker.common.event.DomainEvent;
import com.huynqb.laundrylocker.common.event.DomainEventNames;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.common.exception.NotFoundException;
import com.huynqb.laundrylocker.common.security.UserRoles;
import com.huynqb.laundrylocker.common.util.DeleteReason;
import com.huynqb.laundrylocker.locker.client.IotClient;
import com.huynqb.laundrylocker.locker.client.OrderClient;
import com.huynqb.laundrylocker.locker.client.StorageRetrievalCodeRenewal;
import com.huynqb.laundrylocker.locker.client.StorageRetrievedNotice;
import com.huynqb.laundrylocker.locker.client.UserClient;
import com.huynqb.laundrylocker.locker.dto.BoxIncidentNotice;
import com.huynqb.laundrylocker.locker.dto.*;
import com.huynqb.laundrylocker.locker.model.*;
import com.huynqb.laundrylocker.locker.repository.*;
import com.huynqb.laundrylocker.locker.settings.LockerRules;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class LockerService {

    private static final List<String> OPEN_REPORT_STATUSES = List.of("OPEN", "IN_PROGRESS");

    /// Khách báo ô ⇒ ô "chờ KTV kiểm tra": không cấp cho đơn mới, nhưng chủ đồ vẫn mở bằng mã và phí quá giờ
    /// của chủ đồ dừng từ lúc báo. KTV xác nhận (khoá ô) ⇒ FAULT; KTV từ chối ⇒ ô về trạng thái trước đó.
    static final String PENDING_CHECK = "PENDING_CHECK";
    /// Phiếu KTV kiểm tra không đúng như mô tả: đóng phiếu, phản hồi người báo, trả ô về hoạt động.
    static final String REPORT_REJECTED = "REJECTED";

    /// Ô đang bị giữ vì sự cố (đã xác nhận hoặc chờ kiểm tra): không cấp cho đơn mới, chỉ về hoạt động qua phiếu.
    static boolean isFaultHold(String status) {
        return "FAULT".equalsIgnoreCase(status) || PENDING_CHECK.equalsIgnoreCase(status);
    }

    private static boolean isClosedReport(String status) {
        return "RESOLVED".equalsIgnoreCase(status) || REPORT_REJECTED.equalsIgnoreCase(status);
    }
    private static final List<String> SIZE_ORDER = List.of("SMALL", "MEDIUM", "LARGE", "XL");
    private static final String LOCKER_TECHNICIAN = "LOCKER_TECHNICIAN";
    private static final String DRONE_TECHNICIAN = "DRONE_TECHNICIAN";
    /// Tủ ở các trạng thái này không nhận đơn/đặt ô mới.
    /// Chỉ tủ ACTIVE mới nhận đơn / đặt ô (danh sách trắng): trạng thái lạ hay trạng thái lắp đặt đều bị chặn.
    private static final String BOOKABLE_LOCKER_STATUS = "ACTIVE";
    /// Tủ đang trong quy trình lắp đặt (F3-G12) — trạng thái do hồ sơ lắp đặt điều khiển, admin không đổi tay.
    public static final Set<String> INSTALLATION_LOCKER_STATUSES = Set.of("PLANNED", "INSTALLING", "COMMISSIONING");
    private static final String MAINTENANCE_SOURCE_ADMIN = "ADMIN";
    private static final String MAINTENANCE_SOURCE_TICKET = "TICKET";
    private static final String MAINTENANCE_SOURCE_SCHEDULE = "SCHEDULE";
    /// Trạng thái ô được nhớ lại khi báo hỏng — đơn vẫn đang giữ ô.
    private static final Set<String> ORDER_HELD_BOX_STATUSES = Set.of("RESERVED", "OCCUPIED");
    /// Loại thông báo cho KTV drone (app mở màn phiếu/lịch drone theo `type`, `referenceId` = id phiếu/lịch).
    /// KTV tủ giữ các loại `locker.*`. notification-service hiện bind theo routing key `locker.*` nên các
    /// bản tin này đi bằng routing key tương ứng của tủ, còn `type` trong DomainEvent là `drone.*`.
    static final String DRONE_REPORT_ASSIGNED = "drone.report.assigned";
    static final String DRONE_REPORT_ROUTED = "drone.report.routed";
    static final String DRONE_SCHEDULE_DUE = "drone.schedule.due";
    private static final Map<String, String> DRONE_EVENT_ROUTING_KEYS = Map.of(
            DRONE_REPORT_ASSIGNED, DomainEventNames.LOCKER_REPORT_ASSIGNED,
            DRONE_REPORT_ROUTED, DomainEventNames.LOCKER_REPORT_ROUTED,
            DRONE_SCHEDULE_DUE, DomainEventNames.LOCKER_SCHEDULE_DUE,
            DomainEventNames.LOCKER_INSTALLATION_ASSIGNED, DomainEventNames.LOCKER_REPORT_ASSIGNED,
            DomainEventNames.LOCKER_INSTALLATION_REVIEWED, DomainEventNames.LOCKER_REPORT_ASSIGNED);
    private static final String DRONE_REPORT_REFERENCE = "DRONE_REPORT";
    /// Trạng thái vận hành: rời FAULT về đây khi drone còn phiếu mở là bị chặn.
    private static final Set<String> DRONE_OPERATIONAL_STATUSES = Set.of(DroneStatus.IDLE, DroneStatus.CHARGING);

    private final LockerUnitRepository lockerRepository;
    private final LockerBoxRepository boxRepository;
    private final LockerReportRepository reportRepository;
    private final RepairLogRepository repairLogRepository;
    private final MaintenanceScheduleRepository scheduleRepository;
    private final MaintenanceInspectionLogRepository inspectionLogRepository;
    private final LockerReportRatingRepository ratingRepository;
    private final DroneUnitRepository droneUnitRepository;
    private final DroneDeviceRepository droneDeviceRepository;
    private final DroneMaintenanceLogRepository droneMaintenanceLogRepository;
    private final DroneIotLogRepository droneIotLogRepository;
    private final IotClient iotClient;
    private final UserClient userClient;
    private final OrderClient orderClient;
    private final ReportAttachmentService attachmentService;
    private final RabbitTemplate rabbitTemplate;
    /// SLA, ngưỡng chế tài KTV, giới hạn ảnh, TTL ô RESERVED, pin drone… admin cấu hình trên web
    /// (ADR-0005), không còn @Value/hằng số cứng. TTL ô RESERVED nên ≥ `app.order.auto-cancel-hours`
    /// để không bao giờ nhả ô sớm hơn order-service.
    private final LockerRules rules;
    private final TechnicianPresenceRepository presenceRepository;

    @Autowired(required = false)
    private ObjectProvider<ActionLog> actionLog;

    /// KTV thay thế MỘT kỳ kiểm tra quá hạn. Tiêm qua field (không qua constructor) để các test dựng
    /// LockerService bằng tay vẫn chạy; null ⇒ coi như không có lượt giao thay nào.
    @Autowired(required = false)
    private MaintenanceScheduleSubstitutionRepository substitutionRepository;

    void setSubstitutionRepository(MaintenanceScheduleSubstitutionRepository substitutionRepository) {
        this.substitutionRepository = substitutionRepository;
    }

    private void audit(ActionLog.Entry entry, Long actorUserId, String rolesHeader) {
        ActionLog logger = actionLog == null ? null : actionLog.getIfAvailable();
        if (logger == null || entry == null) {
            return;
        }
        RequestActor actor = RequestActor.current();
        if (actor == null && (actorUserId != null || StringUtils.hasText(rolesHeader))) {
            actor = new RequestActor(actorUserId, StringUtils.hasText(rolesHeader) ? rolesHeader.trim() : null);
        }
        logger.record(entry, actor);
    }

    private static ActionLog.Entry reportEntry(String action, LockerReport report) {
        return ActionLog.Entry.of(action, "REPORT", report.getId(), "RPT-" + report.getId())
                .locker(report.getLockerId());
    }

    /// #6 Trang thai hop le cua bai dap drone.
    private static final java.util.Set<String> LANDING_PAD_STATUSES =
            java.util.Set.of("OK", "FAULT", "MAINTENANCE");

    public static final String TICKET_TYPE_DRONE_MAINTENANCE = "DRONE_MAINTENANCE";
    public static final String TICKET_TYPE_LOCKER_MAINTENANCE = "LOCKER_MAINTENANCE";
    /// Phiếu "mang đồ quá hạn về kho": order-service giao khi đơn quá hạn lấy hàng quá lâu.
    public static final String TICKET_TYPE_STORAGE_RETRIEVAL = "STORAGE_RETRIEVAL";
    /// F3-G27 — phiếu "Cửa ô quên đóng": hệ thống tự mở khi cửa ô mở quá mốc "Báo cửa ô quên đóng sau".
    public static final String TICKET_TYPE_DOOR_LEFT_OPEN = "DOOR_LEFT_OPEN";

    @Transactional
    public LockerResponse createLocker(LockerRequest request) {
        LockerUnit locker = new LockerUnit();
        locker.setStoreId(request.storeId());
        locker.setCode(request.code());
        locker.setName(request.name());
        applyAdminStatus(locker, StringUtils.hasText(request.status()) ? request.status() : "ACTIVE");
        locker.setAddress(request.address());
        locker.setLatitude(request.latitude());
        locker.setLongitude(request.longitude());
        locker.setLandingPad(true);
        locker.setLandingPadStatus("OK");
        LockerUnit saved = lockerRepository.save(locker);
        publishLockerCatalogChanged(saved.getId());
        return toStaffResponse(saved, new HashMap<>());
    }

    @Transactional
    public LockerBoxSummary createBox(BoxRequest request) {
        if (request.boxNumber() == null) {
            throw new BusinessException("INVALID_BOX_NUMBER", "Số ô không được để trống");
        }
        if (boxRepository.existsByLockerIdAndBoxNumber(request.lockerId(), request.boxNumber())) {
            throw new BusinessException("BOX_ALREADY_EXISTS", "Ô số " + request.boxNumber() + " đã tồn tại trong tủ này");
        }
        LockerBox box = new LockerBox();
        box.setLockerId(request.lockerId());
        box.setBoxNumber(request.boxNumber());
        box.setSize(StringUtils.hasText(request.size()) ? request.size().toUpperCase() : "MEDIUM");
        box.setStatus(StringUtils.hasText(request.status()) ? request.status().toUpperCase() : "AVAILABLE");
        box.setCellType(StringUtils.hasText(request.cellType()) ? request.cellType().toUpperCase() : CellType.STANDARD);
        box.setRowIndex(request.rowIndex());
        box.setColIndex(request.colIndex());
        LockerBox saved = boxRepository.save(box);
        publishLockerLayoutUpdated(
                saved.getLockerId(),
                saved.getId(),
                saved.getBoxNumber(),
                saved.getStatus(),
                "Thêm mới ô #" + saved.getBoxNumber() + " (" + saved.getCellType() + ")");
        return toSummary(saved);
    }

    @Transactional
    public List<CellResponse> createBoxesBatch(Long lockerId, BatchCreateBoxesRequest request) {
        if (!lockerRepository.existsById(lockerId)) {
            throw new NotFoundException("Locker", lockerId);
        }

        List<BoxItemRequest> items = new ArrayList<>();
        if (request.boxes() != null && !request.boxes().isEmpty()) {
            items.addAll(request.boxes());
        } else if (request.startBoxNumber() != null && request.count() != null && request.count() > 0) {
            int start = request.startBoxNumber();
            int count = request.count();
            int row = request.startRowIndex() != null ? request.startRowIndex() : 1;
            int col = request.startColIndex() != null ? request.startColIndex() : 0;
            String size = request.size();
            String cellType = request.cellType();
            String status = request.status();

            for (int i = 0; i < count; i++) {
                items.add(new BoxItemRequest(
                        start + i,
                        size,
                        status,
                        cellType,
                        row,
                        col + i));
            }
        } else {
            throw new BusinessException("INVALID_REQUEST", "Danh sách ô tủ hoặc (startBoxNumber, count) không được để trống");
        }

        Set<Integer> numbersInRequest = new HashSet<>();
        for (BoxItemRequest item : items) {
            if (item.boxNumber() == null) {
                throw new BusinessException("INVALID_BOX_NUMBER", "Số ô không được để trống");
            }
            if (!numbersInRequest.add(item.boxNumber())) {
                throw new BusinessException("DUPLICATE_BOX_NUMBER", "Trùng số ô " + item.boxNumber() + " trong yêu cầu tạo");
            }
        }

        List<Integer> duplicateInDb = items.stream()
                .map(BoxItemRequest::boxNumber)
                .filter(num -> boxRepository.existsByLockerIdAndBoxNumber(lockerId, num))
                .toList();
        if (!duplicateInDb.isEmpty()) {
            throw new BusinessException("BOX_ALREADY_EXISTS", "Các ô số sau đã tồn tại trong tủ: " + duplicateInDb);
        }

        List<LockerBox> toSave = items.stream().map(item -> {
            LockerBox box = new LockerBox();
            box.setLockerId(lockerId);
            box.setBoxNumber(item.boxNumber());
            box.setSize(StringUtils.hasText(item.size()) ? item.size().toUpperCase() : "MEDIUM");
            box.setStatus(StringUtils.hasText(item.status()) ? item.status().toUpperCase() : "AVAILABLE");
            box.setCellType(StringUtils.hasText(item.cellType()) ? item.cellType().toUpperCase() : CellType.STANDARD);
            box.setRowIndex(item.rowIndex());
            box.setColIndex(item.colIndex());
            return box;
        }).toList();

        List<LockerBox> saved = boxRepository.saveAll(toSave);

        for (LockerBox box : saved) {
            publishLockerLayoutUpdated(
                    lockerId,
                    box.getId(),
                    box.getBoxNumber(),
                    box.getStatus(),
                    "Thêm mới ô #" + box.getBoxNumber());
        }

        return saved.stream().map(this::toCell).toList();
    }

    @Transactional
    public LockerResponse updateLocker(Long id, LockerRequest request) {
        LockerUnit locker =
                lockerRepository.findById(id).orElseThrow(() -> new NotFoundException("Locker", id));
        locker.setStoreId(request.storeId());
        locker.setCode(request.code());
        locker.setName(request.name());
        applyAdminStatus(locker, StringUtils.hasText(request.status()) ? request.status() : locker.getStatus());
        locker.setAddress(request.address());
        locker.setLatitude(request.latitude());
        locker.setLongitude(request.longitude());
        LockerUnit saved = lockerRepository.save(locker);
        publishLockerAvailabilityChanged(id);
        publishLockerCatalogChanged(id);
        return toStaffResponse(saved, new HashMap<>());
    }

    @Transactional
    public LockerResponse updateLockerLocation(Long id, LockerLocationRequest request) {
        LockerUnit locker =
                lockerRepository.findById(id).orElseThrow(() -> new NotFoundException("Locker", id));
        locker.setLatitude(request.latitude());
        locker.setLongitude(request.longitude());
        if (StringUtils.hasText(request.address())) {
            locker.setAddress(request.address());
        }
        publishLockerCatalogChanged(id);
        return toStaffResponse(lockerRepository.save(locker), new HashMap<>());
    }

    /// Admin đổi trạng thái tủ bằng tay. Giữ nguyên trạng thái (lưu lại form) thì không đổi nguồn,
    /// để tủ do phiếu chặn vẫn tự mở lại khi phiếu đóng.
    private void applyAdminStatus(LockerUnit locker, String status) {
        if (!status.equalsIgnoreCase(locker.getStatus())) {
            assertNotInInstallation(locker);
            if (isInstallationStatus(status)) {
                throw new BusinessException(
                        "LOCKER_STATUS_INVALID", "Trạng thái lắp đặt chỉ đặt qua hồ sơ lắp đặt tủ", HttpStatus.BAD_REQUEST);
            }
            locker.setMaintenanceSource("MAINTENANCE".equalsIgnoreCase(status) ? MAINTENANCE_SOURCE_ADMIN : null);
        }
        locker.setStatus(status);
    }

    /// Admin gán KTV tủ phụ trách; phiếu OPEN chưa ai nhận của tủ chuyển sang người mới.
    @Transactional
    public LockerResponse assignLockerTechnician(Long lockerId, Long technicianId) {
        LockerUnit locker =
                lockerRepository.findById(lockerId).orElseThrow(() -> new NotFoundException("Locker", lockerId));
        if (technicianId != null) {
            requireTechnician(technicianId, LOCKER_TECHNICIAN);
        }
        locker.setAssignedTechnicianId(technicianId);
        LockerUnit saved = lockerRepository.save(locker);
        syncScheduleTechnicianWithDevice(scheduleRepository.findByLockerIdAndDeletedAtIsNull(lockerId), technicianId);
        // Có / mất KTV phụ trách đổi việc tủ có nhận đơn mới không (F3-G16) ⇒ app và kiosk tải lại danh sách tủ.
        publishLockerCatalogChanged(lockerId);
        publishLockerAvailabilityChanged(lockerId);
        List<LockerReport> waiting = reportRepository.findByLockerIdAndStatusAndAssignedToUserIdIsNull(lockerId, "OPEN")
                .stream()
                .filter(report -> !ReportCategory.DRONE.equals(report.getCategory()))
                .toList();
        Long routeTarget = technicianId;
        waiting.forEach(report -> report.setRoutedToUserId(routeTarget));
        reportRepository.saveAll(waiting);
        if (technicianId != null) {
            String message = "Bạn được giao phụ trách tủ " + locker.getName()
                    + (waiting.isEmpty() ? "." : " — có " + waiting.size() + " phiếu sự cố đang chờ nhận.");
            publishStaffNotification(
                    DomainEventNames.LOCKER_REPORT_ASSIGNED, technicianId, lockerId, "LOCKER", message);
        } else {
            // Bỏ người phụ trách ⇒ phiếu đang chờ chuyển sang "mọi KTV tủ", báo lại để không ai bỏ sót.
            waiting.forEach(report -> notifyRouted(report, saved));
        }
        return toStaffResponse(saved, new HashMap<>());
    }

    /// Xoá mềm: tủ và các ô biến khỏi mọi truy vấn (@SQLRestriction) nhưng còn trong DB kèm lý do.
    @Transactional
    public void deleteLocker(Long id, String reason, Long actorUserId) {
        String deleteReason = DeleteReason.require(reason);
        LockerUnit locker =
                lockerRepository.findById(id).orElseThrow(() -> new NotFoundException("Locker", id));
        List<LockerBox> boxes = boxRepository.findByLockerIdOrderByRowIndexAscColIndexAsc(id);
        boolean hasOccupied = boxes.stream().anyMatch(
                b -> "OCCUPIED".equalsIgnoreCase(b.getStatus()) || "RESERVED".equalsIgnoreCase(b.getStatus()));
        if (hasOccupied) {
            throw new BusinessException("LOCKER_IN_USE", "Không thể xóa tủ đang có ô chứa hàng hoặc đã được giữ chỗ");
        }
        boolean hasDrones = droneUnitRepository.findAllByOrderByLockerIdAscCodeAsc().stream()
                .anyMatch(d -> Boolean.TRUE.equals(d.getActive()) && id.equals(d.getLockerId()));
        if (hasDrones) {
            throw new BusinessException("LOCKER_HAS_DRONES", "Không thể xóa trạm tủ đang có Drone trực chiến. Vui lòng chuyển hoặc xử lý Drone trước.");
        }
        softDeleteBoxes(boxes, deleteReason, actorUserId);
        softDeleteLocker(locker, deleteReason, actorUserId);
        publishLockerCatalogChanged(id);
    }

    private void softDeleteLocker(LockerUnit locker, String reason, Long actorUserId) {
        locker.setDeletedAt(LocalDateTime.now());
        locker.setDeletedBy(actorUserId);
        locker.setDeletedReason(reason);
        lockerRepository.save(locker);
    }

    private void softDeleteBoxes(List<LockerBox> boxes, String reason, Long actorUserId) {
        LocalDateTime now = LocalDateTime.now();
        for (LockerBox box : boxes) {
            box.setDeletedAt(now);
            box.setDeletedBy(actorUserId);
            box.setDeletedReason(reason);
        }
        if (!boxes.isEmpty()) {
            boxRepository.saveAll(boxes);
        }
    }

    @Transactional
    public int deleteLockersBatch(BatchDeleteLockersRequest request, Long actorUserId) {
        String deleteReason = DeleteReason.require(request == null ? null : request.reason());
        List<LockerUnit> targetLockers;
        if (Boolean.TRUE.equals(request.deleteAll())) {
            targetLockers = lockerRepository.findAll();
        } else if (request.lockerIds() != null && !request.lockerIds().isEmpty()) {
            targetLockers = lockerRepository.findAllById(request.lockerIds());
        } else {
            // Không chọn tủ nào thì không được hiểu là "xoá tất cả".
            throw new BusinessException("NO_LOCKERS_SELECTED", "Chưa chọn tủ nào để xóa");
        }

        if (targetLockers.isEmpty()) {
            return 0;
        }

        List<Long> targetIds = targetLockers.stream().map(LockerUnit::getId).toList();

        boolean hasDrones = droneUnitRepository.findAllByOrderByLockerIdAscCodeAsc().stream()
                .anyMatch(d -> Boolean.TRUE.equals(d.getActive()) && targetIds.contains(d.getLockerId()));
        if (hasDrones) {
            throw new BusinessException("LOCKER_HAS_DRONES", "Không thể xóa các trạm tủ đang có Drone trực chiến. Vui lòng chuyển hoặc xử lý Drone trước.");
        }

        List<LockerBox> boxes = boxRepository.findByLockerIdIn(targetIds);

        List<LockerBox> inUseBoxes = boxes.stream()
                .filter(b -> "OCCUPIED".equalsIgnoreCase(b.getStatus()) || "RESERVED".equalsIgnoreCase(b.getStatus()))
                .toList();

        if (!inUseBoxes.isEmpty()) {
            List<Long> lockedLockerIds = inUseBoxes.stream().map(LockerBox::getLockerId).distinct().toList();
            throw new BusinessException("LOCKER_IN_USE", "Không thể xóa các tủ đang có ô chứa hàng hoặc đã được giữ chỗ (Tủ ID: " + lockedLockerIds + ")");
        }

        softDeleteBoxes(boxes, deleteReason, actorUserId);

        int count = targetLockers.size();
        targetLockers.forEach(locker -> softDeleteLocker(locker, deleteReason, actorUserId));
        targetIds.forEach(this::publishLockerCatalogChanged);
        return count;
    }

    @Transactional
    public LockerResponse setMaintenance(Long id, boolean maintenance) {
        LockerUnit locker =
                lockerRepository.findById(id).orElseThrow(() -> new NotFoundException("Locker", id));
        assertNotInInstallation(locker);
        // Admin bật bảo trì là ý định rõ ràng ⇒ nguồn ADMIN kể cả khi tủ đang bị phiếu chặn.
        locker.setStatus(maintenance ? "MAINTENANCE" : "ACTIVE");
        locker.setMaintenanceSource(maintenance ? MAINTENANCE_SOURCE_ADMIN : null);
        if (!maintenance) {
            closePendingAdHocLockerSchedules(id);
        }
        publishLockerCatalogChanged(id);
        publishLockerAvailabilityChanged(id);
        return toStaffResponse(lockerRepository.save(locker), new HashMap<>());
    }

    @Transactional
    public LockerBoxSummary updateBoxStatus(Long boxId, String status) {
        LockerBox box = findBox(boxId);
        String targetStatus = status != null ? status.trim().toUpperCase(Locale.ROOT) : "";
        if (targetStatus.isEmpty()) {
            throw new BusinessException("INVALID_STATUS", "Trạng thái ô không được để trống");
        }
        if (targetStatus.equalsIgnoreCase(box.getStatus())) {
            return toSummary(box);
        }
        if (ORDER_HELD_BOX_STATUSES.contains(targetStatus)) {
            throw new BusinessException(
                    "CANNOT_MANUALLY_ASSIGN_ORDER_STATUS",
                    "Không thể gán trạng thái " + targetStatus + " thủ công. Trạng thái này do luồng đơn hàng quản lý.",
                    HttpStatus.BAD_REQUEST);
        }
        if (holdsOrder(box) || requireActiveOrderLookup(boxId) != null) {
            throw new BusinessException(
                    "BOX_IN_USE",
                    "Ô #" + box.getBoxNumber() + " đang chứa hàng hoặc giữ chỗ cho đơn hàng — không thể đổi trạng thái thủ công",
                    HttpStatus.CONFLICT);
        }
        box.setStatus(targetStatus);
        LockerBox saved = boxRepository.save(box);
        syncBoxStateQuietly(saved, targetStatus);
        publishLockerLayoutUpdated(
                saved.getLockerId(),
                saved.getId(),
                saved.getBoxNumber(),
                targetStatus,
                "Cập nhật trạng thái ô #" + saved.getBoxNumber() + " sang " + targetStatus);
        return toSummary(saved);
    }

    @Transactional
    public LockerBoxSummary updateBox(Long boxId, UpdateBoxRequest request) {
        LockerBox box = findBox(boxId);
        if (request.boxNumber() != null
                && !request.boxNumber().equals(box.getBoxNumber())
                && boxRepository.existsByLockerIdAndBoxNumber(box.getLockerId(), request.boxNumber())) {
            throw new BusinessException("BOX_ALREADY_EXISTS", "Ô số " + request.boxNumber() + " đã tồn tại trong tủ này");
        }
        if ((request.rowIndex() != null && request.rowIndex() < 0) || (request.colIndex() != null && request.colIndex() < 0)) {
            throw new BusinessException("INVALID_BOX_POSITION", "Hàng/cột của ô không được âm");
        }
        if (StringUtils.hasText(request.status())) {
            String targetStatus = request.status().trim().toUpperCase(Locale.ROOT);
            if (!targetStatus.equalsIgnoreCase(box.getStatus())) {
                if (ORDER_HELD_BOX_STATUSES.contains(targetStatus)) {
                    throw new BusinessException(
                            "CANNOT_MANUALLY_ASSIGN_ORDER_STATUS",
                            "Không thể gán trạng thái " + targetStatus + " thủ công. Trạng thái này do luồng đơn hàng quản lý.",
                            HttpStatus.BAD_REQUEST);
                }
                if (holdsOrder(box) || requireActiveOrderLookup(boxId) != null) {
                    throw new BusinessException(
                            "BOX_IN_USE",
                            "Ô #" + box.getBoxNumber() + " đang chứa hàng hoặc đã được giữ chỗ cho một đơn — không thể đổi trạng thái",
                            HttpStatus.CONFLICT);
                }
            }
        }
        if (request.boxNumber() != null) {
            box.setBoxNumber(request.boxNumber());
        }
        if (StringUtils.hasText(request.size())) {
            box.setSize(request.size().toUpperCase());
        }
        if (StringUtils.hasText(request.cellType())) {
            box.setCellType(request.cellType().toUpperCase());
        }
        if (request.rowIndex() != null) {
            box.setRowIndex(request.rowIndex());
        }
        if (request.colIndex() != null) {
            box.setColIndex(request.colIndex());
        }
        if (request.description() != null) {
            box.setDescription(request.description());
        }
        if (StringUtils.hasText(request.status())) {
            box.setStatus(request.status().toUpperCase());
        }
        LockerBox saved = boxRepository.save(box);
        publishLockerLayoutUpdated(
                saved.getLockerId(),
                saved.getId(),
                saved.getBoxNumber(),
                saved.getStatus(),
                "Cập nhật công năng ô #" + saved.getBoxNumber() + " (" + saved.getCellType() + ")");
        return toSummary(saved);
    }

    /// Ô đang giữ hàng/chỗ cho đơn: RESERVED/OCCUPIED, hoặc đang FAULT nhưng trước khi hỏng là
    /// RESERVED/OCCUPIED (đơn chưa trả ô — releaseBox sẽ xoá preFaultStatus khi đơn trả).
    private static boolean holdsOrder(LockerBox box) {
        return ORDER_HELD_BOX_STATUSES.contains(String.valueOf(box.getStatus()).toUpperCase(Locale.ROOT))
                || (isFaultHold(box.getStatus())
                        && ORDER_HELD_BOX_STATUSES.contains(String.valueOf(box.getPreFaultStatus()).toUpperCase(Locale.ROOT)));
    }

    @Transactional
    public void deleteBox(Long boxId, String reason, Long actorUserId) {
        String deleteReason = DeleteReason.require(reason);
        LockerBox box = findBox(boxId);
        if ("OCCUPIED".equalsIgnoreCase(box.getStatus()) || "RESERVED".equalsIgnoreCase(box.getStatus())) {
            throw new BusinessException("BOX_IN_USE", "Không thể xóa ô #" + box.getBoxNumber() + " đang chứa hàng hoặc đã được giữ chỗ");
        }
        Long lockerId = box.getLockerId();
        Integer boxNumber = box.getBoxNumber();
        softDeleteBoxes(List.of(box), deleteReason, actorUserId);
        publishLockerLayoutUpdated(lockerId, boxId, boxNumber, "DELETED", "Đã xóa ô #" + boxNumber);
    }

    @Transactional
    public void deleteBoxByNumber(Long lockerId, Integer boxNumber, String reason, Long actorUserId) {
        String deleteReason = DeleteReason.require(reason);
        LockerBox box = boxRepository.findByLockerIdAndBoxNumber(lockerId, boxNumber)
                .orElseThrow(() -> new NotFoundException("Box #" + boxNumber + " in locker", lockerId));
        if ("OCCUPIED".equalsIgnoreCase(box.getStatus()) || "RESERVED".equalsIgnoreCase(box.getStatus())) {
            throw new BusinessException("BOX_IN_USE", "Không thể xóa ô #" + box.getBoxNumber() + " đang chứa hàng hoặc đã được giữ chỗ");
        }
        Long boxId = box.getId();
        softDeleteBoxes(List.of(box), deleteReason, actorUserId);
        publishLockerLayoutUpdated(lockerId, boxId, boxNumber, "DELETED", "Đã xóa ô #" + boxNumber);
    }

    @Transactional
    public int deleteBoxesBatch(Long lockerId, BatchDeleteBoxesRequest request, Long actorUserId) {
        String deleteReason = DeleteReason.require(request == null ? null : request.reason());
        if (!lockerRepository.existsById(lockerId)) {
            throw new NotFoundException("Locker", lockerId);
        }

        List<LockerBox> targetBoxes = new ArrayList<>();
        if (request != null && Boolean.TRUE.equals(request.deleteAll())) {
            targetBoxes.addAll(boxRepository.findByLockerIdOrderByRowIndexAscColIndexAsc(lockerId));
        } else if (request != null) {
            if (request.boxIds() != null && !request.boxIds().isEmpty()) {
                targetBoxes.addAll(boxRepository.findByLockerIdAndIdIn(lockerId, request.boxIds()));
            }
            if (request.boxNumbers() != null && !request.boxNumbers().isEmpty()) {
                List<LockerBox> byNumbers = boxRepository.findByLockerIdAndBoxNumberIn(lockerId, request.boxNumbers());
                for (LockerBox b : byNumbers) {
                    if (targetBoxes.stream().noneMatch(existing -> existing.getId().equals(b.getId()))) {
                        targetBoxes.add(b);
                    }
                }
            }
        }

        if (targetBoxes.isEmpty()) {
            if (request != null && Boolean.TRUE.equals(request.deleteAll())) {
                return 0;
            }
            throw new BusinessException("NO_BOXES_FOUND", "Không tìm thấy ô tủ nào cần xóa theo yêu cầu");
        }

        List<Integer> inUseNumbers = targetBoxes.stream()
                .filter(b -> "OCCUPIED".equalsIgnoreCase(b.getStatus()) || "RESERVED".equalsIgnoreCase(b.getStatus()))
                .map(LockerBox::getBoxNumber)
                .toList();

        if (!inUseNumbers.isEmpty()) {
            throw new BusinessException("BOX_IN_USE", "Không thể xóa các ô đang chứa hàng hoặc đã được giữ chỗ: " + inUseNumbers);
        }

        softDeleteBoxes(targetBoxes, deleteReason, actorUserId);

        for (LockerBox box : targetBoxes) {
            publishLockerLayoutUpdated(lockerId, box.getId(), box.getBoxNumber(), "DELETED", "Đã xóa ô #" + box.getBoxNumber());
        }

        return targetBoxes.size();
    }

    @Transactional
    public int deleteAllBoxesInLocker(Long lockerId, String reason, Long actorUserId) {
        return deleteBoxesBatch(lockerId, new BatchDeleteBoxesRequest(null, null, true, reason), actorUserId);
    }

    @Transactional
    public LockerBoxSummary openBox(Long boxId) {
        LockerBox box = findBox(boxId);
        publishBoxOpened(box);
        return toSummary(box);
    }

    @Transactional
    public LockerBoxSummary reserveBox(Long boxId, String channel) {
        // Khoá dòng ô tới hết giao dịch: kiểm AVAILABLE và ghi RESERVED là một bước nguyên tử.
        LockerBox box = lockBox(boxId);
        assertLockerBookable(box.getLockerId());
        if (!Boolean.TRUE.equals(box.getActive())) {
            throw new BusinessException("BOX_NOT_AVAILABLE", "Box is not active");
        }
        if (!"AVAILABLE".equalsIgnoreCase(box.getStatus())) {
            throw new BusinessException("BOX_NOT_AVAILABLE", "Box is not available");
        }
        // Ô hàng 1 (DRONE) chỉ dành cho luồng drone thả hàng; mọi kênh khác bị chặn
        if ("DRONE".equalsIgnoreCase(box.getCellType()) && !"DRONE".equalsIgnoreCase(channel)) {
            throw new BusinessException(
                    "DRONE_CELL_RESTRICTED", "This cell is reserved for drone deliveries only");
        }
        if (doorOpenBoxIds(box.getLockerId()).contains(box.getId())) {
            throw new BusinessException(
                    "BOX_DOOR_OPEN", "Cửa ô #" + box.getBoxNumber() + " đang mở, vui lòng chọn ô khác",
                    HttpStatus.CONFLICT);
        }
        // Chặn tuyệt đối trường hợp ô bị lệch về AVAILABLE trong khi order-service vẫn còn đơn
        // đang giữ/quá hạn tại ô này (vd. đơn thuê quá giờ chờ thanh toán phạt để lấy đồ).
        ActiveBoxOrderDto activeOrder = lookupActiveOrderBestEffort(box.getId());
        if (activeOrder != null) {
            String healedStatus = isOccupiedOrderStatus(activeOrder.status()) ? "OCCUPIED" : "RESERVED";
            box.setStatus(healedStatus);
            if ("OCCUPIED".equals(healedStatus)) {
                box.setReservedUntil(null);
            }
            boxRepository.save(box);
            syncBoxStateQuietly(box, healedStatus);
            throw new BusinessException(
                    "BOX_NOT_AVAILABLE",
                    "Ô #" + box.getBoxNumber() + " đang có đơn hàng (" + activeOrder.orderCode() + ") chưa kết thúc");
        }
        String heldByLocker = heldBoxStatesForLocker(box.getLockerId()).get(box.getId());
        if (heldByLocker != null && ORDER_HELD_BOX_STATUSES.contains(heldByLocker)) {
            box.setStatus(heldByLocker);
            if ("OCCUPIED".equals(heldByLocker)) {
                box.setReservedUntil(null);
            }
            boxRepository.save(box);
            syncBoxStateQuietly(box, heldByLocker);
            throw new BusinessException("BOX_NOT_AVAILABLE", "Ô #" + box.getBoxNumber() + " đang giữ hàng cho đơn khác");
        }
        box.setStatus("RESERVED");
        box.setReservedUntil(LocalDateTime.now().plusHours(rules.reservedTtlHours()));
        LockerBox saved = boxRepository.save(box);
        syncBoxStateQuietly(saved, "RESERVED");
        return toSummary(saved);
    }

    /// Toàn bộ ô (mọi tủ) cho job đối soát của order-service (Gap G4):
    /// trạng thái ô là bản sao best-effort của đơn nên có thể lệch; order-service
    /// cần id + status + reservedUntil để phân biệt RESERVED còn hạn (đơn vừa
    /// tạo) với RESERVED mồ côi.
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listBoxesForReconcile() {
        List<Map<String, Object>> result = new ArrayList<>();
        for (LockerBox box : boxRepository.findAll()) {
            Map<String, Object> item = new java.util.HashMap<>();
            item.put("id", box.getId());
            item.put("lockerId", box.getLockerId());
            item.put("status", box.getStatus());
            item.put("reservedUntil", box.getReservedUntil());
            result.add(item);
        }
        return result;
    }

    /// Backstop sweep for boxes stuck RESERVED past their TTL — defense in
    /// depth in case order-service's own auto-cancel sweep is down. Does not
    /// touch the order itself; just frees the cell so it isn't lost forever.
    ///
    /// DRONE cells are skipped: a drone order legitimately holds its cell for its whole
    /// AWAITING_DISPATCH life (payment, technician pickup, weather holds…), which can exceed
    /// the TTL. Freeing it here let a second order grab a cell the drone was still flying to.
    /// Orphan DRONE holds are released by order-service's reconcile job, which knows the order.
    @Transactional
    public int sweepExpiredReservations() {
        List<LockerBox> expired = boxRepository.findByStatusAndReservedUntilBeforeAndCellTypeNot(
                "RESERVED", LocalDateTime.now(), CellType.DRONE);
        int released = 0;
        Map<Long, Map<Long, String>> heldByLockerCache = new HashMap<>();
        for (LockerBox box : expired) {
            if (orderClient != null) {
                ActiveBoxOrderDto activeOrder;
                try {
                    var res = orderClient.getActiveOrderByBox(box.getId());
                    activeOrder = res != null ? res.data() : null;
                } catch (Exception ex) {
                    log.warn("Skip sweep for box {}: cannot verify active order ({})", box.getId(), ex.getMessage());
                    continue;
                }
                if (activeOrder != null) {
                    box.setReservedUntil(null);
                    if (isOccupiedOrderStatus(activeOrder.status())) {
                        box.setStatus("OCCUPIED");
                        LockerBox saved = boxRepository.save(box);
                        syncBoxStateQuietly(saved, "OCCUPIED");
                    } else {
                        boxRepository.save(box);
                    }
                    continue;
                }
                Map<Long, String> heldByLocker = heldByLockerCache.computeIfAbsent(
                        box.getLockerId(), this::heldBoxStatesForLocker);
                String heldStatus = heldByLocker.get(box.getId());
                if (heldStatus != null && ORDER_HELD_BOX_STATUSES.contains(heldStatus)) {
                    box.setReservedUntil(null);
                    if ("OCCUPIED".equals(heldStatus)) {
                        box.setStatus("OCCUPIED");
                        LockerBox saved = boxRepository.save(box);
                        syncBoxStateQuietly(saved, "OCCUPIED");
                    } else {
                        boxRepository.save(box);
                    }
                    continue;
                }
            }
            box.setReservedUntil(null);
            if (holdForOpenDoorTicket(box)) {
                released++;
                continue;
            }
            box.setStatus("AVAILABLE");
            LockerBox saved = boxRepository.save(box);
            syncBoxStateQuietly(saved, "AVAILABLE");
            log.warn("Released box {} stuck RESERVED past TTL (backstop sweep)", box.getId());
            released++;
        }
        return released;
    }

    @Transactional
    public LockerBoxSummary occupyBox(Long boxId) {
        LockerBox box = lockBox(boxId);
        if (!"RESERVED".equalsIgnoreCase(box.getStatus()) && !"AVAILABLE".equalsIgnoreCase(box.getStatus())) {
            throw new com.huynqb.laundrylocker.common.exception.BusinessException(
                    "BOX_NOT_RESERVED", "Box must be reserved before deposit");
        }
        box.setStatus("OCCUPIED");
        box.setReservedUntil(null);
        LockerBox saved = boxRepository.save(box);
        syncBoxStateQuietly(saved, "OCCUPIED");
        return toSummary(saved);
    }

    @Transactional
    public LockerBoxSummary releaseBox(Long boxId) {
        LockerBox box = lockBox(boxId);
        String status = box.getStatus();
        if (isFaultHold(status)
                || "OUT_OF_SERVICE".equalsIgnoreCase(status)
                || "CLEANING".equalsIgnoreCase(status)) {
            // Ô hỏng/ngưng dùng/đang vệ sinh phải được kỹ thuật khôi phục chủ động;
            // release thường (từ luồng đơn) không được tự đưa về AVAILABLE.
            // Nhưng đơn đã trả ô ⇒ sửa xong ô về AVAILABLE chứ không về trạng thái đơn đang giữ lúc hỏng.
            if (ORDER_HELD_BOX_STATUSES.contains(String.valueOf(box.getPreFaultStatus()))) {
                box.setPreFaultStatus(null);
                box.setReservedUntil(null);
                boxRepository.save(box);
            }
            return toSummary(box);
        }
        box.setReservedUntil(null);
        if (holdForOpenDoorTicket(box)) {
            return toSummary(box);
        }
        box.setStatus("AVAILABLE");
        LockerBox saved = boxRepository.save(box);
        syncBoxStateQuietly(saved, "AVAILABLE");
        return toSummary(saved);
    }

    /// F3-G27: đơn trả ô (khách lấy hết đồ, huỷ giữ chỗ) trong khi ô còn phiếu "Cửa ô quên đóng" mở ⇒ ô chờ KTV
    /// kiểm tra (PENDING_CHECK) thay vì về AVAILABLE; KTV hoàn tất phiếu thì ô hoạt động lại. Trả true nếu đã giữ.
    private boolean holdForOpenDoorTicket(LockerBox box) {
        LockerReport open = reportRepository
                .findFirstByBoxIdAndStatusInOrderByCreatedAtDesc(box.getId(), OPEN_REPORT_STATUSES)
                .filter(LockerService::isDoorLeftOpenTicket)
                .orElse(null);
        if (open == null) {
            return false;
        }
        holdBoxForDoorTicket(box, open);
        return true;
    }

    private void holdBoxForDoorTicket(LockerBox box, LockerReport ticket) {
        box.setStatus(PENDING_CHECK);
        box.setPreFaultStatus(null);
        box.setFaultReason("Cửa ô quên đóng — chờ KTV kiểm tra (RPT-" + ticket.getId() + ")");
        boxRepository.save(box);
        announceBoxHold(box, box.getFaultReason());
    }

    static boolean isDoorLeftOpenTicket(LockerReport report) {
        return report != null && TICKET_TYPE_DOOR_LEFT_OPEN.equalsIgnoreCase(report.getTicketType());
    }

    @Transactional
    public CellResponse markFault(Long boxId, String reason, Long userId) {
        return markFault(boxId, reason, userId, List.of(), null);
    }

    @Transactional
    public CellResponse markFault(Long boxId, String reason, Long userId, List<ReportAttachmentRequest> attachments) {
        return markFault(boxId, reason, userId, attachments, null);
    }

    /// Báo ô hỏng kèm ảnh hiện trường (stage REPORT) của người báo. `rolesHeader` là
    /// `X-User-Roles` từ gateway; gọi nội bộ (order-service) không có header thì tra user-service.
    @Transactional
    public CellResponse markFault(
            Long boxId, String reason, Long userId, List<ReportAttachmentRequest> attachments, String rolesHeader) {
        return markFault(boxId, reason, userId, attachments, rolesHeader, null, null);
    }

    @Transactional
    public CellResponse markFault(
            Long boxId, String reason, Long userId, List<ReportAttachmentRequest> attachments, String rolesHeader,
            Long orderId, String orderCode) {
        return markFault(boxId, reason, userId, attachments, rolesHeader, orderId, orderCode, true);
    }

    /// `notifyOrder = false` khi chính order-service gọi (khách báo qua đơn): order-service tự mở sự cố
    /// trên đơn, không gọi ngược lại.
    @Transactional
    public CellResponse markFault(
            Long boxId, String reason, Long userId, List<ReportAttachmentRequest> attachments, String rolesHeader,
            Long orderId, String orderCode, boolean notifyOrder) {
        LockerBox box = findBox(boxId);
        List<String> roles = userId == null ? List.of() : actorRoles(userId, rolesHeader);
        // KTV tủ tự báo ⇒ tự nhận phiếu luôn.
        Long assigneeId = roles.contains(LOCKER_TECHNICIAN) ? userId : null;
        reportBoxFault(box, reason, userId, attachments, assigneeId, null, orderId, orderCode, notifyOrder,
                isConfirmedReporter(userId, roles));
        return toCell(box);
    }

    /// Báo từ KTV tủ / admin / hệ thống (tủ báo kẹt khoá, kiểm tra định kỳ — không có người báo) là xác nhận
    /// hỏng ngay; khách báo thì ô chỉ chờ KTV kiểm tra.
    /// Ô đang ngưng dùng / vệ sinh là ô KTV hoặc admin đã chủ động đưa ra khỏi phục vụ: không được cấp cho đơn nào
    /// nên không chứa đồ của khách ⇒ khách không cần báo. Trước đây phiếu vẫn mở, ô chuyển "Chờ kiểm tra" rồi khi
    /// KTV không xác nhận lại quay về ngưng dùng (F3-G25). KTV tủ / admin vẫn báo được (mở phiếu sửa ô).
    private void assertBoxReportableByCustomer(Long boxId) {
        boxRepository.findById(boxId).ifPresent(box -> {
            String status = displayStatus(box);
            if ("OUT_OF_SERVICE".equalsIgnoreCase(status) || "CLEANING".equalsIgnoreCase(status)) {
                throw new BusinessException(
                        "BOX_UNDER_MAINTENANCE",
                        "Ô #" + box.getBoxNumber() + " đang bảo trì, kỹ thuật viên đã nắm — không cần báo sự cố",
                        HttpStatus.CONFLICT);
            }
        });
    }

    private static boolean isConfirmedReporter(Long userId, List<String> roles) {
        return userId == null || userId == 0L || roles.contains(LOCKER_TECHNICIAN) || roles.contains("ADMIN");
    }

    /// Đưa ô về FAULT và trả về phiếu đang mở của ô: gộp vào phiếu cũ nếu có, không thì mở phiếu
    /// mới — giao luôn cho `assigneeId` hoặc định tuyến cho KTV phụ trách tủ khi null.
    private LockerReport reportBoxFault(
            LockerBox box, String reason, Long userId, List<ReportAttachmentRequest> attachments,
            Long assigneeId, String title) {
        return reportBoxFault(box, reason, userId, attachments, assigneeId, title, null, null, true, true);
    }

    /// `confirmed` = người báo là KTV/admin/hệ thống ⇒ ô FAULT; khách báo ⇒ ô PENDING_CHECK (chờ KTV kiểm tra).
    /// Ô đã FAULT thì giữ FAULT.
    private LockerReport reportBoxFault(
            LockerBox box, String reason, Long userId, List<ReportAttachmentRequest> attachments,
            Long assigneeId, String title, Long orderId, String orderCode, boolean notifyOrder, boolean confirmed) {
        Long boxId = box.getId();
        if (orderId == null || !StringUtils.hasText(orderCode)) {
            ActiveBoxOrderDto activeOrder = getActiveOrderByBox(boxId);
            if (activeOrder != null) {
                if (orderId == null) {
                    orderId = activeOrder.orderId();
                }
                if (!StringUtils.hasText(orderCode)) {
                    orderCode = activeOrder.orderCode();
                }
            }
        }
        String current = box.getStatus();
        String target = confirmed || "FAULT".equalsIgnoreCase(current) ? "FAULT" : PENDING_CHECK;
        boolean newlyHeld = !isFaultHold(current);
        boolean statusChanged = !target.equalsIgnoreCase(current);
        if (newlyHeld) {
            // Nhớ trạng thái đơn đang giữ ô để sửa xong trả lại đúng, không để ô chứa hàng về AVAILABLE.
            box.setPreFaultStatus("AVAILABLE".equalsIgnoreCase(current) ? null : current);
        }
        if (statusChanged) {
            box.setStatus(target);
        }
        if (newlyHeld || StringUtils.hasText(reason)) {
            box.setFaultReason(reason);
        }
        boxRepository.save(box);

        Optional<LockerReport> open =
                reportRepository.findFirstByBoxIdAndStatusInOrderByCreatedAtDesc(boxId, OPEN_REPORT_STATUSES);
        LockerReport report;
        if (open.isPresent()) {
            // Ô đã có phiếu mở ⇒ gộp vào phiếu đó thay vì mở phiếu trùng và báo KTV lần nữa.
            report = open.get();
            if (report.getOrderId() == null && orderId != null) {
                report.setOrderId(orderId);
                report.setOrderCode(orderCode);
                reportRepository.save(report);
            }
            mergeIntoOpenReport(report, reason, userId, attachments);
            audit(reportEntry("REPORT_MERGED", report)
                    .note("Ô #" + box.getBoxNumber() + (StringUtils.hasText(reason) ? ": " + reason : "")), userId, null);
        } else {
            LockerUnit locker = lockerRepository.findById(box.getLockerId()).orElse(null);
            LockerReport created = new LockerReport();
            created.setLockerId(box.getLockerId());
            created.setBoxId(boxId);
            created.setOrderId(orderId);
            created.setOrderCode(orderCode);
            created.setCategory(ReportCategory.BOX);
            created.setUserId(userId == null ? 0L : userId);
            // Tiêu đề/mô tả này hiện nguyên văn trên cả app khách, app KTV và web
            // admin — vốn là tiếng Anh nên lẫn giữa giao diện tiếng Việt. Các phiếu
            // khác trong service đã đặt tên tiếng Việt ("Bãi đáp drone — ...").
            created.setTitle(title != null ? title : "Ô #" + box.getBoxNumber() + " báo hỏng");
            created.setDescription(StringUtils.hasText(reason) ? reason : "Khách báo ô hỏng");
            applyRouting(created, locker, assigneeId);
            report = reportRepository.save(created);
            attachmentService.attach(
                    report, AttachmentStage.REPORT, attachments, userId, null,
                    rules.reportPhotosPerRequestReporter());
            audit(reportEntry("REPORT_CREATED", report)
                    .change(null, report.getStatus())
                    .note(report.getTitle() + (StringUtils.hasText(reason) ? " — " + reason : "")), userId, null);
            notifyRouted(report, locker);
        }
        if (statusChanged) {
            announceBoxHold(box, reason);
        }
        if (notifyOrder && orderId != null) {
            notifyBoxIncidentOpened(orderId, LocalDateTime.now(), "FAULT".equalsIgnoreCase(box.getStatus()), userId);
        }
        return report;
    }

    /// Ô vừa vào FAULT / PENDING_CHECK: báo tủ, web admin và app (sơ đồ ô) cập nhật.
    private void announceBoxHold(LockerBox box, String reason) {
        if ("FAULT".equalsIgnoreCase(box.getStatus())) {
            publishBoxFault(box, reason);
        }
        syncBoxStateQuietly(box, box.getStatus());
        publishLockerLayoutUpdated(box.getLockerId(), box.getId(), box.getBoxNumber(), box.getStatus(),
                PENDING_CHECK.equalsIgnoreCase(box.getStatus())
                        ? "Ô #" + box.getBoxNumber() + " được báo sự cố, chờ KTV kiểm tra"
                        : "Ô #" + box.getBoxNumber() + " hỏng, tạm ngưng sử dụng");
    }

    /// Báo lại order-service mọi đơn có hàng nằm trong ô đang có phiếu sự cố mở (order-service bỏ qua đơn
    /// đã mở sự cố). Trả số đơn đã báo.
    ///
    /// Đơn phải **đang** nằm trong ô của phiếu: phiếu nhớ `orderId` lúc báo, nhưng KTV có thể đã chuyển
    /// hàng sang ô khác (RELOCATE) trong khi phiếu vẫn mở để sửa ô cũ. Báo lại theo `orderId` của phiếu thì
    /// đơn đang nằm yên trong ô lành bị dừng phí và khoá mở ô lần nữa. Không tra được đơn thì bỏ qua, lần
    /// quét sau thử lại.
    public int syncOpenBoxIncidentsToOrders() {
        int synced = 0;
        Set<Long> seen = new HashSet<>();
        for (LockerReport report : reportRepository.findByStatusInOrderByCreatedAtDesc(OPEN_REPORT_STATUSES)) {
            // Phiếu "Cửa ô quên đóng" (F3-G27) không chặn khách lấy đồ, không dừng phí của đơn trong ô.
            if (report.getBoxId() == null || isDoorLeftOpenTicket(report)) {
                continue;
            }
            // Ô đã được KTV sửa tại chỗ / tự gỡ giữ ô (phiếu còn mở chờ nghiệm thu) thì đơn đã lấy đồ được.
            LockerBox box = boxRepository.findById(report.getBoxId()).orElse(null);
            if (box == null || !isFaultHold(box.getStatus())) {
                continue;
            }
            ActiveBoxOrderDto active = getActiveOrderByBox(report.getBoxId());
            Long orderId = active == null ? null : active.orderId();
            if (orderId != null && report.getOrderId() != null && !orderId.equals(report.getOrderId())) {
                continue;
            }
            if (orderId != null && seen.add(orderId)) {
                // Mốc là lúc báo (không phải lúc quét): đơn bị bỏ sót lần trước được trả phần phí tính lố.
                notifyBoxIncidentOpened(orderId, report.getCreatedAt(),
                        "FAULT".equalsIgnoreCase(box.getStatus()), report.getUserId());
                synced++;
            }
        }
        return synced;
    }

    /// Ô đang có hàng của một đơn vừa bị báo sự cố ⇒ order-service dừng phí quá giờ, chặn thu tiền / mở ô
    /// bằng mã tới khi KTV xử lý. Best-effort: lỗi chỉ ghi log, không làm hỏng việc báo hỏng.
    private void notifyBoxIncidentOpened(Long orderId, LocalDateTime reportedAt, boolean confirmed, Long reporterUserId) {
        try {
            orderClient.boxIncidentOpened(orderId, new BoxIncidentNotice(reportedAt, confirmed, reporterUserId));
        } catch (Exception ex) {
            log.warn("Could not open box incident on order {}: {}", orderId, ex.getMessage());
        }
    }

    /// Phiếu báo sự cố có chọn ô (màn "Báo sự cố" của tủ): trước đây chỉ tạo phiếu, ô vẫn AVAILABLE nên
    /// vẫn được cấp cho đơn mới (ô drone có phiếu mở vẫn hiện "Sẵn sàng nhận Drone") và ô có hàng vẫn hiện
    /// như thường. Đưa ô về FAULT, nhớ trạng thái đơn đang giữ ô để đóng phiếu là trả lại đúng
    /// (restoreAssetsAfterClose), và mở sự cố trên đơn nếu ô đang có hàng.
    private void faultBoxOfReport(LockerReport report, Long reporterUserId, LocalDateTime reportedAt, boolean confirmed) {
        LockerBox box = boxRepository.findById(report.getBoxId()).orElse(null);
        if (box == null || !Objects.equals(box.getLockerId(), report.getLockerId())) {
            return;
        }
        String current = box.getStatus();
        String target = confirmed || "FAULT".equalsIgnoreCase(current) ? "FAULT" : PENDING_CHECK;
        if (!target.equalsIgnoreCase(current)) {
            if (!isFaultHold(current)) {
                box.setPreFaultStatus("AVAILABLE".equalsIgnoreCase(current) ? null : current);
                String reason = StringUtils.hasText(report.getDescription()) ? report.getDescription() : report.getTitle();
                box.setFaultReason(reason != null && reason.length() > 500 ? reason.substring(0, 500) : reason);
            }
            box.setStatus(target);
            boxRepository.save(box);
            announceBoxHold(box, box.getFaultReason());
        }
        if (report.getOrderId() != null) {
            notifyBoxIncidentOpened(report.getOrderId(), reportedAt, "FAULT".equalsIgnoreCase(box.getStatus()), reporterUserId);
        }
    }

    /// Báo trùng một ô đang có phiếu mở: thêm một dòng nhật ký + ảnh hiện trường của người báo vào phiếu cũ.
    private void mergeIntoOpenReport(
            LockerReport report, String reason, Long userId, List<ReportAttachmentRequest> attachments) {
        RepairLog log = new RepairLog();
        log.setReportId(report.getId());
        log.setActorUserId(userId);
        log.setNote("[BỔ SUNG THÔNG TIN] " + (StringUtils.hasText(reason) ? reason.trim() : "Ô được ghi nhận thêm thông tin sự cố"));
        Long repairLogId = repairLogRepository.save(log).getId();
        attachmentService.attach(
                report, AttachmentStage.REPORT, attachments, userId, repairLogId,
                rules.reportPhotosPerRequestReporter());
    }

    /// Đưa ô hỏng về hoạt động. Ô đang có phiếu mở phải đóng qua phiếu (người được giao hoặc
    /// admin, áp luật ảnh nghiệm thu) — nút "đã sửa" không được bỏ qua quy trình phiếu.
    @Transactional
    public CellResponse clearFault(Long boxId, Long actorUserId, boolean admin) {
        LockerBox box = findBox(boxId);
        if (!isFaultHold(box.getStatus())) {
            throw new BusinessException("BOX_NOT_FAULT", "Ô không ở trạng thái hỏng", HttpStatus.CONFLICT);
        }
        Optional<LockerReport> open =
                reportRepository.findFirstByBoxIdAndStatusInOrderByCreatedAtDesc(boxId, OPEN_REPORT_STATUSES);
        if (open.isPresent()) {
            closeReportOfAsset(open.get(), actorUserId, admin);
            return toCell(findBox(boxId));
        }
        restoreBox(box);
        return toCell(box);
    }

    /// Ngưng dùng ô có chủ đích (bảo trì/đóng). Ô bị loại khỏi mọi reserve vì
    /// reserveBox chỉ nhận từ AVAILABLE. Dùng faultReason làm ghi chú lý do.
    @Transactional
    public CellResponse setOutOfService(Long boxId, String reason) {
        return changeServiceState(boxId, "OUT_OF_SERVICE", reason, "ngưng dùng");
    }

    /// Đưa ô vào trạng thái đang vệ sinh/khử khuẩn (cũng bị loại khỏi reserve).
    @Transactional
    public CellResponse setCleaning(Long boxId) {
        return changeServiceState(boxId, "CLEANING", null, "vệ sinh");
    }

    /// Khôi phục ô từ OUT_OF_SERVICE/CLEANING về AVAILABLE. Ô đang FAULT phải
    /// dùng clear-fault, không dùng đường này.
    @Transactional
    public CellResponse returnToService(Long boxId) {
        LockerBox box = findBox(boxId);
        String status = box.getStatus();
        if (isFaultHold(status)) {
            throw new com.huynqb.laundrylocker.common.exception.BusinessException(
                    "BOX_IN_FAULT", "Ô đang hỏng — dùng clear-fault để khôi phục");
        }
        boolean inactive = !Boolean.TRUE.equals(box.getActive());
        if (!"OUT_OF_SERVICE".equalsIgnoreCase(status) && !"CLEANING".equalsIgnoreCase(status)
                && !(inactive && "AVAILABLE".equalsIgnoreCase(status))) {
            throw new com.huynqb.laundrylocker.common.exception.BusinessException(
                    "BOX_NOT_OUT_OF_SERVICE", "Ô không ở trạng thái ngưng dùng/vệ sinh");
        }
        box.setStatus("AVAILABLE");
        box.setFaultReason(null);
        box.setActive(true);
        return toCell(boxRepository.save(box));
    }

    private CellResponse changeServiceState(Long boxId, String target, String reason, String action) {
        LockerBox box = findBox(boxId);
        String status = box.getStatus();
        if ("OCCUPIED".equalsIgnoreCase(status) || "RESERVED".equalsIgnoreCase(status)) {
            throw new com.huynqb.laundrylocker.common.exception.BusinessException(
                    "BOX_IN_USE", "Ô đang có đơn — không thể " + action);
        }
        // Ô hỏng chỉ về hoạt động qua phiếu/clear-fault; đi đường vệ sinh → khôi phục sẽ lách phiếu.
        if (isFaultHold(status)) {
            throw new BusinessException(
                    "BOX_IN_FAULT", "Ô đang hỏng — hoàn tất phiếu sự cố hoặc dùng clear-fault trước khi " + action,
                    HttpStatus.CONFLICT);
        }
        box.setStatus(target);
        box.setFaultReason(reason);
        return toCell(boxRepository.save(box));
    }

    @Transactional(readOnly = true)
    public LockerLayoutResponse layout(Long lockerId) {
        LockerUnit locker =
                lockerRepository.findById(lockerId).orElseThrow(() -> new NotFoundException("Locker", lockerId));
        List<LockerBox> boxes = boxRepository.findByLockerIdOrderByRowIndexAscColIndexAsc(lockerId);
        Map<Long, IotClient.BoxHardwareStatus> hwByBox = fetchHardwareStatuses(lockerId);
        Map<Long, String> heldStates = heldBoxStatesForLocker(lockerId);
        List<CellResponse> cells = boxes.stream()
                .map(b -> toCell(b, hwByBox.get(b.getId()), heldStates))
                .toList();
        Set<Long> doorOpen = doorOpenBoxIds(boxes, hwByBox);
        long available = acceptsNewOrders(locker)
                ? boxes.stream()
                        .filter(b -> "AVAILABLE".equalsIgnoreCase(displayStatus(b, heldStates)))
                        .filter(b -> !doorOpen.contains(b.getId()))
                        .count()
                : 0;
        long fault = boxes.stream().filter(b -> "FAULT".equalsIgnoreCase(b.getStatus())).count();

        Boolean online = null;
        try {
            var gwResp = iotClient.getGatewayByLockerId(lockerId);
            if (gwResp != null && gwResp.data() != null) {
                online = gwResp.data().online();
            }
        } catch (Exception ex) {
            log.debug("Could not fetch gateway online status for locker {}: {}", lockerId, ex.getMessage());
        }

        return new LockerLayoutResponse(
                locker.getId(), locker.getCode(), locker.getName(), locker.getStatus(),
                locker.getLandingPad(), locker.getLandingMarkerId(), locker.getLandingPadStatus(),
                cells.size(), available, fault, cells, online,
                acceptsNewOrders(locker), orderPauseReason(locker));
    }

    @Transactional
    public LockerLayoutResponse updateLandingPadStatus(Long lockerId, String status, String reason, Long actorUserId) {
        return updateLandingPadStatus(lockerId, status, reason, actorUserId, null);
    }

    /// #6 KTV cap nhat trang thai bao tri bai dap drone: OK / FAULT / MAINTENANCE.
    /// Khác OK ⇒ mở 1 phiếu LANDING_PAD (một phiếu mở mỗi bãi đáp). Về OK khi đang có phiếu
    /// ⇒ hoàn tất phiếu đó (áp luật như ô hỏng); đóng phiếu sẽ tự trả bãi đáp về OK.
    @Transactional
    public LockerLayoutResponse updateLandingPadStatus(
            Long lockerId, String status, String reason, Long actorUserId, String rolesHeader) {
        if (!LANDING_PAD_STATUSES.contains(status)) {
            throw new BusinessException("LANDING_PAD_STATUS_INVALID", "Trạng thái bãi đáp không hợp lệ: " + status);
        }
        LockerUnit locker =
                lockerRepository.findById(lockerId).orElseThrow(() -> new NotFoundException("Locker", lockerId));
        if (!Boolean.TRUE.equals(locker.getLandingPad())) {
            throw new BusinessException("LANDING_PAD_ABSENT", "Tủ này không có bãi đáp drone");
        }
        List<String> roles = actorRoles(actorUserId, rolesHeader);
        Optional<LockerReport> open = reportRepository.findFirstByLockerIdAndCategoryAndStatusInOrderByCreatedAtDesc(
                lockerId, ReportCategory.LANDING_PAD, OPEN_REPORT_STATUSES);
        if ("OK".equals(status) && open.isPresent()) {
            closeReportOfAsset(open.get(), actorUserId, roles.contains("ADMIN"));
            publishLockerAvailabilityChanged(lockerId);
            publishLockerCatalogChanged(lockerId);
            return layout(lockerId);
        }
        locker.setLandingPadStatus(status);
        locker.setAuditNote(StringUtils.hasText(reason) ? reason.trim() : null);
        lockerRepository.save(locker);
        publishLockerAvailabilityChanged(lockerId);
        publishLockerCatalogChanged(lockerId);
        if (!"OK".equals(status) && open.isEmpty()) {
            LockerReport report = new LockerReport();
            report.setLockerId(lockerId);
            report.setCategory(ReportCategory.LANDING_PAD);
            report.setUserId(actorUserId == null ? 0L : actorUserId);
            report.setTitle("Bãi đáp drone — " + locker.getCode());
            report.setDescription(StringUtils.hasText(reason) ? reason : "Bãi đáp cần xử lý: " + status);
            applyRouting(report, locker, roles.contains(LOCKER_TECHNICIAN) ? actorUserId : null);
            LockerReport savedPadReport = reportRepository.save(report);
            audit(reportEntry("REPORT_CREATED", savedPadReport)
                    .change(null, savedPadReport.getStatus())
                    .note(savedPadReport.getTitle() + " — " + savedPadReport.getDescription()), actorUserId, rolesHeader);
            notifyRouted(savedPadReport, locker);
        }
        return layout(lockerId);
    }

    /// Tủ đang bảo trì/ngưng hoạt động không nhận đơn hay đặt ô mới (kể cả drone thả hàng).
    private void assertLockerBookable(Long lockerId) {
        lockerRepository.findById(lockerId)
                .filter(locker -> !isBookable(locker))
                .ifPresent(locker -> {
                    throw new BusinessException(
                            "LOCKER_NOT_ACTIVE",
                            isInstallationStatus(locker.getStatus())
                                    ? "Tủ " + locker.getName() + " đang lắp đặt, chưa nhận đơn"
                                    : "Tủ " + locker.getName() + " đang bảo trì, tạm ngưng nhận đơn",
                            HttpStatus.CONFLICT);
                });
    }

    private boolean isBookable(LockerUnit locker) {
        return locker.getStatus() == null || BOOKABLE_LOCKER_STATUS.equalsIgnoreCase(locker.getStatus());
    }

    /// Tủ nhận đơn mới: đang hoạt động VÀ có KTV phụ trách (F3-G16) — không có người xử lý sự cố thì không
    /// mở cho khách đặt. Chỉ chặn đơn mới; đơn đang chạy và việc giữ lại ô của đơn cũ không bị ảnh hưởng.
    static boolean acceptsNewOrders(LockerUnit locker) {
        return orderPauseReason(locker) == null;
    }

    /// Lý do tủ không nhận đơn mới (null = đang nhận): INSTALLING, MAINTENANCE (bảo trì / ngưng), NO_TECHNICIAN.
    static String orderPauseReason(LockerUnit locker) {
        String status = locker.getStatus();
        if (isInstallationStatus(status)) {
            return "INSTALLING";
        }
        if (status != null && !BOOKABLE_LOCKER_STATUS.equalsIgnoreCase(status)) {
            return "MAINTENANCE";
        }
        return locker.getAssignedTechnicianId() == null ? "NO_TECHNICIAN" : null;
    }

    static boolean isInstallationStatus(String status) {
        return status != null && INSTALLATION_LOCKER_STATUSES.contains(status.toUpperCase(Locale.ROOT));
    }

    /// Tủ đang lắp đặt thì trạng thái chỉ đổi qua hồ sơ lắp đặt (duyệt / huỷ), không đổi tay.
    private static void assertNotInInstallation(LockerUnit locker) {
        if (isInstallationStatus(locker.getStatus())) {
            throw new BusinessException(
                    "LOCKER_INSTALLATION_OPEN",
                    "Tủ đang trong quy trình lắp đặt — duyệt hoặc huỷ hồ sơ lắp đặt thay vì đổi trạng thái tay",
                    HttpStatus.CONFLICT);
        }
    }

    /// Hồ sơ lắp đặt đổi trạng thái tủ (PLANNED → INSTALLING → COMMISSIONING → ACTIVE, hoặc khôi phục khi huỷ).
    @Transactional
    public void applyInstallationStatus(Long lockerId, String status) {
        LockerUnit locker =
                lockerRepository.findById(lockerId).orElseThrow(() -> new NotFoundException("Locker", lockerId));
        locker.setStatus(status);
        locker.setMaintenanceSource(null);
        lockerRepository.save(locker);
        publishLockerCatalogChanged(lockerId);
        publishLockerAvailabilityChanged(lockerId);
    }

    /// Thông báo in-app + push cho KTV về việc lắp đặt tủ.
    public void notifyInstallation(String eventType, Long technicianId, Long installationId, String message) {
        publishStaffNotification(eventType, technicianId, installationId, "LOCKER_INSTALLATION", message);
    }

    @Transactional(readOnly = true)
    public CellResponse findAvailableBox(Long lockerId, String size, String cellType) {
        assertLockerBookable(lockerId);
        String type = StringUtils.hasText(cellType) ? cellType.toUpperCase() : "STANDARD";
        Set<Long> doorOpen = doorOpenBoxIds(lockerId);
        if (!StringUtils.hasText(size)) {
            return firstAvailableBox(lockerId, type, null, doorOpen)
                    .map(this::toCell)
                    .orElseThrow(() -> new BusinessException("NO_AVAILABLE_BOX", "No available box matching criteria"));
        }
        // Exact size first; if unavailable, fall back to the next larger size
        // class instead of failing outright (a slightly bigger box still fits).
        String requested = size.toUpperCase();
        int startIndex = Math.max(0, SIZE_ORDER.indexOf(requested));
        for (int i = startIndex; i < SIZE_ORDER.size(); i++) {
            var found = firstAvailableBox(lockerId, type, SIZE_ORDER.get(i), doorOpen);
            if (found.isPresent()) {
                return toCell(found.get());
            }
        }
        throw new BusinessException("NO_AVAILABLE_BOX", "No available box matching criteria");
    }

    /// Ô trống đầu tiên (theo số ô) đúng loại/cỡ, bỏ qua ô đang mở cửa (F3-G26). Không có ô nào mở cửa thì
    /// dùng thẳng truy vấn cũ.
    private Optional<LockerBox> firstAvailableBox(Long lockerId, String cellType, String size, Set<Long> doorOpen) {
        Map<Long, String> heldStates = heldBoxStatesForLocker(lockerId);
        if (doorOpen.isEmpty() && heldStates.isEmpty()) {
            return size == null
                    ? boxRepository.findFirstByLockerIdAndStatusAndCellTypeAndActiveTrueOrderByBoxNumberAsc(
                            lockerId, "AVAILABLE", cellType)
                    : boxRepository.findFirstByLockerIdAndStatusAndCellTypeAndSizeAndActiveTrueOrderByBoxNumberAsc(
                            lockerId, "AVAILABLE", cellType, size);
        }
        return boxRepository.findByLockerIdAndStatusAndActiveTrue(lockerId, "AVAILABLE").stream()
                .filter(b -> !doorOpen.contains(b.getId()))
                .filter(b -> !heldStates.containsKey(b.getId()))
                .filter(b -> cellType.equalsIgnoreCase(b.getCellType()))
                .filter(b -> size == null || size.equalsIgnoreCase(b.getSize()))
                .min(Comparator.comparing(LockerBox::getBoxNumber, Comparator.nullsLast(Comparator.naturalOrder())));
    }

    @Transactional(readOnly = true)
    public LockerResponse getLocker(Long id) {
        return toStaffResponse(
                lockerRepository.findById(id).orElseThrow(() -> new NotFoundException("Locker", id)),
                new HashMap<>());
    }

    @Transactional(readOnly = true)
    public LockerBoxSummary getBox(Long id) {
        return toSummary(findBox(id));
    }

    @Transactional(readOnly = true)
    public List<LockerResponse> listLockers() {
        return toResponses(customerVisible(lockerRepository.findAll()), new HashMap<>());
    }

    /// Danh sách cho khách / kiosk: tủ đang lắp đặt chưa nghiệm thu thì chưa hiện.
    @Transactional(readOnly = true)
    public List<LockerResponse> listLockers(Long storeId) {
        return listLockers(storeId, null, null);
    }

    /// Như trên, thêm ẩn tủ demo khi admin tắt "Hiện tủ demo cho khách" (F3-G14) — trừ admin và
    /// tài khoản demo được phép.
    @Transactional(readOnly = true)
    public List<LockerResponse> listLockers(Long storeId, Long userId, String roles) {
        List<LockerUnit> lockers = customerVisible(
                storeId == null ? lockerRepository.findAll() : lockerRepository.findByStoreId(storeId));
        return toResponses(lockers.stream()
                .filter(locker -> rules == null || !rules.demoLockerHiddenFor(locker.getId(), userId, roles))
                .toList(), new HashMap<>());
    }

    /// order-service hỏi trước khi giữ ô cho đơn mới: tủ demo đã ẩn thì khách thường không đặt được.
    @Transactional(readOnly = true)
    public boolean lockerOpenToCustomer(Long lockerId, Long userId, String roles) {
        return rules == null || !rules.demoLockerHiddenFor(lockerId, userId, roles);
    }

    /// Lý do tủ không nhận đơn mới (null = nhận) — order-service chặn đơn gửi / thuê / drone theo lý do này.
    @Transactional(readOnly = true)
    public String orderPauseReasonOf(Long lockerId) {
        return lockerRepository.findById(lockerId).map(LockerService::orderPauseReason).orElse(null);
    }

    private static List<LockerUnit> customerVisible(List<LockerUnit> lockers) {
        return lockers.stream().filter(locker -> !isInstallationStatus(locker.getStatus())).toList();
    }

    /// Góc nhìn admin/KTV: kèm KTV phụ trách. `technicianId` ⇒ chỉ các tủ người đó phụ trách.
    @Transactional(readOnly = true)
    public List<LockerResponse> listLockersForStaff(Long storeId, Long technicianId) {
        List<LockerUnit> lockers;
        if (technicianId != null) {
            lockers = lockerRepository.findByAssignedTechnicianId(technicianId);
        } else {
            lockers = storeId == null ? lockerRepository.findAll() : lockerRepository.findByStoreId(storeId);
        }
        return toResponses(lockers, new HashMap<>());
    }

    @Transactional(readOnly = true)
    public LockerResponse getLockerForStaff(Long id) {
        LockerUnit locker = lockerRepository.findById(id).orElseThrow(() -> new NotFoundException("Locker", id));
        return toStaffResponse(locker, new HashMap<>());
    }

    @Transactional(readOnly = true)
    public List<LockerBoxSummary> listBoxes(Long lockerId) {
        Map<Long, String> heldStates = heldBoxStatesForLocker(lockerId);
        return boxRepository.findByLockerId(lockerId).stream()
                .map(b -> toSummary(b, heldStates))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<LockerBoxSummary> listAvailableBoxes(Long lockerId) {
        boolean bookable = lockerRepository.findById(lockerId).map(LockerService::acceptsNewOrders).orElse(true);
        if (!bookable) {
            return List.of();
        }
        Set<Long> doorOpen = doorOpenBoxIds(lockerId);
        Map<Long, String> heldStates = heldBoxStatesForLocker(lockerId);
        return boxRepository.findByLockerIdAndStatusAndActiveTrue(lockerId, "AVAILABLE").stream()
                .filter(b -> !doorOpen.contains(b.getId()))
                .filter(b -> !heldStates.containsKey(b.getId()))
                .map(this::toSummary)
                .toList();
    }

    @Transactional
    public LockerReportResponse report(Long lockerId, LockerReportRequest request) {
        return report(lockerId, request, null, null);
    }

    @Transactional
    public LockerReportResponse report(Long lockerId, LockerReportRequest request, Long headerUserId) {
        return report(lockerId, request, headerUserId, null);
    }

    /// Báo sự cố cấp tủ. `headerUserId` (từ JWT qua gateway) được ưu tiên hơn `userId` trong body.
    /// `blocking` (chỉ KTV tủ/ADMIN) đưa tủ vào MAINTENANCE tới khi phiếu đóng — khách không thể
    /// đưa cả tủ ra khỏi hoạt động.
    @Transactional
    public LockerReportResponse report(
            Long lockerId, LockerReportRequest request, Long headerUserId, String rolesHeader) {
        Long userId = headerUserId != null ? headerUserId : request.userId();
        if (userId == null) {
            throw new BusinessException("REPORTER_REQUIRED", "userId is required");
        }
        LockerUnit locker =
                lockerRepository.findById(lockerId).orElseThrow(() -> new NotFoundException("Locker", lockerId));
        List<String> roles = actorRoles(userId, rolesHeader);
        boolean technician = roles.contains(LOCKER_TECHNICIAN);
        boolean blocking = Boolean.TRUE.equals(request.blocking());
        if (blocking && !technician && !roles.contains("ADMIN")) {
            throw new BusinessException(
                    "BLOCKING_REPORT_FORBIDDEN", "Chỉ KTV tủ hoặc admin được báo sự cố ngưng cả tủ",
                    HttpStatus.FORBIDDEN);
        }
        if (blocking && technician && !roles.contains("ADMIN")
                && locker.getAssignedTechnicianId() != null
                && !Objects.equals(locker.getAssignedTechnicianId(), userId)) {
            throw new BusinessException(
                    "WHOLE_LOCKER_TECHNICIAN_MISMATCH",
                    "Tủ này đã giao cho KTV khác phụ trách — chỉ KTV phụ trách tủ hoặc Admin mới được ngưng cả tủ",
                    HttpStatus.FORBIDDEN);
        }
        boolean confirmed = isConfirmedReporter(userId, roles);
        if (request.boxId() != null && !confirmed) {
            assertBoxReportableByCustomer(request.boxId());
        }
        if (request.boxId() != null) {
            // Ô đã có phiếu mở (khách báo qua đơn, báo ở màn tủ, KTV tự báo) ⇒ gộp vào phiếu đó như
            // reportBoxFault, không mở phiếu thứ hai cho cùng một ô.
            Optional<LockerReport> open =
                    reportRepository.findFirstByBoxIdAndStatusInOrderByCreatedAtDesc(request.boxId(), OPEN_REPORT_STATUSES);
            if (open.isPresent() && Objects.equals(open.get().getLockerId(), lockerId)) {
                LockerReport existing = open.get();
                if (existing.getOrderId() == null) {
                    Long mergeOrderId = request.orderId();
                    String mergeOrderCode = request.orderCode();
                    if (mergeOrderId == null) {
                        ActiveBoxOrderDto active = getActiveOrderByBox(request.boxId());
                        mergeOrderId = active == null ? null : active.orderId();
                        mergeOrderCode = active == null ? null : active.orderCode();
                    }
                    if (mergeOrderId != null) {
                        existing.setOrderId(mergeOrderId);
                        existing.setOrderCode(mergeOrderCode);
                        reportRepository.save(existing);
                    }
                }
                String reason = StringUtils.hasText(request.description()) ? request.description() : request.title();
                mergeIntoOpenReport(existing, reason, userId, request.attachments());
                audit(reportEntry("REPORT_MERGED", existing).note(reason), userId, rolesHeader);
                // Người báo lần này có thể là chủ đồ (dừng phí từ bây giờ) hoặc KTV (xác nhận hỏng).
                faultBoxOfReport(existing, userId, LocalDateTime.now(), confirmed);
                return toReport(existing);
            }
        }
        LockerReport report = new LockerReport();
        report.setLockerId(lockerId);
        report.setCategory(request.boxId() != null ? ReportCategory.BOX : ReportCategory.LOCKER);
        report.setBoxId(request.boxId());
        report.setBlocksLocker(blocking);
        report.setTicketType(normalizeText(request.ticketType()));
        report.setUserId(userId);
        report.setTitle(request.title());
        report.setDescription(request.description());

        Long orderId = request.orderId();
        String orderCode = request.orderCode();
        if ((orderId == null || !StringUtils.hasText(orderCode)) && request.boxId() != null) {
            ActiveBoxOrderDto activeOrder = getActiveOrderByBox(request.boxId());
            if (activeOrder != null) {
                if (orderId == null) {
                    orderId = activeOrder.orderId();
                }
                if (!StringUtils.hasText(orderCode)) {
                    orderCode = activeOrder.orderCode();
                }
            }
        }
        report.setOrderId(orderId);
        report.setOrderCode(orderCode);

        applyRouting(report, locker, technician ? userId : null);
        LockerReport saved = reportRepository.save(report);
        attachmentService.attach(
                saved, AttachmentStage.REPORT, request.attachments(), userId, null,
                rules.reportPhotosPerRequestReporter());
        if (request.boxId() != null) {
            faultBoxOfReport(saved, userId, LocalDateTime.now(), confirmed);
        }
        if (blocking && "ACTIVE".equalsIgnoreCase(locker.getStatus())) {
            locker.setStatus("MAINTENANCE");
            locker.setMaintenanceSource(MAINTENANCE_SOURCE_TICKET);
            lockerRepository.save(locker);
            publishLockerAvailabilityChanged(locker.getId());
            publishLockerCatalogChanged(locker.getId());
        }
        String createdNote = saved.getTitle()
                + (StringUtils.hasText(saved.getDescription()) ? " — " + saved.getDescription() : "")
                + (blocking ? " [Ngưng cả tủ]" : "");
        audit(reportEntry("REPORT_CREATED", saved).change(null, saved.getStatus()).note(createdNote), userId, rolesHeader);
        notifyRouted(saved, locker);
        return toReport(saved);
    }

    @Transactional
    public LockerReportResponse resolveReport(Long reportId, Long userId) {
        return resolveReport(reportId, userId, null);
    }

    /// Admin đóng phiếu từ web — không bắt buộc ảnh nghiệm thu (có thể là phiếu trùng/nhầm),
    /// nhưng vẫn trả ô/bãi đáp/tủ về hoạt động như khi KTV hoàn tất.
    @Transactional
    public LockerReportResponse resolveReport(Long reportId, Long userId, ResolveReportRequest request) {
        return resolveReportAndClearFault(reportId, userId, request, true);
    }

    @Transactional(readOnly = true)
    public List<LockerReportResponse> myReports(Long userId) {
        return myReports(userId, null, null);
    }

    @Transactional(readOnly = true)
    public List<LockerReportResponse> myReports(Long userId, Long orderId, String orderCode) {
        if (orderId != null) {
            return toReports(reportRepository.findByUserIdAndOrderIdOrderByCreatedAtDesc(userId, orderId));
        }
        if (StringUtils.hasText(orderCode)) {
            return toReports(reportRepository.findByUserIdAndOrderCodeOrderByCreatedAtDesc(userId, orderCode));
        }
        return toReports(reportRepository.findByUserIdOrderByCreatedAtDesc(userId));
    }

    @Transactional(readOnly = true)
    public List<LockerReportResponse> allReports() {
        return toReports(reportRepository.findAllByOrderByCreatedAtDesc());
    }

    @Transactional(readOnly = true)
    public LockerReportResponse getReport(Long reportId) {
        return toReport(
                reportRepository.findById(reportId).orElseThrow(() -> new NotFoundException("LockerReport", reportId)));
    }

    @Transactional
    public void deleteReport(Long reportId, Long actorUserId, String reason) {
        String why = DeleteReason.require(reason);
        LockerReport report = reportRepository.findById(reportId)
                .orElseThrow(() -> new NotFoundException("LockerReport", reportId));
        doDeleteReport(report, actorUserId, why);
    }

    /// Xoá mềm (ADR-0009): phiếu, ảnh, nhật ký sửa chữa và đánh giá vẫn nằm trong DB kèm lý do, chỉ ẩn khỏi
    /// mọi danh sách (`@SQLRestriction` trên LockerReport). Phiếu đang mở thì trả ô/tủ/drone về như khi đóng phiếu.
    private void doDeleteReport(LockerReport report, Long actorUserId, String reason) {
        Long reportId = report.getId();
        if (OPEN_REPORT_STATUSES.contains(report.getStatus())) {
            restoreAssetsAfterClose(report);
        }

        // Biên bản kiểm tra và lịch không còn trỏ vào phiếu đã ẩn (lịch được sinh phiếu mới ở lần kiểm tra sau).
        for (MaintenanceInspectionLog log : inspectionLogRepository.findByCreatedReportId(reportId)) {
            log.setCreatedReportId(null);
            inspectionLogRepository.save(log);
        }
        for (MaintenanceInspectionLog log : inspectionLogRepository.findByAdminCreatedReportId(reportId)) {
            log.setAdminCreatedReportId(null);
            inspectionLogRepository.save(log);
        }
        for (MaintenanceInspectionLog log : inspectionLogRepository.findByEscalatedReportId(reportId)) {
            log.setEscalatedReportId(null);
            inspectionLogRepository.save(log);
        }
        for (MaintenanceSchedule schedule : scheduleRepository.findByPendingReportId(reportId)) {
            schedule.setPendingReportId(null);
            scheduleRepository.save(schedule);
        }

        report.setDeletedAt(LocalDateTime.now());
        report.setDeletedBy(actorUserId);
        report.setDeletedReason(reason);
        reportRepository.save(report);
    }

    @Transactional
    public int deleteReportsBatch(BatchDeleteReportsRequest request, Long actorUserId) {
        String why = DeleteReason.require(request == null ? null : request.reason());
        List<LockerReport> targetReports;
        boolean isAll = request != null && Boolean.TRUE.equals(request.deleteAll());
        String category = request != null ? request.category() : null;

        if (isAll) {
            targetReports = reportRepository.findAll();
        } else if (request != null && request.reportIds() != null && !request.reportIds().isEmpty()) {
            targetReports = reportRepository.findAllById(request.reportIds());
        } else {
            return 0;
        }

        if (StringUtils.hasText(category)) {
            if ("DRONE".equalsIgnoreCase(category)) {
                targetReports = targetReports.stream()
                        .filter(r -> "DRONE".equalsIgnoreCase(r.getCategory()) || r.getDroneUnitId() != null)
                        .toList();
            } else if ("LOCKER".equalsIgnoreCase(category) || "KIOSK".equalsIgnoreCase(category)) {
                targetReports = targetReports.stream()
                        .filter(r -> !"DRONE".equalsIgnoreCase(r.getCategory()) && r.getDroneUnitId() == null)
                        .toList();
            }
        }

        if (targetReports.isEmpty()) {
            return 0;
        }

        for (LockerReport report : targetReports) {
            doDeleteReport(report, actorUserId, why);
        }

        return targetReports.size();
    }

    @Transactional(readOnly = true)
    public List<LockerStatsResponse> stats(Long storeId) {
        return lockerRepository.findAll().stream()
                .filter(locker -> storeId == null || storeId.equals(locker.getStoreId()))
                .map(this::toStats)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<FaultCellResponse> openFaults() {
        return java.util.stream.Stream.concat(
                        boxRepository.findByStatusAndActiveTrueOrderByLockerIdAscBoxNumberAsc("FAULT").stream(),
                        boxRepository.findByStatusAndActiveTrueOrderByLockerIdAscBoxNumberAsc(PENDING_CHECK).stream())
                .map(box -> {
                    LockerUnit locker = lockerRepository.findById(box.getLockerId()).orElse(null);
                    Long reportId =
                            reportRepository
                                    .findFirstByBoxIdAndStatusInOrderByCreatedAtDesc(box.getId(), OPEN_REPORT_STATUSES)
                                    .map(LockerReport::getId)
                                    .orElse(null);
                    return new FaultCellResponse(
                            box.getLockerId(),
                            locker == null ? null : locker.getCode(),
                            locker == null ? null : locker.getName(),
                            locker == null ? null : locker.getAddress(),
                            locker == null ? null : locker.getLatitude(),
                            locker == null ? null : locker.getLongitude(),
                            box.getId(),
                            box.getBoxNumber(),
                            box.getCellType(),
                            box.getRowIndex(),
                            box.getColIndex(),
                            box.getFaultReason(),
                            reportId);
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public List<LockerReportResponse> openReports() {
        return toReports(reportRepository.findByStatusInOrderByCreatedAtDesc(OPEN_REPORT_STATUSES));
    }

    /** Phiếu mở chỉ thuộc mảng tủ/Kiosk; loại bỏ phiếu sự cố Drone (WF04-041 / BUG-WF04-02). */
    @Transactional(readOnly = true)
    public List<LockerReportResponse> openKioskReports() {
        List<LockerReport> reports = reportRepository.findByStatusInOrderByCreatedAtDesc(OPEN_REPORT_STATUSES).stream()
                .filter(report -> !isDroneReport(report))
                .toList();
        return toReports(reports);
    }

    @Transactional(readOnly = true)
    public List<LockerReportResponse> assignedKioskReports(Long userId) {
        List<LockerReport> reports = reportRepository.findByAssignedToUserIdOrderByCreatedAtDesc(userId).stream()
                .filter(report -> !isDroneReport(report))
                .sorted(Comparator.comparing(
                        (LockerReport r) -> r.getAssignedAt() != null ? r.getAssignedAt() : r.getCreatedAt(),
                        Comparator.nullsLast(Comparator.reverseOrder())
                ).thenComparing(LockerReport::getId, Comparator.reverseOrder()))
                .toList();
        return toReports(reports);
    }

    @Transactional(readOnly = true)
    public List<LockerReportResponse> routedKioskReports(Long userId) {
        if (userId != null && !onDuty(userId)) {
            return List.of();
        }
        List<LockerReport> reports = reportRepository.findByRoutedToUserIdAndStatusOrderByCreatedAtDesc(userId, "OPEN")
                .stream()
                .filter(report -> !isDroneReport(report))
                .toList();
        return toReports(reports);
    }

    /** Guard dùng chung cho mọi endpoint /api/locker-technician/reports/{id}* — chặn KTV tủ thao tác phiếu Drone. */
    @Transactional(readOnly = true)
    public void assertKioskReport(Long reportId) {
        LockerReport report = reportRepository.findById(reportId)
                .orElseThrow(() -> new NotFoundException("LockerReport", reportId));
        if (isDroneReport(report)) {
            throw new BusinessException(
                    "LOCKER_REPORT_REQUIRED",
                    "Phiếu này thuộc đội kỹ thuật Drone — KTV tủ không thể thao tác",
                    HttpStatus.FORBIDDEN);
        }
    }

    @Transactional(readOnly = true)
    public LockerReportResponse getKioskReport(Long reportId) {
        assertKioskReport(reportId);
        return getReport(reportId);
    }

    @Transactional
    public LockerReportResponse claimKioskReport(Long reportId, Long userId) {
        assertKioskReport(reportId);
        return claimReport(reportId, userId);
    }

    @Transactional
    public LockerReportResponse resolveKioskReport(
            Long reportId, Long userId, ResolveReportRequest request, boolean admin) {
        assertKioskReport(reportId);
        return resolveReportAndClearFault(reportId, userId, request, admin);
    }

    @Transactional(readOnly = true)
    public List<LockerReportResponse> assignedReports(Long userId) {
        return reportRepository.findByAssignedToUserIdOrderByCreatedAtDesc(userId).stream()
                .sorted(Comparator.comparing(
                        (LockerReport r) -> r.getAssignedAt() != null ? r.getAssignedAt() : r.getCreatedAt(),
                        Comparator.nullsLast(Comparator.reverseOrder())
                ).thenComparing(LockerReport::getId, Comparator.reverseOrder()))
                .map(this::toReport)
                .toList();
    }

    /** Phiếu sự cố chỉ thuộc đội Drone; không lẫn sự cố tủ/Kiosk. */
    @Transactional(readOnly = true)
    public List<LockerReportResponse> allDroneReports() {
        List<LockerReport> reports = reportRepository.findAllByOrderByCreatedAtDesc().stream()
                .filter(this::isDroneReport)
                .toList();
        return toReports(reports);
    }

    @Transactional(readOnly = true)
    public List<LockerReportResponse> assignedDroneReports(Long userId) {
        List<LockerReport> reports = reportRepository.findByAssignedToUserIdOrderByCreatedAtDesc(userId).stream()
                .filter(this::isDroneReport)
                .sorted(Comparator.comparing(
                        (LockerReport r) -> r.getAssignedAt() != null ? r.getAssignedAt() : r.getCreatedAt(),
                        Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(LockerReport::getId, Comparator.reverseOrder()))
                .toList();
        return toReports(reports);
    }

    /** OPEN được định tuyến riêng cho KTV Drone hoặc broadcast cho toàn bộ đội Drone. */
    @Transactional(readOnly = true)
    public List<LockerReportResponse> routedDroneReports(Long userId) {
        if (userId != null && !onDuty(userId)) {
            return List.of();
        }
        List<LockerReport> reports = reportRepository.findByStatusInOrderByCreatedAtDesc(List.of("OPEN")).stream()
                .filter(this::isDroneReport)
                .filter(report -> report.getRoutedToUserId() == null || Objects.equals(report.getRoutedToUserId(), userId))
                .toList();
        return toReports(reports);
    }

    /**
     * Danh sách sự cố hiển thị cho KTV Drone theo đúng phân công và phụ trách:
     * 1. Sự cố đã có người nhận: CHỈ hiển thị cho người đó.
     * 2. Sự cố mới / chưa ai nhận:
     *    - Drone có KTV phụ trách: CHỈ hiển thị cho KTV phụ trách drone đó xem và nhận việc.
     *    - Drone chưa có KTV phụ trách: hiển thị cho tất cả KTV drone trong danh sách chờ nhận.
     */
    @Transactional(readOnly = true)
    public List<LockerReportResponse> visibleDroneReportsForTechnician(Long userId) {
        return allDroneReports().stream()
                .filter(report -> {
                    if (report.assignedToUserId() != null) {
                        return Objects.equals(report.assignedToUserId(), userId);
                    }
                    if (report.routedToUserId() != null) {
                        return Objects.equals(report.routedToUserId(), userId);
                    }
                    return true;
                })
                .toList();
    }

    /**
     * Danh sách sự cố Kiosk hiển thị cho KTV Kiosk theo đúng phân công và phụ trách:
     * 1. Phiếu đã có người nhận: CHỈ hiển thị cho người đó.
     * 2. Phiếu mới (OPEN) chưa ai nhận:
     *    - Kiosk có KTV phụ trách đang trực: CHỈ KTV phụ trách đó thấy và nhận.
     *    - Kiosk chưa gán KTV / KTV ngoài ca (routedToUserId == null): mở cho mọi KTV Kiosk thấy và nhận.
     */
    @Transactional(readOnly = true)
    public List<LockerReportResponse> visibleKioskReportsForTechnician(Long userId) {
        List<LockerReport> reports = reportRepository.findAllByOrderByCreatedAtDesc().stream()
                .filter(report -> !isDroneReport(report))
                .toList();
        return toReports(reports).stream()
                .filter(report -> {
                    if (report.assignedToUserId() != null) {
                        return Objects.equals(report.assignedToUserId(), userId);
                    }
                    if (report.routedToUserId() != null) {
                        return Objects.equals(report.routedToUserId(), userId);
                    }
                    return true;
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public LockerReportResponse getDroneReport(Long reportId) {
        return toReport(requireDroneReport(reportId));
    }

    @Transactional
    public LockerReportResponse claimDroneReport(Long reportId, Long userId) {
        requireDroneReport(reportId);
        return claimReport(reportId, userId);
    }

    @Transactional
    public LockerReportResponse resolveDroneReport(
            Long reportId, Long userId, ResolveReportRequest request, boolean admin) {
        requireDroneReport(reportId);
        return resolveReportAndClearFault(reportId, userId, request, admin);
    }

    /** Guard dùng chung cho các endpoint ảnh/nhật ký của đội Drone. */
    @Transactional(readOnly = true)
    public void assertDroneReport(Long reportId) {
        requireDroneReport(reportId);
    }

    private LockerReport requireDroneReport(Long reportId) {
        LockerReport report = reportRepository.findById(reportId)
                .orElseThrow(() -> new NotFoundException("LockerReport", reportId));
        if (!isDroneReport(report)) {
            throw new BusinessException("DRONE_REPORT_REQUIRED", "Phiếu này không thuộc đội kỹ thuật Drone");
        }
        return report;
    }

    private boolean isDroneReport(LockerReport report) {
        // Legacy drone reports predate the DRONE category. The drone-unit link
        // remains the canonical relationship for those reports.
        return ReportCategory.DRONE.equals(report.getCategory())
                || report.getDroneUnitId() != null;
    }

    /// Phiếu OPEN đang được định tuyến cho KTV (tủ người đó phụ trách), chờ nhận.
    /// KTV ngoài ca không nhận phiếu định tuyến riêng.
    @Transactional(readOnly = true)
    public List<LockerReportResponse> routedReports(Long userId) {
        if (userId != null && !onDuty(userId)) {
            return List.of();
        }
        return toReports(reportRepository.findByRoutedToUserIdAndStatusOrderByCreatedAtDesc(userId, "OPEN"));
    }

    @Transactional
    public LockerReportResponse claimReport(Long reportId, Long userId) {
        LockerReport report =
                reportRepository.findById(reportId).orElseThrow(() -> new NotFoundException("LockerReport", reportId));
        if (!"OPEN".equals(report.getStatus())) {
            throw new com.huynqb.laundrylocker.common.exception.BusinessException(
                    "REPORT_NOT_CLAIMABLE", "Phiếu không còn ở trạng thái chờ tiếp nhận");
        }
        if (report.getRoutedToUserId() != null && !Objects.equals(report.getRoutedToUserId(), userId)) {
            throw new BusinessException(
                    "REPORT_ROUTED_TO_OTHER",
                    "Phiếu này đang được định tuyến riêng cho KTV phụ trách thiết bị",
                    HttpStatus.FORBIDDEN);
        }
        if (userId == null || !onDuty(userId)) {
            throw new BusinessException(
                    "TECHNICIAN_OFF_DUTY",
                    "Kỹ thuật viên đang ngoài ca trực. Vui lòng bật Vào ca trước khi nhận việc.",
                    HttpStatus.CONFLICT);
        }
        // Kiểm tra chế tài vi phạm SLA: KTV đang giữ từ N phiếu trễ hạn trở lên (admin cấu hình) thì chặn nhận việc mới
        int slaHours = rules.slaHours();
        long overdueCount = reportRepository.findByAssignedToUserIdOrderByCreatedAtDesc(userId).stream()
                .filter(r -> "IN_PROGRESS".equalsIgnoreCase(r.getStatus()))
                .filter(r -> {
                    LocalDateTime due = r.getSlaDueAt();
                    if (due == null && r.getCreatedAt() != null) {
                        due = r.getCreatedAt().plusHours(slaHours);
                    }
                    return due != null && java.time.LocalDateTime.now().isAfter(due);
                })
                .count();
        if (overdueCount >= rules.technicianClaimBlockOverdue()) {
            throw new com.huynqb.laundrylocker.common.exception.BusinessException(
                    "TECHNICIAN_SLA_RESTRICTED",
                    "Kỹ thuật viên đang có " + overdueCount + " sự cố trễ hạn SLA. Vui lòng xử lý dứt điểm các ca tồn đọng trước khi nhận việc mới.");
        }

        report.setStatus("IN_PROGRESS");
        report.setAssignedToUserId(userId);
        report.setAssignedAt(java.time.LocalDateTime.now());
        LockerReport saved = reportRepository.save(report);
        audit(reportEntry("REPORT_CLAIMED", saved).change("OPEN", "IN_PROGRESS").note(saved.getTitle()), userId, null);
        publishReportNotification(saved, DomainEventNames.LOCKER_REPORT_CLAIMED,
                "đang được đội bảo trì xử lý");
        return toReport(saved);
    }

    static boolean isStorageRetrieval(LockerReport report) {
        return report != null && TICKET_TYPE_STORAGE_RETRIEVAL.equalsIgnoreCase(report.getTicketType());
    }

    /// Đơn quá hạn lấy hàng quá lâu ⇒ giao phiếu "mang đồ quá hạn về kho" cho KTV phụ trách tủ, kèm mã OTP mở ô
    /// (`accessCode`, nhập trên màn hình tủ). Hạn phiếu và hạn mã là `storage-retrieval-sla-hours` (mặc định 12
    /// giờ); trễ hạn bị tính vào chế tài KTV (cảnh báo, hạn chế, đình chỉ) như phiếu sự cố. Tủ chưa có KTV phụ
    /// trách ⇒ phiếu chờ mọi KTV tủ nhận. Gọi lại cho cùng đơn trả về phiếu đang mở.
    @Transactional
    public LockerReportResponse createStorageRetrievalTask(StorageRetrievalTaskRequest request) {
        Optional<LockerReport> existing = reportRepository.findFirstByOrderIdAndTicketTypeAndStatusInOrderByCreatedAtDesc(
                request.orderId(), TICKET_TYPE_STORAGE_RETRIEVAL, OPEN_REPORT_STATUSES);
        if (existing.isPresent()) {
            LockerReport open = existing.get();
            if (StringUtils.hasText(request.accessCode()) && open.getRetrievedAt() == null) {
                open.setRetrievalCode(request.accessCode().trim());
                open.setRetrievalCodeExpiresAt(open.getSlaDueAt());
                reportRepository.save(open);
            }
            return toReport(open);
        }
        LockerUnit locker = lockerRepository.findById(request.lockerId())
                .orElseThrow(() -> new NotFoundException("Locker", request.lockerId()));
        Integer boxNumber = request.boxNumber() != null
                ? request.boxNumber()
                : boxRepository.findById(request.boxId()).map(LockerBox::getBoxNumber).orElse(null);
        String code = StringUtils.hasText(request.orderCode()) ? request.orderCode().trim() : "#" + request.orderId();
        String store = StringUtils.hasText(request.storeName()) ? request.storeName().trim() : "cửa hàng của tủ";
        LocalDateTime now = LocalDateTime.now();

        LockerReport report = new LockerReport();
        report.setLockerId(locker.getId());
        report.setCategory(ReportCategory.BOX);
        report.setBoxId(request.boxId());
        report.setTicketType(TICKET_TYPE_STORAGE_RETRIEVAL);
        report.setUserId(0L);
        report.setOrderId(request.orderId());
        report.setOrderCode(code);
        report.setTitle("Mang đồ quá hạn về kho — đơn " + code + (boxNumber != null ? ", ô số " + boxNumber : ""));
        StringBuilder description = new StringBuilder("Đơn ").append(code)
                .append(" đã quá hạn lấy hàng và chuyển sang lưu kho; khách không mở ô này được nữa. ")
                .append("Nhập mã OTP của phiếu trên màn hình tủ để mở ô, lấy đồ ra, chụp ảnh và bấm \"Đã lấy hàng\"; ")
                .append("mang về kho tại quầy ").append(store);
        if (StringUtils.hasText(request.storeAddress())) {
            description.append(" (").append(request.storeAddress().trim()).append(')');
        }
        description.append(", chụp ảnh và bấm \"Đã cho vào kho\".");
        if (StringUtils.hasText(request.note())) {
            description.append(' ').append(request.note().trim());
        }
        report.setDescription(description.toString());
        report.setSlaDueAt(now.plusHours(rules.storageRetrievalSlaHours()));
        if (StringUtils.hasText(request.accessCode())) {
            report.setRetrievalCode(request.accessCode().trim());
            report.setRetrievalCodeExpiresAt(report.getSlaDueAt());
        }
        Long technicianId = locker.getAssignedTechnicianId();
        if (technicianId != null) {
            report.setAssignedToUserId(technicianId);
            report.setAssignedAt(now);
            report.setStatus("IN_PROGRESS");
        }
        report.setRoutedToUserId(technicianId);
        LockerReport saved = reportRepository.save(report);
        audit(reportEntry("REPORT_CREATED", saved).change(null, saved.getStatus()).note(saved.getTitle()), null, "SYSTEM");
        if (technicianId != null) {
            notifyStorageRetrievalAssignee(saved, technicianId, locker, store, boxNumber);
        } else {
            notifyRouted(saved, locker);
        }
        return toReport(saved);
    }

    private void notifyStorageRetrievalAssignee(
            LockerReport report, Long technicianId, LockerUnit locker, String store, Integer boxNumber) {
        publishStaffNotification(
                DomainEventNames.LOCKER_REPORT_ASSIGNED, technicianId, report.getId(), "LOCKER_REPORT",
                "Việc mới: mang đồ quá hạn về kho",
                "Phiếu RPT-" + report.getId() + ": lấy đồ của đơn " + report.getOrderCode()
                        + (boxNumber != null ? " ở ô số " + boxNumber : "")
                        + (locker != null ? " tại tủ " + locker.getName() : "")
                        + (store != null ? " và mang về kho tại quầy " + store : "")
                        + " trong " + rules.storageRetrievalSlaHours() + " giờ. Mã mở ô xem trong phiếu.");
    }

    private LockerReport storageRetrievalOf(Long reportId) {
        LockerReport report =
                reportRepository.findById(reportId).orElseThrow(() -> new NotFoundException("LockerReport", reportId));
        if (!isStorageRetrieval(report)) {
            throw new BusinessException(
                    "REPORT_NOT_STORAGE_RETRIEVAL", "Phiếu này không phải việc mang đồ quá hạn về kho",
                    HttpStatus.CONFLICT);
        }
        assertNotResolved(report);
        return report;
    }

    private static void assertStorageRetrievalAssignee(LockerReport report, Long userId, boolean admin, String action) {
        if (admin) {
            return;
        }
        assertInProgress(report, "Nhận việc trước khi " + action);
        if (userId == null || !userId.equals(report.getAssignedToUserId())) {
            throw new BusinessException(
                    "REPORT_NOT_ASSIGNED", "Chỉ KTV đang được giao phiếu mới " + action, HttpStatus.FORBIDDEN);
        }
    }

    /// Bước 1 — KTV đã lấy đồ ra khỏi ô (bắt buộc ảnh): ô về AVAILABLE, mã OTP hết hiệu lực, đơn sang "Đang mang
    /// về kho". Phiếu vẫn mở tới khi KTV bấm "Đã cho vào kho". order-service lỗi ⇒ huỷ cả thao tác.
    @Transactional
    public LockerReportResponse completeStorageRetrieval(
            Long reportId, Long userId, StorageRetrievedRequest request, boolean admin) {
        LockerReport report = storageRetrievalOf(reportId);
        assertStorageRetrievalAssignee(report, userId, admin, "xác nhận đã lấy hàng");
        if (report.getRetrievedAt() != null) {
            return toReport(report);
        }
        String note = request != null && StringUtils.hasText(request.note()) ? request.note().trim() : null;
        if (request != null && request.attachments() != null && !request.attachments().isEmpty()) {
            attachmentService.addByStaff(
                    report.getId(), AttachmentStage.PROGRESS.name(),
                    "[ĐÃ LẤY HÀNG] " + (note != null ? note : "Ảnh đồ đã lấy ra khỏi ô"),
                    request.attachments(), userId, admin);
        }
        if (!attachmentService.hasStage(report.getId(), AttachmentStage.PROGRESS)) {
            throw new BusinessException(
                    "STORAGE_RETRIEVAL_PHOTO_REQUIRED",
                    "Chụp ít nhất một ảnh đồ đã lấy ra khỏi ô trước khi xác nhận");
        }
        if (report.getBoxId() != null) {
            releaseBox(report.getBoxId());
        }
        report.setRetrievedAt(LocalDateTime.now());
        report.setRetrievalCode(null);
        report.setTransferRequestedAt(null);
        report.setTransferRequestedBy(null);
        report.setTransferReason(null);
        LockerReport saved = reportRepository.save(report);
        audit(reportEntry("STORAGE_RETRIEVED", saved)
                .note("Đã lấy hàng ra khỏi ô, đang mang về kho" + (note != null ? " — " + note : "")),
                userId, admin ? "ADMIN" : null);
        if (saved.getOrderId() != null) {
            orderClient.storageRetrieved(saved.getOrderId(), new StorageRetrievedNotice(userId, saved.getId()));
        }
        return toReport(saved);
    }

    /// Bước 2 — KTV đã cho đồ vào kho tại quầy (bắt buộc ảnh): phiếu RESOLVED, đơn sang "Chờ xác nhận lưu kho";
    /// admin bấm "Xác nhận đã lưu kho" trên web.
    @Transactional
    public LockerReportResponse completeStorageDelivery(
            Long reportId, Long userId, StorageRetrievedRequest request, boolean admin) {
        LockerReport report = storageRetrievalOf(reportId);
        assertStorageRetrievalAssignee(report, userId, admin, "xác nhận đã cho vào kho");
        if (report.getRetrievedAt() == null) {
            throw new BusinessException(
                    "STORAGE_NOT_RETRIEVED", "Bấm \"Đã lấy hàng\" sau khi lấy đồ ra khỏi ô trước", HttpStatus.CONFLICT);
        }
        String note = request != null && StringUtils.hasText(request.note()) ? request.note().trim() : null;
        if (request != null && request.attachments() != null && !request.attachments().isEmpty()) {
            attachmentService.addByStaff(
                    report.getId(), AttachmentStage.RESOLUTION.name(),
                    "[ĐÃ CHO VÀO KHO] " + (note != null ? note : "Ảnh đồ đã cho vào kho"),
                    request.attachments(), userId, admin);
        }
        if (!attachmentService.hasStage(report.getId(), AttachmentStage.RESOLUTION)) {
            throw new BusinessException(
                    "STORAGE_DELIVERY_PHOTO_REQUIRED", "Chụp ít nhất một ảnh đồ đã cho vào kho trước khi xác nhận");
        }
        String previousStatus = report.getStatus();
        report.setStatus("RESOLVED");
        report.setResolvedByUserId(userId);
        report.setResolvedAt(LocalDateTime.now());
        LockerReport saved = reportRepository.save(report);
        audit(reportEntry("REPORT_RESOLVED", saved)
                .change(previousStatus, "RESOLVED")
                .note("Đã cho đồ vào kho tại quầy" + (note != null ? " — " + note : "")),
                userId, admin ? "ADMIN" : null);
        if (saved.getOrderId() != null) {
            orderClient.storageDelivered(saved.getOrderId(), new StorageRetrievedNotice(userId, saved.getId()));
        }
        return toReport(saved);
    }

    /// KTV đang giữ phiếu xin chuyển giao (nghỉ, bận) — chỉ trước khi lấy đồ ra. Báo admin duyệt; phiếu vẫn tính
    /// hạn cho KTV hiện tại tới khi admin giao người khác.
    @Transactional
    public LockerReportResponse requestStorageRetrievalTransfer(Long reportId, Long userId, String reason) {
        LockerReport report = storageRetrievalOf(reportId);
        assertStorageRetrievalAssignee(report, userId, false, "xin chuyển giao");
        if (report.getRetrievedAt() != null) {
            throw new BusinessException(
                    "STORAGE_ALREADY_RETRIEVED", "Đã lấy đồ ra khỏi ô — hãy mang đồ về kho", HttpStatus.CONFLICT);
        }
        report.setTransferRequestedAt(LocalDateTime.now());
        report.setTransferRequestedBy(userId);
        report.setTransferReason(reason == null ? null : reason.trim());
        LockerReport saved = reportRepository.save(report);
        audit(reportEntry("STORAGE_TRANSFER_REQUESTED", saved).note(saved.getTransferReason()), userId, null);
        String message = "KTV xin chuyển giao phiếu RPT-" + saved.getId() + " (mang đồ quá hạn về kho, đơn "
                + saved.getOrderCode() + "): " + saved.getTransferReason() + ". Vào Đồ lưu kho để giao KTV khác.";
        for (Long adminId : technicianIds("ADMIN")) {
            publishStaffNotification(DomainEventNames.LOCKER_REPORT_ASSIGNED, adminId, saved.getId(), "LOCKER_REPORT",
                    "KTV xin chuyển giao việc mang đồ về kho", message);
        }
        return toReport(saved);
    }

    /// Admin giao phiếu cho KTV khác (duyệt chuyển giao hoặc KTV vắng): hạn mới tính lại từ bây giờ, mã OTP cũ
    /// bị huỷ và cấp mã mới cho người nhận việc.
    @Transactional
    public LockerReportResponse assignStorageRetrieval(Long reportId, Long technicianId, Long adminId) {
        LockerReport report = storageRetrievalOf(reportId);
        if (report.getRetrievedAt() != null) {
            throw new BusinessException(
                    "STORAGE_ALREADY_RETRIEVED", "KTV đã lấy đồ ra khỏi ô, không đổi người được nữa", HttpStatus.CONFLICT);
        }
        requireTechnician(technicianId, LOCKER_TECHNICIAN);
        LocalDateTime now = LocalDateTime.now();
        Long previous = report.getAssignedToUserId();
        report.setAssignedToUserId(technicianId);
        report.setAssignedAt(now);
        report.setRoutedToUserId(technicianId);
        report.setStatus("IN_PROGRESS");
        report.setSlaDueAt(now.plusHours(rules.storageRetrievalSlaHours()));
        report.setTransferRequestedAt(null);
        report.setTransferRequestedBy(null);
        report.setTransferReason(null);
        renewRetrievalCode(report);
        LockerReport saved = reportRepository.save(report);
        audit(reportEntry("REPORT_ASSIGNED", saved)
                .change(previous == null ? null : String.valueOf(previous), String.valueOf(technicianId))
                .note("Giao lại việc mang đồ quá hạn về kho"), adminId, "ADMIN");
        LockerUnit locker = lockerRepository.findById(saved.getLockerId()).orElse(null);
        notifyStorageRetrievalAssignee(saved, technicianId, locker, null,
                saved.getBoxId() == null ? null
                        : boxRepository.findById(saved.getBoxId()).map(LockerBox::getBoxNumber).orElse(null));
        if (previous != null && !previous.equals(technicianId)) {
            publishStaffNotification(DomainEventNames.LOCKER_REPORT_ASSIGNED, previous, saved.getId(), "LOCKER_REPORT",
                    "Đã chuyển giao việc", "Phiếu RPT-" + saved.getId() + " đã được giao cho KTV khác.");
        }
        return toReport(saved);
    }

    /// KTV xin mã OTP mới khi mã cũ hết hạn (chưa lấy đồ ra). Hạn phiếu không đổi — trễ vẫn tính chế tài.
    @Transactional
    public LockerReportResponse renewStorageRetrievalCode(Long reportId, Long userId, boolean admin) {
        LockerReport report = storageRetrievalOf(reportId);
        assertStorageRetrievalAssignee(report, userId, admin, "xin mã mở ô mới");
        if (report.getRetrievedAt() != null) {
            throw new BusinessException(
                    "STORAGE_ALREADY_RETRIEVED", "Đã lấy đồ ra khỏi ô — không cần mã mở ô nữa", HttpStatus.CONFLICT);
        }
        renewRetrievalCode(report);
        LockerReport saved = reportRepository.save(report);
        audit(reportEntry("STORAGE_CODE_RENEWED", saved).note("Cấp mã mở ô mới"), userId, admin ? "ADMIN" : null);
        return toReport(saved);
    }

    /// Mã mới bên order-service (mã mở ô của đơn), hiệu lực `storage-retrieval-sla-hours` giờ từ bây giờ.
    private void renewRetrievalCode(LockerReport report) {
        if (report.getOrderId() == null) {
            return;
        }
        LocalDateTime expiresAt = LocalDateTime.now().plusHours(rules.storageRetrievalSlaHours());
        var response = orderClient.renewStorageRetrievalCode(report.getOrderId(), new StorageRetrievalCodeRenewal(expiresAt));
        Object code = response == null || response.data() == null ? null : response.data().get("code");
        if (code == null) {
            throw new BusinessException("STORAGE_CODE_UNAVAILABLE", "Không cấp được mã mở ô mới, thử lại sau",
                    HttpStatus.SERVICE_UNAVAILABLE);
        }
        report.setRetrievalCode(String.valueOf(code));
        report.setRetrievalCodeExpiresAt(expiresAt);
    }

    private static void assertNotStorageRetrieval(LockerReport report) {
        if (isStorageRetrieval(report)) {
            throw new BusinessException(
                    "STORAGE_RETRIEVAL_USE_DEDICATED_ACTION",
                    "Phiếu mang đồ quá hạn về kho chỉ hoàn tất bằng \"Đã lấy hàng\" rồi \"Đã cho vào kho\"",
                    HttpStatus.CONFLICT);
        }
    }

    /// Admin chủ động phân công một phiếu sự cố cho kỹ thuật viên đúng mảng (phiếu drone ⇒ KTV drone).
    @Transactional
    public LockerReportResponse assignReport(Long reportId, Long technicianId) {
        LockerReport report =
                reportRepository.findById(reportId).orElseThrow(() -> new NotFoundException("LockerReport", reportId));
        assertNotResolved(report);
        if (isStorageRetrieval(report)) {
            // Giao lại việc mang đồ về kho: hạn mới, mã OTP mới cho người nhận việc.
            return assignStorageRetrieval(reportId, technicianId, null);
        }
        requireTechnician(technicianId, isDroneReport(report) ? DRONE_TECHNICIAN : LOCKER_TECHNICIAN);
        report.setStatus("IN_PROGRESS");
        report.setAssignedToUserId(technicianId);
        report.setAssignedAt(java.time.LocalDateTime.now());
        LockerReport saved = reportRepository.save(report);
        publishReportNotification(saved, DomainEventNames.LOCKER_REPORT_CLAIMED,
                "đang được đội bảo trì xử lý");
        if (isDroneReport(saved)) {
            publishStaffNotification(
                    DRONE_REPORT_ASSIGNED, technicianId, saved.getId(), DRONE_REPORT_REFERENCE,
                    "Admin giao cho bạn phiếu RPT-" + saved.getId() + " — " + saved.getTitle()
                            + " (drone " + droneLabel(saved.getDroneUnitId()) + ").");
        } else {
            publishStaffNotification(
                    DomainEventNames.LOCKER_REPORT_ASSIGNED, technicianId, saved.getId(), "LOCKER_REPORT",
                    "Admin giao cho bạn phiếu RPT-" + saved.getId() + " — " + saved.getTitle()
                            + " tại tủ " + lockerLabel(saved.getLockerId()) + ".");
        }
        return toReport(saved);
    }

    /// Admin thu hồi phân công phiếu sự cố (chuyển lại về OPEN để giao cho KTV khác)
    @Transactional
    public LockerReportResponse unassignReport(Long reportId) {
        LockerReport report =
                reportRepository.findById(reportId).orElseThrow(() -> new NotFoundException("LockerReport", reportId));
        assertNotResolved(report);
        if (!"IN_PROGRESS".equalsIgnoreCase(report.getStatus()) || report.getAssignedToUserId() == null) {
            throw new BusinessException("REPORT_NOT_CLAIMED", "Phiếu đang ở hàng chờ, chưa có KTV nhận", HttpStatus.CONFLICT);
        }
        report.setStatus("OPEN");
        report.setAssignedToUserId(null);
        report.setAssignedAt(null);
        return toReport(reportRepository.save(report));
    }

    /// KTV đang giữ phiếu trả phiếu về hàng chờ (OPEN, bỏ người được giao) kèm lý do. Phiếu được định
    /// tuyến lại như lúc tạo (KTV phụ trách tủ / drone) nhưng không về lại chính người vừa trả; ghi một
    /// dòng nhật ký và báo các KTV có thể nhận.
    @Transactional
    public LockerReportResponse releaseReport(Long reportId, Long actorUserId, String reason, boolean admin) {
        LockerReport report =
                reportRepository.findById(reportId).orElseThrow(() -> new NotFoundException("LockerReport", reportId));
        assertNotResolved(report);
        if (!admin && isStorageRetrieval(report)) {
            throw new BusinessException(
                    "STORAGE_RETRIEVAL_USE_TRANSFER",
                    "Không trả phiếu mang đồ về kho — bấm \"Xin chuyển giao\" để admin giao KTV khác",
                    HttpStatus.CONFLICT);
        }
        if (!admin && (actorUserId == null || !actorUserId.equals(report.getAssignedToUserId()))) {
            throw new BusinessException(
                    "REPORT_NOT_ASSIGNED", "Chỉ KTV đang giữ phiếu mới trả được phiếu về hàng chờ",
                    HttpStatus.FORBIDDEN);
        }
        if (report.getAssignedToUserId() == null) {
            throw new BusinessException("REPORT_NOT_CLAIMED", "Phiếu đang ở hàng chờ, chưa có KTV nhận", HttpStatus.CONFLICT);
        }
        if (!StringUtils.hasText(reason)) {
            throw new BusinessException("REPORT_RELEASE_REASON_REQUIRED", "Cần nêu lý do trả phiếu về hàng chờ");
        }
        Long releasedBy = report.getAssignedToUserId();
        boolean drone = isDroneReport(report);
        LockerUnit locker = lockerRepository.findById(report.getLockerId()).orElse(null);
        Long routeTo = drone
                ? (report.getDroneUnitId() == null ? null : droneUnitRepository.findById(report.getDroneUnitId())
                        .map(DroneUnit::getAssignedTechnicianId).orElse(null))
                : (locker == null ? null : locker.getAssignedTechnicianId());
        if (drone && routeTo != null && !onDuty(routeTo)) {
            routeTo = null;
        }
        report.setStatus("OPEN");
        report.setAssignedToUserId(null);
        report.setAssignedAt(null);
        report.setRoutedToUserId(Objects.equals(routeTo, releasedBy) ? null : routeTo);
        LockerReport saved = reportRepository.save(report);

        RepairLog entry = new RepairLog();
        entry.setReportId(saved.getId());
        entry.setActorUserId(actorUserId);
        entry.setNote("[TRẢ PHIẾU] Trả phiếu về hàng chờ để KTV khác nhận. Lý do: " + reason.trim());
        repairLogRepository.save(entry);
        audit(reportEntry("REPORT_RELEASED", saved)
                .change("IN_PROGRESS", "OPEN")
                .note(reason.trim()), actorUserId, admin ? "ADMIN" : null);

        if (drone) {
            notifyDroneRouted(saved, releasedBy);
        } else {
            notifyRouted(saved, locker, releasedBy);
        }
        return toReport(saved);
    }

    /// Admin gia hạn SLA trên web: không giới hạn số lần, không tính vào lượt tự gia hạn của KTV,
    /// lý do không bắt buộc (giữ tương thích web admin).
    @Transactional
    public LockerReportResponse extendSla(Long reportId, Integer extensionHours, String reason, Long actorUserId) {
        requireExtensionHours(extensionHours);
        LockerReport report = reportRepository.findById(reportId)
                .orElseThrow(() -> new NotFoundException("LockerReport", reportId));
        assertNotResolved(report);
        String reasonText = StringUtils.hasText(reason) ? reason.trim() : null;
        LocalDateTime previousDue = report.getSlaDueAt();
        LocalDateTime newDue = applySlaExtension(report, extensionHours, reasonText);
        LockerReport saved = reportRepository.save(report);
        appendSlaExtensionLog(saved, actorUserId,
                "[GIA HẠN SLA] Admin gia hạn thêm +" + extensionHours + " giờ.", newDue, reasonText);
        audit(reportEntry("REPORT_SLA_EXTENDED", saved)
                .change(previousDue, "+" + extensionHours + "h (" + newDue + ")")
                .note(reasonText), actorUserId, "ADMIN");
        return toReport(saved);
    }

    /// KTV đang được giao phiếu tự gia hạn SLA: bắt buộc lý do, tối đa `slaMaxExtensions` lần mỗi phiếu,
    /// mỗi lần ≤ `slaMaxHoursPerExtension` giờ (admin cấu hình). Mỗi lần ghi một dòng nhật ký.
    @Transactional
    public LockerReportResponse extendSlaAsTechnician(
            Long reportId, Integer hours, String reason, Long actorUserId) {
        LockerReport report = reportRepository.findById(reportId)
                .orElseThrow(() -> new NotFoundException("LockerReport", reportId));
        assertNotResolved(report);
        assertInProgress(report, "Phiếu chưa được tiếp nhận xử lý");
        if (actorUserId == null || !actorUserId.equals(report.getAssignedToUserId())) {
            throw new BusinessException(
                    "SLA_EXTENSION_NOT_ASSIGNEE", "Chỉ KTV đang được giao phiếu mới gia hạn được SLA",
                    HttpStatus.FORBIDDEN);
        }
        int used = report.getSlaExtensionCount() == null ? 0 : report.getSlaExtensionCount();
        int max = rules.slaMaxExtensions();
        if (used >= max) {
            throw new BusinessException(
                    "SLA_EXTENSION_LIMIT_REACHED",
                    "Phiếu đã gia hạn SLA " + used + "/" + max + " lần — liên hệ admin nếu cần thêm thời gian",
                    HttpStatus.CONFLICT);
        }
        if (!StringUtils.hasText(reason)) {
            throw new BusinessException("SLA_EXTENSION_REASON_REQUIRED", "Cần nêu lý do gia hạn SLA");
        }
        requireExtensionHours(hours);
        int maxHours = rules.slaMaxHoursPerExtension();
        if (hours > maxHours) {
            throw new BusinessException(
                    "SLA_EXTENSION_HOURS_EXCEEDED", "Mỗi lần chỉ được gia hạn tối đa " + maxHours + " giờ");
        }
        String reasonText = reason.trim();
        LocalDateTime previousDue = report.getSlaDueAt();
        LocalDateTime newDue = applySlaExtension(report, hours, reasonText);
        report.setSlaExtensionCount(used + 1);
        LockerReport saved = reportRepository.save(report);
        appendSlaExtensionLog(saved, actorUserId,
                "[GIA HẠN SLA] KTV gia hạn thêm +" + hours + " giờ (lần " + (used + 1) + "/" + max + ").",
                newDue, reasonText);
        audit(reportEntry("REPORT_SLA_EXTENDED", saved)
                .change(previousDue, "+" + hours + "h (" + newDue + ")")
                .note(reasonText), actorUserId, null);
        return toReport(saved);
    }

    private static void requireExtensionHours(Integer hours) {
        if (hours == null || hours < 1) {
            throw new BusinessException("INVALID_EXTENSION_HOURS", "Thời gian gia hạn phải từ 1 giờ trở lên");
        }
    }

    /// Cộng giờ vào hạn xử lý; phiếu đã quá hạn thì tính từ bây giờ. Trả về hạn mới.
    private LocalDateTime applySlaExtension(LockerReport report, int hours, String reason) {
        int currentExt = report.getSlaExtendedHours() != null ? report.getSlaExtendedHours() : 0;
        report.setSlaExtendedHours(currentExt + hours);
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime currentDue = report.getSlaDueAt();
        if (currentDue == null) {
            currentDue = report.getCreatedAt() != null ? report.getCreatedAt().plusHours(rules.slaHours()) : now;
        }
        LocalDateTime newDue = (now.isAfter(currentDue) ? now : currentDue).plusHours(hours);
        report.setSlaDueAt(newDue);
        if (reason != null) {
            report.setSlaExtensionReason(reason);
        }
        return newDue;
    }

    private void appendSlaExtensionLog(
            LockerReport report, Long actorUserId, String header, LocalDateTime newDue, String reason) {
        java.time.format.DateTimeFormatter dtf = java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss dd/MM/yyyy");
        LocalDateTime displayDue = newDue
                .atZone(java.time.ZoneId.systemDefault())
                .withZoneSameInstant(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))
                .toLocalDateTime();
        RepairLog entry = new RepairLog();
        entry.setReportId(report.getId());
        entry.setActorUserId(actorUserId);
        entry.setNote(header + "\n- Hạn hoàn tất mới: " + displayDue.format(dtf)
                + (reason != null ? "\n- Lý do: " + reason : ""));
        repairLogRepository.save(entry);
    }

    /// Tổng hợp chỉ số hiệu suất, số lần vi phạm SLA, mức độ chế tài và đánh giá của một KTV
    @Transactional(readOnly = true)
    public Map<String, Object> technicianPerformance(Long technicianId) {
        List<LockerReport> allAssigned = reportRepository.findByAssignedToUserIdOrderByCreatedAtDesc(technicianId);
        int total = allAssigned.size();
        long inProgress = allAssigned.stream().filter(r -> "IN_PROGRESS".equalsIgnoreCase(r.getStatus())).count();
        long resolved = allAssigned.stream().filter(r -> "RESOLVED".equalsIgnoreCase(r.getStatus())).count();
        int slaHours = rules.slaHours();
        long overdue = allAssigned.stream()
                .filter(r -> !isClosedReport(r.getStatus()))
                .filter(r -> {
                    LocalDateTime due = r.getSlaDueAt();
                    if (due == null && r.getCreatedAt() != null) {
                        due = r.getCreatedAt().plusHours(slaHours);
                    }
                    return due != null && java.time.LocalDateTime.now().isAfter(due);
                })
                .count();

        // Xác định bậc chế tài (Penalty Level) theo ngưỡng admin cấu hình
        LockerRules.PenaltyThresholds thresholds = rules.penaltyThresholds();
        String penaltyLevel;
        String penaltyReason;
        if (overdue >= thresholds.suspended()) {
            penaltyLevel = "SUSPENDED";
            penaltyReason = "Vi phạm nghiêm trọng: có từ " + thresholds.suspended()
                    + " phiếu trễ hạn SLA. Đề xuất đình chỉ công tác & khóa tài khoản.";
        } else if (overdue >= thresholds.restricted()) {
            penaltyLevel = "RESTRICTED";
            penaltyReason = "Hạn chế nhận việc: có " + overdue + " phiếu trễ hạn SLA. Tạm ngưng phân công mới.";
        } else if (overdue >= thresholds.warning()) {
            penaltyLevel = "WARNING";
            penaltyReason = "Cảnh báo SLA: có " + overdue + " phiếu trễ hạn SLA cần đẩy nhanh tiến độ.";
        } else {
            penaltyLevel = "NORMAL";
            penaltyReason = "Hiệu suất hoạt động tốt, không có phiếu trễ hạn.";
        }

        List<Long> reportIds = allAssigned.stream().map(LockerReport::getId).toList();
        List<LockerReportRating> ratings = reportIds.isEmpty() ? List.of() : ratingRepository.findByReportIdIn(reportIds);
        double average = ratings.stream().mapToInt(LockerReportRating::getRating).average().orElse(0.0);

        List<Map<String, Object>> ratingList = ratings.stream().map(r -> {
            Map<String, Object> item = new java.util.HashMap<>();
            item.put("id", r.getId());
            item.put("reportId", r.getReportId());
            item.put("rating", r.getRating());
            item.put("comment", r.getComment() == null ? "" : r.getComment());
            item.put("createdAt", r.getCreatedAt() != null ? r.getCreatedAt().toString() : "");
            return item;
        }).toList();

        Map<String, Object> result = new java.util.HashMap<>();
        result.put("technicianId", technicianId);
        result.put("totalAssigned", total);
        result.put("inProgress", inProgress);
        result.put("resolved", resolved);
        result.put("overdue", overdue);
        result.put("penaltyLevel", penaltyLevel);
        result.put("penaltyReason", penaltyReason);
        result.put("ratingCount", ratings.size());
        result.put("averageRating", Math.round(average * 10) / 10.0);
        result.put("ratings", ratingList);
        return result;
    }

    // Resolving a report tied to a faulty cell also returns the cell to service —
    // the technician confirms the physical repair in one step.
    @Transactional
    public LockerReportResponse resolveReportAndClearFault(Long reportId, Long userId) {
        return resolveReportAndClearFault(reportId, userId, null, false);
    }

    /// Hoàn tất từ app KTV: ảnh nghiệm thu (stage RESOLUTION) + ghi chú được lưu trước khi đóng phiếu.
    /// Không phải admin thì phải là KTV đang được giao phiếu.
    @Transactional
    public LockerReportResponse resolveReportAndClearFault(
            Long reportId, Long userId, ResolveReportRequest request, boolean admin) {
        LockerReport report =
                reportRepository.findById(reportId).orElseThrow(() -> new NotFoundException("LockerReport", reportId));
        return toReport(closeReport(report, userId, request, admin));
    }

    private LockerReport closeReport(
            LockerReport report, Long userId, ResolveReportRequest request, boolean admin) {
        assertNotResolved(report);
        assertNotStorageRetrieval(report);
        if (!admin) {
            assertInProgress(report, "Phiếu chưa được tiếp nhận xử lý — vui lòng nhận việc trước khi hoàn tất");
            if (userId == null || !userId.equals(report.getAssignedToUserId())) {
                throw new BusinessException(
                        "REPORT_NOT_ASSIGNED", "Chỉ KTV đang được giao phiếu mới hoàn tất được phiếu",
                        HttpStatus.FORBIDDEN);
            }
        }
        boolean doorTicket = isDoorLeftOpenTicket(report);
        if (doorTicket && !admin) {
            assertDoorClosedForTicket(report);
        }
        attachResolutionEvidence(report, userId, admin, request);
        // F3-G27: phiếu "Cửa ô quên đóng" chỉ cần KTV đóng cửa và kiểm tra ô — ảnh nghiệm thu không bắt buộc.
        if (rules.requireResolutionPhoto() && !admin && !doorTicket
                && !attachmentService.hasStage(report.getId(), AttachmentStage.RESOLUTION)) {
            throw new BusinessException(
                    "RESOLUTION_PHOTO_REQUIRED", "Cần ít nhất một ảnh nghiệm thu trước khi hoàn tất phiếu");
        }
        String previousStatus = report.getStatus();
        report.setStatus("RESOLVED");
        report.setResolvedByUserId(userId);
        report.setResolvedAt(java.time.LocalDateTime.now());
        LockerReport saved = reportRepository.save(report);
        restoreAssetsAfterClose(saved, request != null ? request.note() : null);
        audit(reportEntry("REPORT_RESOLVED", saved)
                .change(previousStatus, "RESOLVED")
                .note(request != null && StringUtils.hasText(request.note()) ? request.note().trim() : saved.getTitle()),
                userId, admin ? "ADMIN" : null);
        if (saved.getOrderId() != null && !hasOtherOpenReportForOrder(saved)) {
            notifyBoxIncidentResolved(saved.getOrderId(), "Hoàn tất phiếu sự cố RPT-" + saved.getId());
        }
        publishReportNotification(saved, DomainEventNames.LOCKER_REPORT_RESOLVED,
                "đã được xử lý xong");
        return saved;
    }

    private boolean hasOtherOpenReportForOrder(LockerReport report) {
        return reportRepository.findByOrderIdOrderByCreatedAtDesc(report.getOrderId()).stream()
                .anyMatch(r -> !r.getId().equals(report.getId())
                        && OPEN_REPORT_STATUSES.contains(r.getStatus()));
    }

    /// Đơn có hàng không còn kẹt vì sự cố ô ⇒ order-service mở lại việc lấy đồ và bù thời gian chờ KTV
    /// vào hạn (phí quá giờ đã dừng từ lúc khách báo). Best-effort: lỗi chỉ ghi log — admin còn gỡ được
    /// bằng tay trên đơn; không được làm hỏng việc KTV đóng phiếu.
    private void notifyBoxIncidentResolved(Long orderId, String note) {
        try {
            orderClient.boxIncidentResolved(orderId, note);
        } catch (Exception ex) {
            log.warn("Could not resume order {} after box incident: {}", orderId, ex.getMessage());
        }
    }

    /// Khôi phục ô/bãi đáp đang có phiếu mở = hoàn tất phiếu đó. Người chưa được giao phiếu nhận
    /// thông báo rõ ràng thay vì lỗi chung chung.
    private void closeReportOfAsset(LockerReport report, Long actorUserId, boolean admin) {
        if (!admin && (actorUserId == null || !actorUserId.equals(report.getAssignedToUserId()))) {
            throw new BusinessException(
                    "REPORT_OPEN",
                    "Đang có phiếu sự cố RPT-" + report.getId() + " — nhận phiếu rồi hoàn tất phiếu để khôi phục",
                    HttpStatus.CONFLICT);
        }
        closeReport(report, actorUserId, null, admin);
    }

    /// F3-G27: KTV hoàn tất phiếu "Cửa ô quên đóng" khi cảm biến còn báo cửa mở ⇒ từ chối, tránh bấm hoàn tất từ
    /// xa mà chưa tới đóng cửa. Ô đã được báo hỏng (FAULT — vd. cảm biến hỏng) hoặc không đọc được cảm biến thì
    /// cho qua. Admin đóng phiếu từ web không bị chặn.
    private void assertDoorClosedForTicket(LockerReport report) {
        if (report.getBoxId() == null) {
            return;
        }
        LockerBox box = boxRepository.findById(report.getBoxId()).orElse(null);
        if (box == null || "FAULT".equalsIgnoreCase(box.getStatus())) {
            return;
        }
        IotClient.BoxHardwareStatus hw = fetchHardwareStatuses(box.getLockerId()).get(box.getId());
        if (hw != null && hw.doorOpen()) {
            throw new BusinessException(
                    "BOX_DOOR_STILL_OPEN",
                    "Cửa ô #" + box.getBoxNumber() + " vẫn đang mở theo cảm biến — đóng khít cửa rồi bấm hoàn tất. "
                            + "Cửa đã đóng mà cảm biến vẫn báo mở thì báo hỏng ô để sửa cảm biến.",
                    HttpStatus.CONFLICT);
        }
    }

    private void assertNotResolved(LockerReport report) {
        if (isClosedReport(report.getStatus())) {
            throw new BusinessException("REPORT_ALREADY_RESOLVED", "Phiếu đã được hoàn tất", HttpStatus.CONFLICT);
        }
    }

    private static void assertInProgress(LockerReport report, String message) {
        if (!"IN_PROGRESS".equalsIgnoreCase(report.getStatus())) {
            throw new BusinessException("REPORT_NOT_IN_PROGRESS", message, HttpStatus.CONFLICT);
        }
    }

    /// Đóng phiếu ⇒ trả tài sản về hoạt động nếu không còn phiếu mở nào khác giữ nó: ô về trạng
    /// thái trước khi hỏng, bãi đáp về OK, tủ do phiếu chặn về ACTIVE, lịch kiểm tra đang chờ
    /// phiếu này thì dời hạn; nếu phiếu được xử lý xong (RESOLVED) thì chuyển kết quả chung của biên bản
    /// & lịch từ Không đạt về Đạt kèm lý do khắc phục và gửi thông báo để Admin ghi nhận kết quả cuối cùng.
    private void restoreAssetsAfterClose(LockerReport report) {
        restoreAssetsAfterClose(report, null);
    }

    private void restoreAssetsAfterClose(LockerReport report, String resolutionNote) {
        boolean resolved = "RESOLVED".equalsIgnoreCase(report.getStatus());
        LocalDateTime now = LocalDateTime.now();
        String cleanNote = resolutionNote == null
                ? ""
                : resolutionNote.replaceFirst("^\\[[^\\]]+\\]\\s*", "").trim();
        String remediationReason = StringUtils.hasText(cleanNote)
                ? "Đã xử lý xong phiếu sự cố RPT-" + report.getId() + ": " + cleanNote
                : "Đã xử lý xong phiếu sự cố RPT-" + report.getId() + " — kết quả kiểm tra được chuyển về Đạt.";

        if (resolved) {
            Map<Long, MaintenanceInspectionLog> linkedLogsById = new java.util.LinkedHashMap<>();
            for (MaintenanceInspectionLog inspLog : inspectionLogRepository.findByCreatedReportId(report.getId())) {
                linkedLogsById.put(inspLog.getId(), inspLog);
            }
            for (MaintenanceInspectionLog inspLog : inspectionLogRepository.findByAdminCreatedReportId(report.getId())) {
                linkedLogsById.put(inspLog.getId(), inspLog);
            }
            for (MaintenanceInspectionLog inspLog : linkedLogsById.values()) {
                inspLog.setStatus("PASSED");
                inspLog.setRemediationReason(remediationReason);
                inspLog.setRemediatedAt(now);
                // Phiếu do QTV mở khi từ chối nghiệm thu vòng 1 đã xử lý xong ⇒ mở lại hàng chờ để QTV nghiệm thu lại (vòng 2).
                if (Objects.equals(inspLog.getAdminCreatedReportId(), report.getId())
                        && !Boolean.TRUE.equals(inspLog.getEscalated())) {
                    inspLog.setAdminReviewedAt(null);
                }
                inspectionLogRepository.save(inspLog);
            }
        }

        // Giải phóng lịch bảo trì đang chờ phiếu này trước khi đồng bộ trạng thái drone/tủ
        // (lịch 1 lần chuyển active=false để drone quay về IDLE đúng).
        for (MaintenanceSchedule schedule : scheduleRepository.findByPendingReportId(report.getId())) {
            schedule.setPendingReportId(null);
            if (resolved) {
                schedule.setLastResult("PASSED");
            }
            if (isOneTimeSchedule(schedule)) {
                schedule.setActive(false);
            } else {
                LocalDateTime nextDue = now.plusDays(schedule.getIntervalDays());
                if (schedule.getEndDate() != null && nextDue.isAfter(schedule.getEndDate())) {
                    schedule.setActive(false);
                } else {
                    schedule.setNextDueAt(nextDue);
                    schedule.setLastDueNotifiedAt(null);
                }
            }
            MaintenanceSchedule savedSchedule = scheduleRepository.save(schedule);
            if (resolved) {
                String resolverName = report.getResolvedByUserId() != null
                        ? resolveUserName(report.getResolvedByUserId())
                        : null;
                notifyAdminsScheduleAwaitingReviewAfterReport(savedSchedule, resolverName, report.getId(), cleanNote);
            }
        }
        if (report.getDroneUnitId() != null
                && !reportRepository.existsByDroneUnitIdAndStatusInAndIdNot(
                        report.getDroneUnitId(), OPEN_REPORT_STATUSES, report.getId())) {
            synchronizeDroneOperationalStatus(report.getDroneUnitId(), report.getResolvedByUserId());
        }
        if (report.getBoxId() != null
                && !reportRepository.existsByBoxIdAndStatusInAndIdNot(
                        report.getBoxId(), OPEN_REPORT_STATUSES, report.getId())) {
            boxRepository.findById(report.getBoxId())
                    .filter(box -> isFaultHold(box.getStatus()))
                    .ifPresent(this::restoreBox);
        }
        if (ReportCategory.LANDING_PAD.equals(report.getCategory())
                && !reportRepository.existsByLockerIdAndCategoryAndStatusInAndIdNot(
                        report.getLockerId(), ReportCategory.LANDING_PAD, OPEN_REPORT_STATUSES, report.getId())) {
            lockerRepository.findById(report.getLockerId())
                    .filter(locker -> !"OK".equals(locker.getLandingPadStatus()))
                    .ifPresent(locker -> {
                        locker.setLandingPadStatus("OK");
                        lockerRepository.save(locker);
                        publishLockerAvailabilityChanged(locker.getId());
                        publishLockerCatalogChanged(locker.getId());
                    });
        }
        if (Boolean.TRUE.equals(report.getBlocksLocker())
                && !reportRepository.existsByLockerIdAndBlocksLockerTrueAndStatusInAndIdNot(
                        report.getLockerId(), OPEN_REPORT_STATUSES, report.getId())) {
            lockerRepository.findById(report.getLockerId())
                    .filter(locker -> "MAINTENANCE".equalsIgnoreCase(locker.getStatus())
                            && (MAINTENANCE_SOURCE_TICKET.equals(locker.getMaintenanceSource())
                                    || MAINTENANCE_SOURCE_SCHEDULE.equals(locker.getMaintenanceSource())))
                    .filter(locker -> !scheduleRepository
                            .existsByLockerIdAndActiveTrueAndIntervalDaysAndLastDoneAtIsNull(locker.getId(), 0))
                    .ifPresent(locker -> {
                        locker.setStatus("ACTIVE");
                        locker.setMaintenanceSource(null);
                        lockerRepository.save(locker);
                        publishLockerAvailabilityChanged(locker.getId());
                        publishLockerCatalogChanged(locker.getId());
                    });
        }
    }

    private void restoreBox(LockerBox box) {
        String target;
        if (StringUtils.hasText(box.getPreFaultStatus())) {
            target = box.getPreFaultStatus();
        } else {
            ActiveBoxOrderDto activeOrder = requireActiveOrderLookup(box.getId());
            target = (activeOrder != null) ? "OCCUPIED" : "AVAILABLE";
        }
        box.setStatus(target);
        box.setPreFaultStatus(null);
        box.setFaultReason(null);
        // Hết sự cố = ô dùng lại được: bật lại cờ hoạt động, nếu không ô hiện "trống" mà không đặt được (F3-G15).
        box.setActive(true);
        LockerBox saved = boxRepository.save(box);
        syncBoxStateQuietly(saved, target);
    }

    /// L5: kỹ thuật viên thêm 1 dòng nhật ký xử lý vào phiếu bảo trì.
    @Transactional
    public RepairLogResponse addRepairLog(Long reportId, String note, Long actorUserId) {
        return addRepairLog(reportId, note, actorUserId, List.of(), false);
    }

    /// Nhật ký kèm ảnh quá trình sửa (stage PROGRESS) — ảnh chỉ nhận từ KTV được giao hoặc ADMIN.
    @Transactional
    public RepairLogResponse addRepairLog(
            Long reportId, String note, Long actorUserId, List<ReportAttachmentRequest> attachments, boolean admin) {
        LockerReport report =
                reportRepository.findById(reportId).orElseThrow(() -> new NotFoundException("Report", reportId));
        assertNotResolved(report);
        assertInProgress(report, "Phiếu chưa được tiếp nhận xử lý — vui lòng nhận việc trước khi ghi nhật ký");
        if (!StringUtils.hasText(note)) {
            throw new BusinessException("REPAIR_LOG_NOTE_REQUIRED", "note is required");
        }
        boolean hasAttachments = attachments != null && !attachments.isEmpty();
        if (hasAttachments) {
            attachmentService.assertCanAttachAsStaff(report, actorUserId, admin);
        }
        RepairLog log = new RepairLog();
        log.setReportId(report.getId());
        log.setActorUserId(actorUserId);
        log.setNote(note);
        RepairLog saved = repairLogRepository.save(log);
        List<ReportAttachmentResponse> savedAttachments = attachmentService.attach(
                report, AttachmentStage.PROGRESS, attachments, actorUserId, saved.getId(),
                rules.reportPhotosPerRequestStaff());
        audit(reportEntry("REPORT_LOG_ADDED", report)
                .change(null, savedAttachments.isEmpty() ? null : savedAttachments.size() + " ảnh")
                .note(note.trim()), actorUserId, admin ? "ADMIN" : null);
        return toRepairLog(saved, savedAttachments);
    }

    @Transactional(readOnly = true)
    public List<RepairLogResponse> repairLogs(Long reportId) {
        List<RepairLog> logs = repairLogRepository.findByReportIdOrderByCreatedAtAsc(reportId);
        Map<Long, List<ReportAttachmentResponse>> attachments =
                attachmentService.byRepairLogIds(logs.stream().map(RepairLog::getId).toList());
        Map<Long, Optional<UserSummary>> users = new HashMap<>();
        return logs.stream()
                .map(log -> toRepairLog(log, attachments.getOrDefault(log.getId(), List.of()), users))
                .toList();
    }

    private RepairLogResponse toRepairLog(RepairLog log, List<ReportAttachmentResponse> attachments) {
        return toRepairLog(log, attachments, new HashMap<>());
    }

    private RepairLogResponse toRepairLog(
            RepairLog log, List<ReportAttachmentResponse> attachments, Map<Long, Optional<UserSummary>> users) {
        UserSummary actor = cachedUser(log.getActorUserId(), users);
        return new RepairLogResponse(
                log.getId(), log.getReportId(), log.getActorUserId(), log.getNote(), log.getCreatedAt(), attachments,
                actor == null ? null : actor.fullName());
    }

    /// Tra user một lần cho mỗi id trong một lần dựng response (user-service chưa có API tra theo lô).
    private UserSummary cachedUser(Long userId, Map<Long, Optional<UserSummary>> cache) {
        if (userId == null || userId == 0L) {
            return null;
        }
        return cache.computeIfAbsent(userId, id -> Optional.ofNullable(lookupUserQuietly(id))).orElse(null);
    }

    @Transactional(readOnly = true)
    public LockerReportResponse getReportForUser(Long reportId, Long userId) {
        LockerReport report = reportRepository.findById(reportId)
                .orElseThrow(() -> new NotFoundException("LockerReport", reportId));
        assertReporter(report, userId);
        return toReport(report);
    }

    @Transactional(readOnly = true)
    public List<RepairLogResponse> repairLogsForUser(Long reportId, Long userId) {
        LockerReport report = reportRepository.findById(reportId)
                .orElseThrow(() -> new NotFoundException("LockerReport", reportId));
        assertReporter(report, userId);
        return repairLogs(reportId);
    }

    private static void assertReporter(LockerReport report, Long userId) {
        if (userId == null || !userId.equals(report.getUserId())) {
            throw new BusinessException(
                    "REPORT_NOT_OWNED", "Chỉ người báo sự cố mới xem được phiếu này", HttpStatus.FORBIDDEN);
        }
    }

    /// Ghi chú + ảnh nghiệm thu gửi kèm lúc hoàn tất. Không gửi gì ⇒ giữ hành vi cũ.
    private void attachResolutionEvidence(
            LockerReport report, Long actorUserId, boolean admin, ResolveReportRequest request) {
        if (request == null) {
            return;
        }
        boolean hasAttachments = request.attachments() != null && !request.attachments().isEmpty();
        if (hasAttachments) {
            attachmentService.assertCanAttachAsStaff(report, actorUserId, admin);
        }
        Long repairLogId = null;
        if (StringUtils.hasText(request.note())) {
            RepairLog log = new RepairLog();
            log.setReportId(report.getId());
            log.setActorUserId(actorUserId);
            String noteText = request.note().trim();
            if (!noteText.startsWith("[")) {
                noteText = "[NGHIỆM THU THÀNH CÔNG] " + noteText;
            }
            log.setNote(noteText);
            repairLogId = repairLogRepository.save(log).getId();
        }
        attachmentService.attach(
                report, AttachmentStage.RESOLUTION, request.attachments(), actorUserId, repairLogId,
                rules.reportPhotosPerRequestStaff());
    }

    // ---- L5: bảo trì phòng ngừa (lịch kiểm tra định kỳ) ----

    @Transactional
    public MaintenanceScheduleResponse createSchedule(MaintenanceScheduleRequest request) {
        return createSchedule(request, null, "ADMIN");
    }

    @Transactional
    public MaintenanceScheduleResponse createSchedule(
            MaintenanceScheduleRequest request, Long actorUserId, String rolesHeader) {
        // Lich nham vao 1 tu HOAC 1 drone — bat buoc dung 1 trong 2.
        if ((request.lockerId() == null) == (request.droneUnitId() == null)) {
            throw new BusinessException(
                    "SCHEDULE_TARGET_INVALID", "Provide exactly one of lockerId or droneUnitId");
        }
        boolean admin = actorUserId == null || UserRoles.isAdmin(rolesHeader);
        MaintenanceSchedule schedule = new MaintenanceSchedule();
        LockerUnit targetLocker = null;
        DroneUnit targetDrone = null;
        Long resolvedAssigneeId = request.assignedTechnicianId();

        if (request.lockerId() != null) {
            targetLocker = lockerRepository
                    .findById(request.lockerId())
                    .orElseThrow(() -> new NotFoundException("Locker", request.lockerId()));
            if (!admin) {
                List<String> roles = actorRoles(actorUserId, rolesHeader);
                if (!roles.contains(LOCKER_TECHNICIAN)) {
                    throw new BusinessException(
                            "TECHNICIAN_ROLE_REQUIRED",
                            "Cần vai trò KTV tủ để tạo phiếu bảo trì Kiosk",
                            HttpStatus.FORBIDDEN);
                }
                if (targetLocker.getAssignedTechnicianId() != null
                        && !Objects.equals(targetLocker.getAssignedTechnicianId(), actorUserId)) {
                    throw new BusinessException(
                            "WHOLE_LOCKER_TECHNICIAN_MISMATCH",
                            "Tủ này đã giao cho KTV khác phụ trách — chỉ KTV phụ trách tủ hoặc Admin mới được bảo trì tủ",
                            HttpStatus.FORBIDDEN);
                }
                resolvedAssigneeId = actorUserId;
            }
            schedule.setLockerId(request.lockerId());
        } else {
            targetDrone = findDroneUnit(request.droneUnitId());
            if (!admin) {
                List<String> roles = actorRoles(actorUserId, rolesHeader);
                if (!roles.contains(DRONE_TECHNICIAN)) {
                    throw new BusinessException(
                            "TECHNICIAN_ROLE_REQUIRED",
                            "Cần vai trò KTV Drone để tạo phiếu bảo trì Drone",
                            HttpStatus.FORBIDDEN);
                }
                requireDroneOwnership(targetDrone, actorUserId);
                resolvedAssigneeId = actorUserId;
            }
            schedule.setDroneUnitId(request.droneUnitId());
        }

        // KTV phụ trách lịch = KTV phụ trách thiết bị. Chỉ khi thiết bị chưa có KTV mới dùng KTV Admin chọn.
        Long deviceTechnicianId = targetLocker != null
                ? targetLocker.getAssignedTechnicianId()
                : (targetDrone != null ? targetDrone.getAssignedTechnicianId() : null);
        if (admin && deviceTechnicianId != null) {
            resolvedAssigneeId = deviceTechnicianId;
        }
        if (resolvedAssigneeId != null && !Objects.equals(resolvedAssigneeId, deviceTechnicianId)) {
            requireTechnician(resolvedAssigneeId, scheduleTechnicianRole(schedule));
        }
        int intervalDays = request.intervalDays() == null ? 0 : request.intervalDays();
        validateChecklist(request.checklist());
        schedule.setTitle(request.title());
        schedule.setIntervalDays(intervalDays);
        schedule.setAssignedTechnicianId(resolvedAssigneeId);
        schedule.setPriority(StringUtils.hasText(request.priority()) ? request.priority() : "NORMAL");
        schedule.setDescription(request.description());
        schedule.setLocationNote(request.locationNote());
        schedule.setScheduledTimeSlot(request.scheduledTimeSlot());
        schedule.setChecklist(request.checklist());
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime dueAt = request.firstDueDate() != null
                ? request.firstDueDate()
                : (intervalDays <= 0 ? now : now.plusDays(intervalDays));
        LocalDateTime normalizedEnd = normalizeEndDate(request.endDate());
        if (normalizedEnd != null && normalizedEnd.isBefore(dueAt)) {
            throw new BusinessException(
                    "SCHEDULE_END_DATE_INVALID",
                    "Ngày kết thúc phải lớn hơn hoặc bằng ngày bắt đầu kiểm tra");
        }
        validateIntervalWithinRange(dueAt, normalizedEnd, intervalDays);
        if (targetDrone != null) {
            assertStationDroneCapacity(targetDrone, dueAt, normalizedEnd, intervalDays, null);
        }
        schedule.setStartDate(dueAt);
        schedule.setNextDueAt(dueAt);
        schedule.setEndDate(normalizedEnd);
        schedule.setActive(true);
        // Drone: tạo lịch định kỳ KHÔNG khoá drone — drone chỉ MAINTENANCE khi KTV bấm "Bắt đầu kiểm tra".
        // Riêng thao tác "Chuyển sang Bảo trì" (putInMaintenance) là đưa drone vào bảo trì ngay.
        boolean droneMaintenanceNow = targetDrone != null && Boolean.TRUE.equals(request.putInMaintenance());
        if (droneMaintenanceNow) {
            requireDroneWithoutActiveMission(targetDrone, "schedule maintenance");
            schedule.setInspectionStartedAt(now);
        }
        MaintenanceSchedule saved = scheduleRepository.save(schedule);

        if (targetLocker != null && Boolean.TRUE.equals(request.putInMaintenance())) {
            assertNotInInstallation(targetLocker);
            if ("ACTIVE".equalsIgnoreCase(targetLocker.getStatus())) {
                targetLocker.setStatus("MAINTENANCE");
                targetLocker.setMaintenanceSource(MAINTENANCE_SOURCE_SCHEDULE);
                lockerRepository.save(targetLocker);
                publishLockerAvailabilityChanged(targetLocker.getId());
                publishLockerCatalogChanged(targetLocker.getId());
            }
        }
        if (droneMaintenanceNow) {
            markDroneMaintenanceStarted(saved.getDroneUnitId(), admin ? null : actorUserId, saved.getTitle());
        }
        if (saved.getAssignedTechnicianId() != null
                && (admin || !Objects.equals(saved.getAssignedTechnicianId(), actorUserId))) {
            notifyScheduleAssignment(saved);
        }
        audit(ActionLog.Entry.of("SCHEDULE_CREATED", "SCHEDULE", saved.getId(), saved.getTitle())
                .locker(saved.getLockerId())
                .change(null, saved.getIntervalDays() != null && saved.getIntervalDays() == 0 ? "Đột xuất" : "Định kỳ")
                .note(saved.getDescription()), actorUserId, rolesHeader);
        return toSchedule(saved);
    }

    @Transactional(readOnly = true)
    public List<MaintenanceScheduleResponse> listSchedules() {
        return listSchedules(null, null, null);
    }

    /// `technicianId` ⇒ chỉ lịch người đó phụ trách; `target` = LOCKER / DRONE lọc theo đối tượng lịch.
    @Transactional(readOnly = true)
    public List<MaintenanceScheduleResponse> listSchedules(Long technicianId, String target) {
        return listSchedules(technicianId, target, null);
    }

    /// `status` = ALL | ONGOING | UPCOMING | ENDED; sắp xếp lịch gần hạn nhất lên đầu.
    @Transactional(readOnly = true)
    public List<MaintenanceScheduleResponse> listSchedules(Long technicianId, String target, String status) {
        return listSchedules(technicianId, target, status, null, null);
    }

    @Transactional(readOnly = true)
    public List<MaintenanceScheduleResponse> listSchedules(
            Long technicianId, String target, String status, Long lockerId, Long droneUnitId) {
        Map<Long, String> technicianNames = new HashMap<>();
        String normalizedStatus = StringUtils.hasText(status) ? status.trim().toUpperCase(Locale.ROOT) : "ALL";
        // Khi KTV xem lịch của mình (technicianId != null), vẫn giữ lại các lịch người đó đã từng kiểm tra
        // dù sau này Admin đã phân công sang KTV khác (chỉ hiện lịch sử của chính KTV cũ, không lộ lịch sử của KTV mới).
        Map<Long, MaintenanceInspectionLog> latestOwnLogBySchedule = new HashMap<>();
        if (technicianId != null) {
            for (MaintenanceInspectionLog log : inspectionLogRepository.findByTechnicianIdOrderByCreatedAtDesc(technicianId)) {
                if (log.getScheduleId() != null) {
                    latestOwnLogBySchedule.putIfAbsent(log.getScheduleId(), log);
                }
            }
        }
        // Các kỳ Admin giao riêng cho KTV này (KTV thay thế 1 kỳ quá hạn) — ưu tiên lượt đang hiệu lực.
        Map<Long, MaintenanceScheduleSubstitution> ownSubstitutionBySchedule = new HashMap<>();
        if (technicianId != null && substitutionRepository != null) {
            for (MaintenanceScheduleSubstitution sub : substitutionRepository
                    .findBySubstituteTechnicianIdAndStatusInOrderByCreatedAtDesc(technicianId, VISIBLE_SUBSTITUTION_STATUSES)) {
                ownSubstitutionBySchedule.merge(sub.getScheduleId(), sub,
                        (kept, next) -> !kept.isActive() && next.isActive() ? next : kept);
            }
        }
        return schedulesIncludingDeleted().stream()
                .filter(s -> technicianId == null
                        || technicianId.equals(s.getAssignedTechnicianId())
                        || ownSubstitutionBySchedule.containsKey(s.getId())
                        || latestOwnLogBySchedule.containsKey(s.getId()))
                .filter(s -> !"LOCKER".equalsIgnoreCase(target) || s.getLockerId() != null)
                .filter(s -> !"DRONE".equalsIgnoreCase(target) || s.getDroneUnitId() != null)
                .filter(s -> lockerId == null || lockerId.equals(s.getLockerId()))
                .filter(s -> droneUnitId == null || droneUnitId.equals(s.getDroneUnitId()))
                .map(s -> {
                    ScheduleView view = viewForTechnician(
                            s, technicianId, ownSubstitutionBySchedule.get(s.getId()), latestOwnLogBySchedule.get(s.getId()));
                    return view == null ? null : toSchedule(s, technicianNames, view);
                })
                .filter(Objects::nonNull)
                .filter(dto -> matchesScheduleStatusFilter(dto, normalizedStatus))
                .sorted(SCHEDULE_NEAREST_FIRST)
                .toList();
    }

    /// Góc nhìn của KTV `technicianId` với một lịch:
    /// - PRIMARY: KTV phụ trách thiết bị (= KTV phụ trách lịch) ⇒ thấy đầy đủ, kể cả kỳ đã giao cho người khác.
    /// - SUBSTITUTE: KTV được Admin giao thay MỘT kỳ quá hạn. Lượt đang hiệu lực ⇒ thấy kỳ hiện tại để kiểm tra;
    ///   đã nộp biên bản ⇒ chỉ thấy kết quả của chính mình, không thấy các kỳ sau.
    /// - FORMER: KTV cũ (thiết bị đã đổi KTV) ⇒ chỉ thấy lần kiểm tra gần nhất của chính mình.
    /// Trả về null khi không có gì để hiện.
    private ScheduleView viewForTechnician(
            MaintenanceSchedule s,
            Long technicianId,
            MaintenanceScheduleSubstitution ownSubstitution,
            MaintenanceInspectionLog latestOwnLog) {
        if (technicianId == null) {
            return ScheduleView.ADMIN;
        }
        if (technicianId.equals(s.getAssignedTechnicianId())) {
            return ScheduleView.PRIMARY;
        }
        if (ownSubstitution != null) {
            if (ownSubstitution.isActive() && isCurrentCycle(ownSubstitution, s)) {
                return new ScheduleView(VIEWER_SUBSTITUTE, null, ownSubstitution);
            }
            MaintenanceInspectionLog substituteLog = ownSubstitution.getInspectionLogId() == null
                    ? null
                    : inspectionLogRepository.findById(ownSubstitution.getInspectionLogId()).orElse(null);
            if (substituteLog == null) {
                substituteLog = latestOwnLog;
            }
            return substituteLog == null ? null : new ScheduleView(VIEWER_SUBSTITUTE, substituteLog, ownSubstitution);
        }
        return latestOwnLog == null ? null : new ScheduleView(VIEWER_FORMER, latestOwnLog, null);
    }

    /// Lịch chưa xoá + lịch Admin đã xoá mềm. Lịch đã xoá luôn mang lifecycleStatus = ENDED (xem toSchedule),
    /// nên chỉ hiện ở nhóm "Đã kết thúc" kèm lý do xoá; KTV phụ trách vẫn xem được lịch sử tới lúc xoá.
    private List<MaintenanceSchedule> schedulesIncludingDeleted() {
        List<MaintenanceSchedule> all = new ArrayList<>(scheduleRepository.findByDeletedAtIsNullOrderByNextDueAtAsc());
        List<MaintenanceSchedule> deleted = scheduleRepository.findByDeletedAtIsNotNullOrderByDeletedAtDesc();
        if (deleted != null) {
            all.addAll(deleted);
        }
        return all;
    }

    private static boolean matchesScheduleStatusFilter(MaintenanceScheduleResponse dto, String normalizedStatus) {
        if ("ALL".equals(normalizedStatus)) {
            return true;
        }
        if ("AWAITING_REVIEW".equals(normalizedStatus)) {
            return Boolean.TRUE.equals(dto.awaitingAdminReview());
        }
        if ("DUE_OVERDUE".equals(normalizedStatus)) {
            return Boolean.TRUE.equals(dto.dueToday()) || Boolean.TRUE.equals(dto.overdue());
        }
        if ("OVERDUE".equals(normalizedStatus)) {
            return Boolean.TRUE.equals(dto.overdue());
        }
        return normalizedStatus.equalsIgnoreCase(dto.lifecycleStatus());
    }

    /// Danh sách lịch kiểm tra có phân trang + lọc trạng thái vòng đời + tìm kiếm (Admin web).
    @Transactional(readOnly = true)
    public PagedMaintenanceSchedulesResponse listSchedulesPaged(
            String target, String status, Long technicianId, String search, int page, int size) {
        return listSchedulesPaged(target, status, technicianId, null, null, search, page, size);
    }

    @Transactional(readOnly = true)
    public PagedMaintenanceSchedulesResponse listSchedulesPaged(
            String target,
            String status,
            Long technicianId,
            Long lockerId,
            Long droneUnitId,
            String search,
            int page,
            int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String normalizedSearch = normalizeCriteria(search);
        String normalizedStatus = StringUtils.hasText(status) ? status.trim().toUpperCase(Locale.ROOT) : "ALL";
        Map<Long, String> technicianNames = new HashMap<>();

        List<MaintenanceScheduleResponse> targetAndSearch = schedulesIncludingDeleted().stream()
                .filter(s -> !"LOCKER".equalsIgnoreCase(target) || s.getLockerId() != null)
                .filter(s -> !"DRONE".equalsIgnoreCase(target) || s.getDroneUnitId() != null)
                .map(s -> toSchedule(s, technicianNames))
                .filter(dto -> normalizedSearch.isEmpty() || matchesScheduleSearch(dto, normalizedSearch))
                .sorted(SCHEDULE_NEAREST_FIRST)
                .toList();

        // Thống kê theo trạng thái (lọc theo KTV + thiết bị, bỏ qua status)
        List<MaintenanceScheduleResponse> base = targetAndSearch.stream()
                .filter(dto -> technicianId == null || technicianId.equals(dto.assignedTechnicianId()))
                .filter(dto -> lockerId == null || lockerId.equals(dto.lockerId()))
                .filter(dto -> droneUnitId == null || droneUnitId.equals(dto.droneUnitId()))
                .toList();

        long awaitingReviewCount = base.stream().filter(s -> Boolean.TRUE.equals(s.awaitingAdminReview())).count();
        long ongoingCount = base.stream().filter(s -> "ONGOING".equals(s.lifecycleStatus())).count();
        long upcomingCount = base.stream().filter(s -> "UPCOMING".equals(s.lifecycleStatus())).count();
        long endedCount = base.stream().filter(s -> "ENDED".equals(s.lifecycleStatus())).count();
        long deletedCount = base.stream().filter(s -> Boolean.TRUE.equals(s.deleted())).count();
        long dueOrOverdueCount = base.stream()
                .filter(s -> Boolean.TRUE.equals(s.dueToday()) || Boolean.TRUE.equals(s.overdue()))
                .count();
        long overdueCount = base.stream().filter(s -> Boolean.TRUE.equals(s.overdue())).count();

        // Thống kê theo thiết bị (lọc theo KTV + status, giữ nguyên đếm của từng thiết bị để chuyển đổi nhanh)
        List<MaintenanceScheduleResponse> deviceFacetPool = targetAndSearch.stream()
                .filter(dto -> technicianId == null || technicianId.equals(dto.assignedTechnicianId()))
                .filter(dto -> matchesScheduleStatusFilter(dto, normalizedStatus))
                .toList();
        Map<Long, Long> deviceCounts = new HashMap<>();
        boolean droneTarget = "DRONE".equalsIgnoreCase(target);
        for (MaintenanceScheduleResponse dto : deviceFacetPool) {
            Long deviceId = droneTarget
                    ? dto.droneUnitId()
                    : ("LOCKER".equalsIgnoreCase(target)
                            ? dto.lockerId()
                            : (dto.droneUnitId() != null ? dto.droneUnitId() : dto.lockerId()));
            if (deviceId != null) {
                deviceCounts.merge(deviceId, 1L, Long::sum);
            }
        }

        // Thống kê theo KTV phụ trách (lọc theo thiết bị + status, giữ nguyên đếm của từng KTV)
        List<MaintenanceScheduleResponse> techFacetPool = targetAndSearch.stream()
                .filter(dto -> lockerId == null || lockerId.equals(dto.lockerId()))
                .filter(dto -> droneUnitId == null || droneUnitId.equals(dto.droneUnitId()))
                .filter(dto -> matchesScheduleStatusFilter(dto, normalizedStatus))
                .toList();
        Map<Long, Long> technicianCounts = new HashMap<>();
        for (MaintenanceScheduleResponse dto : techFacetPool) {
            if (dto.assignedTechnicianId() != null) {
                technicianCounts.merge(dto.assignedTechnicianId(), 1L, Long::sum);
            }
        }

        List<MaintenanceScheduleResponse> filtered = base.stream()
                .filter(s -> matchesScheduleStatusFilter(s, normalizedStatus))
                .toList();

        long totalElements = filtered.size();
        int totalPages = totalElements == 0 ? 0 : (int) Math.ceil((double) totalElements / safeSize);
        int from = Math.min(safePage * safeSize, filtered.size());
        int to = Math.min(from + safeSize, filtered.size());
        List<MaintenanceScheduleResponse> content = filtered.subList(from, to);

        return new PagedMaintenanceSchedulesResponse(
                content, safePage, safeSize, totalElements, totalPages,
                awaitingReviewCount, ongoingCount, upcomingCount, endedCount,
                deviceCounts, technicianCounts,
                deviceFacetPool.size(), techFacetPool.size(),
                dueOrOverdueCount, overdueCount, deletedCount);
    }

    /// Xem phân bổ lịch bảo trì Drone theo trạm (locker) và kiểm tra xem kế hoạch dự kiến
    /// có khiến TOÀN BỘ Drone của trạm đều bảo trì trong cùng 1 ngày hay không.
    @Transactional(readOnly = true)
    public StationDroneAllocationResponse getStationDroneAllocation(
            Long droneUnitId,
            java.time.LocalDate startDate,
            java.time.LocalDate endDate,
            Integer intervalDays,
            Long excludeScheduleId) {
        DroneUnit targetDrone = findDroneUnit(droneUnitId);
        return computeStationDroneAllocation(
                targetDrone,
                startDate,
                endDate,
                intervalDays == null ? 0 : intervalDays,
                excludeScheduleId);
    }

    private void assertStationDroneCapacity(
            DroneUnit targetDrone,
            LocalDateTime dueAt,
            LocalDateTime endDate,
            int intervalDays,
            Long excludeScheduleId) {
        if (targetDrone == null || targetDrone.getLockerId() == null || dueAt == null) {
            return;
        }
        java.time.ZoneId vnZone = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
        java.time.ZoneId sysZone = java.time.ZoneId.systemDefault();
        java.time.LocalDate startDayVn = dueAt.atZone(sysZone).withZoneSameInstant(vnZone).toLocalDate();
        java.time.LocalDate endDayVn = endDate == null
                ? null
                : endDate.atZone(sysZone).withZoneSameInstant(vnZone).toLocalDate();
        StationDroneAllocationResponse allocation =
                computeStationDroneAllocation(targetDrone, startDayVn, endDayVn, intervalDays, excludeScheduleId);
        if (allocation.blocked()) {
            throw new BusinessException(
                    "STATION_ALL_DRONES_MAINTENANCE_CONFLICT",
                    allocation.warningMessage(),
                    HttpStatus.CONFLICT);
        }
    }

    private StationDroneAllocationResponse computeStationDroneAllocation(
            DroneUnit targetDrone,
            java.time.LocalDate proposedStart,
            java.time.LocalDate proposedEnd,
            int proposedIntervalDays,
            Long excludeScheduleId) {
        java.time.ZoneId vnZone = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
        java.time.ZoneId sysZone = java.time.ZoneId.systemDefault();
        java.time.LocalDate todayVn = java.time.LocalDate.now(vnZone);
        java.time.format.DateTimeFormatter vnDateFmt = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy");

        Long stationLockerId = targetDrone.getLockerId();
        LockerUnit station = stationLockerId == null
                ? null
                : lockerRepository.findById(stationLockerId).orElse(null);
        String stationName = station != null && StringUtils.hasText(station.getName())
                ? station.getName()
                : (stationLockerId != null ? "Trạm #" + stationLockerId : "Chưa gán trạm");
        String stationCode = station != null ? station.getCode() : null;

        List<DroneUnit> stationDrones = stationLockerId == null
                ? List.of(targetDrone)
                : droneUnitRepository.findByLockerIdAndActiveTrueAndDeletedAtIsNullOrderByCodeAsc(stationLockerId);
        if (stationDrones == null || stationDrones.isEmpty()) {
            stationDrones = List.of(targetDrone);
        } else if (stationDrones.stream().noneMatch(d -> Objects.equals(d.getId(), targetDrone.getId()))) {
            List<DroneUnit> combined = new ArrayList<>(stationDrones);
            combined.add(targetDrone);
            stationDrones = combined;
        }
        int totalActiveDrones = stationDrones.size();
        int maxConcurrent = totalActiveDrones <= 1 ? 1 : totalActiveDrones - 1;

        // Cửa sổ kiểm tra: từ ngày sớm hơn giữa (hôm nay, proposedStart) đến tối đa 365 ngày tiếp theo
        java.time.LocalDate windowStart = proposedStart != null && proposedStart.isBefore(todayVn)
                ? proposedStart
                : todayVn;
        java.time.LocalDate defaultHorizonEnd = windowStart.plusDays(365);
        java.time.LocalDate windowEnd = proposedEnd != null && proposedEnd.isBefore(defaultHorizonEnd)
                ? proposedEnd
                : defaultHorizonEnd;
        if (windowEnd.isBefore(windowStart)) {
            windowEnd = windowStart;
        }

        List<Long> droneIds = stationDrones.stream().map(DroneUnit::getId).filter(Objects::nonNull).toList();
        List<MaintenanceSchedule> stationSchedules = droneIds.isEmpty()
                ? List.of()
                : scheduleRepository.findByDroneUnitIdInAndActiveTrueAndDeletedAtIsNullOrderByNextDueAtAsc(droneIds);
        if (stationSchedules == null) {
            stationSchedules = List.of();
        }

        Map<Long, String> droneCodeById = new HashMap<>();
        for (DroneUnit d : stationDrones) {
            droneCodeById.put(d.getId(), StringUtils.hasText(d.getCode()) ? d.getCode() : "Drone #" + d.getId());
        }

        // Gom các ngày bảo trì dự kiến của từng Drone tại trạm (loại trừ excludeScheduleId nếu đang sửa)
        Map<Long, java.util.TreeSet<java.time.LocalDate>> datesByDrone = new HashMap<>();
        for (DroneUnit d : stationDrones) {
            datesByDrone.put(d.getId(), new java.util.TreeSet<>());
        }
        for (MaintenanceSchedule existing : stationSchedules) {
            if (excludeScheduleId != null && excludeScheduleId.equals(existing.getId())) {
                continue;
            }
            if (existing.getDroneUnitId() == null || !datesByDrone.containsKey(existing.getDroneUnitId())) {
                continue;
            }
            LocalDateTime anchorDt = existing.getNextDueAt() != null ? existing.getNextDueAt() : existing.getStartDate();
            if (anchorDt == null) {
                continue;
            }
            java.time.LocalDate anchorDay = anchorDt.atZone(sysZone).withZoneSameInstant(vnZone).toLocalDate();
            java.time.LocalDate existingEnd = existing.getEndDate() == null
                    ? null
                    : existing.getEndDate().atZone(sysZone).withZoneSameInstant(vnZone).toLocalDate();
            if (existingEnd != null && existingEnd.isBefore(windowStart)) {
                continue;
            }
            int existingInterval = existing.getIntervalDays() == null ? 0 : existing.getIntervalDays();
            List<java.time.LocalDate> occs = expandScheduleDatesVn(
                    anchorDay, existingInterval, existingEnd, windowStart, defaultHorizonEnd);
            datesByDrone.get(existing.getDroneUnitId()).addAll(occs);
        }

        // Bản đồ ngày -> các Drone KHÁC tại trạm có lịch bảo trì trong ngày đó
        Map<java.time.LocalDate, java.util.LinkedHashSet<String>> otherDronesByDay = new java.util.TreeMap<>();
        Map<java.time.LocalDate, java.util.LinkedHashSet<String>> allDronesByDay = new java.util.TreeMap<>();
        for (DroneUnit d : stationDrones) {
            String code = droneCodeById.get(d.getId());
            boolean isTarget = Objects.equals(d.getId(), targetDrone.getId());
            for (java.time.LocalDate day : datesByDrone.getOrDefault(d.getId(), new java.util.TreeSet<>())) {
                allDronesByDay.computeIfAbsent(day, k -> new java.util.LinkedHashSet<>()).add(code);
                if (!isTarget) {
                    otherDronesByDay.computeIfAbsent(day, k -> new java.util.LinkedHashSet<>()).add(code);
                }
            }
        }

        // Kiểm tra xung đột cho lịch dự kiến của targetDrone
        List<StationDroneAllocationResponse.ConflictDay> conflictDays = new ArrayList<>();
        java.time.LocalDate suggestedStartDate = null;
        if (proposedStart != null && totalActiveDrones >= 2) {
            List<java.time.LocalDate> proposedDays = expandScheduleDatesVn(
                    proposedStart, proposedIntervalDays, proposedEnd, windowStart, windowEnd);
            for (java.time.LocalDate day : proposedDays) {
                java.util.Set<String> others = otherDronesByDay.getOrDefault(day, new java.util.LinkedHashSet<>());
                if (others.size() + 1 >= totalActiveDrones) {
                    conflictDays.add(new StationDroneAllocationResponse.ConflictDay(day, new ArrayList<>(others)));
                }
            }
            if (!conflictDays.isEmpty()) {
                // Tìm ngày bắt đầu an toàn gần nhất (trong vòng 30 ngày kể từ proposedStart)
                for (int offset = 1; offset <= 30; offset++) {
                    java.time.LocalDate candidateStart = proposedStart.plusDays(offset);
                    if (proposedEnd != null && candidateStart.isAfter(proposedEnd)) {
                        break;
                    }
                    java.time.LocalDate candidateWindowEnd = proposedEnd != null
                            ? proposedEnd
                            : candidateStart.plusDays(365);
                    List<java.time.LocalDate> candidateDays = expandScheduleDatesVn(
                            candidateStart, proposedIntervalDays, proposedEnd, candidateStart, candidateWindowEnd);
                    boolean anyConflict = false;
                    for (java.time.LocalDate day : candidateDays) {
                        int otherCount = otherDronesByDay.getOrDefault(day, new java.util.LinkedHashSet<>()).size();
                        if (otherCount + 1 >= totalActiveDrones) {
                            anyConflict = true;
                            break;
                        }
                    }
                    if (!anyConflict) {
                        suggestedStartDate = candidateStart;
                        break;
                    }
                }
            }
        }

        // Quy tắc chỉ áp dụng cho trạm có từ 2 Drone hoạt động trở lên; trạm 1 Drone không xét và vẫn bảo trì bình thường.
        boolean blocked = totalActiveDrones >= 2 && !conflictDays.isEmpty();
        String warningMessage = null;
        if (blocked) {
            String conflictDateList = conflictDays.stream()
                    .limit(3)
                    .map(c -> c.date().format(vnDateFmt))
                    .collect(java.util.stream.Collectors.joining(", "));
            String extra = conflictDays.size() > 3 ? " (và " + (conflictDays.size() - 3) + " ngày khác)" : "";
            String suggestion = suggestedStartDate != null
                    ? " Gợi ý chuyển ngày bắt đầu sang " + suggestedStartDate.format(vnDateFmt) + "."
                    : " Vui lòng chọn ngày bắt đầu hoặc chu kỳ lặp khác để luôn giữ ít nhất 1 Drone hoạt động tại trạm.";
            warningMessage = "Không thể tạo/lưu lịch: Toàn bộ " + totalActiveDrones + "/" + totalActiveDrones
                    + " Drone tại trạm " + stationName + " sẽ cùng bảo trì vào ngày " + conflictDateList + extra
                    + ", làm gián đoạn hoàn toàn việc nhận đơn giao hàng bằng Drone." + suggestion;
        }

        // Giới hạn tối đa 12 ngày gần nhất cho mỗi Drone và 20 ngày bận của trạm để payload gọn nhẹ trên UI
        List<StationDroneAllocationResponse.DroneScheduleSlot> droneSlots = stationDrones.stream()
                .map(d -> new StationDroneAllocationResponse.DroneScheduleSlot(
                        d.getId(),
                        droneCodeById.get(d.getId()),
                        d.getStatus(),
                        datesByDrone.getOrDefault(d.getId(), new java.util.TreeSet<>()).stream()
                                .limit(12)
                                .toList()))
                .toList();

        List<StationDroneAllocationResponse.DayAllocation> busyDays = allDronesByDay.entrySet().stream()
                .limit(20)
                .map(e -> {
                    int mCount = e.getValue().size();
                    return new StationDroneAllocationResponse.DayAllocation(
                            e.getKey(),
                            new ArrayList<>(e.getValue()),
                            mCount,
                            Math.max(0, totalActiveDrones - mCount));
                })
                .toList();

        return new StationDroneAllocationResponse(
                stationLockerId,
                stationName,
                stationCode,
                totalActiveDrones,
                maxConcurrent,
                droneSlots,
                busyDays,
                conflictDays.stream().limit(10).toList(),
                blocked,
                warningMessage,
                suggestedStartDate);
    }

    private static List<java.time.LocalDate> expandScheduleDatesVn(
            java.time.LocalDate anchorDay,
            int intervalDays,
            java.time.LocalDate endDay,
            java.time.LocalDate windowStart,
            java.time.LocalDate windowEnd) {
        if (anchorDay == null || windowStart == null || windowEnd == null) {
            return List.of();
        }
        java.time.LocalDate limitEnd = endDay != null && endDay.isBefore(windowEnd) ? endDay : windowEnd;
        if (limitEnd.isBefore(windowStart)) {
            return List.of();
        }
        List<java.time.LocalDate> days = new ArrayList<>();
        if (intervalDays <= 0) {
            if (!anchorDay.isBefore(windowStart) && !anchorDay.isAfter(limitEnd)) {
                days.add(anchorDay);
            }
            return days;
        }
        java.time.LocalDate cursor = anchorDay;
        if (cursor.isBefore(windowStart)) {
            long diff = java.time.temporal.ChronoUnit.DAYS.between(cursor, windowStart);
            long steps = (diff + intervalDays - 1) / intervalDays;
            cursor = cursor.plusDays(steps * intervalDays);
        }
        int guard = 0;
        while (!cursor.isAfter(limitEnd) && guard < 400) {
            days.add(cursor);
            cursor = cursor.plusDays(intervalDays);
            guard++;
        }
        return days;
    }

    private static final java.util.Comparator<MaintenanceScheduleResponse> SCHEDULE_NEAREST_FIRST =
            java.util.Comparator
                    .comparingInt((MaintenanceScheduleResponse s) -> switch (s.lifecycleStatus() != null ? s.lifecycleStatus() : "UPCOMING") {
                        case "ONGOING" -> 0;
                        case "UPCOMING" -> 1;
                        default -> 2;
                    })
                    .thenComparing(MaintenanceScheduleResponse::nextDueAt,
                            java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder()));

    private static boolean matchesScheduleSearch(MaintenanceScheduleResponse dto, String normalizedSearch) {
        String idText = dto.id() == null ? "" : String.valueOf(dto.id());
        String codeText = dto.id() == null ? "" : ("sch-" + dto.id());
        return (!codeText.isEmpty()
                        && (codeText.contains(normalizedSearch)
                                || idText.equals(normalizedSearch)
                                || ("#" + idText).equals(normalizedSearch)))
                || normalizeCriteria(dto.title()).contains(normalizedSearch)
                || normalizeCriteria(dto.lockerName()).contains(normalizedSearch)
                || normalizeCriteria(dto.lockerCode()).contains(normalizedSearch)
                || normalizeCriteria(dto.droneCode()).contains(normalizedSearch)
                || normalizeCriteria(dto.assignedTechnicianName()).contains(normalizedSearch)
                || normalizeCriteria(dto.address()).contains(normalizedSearch)
                || normalizeCriteria(dto.locationNote()).contains(normalizedSearch);
    }

    // ---- KTV thay thế MỘT kỳ kiểm tra quá hạn ----

    private static final String VIEWER_ADMIN = "ADMIN";
    private static final String VIEWER_PRIMARY = "PRIMARY";
    private static final String VIEWER_SUBSTITUTE = "SUBSTITUTE";
    private static final String VIEWER_FORMER = "FORMER";
    private static final List<String> VISIBLE_SUBSTITUTION_STATUSES =
            List.of(MaintenanceScheduleSubstitution.ACTIVE, MaintenanceScheduleSubstitution.COMPLETED);

    /// Góc nhìn khi dựng DTO lịch. `limitedLog != null` ⇒ chỉ phản ánh biên bản đó của người xem
    /// (KTV cũ, hoặc KTV thay thế đã nộp biên bản) — không lộ kỳ sau / người khác.
    private record ScheduleView(
            String role, MaintenanceInspectionLog limitedLog, MaintenanceScheduleSubstitution viewerSubstitution) {
        static final ScheduleView ADMIN = new ScheduleView(VIEWER_ADMIN, null, null);
        static final ScheduleView PRIMARY = new ScheduleView(VIEWER_PRIMARY, null, null);
    }

    /// Lượt giao thay chỉ áp dụng cho đúng kỳ có hạn `cycleDueAt` == `nextDueAt` hiện tại của lịch.
    private static boolean isCurrentCycle(MaintenanceScheduleSubstitution sub, MaintenanceSchedule s) {
        if (sub == null || s == null || sub.getCycleDueAt() == null || s.getNextDueAt() == null) {
            return false;
        }
        return Math.abs(java.time.Duration.between(sub.getCycleDueAt(), s.getNextDueAt()).toSeconds()) < 1;
    }

    /// Lượt giao thay đang hiệu lực cho kỳ hiện tại của lịch (null nếu KTV phụ trách thiết bị tự làm).
    private MaintenanceScheduleSubstitution activeSubstitution(MaintenanceSchedule s) {
        if (substitutionRepository == null || s == null || s.getId() == null) {
            return null;
        }
        List<MaintenanceScheduleSubstitution> active = substitutionRepository
                .findByScheduleIdAndStatusOrderByCreatedAtDesc(s.getId(), MaintenanceScheduleSubstitution.ACTIVE);
        if (active == null) {
            return null;
        }
        return active.stream().filter(sub -> isCurrentCycle(sub, s)).findFirst().orElse(null);
    }

    /// Huỷ mọi lượt giao thay còn ACTIVE của lịch (Admin xoá lịch, dời hạn, hoặc kỳ đã được người khác hoàn tất).
    private void cancelActiveSubstitutions(MaintenanceSchedule s, LocalDateTime now) {
        if (substitutionRepository == null || s == null || s.getId() == null) {
            return;
        }
        List<MaintenanceScheduleSubstitution> active = substitutionRepository
                .findByScheduleIdAndStatusOrderByCreatedAtDesc(s.getId(), MaintenanceScheduleSubstitution.ACTIVE);
        if (active == null || active.isEmpty()) {
            return;
        }
        for (MaintenanceScheduleSubstitution sub : active) {
            sub.setStatus(MaintenanceScheduleSubstitution.CANCELLED);
            sub.setCancelledAt(now);
        }
        substitutionRepository.saveAll(active);
    }

    /// KTV phụ trách lịch kiểm tra luôn là KTV phụ trách thiết bị: đổi KTV của tủ / drone ⇒ đổi theo.
    /// Lượt giao thay đang hiệu lực mà người thay thế chính là KTV mới thì không còn ý nghĩa ⇒ huỷ.
    private void syncScheduleTechnicianWithDevice(List<MaintenanceSchedule> schedules, Long technicianId) {
        if (schedules == null || schedules.isEmpty()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        List<MaintenanceSchedule> changed = new ArrayList<>();
        for (MaintenanceSchedule s : schedules) {
            if (Objects.equals(s.getAssignedTechnicianId(), technicianId)) {
                continue;
            }
            s.setAssignedTechnicianId(technicianId);
            changed.add(s);
            MaintenanceScheduleSubstitution active = activeSubstitution(s);
            if (active != null && Objects.equals(active.getSubstituteTechnicianId(), technicianId)) {
                active.setStatus(MaintenanceScheduleSubstitution.CANCELLED);
                active.setCancelledAt(now);
                substitutionRepository.save(active);
            }
        }
        if (!changed.isEmpty()) {
            scheduleRepository.saveAll(changed);
        }
    }

    /// Admin giao MỘT kỳ kiểm tra đã quá hạn cho KTV khác (KTV thay thế). Chỉ áp dụng khi kỳ hiện tại
    /// quá hạn mà chưa ai kiểm tra; KTV phụ trách thiết bị vẫn giữ các kỳ sau. Chọn lại chính KTV phụ
    /// trách thiết bị ⇒ trả kỳ về cho người đó (huỷ lượt giao thay).
    @Transactional
    public MaintenanceScheduleResponse assignSubstituteTechnician(
            Long id, Long technicianId, String reason, Long actorUserId) {
        MaintenanceSchedule schedule = scheduleRepository
                .findById(id)
                .orElseThrow(() -> new NotFoundException("MaintenanceSchedule", id));
        if (!Boolean.TRUE.equals(schedule.getActive()) || schedule.getDeletedAt() != null) {
            throw new BusinessException("SCHEDULE_INACTIVE", "Lịch kiểm tra đã ngưng", HttpStatus.CONFLICT);
        }
        assertNotInspectionInProgress(schedule);
        if (technicianId == null) {
            throw new BusinessException(
                    "SUBSTITUTE_TECHNICIAN_REQUIRED", "Vui lòng chọn KTV thực hiện kỳ kiểm tra quá hạn");
        }
        MaintenanceScheduleResponse current = toSchedule(schedule);
        if (!Boolean.TRUE.equals(current.overdue())) {
            throw new BusinessException(
                    "SCHEDULE_NOT_OVERDUE",
                    "Chỉ được đổi KTV khi kỳ kiểm tra đã quá hạn mà KTV phụ trách chưa thực hiện",
                    HttpStatus.CONFLICT);
        }
        MaintenanceScheduleSubstitution previous = activeSubstitution(schedule);
        Long performerId = previous != null ? previous.getSubstituteTechnicianId() : schedule.getAssignedTechnicianId();
        if (Objects.equals(performerId, technicianId)) {
            throw new BusinessException(
                    "SUBSTITUTE_SAME_TECHNICIAN", "KTV này đang phụ trách kỳ kiểm tra hiện tại", HttpStatus.CONFLICT);
        }
        boolean backToPrimary = Objects.equals(technicianId, schedule.getAssignedTechnicianId());
        if (!backToPrimary) {
            requireTechnician(technicianId, scheduleTechnicianRole(schedule));
        }
        LocalDateTime now = LocalDateTime.now();
        String normalizedReason = StringUtils.hasText(reason) ? reason.trim() : null;
        if (previous != null) {
            previous.setStatus(MaintenanceScheduleSubstitution.CANCELLED);
            previous.setCancelledAt(now);
            substitutionRepository.save(previous);
            notifySubstitutionRevoked(schedule, previous);
        }
        String actorName = resolveUserName(actorUserId);
        String primaryName = schedule.getAssignedTechnicianId() == null
                ? null
                : resolveUserName(schedule.getAssignedTechnicianId());
        // Nhắc lại từ đầu cho người thực hiện mới (mỗi ngày nhắc 1 lần theo lastDueNotifiedAt).
        schedule.setLastDueNotifiedAt(null);
        MaintenanceSchedule saved = scheduleRepository.save(schedule);
        if (backToPrimary) {
            notifySubstitutionReturnedToPrimary(saved);
            audit(ActionLog.Entry.of("SCHEDULE_SUBSTITUTE_CANCELLED", "SCHEDULE", saved.getId(), saved.getTitle())
                    .locker(saved.getLockerId())
                    .change(previous == null ? null : previous.getSubstituteTechnicianName(), primaryName)
                    .note(normalizedReason), actorUserId, "ADMIN");
            return toSchedule(saved);
        }
        if (substitutionRepository == null) {
            throw new BusinessException(
                    "SUBSTITUTION_UNAVAILABLE", "Chưa hỗ trợ giao KTV thay thế", HttpStatus.SERVICE_UNAVAILABLE);
        }
        MaintenanceScheduleSubstitution sub = new MaintenanceScheduleSubstitution();
        sub.setScheduleId(saved.getId());
        sub.setCycleDueAt(saved.getNextDueAt());
        sub.setOriginalTechnicianId(saved.getAssignedTechnicianId());
        sub.setOriginalTechnicianName(primaryName);
        sub.setSubstituteTechnicianId(technicianId);
        sub.setSubstituteTechnicianName(resolveUserName(technicianId));
        sub.setAssignedBy(actorUserId);
        sub.setAssignedByName(actorName);
        sub.setReason(normalizedReason);
        sub.setStatus(MaintenanceScheduleSubstitution.ACTIVE);
        sub.setCreatedAt(now);
        substitutionRepository.save(sub);
        notifySubstituteAssigned(saved, sub);
        notifyPrimarySubstituted(saved, sub);
        audit(ActionLog.Entry.of("SCHEDULE_SUBSTITUTE_ASSIGNED", "SCHEDULE", saved.getId(), saved.getTitle())
                .locker(saved.getLockerId())
                .change(previous != null ? previous.getSubstituteTechnicianName() : primaryName,
                        sub.getSubstituteTechnicianName())
                .note(normalizedReason), actorUserId, "ADMIN");
        return toSchedule(saved);
    }

    private String scheduleTargetLabel(MaintenanceSchedule schedule) {
        return schedule.getLockerId() != null
                ? "tủ " + lockerLabel(schedule.getLockerId())
                : "drone " + droneLabel(schedule.getDroneUnitId());
    }

    private Long scheduleDeviceTechnicianId(MaintenanceSchedule schedule) {
        if (schedule.getLockerId() != null) {
            return lockerRepository.findById(schedule.getLockerId())
                    .map(LockerUnit::getAssignedTechnicianId)
                    .orElse(null);
        }
        if (schedule.getDroneUnitId() != null) {
            return droneUnitRepository.findById(schedule.getDroneUnitId())
                    .map(DroneUnit::getAssignedTechnicianId)
                    .orElse(null);
        }
        return null;
    }

    private static String vnDateLabel(LocalDateTime at) {
        if (at == null) {
            return "";
        }
        return at.atZone(java.time.ZoneId.systemDefault())
                .withZoneSameInstant(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))
                .toLocalDate()
                .format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
    }

    private String scheduleEventType(MaintenanceSchedule schedule) {
        return schedule.getLockerId() != null ? DomainEventNames.LOCKER_SCHEDULE_DUE : DRONE_SCHEDULE_DUE;
    }

    private void notifySubstituteAssigned(MaintenanceSchedule schedule, MaintenanceScheduleSubstitution sub) {
        String primary = StringUtils.hasText(sub.getOriginalTechnicianName())
                ? "KTV " + sub.getOriginalTechnicianName()
                : "KTV phụ trách thiết bị";
        String reasonPart = StringUtils.hasText(sub.getReason()) ? " Lý do: " + sub.getReason() + "." : "";
        String msg = "Admin giao bạn kiểm tra thay kỳ quá hạn (hạn " + vnDateLabel(sub.getCycleDueAt()) + ") của lịch \""
                + schedule.getTitle() + "\" tại " + scheduleTargetLabel(schedule)
                + ". Bạn chỉ phụ trách 1 lần này; các kỳ sau vẫn do " + primary + " phụ trách." + reasonPart;
        publishStaffNotification(
                scheduleEventType(schedule), sub.getSubstituteTechnicianId(), schedule.getId(), "MAINTENANCE_SCHEDULE",
                "Được giao kiểm tra thay 1 kỳ", msg);
    }

    private void notifyPrimarySubstituted(MaintenanceSchedule schedule, MaintenanceScheduleSubstitution sub) {
        if (schedule.getAssignedTechnicianId() == null) {
            return;
        }
        String substitute = StringUtils.hasText(sub.getSubstituteTechnicianName())
                ? sub.getSubstituteTechnicianName()
                : "KTV #" + sub.getSubstituteTechnicianId();
        String msg = "Kỳ kiểm tra định kỳ \"" + schedule.getTitle() + "\" tại " + scheduleTargetLabel(schedule)
                + " (hạn " + vnDateLabel(sub.getCycleDueAt()) + ") đã quá hạn và được Admin phân công cho KTV "
                + substitute + ". Các kỳ sau bạn vẫn tiếp tục phụ trách kiểm tra.";
        publishStaffNotification(
                scheduleEventType(schedule), schedule.getAssignedTechnicianId(), schedule.getId(), "MAINTENANCE_SCHEDULE",
                "Kỳ kiểm tra quá hạn đã giao cho KTV khác", msg);
    }

    private void notifySubstitutionRevoked(MaintenanceSchedule schedule, MaintenanceScheduleSubstitution sub) {
        String msg = "Admin đã thu hồi kỳ kiểm tra thay (hạn " + vnDateLabel(sub.getCycleDueAt()) + ") của lịch \""
                + schedule.getTitle() + "\" tại " + scheduleTargetLabel(schedule) + ". Bạn không cần thực hiện kỳ này nữa.";
        publishStaffNotification(
                scheduleEventType(schedule), sub.getSubstituteTechnicianId(), schedule.getId(), "MAINTENANCE_SCHEDULE",
                "Kỳ kiểm tra thay đã được thu hồi", msg);
    }

    private void notifySubstitutionReturnedToPrimary(MaintenanceSchedule schedule) {
        if (schedule.getAssignedTechnicianId() == null) {
            return;
        }
        String msg = "Admin đã trả lại cho bạn kỳ kiểm tra quá hạn (hạn " + vnDateLabel(schedule.getNextDueAt())
                + ") của lịch \"" + schedule.getTitle() + "\" tại " + scheduleTargetLabel(schedule)
                + ". Vui lòng thực hiện kiểm tra ngay.";
        publishStaffNotification(
                scheduleEventType(schedule), schedule.getAssignedTechnicianId(), schedule.getId(), "MAINTENANCE_SCHEDULE",
                "Kỳ kiểm tra quá hạn được trả lại", msg);
    }

    /// KTV đã kiểm tra xong lần này: dời mốc đến hạn = now + intervalDays.
    @Transactional
    public MaintenanceScheduleResponse completeSchedule(Long id) {
        return completeSchedule(id, null, null, true);
    }

    @Transactional
    public MaintenanceScheduleResponse completeSchedule(
            Long id, CompleteScheduleRequest req, Long actorUserId) {
        return completeSchedule(id, req, actorUserId, true);
    }

    @Transactional
    public MaintenanceScheduleResponse completeSchedule(
            Long id, CompleteScheduleRequest req, Long actorUserId, boolean admin, String technicianTarget) {
        return completeScheduleInternal(id, req, actorUserId, admin, technicianTarget);
    }

    /// Hoàn tất một lượt kiểm tra định kỳ + lưu biên bản. ĐẠT ⇒ hạn kế tiếp = now + chu kỳ.
    /// KHÔNG ĐẠT (lịch của tủ) ⇒ không dời hạn; tự mở phiếu gắn lịch, giao cho KTV vừa kiểm tra;
    /// phiếu đóng mới dời hạn. Chỉ KTV phụ trách lịch (hoặc ADMIN) được hoàn tất.
    @Transactional
    public MaintenanceScheduleResponse completeSchedule(
            Long id, CompleteScheduleRequest req, Long actorUserId, boolean admin) {
        return completeScheduleInternal(id, req, actorUserId, admin, null);
    }

    /// KTV bấm "Bắt đầu kiểm tra" lịch drone: khoá drone ở MAINTENANCE để không nhận chuyến bay cho tới khi
    /// quản trị viên ghi nhận ĐẠT (KHÔNG ĐẠT ⇒ FAULT theo phiếu). Gọi lại khi đã bắt đầu thì giữ nguyên.
    @Transactional
    public MaintenanceScheduleResponse startScheduleInspection(
            Long id, Long actorUserId, boolean admin, String technicianTarget) {
        MaintenanceSchedule schedule =
                scheduleRepository
                        .findById(id)
                        .orElseThrow(() -> new NotFoundException("MaintenanceSchedule", id));
        requireScheduleTarget(schedule, technicianTarget);
        if (schedule.getDroneUnitId() == null) {
            throw new BusinessException(
                    "SCHEDULE_NOT_DRONE", "Chỉ lịch kiểm tra drone mới có bước bắt đầu kiểm tra",
                    HttpStatus.BAD_REQUEST);
        }
        LocalDateTime now = LocalDateTime.now();
        requireCanPerformInspection(schedule, actorUserId, admin, now);
        if (schedule.getInspectionStartedAt() != null) {
            return toSchedule(schedule);
        }
        DroneUnit unit = findDroneUnit(schedule.getDroneUnitId());
        if (DroneStatus.onMission(unit.getStatus())) {
            throw new BusinessException(
                    "DRONE_ACTIVE_MISSION",
                    "Drone " + unit.getCode() + " đang có nhiệm vụ bay, chưa thể bắt đầu kiểm tra",
                    HttpStatus.CONFLICT);
        }
        schedule.setInspectionStartedAt(now);
        MaintenanceSchedule saved = scheduleRepository.save(schedule);
        appendDroneLog(unit.getId(), "Bắt đầu kiểm tra: " + saved.getTitle(), actorUserId);
        synchronizeDroneOperationalStatus(unit.getId(), actorUserId);
        return toSchedule(saved);
    }

    /// Điều kiện để thực hiện kỳ kiểm tra hiện tại (bắt đầu hoặc nộp biên bản). Trả về lượt giao thay đang hiệu lực.
    private MaintenanceScheduleSubstitution requireCanPerformInspection(
            MaintenanceSchedule schedule, Long actorUserId, boolean admin, LocalDateTime now) {
        if (!Boolean.TRUE.equals(schedule.getActive())) {
            throw new BusinessException("SCHEDULE_INACTIVE", "Lịch kiểm tra đã ngưng", HttpStatus.CONFLICT);
        }
        if (!admin && schedule.getEndDate() != null && now.isAfter(schedule.getEndDate())) {
            throw new BusinessException("SCHEDULE_ENDED", "Lịch kiểm tra đã kết thúc", HttpStatus.CONFLICT);
        }
        if (!admin && schedule.getNextDueAt() != null && now.isBefore(schedule.getNextDueAt())) {
            throw new BusinessException("SCHEDULE_NOT_DUE", "Lịch kiểm tra chưa đến hạn thực hiện", HttpStatus.CONFLICT);
        }
        // Kỳ quá hạn đã được Admin giao thay ⇒ chỉ KTV thay thế làm kỳ này; KTV phụ trách thiết bị làm các kỳ sau.
        MaintenanceScheduleSubstitution activeSub = activeSubstitution(schedule);
        Long performerId = activeSub != null ? activeSub.getSubstituteTechnicianId() : schedule.getAssignedTechnicianId();
        if (!admin && performerId != null && !performerId.equals(actorUserId)) {
            if (activeSub != null && Objects.equals(actorUserId, schedule.getAssignedTechnicianId())) {
                String who = StringUtils.hasText(activeSub.getSubstituteTechnicianName())
                        ? activeSub.getSubstituteTechnicianName()
                        : "KTV #" + activeSub.getSubstituteTechnicianId();
                throw new BusinessException(
                        "SCHEDULE_SUBSTITUTED",
                        "Kỳ kiểm tra này đã quá hạn và được Admin phân công cho KTV " + who
                                + ". Các kỳ sau bạn vẫn phụ trách.",
                        HttpStatus.FORBIDDEN);
            }
            throw new BusinessException(
                    "SCHEDULE_NOT_ASSIGNED", "Chỉ KTV phụ trách lịch mới hoàn tất được lần kiểm tra",
                    HttpStatus.FORBIDDEN);
        }
        Long pendingReportId = schedule.getPendingReportId();
        if (pendingReportId != null && reportRepository.findById(pendingReportId)
                .filter(r -> OPEN_REPORT_STATUSES.contains(r.getStatus())).isPresent()) {
            throw new BusinessException(
                    "SCHEDULE_PENDING_REPORT",
                    "Lần kiểm tra trước chưa đạt — hoàn tất phiếu RPT-" + pendingReportId + " trước",
                    HttpStatus.CONFLICT);
        }
        return activeSub;
    }

    private MaintenanceScheduleResponse completeScheduleInternal(
            Long id, CompleteScheduleRequest req, Long actorUserId, boolean admin, String technicianTarget) {
        MaintenanceSchedule schedule =
                scheduleRepository
                        .findById(id)
                        .orElseThrow(() -> new NotFoundException("MaintenanceSchedule", id));
        requireScheduleTarget(schedule, technicianTarget);

        LocalDateTime now = LocalDateTime.now();
        boolean hasOpenPending = schedule.getPendingReportId() != null
                && reportRepository.findById(schedule.getPendingReportId())
                        .filter(r -> OPEN_REPORT_STATUSES.contains(r.getStatus()))
                        .isPresent();
        MaintenanceInspectionLog latestLog =
                inspectionLogRepository.findFirstByScheduleIdOrderByCreatedAtDesc(schedule.getId()).orElse(null);
        MaintenanceInspectionLog pendingAdminReviewLog =
                (admin && isAwaitingAdminReview(schedule, latestLog, now, hasOpenPending))
                        ? latestLog
                        : null;

        // Trường hợp 1: Admin nghiệm thu/ghi nhận lại biên bản mà KTV vừa hoàn thành
        if (pendingAdminReviewLog != null) {
            InspectionOutcome outcome = evaluateInspection(schedule, req);
            int currentRejects = pendingAdminReviewLog.getAdminRejectionCount() == null
                    ? 0
                    : pendingAdminReviewLog.getAdminRejectionCount();

            boolean opensReport = outcome.failed()
                    && (schedule.getLockerId() != null || schedule.getDroneUnitId() != null);
            boolean shouldEscalate = false;
            LockerReport linkedReport = null;
            Long reassignedTechId = null;

            if (outcome.failed()) {
                if (Boolean.TRUE.equals(pendingAdminReviewLog.getEscalated())
                        || currentRejects >= MAX_ADMIN_REJECTIONS) {
                    throw new BusinessException(
                            "SCHEDULE_REVIEW_REJECTION_LIMIT",
                            "Lượt kiểm tra này đã đạt giới hạn " + MAX_ADMIN_REJECTIONS
                                    + " lần từ chối nghiệm thu và đã được leo thang sự cố khẩn cấp.",
                            HttpStatus.CONFLICT);
                }
                if (!hasAdminRejectionReason(req)) {
                    throw new BusinessException(
                            "ADMIN_REJECT_REASON_REQUIRED",
                            "Vui lòng nhập lý do cụ thể khi đánh giá không đạt.",
                            HttpStatus.BAD_REQUEST);
                }
            }

            pendingAdminReviewLog.setAdminReviewerId(actorUserId);
            pendingAdminReviewLog.setAdminReviewerName(resolveUserName(actorUserId));
            pendingAdminReviewLog.setAdminStatus(outcome.status());
            pendingAdminReviewLog.setAdminNote(req != null ? normalizeText(req.note()) : null);
            List<String> adminTopPhotos = req != null && req.photoUrls() != null ? req.photoUrls() : List.of();
            if (!adminTopPhotos.isEmpty()) {
                pendingAdminReviewLog.setAdminPhotoUrls(String.join(",", adminTopPhotos));
            }
            pendingAdminReviewLog.setAdminChecklistResults(outcome.checklistResults());
            pendingAdminReviewLog.setAdminReviewedAt(now);

            List<String> allAdminPhotos = collectAllInspectionPhotos(req);
            if (opensReport) {
                int nextRejectCount = currentRejects + 1;
                shouldEscalate = nextRejectCount >= MAX_ADMIN_REJECTIONS;

                Long defaultAssigneeId = pendingAdminReviewLog.getSubstitutionId() != null
                                && pendingAdminReviewLog.getTechnicianId() != null
                        ? pendingAdminReviewLog.getTechnicianId()
                        : schedule.getAssignedTechnicianId();
                Long requestedReassignId = req != null ? req.reassignTechnicianId() : null;
                Long assigneeId = requestedReassignId != null ? requestedReassignId : defaultAssigneeId;
                if (requestedReassignId != null && !Objects.equals(requestedReassignId, defaultAssigneeId)) {
                    reassignedTechId = requestedReassignId;
                }
                Long reporterId = actorUserId != null ? actorUserId : assigneeId;

                Long priorReportId = pendingAdminReviewLog.getAdminCreatedReportId() != null
                        ? pendingAdminReviewLog.getAdminCreatedReportId()
                        : pendingAdminReviewLog.getCreatedReportId();
                CompleteScheduleRequest reportReq = buildAdminRejectionReportRequest(
                        req, outcome, nextRejectCount, shouldEscalate, priorReportId);

                if (shouldEscalate) {
                    // Vòng 2 (chạm trần 2/2): Leo thang thành sự cố khẩn cấp độc lập, khoá thiết bị bảo trì chuyên sâu
                    // và tách khỏi vòng lặp lịch định kỳ để tránh lặp vô hạn.
                    if (schedule.getLockerId() != null) {
                        linkedReport = openEscalatedLockerReport(
                                schedule, reportReq, outcome, reporterId, assigneeId, priorReportId);
                    } else if (schedule.getDroneUnitId() != null) {
                        linkedReport = markDroneMaintenanceFailure(
                                schedule.getDroneUnitId(),
                                null,
                                reportReq,
                                outcome,
                                reporterId,
                                assigneeId,
                                "[KHẨN CẤP - LEO THANG] " + schedule.getTitle());
                    }
                    pendingAdminReviewLog.setAdminRejectionCount(nextRejectCount);
                    pendingAdminReviewLog.setEscalated(true);
                    if (linkedReport != null) {
                        pendingAdminReviewLog.setEscalatedReportId(linkedReport.getId());
                        if (!allAdminPhotos.isEmpty()) {
                            attachmentService.attachFromInspectionUrls(linkedReport, allAdminPhotos, actorUserId);
                        }
                    }
                    // Tách khỏi hàng chờ pendingReportId của chu kỳ kiểm tra định kỳ
                    schedule.setPendingReportId(null);
                    schedule.setLastResult("FAILED");
                } else {
                    // Vòng 1: Mở phiếu sự cố MỚI (không ghép đè vào phiếu KTV cũ đã đóng như RPT-87),
                    // gắn pendingReportId và giữ nguyên hạn cho tới khi KTV khắc phục xong.
                    if (schedule.getLockerId() != null) {
                        linkedReport = openInspectionReport(schedule, reportReq, outcome, reporterId, assigneeId);
                    } else if (schedule.getDroneUnitId() != null) {
                        linkedReport = markDroneMaintenanceFailure(
                                schedule.getDroneUnitId(),
                                schedule.getId(),
                                reportReq,
                                outcome,
                                reporterId,
                                assigneeId,
                                schedule.getTitle());
                    }
                    pendingAdminReviewLog.setAdminRejectionCount(nextRejectCount);
                    if (linkedReport != null) {
                        schedule.setPendingReportId(linkedReport.getId());
                        schedule.setLastResult("FAILED");
                        schedule.setActive(true);
                        if (schedule.getNextDueAt() != null && schedule.getNextDueAt().isAfter(now)) {
                            schedule.setNextDueAt(now);
                        }
                        pendingAdminReviewLog.setAdminCreatedReportId(linkedReport.getId());
                        if (!allAdminPhotos.isEmpty()) {
                            attachmentService.attachFromInspectionUrls(linkedReport, allAdminPhotos, actorUserId);
                        }
                    }
                }

                pendingAdminReviewLog.setAdminRejectionHistory(appendAdminRejectionHistory(
                        pendingAdminReviewLog.getAdminRejectionHistory(),
                        nextRejectCount,
                        actorUserId,
                        pendingAdminReviewLog.getAdminReviewerName(),
                        now,
                        extractAdminRejectionReason(req, outcome),
                        outcome.failedItems(),
                        linkedReport != null ? linkedReport.getId() : null,
                        reassignedTechId,
                        reassignedTechId != null ? resolveUserName(reassignedTechId) : null,
                        shouldEscalate));
            }

            // Drone chỉ trở lại hoạt động khi quản trị viên ghi nhận ĐẠT. Từ chối vòng 1 ⇒ vẫn giữ (phiếu mới
            // đưa drone về FAULT, xử lý xong phiếu lại chờ nghiệm thu). Leo thang ⇒ tách khỏi lịch, drone theo phiếu khẩn cấp.
            boolean releaseDrone = schedule.getDroneUnitId() != null && (!outcome.failed() || shouldEscalate);
            if (releaseDrone) {
                schedule.setInspectionStartedAt(null);
            }
            MaintenanceSchedule saved = scheduleRepository.save(schedule);
            inspectionLogRepository.save(pendingAdminReviewLog);
            if (releaseDrone) {
                synchronizeDroneOperationalStatus(saved.getDroneUnitId(), actorUserId);
            }
            Long reportedId = linkedReport != null
                    ? linkedReport.getId()
                    : (pendingAdminReviewLog.getAdminCreatedReportId() != null
                            ? pendingAdminReviewLog.getAdminCreatedReportId()
                            : pendingAdminReviewLog.getCreatedReportId());
            String reviewNote = linkedReport != null
                    ? (shouldEscalate
                            ? "Leo thang sự cố khẩn cấp RPT-" + linkedReport.getId()
                            : "Mở phiếu RPT-" + linkedReport.getId())
                    : null;
            if (req != null && StringUtils.hasText(req.note())) {
                reviewNote = reviewNote == null ? req.note().trim() : reviewNote + " · " + req.note().trim();
            }
            audit(ActionLog.Entry.of(
                            shouldEscalate ? "SCHEDULE_ESCALATED" : "SCHEDULE_REVIEWED",
                            "SCHEDULE",
                            saved.getId(),
                            saved.getTitle())
                    .locker(saved.getLockerId())
                    .change(pendingAdminReviewLog.getStatus(), shouldEscalate ? "ESCALATED" : outcome.status())
                    .note(reviewNote), actorUserId, "ADMIN");
            notifyTechnicianScheduleReviewed(
                    saved,
                    pendingAdminReviewLog,
                    pendingAdminReviewLog.getAdminReviewerName(),
                    outcome.failed(),
                    reportedId,
                    shouldEscalate
                            ? "[LEO THANG KHẨN CẤP] " + (req != null && StringUtils.hasText(req.note()) ? req.note().trim() : "Đã vượt giới hạn 2 lần từ chối nghiệm thu")
                            : (req != null ? req.note() : null),
                    actorUserId);
            return toSchedule(saved);
        }

        // Trường hợp 2: KTV hoàn tất kiểm tra định kỳ (hoặc Admin ghi nhận trực tiếp cho dữ liệu/test cũ)
        MaintenanceScheduleSubstitution activeSub = requireCanPerformInspection(schedule, actorUserId, admin, now);
        Long performerId = activeSub != null ? activeSub.getSubstituteTechnicianId() : schedule.getAssignedTechnicianId();
        InspectionOutcome outcome = evaluateInspection(schedule, req);
        // Cả lịch tủ và lịch drone khi KHÔNG ĐẠT đều mở phiếu sự cố, gắn pendingReportId và giữ nguyên hạn
        // kế tiếp cho tới khi phiếu được nghiệm thu xong (WF04-026, WF04-027 / BUG-WF04-01).
        boolean opensReport = outcome.failed()
                && (schedule.getLockerId() != null || schedule.getDroneUnitId() != null);

        // Drone: KTV nộp biên bản chưa trả drone về hoạt động — giữ MAINTENANCE tới khi quản trị viên ghi nhận ĐẠT
        // (app cũ không gọi /start thì giữ từ lúc nộp). Admin tự ghi biên bản là đã nghiệm thu ⇒ nhả luôn.
        if (schedule.getDroneUnitId() != null) {
            schedule.setInspectionStartedAt(admin
                    ? null
                    : (schedule.getInspectionStartedAt() != null ? schedule.getInspectionStartedAt() : now));
        }
        schedule.setLastDoneAt(now);
        schedule.setLastResult(outcome.failed() ? "FAILED" : "PASSED");
        schedule.setPendingReportId(null);
        boolean oneTime = isOneTimeSchedule(schedule);
        if (!opensReport) {
            if (oneTime) {
                schedule.setActive(false);
            } else {
                LocalDateTime nextDue = now.plusDays(schedule.getIntervalDays());
                if (schedule.getEndDate() != null && nextDue.isAfter(schedule.getEndDate())) {
                    schedule.setActive(false);
                } else {
                    schedule.setNextDueAt(nextDue);
                    schedule.setLastDueNotifiedAt(null);
                }
            }
        }

        MaintenanceInspectionLog inspectionLog = new MaintenanceInspectionLog();
        inspectionLog.setScheduleId(schedule.getId());
        inspectionLog.setLockerId(schedule.getLockerId());
        inspectionLog.setDroneUnitId(schedule.getDroneUnitId());

        // KTV ghi biên bản cho chính mình. Admin ghi hộ: người kiểm tra là KTV được chọn, không chọn
        // thì là KTV phụ trách lịch. Phiếu KHÔNG ĐẠT giao cho người kiểm tra đó chứ không giao cho tài
        // khoản admin; không xác định được thì định tuyến như phiếu thường.
        Long inspectorId = admin
                ? (req != null && req.technicianId() != null ? req.technicianId() : performerId)
                : actorUserId;
        Long techId = inspectorId != null ? inspectorId : actorUserId;
        inspectionLog.setTechnicianId(techId);
        boolean doneBySubstitute = activeSub != null && Objects.equals(techId, activeSub.getSubstituteTechnicianId());
        if (doneBySubstitute) {
            inspectionLog.setSubstitutionId(activeSub.getId());
        }

        String techName = techId != null
                ? resolveLiveUserName(techId, admin && req != null ? req.technicianName() : null, new HashMap<>())
                : (admin && req != null ? normalizeText(req.technicianName()) : null);
        inspectionLog.setTechnicianName(techName);
        inspectionLog.setStatus(outcome.status());
        inspectionLog.setNote(req != null ? normalizeText(req.note()) : null);
        if (req != null && req.photoUrls() != null && !req.photoUrls().isEmpty()) {
            inspectionLog.setPhotoUrls(String.join(",", req.photoUrls()));
        }
        inspectionLog.setChecklistResults(outcome.checklistResults());

        // Nếu Admin ghi trực tiếp không qua biên bản KTV trước đó, điền sẵn thông tin admin duyệt
        if (admin) {
            inspectionLog.setAdminReviewerId(actorUserId);
            inspectionLog.setAdminReviewerName(resolveUserName(actorUserId));
            inspectionLog.setAdminStatus(outcome.status());
            inspectionLog.setAdminNote(req != null ? normalizeText(req.note()) : null);
            if (req != null && req.photoUrls() != null && !req.photoUrls().isEmpty()) {
                inspectionLog.setAdminPhotoUrls(String.join(",", req.photoUrls()));
            }
            inspectionLog.setAdminChecklistResults(outcome.checklistResults());
            inspectionLog.setAdminReviewedAt(now);
        }

        LockerReport createdReport = null;
        if (opensReport) {
            if (schedule.getLockerId() != null) {
                createdReport = openInspectionReport(schedule, req, outcome, techId, inspectorId);
            } else if (schedule.getDroneUnitId() != null) {
                createdReport = markDroneMaintenanceFailure(
                        schedule.getDroneUnitId(), schedule.getId(), req, outcome, techId, inspectorId, schedule.getTitle());
            }
            if (createdReport != null) {
                schedule.setPendingReportId(createdReport.getId());
                inspectionLog.setCreatedReportId(createdReport.getId());
                List<String> allPhotos = collectAllInspectionPhotos(req);
                if (!allPhotos.isEmpty()) {
                    attachmentService.attachFromInspectionUrls(createdReport, allPhotos, techId);
                }
            }
        }
        MaintenanceSchedule saved = scheduleRepository.save(schedule);
        inspectionLogRepository.save(inspectionLog);
        if (activeSub != null) {
            // Kỳ giao thay đã có biên bản ⇒ đóng lượt giao thay; người khác hoàn tất thay (Admin ghi hộ) ⇒ huỷ.
            if (doneBySubstitute) {
                activeSub.setStatus(MaintenanceScheduleSubstitution.COMPLETED);
                activeSub.setInspectionLogId(inspectionLog.getId());
                activeSub.setCompletedAt(now);
            } else {
                activeSub.setStatus(MaintenanceScheduleSubstitution.CANCELLED);
                activeSub.setCancelledAt(now);
            }
            substitutionRepository.save(activeSub);
        }
        String inspectionNote = (createdReport != null ? "Mở phiếu RPT-" + createdReport.getId() : null);
        if (req != null && StringUtils.hasText(req.note())) {
            inspectionNote = inspectionNote == null ? req.note().trim() : inspectionNote + " · " + req.note().trim();
        }
        audit(ActionLog.Entry.of("SCHEDULE_COMPLETED", "SCHEDULE", saved.getId(), saved.getTitle())
                .locker(saved.getLockerId())
                .change(null, saved.getLastResult())
                .note(inspectionNote), actorUserId, admin ? "ADMIN" : null);
        if (saved.getLockerId() != null && !outcome.failed()) {
            restoreLockerFromScheduleIfEligible(saved.getLockerId());
        }
        if (saved.getDroneUnitId() != null && !outcome.failed()) {
            synchronizeDroneOperationalStatus(saved.getDroneUnitId(), techId);
        }
        // KTV vừa hoàn thành kiểm tra:
        // - Nếu Đạt (không phát sinh phiếu sự cố đang mở) ⇒ thông báo ngay để Admin ghi nhận.
        // - Nếu Không đạt và đã mở phiếu sự cố ⇒ chưa thông báo ghi nhận; phải chờ KTV xử lý xong phiếu sự cố trước.
        if (!admin) {
            if (!opensReport || createdReport == null) {
                notifyAdminsScheduleAwaitingReview(
                        saved, techName, outcome.failed(), null);
            }
        } else {
            notifyTechnicianScheduleReviewed(
                    saved,
                    inspectionLog,
                    inspectionLog.getAdminReviewerName(),
                    outcome.failed(),
                    createdReport != null ? createdReport.getId() : null,
                    req != null ? req.note() : null,
                    actorUserId);
        }
        return toSchedule(saved);
    }

    private static List<String> collectAllInspectionPhotos(CompleteScheduleRequest req) {
        if (req == null) {
            return List.of();
        }
        java.util.LinkedHashSet<String> urls = new java.util.LinkedHashSet<>();
        if (req.photoUrls() != null) {
            for (String u : req.photoUrls()) {
                if (StringUtils.hasText(u)) {
                    urls.add(u.trim());
                }
            }
        }
        if (req.items() != null) {
            for (InspectionItemResult item : req.items()) {
                if (item.photoUrls() != null) {
                    for (String u : item.photoUrls()) {
                        if (StringUtils.hasText(u)) {
                            urls.add(u.trim());
                        }
                    }
                }
            }
        }
        return new ArrayList<>(urls);
    }

    @Transactional(readOnly = true)
    public void requireScheduleTarget(Long id, String technicianTarget) {
        MaintenanceSchedule schedule = scheduleRepository
                .findById(id)
                .orElseThrow(() -> new NotFoundException("MaintenanceSchedule", id));
        requireScheduleTarget(schedule, technicianTarget);
    }

    private void requireScheduleTarget(MaintenanceSchedule schedule, String technicianTarget) {
        if (technicianTarget == null) {
            return;
        }
        boolean allowed = "DRONE".equalsIgnoreCase(technicianTarget)
                ? schedule.getDroneUnitId() != null
                : "LOCKER".equalsIgnoreCase(technicianTarget) && schedule.getLockerId() != null;
        if (!allowed) {
            throw new BusinessException(
                    "SCHEDULE_TARGET_FORBIDDEN",
                    "Lịch bảo trì không thuộc mảng kỹ thuật viên đang đăng nhập",
                    HttpStatus.FORBIDDEN);
        }
    }

    private static final Set<String> LEGACY_PASSED_STATUSES = Set.of("PASSED", "ATTENTION");
    private static final Set<String> LEGACY_FAILED_STATUSES = Set.of("DEFECT_DETECTED", "FAILED");
    private static final Set<String> INSPECTION_ITEM_RESULTS = Set.of("PASS", "FAIL", "NA");
    private static final com.fasterxml.jackson.databind.ObjectMapper JSON =
            new com.fasterxml.jackson.databind.ObjectMapper();

    /// `status` ghi vào biên bản; `checklistResults` là JSON các mục khi client gửi `items`.
    private record InspectionOutcome(String status, boolean failed, String checklistResults, List<String> failedItems) {
    }

    /// Có `items` ⇒ đối chiếu checklist của lịch (đủ mục, không mục lạ) và tự suy kết quả: một mục
    /// FAIL là KHÔNG ĐẠT. Client cũ không gửi `items` ⇒ dùng `status` (PASSED/ATTENTION là đạt).
    private InspectionOutcome evaluateInspection(MaintenanceSchedule schedule, CompleteScheduleRequest req) {
        if (req == null || req.items() == null || req.items().isEmpty()) {
            String status = req == null || !StringUtils.hasText(req.status())
                    ? "PASSED"
                    : req.status().trim().toUpperCase(Locale.ROOT);
            if (!LEGACY_PASSED_STATUSES.contains(status) && !LEGACY_FAILED_STATUSES.contains(status)) {
                throw new BusinessException("INSPECTION_STATUS_INVALID", "Kết quả kiểm tra không hợp lệ: " + status);
            }
            return new InspectionOutcome(
                    status, LEGACY_FAILED_STATUSES.contains(status), req == null ? null : req.checklistResults(),
                    List.of());
        }
        List<String> expected = checklistItems(schedule.getChecklist());
        Map<String, InspectionItemResult> byLabel = new java.util.LinkedHashMap<>();
        for (InspectionItemResult item : req.items()) {
            String label = item.label().trim();
            String result = item.result().trim().toUpperCase(Locale.ROOT);
            if (!INSPECTION_ITEM_RESULTS.contains(result)) {
                throw new BusinessException(
                        "INSPECTION_ITEM_RESULT_INVALID", "Mục \"" + label + "\" phải là PASS, FAIL hoặc NA");
            }
            if (!expected.isEmpty() && !expected.contains(label)) {
                throw new BusinessException("CHECKLIST_ITEM_UNKNOWN", "Mục \"" + label + "\" không có trong checklist của lịch");
            }
            String note = StringUtils.hasText(item.note()) ? item.note().trim() : null;
            List<String> itemPhotos = item.photoUrls() == null
                    ? null
                    : item.photoUrls().stream().filter(StringUtils::hasText).map(String::trim).toList();
            if (itemPhotos != null && itemPhotos.isEmpty()) {
                itemPhotos = null;
            }
            if (byLabel.put(label, new InspectionItemResult(label, result, note, itemPhotos)) != null) {
                throw new BusinessException("CHECKLIST_ITEM_DUPLICATE", "Mục \"" + label + "\" bị gửi hai lần");
            }
        }
        List<String> missing = expected.stream().filter(label -> !byLabel.containsKey(label)).toList();
        if (!missing.isEmpty()) {
            throw new BusinessException("CHECKLIST_INCOMPLETE", "Chưa đánh giá: " + String.join("; ", missing));
        }
        List<String> failedItems = byLabel.values().stream()
                .filter(item -> "FAIL".equals(item.result()))
                .map(InspectionItemResult::label)
                .toList();
        String json;
        try {
            json = JSON.writeValueAsString(byLabel.values());
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException("Could not serialise inspection items", ex);
        }
        boolean failed = !failedItems.isEmpty();
        return new InspectionOutcome(failed ? "FAILED" : "PASSED", failed, json, failedItems);
    }

    /// Checklist lưu dạng văn bản; tách theo dòng hoặc ';' (web cũ nối bằng "; ").
    static List<String> checklistItems(String checklist) {
        if (!StringUtils.hasText(checklist)) {
            return List.of();
        }
        return java.util.Arrays.stream(checklist.split("\\r?\\n|;"))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .distinct()
                .toList();
    }

    /// Chuẩn hoá tiếng Việt bỏ dấu, chữ thường, gộp khoảng trắng để so sánh trùng/chứa tiêu chí.
    static String normalizeCriteria(String raw) {
        if (!StringUtils.hasText(raw)) {
            return "";
        }
        String decomposed = java.text.Normalizer.normalize(raw.trim(), java.text.Normalizer.Form.NFD);
        String noAccents = decomposed.replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replace('đ', 'd')
                .replace('Đ', 'd');
        return noAccents.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    private static void validateChecklist(String checklist) {
        if (!StringUtils.hasText(checklist)) {
            return;
        }
        String[] parts = checklist.split("\\r?\\n|;");
        List<String> rawItems = new ArrayList<>();
        List<String> normItems = new ArrayList<>();
        for (String part : parts) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            String norm = normalizeCriteria(trimmed);
            for (int i = 0; i < normItems.size(); i++) {
                String existingNorm = normItems.get(i);
                if (existingNorm.contains(norm) || norm.contains(existingNorm)) {
                    throw new BusinessException(
                            "CHECKLIST_ITEM_DUPLICATE",
                            "Tiêu chí \"" + trimmed + "\" bị trùng hoặc chứa nội dung tiêu chí \"" + rawItems.get(i) + "\"");
                }
            }
            rawItems.add(trimmed);
            normItems.add(norm);
        }
    }

    private static LocalDateTime normalizeEndDate(LocalDateTime endDate) {
        if (endDate == null) {
            return null;
        }
        if (endDate.getHour() == 0 && endDate.getMinute() == 0 && endDate.getSecond() == 0) {
            return endDate.withHour(23).withMinute(59).withSecond(59);
        }
        return endDate;
    }

    private static void validateIntervalWithinRange(
            LocalDateTime startAt, LocalDateTime endAt, Integer intervalDays) {
        if (startAt == null || endAt == null || intervalDays == null || intervalDays <= 0) {
            return;
        }
        long maxDays = java.time.temporal.ChronoUnit.DAYS.between(
                startAt.toLocalDate(), endAt.toLocalDate()) + 1;
        if (maxDays >= 1 && intervalDays > maxDays) {
            throw new BusinessException(
                    "SCHEDULE_INTERVAL_EXCEEDS_RANGE",
                    "Chu kỳ lặp tối đa " + maxDays + " ngày (theo khoảng ngày bắt đầu – ngày kết thúc đã chọn)");
        }
    }

    private static String buildFailureReportTitle(
            List<String> failedItems, String targetLabel, String fallbackTitle) {
        if (failedItems != null && !failedItems.isEmpty()) {
            String joined = String.join(", ", failedItems);
            String candidate = "Sự cố " + joined
                    + (StringUtils.hasText(targetLabel) ? " — " + targetLabel : "");
            return candidate.length() <= 250 ? candidate : candidate.substring(0, 247) + "...";
        }
        return fallbackTitle;
    }

    /// Phiếu cho lần kiểm tra KHÔNG ĐẠT: có ô hỏng ⇒ đi qua luồng báo ô hỏng (ô FAULT, gộp phiếu mở
    /// sẵn); không thì phiếu cấp tủ. Giao cho `assigneeId` (KTV vừa kiểm tra); null ⇒ định tuyến.
    private LockerReport openInspectionReport(
            MaintenanceSchedule schedule, CompleteScheduleRequest req, InspectionOutcome outcome,
            Long reporterId, Long assigneeId) {
        String description = req != null && StringUtils.hasText(req.faultReason())
                ? req.faultReason().trim()
                : !outcome.failedItems().isEmpty()
                        ? "Mục không đạt: " + String.join("; ", outcome.failedItems())
                        : req != null && StringUtils.hasText(req.note())
                                ? req.note().trim()
                                : "Phát hiện lỗi trong ca kiểm tra định kỳ";
        LockerReport report;
        LockerUnit locker = lockerRepository.findById(schedule.getLockerId()).orElse(null);
        String targetLabel = locker != null
                ? (StringUtils.hasText(locker.getCode()) ? locker.getCode() : locker.getName())
                : "Kiosk #" + schedule.getLockerId();
        String title = buildFailureReportTitle(
                outcome.failedItems(), targetLabel, "Kiểm tra định kỳ không đạt: " + schedule.getTitle());
        boolean holdBySchedule = locker != null
                && "MAINTENANCE".equalsIgnoreCase(locker.getStatus())
                && MAINTENANCE_SOURCE_SCHEDULE.equals(locker.getMaintenanceSource());
        if (req != null && req.faultBoxId() != null) {
            LockerBox box = findBox(req.faultBoxId());
            if (!schedule.getLockerId().equals(box.getLockerId())) {
                throw new BusinessException("FAULT_BOX_NOT_IN_LOCKER", "Ô báo hỏng không thuộc tủ của lịch kiểm tra");
            }
            report = reportBoxFault(box, description, reporterId, List.of(), assigneeId, title);
        } else {
            LockerReport created = new LockerReport();
            created.setLockerId(schedule.getLockerId());
            created.setCategory(ReportCategory.LOCKER);
            created.setUserId(reporterId == null ? 0L : reporterId);
            created.setTitle(title);
            created.setDescription(description);
            if (holdBySchedule) {
                created.setBlocksLocker(true);
            }
            applyRouting(created, locker, assigneeId);
            report = reportRepository.save(created);
            notifyRouted(report, locker);
        }
        if (holdBySchedule && !Boolean.TRUE.equals(report.getBlocksLocker())) {
            report.setBlocksLocker(true);
            report = reportRepository.save(report);
        }
        if (report.getScheduleId() == null) {
            report.setScheduleId(schedule.getId());
            report = reportRepository.save(report);
        }
        return report;
    }

    private static final int MAX_ADMIN_REJECTIONS = 2;

    private static boolean hasAdminRejectionReason(CompleteScheduleRequest req) {
        if (req == null) return false;
        if (StringUtils.hasText(req.note()) || StringUtils.hasText(req.faultReason())) {
            return true;
        }
        if (req.items() != null) {
            for (InspectionItemResult item : req.items()) {
                if (item != null
                        && "FAIL".equalsIgnoreCase(item.result())
                        && StringUtils.hasText(item.note())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String extractAdminRejectionReason(CompleteScheduleRequest req, InspectionOutcome outcome) {
        List<String> parts = new ArrayList<>();
        if (req != null && req.items() != null) {
            for (InspectionItemResult item : req.items()) {
                if (item != null
                        && "FAIL".equalsIgnoreCase(item.result())
                        && StringUtils.hasText(item.note())) {
                    parts.add(item.label() + ": " + item.note().trim());
                }
            }
        }
        if (req != null && StringUtils.hasText(req.note())) {
            parts.add(req.note().trim());
        } else if (req != null && StringUtils.hasText(req.faultReason())) {
            parts.add(req.faultReason().trim());
        }
        if (parts.isEmpty() && outcome != null && !outcome.failedItems().isEmpty()) {
            return "Mục không đạt: " + String.join("; ", outcome.failedItems());
        }
        return String.join(" | ", parts);
    }

    private static CompleteScheduleRequest buildAdminRejectionReportRequest(
            CompleteScheduleRequest req,
            InspectionOutcome outcome,
            int round,
            boolean escalated,
            Long priorReportId) {
        String coreReason = extractAdminRejectionReason(req, outcome);
        String prefix = escalated
                ? "[KHẨN CẤP - LEO THANG sau " + round + " lần QTV từ chối nghiệm thu"
                        + (priorReportId != null ? ", sau RPT-" + priorReportId : "") + "] "
                : "[QTV nghiệm thu không đạt lần " + round
                        + (priorReportId != null ? " — sau phiếu RPT-" + priorReportId : "") + "] ";
        String combinedReason = prefix + (StringUtils.hasText(coreReason) ? coreReason : "Cần kiểm tra khắc phục lại.");
        return new CompleteScheduleRequest(
                req != null ? req.technicianId() : null,
                req != null ? req.technicianName() : null,
                "FAILED",
                req != null ? req.note() : null,
                req != null ? req.photoUrls() : null,
                req != null ? req.checklistResults() : null,
                true,
                req != null ? req.faultBoxId() : null,
                combinedReason,
                req != null ? req.items() : null,
                req != null ? req.reassignTechnicianId() : null);
    }

    /// Vòng 2 (chạm trần từ chối): mở phiếu sự cố độc lập khẩn cấp, khoá tủ vào MAINTENANCE (source = TICKET)
    /// để tách khỏi vòng lặp kiểm tra định kỳ và yêu cầu xử lý dứt điểm trước khi mở lại tủ.
    private LockerReport openEscalatedLockerReport(
            MaintenanceSchedule schedule,
            CompleteScheduleRequest req,
            InspectionOutcome outcome,
            Long reporterId,
            Long assigneeId,
            Long priorReportId) {
        LockerUnit locker = lockerRepository.findById(schedule.getLockerId()).orElse(null);
        String targetLabel = locker != null
                ? (StringUtils.hasText(locker.getCode()) ? locker.getCode() : locker.getName())
                : "Kiosk #" + schedule.getLockerId();
        String baseTitle = buildFailureReportTitle(
                outcome.failedItems(), targetLabel, "Leo thang bảo trì: " + schedule.getTitle());
        String title = "[KHẨN CẤP - LEO THANG] " + baseTitle;
        String description = req != null && StringUtils.hasText(req.faultReason())
                ? req.faultReason().trim()
                : "Leo thang sự cố sau 2 lần QTV từ chối nghiệm thu"
                        + (priorReportId != null ? " (sau phiếu RPT-" + priorReportId + ")" : "");

        LockerReport created = new LockerReport();
        created.setLockerId(schedule.getLockerId());
        created.setCategory(ReportCategory.LOCKER);
        created.setUserId(reporterId == null ? 0L : reporterId);
        created.setTitle(title);
        created.setDescription(description);
        created.setBlocksLocker(true);
        // Không gắn scheduleId vào vòng chờ định kỳ để tránh khoá lịch vĩnh viễn
        applyRouting(created, locker, assigneeId);
        LockerReport saved = reportRepository.save(created);
        if (locker != null && "ACTIVE".equalsIgnoreCase(locker.getStatus())) {
            locker.setStatus("MAINTENANCE");
            locker.setMaintenanceSource(MAINTENANCE_SOURCE_TICKET);
            lockerRepository.save(locker);
            publishLockerAvailabilityChanged(locker.getId());
            publishLockerCatalogChanged(locker.getId());
        }
        notifyRouted(saved, locker);
        return saved;
    }

    private static String appendAdminRejectionHistory(
            String existingJson,
            int round,
            Long reviewerId,
            String reviewerName,
            LocalDateTime rejectedAt,
            String reason,
            List<String> failedItems,
            Long reportId,
            Long reassignedTechId,
            String reassignedTechName,
            boolean escalated) {
        List<Map<String, Object>> history = new ArrayList<>();
        if (StringUtils.hasText(existingJson)) {
            try {
                List<Map<String, Object>> parsed = JSON.readValue(
                        existingJson,
                        new com.fasterxml.jackson.core.type.TypeReference<List<Map<String, Object>>>() {});
                if (parsed != null) {
                    history.addAll(parsed);
                }
            } catch (Exception ignored) {
                // Nếu dữ liệu cũ hỏng định dạng thì khởi tạo mảng mới sạch
            }
        }
        Map<String, Object> entry = new java.util.LinkedHashMap<>();
        entry.put("round", round);
        entry.put("reviewerId", reviewerId);
        entry.put("reviewerName", reviewerName);
        entry.put("rejectedAt", rejectedAt != null ? rejectedAt.toString() : null);
        entry.put("reason", reason);
        entry.put("failedItems", failedItems != null ? failedItems : List.of());
        entry.put("reportId", reportId);
        entry.put("reassignedTechnicianId", reassignedTechId);
        entry.put("reassignedTechnicianName", reassignedTechName);
        entry.put("escalated", escalated);
        history.add(entry);
        try {
            return JSON.writeValueAsString(history);
        } catch (Exception ex) {
            return existingJson;
        }
    }

    /// Nhắc lịch kiểm tra định kỳ hằng ngày (theo giờ VN, LockerScheduler gọi vào giờ gửi nhắc admin cấu hình):
    /// - KTV: nhắc mỗi ngày từ N ngày trước hạn (N = "Nhắc lịch kiểm tra trước hạn" làm tròn lên theo ngày,
    ///   0 = không nhắc trước), trong ngày đến hạn, và mỗi ngày sau khi quá hạn (kèm số ngày quá hạn).
    /// - Admin: khi lịch quá hạn từ `scheduleOverdueAdminAlertDays` ngày trở lên mà KTV chưa làm, gửi cảnh báo
    ///   hằng ngày khuyến nghị kiểm tra hoặc đổi KTV phụ trách.
    /// Bỏ qua lịch đã kết thúc, đang có phiếu sự cố mở, hoặc KTV đã kiểm tra xong đang chờ Admin ghi nhận.
    @Transactional
    public int remindDueSchedules() {
        LocalDateTime now = LocalDateTime.now();
        java.time.ZoneId vnZone = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
        java.time.ZoneId sysZone = java.time.ZoneId.systemDefault();
        java.time.LocalDate todayVn = now.atZone(sysZone).withZoneSameInstant(vnZone).toLocalDate();
        LocalDateTime dayStartSystem = todayVn.atStartOfDay(vnZone).withZoneSameInstant(sysZone).toLocalDateTime();
        int leadDays = rules.scheduleReminderLeadDays();
        LocalDateTime cutoff = todayVn.plusDays(leadDays + 1L)
                .atStartOfDay(vnZone).withZoneSameInstant(sysZone).toLocalDateTime();
        java.time.format.DateTimeFormatter vnDateFmt = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy");
        int adminAlertDays = Math.max(1, rules.scheduleOverdueAdminAlertDays());

        int reminded = 0;
        Map<String, List<Long>> techniciansByRole = new HashMap<>();
        List<Long> cachedAdminIds = null;

        for (MaintenanceSchedule schedule :
                scheduleRepository.findByActiveTrueAndDeletedAtIsNullAndNextDueAtBefore(cutoff)) {
            if (schedule.getNextDueAt() == null) {
                continue;
            }
            // Đã có phiếu sự cố mở thì bỏ qua (KTV đang xử lý phiếu sự cố rồi)
            boolean hasOpenPending = schedule.getPendingReportId() != null
                    && reportRepository.findById(schedule.getPendingReportId())
                            .map(r -> OPEN_REPORT_STATUSES.contains(r.getStatus()))
                            .orElse(true);
            if (hasOpenPending) {
                continue;
            }
            // Lịch đã kết thúc theo ngày VN thì không nhắc nữa
            if (schedule.getEndDate() != null) {
                java.time.LocalDate endDayVn = schedule.getEndDate()
                        .atZone(sysZone).withZoneSameInstant(vnZone).toLocalDate();
                if (endDayVn.isBefore(todayVn)) {
                    continue;
                }
            }
            // KTV đã kiểm tra xong kỳ này và đang chờ Admin ghi nhận ⇒ không nhắc KTV nữa
            MaintenanceInspectionLog latestLog = schedule.getId() == null
                    ? null
                    : inspectionLogRepository.findFirstByScheduleIdOrderByCreatedAtDesc(schedule.getId()).orElse(null);
            if (isAwaitingAdminReview(schedule, latestLog, now, false)) {
                continue;
            }

            java.time.LocalDate dueDayVn = schedule.getNextDueAt()
                    .atZone(sysZone).withZoneSameInstant(vnZone).toLocalDate();
            long daysUntilDue = java.time.temporal.ChronoUnit.DAYS.between(todayVn, dueDayVn);
            if (daysUntilDue > leadDays) {
                continue;
            }
            // Mỗi ngày theo giờ VN chỉ gửi 1 lần (chống trùng nhiều instance)
            if (scheduleRepository.markDueNotifiedForDay(schedule.getId(), now, dayStartSystem) == 0) {
                continue;
            }

            boolean isLocker = schedule.getLockerId() != null;
            String target = isLocker
                    ? "tủ " + lockerLabel(schedule.getLockerId())
                    : "drone " + droneLabel(schedule.getDroneUnitId());
            String dueDateStr = dueDayVn.format(vnDateFmt);
            String eventType = isLocker ? DomainEventNames.LOCKER_SCHEDULE_DUE : DRONE_SCHEDULE_DUE;

            String ktvTitle;
            String ktvMessage;
            if (daysUntilDue > 1) {
                ktvTitle = isLocker ? "Sắp đến hạn kiểm tra định kỳ" : "Sắp đến hạn kiểm tra drone";
                ktvMessage = "Nhắc lịch: \"" + schedule.getTitle() + "\" tại " + target
                        + " sẽ đến hạn kiểm tra sau " + daysUntilDue + " ngày (" + dueDateStr + ").";
            } else if (daysUntilDue == 1) {
                ktvTitle = isLocker ? "Sắp đến hạn kiểm tra định kỳ" : "Sắp đến hạn kiểm tra drone";
                ktvMessage = "Nhắc lịch: \"" + schedule.getTitle() + "\" tại " + target
                        + " sẽ đến hạn kiểm tra vào ngày mai (" + dueDateStr + ").";
            } else if (daysUntilDue == 0) {
                ktvTitle = isLocker ? "Đến hạn kiểm tra định kỳ hôm nay" : "Đến hạn kiểm tra drone hôm nay";
                ktvMessage = "Hôm nay (" + dueDateStr + ") là hạn kiểm tra định kỳ \"" + schedule.getTitle()
                        + "\" tại " + target + ". Vui lòng thực hiện kiểm tra.";
            } else {
                long overdueDays = -daysUntilDue;
                ktvTitle = isLocker ? "Quá hạn kiểm tra định kỳ" : "Quá hạn kiểm tra drone";
                ktvMessage = "Cảnh báo: Lịch \"" + schedule.getTitle() + "\" tại " + target
                        + " đã quá hạn kiểm tra " + overdueDays + " ngày (hạn: " + dueDateStr
                        + "). Vui lòng thực hiện ngay.";
            }

            // Kỳ đã giao thay ⇒ nhắc KTV thay thế, không nhắc KTV phụ trách thiết bị nữa.
            MaintenanceScheduleSubstitution activeSub = activeSubstitution(schedule);
            Long performerId = activeSub != null
                    ? activeSub.getSubstituteTechnicianId()
                    : schedule.getAssignedTechnicianId();
            List<Long> recipients = performerId != null
                    ? List.of(performerId)
                    : techniciansByRole.computeIfAbsent(scheduleTechnicianRole(schedule), this::technicianIds);
            for (Long technicianId : recipients) {
                publishStaffNotification(
                        eventType, technicianId, schedule.getId(), "MAINTENANCE_SCHEDULE", ktvTitle, ktvMessage);
            }

            // Quá hạn >= X ngày (cấu hình admin, mặc định 2 ngày) ⇒ cảnh báo Admin kiểm tra / cân nhắc đổi KTV
            long overdueDays = -daysUntilDue;
            if (overdueDays >= adminAlertDays) {
                if (cachedAdminIds == null) {
                    cachedAdminIds = technicianIds("ADMIN");
                }
                if (!cachedAdminIds.isEmpty()) {
                    String assignedTechName = performerId != null ? resolveUserName(performerId) : null;
                    String assigneeNote = StringUtils.hasText(assignedTechName)
                            ? (activeSub != null
                                    ? " (KTV thay thế kỳ này: " + assignedTechName + ")"
                                    : " (KTV phụ trách: " + assignedTechName + ")")
                            : " (chưa phân công KTV)";
                    String actionHint = StringUtils.hasText(assignedTechName)
                            ? "Vui lòng kiểm tra tiến độ và cân nhắc đổi KTV thực hiện kỳ này."
                            : "Vui lòng phân công KTV phụ trách ngay.";
                    String adminTitle = "Cảnh báo lịch kiểm tra quá hạn " + overdueDays + " ngày";
                    String adminMessage = "Lịch \"" + schedule.getTitle() + "\" tại " + target + assigneeNote
                            + " đã quá hạn kiểm tra " + overdueDays + " ngày (hạn: " + dueDateStr
                            + ") nhưng chưa được thực hiện. " + actionHint;
                    for (Long adminId : cachedAdminIds) {
                        publishStaffNotification(
                                eventType, adminId, schedule.getId(), "MAINTENANCE_SCHEDULE", adminTitle, adminMessage);
                    }
                }
            }
            reminded++;
        }
        return reminded;
    }

    private static String scheduleTechnicianRole(MaintenanceSchedule schedule) {
        return schedule.getLockerId() != null ? LOCKER_TECHNICIAN : DRONE_TECHNICIAN;
    }

    /// Lấy nhật ký kiểm tra định kỳ theo quyền của người xem:
    /// - Admin & KTV hiện đang phụ trách lịch: xem đầy đủ toàn bộ lịch sử kiểm tra của lịch.
    /// - KTV cũ (đã bị đổi phân công sang KTV khác): chỉ xem các lần kiểm tra do chính mình thực hiện,
    ///   không được xem lịch sử kiểm tra do KTV mới làm.
    @Transactional(readOnly = true)
    public List<MaintenanceInspectionLogResponse> listScheduleInspectionLogsForViewer(
            Long scheduleId, Long viewerUserId, boolean isAdmin) {
        MaintenanceSchedule schedule = scheduleRepository
                .findById(scheduleId)
                .orElseThrow(() -> new NotFoundException("MaintenanceSchedule", scheduleId));
        List<MaintenanceInspectionLog> logs =
                inspectionLogRepository.findByScheduleIdOrderByCreatedAtDesc(scheduleId);
        if (!isAdmin && schedule.getDeletedAt() != null) {
            // Lịch đã bị Admin xoá: KTV chỉ xem lịch sử tới thời điểm xoá.
            LocalDateTime deletedAt = schedule.getDeletedAt();
            logs = logs.stream()
                    .filter(log -> log.getCreatedAt() == null || !log.getCreatedAt().isAfter(deletedAt))
                    .toList();
        }
        if (!isAdmin && viewerUserId != null && !viewerUserId.equals(schedule.getAssignedTechnicianId())) {
            // KTV thay thế: thấy 1 lượt kiểm tra gần nhất TRƯỚC khi được giao (để biết tình trạng thiết bị)
            // + các lượt do chính mình kiểm tra; không thấy các lượt sau đó.
            Set<Long> visibleIds = new java.util.HashSet<>();
            for (MaintenanceInspectionLog log : logs) {
                if (viewerUserId.equals(log.getTechnicianId())) {
                    visibleIds.add(log.getId());
                }
            }
            List<MaintenanceScheduleSubstitution> ownSubs = substitutionRepository == null
                    ? List.of()
                    : substitutionRepository.findByScheduleIdAndSubstituteTechnicianIdAndStatusInOrderByCreatedAtDesc(
                            scheduleId, viewerUserId, VISIBLE_SUBSTITUTION_STATUSES);
            for (MaintenanceScheduleSubstitution sub : ownSubs == null ? List.<MaintenanceScheduleSubstitution>of() : ownSubs) {
                logs.stream()
                        .filter(log -> log.getCreatedAt() != null && sub.getCreatedAt() != null
                                && log.getCreatedAt().isBefore(sub.getCreatedAt()))
                        .findFirst()
                        .ifPresent(log -> visibleIds.add(log.getId()));
            }
            logs = logs.stream()
                    .filter(log -> visibleIds.contains(log.getId())
                            || (log.getId() == null && viewerUserId.equals(log.getTechnicianId())))
                    .toList();
        }
        Map<Long, String> userNames = new HashMap<>();
        return logs.stream().map(log -> toInspectionLogResponse(log, userNames)).toList();
    }

    /// Lấy danh sách lịch sử kiểm tra định kỳ
    @Transactional(readOnly = true)
    public List<MaintenanceInspectionLogResponse> listInspectionLogs(
            Long scheduleId, Long lockerId, Long technicianId) {
        return listInspectionLogs(scheduleId, lockerId, technicianId, null);
    }

    @Transactional(readOnly = true)
    public List<MaintenanceInspectionLogResponse> listInspectionLogs(
            Long scheduleId, Long lockerId, Long technicianId, Long droneUnitId) {
        List<MaintenanceInspectionLog> logs;
        if (scheduleId != null) {
            logs = inspectionLogRepository.findByScheduleIdOrderByCreatedAtDesc(scheduleId);
        } else if (droneUnitId != null) {
            logs = inspectionLogRepository.findByDroneUnitIdOrderByCreatedAtDesc(droneUnitId);
            if (technicianId != null) {
                logs = logs.stream()
                        .filter(log -> technicianId.equals(log.getTechnicianId()))
                        .toList();
            }
        } else if (lockerId != null && technicianId != null) {
            logs = inspectionLogRepository.findByLockerIdAndTechnicianIdOrderByCreatedAtDesc(lockerId, technicianId);
        } else if (lockerId != null) {
            logs = inspectionLogRepository.findByLockerIdOrderByCreatedAtDesc(lockerId);
        } else if (technicianId != null) {
            logs = inspectionLogRepository.findByTechnicianIdOrderByCreatedAtDesc(technicianId);
        } else {
            logs = inspectionLogRepository.findAllByOrderByCreatedAtDesc();
        }
        Map<Long, String> userNames = new HashMap<>();
        return logs.stream().map(log -> toInspectionLogResponse(log, userNames)).toList();
    }

    /// Lịch sử tổng hợp của đúng một Drone: biên bản kiểm tra định kỳ và phiếu sự cố đã đóng.
    @Transactional(readOnly = true)
    public DroneMaintenanceHistoryResponse droneMaintenanceHistory(Long droneUnitId) {
        DroneUnit drone = findDroneUnit(droneUnitId);
        Map<Long, String> userNames = new HashMap<>();
        List<MaintenanceInspectionLogResponse> completedMaintenance =
                inspectionLogRepository.findByDroneUnitIdOrderByCreatedAtDesc(droneUnitId).stream()
                        .map(log -> toInspectionLogResponse(log, userNames))
                        .toList();
        List<LockerReportResponse> resolvedIncidents = toReports(
                reportRepository.findByDroneUnitIdAndStatusInOrderByCreatedAtDesc(
                        droneUnitId, List.of("RESOLVED")));
        return new DroneMaintenanceHistoryResponse(
                drone.getId(), drone.getCode(), completedMaintenance, resolvedIncidents);
    }

    private MaintenanceInspectionLogResponse toInspectionLogResponse(MaintenanceInspectionLog log) {
        return toInspectionLogResponse(log, new HashMap<>());
    }

    private MaintenanceInspectionLogResponse toInspectionLogResponse(
            MaintenanceInspectionLog log, Map<Long, String> userNames) {
        LockerUnit locker = log.getLockerId() == null ? null : lockerRepository.findById(log.getLockerId()).orElse(null);
        DroneUnit drone = log.getDroneUnitId() == null ? null : droneUnitRepository.findById(log.getDroneUnitId()).orElse(null);
        List<String> photos = splitPhotoUrls(log.getPhotoUrls());
        List<String> adminPhotos = splitPhotoUrls(log.getAdminPhotoUrls());
        String createdReportStatus = log.getCreatedReportId() == null
                ? null
                : reportRepository.findById(log.getCreatedReportId())
                        .map(LockerReport::getStatus)
                        .orElse(null);
        String adminCreatedReportStatus = log.getAdminCreatedReportId() == null
                ? null
                : reportRepository.findById(log.getAdminCreatedReportId())
                        .map(LockerReport::getStatus)
                        .orElse(null);
        String escalatedReportStatus = log.getEscalatedReportId() == null
                ? null
                : reportRepository.findById(log.getEscalatedReportId())
                        .map(LockerReport::getStatus)
                        .orElse(null);
        String technicianName = resolveLiveUserName(log.getTechnicianId(), log.getTechnicianName(), userNames);
        String adminReviewerName = resolveLiveUserName(log.getAdminReviewerId(), log.getAdminReviewerName(), userNames);
        return new MaintenanceInspectionLogResponse(
                log.getId(),
                log.getScheduleId(),
                log.getLockerId(),
                locker == null ? null : locker.getName(),
                locker == null ? null : locker.getCode(),
                log.getDroneUnitId(),
                drone == null ? null : drone.getCode(),
                log.getTechnicianId(),
                technicianName,
                log.getStatus(),
                normalizeText(log.getNote()),
                photos,
                log.getChecklistResults(),
                log.getCreatedReportId(),
                log.getCreatedAt(),
                createdReportStatus,
                log.getAdminReviewerId(),
                adminReviewerName,
                log.getAdminStatus(),
                normalizeText(log.getAdminNote()),
                adminPhotos,
                log.getAdminChecklistResults(),
                log.getAdminReviewedAt(),
                log.getRemediationReason(),
                log.getRemediatedAt(),
                log.getSubstitutionId(),
                log.getSubstitutionId() != null,
                log.getAdminRejectionCount() == null ? 0 : log.getAdminRejectionCount(),
                log.getAdminCreatedReportId(),
                adminCreatedReportStatus,
                Boolean.TRUE.equals(log.getEscalated()),
                log.getEscalatedReportId(),
                escalatedReportStatus,
                log.getAdminRejectionHistory());
    }

    private static List<String> splitPhotoUrls(String raw) {
        if (!StringUtils.hasText(raw)) {
            return List.of();
        }
        return java.util.Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    private String resolveUserName(Long userId) {
        if (userId == null) return null;
        try {
            var resp = userClient.getUser(userId);
            if (resp != null && resp.data() != null && StringUtils.hasText(resp.data().fullName())) {
                return resp.data().fullName().trim();
            }
        } catch (Exception ignored) {}
        return "KTV #" + userId;
    }

    /// Ưu tiên họ tên mới nhất từ user-service để đồng bộ hiển thị giữa lịch kiểm tra, biên bản KTV/QTV và lượt thay thế.
    private String resolveLiveUserName(Long userId, String fallbackName, Map<Long, String> cache) {
        if (userId == null) {
            return normalizeText(fallbackName);
        }
        String live = cache.computeIfAbsent(userId, id -> {
            try {
                var resp = userClient.getUser(id);
                if (resp != null && resp.data() != null && StringUtils.hasText(resp.data().fullName())) {
                    return resp.data().fullName().trim();
                }
            } catch (Exception ignored) {}
            return "";
        });
        if (StringUtils.hasText(live)) {
            return live;
        }
        return StringUtils.hasText(fallbackName) ? fallbackName.trim() : "KTV #" + userId;
    }

    /// Biên bản gần nhất chỉ được tính là "đang chờ QTV nghiệm thu" khi:
    /// 1) adminReviewedAt == null, VÀ
    /// 2) không có phiếu sự cố nào đang mở từ lần kiểm tra không đạt (phải xử lý xong phiếu trước rồi Admin mới ghi nhận), VÀ
    /// 3) không phải biên bản cũ của kỳ trước trong khi kỳ mới đã tới/quá hạn mà KTV chưa làm.
    private static boolean isAwaitingAdminReview(
            MaintenanceSchedule schedule,
            MaintenanceInspectionLog latestLog,
            LocalDateTime now,
            boolean hasOpenPendingReport) {
        if (latestLog == null || latestLog.getAdminReviewedAt() != null) {
            return false;
        }
        if (hasOpenPendingReport) {
            return false;
        }
        if (Boolean.TRUE.equals(schedule.getActive())
                && schedule.getNextDueAt() != null
                && !now.isBefore(schedule.getNextDueAt())
                && latestLog.getCreatedAt() != null
                && latestLog.getCreatedAt().isBefore(schedule.getNextDueAt())) {
            return false;
        }
        return true;
    }

    /// Chặn xoá / đổi KTV khi lịch đang có KTV kiểm tra dở (chờ quản trị viên xác nhận hoặc có phiếu sự cố đang mở).
    private void assertNotInspectionInProgress(MaintenanceSchedule schedule) {
        LocalDateTime now = LocalDateTime.now();
        boolean hasOpenPendingReport = schedule.getPendingReportId() != null
                && reportRepository.findById(schedule.getPendingReportId())
                        .filter(r -> OPEN_REPORT_STATUSES.contains(r.getStatus()))
                        .isPresent();
        MaintenanceInspectionLog latestLog = schedule.getId() == null
                ? null
                : inspectionLogRepository.findFirstByScheduleIdOrderByCreatedAtDesc(schedule.getId()).orElse(null);
        boolean awaitingAdminReview = isAwaitingAdminReview(schedule, latestLog, now, hasOpenPendingReport);
        if (hasOpenPendingReport || awaitingAdminReview) {
            throw new BusinessException(
                    "SCHEDULE_INSPECTION_IN_PROGRESS",
                    "Lịch bảo trì đang trong quá trình kiểm tra hoặc chờ nghiệm thu, không thể xoá hoặc đổi kỹ thuật viên",
                    HttpStatus.CONFLICT);
        }
    }

    /// Đổi KTV của lịch: KTV phụ trách lịch luôn là KTV phụ trách thiết bị nên Admin chỉ được giao
    /// KTV khác cho RIÊNG kỳ đang quá hạn (xem {@link #assignSubstituteTechnician}).
    @Transactional
    public MaintenanceScheduleResponse assignTechnician(Long id, Long technicianId) {
        return assignSubstituteTechnician(id, technicianId, null, null);
    }

    /// Cập nhật thông tin lịch kiểm tra định kỳ (chu kỳ, ưu tiên, checklist, mô tả, KTV, ngày kết thúc)
    @Transactional
    public MaintenanceScheduleResponse updateSchedule(Long id, MaintenanceScheduleRequest request) {
        MaintenanceSchedule schedule = scheduleRepository
                .findById(id)
                .orElseThrow(() -> new NotFoundException("MaintenanceSchedule", id));
        if (!Boolean.TRUE.equals(schedule.getActive())) {
            throw new BusinessException("SCHEDULE_INACTIVE", "Lịch kiểm tra đã ngưng", HttpStatus.CONFLICT);
        }
        if (request.title() != null) {
            schedule.setTitle(request.title());
        }
        if (request.intervalDays() != null && request.intervalDays() >= 0) {
            schedule.setIntervalDays(request.intervalDays());
        }
        if (request.assignedTechnicianId() != null
                && !request.assignedTechnicianId().equals(schedule.getAssignedTechnicianId())) {
            // KTV phụ trách lịch đi theo KTV phụ trách thiết bị; chỉ thiết bị chưa có KTV mới chọn tay được.
            Long deviceTechnicianId = scheduleDeviceTechnicianId(schedule);
            if (deviceTechnicianId != null) {
                throw new BusinessException(
                        "SCHEDULE_TECHNICIAN_FOLLOWS_DEVICE",
                        "KTV phụ trách lịch là KTV phụ trách thiết bị. Chỉ được giao KTV khác cho kỳ kiểm tra đã quá hạn.",
                        HttpStatus.CONFLICT);
            }
            assertNotInspectionInProgress(schedule);
            requireTechnician(request.assignedTechnicianId(), scheduleTechnicianRole(schedule));
            schedule.setAssignedTechnicianId(request.assignedTechnicianId());
            notifyScheduleAssignment(schedule);
        }
        if (StringUtils.hasText(request.priority())) {
            schedule.setPriority(request.priority());
        }
        if (request.description() != null) {
            schedule.setDescription(request.description());
        }
        if (request.locationNote() != null) {
            schedule.setLocationNote(request.locationNote());
        }
        if (request.scheduledTimeSlot() != null) {
            schedule.setScheduledTimeSlot(request.scheduledTimeSlot());
        }
        if (request.checklist() != null) {
            validateChecklist(request.checklist());
            schedule.setChecklist(request.checklist());
        }
        if (request.firstDueDate() != null) {
            boolean sameDue = schedule.getNextDueAt() != null
                    && Math.abs(java.time.Duration.between(request.firstDueDate(), schedule.getNextDueAt()).toSeconds()) < 1;
            if (!sameDue) {
                // Dời hạn ⇒ kỳ đang giao thay không còn tồn tại.
                cancelActiveSubstitutions(schedule, LocalDateTime.now());
            }
            schedule.setNextDueAt(request.firstDueDate());
            if (schedule.getStartDate() == null || schedule.getLastDoneAt() == null) {
                schedule.setStartDate(request.firstDueDate());
            }
            schedule.setLastDueNotifiedAt(null);
        }
        LocalDateTime effectiveStart = schedule.getStartDate() != null ? schedule.getStartDate() : schedule.getNextDueAt();
        if (request.endDate() != null) {
            LocalDateTime normalizedEnd = normalizeEndDate(request.endDate());
            if (effectiveStart != null && normalizedEnd.isBefore(effectiveStart)) {
                throw new BusinessException(
                        "SCHEDULE_END_DATE_INVALID",
                        "Ngày kết thúc phải lớn hơn hoặc bằng ngày bắt đầu kiểm tra");
            }
            schedule.setEndDate(normalizedEnd);
        }
        validateIntervalWithinRange(effectiveStart, schedule.getEndDate(), schedule.getIntervalDays());
        if (schedule.getDroneUnitId() != null) {
            DroneUnit drone = findDroneUnit(schedule.getDroneUnitId());
            LocalDateTime anchor = schedule.getNextDueAt() != null ? schedule.getNextDueAt() : effectiveStart;
            int safeInterval = schedule.getIntervalDays() == null ? 0 : schedule.getIntervalDays();
            assertStationDroneCapacity(drone, anchor, schedule.getEndDate(), safeInterval, schedule.getId());
        }
        return toSchedule(scheduleRepository.save(schedule));
    }

    /// Xóa mềm (active=false, deletedAt=now) để giữ lịch sử. Lịch đã kết thúc (ENDED) KHÔNG được xoá —
    /// nhóm "Đã kết thúc" là hồ sơ lưu trữ. Lịch bị xoá chuyển sang nhóm đó kèm lý do; KTV không bị nhắc nữa.
    @Transactional
    public void deleteSchedule(Long id, Long actorUserId, String reason) {
        String why = DeleteReason.require(reason);
        MaintenanceSchedule schedule =
                scheduleRepository
                        .findById(id)
                        .orElseThrow(() -> new NotFoundException("MaintenanceSchedule", id));
        if (schedule.getDeletedAt() != null) {
            throw new BusinessException("SCHEDULE_INACTIVE", "Lịch kiểm tra đã bị xoá trước đó", HttpStatus.CONFLICT);
        }
        if ("ENDED".equals(toSchedule(schedule).lifecycleStatus())) {
            throw new BusinessException(
                    "SCHEDULE_ENDED_NOT_DELETABLE",
                    "Lịch kiểm tra đã kết thúc, không thể xoá",
                    HttpStatus.CONFLICT);
        }
        assertNotInspectionInProgress(schedule);
        cancelActiveSubstitutions(schedule, LocalDateTime.now());
        schedule.setActive(false);
        schedule.setInspectionStartedAt(null);
        schedule.setDeletedAt(LocalDateTime.now());
        schedule.setDeletedBy(actorUserId);
        schedule.setDeletedReason(why);
        scheduleRepository.save(schedule);
        if (schedule.getLockerId() != null) {
            restoreLockerFromScheduleIfEligible(schedule.getLockerId());
        }
        if (schedule.getDroneUnitId() != null) {
            synchronizeDroneOperationalStatus(schedule.getDroneUnitId(), null);
        }
    }

    private static boolean isOneTimeSchedule(MaintenanceSchedule schedule) {
        return schedule.getIntervalDays() == null || schedule.getIntervalDays() <= 0;
    }

    private void restoreLockerFromScheduleIfEligible(Long lockerId) {
        if (lockerId == null
                || reportRepository.existsByLockerIdAndBlocksLockerTrueAndStatusIn(lockerId, OPEN_REPORT_STATUSES)
                || scheduleRepository.existsByLockerIdAndActiveTrueAndIntervalDaysAndLastDoneAtIsNull(lockerId, 0)) {
            return;
        }
        lockerRepository.findById(lockerId)
                .filter(locker -> "MAINTENANCE".equalsIgnoreCase(locker.getStatus())
                        && MAINTENANCE_SOURCE_SCHEDULE.equals(locker.getMaintenanceSource()))
                .ifPresent(locker -> {
                    locker.setStatus("ACTIVE");
                    locker.setMaintenanceSource(null);
                    lockerRepository.save(locker);
                    publishLockerAvailabilityChanged(locker.getId());
                    publishLockerCatalogChanged(locker.getId());
                });
    }

    private void closePendingAdHocLockerSchedules(Long lockerId) {
        if (lockerId == null) {
            return;
        }
        for (MaintenanceSchedule pending : scheduleRepository
                .findByLockerIdAndActiveTrueAndIntervalDaysAndLastDoneAtIsNull(lockerId, 0)) {
            pending.setActive(false);
            scheduleRepository.save(pending);
        }
    }

    private void closePendingAdHocDroneSchedules(Long droneUnitId) {
        if (droneUnitId == null) {
            return;
        }
        for (MaintenanceSchedule pending : scheduleRepository
                .findByDroneUnitIdAndActiveTrueAndIntervalDaysAndLastDoneAtIsNull(droneUnitId, 0)) {
            pending.setActive(false);
            scheduleRepository.save(pending);
        }
    }

    private MaintenanceScheduleResponse toSchedule(MaintenanceSchedule s) {
        return toSchedule(s, new HashMap<>(), ScheduleView.ADMIN);
    }

    private MaintenanceScheduleResponse toSchedule(MaintenanceSchedule s, Map<Long, String> technicianNames) {
        return toSchedule(s, technicianNames, ScheduleView.ADMIN);
    }

    /**
     * Chuyển entity sang DTO theo góc nhìn {@code view}. Khi {@code view.limitedLog() != null} (KTV cũ, hoặc KTV
     * thay thế đã nộp biên bản): chỉ phản ánh kết quả kiểm tra của chính người xem, không làm lộ thông tin
     * kiểm tra/phiếu sự cố của các kỳ sau.
     */
    private MaintenanceScheduleResponse toSchedule(
            MaintenanceSchedule s,
            Map<Long, String> technicianNames,
            ScheduleView view) {
        ScheduleView effectiveView = view == null ? ScheduleView.ADMIN : view;
        MaintenanceInspectionLog formerTechLastLog = effectiveView.limitedLog();
        LockerUnit locker =
                s.getLockerId() == null ? null : lockerRepository.findById(s.getLockerId()).orElse(null);
        DroneUnit drone =
                s.getDroneUnitId() == null
                        ? null
                        : droneUnitRepository.findById(s.getDroneUnitId()).orElse(null);
        // Drone luôn đóng tại một tủ/bãi đáp cố định. Trả kèm thông tin tủ liên kết
        // để màn hình lịch Drone hiển thị vị trí thực tế, nhưng vẫn giữ droneUnitId
        // để client phân biệt với lịch bảo trì Kiosk.
        if (locker == null && drone != null && drone.getLockerId() != null) {
            locker = lockerRepository.findById(drone.getLockerId()).orElse(null);
        }
        LocalDateTime now = LocalDateTime.now();
        java.time.ZoneId vnZone = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
        java.time.LocalDate todayVn = java.time.LocalDate.now(vnZone);
        LocalDateTime effectiveStart = s.getStartDate() != null
                ? s.getStartDate()
                : (s.getLastDoneAt() != null
                        ? (s.getCreatedAt() != null && s.getCreatedAt().isBefore(s.getLastDoneAt())
                                ? s.getCreatedAt()
                                : s.getLastDoneAt())
                        : s.getNextDueAt());
        java.time.LocalDate startDayVn = effectiveStart == null
                ? null
                : effectiveStart.atZone(java.time.ZoneId.systemDefault()).withZoneSameInstant(vnZone).toLocalDate();
        java.time.LocalDate endDayVn = s.getEndDate() == null
                ? null
                : s.getEndDate().atZone(java.time.ZoneId.systemDefault()).withZoneSameInstant(vnZone).toLocalDate();

        boolean limitedView = formerTechLastLog != null;
        boolean reassignedToOther = limitedView;
        MaintenanceInspectionLog latestLog = reassignedToOther
                ? formerTechLastLog
                : (s.getId() == null
                        ? null
                        : inspectionLogRepository.findFirstByScheduleIdOrderByCreatedAtDesc(s.getId()).orElse(null));
        Long effectivePendingReportId = reassignedToOther
                ? formerTechLastLog.getCreatedReportId()
                : s.getPendingReportId();
        String pendingReportStatus = effectivePendingReportId == null
                ? null
                : reportRepository.findById(effectivePendingReportId)
                        .map(LockerReport::getStatus)
                        .orElse(null);
        boolean hasOpenPendingReport = pendingReportStatus != null && OPEN_REPORT_STATUSES.contains(pendingReportStatus);
        // Lịch Admin đã xoá: dừng hẳn tại thời điểm xoá (không chờ ghi nhận, không đến hạn, không nhắc).
        boolean deleted = s.getDeletedAt() != null;
        boolean awaitingAdminReview = !deleted && (reassignedToOther
                ? (formerTechLastLog.getAdminReviewedAt() == null)
                : isAwaitingAdminReview(s, latestLog, now, hasOpenPendingReport));

        // Trạng thái vòng đời lịch hoàn toàn dựa trên [startDate, endDate] so với ngày hôm nay:
        // - ENDED (Đã kết thúc): lịch đã ngưng, đã bị xoá hoặc đã qua ngày kết thúc (không lặp thêm lần nào nữa).
        // - UPCOMING (Chưa bắt đầu): hôm nay < ngày bắt đầu hiệu lực.
        // - ONGOING (Đang hiệu lực): ngày bắt đầu <= hôm nay <= ngày kết thúc.
        boolean pastEndDate = endDayVn != null && todayVn.isAfter(endDayVn);
        boolean ended = deleted
                || (!Boolean.TRUE.equals(s.getActive()) && !awaitingAdminReview)
                || (pastEndDate && !awaitingAdminReview && !hasOpenPendingReport);
        boolean notStartedYet = !ended && startDayVn != null && todayVn.isBefore(startDayVn);
        String lifecycleStatus = ended ? "ENDED" : (notStartedYet ? "UPCOMING" : "ONGOING");

        boolean due = !reassignedToOther
                && !ended
                && !notStartedYet
                && Boolean.TRUE.equals(s.getActive())
                && s.getNextDueAt() != null
                && !now.isBefore(s.getNextDueAt())
                && (s.getEndDate() == null || !s.getNextDueAt().isAfter(s.getEndDate()));
        boolean inspectionInProgress = !deleted && !reassignedToOther && (awaitingAdminReview || hasOpenPendingReport);
        String deletedByName = !deleted || s.getDeletedBy() == null
                ? null
                : technicianNames.computeIfAbsent(s.getDeletedBy(), this::resolveUserName);
        String techName = s.getAssignedTechnicianId() == null
                ? null
                : technicianNames.computeIfAbsent(s.getAssignedTechnicianId(), this::resolveUserName);
        LocalDateTime effectiveLastDoneAt = reassignedToOther
                ? formerTechLastLog.getCreatedAt()
                : s.getLastDoneAt();
        String effectiveLastResult = reassignedToOther
                ? formerTechLastLog.getStatus()
                : s.getLastResult();

        // Đến hạn hôm nay / quá hạn theo NGÀY VN của kỳ hiện tại:
        // - Chờ QTV ghi nhận (awaitingAdminReview) nằm ở card "Cần ghi nhận", không tính quá hạn.
        // - Đang chờ xử lý phiếu sự cố (hasOpenPendingReport) mà kỳ kiểm tra đã quá hạn vẫn hiện ở card Quá hạn.
        boolean eligibleForDueTracking = !limitedView
                && !ended
                && !notStartedYet
                && Boolean.TRUE.equals(s.getActive())
                && s.getNextDueAt() != null
                && !awaitingAdminReview
                && (s.getEndDate() == null || !s.getNextDueAt().isAfter(s.getEndDate()));
        boolean cycleOpen = eligibleForDueTracking && !hasOpenPendingReport;
        java.time.LocalDate dueDayVn = s.getNextDueAt() == null
                ? null
                : s.getNextDueAt().atZone(java.time.ZoneId.systemDefault()).withZoneSameInstant(vnZone).toLocalDate();
        boolean dueToday = cycleOpen && dueDayVn.equals(todayVn);
        boolean overdue = eligibleForDueTracking && dueDayVn.isBefore(todayVn);
        int overdueDays = overdue ? (int) java.time.temporal.ChronoUnit.DAYS.between(dueDayVn, todayVn) : 0;

        // Lượt giao thay đang hiệu lực của kỳ hiện tại (Admin & KTV phụ trách thiết bị thấy ai đang làm thay).
        MaintenanceScheduleSubstitution activeSub = limitedView ? null : activeSubstitution(s);
        String activeSubName = activeSub == null
                ? null
                : resolveLiveUserName(
                        activeSub.getSubstituteTechnicianId(),
                        activeSub.getSubstituteTechnicianName(),
                        technicianNames);
        MaintenanceScheduleSubstitution viewerSub = effectiveView.viewerSubstitution();
        String viewerRole = effectiveView.role();
        if (VIEWER_PRIMARY.equals(viewerRole) && activeSub != null) {
            // KTV phụ trách thiết bị không được làm kỳ đã giao cho người khác.
            due = false;
        }
        if (VIEWER_SUBSTITUTE.equals(viewerRole)) {
            reassignedToOther = false;
            if (limitedView) {
                // KTV thay đã xong kỳ được giao: các kỳ sau thuộc KTV thiết bị, không còn "đến hạn" với người này.
                due = false;
            }
        }
        String substitutionStatus = viewerSub == null
                ? null
                : (viewerSub.isActive() && !limitedView ? MaintenanceScheduleSubstitution.ACTIVE
                        : MaintenanceScheduleSubstitution.COMPLETED);
        return new MaintenanceScheduleResponse(
                s.getId(),
                locker == null ? s.getLockerId() : locker.getId(),
                locker == null ? null : locker.getName(),
                locker == null ? null : locker.getCode(),
                s.getDroneUnitId(),
                drone == null ? null : drone.getCode(),
                s.getTitle(),
                s.getIntervalDays(),
                effectiveLastDoneAt,
                s.getNextDueAt(),
                s.getActive(),
                due,
                s.getAssignedTechnicianId(),
                techName,
                s.getPriority() != null ? s.getPriority() : "NORMAL",
                s.getDescription(),
                s.getChecklist(),
                locker == null ? null : locker.getStoreId(),
                locker == null ? null : locker.getAddress(),
                s.getLocationNote(),
                s.getScheduledTimeSlot(),
                checklistItems(s.getChecklist()),
                effectiveLastResult,
                effectivePendingReportId,
                s.getCreatedAt(),
                s.getUpdatedAt(),
                s.getEndDate(),
                lifecycleStatus,
                awaitingAdminReview,
                latestLog == null ? null : latestLog.getId(),
                inspectionInProgress,
                pendingReportStatus,
                effectiveStart,
                reassignedToOther,
                dueToday,
                overdue,
                overdueDays,
                activeSub == null ? null : activeSub.getSubstituteTechnicianId(),
                activeSubName,
                activeSub == null ? null : activeSub.getCreatedAt(),
                activeSub == null ? null : activeSub.getReason(),
                viewerRole,
                viewerSub == null ? null : viewerSub.getId(),
                substitutionStatus,
                viewerSub == null ? null : viewerSub.getCycleDueAt(),
                deleted,
                s.getDeletedAt(),
                deleted ? s.getDeletedReason() : null,
                deletedByName);
    }

    // ---- Drone fleet (thiết bị bay vật lý, khác ô tủ cellType=DRONE) ----

    /** Đồng bộ trạng thái vận hành từ các công việc kỹ thuật đang mở của đúng Drone này. */
    private void synchronizeDroneOperationalStatus(Long droneUnitId, Long actorUserId) {
        DroneUnit unit = findDroneUnit(droneUnitId);
        // Drone đang giữ cho đơn / đang bay / đang bay về trạm do luồng điều phối quản lý: đóng một
        // phiếu cũ không được kéo nó về IDLE giữa chừng.
        if (DroneStatus.onMission(unit.getStatus())) {
            return;
        }
        LockerReport openReport = reportRepository
                .findFirstByDroneUnitIdAndStatusInOrderByCreatedAtDesc(droneUnitId, OPEN_REPORT_STATUSES)
                .orElse(null);
        String targetStatus;
        String reason = null;
        if (openReport != null) {
            boolean maintenanceTicket = TICKET_TYPE_DRONE_MAINTENANCE.equalsIgnoreCase(openReport.getTicketType());
            targetStatus = maintenanceTicket ? DroneStatus.MAINTENANCE : DroneStatus.FAULT;
            reason = maintenanceTicket ? null : normalizeText(openReport.getDescription());
        } else if (scheduleRepository.existsByDroneUnitIdAndInspectionStartedAtIsNotNullAndDeletedAtIsNull(droneUnitId)) {
            targetStatus = DroneStatus.MAINTENANCE;
        } else {
            targetStatus = DroneStatus.IDLE;
        }
        if (targetStatus.equals(unit.getStatus())
                && java.util.Objects.equals(reason, unit.getFaultReason())) {
            return;
        }
        String previous = unit.getStatus();
        unit.setStatus(targetStatus);
        unit.setFaultReason(reason);
        if (DroneStatus.CHARGING.equals(previous) && !DroneStatus.CHARGING.equals(targetStatus)) {
            unit.setLastChargedAt(LocalDateTime.now());
        }
        DroneUnit saved = droneUnitRepository.save(unit);
        appendDroneLog(saved.getId(), "Đồng bộ trạng thái " + previous + " → " + targetStatus, actorUserId);
    }

    private void markDroneMaintenanceStarted(Long droneUnitId, Long actorUserId, String scheduleTitle) {
        synchronizeDroneOperationalStatus(droneUnitId, actorUserId);
        appendDroneLog(droneUnitId, "Đưa vào bảo trì: " + scheduleTitle, actorUserId);
    }

    private LockerReport markDroneMaintenanceFailure(
            Long droneUnitId, Long scheduleId, CompleteScheduleRequest request, InspectionOutcome outcome,
            Long actorUserId, Long assigneeId, String scheduleTitle) {
        DroneUnit unit = findDroneUnit(droneUnitId);
        String reason = request != null && StringUtils.hasText(request.faultReason())
                ? request.faultReason().trim()
                : !outcome.failedItems().isEmpty()
                        ? "Mục không đạt: " + String.join("; ", outcome.failedItems())
                        : "Không đạt bảo trì: " + scheduleTitle;
        String previous = unit.getStatus();
        unit.setStatus(DroneStatus.FAULT);
        unit.setFaultReason(reason);
        if (DroneStatus.CHARGING.equals(previous)) {
            unit.setLastChargedAt(LocalDateTime.now());
        }
        DroneUnit saved = droneUnitRepository.save(unit);
        appendDroneLog(saved.getId(), "Bảo trì không đạt, chuyển " + previous + " → FAULT: " + reason, actorUserId);
        String customTitle = buildFailureReportTitle(
                outcome.failedItems(), saved.getCode(), "Drone " + saved.getCode() + " lỗi");
        return openDroneReport(
                saved, DroneStatus.FAULT, reason, actorUserId, assigneeId != null, assigneeId, scheduleId, customTitle);
    }

    @Transactional
    public DroneUnitResponse createDroneUnit(DroneUnitRequest request) {
        requireLandingPad(lockerRepository
                .findById(request.lockerId())
                .orElseThrow(() -> new NotFoundException("Locker", request.lockerId())));
        if (droneUnitRepository.existsByCodeAndActiveTrue(request.code())) {
            throw new BusinessException("DRONE_CODE_DUPLICATE", "Drone code already exists: " + request.code());
        }
        if (request.assignedTechnicianId() != null) {
            requireTechnician(request.assignedTechnicianId(), DRONE_TECHNICIAN);
        }
        DroneUnit unit = new DroneUnit();
        unit.setLockerId(request.lockerId());
        unit.setCode(request.code());
        unit.setAssignedTechnicianId(request.assignedTechnicianId());
        return toDroneUnit(droneUnitRepository.save(unit));
    }

    /// Drone chỉ đóng trạm ở tủ có bãi đáp (cùng mã lỗi với cập nhật trạng thái bãi đáp).
    private static void requireLandingPad(LockerUnit locker) {
        if (!Boolean.TRUE.equals(locker.getLandingPad())) {
            throw new BusinessException(
                    "LANDING_PAD_ABSENT", "Tủ " + locker.getCode() + " không có bãi đáp drone — không gán drone vào tủ này được");
        }
    }

    @Transactional(readOnly = true)
    public List<DroneUnitResponse> listDroneUnits() {
        return droneUnitRepository.findAllByOrderByLockerIdAscCodeAsc().stream()
                .filter(d -> Boolean.TRUE.equals(d.getActive()))
                .map(this::toDroneUnit)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<DroneUnitResponse> listDroneUnits(String status, Long lockerId) {
        return droneUnitRepository.findAllByOrderByLockerIdAscCodeAsc().stream()
                .filter(d -> Boolean.TRUE.equals(d.getActive()))
                .filter(d -> !StringUtils.hasText(status) || status.equalsIgnoreCase(d.getStatus()))
                .filter(d -> lockerId == null || lockerId.equals(d.getLockerId()))
                .map(this::toDroneUnit)
                .toList();
    }

    @Transactional(readOnly = true)
    public DroneUnitResponse getDroneUnit(Long id) {
        return toDroneUnit(findDroneUnit(id));
    }

    @Transactional
    public DroneUnitResponse claimDrone(Long id, Long userId) {
        DroneUnit unit = findDroneUnit(id);
        if (unit.getAssignedTechnicianId() != null && !unit.getAssignedTechnicianId().equals(userId)) {
            throw new BusinessException("DRONE_ALREADY_ASSIGNED", "Drone is already assigned to another technician");
        }
        unit.setAssignedTechnicianId(userId);
        DroneUnit saved = droneUnitRepository.save(unit);
        syncScheduleTechnicianWithDevice(scheduleRepository.findByDroneUnitIdAndDeletedAtIsNull(id), userId);
        return toDroneUnit(saved);
    }

    /** Admin giao Drone cho đúng KTV Drone hoặc bỏ phân công để hàng đợi chung xử lý. */
    @Transactional
    public DroneUnitResponse assignDroneTechnician(Long id, Long technicianId, Long actorUserId) {
        DroneUnit unit = findDroneUnit(id);
        if (technicianId != null) {
            requireTechnician(technicianId, DRONE_TECHNICIAN);
        }
        Long previousTechnicianId = unit.getAssignedTechnicianId();
        unit.setAssignedTechnicianId(technicianId);
        DroneUnit saved = droneUnitRepository.save(unit);
        appendDroneLog(
                saved.getId(),
                "Đổi KTV phụ trách: " + technicianLabel(previousTechnicianId) + " → " + technicianLabel(technicianId),
                actorUserId);
        // Phiếu cũ giữ nguyên người đã được giao/định tuyến. Lịch kiểm tra định kỳ luôn do KTV phụ trách
        // thiết bị đảm nhận ⇒ đổi KTV của Drone thì các lịch chưa xoá của Drone cũng đổi theo.
        syncScheduleTechnicianWithDevice(scheduleRepository.findByDroneUnitIdAndDeletedAtIsNull(id), technicianId);
        return toDroneUnit(saved);
    }

    @Transactional
    public DroneUnitResponse updateDroneStatus(Long id, String status, String reason, Long actorUserId) {
        DroneUnit unit = findDroneUnit(id);
        requireDroneOwnership(unit, actorUserId);
        validateManualDroneStatusChange(unit, status);
        if (DRONE_OPERATIONAL_STATUSES.contains(status)
                && scheduleRepository.existsByDroneUnitIdAndInspectionStartedAtIsNotNullAndDeletedAtIsNull(unit.getId())) {
            throw new BusinessException(
                    "DRONE_INSPECTION_AWAITING_REVIEW",
                    "Drone " + unit.getCode() + " đang kiểm tra định kỳ, chỉ trở lại hoạt động khi quản trị viên ghi nhận đạt",
                    HttpStatus.CONFLICT);
        }
        return updateDroneStatusInternal(unit, status, reason, actorUserId, false, true, false, true);
    }

    @Transactional
    public DroneUnitResponse updateDroneStatusAsAdmin(Long id, String status, String reason, Long actorUserId) {
        DroneUnit unit = findDroneUnit(id);
        validateManualDroneStatusChange(unit, status);
        if (DRONE_OPERATIONAL_STATUSES.contains(status)) {
            // Admin đưa drone về hoạt động là chấp nhận bỏ khoá của các lượt kiểm tra đang chờ.
            for (MaintenanceSchedule held : scheduleRepository
                    .findByDroneUnitIdAndInspectionStartedAtIsNotNullAndDeletedAtIsNull(unit.getId())) {
                held.setInspectionStartedAt(null);
                scheduleRepository.save(held);
            }
        }
        return updateDroneStatusInternal(unit, status, reason, actorUserId, false, true, false, false);
    }

    /// Admin chủ động mở một phiếu mới cho drone. Mỗi lần gửi là một sự cố/bảo trì độc lập,
    /// kể cả khi drone đã có phiếu OPEN/IN_PROGRESS trước đó.
    @Transactional
    public LockerReportResponse createDroneIncidentReport(
            Long droneId, CreateDroneIncidentReportRequest request, Long actorUserId) {
        DroneUnit unit = findDroneUnit(droneId);
        String title = normalizeText(request.title());
        String description = normalizeText(request.description());
        boolean maintenance = TICKET_TYPE_DRONE_MAINTENANCE.equalsIgnoreCase(request.ticketType());
        if (maintenance && DroneStatus.onMission(unit.getStatus())) {
            throw new BusinessException(
                    "DRONE_ACTIVE_MISSION",
                    DroneStatus.RETURNING.equals(unit.getStatus())
                            ? "Drone đang bay về trạm. Xác nhận drone đã về trạm trước khi chuyển sang bảo trì"
                            : "Drone đang thực hiện đơn giao hàng. Vui lòng hoàn tất đơn hiện tại trước khi chuyển sang bảo trì");
        }

        String previousStatus = unit.getStatus();
        String targetStatus = maintenance ? DroneStatus.MAINTENANCE : DroneStatus.FAULT;
        unit.setStatus(targetStatus);
        unit.setFaultReason(maintenance ? null : description);
        DroneUnit savedUnit = droneUnitRepository.save(unit);
        if (!targetStatus.equals(previousStatus)) {
            appendDroneLog(
                    savedUnit.getId(),
                    (maintenance ? "Admin mở phiếu bảo trì: " : "Admin mở phiếu sự cố: ") + title,
                    actorUserId);
        }

        LockerReport report = new LockerReport();
        report.setLockerId(savedUnit.getLockerId());
        report.setDroneUnitId(savedUnit.getId());
        report.setCategory(ReportCategory.DRONE);
        if (maintenance) {
            report.setTicketType(TICKET_TYPE_DRONE_MAINTENANCE);
        }
        report.setUserId(actorUserId == null ? 0L : actorUserId);
        report.setTitle(title);
        report.setDescription(description);
        // Snapshot tuyến xử lý tại thời điểm tạo. Đổi KTV phụ trách Drone về sau không được
        // phép kéo các phiếu cũ sang KTV mới.
        Long routedTechId = savedUnit.getAssignedTechnicianId();
        if (routedTechId != null && !onDuty(routedTechId)) {
            routedTechId = null;
        }
        report.setRoutedToUserId(routedTechId);
        LockerReport savedReport = reportRepository.save(report);
        attachmentService.attach(
                savedReport,
                AttachmentStage.REPORT,
                request.attachments(),
                actorUserId,
                null,
                rules.reportPhotosPerRequestReporter());
        notifyDroneRouted(savedReport, actorUserId);
        if (DroneStatus.RESERVED.equals(previousStatus) && DroneStatus.FAULT.equals(targetStatus)) {
            reviewDroneBlocksAfterCommit();
        }
        return toReport(savedReport);
    }

    /// KTV Drone chủ động mở phiếu sự cố mới cho drone (kèm tiêu đề, mô tả, ảnh hiện trường).
    /// Cho phép mở ngay cả khi drone chưa có KTV phụ trách hoặc đã ở trạng thái FAULT.
    @Transactional
    public LockerReportResponse createDroneIncidentReportByTechnician(
            Long droneId, CreateDroneIncidentReportRequest request, Long actorUserId) {
        DroneUnit unit = findDroneUnit(droneId);
        if (DroneStatus.IN_FLIGHT.equals(unit.getStatus())) {
            throw new BusinessException(
                    "DRONE_IN_FLIGHT_USE_FAIL",
                    "Drone đang bay — báo sự cố qua thao tác FAIL của đơn giao bằng drone thay vì đổi trạng thái",
                    HttpStatus.CONFLICT);
        }
        String title = normalizeText(request.title());
        String description = normalizeText(request.description());
        String previousStatus = unit.getStatus();
        unit.setStatus(DroneStatus.FAULT);
        unit.setFaultReason(description);
        DroneUnit savedUnit = droneUnitRepository.save(unit);
        appendDroneLog(
                savedUnit.getId(),
                "KTV báo sự cố drone: " + title + (StringUtils.hasText(description) ? " — " + description : ""),
                actorUserId);

        LockerReport report = new LockerReport();
        report.setLockerId(savedUnit.getLockerId());
        report.setDroneUnitId(savedUnit.getId());
        report.setCategory(ReportCategory.DRONE);
        report.setUserId(actorUserId == null ? 0L : actorUserId);
        report.setTitle(title);
        report.setDescription(description);
        Long unitTechId = savedUnit.getAssignedTechnicianId();
        boolean canSelfAssign = actorUserId != null
                && onDuty(actorUserId)
                && (unitTechId == null || Objects.equals(unitTechId, actorUserId));
        if (canSelfAssign) {
            report.setAssignedToUserId(actorUserId);
            report.setAssignedAt(LocalDateTime.now());
            report.setStatus("IN_PROGRESS");
        } else {
            Long routedTechId = unitTechId != null && onDuty(unitTechId) ? unitTechId : null;
            report.setRoutedToUserId(routedTechId);
        }
        LockerReport savedReport = reportRepository.save(report);
        attachmentService.attach(
                savedReport,
                AttachmentStage.REPORT,
                request.attachments(),
                actorUserId,
                null,
                rules.reportPhotosPerRequestReporter());
        notifyDroneRouted(savedReport, actorUserId);
        if (DroneStatus.RESERVED.equals(previousStatus)) {
            reviewDroneBlocksAfterCommit();
        }
        return toReport(savedReport);
    }

    /**
     * Idempotently creates the physical-drone inspection ticket and selects the
     * responsible kiosk technician for parcel recovery. The recovery workflow is
     * owned by order-service because it is tied to parcel custody and resolution.
     */
    @Transactional
    public IncidentTicketBundleResponse createIncidentTickets(CreateIncidentTicketsRequest request) {
        Optional<LockerReport> existing = reportRepository.findByExternalIncidentIdAndTicketType(
                request.incidentId(), "DRONE_INSPECTION");
        if (existing.isPresent()) {
            LockerReport report = existing.get();
            RecoveryAssignment recovery = selectRecoveryTechnician(request.latitude(), request.longitude());
            return new IncidentTicketBundleResponse(
                    report.getId(), report.getAssignedToUserId(), recovery.technicianId(), recovery.lockerId());
        }

        DroneUnit drone = findDroneUnit(request.droneUnitId());
        if (!drone.getCode().equalsIgnoreCase(request.droneCode())) {
            throw new BusinessException("INCIDENT_DRONE_MISMATCH", "Incident drone does not match the fleet record");
        }

        LockerReport report = new LockerReport();
        report.setLockerId(drone.getLockerId());
        report.setDroneUnitId(drone.getId());
        report.setCategory(ReportCategory.DRONE);
        report.setUserId(request.reporterUserId());
        report.setOrderId(request.orderId());
        report.setOrderCode(request.orderCode());
        report.setExternalIncidentId(request.incidentId());
        report.setIncidentCode(request.incidentCode());
        report.setTicketType("DRONE_INSPECTION");
        report.setTitle("Kiểm tra an toàn sau sự cố " + request.incidentCode());
        report.setDescription(buildIncidentInspectionDescription(request));
        // Chỉ tự giao cho KTV phụ trách drone khi người đó đang trong ca — giao cho người không trực thì phiếu nằm
        // IN_PROGRESS mà không ai làm (test 2026-10-29, RPT-44 giao cho tài khoản demo). Không trực ⇒ phiếu mở,
        // báo cả đội drone nhận.
        Long inspectionTechnician = activeTechnician(drone.getAssignedTechnicianId(), DRONE_TECHNICIAN);
        if (inspectionTechnician != null && !onDuty(inspectionTechnician)) {
            inspectionTechnician = null;
        }
        report.setRoutedToUserId(inspectionTechnician);
        if (inspectionTechnician != null) {
            report.setAssignedToUserId(inspectionTechnician);
            report.setAssignedAt(LocalDateTime.now());
            report.setStatus("IN_PROGRESS");
        } else {
            report.setStatus("OPEN");
        }
        LockerReport saved = reportRepository.save(report);
        if (inspectionTechnician != null) {
            publishStaffNotification(
                    DRONE_REPORT_ASSIGNED,
                    inspectionTechnician,
                    saved.getId(),
                    DRONE_REPORT_REFERENCE,
                    "Bạn được giao kiểm tra " + drone.getCode() + " sau sự cố " + request.incidentCode() + ".");
        } else {
            // Drone chưa có KTV phụ trách (hoặc KTV không còn hoạt động) ⇒ báo cả đội drone nhận phiếu.
            notifyDroneRouted(saved, null);
        }
        RecoveryAssignment recovery = selectRecoveryTechnician(request.latitude(), request.longitude());
        return new IncidentTicketBundleResponse(
                saved.getId(), inspectionTechnician, recovery.technicianId(), recovery.lockerId());
    }

    private String buildIncidentInspectionDescription(CreateIncidentTicketsRequest request) {
        // F1-G30 — drone dừng bất thường giữa chuyến: kiểm động cơ, pin, GPS, đường truyền thay vì cơ cấu giữ hàng.
        boolean stalled = "DRONE_STALLED".equalsIgnoreCase(request.incidentKind());
        StringBuilder value = new StringBuilder()
                .append(stalled
                        ? "Tới vị trí drone dừng, kiểm tra động cơ, pin, GPS, đường truyền điều khiển và kiện hàng. "
                        : "Kiểm tra hook/gripper, servo/actuator, dây điện và cơ cấu giữ hàng. ")
                .append("Sự cố ").append(request.incidentCode())
                .append(", đơn ").append(request.orderCode()).append(". ")
                .append(request.reason() == null ? "" : request.reason());
        if (request.latitude() != null && request.longitude() != null) {
            value.append(stalled ? " Vị trí drone dừng: " : " Vị trí báo rơi: ")
                    .append(request.latitude()).append(", ").append(request.longitude());
        }
        if (StringUtils.hasText(request.cameraSnapshotUrl())) {
            value.append(". Ảnh camera được lưu trong hồ sơ incident.");
        }
        return value.length() <= 2000 ? value.toString() : value.substring(0, 2000);
    }

    private RecoveryAssignment selectRecoveryTechnician(Double latitude, Double longitude) {
        if (latitude == null || longitude == null) {
            return new RecoveryAssignment(null, null);
        }

        // 1. Quét KTV đang trong ca trực (on-duty) có toạ độ GPS gần vị trí rơi nhất:
        //    Bao gồm cả LOCKER_TECHNICIAN và DRONE_TECHNICIAN (với KTV drone thì không được có đơn đang vận hành)
        var liveCandidate = liveRecoveryPresences(latitude, longitude).findFirst();

        if (liveCandidate.isPresent()) {
            Long techId = liveCandidate.get().getUserId();
            Long responsibilityLockerId = lockerRepository.findAll().stream()
                    .filter(l -> techId.equals(l.getAssignedTechnicianId()))
                    .map(LockerUnit::getId)
                    .findFirst()
                    .orElse(null);
            return new RecoveryAssignment(techId, responsibilityLockerId);
        }

        // 2. Fallback: tìm KTV phụ trách tủ gần điểm rơi nhất
        return lockerRepository.findAll().stream()
                .filter(locker -> "ACTIVE".equalsIgnoreCase(locker.getStatus()))
                .filter(locker -> locker.getLatitude() != null && locker.getLongitude() != null)
                .map(locker -> new RecoveryCandidate(
                        locker,
                        activeTechnician(locker.getAssignedTechnicianId(), LOCKER_TECHNICIAN),
                        distanceMeters(latitude, longitude, locker.getLatitude(), locker.getLongitude())))
                .filter(candidate -> candidate.technicianId() != null && !slaRestricted(candidate.technicianId()))
                .sorted(Comparator
                        .comparingDouble(RecoveryCandidate::distanceMeters)
                        .thenComparingLong(candidate -> activeWorkload(candidate.technicianId())))
                .map(candidate -> new RecoveryAssignment(candidate.technicianId(), candidate.locker().getId()))
                .findFirst()
                .orElse(new RecoveryAssignment(null, null));
    }

    /**
     * F1-G30 — mọi KTV có thể đi thu hồi trong bán kính {@code radiusMeters} quanh điểm sự cố, gần nhất trước:
     * cùng điều kiện với KTV được chọn tự động (đang trực, GPS còn hiệu lực, tài khoản hoạt động, KTV drone không
     * bận chuyến, không bị hạn chế nhận việc vì trễ SLA). order-service báo tất cả, ai nhận trước thì đi.
     */
    @Transactional(readOnly = true)
    public List<RecoveryCandidateResponse> recoveryCandidates(double latitude, double longitude, double radiusMeters) {
        Map<Long, Long> responsibility = new HashMap<>();
        lockerRepository.findAll().forEach(locker -> {
            if (locker.getAssignedTechnicianId() != null) {
                responsibility.putIfAbsent(locker.getAssignedTechnicianId(), locker.getId());
            }
        });
        return liveRecoveryPresences(latitude, longitude)
                .map(p -> new RecoveryCandidateResponse(
                        p.getUserId(),
                        DRONE_TECHNICIAN.equalsIgnoreCase(p.getTechnicianType()) ? DRONE_TECHNICIAN : LOCKER_TECHNICIAN,
                        (int) Math.round(distanceMeters(latitude, longitude, p.getLatitude(), p.getLongitude())),
                        DRONE_TECHNICIAN.equalsIgnoreCase(p.getTechnicianType()) ? null : responsibility.get(p.getUserId()),
                        p.getLatitude(),
                        p.getLongitude(),
                        p.getLastLocatedAt()))
                .filter(candidate -> candidate.distanceM() <= radiusMeters)
                .toList();
    }

    /// KTV đang trực có GPS còn hiệu lực và nhận được việc thu hồi, gần {@code (latitude, longitude)} nhất trước
    /// (bằng khoảng cách thì ít việc đang mở hơn trước).
    private java.util.stream.Stream<TechnicianPresence> liveRecoveryPresences(double latitude, double longitude) {
        // Lấy danh sách ID KTV drone đang bận đơn/chuyến bay vận hành từ order-service
        Set<Long> busyDroneTechIds = Set.of();
        try {
            var busyRes = orderClient.getBusyDroneTechnicianIds();
            if (busyRes != null && busyRes.data() != null) {
                busyDroneTechIds = busyRes.data();
            }
        } catch (Exception ex) {
            log.warn("Could not query busy drone technician IDs from order-service: {}", ex.getMessage());
        }
        final Set<Long> finalBusyDroneTechIds = busyDroneTechIds;
        LocalDateTime freshSince = LocalDateTime.now().minusMinutes(rules.technicianLocationMaxAgeMinutes());
        return presenceRepository.findByOnDutyTrue().stream()
                .filter(p -> p.getLatitude() != null && p.getLongitude() != null)
                .filter(p -> p.getLastLocatedAt() != null && p.getLastLocatedAt().isAfter(freshSince))
                .filter(p -> {
                    String type = p.getTechnicianType() != null ? p.getTechnicianType().toUpperCase() : "";
                    if (DRONE_TECHNICIAN.equals(type)) {
                        return activeTechnician(p.getUserId(), DRONE_TECHNICIAN) != null
                                && !finalBusyDroneTechIds.contains(p.getUserId())
                                && !slaRestricted(p.getUserId());
                    } else {
                        return activeTechnician(p.getUserId(), LOCKER_TECHNICIAN) != null
                                && !slaRestricted(p.getUserId());
                    }
                })
                .sorted(Comparator
                        .comparingDouble((TechnicianPresence p) -> distanceMeters(latitude, longitude, p.getLatitude(), p.getLongitude()))
                        .thenComparingLong(p -> activeWorkload(p.getUserId())));
    }
    /// KTV đang ở bậc "Hạn chế nhận việc" (đủ số phiếu trễ hạn SLA theo ngưỡng admin) thì không được phân công
    /// việc mới — cùng cách đếm với trang hiệu suất KTV.
    private boolean slaRestricted(Long technicianId) {
        int slaHours = rules.slaHours();
        LocalDateTime now = LocalDateTime.now();
        long overdue = reportRepository.findByAssignedToUserIdOrderByCreatedAtDesc(technicianId).stream()
                .filter(r -> !isClosedReport(r.getStatus()))
                .filter(r -> {
                    LocalDateTime due = r.getSlaDueAt();
                    if (due == null && r.getCreatedAt() != null) {
                        due = r.getCreatedAt().plusHours(slaHours);
                    }
                    return due != null && now.isAfter(due);
                })
                .count();
        return overdue >= rules.penaltyThresholds().restricted();
    }

    private Long activeTechnician(Long technicianId, String requiredRole) {
        if (technicianId == null) {
            return null;
        }
        UserSummary user = lookupUserQuietly(technicianId);
        return user != null
                        && "ACTIVE".equalsIgnoreCase(user.status())
                        && user.roles() != null
                        && user.roles().contains(requiredRole)
                ? technicianId
                : null;
    }

    private boolean onDuty(Long technicianId) {
        return presenceRepository.findByUserId(technicianId)
                .map(presence -> Boolean.TRUE.equals(presence.getOnDuty()))
                .orElse(false);
    }

    private long activeWorkload(Long technicianId) {
        return reportRepository.findByAssignedToUserIdOrderByCreatedAtDesc(technicianId).stream()
                .filter(report -> OPEN_REPORT_STATUSES.contains(report.getStatus()))
                .count();
    }

    private static double distanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double lat = Math.toRadians(lat2 - lat1);
        double lon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(lat / 2) * Math.sin(lat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(lon / 2) * Math.sin(lon / 2);
        return 6_371_000 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    private record RecoveryCandidate(LockerUnit locker, Long technicianId, double distanceMeters) {
    }

    private record RecoveryAssignment(Long technicianId, Long lockerId) {
    }

    /// Đổi trạng thái tay (KTV drone / admin):
    /// - RESERVED/IN_FLIGHT do luồng điều phối quản lý;
    /// - drone đang bay gặp sự cố phải báo qua luồng FAIL của đơn drone (giữ đơn/kiện hàng đúng trạng thái);
    /// - drone còn phiếu sự cố/kiểm tra mở không được về IDLE/CHARGING — hoàn tất phiếu sẽ tự đưa drone
    ///   về hoạt động.
    private void validateManualDroneStatusChange(DroneUnit unit, String status) {
        if (DroneStatus.onMission(status)) {
            throw new BusinessException(
                    "DRONE_STATUS_WORKFLOW_MANAGED",
                    status + " is managed by the dispatch workflow");
        }
        if (DroneStatus.FAULT.equals(status) && DroneStatus.IN_FLIGHT.equals(unit.getStatus())) {
            throw new BusinessException(
                    "DRONE_IN_FLIGHT_USE_FAIL",
                    "Drone đang bay — báo sự cố qua thao tác FAIL của đơn giao bằng drone thay vì đổi trạng thái",
                    HttpStatus.CONFLICT);
        }
        if (DroneStatus.RETURNING.equals(unit.getStatus()) && !DroneStatus.FAULT.equals(status)) {
            throw new BusinessException(
                    "DRONE_RETURNING",
                    "Drone đang bay về trạm — bấm \"Drone đã về trạm\" ở đơn giao hàng để đưa drone về hoạt động",
                    HttpStatus.CONFLICT);
        }
        if ((DroneStatus.RESERVED.equals(unit.getStatus()) || DroneStatus.IN_FLIGHT.equals(unit.getStatus()))
                && !DroneStatus.FAULT.equals(status)) {
            throw new BusinessException(
                    "DRONE_ACTIVE_MISSION",
                    DroneStatus.MAINTENANCE.equals(status)
                            ? "Drone đang thực hiện đơn giao hàng. Vui lòng hoàn tất đơn hiện tại trước khi chuyển sang bảo trì"
                            : "Không thể đổi trạng thái khi Drone đang thực hiện đơn giao hàng");
        }
        if (DRONE_OPERATIONAL_STATUSES.contains(status)) {
            reportRepository
                    .findFirstByDroneUnitIdAndStatusInOrderByCreatedAtDesc(unit.getId(), OPEN_REPORT_STATUSES)
                    .ifPresent(report -> {
                        throw new BusinessException(
                                "DRONE_HAS_OPEN_REPORT",
                                "Drone còn phiếu RPT-" + report.getId()
                                        + " chưa hoàn tất — hoàn tất phiếu để đưa drone về hoạt động",
                                HttpStatus.CONFLICT);
                    });
        }
    }

    @Transactional
    public DroneUnitResponse updateDroneStatusInternal(Long id, String status, String reason) {
        return updateDroneStatusInternal(id, status, reason, null, false);
    }

    @Transactional
    public DroneUnitResponse transitionDroneStatusInternal(
            Long id, String expectedStatus, String status, String reason) {
        return transitionDroneStatusInternal(id, expectedStatus, status, reason, true);
    }

    @Transactional
    public DroneUnitResponse transitionDroneStatusInternal(
            Long id, String expectedStatus, String status, String reason, boolean createFaultReport) {
        return transitionDroneStatusInternal(id, expectedStatus, status, reason, createFaultReport, null);
    }

    @Transactional
    public DroneUnitResponse transitionDroneStatusInternal(
            Long id,
            String expectedStatus,
            String status,
            String reason,
            boolean createFaultReport,
            Long actorUserId) {
        return transitionDroneStatusInternal(id, expectedStatus, status, reason, createFaultReport, actorUserId, null);
    }

    /// Drone bay về trạm (F1-G19) chỉ kết thúc bằng: về tới trạm (IDLE / CHARGING) hoặc hỏng dọc đường (FAULT).
    private static final Set<String> RETURNING_EXITS = Set.of(DroneStatus.IDLE, DroneStatus.CHARGING, DroneStatus.FAULT);

    @Transactional
    public DroneUnitResponse transitionDroneStatusInternal(
            Long id,
            String expectedStatus,
            String status,
            String reason,
            boolean createFaultReport,
            Long actorUserId,
            Integer batteryPercent) {
        DroneUnit unit = droneUnitRepository
                .findByIdForUpdate(id)
                .orElseThrow(() -> new NotFoundException("DroneUnit", id));
        if (!expectedStatus.equals(unit.getStatus())) {
            throw new BusinessException(
                    "DRONE_STATUS_CONFLICT",
                    "Drone status changed; expected " + expectedStatus + " but was " + unit.getStatus());
        }
        if (DroneStatus.RETURNING.equals(status) && !DroneStatus.IN_FLIGHT.equals(expectedStatus)) {
            throw new BusinessException(
                    "DRONE_STATUS_TRANSITION_INVALID", "Only a drone in flight can start its return to the station");
        }
        if (DroneStatus.RETURNING.equals(expectedStatus) && !RETURNING_EXITS.contains(status)) {
            throw new BusinessException(
                    "DRONE_STATUS_TRANSITION_INVALID",
                    "A returning drone can only become IDLE, CHARGING or FAULT, not " + status);
        }
        if (batteryPercent != null) {
            if (batteryPercent < 0 || batteryPercent > 100) {
                throw new BusinessException("DRONE_BATTERY_INVALID", "Battery percent must be between 0 and 100");
            }
            unit.setBatteryPercent(batteryPercent);
        }
        return updateDroneStatusInternal(unit, status, reason, actorUserId, false, createFaultReport);
    }

    private DroneUnitResponse updateDroneStatusInternal(
            Long id, String status, String reason, Long actorUserId, boolean requireOwnership) {
        return updateDroneStatusInternal(findDroneUnit(id), status, reason, actorUserId, requireOwnership);
    }

    private DroneUnitResponse updateDroneStatusInternal(
            DroneUnit unit, String status, String reason, Long actorUserId, boolean requireOwnership) {
        return updateDroneStatusInternal(unit, status, reason, actorUserId, requireOwnership, true);
    }

    private DroneUnitResponse updateDroneStatusInternal(
            DroneUnit unit, String status, String reason, Long actorUserId,
            boolean requireOwnership, boolean createFaultReport) {
        return updateDroneStatusInternal(
                unit, status, reason, actorUserId, requireOwnership, createFaultReport, false, false);
    }

    private DroneUnitResponse updateDroneStatusInternal(
            DroneUnit unit, String status, String reason, Long actorUserId,
            boolean requireOwnership, boolean createFaultReport,
            boolean createMaintenanceReport, boolean selfAssignReport) {
        if (!DroneStatus.ALL.contains(status)) {
            throw new BusinessException("DRONE_STATUS_INVALID", "Unknown drone status: " + status);
        }
        boolean fault = DroneStatus.FAULT.equals(status);
        boolean maintenance = DroneStatus.MAINTENANCE.equals(status);
        String normalizedReason = normalizeText(reason);
        if (fault && !StringUtils.hasText(normalizedReason)) {
            throw new BusinessException("DRONE_FAULT_REASON_REQUIRED", "A reason is required to mark a drone as FAULT");
        }
        if (requireOwnership) {
            requireDroneOwnership(unit, actorUserId);
        }
        if (DroneStatus.IN_FLIGHT.equals(status) && !Boolean.TRUE.equals(unit.getActive())) {
            throw new BusinessException("DRONE_INACTIVE", "Inactive drone cannot take off");
        }
        // #7 An toan: khong cho cat canh khi pin qua thap.
        if (DroneStatus.IN_FLIGHT.equals(status)
                && unit.getBatteryPercent() != null
                && unit.getBatteryPercent() <= rules.droneLowBatteryPercent()) {
            throw new BusinessException(
                    "DRONE_BATTERY_TOO_LOW",
                    "Battery is too low to fly (" + unit.getBatteryPercent() + "%), needs charging first");
        }
        String previousStatus = unit.getStatus();
        unit.setStatus(status);
        unit.setFaultReason(fault ? normalizedReason : null);
        // #7 Roi trang thai CHARGING => ghi nhan mốc sac xong gan nhat.
        if (DroneStatus.CHARGING.equals(previousStatus) && !DroneStatus.CHARGING.equals(status)) {
            unit.setLastChargedAt(LocalDateTime.now());
        }
        DroneUnit saved = droneUnitRepository.save(unit);
        if (DRONE_OPERATIONAL_STATUSES.contains(status)) {
            closePendingAdHocDroneSchedules(saved.getId());
        }
        String note = "Chuyển trạng thái %s → %s%s"
                .formatted(
                        previousStatus,
                        status,
                        (fault || maintenance) && StringUtils.hasText(normalizedReason) ? ": " + normalizedReason : "");
        appendDroneLog(saved.getId(), note, actorUserId);
        // #2 FAULT thu cong mo phieu su co cho doi drone; con bao tri dung MaintenanceSchedule rieng.
        if (fault && createFaultReport) {
            openDroneReport(saved, DroneStatus.FAULT, normalizedReason, actorUserId, selfAssignReport);
        }
        if (DroneStatus.RESERVED.equals(previousStatus) && DroneStatus.FAULT.equals(status)) {
            reviewDroneBlocksAfterCommit();
        }
        return toDroneUnit(saved);
    }

    /// #5 KTV nha quyen phu trach mot drone (de ban giao ca).
    @Transactional
    public DroneUnitResponse releaseDrone(Long id, Long actorUserId) {
        DroneUnit unit = findDroneUnit(id);
        requireDroneOwnership(unit, actorUserId);
        unit.setAssignedTechnicianId(null);
        DroneUnit saved = droneUnitRepository.save(unit);
        syncScheduleTechnicianWithDevice(scheduleRepository.findByDroneUnitIdAndDeletedAtIsNull(id), null);
        appendDroneLog(saved.getId(), "Nhả quyền phụ trách drone", actorUserId);
        return toDroneUnit(saved);
    }

    /// #4 Admin chinh sua drone: doi tu goc va/hoac doi ma.
    @Transactional
    public DroneUnitResponse updateDroneUnit(Long id, DroneUpdateRequest request) {
        return updateDroneUnit(id, request, null);
    }

    @Transactional
    public DroneUnitResponse updateDroneUnit(Long id, DroneUpdateRequest request, Long actorUserId) {
        DroneUnit unit = findDroneUnit(id);
        requireDroneWithoutActiveMission(unit, "edit");
        Long previousLockerId = unit.getLockerId();
        if (request.lockerId() != null && !request.lockerId().equals(unit.getLockerId())) {
            requireLandingPad(lockerRepository
                    .findById(request.lockerId())
                    .orElseThrow(() -> new NotFoundException("Locker", request.lockerId())));
            unit.setLockerId(request.lockerId());
        }
        if (StringUtils.hasText(request.code()) && !request.code().equals(unit.getCode())) {
            if (droneUnitRepository.existsByCodeAndActiveTrue(request.code())) {
                throw new BusinessException("DRONE_CODE_DUPLICATE", "Drone code already exists: " + request.code());
            }
            unit.setCode(request.code());
        }
        DroneUnit saved = droneUnitRepository.save(unit);
        if (!Objects.equals(previousLockerId, saved.getLockerId())) {
            appendDroneLog(
                    saved.getId(),
                    "Đổi trạm hoạt động: " + lockerLabel(previousLockerId) + " → " + lockerLabel(saved.getLockerId()),
                    actorUserId);
        }
        // Không cập nhật các bảng report/order/mission/schedule: các bản ghi này là lịch sử
        // và phải tiếp tục trỏ tới trạm đã được chốt tại thời điểm phát sinh.
        return toDroneUnit(saved);
    }

    /// #4 Ngung hoat dong drone (xoa mem) — an khoi danh sach van hanh, giu lich su log.
    @Transactional
    public void decommissionDrone(Long id, String reason, Long actorUserId) {
        String deleteReason = DeleteReason.require(reason);
        DroneUnit unit = findDroneUnit(id);
        if (DroneStatus.onMission(unit.getStatus())) {
            throw new BusinessException(
                    "DRONE_ACTIVE_MISSION", "Không thể xóa drone " + unit.getCode() + " đang có nhiệm vụ bay");
        }
        unit.setActive(false);
        unit.setAssignedTechnicianId(null);
        unit.setStatus(DroneStatus.MAINTENANCE);
        unit.setDeletedAt(LocalDateTime.now());
        unit.setDeletedBy(actorUserId);
        unit.setDeletedReason(deleteReason);
        droneUnitRepository.save(unit);
        // Nhả bộ điều khiển để gắn sang drone khác; drone_devices.drone_id là UNIQUE.
        droneDeviceRepository.findByDroneId(id).ifPresent(device -> {
            device.setDroneId(null);
            device.setDroneCode(null);
            droneDeviceRepository.save(device);
        });
        appendDroneLog(id, "Xóa drone: " + deleteReason, actorUserId);
    }

    private LockerReport openDroneFaultReport(DroneUnit unit, String reason, Long actorUserId) {
        return openDroneReport(unit, DroneStatus.FAULT, reason, actorUserId, false, null, null);
    }

    private LockerReport openDroneReport(
            DroneUnit unit, String targetStatus, String reason, Long actorUserId, boolean selfAssign) {
        return openDroneReport(unit, targetStatus, reason, actorUserId, selfAssign, actorUserId, null);
    }

    /// #2 Mo 1 phieu gan voi drone (box_id NULL) de no vao chung hang doi
    /// SLA/qua han nhu phieu o tu. `selfAssign`: true khi KTV phụ trách tự báo trên app hoặc kiểm tra định kỳ FAIL.
    private LockerReport openDroneReport(
            DroneUnit unit, String targetStatus, String reason, Long actorUserId,
            boolean selfAssign, Long assigneeId, Long scheduleId) {
        return openDroneReport(unit, targetStatus, reason, actorUserId, selfAssign, assigneeId, scheduleId, null);
    }

    private LockerReport openDroneReport(
            DroneUnit unit, String targetStatus, String reason, Long actorUserId,
            boolean selfAssign, Long assigneeId, Long scheduleId, String customTitle) {
        boolean maintenance = DroneStatus.MAINTENANCE.equals(targetStatus);
        Long effectiveAssignee = selfAssign ? (assigneeId != null ? assigneeId : actorUserId) : null;
        Optional<LockerReport> existing =
                reportRepository.findFirstByDroneUnitIdAndStatusInOrderByCreatedAtDesc(unit.getId(), OPEN_REPORT_STATUSES);
        if (existing.isPresent()) {
            LockerReport existingReport = existing.get();
            boolean reuseExisting = maintenance
                    || scheduleId != null
                    || !TICKET_TYPE_DRONE_MAINTENANCE.equalsIgnoreCase(existingReport.getTicketType());
            if (reuseExisting) {
                boolean changed = false;
                if (scheduleId != null && existingReport.getScheduleId() == null) {
                    existingReport.setScheduleId(scheduleId);
                    changed = true;
                }
                if (!maintenance
                        && scheduleId == null
                        && effectiveAssignee != null
                        && "OPEN".equalsIgnoreCase(existingReport.getStatus())
                        && existingReport.getAssignedToUserId() == null) {
                    existingReport.setAssignedToUserId(effectiveAssignee);
                    existingReport.setAssignedAt(LocalDateTime.now());
                    existingReport.setStatus("IN_PROGRESS");
                    changed = true;
                }
                if (changed) {
                    existingReport = reportRepository.save(existingReport);
                }
                if (!maintenance
                        && scheduleId == null
                        && StringUtils.hasText(reason)
                        && !Objects.equals(reason.trim(), existingReport.getDescription())) {
                    RepairLog extra = new RepairLog();
                    extra.setReportId(existingReport.getId());
                    extra.setActorUserId(actorUserId);
                    extra.setNote("[BÁO LỖI BỔ SUNG] " + reason.trim());
                    repairLogRepository.save(extra);
                }
                return existingReport;
            }
        }
        LockerReport report = new LockerReport();
        report.setLockerId(unit.getLockerId());
        report.setDroneUnitId(unit.getId());
        report.setCategory(ReportCategory.DRONE);
        if (scheduleId != null) {
            report.setScheduleId(scheduleId);
        }
        if (maintenance) {
            report.setTicketType(TICKET_TYPE_DRONE_MAINTENANCE);
        }
        report.setUserId(actorUserId == null ? 0L : actorUserId);
        report.setTitle(StringUtils.hasText(customTitle)
                ? customTitle
                : (maintenance ? "Bảo trì Drone " + unit.getCode() : "Drone " + unit.getCode() + " lỗi"));
        report.setDescription(StringUtils.hasText(reason)
                ? reason
                : (maintenance ? "Đưa drone vào bảo trì" : "Drone reported faulty"));
        if (effectiveAssignee != null) {
            report.setAssignedToUserId(effectiveAssignee);
            report.setAssignedAt(LocalDateTime.now());
            report.setStatus("IN_PROGRESS");
        } else {
            Long routedTechId = unit.getAssignedTechnicianId();
            if (routedTechId != null && !onDuty(routedTechId)) {
                routedTechId = null;
            }
            report.setRoutedToUserId(routedTechId);
        }
        LockerReport saved = reportRepository.save(report);
        notifyDroneRouted(saved, actorUserId);
        return saved;
    }

    private void reviewDroneBlocksAfterCommit() {
        if (orderClient == null) {
            return;
        }
        Runnable trigger = () -> {
            try {
                orderClient.reviewDroneBlocks();
            } catch (Exception ex) {
                log.warn("Could not trigger order-service drone block review: {}", ex.getMessage());
            }
        };
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            trigger.run();
                        }
                    });
        } else {
            trigger.run();
        }
    }

    private static String technicianLabel(Long technicianId) {
        return technicianId == null ? "chưa phân công" : "KTV #" + technicianId;
    }

    @Transactional
    public DroneUnitResponse updateDroneBattery(Long id, Integer batteryPercent, Long actorUserId) {
        DroneUnit unit = findDroneUnit(id);
        requireDroneOwnership(unit, actorUserId);
        return updateDroneBattery(unit, batteryPercent, actorUserId);
    }

    @Transactional
    public DroneUnitResponse updateDroneBatteryAsAdmin(Long id, Integer batteryPercent, Long actorUserId) {
        return updateDroneBattery(findDroneUnit(id), batteryPercent, actorUserId);
    }

    private DroneUnitResponse updateDroneBattery(
            DroneUnit unit, Integer batteryPercent, Long actorUserId) {
        Integer previousBattery = unit.getBatteryPercent();
        unit.setBatteryPercent(batteryPercent);
        if (batteryPercent == 100) {
            unit.setLastChargedAt(LocalDateTime.now());
        }
        DroneUnit saved = droneUnitRepository.save(unit);
        appendDroneLog(saved.getId(), "Cập nhật pin " + batteryPercent + "%", actorUserId);
        audit(
                ActionLog.Entry.of("DRONE_BATTERY_UPDATED", "DRONE", saved.getId(), saved.getCode())
                        .locker(saved.getLockerId())
                        .change(previousBattery == null ? null : previousBattery + "%", batteryPercent + "%"),
                actorUserId,
                null);
        return toDroneUnit(saved);
    }

    /// Pin do chính drone báo về. Khác cập nhật tay: không ghi nhật ký bảo trì và không coi
    /// 100 % là "vừa sạc xong".
    @Transactional
    public DroneUnitResponse recordDroneTelemetry(String code, Integer batteryPercent) {
        return recordDroneTelemetry(new DroneTelemetryRequest(
                code, batteryPercent, null, null, null, null, null, null, null, null, null, null, null, null, null));
    }

    @Transactional
    public DroneUnitResponse recordDroneTelemetry(DroneTelemetryRequest request) {
        DroneUnit unit = droneUnitRepository
                .findByCodeAndActiveTrue(request.code())
                .orElseThrow(() -> new BusinessException(
                        "DRONE_NOT_FOUND", "Drone not found: " + request.code(), org.springframework.http.HttpStatus.NOT_FOUND));
        if (request.batteryPercent() != null && !request.batteryPercent().equals(unit.getBatteryPercent())) {
            unit.setBatteryPercent(request.batteryPercent());
            unit = droneUnitRepository.save(unit);
        }

        final Long finalUnitId = unit.getId();
        final String finalUnitCode = unit.getCode();
        String mac = request.macAddress() != null && !request.macAddress().isBlank()
                ? request.macAddress().trim().toUpperCase(Locale.ROOT)
                : "DRONE:" + unit.getCode();

        DroneDevice device = droneDeviceRepository.findByDroneId(finalUnitId)
                .or(() -> droneDeviceRepository.findByMacAddress(mac))
                .orElseGet(() -> {
                    DroneDevice created = new DroneDevice();
                    created.setMacAddress(mac);
                    created.setDroneId(finalUnitId);
                    created.setDroneCode(finalUnitCode);
                    return created;
                });

        device.setDroneId(unit.getId());
        device.setDroneCode(unit.getCode());
        if (request.macAddress() != null && !request.macAddress().isBlank()) {
            device.setMacAddress(request.macAddress().trim().toUpperCase(Locale.ROOT));
        }
        if (request.ipAddress() != null) {
            device.setIpAddress(request.ipAddress());
        }
        if (request.firmwareVersion() != null) {
            device.setFirmwareVersion(request.firmwareVersion());
        }
        if (request.mavlinkStatus() != null) {
            device.setMavlinkStatus(request.mavlinkStatus());
        }
        if (request.flightMode() != null) {
            device.setFlightMode(request.flightMode());
        }
        if (request.armed() != null) {
            device.setArmed(request.armed());
        }
        if (request.landedState() != null) {
            device.setLandedState(request.landedState());
        }
        if (request.gpsFixType() != null) {
            device.setGpsFixType(request.gpsFixType());
        }
        if (request.gpsSatellites() != null) {
            device.setGpsSatellites(request.gpsSatellites());
        }
        if (request.batteryPercent() != null) {
            device.setBatteryPercent(request.batteryPercent());
        }
        if (request.voltageV() != null) {
            device.setVoltageV(request.voltageV());
        }
        if (request.currentA() != null) {
            device.setCurrentA(request.currentA());
        }
        // F1-G25 — nguồn % pin đi cùng con số; vị trí chỉ ghi khi có toạ độ hợp lệ, giữ vị trí cũ khi mất GPS.
        if (request.batteryPercent() != null) {
            device.setBatteryPercentSource(request.batteryPercentSource());
        }
        if (validCoordinates(request.latitude(), request.longitude())) {
            device.setLastLatitude(request.latitude());
            device.setLastLongitude(request.longitude());
            device.setPositionUpdatedAt(LocalDateTime.now());
        }
        if (request.groundSpeedMs() != null && request.groundSpeedMs() >= 0 && request.groundSpeedMs() < 1000) {
            device.setGroundSpeedMs(BigDecimal.valueOf(request.groundSpeedMs()).setScale(2, java.math.RoundingMode.HALF_UP));
        }
        if ("DISCONNECTED".equalsIgnoreCase(request.mavlinkStatus()) || "HEARTBEAT_LOST".equalsIgnoreCase(request.mavlinkStatus())) {
            device.setBatteryPercentSource(null);
            device.setGroundSpeedMs(null);
            device.setArmed(null);
            device.setFlightMode(null);
            device.setLandedState(null);
            device.setGpsFixType(null);
            device.setGpsSatellites(null);
            device.setBatteryPercent(null);
            device.setVoltageV(null);
            device.setCurrentA(null);
        }
        if (request.cameraStatus() != null) {
            device.setCameraStatus(request.cameraStatus());
        }
        if (request.cameraStreamUrl() != null) {
            device.setCameraStreamUrl(request.cameraStreamUrl());
        } else if (device.getCameraStreamUrl() == null && request.ipAddress() != null) {
            device.setCameraStreamUrl("http://" + request.ipAddress() + ":8080/stream.mjpg");
        }
        boolean wasOffline = !DroneDeviceResponse.isOnline(device.getLastSeenAt());
        String oldMavlink = device.getMavlinkStatus();
        device.setLastSeenAt(LocalDateTime.now());
        droneDeviceRepository.save(device);

        if (wasOffline) {
            DroneIotLog logPi = new DroneIotLog();
            logPi.setDroneId(unit.getId());
            logPi.setDroneCode(unit.getCode());
            logPi.setComponent("PI_CONTROLLER");
            logPi.setEventType("POWER_CONNECTED");
            logPi.setResult("ONLINE");
            logPi.setActorType("SYSTEM");
            logPi.setActorId("Pi-Bootloader");
            logPi.setMessage("Bộ xử lý Raspberry Pi đã có nguồn và trực tuyến — bắt đầu nhận telemetry.");

            logPi.setCreatedAt(LocalDateTime.now());
            droneIotLogRepository.save(logPi);
        }
        if (request.mavlinkStatus() != null && !request.mavlinkStatus().equalsIgnoreCase(oldMavlink)) {
            String statusUpper = request.mavlinkStatus().toUpperCase(Locale.ROOT);
            DroneIotLog logPixhawk = new DroneIotLog();
            logPixhawk.setDroneId(unit.getId());
            logPixhawk.setDroneCode(unit.getCode());
            logPixhawk.setComponent("PIXHAWK");
            if ("CONNECTED".equals(statusUpper)) {
                logPixhawk.setEventType("PIXHAWK_CONNECTED");
                logPixhawk.setResult("CONNECTED");
                logPixhawk.setMessage("Ket noi MAVLink on dinh voi bo dieu khien Pixhawk qua UART.");
            } else {
                logPixhawk.setEventType("PIXHAWK_DISCONNECTED");
                logPixhawk.setResult("DISCONNECTED");
                logPixhawk.setMessage("Canh bao: Mat ket noi MAVLink voi Pixhawk (" + request.mavlinkStatus() + ").");
            }
            logPixhawk.setActorType("SYSTEM");
            logPixhawk.setActorId("MAVLink-Router");

            logPixhawk.setCreatedAt(LocalDateTime.now());
            droneIotLogRepository.save(logPixhawk);
        }

        return toDroneUnit(unit);
    }

    @Transactional(readOnly = true)
    public DroneDeviceResponse getDroneDevice(Long droneId) {
        if (droneId == null) return null;
        return droneDeviceRepository.findByDroneId(droneId)
                .map(this::toDroneDeviceResponse)
                .orElse(null);
    }

    @Transactional(readOnly = true)
    public List<DroneDeviceResponse> listDroneDevices() {
        return droneDeviceRepository.findAllByOrderByIdAsc().stream()
                .map(this::toDroneDeviceResponse)
                .toList();
    }

    @Transactional
    public DroneDeviceResponse assignDroneDevice(Long deviceId, Long droneId) {
        return assignDroneDevice(deviceId, droneId, null, null);
    }

    @Transactional
    public DroneDeviceResponse assignDroneDevice(Long deviceId, Long droneId, Long actorUserId) {
        return assignDroneDevice(deviceId, droneId, null, actorUserId);
    }

    @Transactional
    public DroneDeviceResponse assignDroneDevice(Long deviceId, Long droneId, String ipAddress, Long actorUserId) {
        DroneDevice device = droneDeviceRepository.findById(deviceId)
                .orElseThrow(() -> new NotFoundException("DroneDevice", deviceId));
        DroneUnit drone = findDroneUnit(droneId);

        // Chặn gán trùng: Nếu thiết bị này đã được gán cho drone khác
        if (device.getDroneId() != null && !device.getDroneId().equals(droneId)) {
            String otherDrone = device.getDroneCode() != null ? device.getDroneCode() : ("#" + device.getDroneId());
            String piIdent = StringUtils.hasText(device.getIpAddress()) ? device.getIpAddress() : device.getMacAddress();
            throw new BusinessException(
                    "DRONE_DEVICE_ALREADY_ASSIGNED",
                    "Bộ điều khiển Raspberry Pi (IP: " + piIdent + ") đang được gán cho drone " + otherDrone + ". Không được gán trùng!",
                    HttpStatus.CONFLICT
            );
        }

        // Nếu có cập nhật IP, kiểm tra xem IP này có đang bị drone khác dùng không
        if (StringUtils.hasText(ipAddress)) {
            String trimmedIp = ipAddress.trim();
            droneDeviceRepository.findAll().stream()
                    .filter(d -> d.getDroneId() != null && !d.getDroneId().equals(droneId) && !d.getId().equals(deviceId))
                    .filter(d -> trimmedIp.equalsIgnoreCase(d.getIpAddress()))
                    .findFirst()
                    .ifPresent(other -> {
                        String otherDrone = other.getDroneCode() != null ? other.getDroneCode() : ("#" + other.getDroneId());
                        throw new BusinessException(
                                "DRONE_DEVICE_ALREADY_ASSIGNED",
                                "Bộ điều khiển Raspberry Pi (IP: " + trimmedIp + ") đang được gán cho drone " + otherDrone + ". Không được gán trùng!",
                                HttpStatus.CONFLICT
                        );
                    });
            device.setIpAddress(trimmedIp);
            if (device.getCameraStreamUrl() == null || device.getCameraStreamUrl().isBlank()) {
                device.setCameraStreamUrl("http://" + trimmedIp + ":8080/stream.mjpg");
            }
        }

        droneDeviceRepository.findByDroneId(droneId).ifPresent(old -> {
            if (!old.getId().equals(deviceId)) {
                String oldDesc = formatDroneDeviceIdentifier(old);
                old.setDroneId(null);
                old.setDroneCode(null);
                droneDeviceRepository.save(old);
                appendDroneLog(drone.getId(), "Gỡ bộ điều khiển Raspberry Pi cũ: " + oldDesc, actorUserId);
                recordDroneIotLogSilently(
                        drone.getId(),
                        drone.getCode(),
                        "PI_CONTROLLER",
                        "HARDWARE_DETACH",
                        "RELEASED",
                        actorUserId != null ? "USER#" + actorUserId : "SYSTEM",
                        "Gỡ bộ điều khiển Raspberry Pi cũ: " + oldDesc
                );
            }
        });

        device.setDroneId(drone.getId());
        device.setDroneCode(drone.getCode());
        DroneDevice saved = droneDeviceRepository.save(device);

        String deviceDesc = formatDroneDeviceIdentifier(saved);
        appendDroneLog(drone.getId(), "Gán bộ điều khiển Raspberry Pi: " + deviceDesc, actorUserId);
        recordDroneIotLogSilently(
                drone.getId(),
                drone.getCode(),
                "PI_CONTROLLER",
                "HARDWARE_ATTACH",
                "SUCCESS",
                actorUserId != null ? "USER#" + actorUserId : "SYSTEM",
                "Gán bộ điều khiển Raspberry Pi: " + deviceDesc
        );

        return toDroneDeviceResponse(saved);
    }

    @Transactional
    public DroneDeviceResponse unassignDroneDevice(Long deviceId) {
        return unassignDroneDevice(deviceId, null);
    }

    @Transactional
    public DroneDeviceResponse unassignDroneDevice(Long deviceId, Long actorUserId) {
        DroneDevice device = droneDeviceRepository.findById(deviceId)
                .orElseThrow(() -> new NotFoundException("DroneDevice", deviceId));
        Long previousDroneId = device.getDroneId();
        String previousDroneCode = device.getDroneCode();
        String deviceDesc = formatDroneDeviceIdentifier(device);

        device.setDroneId(null);
        device.setDroneCode(null);
        DroneDevice saved = droneDeviceRepository.save(device);

        if (previousDroneId != null) {
            appendDroneLog(previousDroneId, "Gỡ bộ điều khiển Raspberry Pi: " + deviceDesc, actorUserId);
            recordDroneIotLogSilently(
                    previousDroneId,
                    previousDroneCode != null ? previousDroneCode : "DRONE-" + previousDroneId,
                    "PI_CONTROLLER",
                    "HARDWARE_DETACH",
                    "RELEASED",
                    actorUserId != null ? "USER#" + actorUserId : "SYSTEM",
                    "Gỡ bộ điều khiển Raspberry Pi: " + deviceDesc
            );
        }

        return toDroneDeviceResponse(saved);
    }

    @Transactional
    public DroneDeviceResponse registerOrUpdateDroneDevice(Long droneId, String macAddress, String ipAddress, String cameraStreamUrl) {
        return registerOrUpdateDroneDevice(droneId, macAddress, ipAddress, cameraStreamUrl, null);
    }

    @Transactional
    public DroneDeviceResponse registerOrUpdateDroneDevice(
            Long droneId, String macAddress, String ipAddress, String cameraStreamUrl, Long actorUserId) {
        DroneUnit drone = findDroneUnit(droneId);
        String mac = macAddress != null && !macAddress.isBlank()
                ? macAddress.trim().toUpperCase(Locale.ROOT)
                : "DRONE:" + drone.getCode();
        String trimmedIp = ipAddress != null && !ipAddress.isBlank() ? ipAddress.trim() : null;

        // Chặn gán trùng: Kiểm tra xem IP hoặc MAC này có đang được gán cho một drone KHÁC hay không
        if (trimmedIp != null || (mac != null && !mac.startsWith("DRONE:"))) {
            droneDeviceRepository.findAll().stream()
                    .filter(d -> d.getDroneId() != null && !d.getDroneId().equals(drone.getId()))
                    .filter(d -> (trimmedIp != null && trimmedIp.equalsIgnoreCase(d.getIpAddress()))
                            || (mac != null && !mac.startsWith("DRONE:") && mac.equalsIgnoreCase(d.getMacAddress())))
                    .findFirst()
                    .ifPresent(other -> {
                        String otherDrone = other.getDroneCode() != null ? other.getDroneCode() : ("#" + other.getDroneId());
                        String ident = trimmedIp != null ? trimmedIp : other.getMacAddress();
                        throw new BusinessException(
                                "DRONE_DEVICE_ALREADY_ASSIGNED",
                                "Bộ điều khiển Raspberry Pi (IP: " + ident + ") đang được gán cho drone " + otherDrone + ". Không được gán trùng!",
                                HttpStatus.CONFLICT
                        );
                    });
        }

        DroneDevice device = droneDeviceRepository.findByDroneId(drone.getId())
                .or(() -> macAddress != null && !macAddress.isBlank() ? droneDeviceRepository.findByMacAddress(mac) : java.util.Optional.empty())
                .or(() -> trimmedIp != null ? droneDeviceRepository.findByIpAddress(trimmedIp) : java.util.Optional.empty())
                .orElseGet(() -> {
                    DroneDevice created = new DroneDevice();
                    created.setMacAddress(mac);
                    created.setDroneId(drone.getId());
                    created.setDroneCode(drone.getCode());
                    return created;
                });

        if (device.getDroneId() != null && !device.getDroneId().equals(drone.getId())) {
            String otherDrone = device.getDroneCode() != null ? device.getDroneCode() : ("#" + device.getDroneId());
            String ident = device.getIpAddress() != null ? device.getIpAddress() : device.getMacAddress();
            throw new BusinessException(
                    "DRONE_DEVICE_ALREADY_ASSIGNED",
                    "Bộ điều khiển Raspberry Pi (IP: " + ident + ") đang được gán cho drone " + otherDrone + ". Không được gán trùng!",
                    HttpStatus.CONFLICT
            );
        }

        device.setDroneId(drone.getId());
        device.setDroneCode(drone.getCode());
        device.setMacAddress(mac);
        if (trimmedIp != null) {
            device.setIpAddress(trimmedIp);
        }
        if (cameraStreamUrl != null && !cameraStreamUrl.isBlank()) {
            device.setCameraStreamUrl(cameraStreamUrl.trim());
        } else if (device.getIpAddress() != null && !device.getIpAddress().isBlank()) {
            device.setCameraStreamUrl("http://" + device.getIpAddress() + ":8080/stream.mjpg");
        }
        // Thao tác gán cấu hình thiết bị của Admin: KHÔNG giả lập lastSeenAt, pin 100% hay tín hiệu Pixhawk.
        // Chỉ lưu thông tin định danh phần cứng; trạng thái trực tuyến sẽ do telemetry thực tế quyết định.
        DroneDevice saved = droneDeviceRepository.save(device);

        String deviceDesc = formatDroneDeviceIdentifier(saved);
        appendDroneLog(drone.getId(), "Gán bộ điều khiển Raspberry Pi: " + deviceDesc, actorUserId);
        recordDroneIotLogSilently(
                drone.getId(),
                drone.getCode(),
                "PI_CONTROLLER",
                "HARDWARE_ATTACH",
                "SUCCESS",
                actorUserId != null ? "USER#" + actorUserId : "SYSTEM",
                "Gán bộ điều khiển Raspberry Pi: " + deviceDesc
        );

        return toDroneDeviceResponse(saved);
    }

    private String formatDroneDeviceIdentifier(DroneDevice device) {
        if (device == null) return "—";
        StringBuilder sb = new StringBuilder();
        if (StringUtils.hasText(device.getMacAddress())) {
            sb.append("MAC ").append(device.getMacAddress());
        }
        if (StringUtils.hasText(device.getIpAddress())) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append("IP ").append(device.getIpAddress());
        }
        if (sb.length() == 0) {
            sb.append("Thiết bị #").append(device.getId());
        }
        return sb.toString();
    }

    private void recordDroneIotLogSilently(
            Long droneId,
            String droneCode,
            String component,
            String eventType,
            String result,
            String actorId,
            String message) {
        try {
            DroneIotLog log = new DroneIotLog();
            log.setDroneId(droneId);
            log.setDroneCode(droneCode);
            log.setComponent(component);
            log.setEventType(eventType);
            log.setResult(result);
            log.setActorType(actorId != null && actorId.startsWith("USER#") ? "ADMIN" : "SYSTEM");
            log.setActorId(actorId);
            log.setMessage(message);
            log.setCreatedAt(LocalDateTime.now());
            droneIotLogRepository.save(log);
        } catch (Exception ignored) {
            // Non-critical telemetry logging failure should not abort device assignment
        }
    }

    private DroneDeviceResponse toDroneDeviceResponse(DroneDevice device) {
        if (device == null) return null;
        return new DroneDeviceResponse(
                device.getId(),
                device.getMacAddress(),
                device.getDroneId(),
                device.getDroneCode(),
                device.getIpAddress(),
                device.getFirmwareVersion(),
                device.getMavlinkStatus(),
                device.getFlightMode(),
                device.getArmed(),
                device.getLandedState(),
                device.getGpsFixType(),
                device.getGpsSatellites(),
                device.getBatteryPercent(),
                device.getVoltageV(),
                device.getCurrentA(),
                device.getCameraStatus(),
                device.getCameraStreamUrl(),
                device.getLastSeenAt(),
                DroneDeviceResponse.isOnline(device.getLastSeenAt()),
                device.getCreatedAt(),
                device.getUpdatedAt(),
                device.getLastLatitude(),
                device.getLastLongitude(),
                device.getPositionUpdatedAt(),
                device.getGroundSpeedMs(),
                device.getBatteryPercentSource()
        );
    }

    /// Toạ độ drone dùng được: trong phạm vi Trái Đất và không phải (0, 0) — điểm autopilot gửi khi chưa định vị.
    static boolean validCoordinates(Double lat, Double lng) {
        return lat != null && lng != null
                && lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180
                && !(lat == 0 && lng == 0);
    }

    private void requireDroneWithoutActiveMission(DroneUnit unit, String action) {
        if (DroneStatus.onMission(unit.getStatus())) {
            throw new BusinessException(
                    "DRONE_ACTIVE_MISSION",
                    "Cannot " + action + " a drone while it has an active mission");
        }
    }

    @Transactional(readOnly = true)
    public List<DroneIotLogResponse> getDroneIotLogs(Long droneId, String component, String eventType, String result, String search) {
        String comp = (component != null && !component.isBlank() && !"ALL".equalsIgnoreCase(component)) ? component.trim() : null;
        String evt = (eventType != null && !eventType.isBlank() && !"ALL".equalsIgnoreCase(eventType)) ? eventType.trim() : null;
        String res = (result != null && !result.isBlank() && !"ALL".equalsIgnoreCase(result)) ? result.trim() : null;
        String q = (search != null && !search.isBlank()) ? search.trim() : null;

        List<DroneIotLog> logs;
        if (comp == null && evt == null && res == null && q == null) {
            logs = droneIotLogRepository.findByDroneIdOrderByCreatedAtDesc(droneId);
        } else {
            logs = droneIotLogRepository.searchLogs(droneId, comp, evt, res, q);
        }

        return logs.stream()
                .map(this::toDroneIotLogResponse)
                .toList();
    }

    @Transactional
    public DroneIotLogResponse createDroneIotLog(CreateDroneIotLogRequest request) {
        DroneUnit drone = findDroneUnit(request.droneId());
        DroneIotLog log = new DroneIotLog();
        log.setDroneId(drone.getId());
        log.setDroneCode(drone.getCode());
        log.setComponent(request.component());
        log.setEventType(request.eventType());
        log.setResult(request.result());
        log.setActorType(request.actorType() != null ? request.actorType() : "SYSTEM");
        log.setActorId(request.actorId());
        log.setOrderId(request.orderId());







        log.setMessage(request.message());

        log.setCreatedAt(LocalDateTime.now());
        return toDroneIotLogResponse(droneIotLogRepository.save(log));
    }

    private DroneIotLogResponse toDroneIotLogResponse(DroneIotLog log) {
        return new DroneIotLogResponse(
                log.getId(),
                log.getDroneId(),
                log.getDroneCode(),
                log.getComponent(),
                log.getEventType(),
                log.getResult(),
                log.getActorType(),
                log.getActorId(),
                log.getOrderId(),







                log.getMessage(),

                log.getCreatedAt()
        );
    }

    public List<DroneMaintenanceLogResponse> droneLogs(Long droneUnitId) {
        // Mỗi KTV tra tên một lần; trước đây không trả tên nên app hiện "KTV #800023" (test 2026-11-02).
        Map<Long, Optional<UserSummary>> users = new HashMap<>();
        return droneMaintenanceLogRepository.findByDroneUnitIdOrderByCreatedAtAsc(droneUnitId).stream()
                .map(log -> toDroneLog(log, users))
                .toList();
    }

    @Transactional
    public DroneMaintenanceLogResponse addDroneLog(Long droneUnitId, String note, Long actorUserId) {
        DroneUnit unit = findDroneUnit(droneUnitId);
        requireDroneOwnership(unit, actorUserId);
        String normalized = normalizeText(note);
        if (!StringUtils.hasText(normalized)) {
            throw new BusinessException("DRONE_LOG_NOTE_REQUIRED", "Drone maintenance note is required");
        }
        DroneMaintenanceLog saved = appendDroneLog(droneUnitId, normalized, actorUserId);
        audit(
                ActionLog.Entry.of("DRONE_LOG_ADDED", "DRONE", unit.getId(), unit.getCode())
                        .locker(unit.getLockerId())
                        .note(normalized),
                actorUserId,
                null);
        return toDroneLog(saved);
    }

    @Transactional
    public DroneMaintenanceLogResponse addDroneLogAsAdmin(Long droneUnitId, String note, Long actorUserId) {
        DroneUnit unit = findDroneUnit(droneUnitId);
        String normalized = normalizeText(note);
        if (!StringUtils.hasText(normalized)) {
            throw new BusinessException("DRONE_LOG_NOTE_REQUIRED", "Drone maintenance note is required");
        }
        DroneMaintenanceLog saved = appendDroneLog(droneUnitId, normalized, actorUserId);
        audit(
                ActionLog.Entry.of("DRONE_LOG_ADDED", "DRONE", unit.getId(), unit.getCode())
                        .locker(unit.getLockerId())
                        .note(normalized),
                actorUserId,
                null);
        return toDroneLog(saved);
    }

    private DroneMaintenanceLog appendDroneLog(Long droneUnitId, String note, Long actorUserId) {
        DroneMaintenanceLog log = new DroneMaintenanceLog();
        log.setDroneUnitId(droneUnitId);
        log.setActorUserId(actorUserId);
        log.setNote(normalizeText(note));
        return droneMaintenanceLogRepository.save(log);
    }

    private void requireDroneOwnership(DroneUnit unit, Long actorUserId) {
        if (actorUserId == null
                || unit.getAssignedTechnicianId() == null
                || !actorUserId.equals(unit.getAssignedTechnicianId())) {
            throw new BusinessException("DRONE_OWNERSHIP_REQUIRED", "You must be the assigned technician for this drone");
        }
    }

    private String normalizeText(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        return value.trim();
    }

    public DroneUnit findDroneUnit(Long id) {
        return droneUnitRepository.findById(id)
                .filter(unit -> Boolean.TRUE.equals(unit.getActive()))
                .orElseThrow(() -> new NotFoundException("DroneUnit", id));
    }

    private DroneUnitResponse toDroneUnit(DroneUnit unit) {
        LockerUnit locker = lockerRepository.findById(unit.getLockerId()).orElse(null);
        UserSummary technician = lookupUserQuietly(unit.getAssignedTechnicianId());
        return new DroneUnitResponse(
                unit.getId(),
                unit.getLockerId(),
                locker == null ? null : locker.getCode(),
                locker == null ? null : locker.getName(),
                unit.getCode(),
                unit.getStatus(),
                unit.getBatteryPercent(),
                unit.getFaultReason(),
                unit.getAssignedTechnicianId(),
                technician == null ? null : technician.fullName(),
                unit.getLastChargedAt(),
                unit.getActive(),
                unit.getCreatedAt(),
                unit.getUpdatedAt());
    }

    private DroneMaintenanceLogResponse toDroneLog(DroneMaintenanceLog log) {
        return toDroneLog(log, new HashMap<>());
    }

    private DroneMaintenanceLogResponse toDroneLog(DroneMaintenanceLog log, Map<Long, Optional<UserSummary>> users) {
        UserSummary actor = cachedUser(log.getActorUserId(), users);
        return new DroneMaintenanceLogResponse(
                log.getId(), log.getDroneUnitId(), log.getActorUserId(), log.getNote(), log.getCreatedAt(),
                actor == null ? null : actor.fullName());
    }

    private LockerStatsResponse toStats(LockerUnit locker) {
        List<LockerBox> boxes = boxRepository.findByLockerId(locker.getId());
        int total = boxes.size();
        int available = (int) boxes.stream().filter(b -> "AVAILABLE".equals(b.getStatus())).count();
        int reserved = (int) boxes.stream().filter(b -> "RESERVED".equals(b.getStatus())).count();
        int occupied = (int) boxes.stream().filter(b -> "OCCUPIED".equals(b.getStatus())).count();
        int fault = (int) boxes.stream().filter(b -> "FAULT".equals(b.getStatus())).count();
        double utilization = total == 0 ? 0.0 : Math.round((reserved + occupied) * 1000.0 / total) / 10.0;
        long openReports = reportRepository.countByLockerIdAndStatusIn(locker.getId(), OPEN_REPORT_STATUSES);
        return new LockerStatsResponse(
                locker.getId(), locker.getCode(), locker.getName(), locker.getStatus(), locker.getLandingPad(),
                total, available, reserved, occupied, fault, utilization, openReports);
    }

    @Transactional(readOnly = true)
    public CellResponse getCell(Long boxId) {
        return toCell(findBox(boxId));
    }

    private LockerBox findBox(Long id) {
        return boxRepository.findById(id).orElseThrow(() -> new NotFoundException("Box", id));
    }

    /// Như {@link #findBox} nhưng khoá dòng (SELECT … FOR UPDATE) tới hết giao dịch — dùng cho
    /// reserve/occupy/release để hai luồng không cùng đọc một trạng thái cũ rồi ghi đè nhau.
    private LockerBox lockBox(Long id) {
        return boxRepository.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("Box", id));
    }

    /// Kèm KTV phụ trách của tủ (kể cả khi đang ngoài ca) để app khách và admin hiển thị badge.
    private LockerResponse toResponse(LockerUnit locker) {
        return toResponse(locker, new HashMap<>(), gatewayOnline(locker.getId()));
    }

    /// Admin/KTV: kèm KTV phụ trách; `technicianNames` là cache tên trong một lần trả danh sách.
    private LockerResponse toStaffResponse(LockerUnit locker, Map<Long, String> technicianNames) {
        return toResponse(locker, technicianNames, gatewayOnline(locker.getId()));
    }

    /// Cờ `online` của một tủ — cùng nguồn với `layout()`: bộ điều khiển gắn với tủ còn tín hiệu.
    /// `null` khi tủ chưa gắn bộ điều khiển hoặc không tra được iot-service (chưa biết, không phải mất kết nối).
    private Boolean gatewayOnline(Long lockerId) {
        try {
            var response = iotClient.getGatewayByLockerId(lockerId);
            return response == null || response.data() == null ? null : response.data().online();
        } catch (Exception ex) {
            log.debug("Could not fetch gateway online status for locker {}: {}", lockerId, ex.getMessage());
            return null;
        }
    }

    /// Cờ `online` cho cả danh sách tủ bằng MỘT lần gọi iot-service (không gọi từng tủ).
    private Map<Long, Boolean> gatewayOnlineByLocker() {
        try {
            var response = iotClient.listGateways();
            List<IotClient.GatewayDeviceResponse> gateways =
                    response == null || response.data() == null ? List.of() : response.data();
            Map<Long, Boolean> online = new HashMap<>();
            for (IotClient.GatewayDeviceResponse gateway : gateways) {
                if (gateway != null && gateway.lockerId() != null) {
                    online.merge(gateway.lockerId(), gateway.online(), Boolean::logicalOr);
                }
            }
            return online;
        } catch (Exception ex) {
            log.debug("Could not fetch gateway list for locker online flags: {}", ex.getMessage());
            return Map.of();
        }
    }

    private List<LockerResponse> toResponses(List<LockerUnit> lockers, Map<Long, String> technicianNames) {
        if (lockers.isEmpty()) {
            return List.of();
        }
        Map<Long, Boolean> online = gatewayOnlineByLocker();
        return lockers.stream()
                // Tủ không có trong danh sách bộ điều khiển ⇒ null (chưa gắn), không phải mất kết nối.
                .map(locker -> toResponse(locker, technicianNames, online.get(locker.getId())))
                .toList();
    }

    private LockerResponse toResponse(LockerUnit locker, Map<Long, String> technicianNames, Boolean online) {
        int totalBoxes = (int) boxRepository.countByLockerId(locker.getId());
        // Tủ đang bảo trì / chưa có KTV phụ trách không nhận đơn ⇒ app không được thấy còn ô trống.
        int availableBoxes = acceptsNewOrders(locker)
                ? (int) boxRepository.countByLockerIdAndStatusAndActiveTrue(locker.getId(), "AVAILABLE")
                : 0;
        Long technicianId = technicianNames == null ? null : locker.getAssignedTechnicianId();
        String technicianName =
                technicianId == null ? null : technicianNames.computeIfAbsent(technicianId, this::resolveUserName);
        return new LockerResponse(
                locker.getId(), locker.getStoreId(), locker.getCode(), locker.getName(), locker.getStatus(),
                locker.getAddress(), locker.getLatitude(), locker.getLongitude(),
                locker.getLandingPad(), locker.getLandingMarkerId(), locker.getLandingPadStatus(),
                totalBoxes, availableBoxes,
                technicianId, technicianName, online,
                acceptsNewOrders(locker), orderPauseReason(locker));
    }

    private LockerBoxSummary toSummary(LockerBox box) {
        return toSummary(box, null);
    }

    private LockerBoxSummary toSummary(LockerBox box, Map<Long, String> heldStates) {
        return new LockerBoxSummary(
                box.getLockerId(), box.getId(), null, box.getBoxNumber(), displayStatus(box, heldStates));
    }

    private CellResponse toCell(LockerBox box) {
        return toCell(box, null, null);
    }

    private CellResponse toCell(LockerBox box, IotClient.BoxHardwareStatus hw) {
        return toCell(box, hw, null);
    }

    private CellResponse toCell(LockerBox box, IotClient.BoxHardwareStatus hw, Map<Long, String> heldStates) {
        Boolean doorOpen = hw != null && "OPEN".equalsIgnoreCase(hw.hwState());
        String hwState = hw != null ? hw.hwState() : null;
        return new CellResponse(
                box.getId(),
                box.getBoxNumber(),
                box.getSize(),
                box.getCellType(),
                box.getRowIndex(),
                box.getColIndex(),
                displayStatus(box, heldStates),
                box.getFaultReason(),
                doorOpen,
                hwState,
                box.getLockerId(),
                box.getArucoDictionary(),
                box.getArucoMarkerId(),
                box.getArucoMarkerSizeCm(),
                box.getArucoAssignedAt(),
                box.getArucoAssignedBy(),
                box.getActive(),
                isFaultHold(box.getStatus()) ? box.getPreFaultStatus() : null);
    }

    /// Ô tắt cờ hoạt động thì reserveBox luôn từ chối ⇒ không báo "AVAILABLE" cho app/kiosk/admin nữa mà báo
    /// "OUT_OF_SERVICE" (ngưng dùng): khách không thấy ô "trống" rồi bấm vào lại bị báo "ô vừa được đặt",
    /// KTV/admin thấy ô cần "Đưa vào hoạt động lại" (F3-G15).
    static String displayStatus(LockerBox box) {
        if (!Boolean.TRUE.equals(box.getActive()) && "AVAILABLE".equalsIgnoreCase(box.getStatus())) {
            return "OUT_OF_SERVICE";
        }
        return box.getStatus();
    }

    static String displayStatus(LockerBox box, Map<Long, String> heldStates) {
        String base = displayStatus(box);
        if ("AVAILABLE".equalsIgnoreCase(base) && heldStates != null) {
            String held = heldStates.get(box.getId());
            if (held != null && ORDER_HELD_BOX_STATUSES.contains(held)) {
                return held;
            }
        }
        return base;
    }

    private static boolean isOccupiedOrderStatus(String orderStatus) {
        return "STORING".equalsIgnoreCase(orderStatus)
                || "RETURNED".equalsIgnoreCase(orderStatus)
                || "EXPIRED".equalsIgnoreCase(orderStatus);
    }

    private ActiveBoxOrderDto lookupActiveOrderBestEffort(Long boxId) {
        if (boxId == null || orderClient == null) {
            return null;
        }
        try {
            var res = orderClient.getActiveOrderByBox(boxId);
            return res != null ? res.data() : null;
        } catch (Exception ex) {
            log.debug("Could not verify active order for box {}: {}", boxId, ex.getMessage());
            return null;
        }
    }

    private Map<Long, String> heldBoxStatesForLocker(Long lockerId) {
        if (lockerId == null || orderClient == null) {
            return Map.of();
        }
        try {
            var res = orderClient.getHeldBoxStatesByLocker(lockerId);
            return res != null && res.data() != null ? res.data() : Map.of();
        } catch (Exception ex) {
            log.debug("Could not fetch held box states for locker {}: {}", lockerId, ex.getMessage());
            return Map.of();
        }
    }

    private void publishBoxFault(LockerBox box, String reason) {
        try {
            rabbitTemplate.convertAndSend(
                    DomainEventNames.EXCHANGE,
                    DomainEventNames.LOCKER_BOX_FAULT,
                    DomainEvent.of(
                            DomainEventNames.LOCKER_BOX_FAULT,
                            "locker-service",
                            Map.of(
                                    "lockerId", box.getLockerId(),
                                    "boxId", box.getId(),
                                    "boxNumber", box.getBoxNumber(),
                                    "reason", reason == null ? "" : reason)));
        } catch (AmqpException ex) {
            log.warn("Could not publish locker.box.fault for box {}: {}", box.getId(), ex.getMessage());
        }
    }

    private LockerReportResponse toReport(LockerReport report) {
        return toReport(
                report,
                attachmentService.byReportIds(List.of(report.getId())).getOrDefault(report.getId(), List.of()),
                new HashMap<>());
    }

    /// Danh sách phiếu: nạp ảnh của mọi phiếu bằng một truy vấn thay vì từng phiếu; tên người báo/KTV
    /// tra mỗi người một lần cho cả danh sách.
    private List<LockerReportResponse> toReports(List<LockerReport> reports) {
        Map<Long, List<ReportAttachmentResponse>> attachments =
                attachmentService.byReportIds(reports.stream().map(LockerReport::getId).toList());
        Map<Long, Optional<UserSummary>> users = new HashMap<>();
        return reports.stream()
                .map(report -> toReport(report, attachments.getOrDefault(report.getId(), List.of()), users))
                .toList();
    }

    private LockerReportResponse toReport(
            LockerReport report, List<ReportAttachmentResponse> attachments, Map<Long, Optional<UserSummary>> users) {
        LockerUnit locker = lockerRepository.findById(report.getLockerId()).orElse(null);
        LockerBox box = report.getBoxId() == null ? null : boxRepository.findById(report.getBoxId()).orElse(null);
        int slaHours = rules.slaHours();
        LocalDateTime slaDueAt = report.getSlaDueAt();
        if (slaDueAt == null && report.getCreatedAt() != null) {
            slaDueAt = report.getCreatedAt().plusHours(slaHours);
        }
        boolean overdue =
                slaDueAt != null
                        && !isClosedReport(report.getStatus())
                        && LocalDateTime.now().isAfter(slaDueAt);
        UserSummary reporter = cachedUser(report.getUserId(), users);
        UserSummary assignee = cachedUser(report.getAssignedToUserId(), users);

        return new LockerReportResponse(
                report.getId(),
                report.getLockerId(),
                report.getBoxId(),
                report.getUserId(),
                report.getTitle(),
                report.getDescription(),
                report.getStatus(),
                report.getAssignedToUserId(),
                report.getAssignedAt(),
                report.getResolvedByUserId(),
                report.getResolvedAt(),
                report.getCreatedAt(),
                locker == null ? null : locker.getCode(),
                locker == null ? null : locker.getName(),
                locker == null ? null : locker.getAddress(),
                locker == null ? null : locker.getLatitude(),
                locker == null ? null : locker.getLongitude(),
                box == null ? null : box.getBoxNumber(),
                box == null ? null : box.getCellType(),
                slaHours,
                slaDueAt,
                overdue,
                report.getSlaExtendedHours() != null ? report.getSlaExtendedHours() : 0,
                report.getSlaExtensionReason(),
                reporter == null ? null : reporter.fullName(),
                reporter == null ? null : reporter.phoneNumber(),
                attachments,
                report.getCategory(),
                Boolean.TRUE.equals(report.getBlocksLocker()),
                report.getRoutedToUserId(),
                report.getScheduleId(),
                report.getOrderId(),
                report.getOrderCode(),
                report.getDroneUnitId(),
                report.getDroneUnitId() == null
                        ? null
                        : droneUnitRepository.findById(report.getDroneUnitId()).map(DroneUnit::getCode).orElse(null),
                report.getExternalIncidentId(),
                report.getIncidentCode(),
                report.getTicketType(),
                assignee == null ? null : assignee.fullName(),
                report.getSlaExtensionCount() != null ? report.getSlaExtensionCount() : 0,
                rules.slaMaxExtensions(),
                report.getRetrievedAt() == null ? report.getRetrievalCode() : null,
                report.getRetrievedAt() == null ? report.getRetrievalCodeExpiresAt() : null,
                report.getRetrievedAt(),
                report.getTransferRequestedAt(),
                report.getTransferRequestedBy(),
                report.getTransferReason());
    }

    // ---- Định tuyến phiếu cho KTV tủ ----

    /// Có `assigneeId` (KTV tủ tự báo, KTV vừa kiểm tra) ⇒ giao luôn. Còn lại phiếu giữ OPEN và
    /// luôn định tuyến riêng cho KTV phụ trách tủ (kể cả khi KTV đó chưa vào ca; null = tủ chưa gán KTV,
    /// mở cho mọi KTV tủ); KTV vẫn phải bật Vào ca và bấm nhận để chế tài SLA áp vào.
    private void applyRouting(LockerReport report, LockerUnit locker, Long assigneeId) {
        if (assigneeId != null) {
            report.setAssignedToUserId(assigneeId);
            report.setAssignedAt(LocalDateTime.now());
            report.setStatus("IN_PROGRESS");
            return;
        }
        report.setRoutedToUserId(locker == null ? null : locker.getAssignedTechnicianId());
    }

    /// Báo phiếu mới cho KTV phụ trách tủ, hoặc mọi KTV tủ khi tủ chưa có người phụ trách.
    /// Phiếu đã có người nhận (KTV tự báo) thì không báo.
    private void notifyRouted(LockerReport report, LockerUnit locker) {
        notifyRouted(report, locker, null);
    }

    /// `excludeUserId`: người vừa trả phiếu về hàng chờ — không báo lại cho chính họ.
    /// Luôn gửi thông báo (in-app + push điện thoại) kể cả khi KTV ngoài ca (`onDuty=false`) để
    /// KTV biết có sự cố mới, mở app vào ca và nhận việc.
    private void notifyRouted(LockerReport report, LockerUnit locker, Long excludeUserId) {
        if (report.getAssignedToUserId() != null) {
            return;
        }
        String message = "Phiếu RPT-" + report.getId() + " — " + report.getTitle() + " tại tủ "
                + (locker == null ? "#" + report.getLockerId() : locker.getName()) + " đang chờ KTV nhận.";
        List<Long> recipients = report.getRoutedToUserId() != null
                ? List.of(report.getRoutedToUserId())
                : lockerTechnicianIds();
        for (Long technicianId : recipients) {
            if (Objects.equals(technicianId, excludeUserId)) {
                continue;
            }
            publishStaffNotification(
                    DomainEventNames.LOCKER_REPORT_ROUTED, technicianId, report.getId(), "LOCKER_REPORT", message);
        }
    }

    /// Phiếu drone mới (hoặc vừa trả về hàng chờ) đang chờ nhận: báo KTV drone được định tuyến, hoặc mọi
    /// KTV drone khi phiếu chưa định tuyến. Không báo người vừa tạo/trả phiếu (`excludeUserId`).
    /// Nếu có KTV drone đang trực thì ưu tiên báo cho người đang trực; nếu toàn bộ ngoài ca thì vẫn
    /// gửi push điện thoại để KTV vào ca nhận việc.
    private void notifyDroneRouted(LockerReport report, Long excludeUserId) {
        if (report.getAssignedToUserId() != null) {
            return;
        }
        String message = "Phiếu RPT-" + report.getId() + " — " + report.getTitle() + " (drone "
                + droneLabel(report.getDroneUnitId()) + ") đang chờ KTV drone nhận.";
        List<Long> recipients = report.getRoutedToUserId() != null
                ? List.of(report.getRoutedToUserId())
                : technicianIds(DRONE_TECHNICIAN);
        boolean anyOnDuty = recipients.stream()
                .anyMatch(id -> !Objects.equals(id, excludeUserId) && onDuty(id));
        for (Long technicianId : recipients) {
            if (Objects.equals(technicianId, excludeUserId) || (anyOnDuty && !onDuty(technicianId))) {
                continue;
            }
            publishStaffNotification(DRONE_REPORT_ROUTED, technicianId, report.getId(), DRONE_REPORT_REFERENCE, message);
        }
    }

    private String droneLabel(Long droneUnitId) {
        if (droneUnitId == null) {
            return "?";
        }
        return droneUnitRepository.findById(droneUnitId).map(DroneUnit::getCode).orElse("#" + droneUnitId);
    }

    private List<Long> lockerTechnicianIds() {
        return technicianIds(LOCKER_TECHNICIAN);
    }

    private List<Long> technicianIds(String role) {
        try {
            List<UserSummary> users = userClient.listByRole(role).data();
            return users == null ? List.of() : users.stream().map(UserSummary::id).filter(Objects::nonNull).toList();
        } catch (Exception ex) {
            log.warn("Could not list {} users to notify: {}", role, ex.getMessage());
            return List.of();
        }
    }

    /// Vai trò người thao tác: `X-User-Roles` từ gateway; gọi nội bộ không có header thì tra user-service.
    private List<String> actorRoles(Long userId, String rolesHeader) {
        if (rolesHeader != null) {
            return UserRoles.parse(rolesHeader);
        }
        UserSummary user = lookupUserQuietly(userId);
        if (user == null || user.roles() == null) {
            return List.of();
        }
        return user.roles().stream().map(LockerService::normalizeRole).toList();
    }

    private static String normalizeRole(String role) {
        String upper = role == null ? "" : role.trim().toUpperCase(Locale.ROOT);
        return upper.startsWith("ROLE_") ? upper.substring(5) : upper;
    }

    /// Chỉ giao việc cho tài khoản ACTIVE có đúng vai trò KTV (hoặc ADMIN tự nhận việc).
    private void requireTechnician(Long userId, String role) {
        if (userId == null) {
            throw new BusinessException("TECHNICIAN_REQUIRED", "technicianId is required");
        }
        UserSummary user;
        try {
            user = userClient.getUser(userId).data();
        } catch (FeignException.NotFound ex) {
            throw new NotFoundException("User", userId);
        } catch (Exception ex) {
            throw new BusinessException(
                    "USER_SERVICE_UNAVAILABLE", "Chưa kiểm tra được tài khoản KTV, vui lòng thử lại",
                    HttpStatus.SERVICE_UNAVAILABLE);
        }
        List<String> roles = user == null || user.roles() == null
                ? List.of()
                : user.roles().stream().map(LockerService::normalizeRole).toList();
        if (!roles.contains(role) && !roles.contains("ADMIN")) {
            throw new BusinessException(
                    "TECHNICIAN_ROLE_REQUIRED", "Tài khoản #" + userId + " không có vai trò " + role);
        }
        if (user.status() != null && !"ACTIVE".equalsIgnoreCase(user.status())) {
            throw new BusinessException("TECHNICIAN_INACTIVE", "Tài khoản #" + userId + " đang không hoạt động");
        }
    }

    private String lockerLabel(Long lockerId) {
        return lockerRepository.findById(lockerId).map(LockerUnit::getName).orElse("#" + lockerId);
    }

    /// Thông báo in-app + push cho KTV/Admin (notification-service tạo theo `userId` trong payload, `type` = eventType).
    private void publishStaffNotification(
            String eventType, Long userId, Long referenceId, String referenceType, String message) {
        publishStaffNotification(eventType, userId, referenceId, referenceType, null, message);
    }

    private void publishStaffNotification(
            String eventType, Long userId, Long referenceId, String referenceType, String title, String message) {
        if (userId == null) {
            return;
        }
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("userId", userId);
            payload.put("referenceId", referenceId);
            payload.put("referenceType", referenceType);
            payload.put("message", message);
            if (StringUtils.hasText(title)) {
                payload.put("title", title);
            }
            rabbitTemplate.convertAndSend(
                    DomainEventNames.EXCHANGE,
                    DRONE_EVENT_ROUTING_KEYS.getOrDefault(eventType, eventType),
                    DomainEvent.of(eventType, "locker-service", payload));
        } catch (AmqpException ex) {
            log.warn("Could not publish {} to user {}: {}", eventType, userId, ex.getMessage());
        }
    }

    private void notifyAdminsScheduleAwaitingReview(
            MaintenanceSchedule schedule, String technicianName, boolean failed, Long createdReportId) {
        if (schedule == null || schedule.getId() == null) {
            return;
        }
        List<Long> adminIds = technicianIds("ADMIN");
        if (adminIds.isEmpty()) {
            return;
        }
        boolean isLocker = schedule.getLockerId() != null;
        String eventType = isLocker ? DomainEventNames.LOCKER_SCHEDULE_DUE : DRONE_SCHEDULE_DUE;
        String target = isLocker ? "tủ " + lockerLabel(schedule.getLockerId()) : "drone " + droneLabel(schedule.getDroneUnitId());
        String who = StringUtils.hasText(technicianName) ? "KTV " + technicianName : "Kỹ thuật viên";
        String verdict = failed
                ? (createdReportId != null ? "Không đạt · đã mở phiếu RPT-" + createdReportId : "Không đạt")
                : "Đạt";
        String title = "KTV đã kiểm tra · Cần QTV ghi nhận";
        String msg = who + " đã hoàn thành kiểm tra định kỳ \"" + schedule.getTitle() + "\" tại " + target
                + " (Kết quả KTV: " + verdict + "). Vui lòng kiểm tra và ghi nhận kết quả.";
        for (Long adminId : adminIds) {
            publishStaffNotification(eventType, adminId, schedule.getId(), "MAINTENANCE_SCHEDULE", title, msg);
        }
    }

    private void notifyAdminsScheduleAwaitingReviewAfterReport(
            MaintenanceSchedule schedule, String technicianName, Long reportId, String resolutionNote) {
        if (schedule == null || schedule.getId() == null) {
            return;
        }
        List<Long> adminIds = technicianIds("ADMIN");
        if (adminIds.isEmpty()) {
            return;
        }
        boolean isLocker = schedule.getLockerId() != null;
        String eventType = isLocker ? DomainEventNames.LOCKER_SCHEDULE_DUE : DRONE_SCHEDULE_DUE;
        String target = isLocker ? "tủ " + lockerLabel(schedule.getLockerId()) : "drone " + droneLabel(schedule.getDroneUnitId());
        String who = StringUtils.hasText(technicianName) ? "KTV " + technicianName : "Kỹ thuật viên";
        String reasonPart = StringUtils.hasText(resolutionNote) ? " (Lý do: " + resolutionNote.trim() + ")" : "";
        String title = "KTV đã xử lý phiếu sự cố · Cần QTV ghi nhận";
        String msg = who + " đã hoàn tất xử lý phiếu sự cố RPT-" + reportId
                + " cho lịch kiểm tra định kỳ \"" + schedule.getTitle() + "\" tại " + target
                + reasonPart + ". Kết quả chung đã chuyển về Đạt — vui lòng kiểm tra và ghi nhận kết quả cuối cùng.";
        for (Long adminId : adminIds) {
            publishStaffNotification(eventType, adminId, schedule.getId(), "MAINTENANCE_SCHEDULE", title, msg);
        }
    }

    private void notifyTechnicianScheduleReviewed(
            MaintenanceSchedule schedule,
            MaintenanceInspectionLog log,
            String adminName,
            boolean failed,
            Long reportId,
            String adminNote,
            Long actorAdminId) {
        if (schedule == null || schedule.getId() == null) {
            return;
        }
        Long recipientId = log != null && log.getTechnicianId() != null
                ? log.getTechnicianId()
                : schedule.getAssignedTechnicianId();
        if (recipientId == null || Objects.equals(recipientId, actorAdminId)) {
            return;
        }
        boolean isLocker = schedule.getLockerId() != null;
        String eventType = isLocker ? DomainEventNames.LOCKER_SCHEDULE_DUE : DRONE_SCHEDULE_DUE;
        String target = isLocker ? "tủ " + lockerLabel(schedule.getLockerId()) : "drone " + droneLabel(schedule.getDroneUnitId());
        String reviewer = StringUtils.hasText(adminName) ? "Quản trị viên " + adminName : "Quản trị viên";
        String verdict = failed
                ? (reportId != null ? "Không đạt (mở phiếu RPT-" + reportId + ")" : "Không đạt")
                : "Đạt";
        String notePart = StringUtils.hasText(adminNote) ? " · Ghi chú: " + adminNote.trim() : "";
        String title = "QTV đã ghi nhận kết quả kiểm tra";
        String msg = reviewer + " đã ghi nhận kết quả kiểm tra định kỳ \"" + schedule.getTitle() + "\" tại "
                + target + ": " + verdict + notePart + ".";
        publishStaffNotification(eventType, recipientId, schedule.getId(), "MAINTENANCE_SCHEDULE", title, msg);
    }

    private void notifyScheduleAssignment(MaintenanceSchedule schedule) {
        if (schedule == null || schedule.getAssignedTechnicianId() == null) {
            return;
        }
        boolean isLocker = schedule.getLockerId() != null;
        String eventType = isLocker ? DomainEventNames.LOCKER_REPORT_ASSIGNED : DRONE_REPORT_ASSIGNED;
        String target = isLocker ? "tủ " + lockerLabel(schedule.getLockerId()) : "drone " + droneLabel(schedule.getDroneUnitId());
        String msg = "Bạn được phân công lịch kiểm tra định kỳ \"" + schedule.getTitle() + "\" tại " + target + ".";
        publishStaffNotification(eventType, schedule.getAssignedTechnicianId(), schedule.getId(), "MAINTENANCE_SCHEDULE", msg);
    }

    // Best-effort: maintenance still needs to see status/SLA even if user-service
    // is briefly unreachable, so a contact lookup failure must never break the list.
    private UserSummary lookupUserQuietly(Long userId) {
        if (userId == null || userId == 0L) {
            return null;
        }
        try {
            return userClient.getUser(userId).data();
        } catch (Exception ex) {
            log.debug("Could not resolve reporter contact for user {}: {}", userId, ex.getMessage());
            return null;
        }
    }

    /// Maintenance/admin emergency override — opens a box without the
    /// customer's PIN/QR. Delegates the physical unlock + audit log to
    /// iot-service (which owns the MQTT/access-log infrastructure).
    ///
    /// Chỉ báo `accepted:true` khi iot-service xác nhận tủ đã mở (iot-service tự gọi /open ⇒ phát
    /// sự kiện ô mở). Gọi iot lỗi/không phản hồi ⇒ `accepted:false` + `status` FAILED: không được
    /// báo admin/KTV là ô đã mở khi chưa chắc.
    public Map<String, Object> forceOpen(Long boxId, Long actorUserId) {
        return forceOpen(boxId, actorUserId, null, false);
    }

    /// Bản có body (app KTV): `reason`/`note` đi xuống iot-service để ghi vào `box_access_logs.message`;
    /// có `reportId` thì thêm một dòng nhật ký xử lý (kèm ảnh) vào phiếu. Phiếu và ảnh được kiểm/lưu
    /// TRƯỚC khi gửi lệnh (sai thì ô không bị mở), kết quả mở ghi bổ sung vào dòng nhật ký sau khi tủ
    /// trả lời. Không có body ⇒ y như trước (web admin).
    public Map<String, Object> forceOpen(Long boxId, Long actorUserId, ForceOpenRequest request, boolean admin) {
        LockerBox box = findBox(boxId);
        String reason = request == null ? null : normalizeText(request.reason());
        String note = request == null ? null : normalizeText(request.note());
        boolean relocateTarget = request != null && Boolean.TRUE.equals(request.relocateTarget());
        RepairLog reportLog = request == null
                ? null
                : openForceOpenLog(box, request, reason, note, actorUserId, admin, relocateTarget);
        Map<String, Object> result = sendForceOpen(box, actorUserId, reason, note);
        if (reportLog != null) {
            completeForceOpenLog(reportLog, box, result, reason, note, relocateTarget);
            result.put("reportId", reportLog.getReportId());
            result.put("repairLogId", reportLog.getId());
        }
        String outcomeStatus = String.valueOf(result.getOrDefault("status", Boolean.TRUE.equals(result.get("accepted")) ? "OPENED" : "FAILED"));
        StringBuilder forceNote = new StringBuilder();
        if (relocateTarget) {
            forceNote.append("Mở ô mới điều chuyển");
        }
        if (reason != null) {
            if (!forceNote.isEmpty()) forceNote.append(" · ");
            forceNote.append("Lý do: ").append(reason);
        }
        if (note != null) {
            if (!forceNote.isEmpty()) forceNote.append(" · ");
            forceNote.append("Ghi chú: ").append(note);
        }
        if (reportLog != null) {
            if (!forceNote.isEmpty()) forceNote.append(" · ");
            forceNote.append("Phiếu RPT-").append(reportLog.getReportId());
        }
        if (!Boolean.TRUE.equals(result.get("accepted")) && result.get("message") != null) {
            if (!forceNote.isEmpty()) forceNote.append(" · ");
            forceNote.append(result.get("message"));
        }
        audit(ActionLog.Entry.of("BOX_FORCE_OPEN", "BOX", box.getId(), "#" + box.getBoxNumber())
                .locker(box.getLockerId())
                .change(box.getStatus(), outcomeStatus)
                .note(forceNote.toString()), actorUserId, admin ? "ADMIN" : null);
        return result;
    }

    public Map<String, Object> unlockBoxInternal(Long boxId, Long actorUserId, String reason, String note) {
        LockerBox box = lockBox(boxId);
        return sendForceOpen(box, actorUserId, reason, note);
    }

    private Map<String, Object> sendForceOpen(LockerBox box, Long actorUserId, String reason, String note) {
        Map<String, Object> result;
        try {
            var response = iotClient.forceUnlock(
                    new IotClient.ForceUnlockRequest(box.getLockerId(), box.getId(), actorUserId, reason, note));
            result = response == null ? null : response.data();
        } catch (Exception ex) {
            log.warn("IoT service force unlock failed for box {}: {}", box.getId(), ex.getMessage());
            return forceOpenFailed(box, "Không gửi được lệnh mở ô tới bộ điều khiển tủ — ô chưa mở, vui lòng thử lại");
        }
        if (result == null) {
            return forceOpenFailed(box, "Bộ điều khiển tủ không xác nhận lệnh mở — ô có thể chưa mở, vui lòng kiểm tra lại");
        }
        Map<String, Object> enriched = new java.util.LinkedHashMap<>(result);
        enriched.putIfAbsent("boxNumber", box.getBoxNumber());
        return enriched;
    }

    /// Kiểm phiếu (cùng tủ, chưa hoàn tất) + quyền gắn ảnh, rồi lưu dòng nhật ký "đang mở" kèm ảnh.
    /// Không có phiếu thì không có chỗ lưu ảnh ⇒ báo lỗi thay vì bỏ ảnh âm thầm.
    private RepairLog openForceOpenLog(
            LockerBox box,
            ForceOpenRequest request,
            String reason,
            String note,
            Long actorUserId,
            boolean admin,
            boolean relocateTarget) {
        boolean hasAttachments = request.attachments() != null && !request.attachments().isEmpty();
        if (request.reportId() == null) {
            if (hasAttachments || relocateTarget) {
                throw new BusinessException(
                        "FORCE_OPEN_REPORT_REQUIRED", "Ảnh mở khẩn cấp chỉ lưu được vào một phiếu sự cố — cần reportId");
            }
            return null;
        }
        LockerReport report = reportRepository.findById(request.reportId())
                .orElseThrow(() -> new NotFoundException("LockerReport", request.reportId()));
        assertNotResolved(report);
        assertInProgress(report, "Phiếu chưa được tiếp nhận xử lý — vui lòng nhận việc trước khi mở khẩn cấp theo phiếu");
        if (!Objects.equals(report.getLockerId(), box.getLockerId())) {
            throw new BusinessException(
                    "FORCE_OPEN_REPORT_MISMATCH", "Phiếu RPT-" + report.getId() + " không thuộc tủ của ô đang mở");
        }
        if (relocateTarget) {
            if (report.getBoxId() != null && report.getBoxId().equals(box.getId())) {
                throw new BusinessException(
                        "TARGET_BOX_SAME_AS_INCIDENT", "Ô đích phải khác ô gặp sự cố");
            }
            if (!"AVAILABLE".equalsIgnoreCase(box.getStatus())) {
                throw new BusinessException(
                        "TARGET_BOX_NOT_AVAILABLE", "Ô đích không còn ở trạng thái trống");
            }
            if (CellType.DRONE.equalsIgnoreCase(box.getCellType())) {
                LockerBox reportedBox = report.getBoxId() == null
                        ? null
                        : boxRepository.findById(report.getBoxId()).orElse(null);
                if (reportedBox == null || !CellType.DRONE.equalsIgnoreCase(reportedBox.getCellType())) {
                    throw new BusinessException(
                            "TARGET_BOX_DRONE", "Ô #" + box.getBoxNumber() + " là ô drone, hãy chọn ô thường hoặc XL");
                }
            }
        } else {
            // Phiếu báo đúng một ô ⇒ chỉ ô đó được mở theo phiếu. Nhật ký phiếu hiện cho người báo,
            // nên lần mở thử ô khác (KTV kiểm tra cả tủ) không được ghi vào đây — dùng Kiểm tra tủ.
            if (report.getBoxId() != null && !report.getBoxId().equals(box.getId())) {
                throw new BusinessException(
                        "FORCE_OPEN_REPORT_BOX_MISMATCH",
                        "Phiếu RPT-" + report.getId() + " chỉ cho mở ô đã báo — ô khác hãy mở ở Kiểm tra tủ, không gắn phiếu");
            }
        }
        if (!admin && (actorUserId == null || !actorUserId.equals(report.getAssignedToUserId()))) {
            throw new BusinessException(
                    "REPORT_NOT_ASSIGNED", "Chỉ KTV đang được giao phiếu mới gắn nhật ký mở khẩn cấp vào phiếu này",
                    HttpStatus.FORBIDDEN);
        }
        if (hasAttachments) {
            attachmentService.assertCanAttachAsStaff(report, actorUserId, admin);
        }
        RepairLog entry = new RepairLog();
        entry.setReportId(report.getId());
        entry.setActorUserId(actorUserId);
        entry.setNote(forceOpenNote(box, "đang gửi lệnh mở", reason, note, relocateTarget));
        RepairLog saved = repairLogRepository.save(entry);
        if (hasAttachments) {
            try {
                attachmentService.attach(
                        report, AttachmentStage.PROGRESS, request.attachments(), actorUserId, saved.getId(),
                        rules.reportPhotosPerRequestStaff());
            } catch (RuntimeException ex) {
                repairLogRepository.delete(saved);
                throw ex;
            }
        }
        return saved;
    }

    private void completeForceOpenLog(
            RepairLog entry, LockerBox box, Map<String, Object> result, String reason, String note, boolean relocateTarget) {
        boolean opened = Boolean.TRUE.equals(result.get("accepted"));
        String outcome = opened
                ? "Đã mở ô"
                : "Không mở được ô (" + result.get("status") + "): " + result.get("message");
        entry.setNote(forceOpenNote(box, outcome, reason, note, relocateTarget));
        try {
            repairLogRepository.save(entry);
        } catch (Exception ex) {
            log.warn("Could not record force-open outcome on report {}: {}", entry.getReportId(), ex.getMessage());
        }
    }

    private static String forceOpenNote(
            LockerBox box, String outcome, String reason, String note, boolean relocateTarget) {
        String prefix = relocateTarget ? "[MỞ KHẨN CẤP Ô MỚI] Ô #" : "[MỞ KHẨN CẤP] Ô #";
        String text = prefix + box.getBoxNumber() + " — " + outcome
                + (reason != null ? ". Lý do: " + reason : "")
                + (note != null ? ". Ghi chú: " + note : "");
        return text.length() <= 2000 ? text : text.substring(0, 2000);
    }

    private static Map<String, Object> forceOpenFailed(LockerBox box, String message) {
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("accepted", false);
        result.put("status", "FAILED");
        result.put("lockerId", box.getLockerId());
        result.put("boxId", box.getId());
        result.put("boxNumber", box.getBoxNumber());
        result.put("message", message);
        return result;
    }


    /// Booking → IoT sync (GAP 1): best-effort mirror of a box's new lifecycle
    /// state (RESERVED/OCCUPIED/AVAILABLE/FAULT) down to the cabinet via
    /// iot-service. Never throws — a down/slow iot-service must not break the
    /// booking/maintenance flow that just changed the box in the DB.
    private void syncBoxStateQuietly(LockerBox box, String state) {
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            try {
                iotClient.syncBoxState(new IotClient.BoxStateSyncRequest(box.getLockerId(), box.getId(), state, null));
            } catch (Exception ex) {
                log.debug("Box-state sync to IoT skipped for box {} ({}): {}", box.getId(), state, ex.getMessage());
            }
        });
    }

    /// Maintenance box-health: the order-driven logical box status (this service)
    /// side-by-side with the cabinet-reported hardware door state (iot-service,
    /// GAP 2), flagging doors physically open on boxes that aren't OCCUPIED. The
    /// hardware lookup is best-effort — if iot-service is down, hwState is null and
    /// the logical status still shows.
    @Transactional(readOnly = true)
    public List<BoxHealthResponse> boxHealth(Long lockerId) {
        List<LockerBox> boxes = boxRepository.findByLockerIdOrderByRowIndexAscColIndexAsc(lockerId);
        Map<Long, IotClient.BoxHardwareStatus> hwByBox = fetchHardwareStatuses(lockerId);
        return boxes.stream()
                .map(
                        box -> {
                            IotClient.BoxHardwareStatus hw = hwByBox.get(box.getId());
                            String hwState = hw == null ? null : hw.hwState();
                            boolean doorOpen = "OPEN".equalsIgnoreCase(hwState);
                            // F3-G26: ô có đồ mà cửa mở quá thời gian cho phép cũng cần KTV xem.
                            boolean leftOpen = hw != null && hw.leftOpen();
                            boolean needsAttention =
                                    doorOpen && (!"OCCUPIED".equalsIgnoreCase(box.getStatus()) || leftOpen);
                            return new BoxHealthResponse(
                                    box.getId(),
                                    box.getBoxNumber(),
                                    box.getCellType(),
                                    box.getStatus(),
                                    hwState,
                                    hw == null ? null : hw.lastReportedAt(),
                                    doorOpen,
                                    needsAttention,
                                    hw == null ? null : hw.openSince(),
                                    leftOpen);
                        })
                .toList();
    }

    /// Maintenance shift overview: every box across all lockers whose cabinet
    /// reports the door physically OPEN while it isn't OCCUPIED (likely left ajar),
    /// plus OCCUPIED boxes whose door has stayed open past the allowed time (F3-G26).
    /// Hardware truth comes from iot-service (best-effort — returns empty if it's
    /// down). Enriched with locker location so the technician can navigate there.
    @Transactional(readOnly = true)
    public List<BoxAnomalyResponse> boxAnomalies() {
        List<IotClient.BoxHardwareStatus> hw;
        try {
            hw = iotClient.boxStatus(null).data();
        } catch (Exception ex) {
            log.debug("Could not fetch hardware box status for anomalies: {}", ex.getMessage());
            return List.of();
        }
        if (hw == null) {
            return List.of();
        }
        List<BoxAnomalyResponse> out = new ArrayList<>();
        for (IotClient.BoxHardwareStatus h : hw) {
            if (h.boxId() == null || !"OPEN".equalsIgnoreCase(h.hwState())) {
                continue;
            }
            LockerBox box = boxRepository.findById(h.boxId()).orElse(null);
            if (box == null || ("OCCUPIED".equalsIgnoreCase(box.getStatus()) && !h.leftOpen())) {
                continue; // missing box, or door briefly open while in use
            }
            LockerUnit locker = lockerRepository.findById(box.getLockerId()).orElse(null);
            out.add(
                    new BoxAnomalyResponse(
                            box.getLockerId(),
                            locker == null ? null : locker.getCode(),
                            locker == null ? null : locker.getName(),
                            locker == null ? null : locker.getAddress(),
                            locker == null ? null : locker.getLatitude(),
                            locker == null ? null : locker.getLongitude(),
                            box.getId(),
                            box.getBoxNumber(),
                            box.getCellType(),
                            box.getStatus(),
                            h.hwState(),
                            h.lastReportedAt(),
                            h.openSince(),
                            h.leftOpen()));
        }
        return out;
    }

    /// F3-G26: ô (không phải ô drone — nắp ô drone do lệnh nắp tự đóng mở) mà tủ báo cửa đang mở. Không giao
    /// cho khách mới tới khi cửa đóng. Best-effort: iot-service không trả lời thì coi như không ô nào mở.
    private Set<Long> doorOpenBoxIds(Long lockerId) {
        Map<Long, IotClient.BoxHardwareStatus> hwByBox = fetchHardwareStatuses(lockerId);
        if (hwByBox.isEmpty()) {
            return Set.of();
        }
        return doorOpenBoxIds(boxRepository.findByLockerId(lockerId), hwByBox);
    }

    private static Set<Long> doorOpenBoxIds(List<LockerBox> boxes, Map<Long, IotClient.BoxHardwareStatus> hwByBox) {
        if (hwByBox.isEmpty()) {
            return Set.of();
        }
        Set<Long> ids = new java.util.HashSet<>();
        for (LockerBox box : boxes) {
            IotClient.BoxHardwareStatus hw = hwByBox.get(box.getId());
            if (hw != null && hw.doorOpen() && !CellType.DRONE.equalsIgnoreCase(box.getCellType())) {
                ids.add(box.getId());
            }
        }
        return ids;
    }

    /// F3-G26 / F3-G27: iot-service báo cửa ô mở quá mốc "Báo cửa ô quên đóng sau" (mỗi lần mở cửa một lần).
    ///
    /// - Ô chưa có phiếu mở ⇒ tự mở phiếu "Cửa ô quên đóng" (`DOOR_LEFT_OPEN`, người báo = hệ thống), giao thẳng KTV
    ///   phụ trách tủ (tủ chưa có người phụ trách ⇒ phiếu chờ mọi KTV tủ nhận); báo KTV và mọi admin. Ô trống chuyển
    ///   sang chờ KTV kiểm tra (PENDING_CHECK) nên không giao cho khách mới; ô đang giữ đồ / giữ chỗ không đổi trạng
    ///   thái (khách vẫn lấy đồ được), đơn trả ô thì ô mới bị giữ (`holdForOpenDoorTicket`). KTV hoàn tất phiếu
    ///   (ảnh không bắt buộc) ⇒ ô hoạt động lại.
    /// - Ô đã có phiếu mở ⇒ ghi thêm một dòng nhật ký vào phiếu đó và nhắc người đang giữ phiếu, không mở phiếu thứ hai.
    /// - Người có đơn đang giữ ô (RESERVED/OCCUPIED) vẫn được nhắc quay lại đóng cửa như F3-G26.
    ///
    /// Ô drone bỏ qua: nắp ô drone do luồng giao drone tự đóng mở, lỗi nắp đã có phiếu riêng.
    @Transactional
    public Map<String, Object> notifyDoorLeftOpen(Long boxId, Long openSeconds) {
        LockerBox box = boxRepository.findById(boxId).orElse(null);
        if (box == null) {
            return Map.of("notified", 0, "skipped", "BOX_NOT_FOUND");
        }
        if (CellType.DRONE.equalsIgnoreCase(box.getCellType())) {
            return Map.of("notified", 0, "skipped", "DRONE_CELL");
        }
        LockerUnit locker = lockerRepository.findById(box.getLockerId()).orElse(null);
        String lockerName = locker == null ? "#" + box.getLockerId() : locker.getName();
        long minutes = Math.max(1, (openSeconds == null ? 0 : openSeconds) / 60);
        boolean occupied = "OCCUPIED".equalsIgnoreCase(box.getStatus());
        boolean held = occupied || "RESERVED".equalsIgnoreCase(box.getStatus());
        String title = "Cửa ô chưa đóng";
        ActiveBoxOrderDto order = held ? activeOrderOfLeftOpenBox(box.getId()) : null;
        Set<Long> notified = new java.util.LinkedHashSet<>();
        Long reportId;

        Optional<LockerReport> open =
                reportRepository.findFirstByBoxIdAndStatusInOrderByCreatedAtDesc(box.getId(), OPEN_REPORT_STATUSES);
        if (open.isPresent()) {
            LockerReport existing = open.get();
            reportId = existing.getId();
            // iot-service gọi lại (lỗi mạng sau khi phiếu đã tạo) ⇒ không ghi / báo trùng.
            if (isDoorLeftOpenTicket(existing) && existing.getCreatedAt() != null
                    && existing.getCreatedAt().isAfter(LocalDateTime.now().minusMinutes(1))) {
                return Map.of("notified", 0, "reportId", reportId, "skipped", "DUPLICATE");
            }
            RepairLog entry = new RepairLog();
            entry.setReportId(existing.getId());
            entry.setNote("[CỬA QUÊN ĐÓNG] Cửa ô #" + box.getBoxNumber() + " mở hơn " + minutes + " phút chưa đóng.");
            repairLogRepository.save(entry);
            List<Long> holders = existing.getAssignedToUserId() != null
                    ? List.of(existing.getAssignedToUserId())
                    : existing.getRoutedToUserId() != null ? List.of(existing.getRoutedToUserId()) : lockerTechnicianIds();
            String message = "Cửa ô #" + box.getBoxNumber() + " tại tủ " + lockerName + " đã mở hơn " + minutes
                    + " phút chưa đóng (phiếu RPT-" + existing.getId() + "). Vui lòng tới kiểm tra và đóng cửa.";
            for (Long technicianId : holders) {
                if (technicianId != null && notified.add(technicianId)) {
                    publishStaffNotification(DomainEventNames.LOCKER_DOOR_LEFT_OPEN, technicianId, existing.getId(),
                            "LOCKER_REPORT", title, message);
                }
            }
        } else {
            LockerReport ticket = createDoorLeftOpenTicket(box, locker, lockerName, minutes, occupied, order);
            reportId = ticket.getId();
            boolean assigned = ticket.getAssignedToUserId() != null;
            List<Long> technicians = assigned ? List.of(ticket.getAssignedToUserId()) : lockerTechnicianIds();
            String where = "Cửa ô #" + box.getBoxNumber() + " tại tủ " + lockerName + " đã mở hơn " + minutes
                    + " phút chưa đóng." + (occupied ? " Ô đang có đồ của khách." : "");
            String staffMessage = assigned
                    ? "Phiếu RPT-" + ticket.getId() + " đã giao cho bạn. " + where
                            + " Tới đóng cửa, kiểm tra ô rồi bấm hoàn tất phiếu (ảnh không bắt buộc)."
                    : "Phiếu RPT-" + ticket.getId() + " đang chờ KTV nhận. " + where
                            + " Nhận phiếu, tới đóng cửa, kiểm tra ô rồi bấm hoàn tất phiếu.";
            for (Long technicianId : technicians) {
                if (technicianId != null && notified.add(technicianId)) {
                    publishStaffNotification(DomainEventNames.LOCKER_DOOR_LEFT_OPEN, technicianId, ticket.getId(),
                            "LOCKER_REPORT", title, staffMessage);
                }
            }
            String adminMessage = where + " Đã tạo phiếu RPT-" + ticket.getId()
                    + (assigned ? ", giao KTV phụ trách tủ." : ", chờ KTV tủ nhận vì tủ chưa có KTV phụ trách.");
            for (Long adminId : technicianIds("ADMIN")) {
                if (adminId != null && notified.add(adminId)) {
                    publishStaffNotification(DomainEventNames.LOCKER_DOOR_LEFT_OPEN, adminId, ticket.getId(),
                            "LOCKER_REPORT", title, adminMessage);
                }
            }
        }

        if (order != null && order.userId() != null && notified.add(order.userId())) {
            String orderRef = StringUtils.hasText(order.orderCode()) ? " (đơn " + order.orderCode() + ")" : "";
            publishStaffNotification(DomainEventNames.LOCKER_DOOR_LEFT_OPEN, order.userId(), order.orderId(),
                    "ORDER", title, "Cửa ô #" + box.getBoxNumber() + " tại tủ " + lockerName + orderRef
                            + " vẫn đang mở. Nếu bạn vừa lấy hoặc gửi đồ, vui lòng quay lại đóng cửa ô.");
        }
        Map<String, Object> result = new HashMap<>();
        result.put("notified", notified.size());
        result.put("reportId", reportId);
        return result;
    }

    private ActiveBoxOrderDto activeOrderOfLeftOpenBox(Long boxId) {
        try {
            var res = orderClient.getActiveOrderByBox(boxId);
            return res == null ? null : res.data();
        } catch (Exception ex) {
            log.warn("Could not look up the order holding box {} left open: {}", boxId, ex.getMessage());
            return null;
        }
    }

    /// Phiếu "Cửa ô quên đóng" do hệ thống mở (người báo = 0). Không gắn `orderId`: phiếu này không mở sự cố trên
    /// đơn (khách vẫn lấy đồ, phí không dừng) — mã đơn chỉ ghi trong mô tả.
    private LockerReport createDoorLeftOpenTicket(
            LockerBox box, LockerUnit locker, String lockerName, long minutes, boolean occupied,
            ActiveBoxOrderDto order) {
        boolean available = "AVAILABLE".equalsIgnoreCase(box.getStatus());
        LockerReport report = new LockerReport();
        report.setLockerId(box.getLockerId());
        report.setCategory(ReportCategory.BOX);
        report.setBoxId(box.getId());
        report.setTicketType(TICKET_TYPE_DOOR_LEFT_OPEN);
        report.setUserId(0L);
        report.setTitle("Cửa ô #" + box.getBoxNumber() + " quên đóng");
        StringBuilder description = new StringBuilder("Cửa ô #").append(box.getBoxNumber())
                .append(" tại tủ ").append(lockerName).append(" đã mở hơn ").append(minutes).append(" phút chưa đóng. ");
        if (occupied) {
            description.append(order != null && StringUtils.hasText(order.orderCode())
                    ? "Ô đang có đồ của khách (đơn " + order.orderCode() + "). "
                    : "Ô đang có đồ của khách. ");
        }
        description.append("Tới tủ đóng cửa, kiểm tra ô rồi bấm hoàn tất phiếu, ảnh không bắt buộc. ");
        description.append(!occupied && !"RESERVED".equalsIgnoreCase(box.getStatus())
                ? "Ô tạm ngưng giao cho khách tới khi phiếu hoàn tất."
                : "Khách vẫn lấy đồ ở ô này bình thường. Khách trả ô thì ô tạm ngưng giao cho khách mới tới khi phiếu hoàn tất.");
        report.setDescription(description.toString());
        Long technicianId = locker == null ? null : locker.getAssignedTechnicianId();
        if (technicianId != null) {
            report.setAssignedToUserId(technicianId);
            report.setAssignedAt(LocalDateTime.now());
            report.setStatus("IN_PROGRESS");
        }
        report.setRoutedToUserId(technicianId);
        LockerReport saved = reportRepository.save(report);
        audit(reportEntry("REPORT_CREATED", saved).change(null, saved.getStatus()).note(saved.getTitle()), null, "SYSTEM");
        if (available && Boolean.TRUE.equals(box.getActive())) {
            holdBoxForDoorTicket(box, saved);
        }
        return saved;
    }

    private Map<Long, IotClient.BoxHardwareStatus> fetchHardwareStatuses(Long lockerId) {
        try {
            List<IotClient.BoxHardwareStatus> list = iotClient.boxStatus(lockerId).data();
            if (list == null) {
                return Map.of();
            }
            return list.stream()
                    .filter(h -> h.boxId() != null)
                    .collect(java.util.stream.Collectors.toMap(IotClient.BoxHardwareStatus::boxId, h -> h, (a, b) -> a));
        } catch (Exception ex) {
            log.debug("Could not fetch hardware box status for locker {}: {}", lockerId, ex.getMessage());
            return Map.of();
        }
    }

    @Transactional
    public LockerReportRatingResponse rateReport(Long reportId, Long userId, LockerReportRatingRequest request) {
        LockerReport report =
                reportRepository.findById(reportId).orElseThrow(() -> new NotFoundException("LockerReport", reportId));
        if (!report.getUserId().equals(userId)) {
            throw new BusinessException("REPORT_NOT_OWNED", "Only the reporting customer can rate this report");
        }
        if (!"RESOLVED".equalsIgnoreCase(report.getStatus())) {
            throw new BusinessException("REPORT_NOT_RESOLVED", "Only resolved reports can be rated");
        }
        LockerReportRating rating = ratingRepository.findByReportId(reportId).orElseGet(LockerReportRating::new);
        rating.setReportId(reportId);
        rating.setUserId(userId);
        rating.setRating(request.rating());
        rating.setComment(request.comment());
        LockerReportRating saved = ratingRepository.save(rating);
        if (report.getAssignedToUserId() != null) {
            boolean drone = isDroneReport(report);
            String target = drone ? "drone " + droneLabel(report.getDroneUnitId()) : "tủ " + lockerLabel(report.getLockerId());
            String commentPart = StringUtils.hasText(saved.getComment()) ? ": \"" + saved.getComment().trim() + "\"" : ".";
            String msg = "Khách hàng đã đánh giá " + saved.getRating() + "★ cho phiếu RPT-" + report.getId() + " (" + target + ")" + commentPart;
            String eventType = drone ? DRONE_REPORT_ASSIGNED : DomainEventNames.LOCKER_REPORT_ASSIGNED;
            publishStaffNotification(eventType, report.getAssignedToUserId(), report.getId(), "LOCKER_REPORT_RATING", msg);
        }
        return toRating(saved);
    }

    @Transactional(readOnly = true)
    public LockerReportRatingResponse getReportRating(Long reportId) {
        return ratingRepository
                .findByReportId(reportId)
                .map(this::toRating)
                .orElseThrow(() -> new NotFoundException("LockerReportRating", reportId));
    }

    /// Average rating + count across reports a technician has handled — lets
    /// maintenance see their own feedback without a full analytics dashboard.
    @Transactional(readOnly = true)
    public Map<String, Object> myRatingAverage(Long technicianUserId) {
        List<Long> reportIds = reportRepository.findByAssignedToUserIdOrderByCreatedAtDesc(technicianUserId).stream()
                .map(LockerReport::getId)
                .toList();
        List<LockerReportRating> ratings =
                reportIds.isEmpty() ? List.of() : ratingRepository.findByReportIdIn(reportIds);
        double average = ratings.stream().mapToInt(LockerReportRating::getRating).average().orElse(0.0);
        return Map.of("count", ratings.size(), "average", Math.round(average * 10) / 10.0);
    }

    private LockerReportRatingResponse toRating(LockerReportRating rating) {
        return new LockerReportRatingResponse(
                rating.getId(), rating.getReportId(), rating.getUserId(), rating.getRating(), rating.getComment(), rating.getCreatedAt());
    }

    private void publishBoxOpened(LockerBox box) {
        try {
            rabbitTemplate.convertAndSend(
                    DomainEventNames.EXCHANGE,
                    DomainEventNames.LOCKER_BOX_OPENED,
                    DomainEvent.of(
                            DomainEventNames.LOCKER_BOX_OPENED,
                            "locker-service",
                            Map.of("lockerId", box.getLockerId(), "boxId", box.getId(), "boxNumber", box.getBoxNumber())));
        } catch (AmqpException ex) {
            log.warn("Could not publish locker.box.opened for box {}: {}", box.getId(), ex.getMessage());
        }
    }

    // Lets the reporting customer hear back when maintenance claims/resolves their
    // ticket — notification-service turns this into an in-app + push notification.
    private void publishReportNotification(LockerReport report, String eventType, String messageSuffix) {
        if (report.getUserId() == null || report.getUserId() == 0L) {
            return;
        }
        String message;
        if (isDroneReport(report)) {
            message = "Báo cáo sự cố drone " + droneLabel(report.getDroneUnitId()) + " của bạn " + messageSuffix + ".";
        } else {
            LockerUnit locker = lockerRepository.findById(report.getLockerId()).orElse(null);
            String lockerLabel = locker == null ? ("#" + report.getLockerId()) : locker.getName();
            message = "Báo cáo lỗi tủ " + lockerLabel + " của bạn " + messageSuffix + ".";
        }
        try {
            rabbitTemplate.convertAndSend(
                    DomainEventNames.EXCHANGE,
                    eventType,
                    DomainEvent.of(
                            eventType,
                            "locker-service",
                            Map.of(
                                    "userId", report.getUserId(),
                                    "referenceId", report.getId(),
                                    "referenceType", "LOCKER_REPORT",
                                    "lockerId", report.getLockerId(),
                                    "message", message)));
        } catch (AmqpException ex) {
            log.warn("Could not publish {} for report {}: {}", eventType, report.getId(), ex.getMessage());
        }
    }

    /// Tủ đổi thông tin khách thấy (tên, địa chỉ, toạ độ, cửa hàng, trạng thái bảo trì) ⇒ app tải lại danh sách tủ.
    private void publishLockerCatalogChanged(Long lockerId) {
        CatalogChangeEvents.publish(rabbitTemplate, "locker-service", CatalogChangeEvents.LOCKER, lockerId);
    }

    private void publishLockerAvailabilityChanged(Long lockerId) {
        if (lockerId == null) {
            return;
        }
        // Gửi SAU commit: app nhận tin rồi tải lại phải thấy dữ liệu mới; rollback thì không báo.
        com.huynqb.laundrylocker.common.util.AfterCommit.run(() -> {
            try {
                rabbitTemplate.convertAndSend(
                        DomainEventNames.EXCHANGE,
                        DomainEventNames.LOCKER_AVAILABILITY_CHANGED,
                        DomainEvent.of(
                                DomainEventNames.LOCKER_AVAILABILITY_CHANGED,
                                "locker-service",
                                Map.of("lockerId", lockerId)));
            } catch (AmqpException ex) {
                log.warn("Could not publish locker.availability.changed for locker {}: {}", lockerId, ex.getMessage());
            }
        });
    }

    public void publishLockerLayoutUpdated(Long lockerId, Long boxId, Integer boxNumber, String status, String message) {
        try {
            rabbitTemplate.convertAndSend(
                    DomainEventNames.EXCHANGE,
                    DomainEventNames.LOCKER_LAYOUT_UPDATED,
                    DomainEvent.of(
                            DomainEventNames.LOCKER_LAYOUT_UPDATED,
                            "locker-service",
                            Map.of(
                                    "lockerId", lockerId != null ? lockerId : 0L,
                                    "boxId", boxId != null ? boxId : 0L,
                                    "boxNumber", boxNumber != null ? boxNumber : 0,
                                    "status", status != null ? status : "FAULT",
                                    "message", message != null ? message : "Sơ đồ trạm Kiosk đã được cập nhật")));
        } catch (AmqpException ex) {
            log.warn("Could not publish locker.layout.updated for locker {}: {}", lockerId, ex.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public ActiveBoxOrderDto getActiveOrderByBox(Long boxId) {
        try {
            var res = orderClient.getActiveOrderByBox(boxId);
            return res != null ? res.data() : null;
        } catch (Exception ex) {
            log.warn("Could not query active order for box {}: {}", boxId, ex.getMessage());
            return null;
        }
    }

    /// Như [#getActiveOrderByBox] nhưng không tra được đơn (order-service không trả lời) thì dừng với
    /// 503 thay vì coi ô là trống. Dùng ở chỗ quyết định nhả / khoá / đổi trạng thái ô: coi nhầm là
    /// trống thì ô còn đồ của khách bị đặt AVAILABLE và cấp cho đơn khác.
    private ActiveBoxOrderDto requireActiveOrderLookup(Long boxId) {
        try {
            var res = orderClient.getActiveOrderByBox(boxId);
            return res != null ? res.data() : null;
        } catch (Exception ex) {
            log.warn("Active order lookup unavailable for box {}: {}", boxId, ex.getMessage());
            throw new BusinessException(
                    "ORDER_LOOKUP_UNAVAILABLE",
                    "Chưa kiểm tra được đơn hàng trong ô, vui lòng thử lại sau ít phút",
                    HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    private static final Set<String> BOX_INCIDENT_ACTIONS =
            Set.of("QUICK_FIX", "RELOCATE", "HANDOVER", "HUB_ESCROW", "LOCK_ONLY");

    /// KTV xử lý sự cố ô tại hiện trường. Chỉ KTV đang được giao phiếu (hoặc ADMIN); ô phải thuộc tủ của
    /// phiếu; cách xử lý lạ bị từ chối thay vì coi như LOCK_ONLY; niêm phong về Hub phải có mã seal do KTV
    /// nhập (in trên túi niêm phong). OTP bàn giao trực tiếp được chuyển nguyên cho order-service kiểm.
    @Transactional
    public LockerReportResponse resolveBoxIncident(
            Long reportId, BoxIncidentResolutionRequest request, Long userId, String rolesHeader) {
        LockerReport report = reportRepository.findById(reportId)
                .orElseThrow(() -> new NotFoundException("LockerReport", reportId));
        assertNotResolved(report);
        assertNotStorageRetrieval(report);
        assertInProgress(report, "Phiếu chưa được tiếp nhận xử lý — vui lòng nhận việc trước khi xử lý sự cố ô");
        if (!UserRoles.isAdmin(rolesHeader) && (userId == null || !userId.equals(report.getAssignedToUserId()))) {
            throw new BusinessException(
                    "REPORT_NOT_ASSIGNED", "Chỉ KTV đang được giao phiếu mới xử lý được sự cố ô",
                    HttpStatus.FORBIDDEN);
        }
        String action = request.action() == null ? "" : request.action().trim().toUpperCase(Locale.ROOT);
        if (!BOX_INCIDENT_ACTIONS.contains(action)) {
            throw new BusinessException("INCIDENT_ACTION_INVALID", "Cách xử lý sự cố không hợp lệ: " + request.action());
        }
        String sealNumber = null;
        if ("HUB_ESCROW".equals(action)) {
            if (!StringUtils.hasText(request.sealNumber())) {
                throw new BusinessException(
                        "SEAL_NUMBER_REQUIRED", "Cần nhập mã niêm phong (seal) in trên túi niêm phong");
            }
            sealNumber = request.sealNumber().trim();
        }
        LockerBox box = findBox(request.boxId());
        if (!Objects.equals(box.getLockerId(), report.getLockerId())) {
            throw new BusinessException(
                    "INCIDENT_BOX_NOT_IN_LOCKER", "Ô #" + box.getBoxNumber() + " không thuộc tủ của phiếu RPT-" + report.getId());
        }

        report.setBoxId(box.getId());
        report.setCategory(ReportCategory.BOX);

        ActiveBoxOrderDto activeOrder = requireActiveOrderLookup(box.getId());
        if (report.getOrderId() == null && activeOrder != null) {
            report.setOrderId(activeOrder.orderId());
            report.setOrderCode(activeOrder.orderCode());
        }
        boolean isQuickFix = "QUICK_FIX".equalsIgnoreCase(action);
        boolean shouldLock = request.lockBox() != null ? request.lockBox() : !isQuickFix;

        switch (action) {
            case "QUICK_FIX" -> {
                RepairLog logEntry = new RepairLog();
                logEntry.setReportId(report.getId());
                logEntry.setActorUserId(userId);
                String fixDetail = activeOrder != null
                        ? "KTV đã khắc phục sự cố tại ô #" + box.getBoxNumber() + ", giữ nguyên đồ của khách."
                        : "KTV đã kiểm tra tại Kiosk: Không có đồ trong ô hoặc đã xử lý sự cố tại chỗ.";
                String note = (StringUtils.hasText(request.reason()) && request.reason().startsWith("["))
                        ? request.reason()
                        : ("[GHI CHÚ HIỆN TRƯỜNG] " + (StringUtils.hasText(request.reason()) ? request.reason() : fixDetail));
                if (!shouldLock) {
                    note += " (Không khóa ô, giữ ô hoạt động)";
                }
                logEntry.setNote(note);
                Long logId = repairLogRepository.save(logEntry).getId();
                attachIncidentPhotos(report, request, userId, logId);
                reportRepository.save(report);

                if (activeOrder != null) {
                    try {
                        orderClient.addIncidentNote(activeOrder.orderId(),
                                "KTV đã kiểm tra & khắc phục sự cố tại ô #" + box.getBoxNumber() + ", đồ của khách được giữ an toàn");
                    } catch (Exception ex) {
                        log.warn("Could not record quick fix history on order {}: {}", activeOrder.orderId(), ex.getMessage());
                    }
                    // Sửa xong mà không khoá ô ⇒ khách lấy đồ được ngay.
                    if (!shouldLock) {
                        notifyBoxIncidentResolved(activeOrder.orderId(),
                                "KTV khắc phục sự cố tại ô #" + box.getBoxNumber());
                    }
                }

                if (shouldLock) {
                    box.setStatus("FAULT");
                    box.setPreFaultStatus(null);
                    box.setFaultReason(StringUtils.hasText(request.reason()) ? request.reason() : "Khóa bảo trì sau khi xử lý sự cố ô #" + box.getBoxNumber());
                    boxRepository.save(box);
                    syncBoxStateQuietly(box, "FAULT");
                    publishBoxFault(box, box.getFaultReason());
                    publishLockerLayoutUpdated(box.getLockerId(), box.getId(), box.getBoxNumber(), "FAULT", "Đã khóa bảo trì ô #" + box.getBoxNumber());
                } else {
                    if (activeOrder == null) {
                        box.setStatus("AVAILABLE");
                        box.setFaultReason(null);
                        box.setPreFaultStatus(null);
                        box.setReservedUntil(null);
                        boxRepository.save(box);
                        syncBoxStateQuietly(box, "AVAILABLE");
                        publishLockerLayoutUpdated(box.getLockerId(), box.getId(), box.getBoxNumber(), "AVAILABLE", "Đã xử lý xong ô #" + box.getBoxNumber() + ", ô hoạt động bình thường");
                    } else {
                        // Sửa xong, không khoá: ô (đang giữ đồ của khách) về hoạt động ngay, không chờ nghiệm thu
                        // — để lần quét sự cố không dừng phí / khoá đơn lại.
                        if (isFaultHold(box.getStatus())) {
                            restoreBox(box);
                        }
                        publishLockerLayoutUpdated(box.getLockerId(), box.getId(), box.getBoxNumber(), box.getStatus(), "Đã sửa chữa tại chỗ ô #" + box.getBoxNumber());
                    }
                }
            }
            case "RELOCATE" -> {
                if (request.targetBoxId() == null) {
                    throw new BusinessException("TARGET_BOX_REQUIRED", "Cần chọn ô trống đích để điều chuyển hàng");
                }
                LockerBox targetBox = findBox(request.targetBoxId());
                if (!"AVAILABLE".equalsIgnoreCase(targetBox.getStatus())) {
                    throw new BusinessException("TARGET_BOX_NOT_AVAILABLE", "Ô đích không còn ở trạng thái trống");
                }
                // Ô drone (nóc tủ) chỉ nhận kiện drone: hàng thuê/gửi chuyển vào đó thì khách không mở được
                // bằng luồng thường và ô bị drone ghi đè.
                if (CellType.DRONE.equalsIgnoreCase(targetBox.getCellType())
                        && !CellType.DRONE.equalsIgnoreCase(box.getCellType())) {
                    throw new BusinessException(
                            "TARGET_BOX_DRONE", "Ô #" + targetBox.getBoxNumber() + " là ô drone, hãy chọn ô thường hoặc XL");
                }
                if (activeOrder != null) {
                    try {
                        orderClient.relocateBox(activeOrder.orderId(), targetBox.getId(), targetBox.getBoxNumber(), box.getId());
                    } catch (Exception ex) {
                        log.error("Failed to relocate order {} to box {}: {}", activeOrder.orderId(), targetBox.getId(), ex.getMessage());
                        throw new BusinessException("ORDER_RELOCATE_FAILED", "Không thể cập nhật đơn hàng sang ô mới: " + ex.getMessage());
                    }
                }
                targetBox.setStatus("OCCUPIED");
                targetBox.setReservedUntil(null);
                boxRepository.save(targetBox);
                syncBoxStateQuietly(targetBox, "OCCUPIED");

                RepairLog logEntry = new RepairLog();
                logEntry.setReportId(report.getId());
                logEntry.setActorUserId(userId);
                String orderLabel = activeOrder != null ? ("đơn hàng " + activeOrder.orderCode()) : "đồ trong ô";
                String note = "[ĐIỀU CHUYỂN Ô] Đã chuyển " + orderLabel + " sang ô #" + targetBox.getBoxNumber() + ".";
                if (shouldLock) {
                    box.setStatus("FAULT");
                    box.setPreFaultStatus(null);
                    box.setFaultReason(StringUtils.hasText(request.reason()) ? request.reason() : "Khóa bảo trì sau khi điều chuyển hàng");
                    boxRepository.save(box);
                    syncBoxStateQuietly(box, "FAULT");
                    note += " Đã khóa bảo trì ô #" + box.getBoxNumber();
                    publishBoxFault(box, box.getFaultReason());
                    publishLockerLayoutUpdated(box.getLockerId(), box.getId(), box.getBoxNumber(), "FAULT", "Đã chuyển đồ sang ô #" + targetBox.getBoxNumber() + " và khóa ô #" + box.getBoxNumber());
                } else {
                    box.setStatus("AVAILABLE");
                    box.setFaultReason(null);
                    box.setPreFaultStatus(null);
                    box.setReservedUntil(null);
                    boxRepository.save(box);
                    syncBoxStateQuietly(box, "AVAILABLE");
                    note += " Không khóa ô cũ, giữ ô #" + box.getBoxNumber() + " khả dụng";
                    publishLockerLayoutUpdated(box.getLockerId(), box.getId(), box.getBoxNumber(), "AVAILABLE", "Đã chuyển đồ sang ô #" + targetBox.getBoxNumber() + ", ô #" + box.getBoxNumber() + " hoạt động bình thường");
                }
                logEntry.setNote(note);
                Long logId = repairLogRepository.save(logEntry).getId();
                attachIncidentPhotos(report, request, userId, logId);
                reportRepository.save(report);
            }
            case "HANDOVER" -> {
                if (activeOrder != null) {
                    try {
                        orderClient.directHandover(activeOrder.orderId(), request.customerOtp());
                    } catch (Exception ex) {
                        log.error("Failed direct handover for order {}: {}", activeOrder.orderId(), ex.getMessage());
                        throw new BusinessException("HANDOVER_FAILED", "Bàn giao thất bại: " + ex.getMessage());
                    }
                }

                RepairLog logEntry = new RepairLog();
                logEntry.setReportId(report.getId());
                logEntry.setActorUserId(userId);
                String orderLabel = activeOrder != null ? ("đơn hàng " + activeOrder.orderCode()) : "đồ";
                String note = "[BÀN GIAO TRỰC TIẾP] KTV đã bàn giao " + orderLabel + " cho khách hàng tại Kiosk.";
                if (shouldLock) {
                    box.setStatus("FAULT");
                    box.setPreFaultStatus(null);
                    box.setFaultReason(StringUtils.hasText(request.reason()) ? request.reason() : "Khóa bảo trì sau khi bàn giao trực tiếp cho khách");
                    boxRepository.save(box);
                    syncBoxStateQuietly(box, "FAULT");
                    note += " Đã khóa bảo trì ô #" + box.getBoxNumber();
                    publishBoxFault(box, box.getFaultReason());
                    publishLockerLayoutUpdated(box.getLockerId(), box.getId(), box.getBoxNumber(), "FAULT", "Đã bàn giao đồ và khóa ô #" + box.getBoxNumber());
                } else {
                    box.setStatus("AVAILABLE");
                    box.setFaultReason(null);
                    box.setPreFaultStatus(null);
                    box.setReservedUntil(null);
                    boxRepository.save(box);
                    syncBoxStateQuietly(box, "AVAILABLE");
                    note += " Không khóa ô, giữ ô #" + box.getBoxNumber() + " hoạt động bình thường";
                    publishLockerLayoutUpdated(box.getLockerId(), box.getId(), box.getBoxNumber(), "AVAILABLE", "Đã bàn giao đồ, ô #" + box.getBoxNumber() + " sẵn sàng sử dụng");
                }
                logEntry.setNote(note);
                Long logId = repairLogRepository.save(logEntry).getId();
                attachIncidentPhotos(report, request, userId, logId);
                reportRepository.save(report);
            }
            case "HUB_ESCROW" -> {
                String seal = sealNumber;
                if (activeOrder != null) {
                    try {
                        orderClient.hubEscrow(activeOrder.orderId(), seal);
                    } catch (Exception ex) {
                        log.error("Failed hub escrow for order {}: {}", activeOrder.orderId(), ex.getMessage());
                        throw new BusinessException("HUB_ESCROW_FAILED", "Niêm phong về Hub thất bại: " + ex.getMessage());
                    }
                }

                RepairLog logEntry = new RepairLog();
                logEntry.setReportId(report.getId());
                logEntry.setActorUserId(userId);
                String orderLabel = activeOrder != null ? ("đơn hàng " + activeOrder.orderCode()) : "đồ";
                String note = "[NIÊM PHONG VỀ HUB] Đã niêm phong " + orderLabel + " (Mã Seal: " + seal + ") chuyển về Hub lưu trữ.";
                if (shouldLock) {
                    box.setStatus("FAULT");
                    box.setPreFaultStatus(null);
                    box.setFaultReason(StringUtils.hasText(request.reason()) ? request.reason() : "Khóa bảo trì sau khi niêm phong về Hub (Seal: " + seal + ")");
                    boxRepository.save(box);
                    syncBoxStateQuietly(box, "FAULT");
                    note += " Đã khóa bảo trì ô #" + box.getBoxNumber();
                    publishBoxFault(box, box.getFaultReason());
                    publishLockerLayoutUpdated(box.getLockerId(), box.getId(), box.getBoxNumber(), "FAULT", "Đã niêm phong về Hub và khóa ô #" + box.getBoxNumber());
                } else {
                    box.setStatus("AVAILABLE");
                    box.setFaultReason(null);
                    box.setPreFaultStatus(null);
                    box.setReservedUntil(null);
                    boxRepository.save(box);
                    syncBoxStateQuietly(box, "AVAILABLE");
                    note += " Không khóa ô, giữ ô #" + box.getBoxNumber() + " hoạt động bình thường";
                    publishLockerLayoutUpdated(box.getLockerId(), box.getId(), box.getBoxNumber(), "AVAILABLE", "Đã niêm phong về Hub, ô #" + box.getBoxNumber() + " sẵn sàng sử dụng");
                }
                logEntry.setNote(note);
                Long logId = repairLogRepository.save(logEntry).getId();
                attachIncidentPhotos(report, request, userId, logId);
                reportRepository.save(report);
            }
            default -> { // LOCK_ONLY (đã kiểm hợp lệ ở trên)
                RepairLog logEntry = new RepairLog();
                logEntry.setReportId(report.getId());
                logEntry.setActorUserId(userId);
                String note;
                if (shouldLock) {
                    box.setStatus("FAULT");
                    box.setPreFaultStatus(null);
                    box.setFaultReason(StringUtils.hasText(request.reason()) ? request.reason() : "KTV xác nhận lỗi khớp mô tả khách hàng");
                    boxRepository.save(box);
                    syncBoxStateQuietly(box, "FAULT");
                    note = "[XÁC NHẬN & KHÓA Ô] KTV kiểm tra hiện trường, xác nhận lỗi và khóa bảo trì ô #" + box.getBoxNumber();
                    publishBoxFault(box, box.getFaultReason());
                    publishLockerLayoutUpdated(box.getLockerId(), box.getId(), box.getBoxNumber(), "FAULT", "Đã khóa bảo trì ô #" + box.getBoxNumber());
                } else {
                    boolean boxHasGoods = activeOrder != null || holdsOrder(box);
                    if (boxHasGoods) {
                        String currentStatus = StringUtils.hasText(box.getStatus()) && !isFaultHold(box.getStatus())
                                ? box.getStatus()
                                : (StringUtils.hasText(box.getPreFaultStatus()) ? box.getPreFaultStatus() : "OCCUPIED");
                        box.setStatus(currentStatus);
                        box.setFaultReason(null);
                        boxRepository.save(box);
                        syncBoxStateQuietly(box, currentStatus);
                        note = "[KIỂM TRA HIỆN TRƯỜNG] KTV kiểm tra hiện trường: Không khóa ô #" + box.getBoxNumber() + ", giữ nguyên trạng thái ô và hàng của khách (" + currentStatus + ")";
                        if (activeOrder != null) {
                            notifyBoxIncidentResolved(activeOrder.orderId(),
                                    "KTV kiểm tra ô #" + box.getBoxNumber() + ": ô hoạt động, không khoá");
                        }
                        publishLockerLayoutUpdated(box.getLockerId(), box.getId(), box.getBoxNumber(), currentStatus, "Ô #" + box.getBoxNumber() + " có hàng, giữ trạng thái hoạt động");
                    } else {
                        box.setStatus("AVAILABLE");
                        box.setFaultReason(null);
                        box.setPreFaultStatus(null);
                        box.setReservedUntil(null);
                        boxRepository.save(box);
                        syncBoxStateQuietly(box, "AVAILABLE");
                        note = "[KIỂM TRA HIỆN TRƯỜNG] KTV kiểm tra hiện trường: Không phát hiện lỗi hoặc khách báo nhầm, không khóa ô #" + box.getBoxNumber();
                        publishLockerLayoutUpdated(box.getLockerId(), box.getId(), box.getBoxNumber(), "AVAILABLE", "Ô #" + box.getBoxNumber() + " hoạt động bình thường");
                    }
                }
                logEntry.setNote(note);
                Long logId = repairLogRepository.save(logEntry).getId();
                attachIncidentPhotos(report, request, userId, logId);
                reportRepository.save(report);
            }
        }

        // KTV xác nhận đúng sự cố và khoá ô trong khi đồ vẫn còn trong ô ⇒ đơn chuyển sang chờ KTV (không mở
        // bằng mã). Chuyển ô / bàn giao / niêm phong đã đưa đồ ra khỏi ô nên không cần.
        if (shouldLock && activeOrder != null && ("QUICK_FIX".equals(action) || "LOCK_ONLY".equals(action))) {
            notifyBoxIncidentOpened(activeOrder.orderId(), report.getCreatedAt(), true, report.getUserId());
        }
        String incidentNote = "Ô #" + box.getBoxNumber()
                + (activeOrder != null && StringUtils.hasText(activeOrder.orderCode()) ? " · Đơn " + activeOrder.orderCode() : "")
                + (StringUtils.hasText(request.reason()) ? " · " + request.reason().trim() : "")
                + (shouldLock ? " (Khoá ô)" : " (Giữ ô hoạt động)");
        audit(reportEntry("BOX_INCIDENT_RESOLVED", report)
                .change(null, action)
                .note(incidentNote), userId, rolesHeader);
        return toReport(report);
    }

    /// KTV tới kiểm tra thấy không đúng như người báo mô tả: đóng phiếu ở trạng thái REJECTED kèm phản hồi
    /// cho người báo, ô về trạng thái trước khi bị giữ (nếu không còn phiếu mở khác), đơn có đồ trong ô lấy đồ
    /// được và được bù thời gian chờ (phí trong lúc chờ KTV không tính). Chỉ KTV đang được giao phiếu / ADMIN.
    @Transactional
    public LockerReportResponse rejectReport(
            Long reportId, String feedback, List<ReportAttachmentRequest> attachments, Long userId, String rolesHeader) {
        LockerReport report = reportRepository.findById(reportId)
                .orElseThrow(() -> new NotFoundException("LockerReport", reportId));
        assertNotResolved(report);
        assertNotStorageRetrieval(report);
        boolean admin = UserRoles.isAdmin(rolesHeader);
        if (!admin) {
            assertInProgress(report, "Phiếu chưa được tiếp nhận xử lý — vui lòng nhận việc trước khi từ chối");
            if (userId == null || !userId.equals(report.getAssignedToUserId())) {
                throw new BusinessException(
                        "REPORT_NOT_ASSIGNED", "Chỉ KTV đang được giao phiếu mới từ chối được phiếu",
                        HttpStatus.FORBIDDEN);
            }
        }
        if (!StringUtils.hasText(feedback)) {
            throw new BusinessException("REJECT_FEEDBACK_REQUIRED", "Cần ghi phản hồi cho người báo (vì sao không xác nhận sự cố)");
        }
        String reply = feedback.trim();
        if (reply.length() > 1000) {
            reply = reply.substring(0, 1000);
        }
        RepairLog logEntry = new RepairLog();
        logEntry.setReportId(report.getId());
        logEntry.setActorUserId(userId);
        logEntry.setNote("[KHÔNG XÁC NHẬN SỰ CỐ] " + reply);
        Long logId = repairLogRepository.save(logEntry).getId();
        if (attachments != null && !attachments.isEmpty()) {
            attachmentService.attach(
                    report, AttachmentStage.INSPECTION, attachments, userId, logId, rules.reportPhotosPerRequestStaff());
        }
        String previousStatus = report.getStatus();
        report.setStatus(REPORT_REJECTED);
        report.setResolvedByUserId(userId);
        report.setResolvedAt(LocalDateTime.now());
        LockerReport saved = reportRepository.save(report);
        restoreAssetsAfterClose(saved);
        audit(reportEntry("REPORT_REJECTED", saved)
                .change(previousStatus, REPORT_REJECTED)
                .note(reply), userId, rolesHeader);
        if (saved.getBoxId() != null) {
            boxRepository.findById(saved.getBoxId()).ifPresent(box -> publishLockerLayoutUpdated(
                    box.getLockerId(), box.getId(), box.getBoxNumber(), box.getStatus(),
                    "Ô #" + box.getBoxNumber() + " được KTV kiểm tra: không có sự cố"));
        }
        if (saved.getOrderId() != null && !hasOtherOpenReportForOrder(saved)) {
            notifyBoxIncidentResolved(saved.getOrderId(), "KTV kiểm tra RPT-" + saved.getId() + ": không xác nhận sự cố");
        }
        publishReportNotification(saved, DomainEventNames.LOCKER_REPORT_RESOLVED,
                "đã được KTV kiểm tra nhưng không xác nhận sự cố. Phản hồi: " + reply);
        return toReport(saved);
    }

    /// Ô chờ KTV kiểm tra quá [LockerRules#pendingCheckHoldHours] giờ mà chưa ai tới: trả ô về hoạt động để
    /// không treo ô mãi; phiếu vẫn mở (KTV vẫn phải kiểm tra). 0 giờ = không tự gỡ. Trả số ô đã gỡ.
    @Transactional
    public int releaseStalePendingChecks() {
        int hours = rules.pendingCheckHoldHours();
        if (hours <= 0) {
            return 0;
        }
        LocalDateTime cutoff = LocalDateTime.now().minusHours(hours);
        int released = 0;
        for (LockerBox box : boxRepository.findByStatusAndActiveTrueOrderByLockerIdAscBoxNumberAsc(PENDING_CHECK)) {
            Optional<LockerReport> open =
                    reportRepository.findFirstByBoxIdAndStatusInOrderByCreatedAtDesc(box.getId(), OPEN_REPORT_STATUSES);
            if (open.isPresent() && open.get().getCreatedAt() != null && open.get().getCreatedAt().isAfter(cutoff)) {
                continue;
            }
            restoreBox(box);
            open.ifPresent(report -> {
                RepairLog logEntry = new RepairLog();
                logEntry.setReportId(report.getId());
                logEntry.setNote("[TỰ GỠ GIỮ Ô] Quá " + hours + " giờ chưa có KTV kiểm tra — ô #" + box.getBoxNumber()
                        + " trở lại hoạt động, phiếu vẫn chờ KTV xử lý");
                repairLogRepository.save(logEntry);
            });
            publishLockerLayoutUpdated(box.getLockerId(), box.getId(), box.getBoxNumber(), box.getStatus(),
                    "Ô #" + box.getBoxNumber() + " chờ kiểm tra quá " + hours + " giờ, đã trở lại hoạt động");
            released++;
        }
        return released;
    }

    private void attachIncidentPhotos(
            LockerReport report, BoxIncidentResolutionRequest request, Long userId, Long logId) {
        attachmentService.attach(
                report, AttachmentStage.INSPECTION, request.attachments(), userId, logId, rules.reportPhotosPerRequestStaff());
        if (request.progressAttachments() != null && !request.progressAttachments().isEmpty()) {
            attachmentService.attach(
                    report, AttachmentStage.PROGRESS, request.progressAttachments(), userId, logId, rules.reportPhotosPerRequestStaff());
        }
    }

    @Transactional
    public CellResponse assignArucoMarker(Long boxId, String actorUserId) {
        LockerBox box = findBox(boxId);
        if (!CellType.DRONE.equalsIgnoreCase(box.getCellType())) {
            throw new BusinessException("BOX_NOT_DRONE_COMPATIBLE", "Chỉ ô tủ dành cho Drone mới có thể gán mã ArUco");
        }
        String dict = StringUtils.hasText(box.getArucoDictionary()) ? box.getArucoDictionary() : "DICT_4X4_50";
        if (!"DICT_4X4_50".equals(dict)) {
            dict = "DICT_4X4_50";
        }

        List<LockerBox> existing = boxRepository.findByArucoDictionaryAndArucoMarkerIdIsNotNull(dict);
        Set<Integer> usedIds = new HashSet<>();
        for (LockerBox b : existing) {
            if (!b.getId().equals(box.getId()) && b.getArucoMarkerId() != null) {
                usedIds.add(b.getArucoMarkerId());
            }
        }

        // DICT_4X4_50 has IDs 0 through 49
        int allocatedId = -1;
        for (int i = 0; i < 50; i++) {
            if (!usedIds.contains(i)) {
                allocatedId = i;
                break;
            }
        }

        if (allocatedId < 0) {
            throw new BusinessException("ARUCO_DICTIONARY_EXHAUSTED", "Tất cả 50 mã ArUco trong từ điển DICT_4X4_50 đã được sử dụng");
        }

        box.setArucoDictionary(dict);
        box.setArucoMarkerId(allocatedId);
        box.setArucoMarkerSizeCm(new BigDecimal("8.00"));
        box.setArucoAssignedAt(LocalDateTime.now());
        box.setArucoAssignedBy(actorUserId != null ? actorUserId : "ADMIN");

        LockerBox saved = boxRepository.save(box);
        log.info("Assigned ArUco marker {} (dict: {}) to box {} (locker {}) by {}",
                allocatedId, dict, boxId, box.getLockerId(), actorUserId);
        return toCell(saved);
    }

    @Transactional
    public CellResponse unassignArucoMarker(Long boxId) {
        LockerBox box = findBox(boxId);
        box.setArucoMarkerId(null);
        box.setArucoAssignedAt(null);
        box.setArucoAssignedBy(null);
        LockerBox saved = boxRepository.save(box);
        log.info("Unassigned ArUco marker from box {} (locker {})", boxId, box.getLockerId());
        return toCell(saved);
    }

}
