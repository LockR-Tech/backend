package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.dto.PageResponse;
import com.huynqb.laundrylocker.common.dto.UserSummary;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.common.exception.NotFoundException;
import com.huynqb.laundrylocker.order.dto.DroneDeliveryOrderResponse;
import com.huynqb.laundrylocker.order.dto.DroneJourneyEventResponse;
import com.huynqb.laundrylocker.order.dto.DroneLockerPointResponse;
import com.huynqb.laundrylocker.order.dto.admin.BoxInfo;
import com.huynqb.laundrylocker.order.dto.DroneTelemetryFrame;
import com.huynqb.laundrylocker.order.dto.admin.LockerInfo;
import com.huynqb.laundrylocker.order.dto.admin.OrderPaymentSummary;
import com.huynqb.laundrylocker.order.model.DroneMission;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.model.OrderStatusHistory;
import com.huynqb.laundrylocker.order.dto.DroneContactView;
import com.huynqb.laundrylocker.order.dto.DroneIncidentLinkView;
import com.huynqb.laundrylocker.order.dto.DroneLoadingCheckView;
import com.huynqb.laundrylocker.order.dto.DronePickupView;
import com.huynqb.laundrylocker.order.dto.DroneReturnView;
import com.huynqb.laundrylocker.order.model.DroneFailureReasons;
import com.huynqb.laundrylocker.order.model.DronePickup;
import com.huynqb.laundrylocker.order.model.DronePickupAnomalies;
import com.huynqb.laundrylocker.order.repository.DroneMissionRepository;
import com.huynqb.laundrylocker.order.repository.DronePickupRepository;
import com.huynqb.laundrylocker.order.settings.OrderRules;
import com.huynqb.laundrylocker.order.repository.LockerOrderRepository;
import com.huynqb.laundrylocker.order.repository.OrderStatusHistoryRepository;
import com.huynqb.laundrylocker.order.service.AdminReferenceResolver.Lookup;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Read-model duy nhất cho màn theo dõi của khách, điều phối viên và admin. */
@Service
@RequiredArgsConstructor
public class DroneDeliveryQueryService {

    private static final List<String> TERMINAL_ORDER_STATUSES = List.of("COMPLETED", "CANCELED", "EXPIRED");
    private static final Set<String> PAID_PAYMENT_STATUSES = Set.of("PAID", "REFUND_PENDING", "REFUNDED");
    static final String DROP_REPORTED = "DROP_REPORTED";

    private final LockerOrderRepository orderRepository;
    private final DroneMissionRepository missionRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final AdminReferenceResolver references;
    private final DroneTelemetryRegistry telemetry;
    private final DronePickupRepository pickupRepository;
    private final OrderRules rules;

    public DroneDeliveryOrderResponse get(Long orderId, Long userId) {
        LockerOrder order = requireDroneOrder(orderId);
        boolean directParty = userId != null && (userId.equals(order.getUserId())
                || userId.equals(order.getReceiverUserId())
                || userId.equals(order.getReceiverId()));
        boolean phoneReceiver = false;
        if (!directParty && userId != null && order.getReceiverPhone() != null) {
            UserSummary viewer = references.users(List.of(userId)).get(userId);
            phoneReceiver = viewer != null && PhoneNumbers.sameNumber(order.getReceiverPhone(), viewer.phoneNumber());
        }
        if (!directParty && !phoneReceiver) {
            throw new BusinessException("ORDER_FORBIDDEN", "Order does not belong to user");
        }
        // Mã lấy hàng chỉ dành cho người gửi: họ đọc cho KTV khi giao kiện. Chặng drone bay về (F1-G21): khách chỉ
        // thấy drone đang bay về / đã về trạm để vẽ bản đồ, không thấy hạn, người xác nhận, pin.
        return buildAll(List.of(row(order)), userId.equals(order.getUserId()), false).get(0);
    }

    public DroneDeliveryOrderResponse getForTechnician(Long orderId, Long userId) {
        LockerOrder order = requireDroneOrder(orderId);
        Row row = row(order);
        if (!visibleToTechnician(row, userId)) {
            throw new BusinessException("DRONE_MISSION_NOT_ASSIGNED_TO_USER",
                    "Only the drone technician handling this order may view its detail");
        }
        return buildAll(List.of(row)).get(0);
    }

    /// Đơn bị một phiếu sự cố chặn hoặc đã kết thúc vì phiếu đó — cho KTV sự cố và admin.
    public List<DroneDeliveryOrderResponse> byTicket(Long ticketId) {
        return buildAll(orderRepository.findDroneOrdersByTicket(ticketId).stream().map(this::row).toList());
    }

    public DroneDeliveryOrderResponse getForAdmin(Long orderId) {
        return build(requireDroneOrder(orderId));
    }

    /** Nhiệm vụ chưa kết thúc, mới nhất trước. KTV chỉ thấy hàng chờ và nhiệm vụ của mình. */
    public List<DroneDeliveryOrderResponse> operations(String deliveryStage, Long userId, boolean admin) {
        return operations(deliveryStage, userId, admin, false);
    }

    /**
     * Như trên; {@code includeFinished} trả thêm đơn đã hoàn tất/huỷ/quá hạn để admin
     * xem lại hành trình. Luôn sắp theo lần cập nhật gần nhất — đơn vừa đổi chặng lên đầu.
     */
    public List<DroneDeliveryOrderResponse> operations(
            String deliveryStage, Long userId, boolean admin, boolean includeFinished) {
        return operations(deliveryStage, userId, admin, includeFinished, null);
    }

    /// Như trên; {@code droneUnitId} khác null ⇒ chỉ giữ đơn có nhiệm vụ bay gán drone đó
    /// (đơn chưa có nhiệm vụ/chưa gán drone bị loại).
    public List<DroneDeliveryOrderResponse> operations(
            String deliveryStage, Long userId, boolean admin, boolean includeFinished, Long droneUnitId) {
        List<LockerOrder> orders = includeFinished
                ? orderRepository.findByTypeOrderByUpdatedAtDesc("DRONE_DELIVERY")
                : orderRepository.findByTypeAndStatusNotInOrderByUpdatedAtDesc("DRONE_DELIVERY", TERMINAL_ORDER_STATUSES);
        if (!includeFinished) {
            // Đơn đã đóng nhưng kiện còn chờ trả cho người gửi vẫn là việc phải làm của đội bay.
            orders = new ArrayList<>(orders);
            orders.addAll(orderRepository
                    .findByTypeAndStatusAndParcelDroppedAtIsNotNullAndParcelReturnedAtIsNull(
                            "DRONE_DELIVERY", "CANCELED"));
            // Người nhận đã lấy hàng (đơn xong) mà drone chưa được xác nhận về trạm: vẫn là việc của đội bay (F1-G19).
            Set<Long> listed = orders.stream().map(LockerOrder::getId).collect(Collectors.toSet());
            Set<Long> returning = missionRepository.findByReturnStatusIn(DroneReturnFlightService.PENDING).stream()
                    .map(DroneMission::getOrderId)
                    .filter(id -> id != null && !listed.contains(id))
                    .collect(Collectors.toSet());
            if (!returning.isEmpty()) {
                orders.addAll(orderRepository.findAllById(returning));
                orders.sort(Comparator.comparing(LockerOrder::getUpdatedAt, Comparator.nullsLast(Comparator.reverseOrder())));
            }
        }
        List<Row> rows = orders.stream()
                .filter(order -> !StringUtils.hasText(deliveryStage)
                        || deliveryStage.equalsIgnoreCase(order.getDeliveryStage()))
                // Đơn đã báo rơi kiện không còn là chuyến đang chạy: theo dõi ở danh sách sự cố
                // (/api/drone-technician/drone-incidents). Lọc đúng deliveryStage=DROP_REPORTED vẫn lấy được.
                .filter(order -> includeFinished
                        || StringUtils.hasText(deliveryStage)
                        || !DROP_REPORTED.equalsIgnoreCase(order.getDeliveryStage()))
                .map(this::row)
                .filter(row -> admin || visibleToTechnician(row, userId))
                .filter(row -> droneUnitId == null
                        || (row.mission() != null && droneUnitId.equals(row.mission().getDroneUnitId())))
                .toList();
        return buildAll(rows);
    }

    static final int MAX_HISTORY_PAGE_SIZE = 50;

    /**
     * Đơn đã kết thúc (hoàn tất / huỷ / quá hạn) mà KTV từng phụ trách — cùng điều kiện với chi tiết đơn của KTV
     * (nhiệm vụ bay họ nhận, hoặc việc lấy hàng tận nhà họ nhận khi đơn chưa có nhiệm vụ bay). Mới cập nhật trước,
     * phân trang (F3-G19).
     */
    public PageResponse<DroneDeliveryOrderResponse> finishedForTechnician(Long userId, int page, int size) {
        int safeSize = Math.max(1, Math.min(size, MAX_HISTORY_PAGE_SIZE));
        int safePage = Math.max(0, page);
        Set<Long> orderIds = new LinkedHashSet<>();
        if (userId != null) {
            missionRepository.findByAssignedByUserId(userId).forEach(m -> orderIds.add(m.getOrderId()));
            pickupRepository.findByTechnicianId(userId).forEach(p -> orderIds.add(p.getOrderId()));
        }
        orderIds.remove(null);
        if (orderIds.isEmpty()) {
            return new PageResponse<>(List.of(), safePage, safeSize, 0, 0);
        }
        Map<Long, DroneMission> missions = missionRepository.findByOrderIdIn(orderIds).stream()
                .collect(Collectors.toMap(DroneMission::getOrderId, Function.identity(), (a, b) -> a));
        Map<Long, DronePickup> pickups = pickupRepository.findByOrderIdIn(orderIds).stream()
                .collect(Collectors.toMap(DronePickup::getOrderId, Function.identity(), (a, b) -> a));
        List<Row> rows = orderRepository.findAllById(orderIds).stream()
                .filter(order -> "DRONE_DELIVERY".equals(order.getType())
                        && TERMINAL_ORDER_STATUSES.contains(order.getStatus()))
                .map(order -> new Row(order, missions.get(order.getId()), pickups.get(order.getId())))
                .filter(row -> visibleToTechnician(row, userId))
                .sorted(Comparator.comparing((Row row) -> row.order().getUpdatedAt(),
                                Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(row -> row.order().getId(), Comparator.reverseOrder()))
                .toList();
        int from = Math.min(rows.size(), safePage * safeSize);
        int to = Math.min(rows.size(), from + safeSize);
        int totalPages = (rows.size() + safeSize - 1) / safeSize;
        return new PageResponse<>(buildAll(rows.subList(from, to)), safePage, safeSize, rows.size(), totalPages);
    }

    private LockerOrder requireDroneOrder(Long orderId) {
        LockerOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new NotFoundException("Order", orderId));
        if (!"DRONE_DELIVERY".equals(order.getType())) {
            throw new BusinessException("DRONE_ORDER_REQUIRED", "Order is not a drone delivery order");
        }
        return order;
    }

    private DroneDeliveryOrderResponse build(LockerOrder order) {
        return buildAll(List.of(row(order))).get(0);
    }

    private Row row(LockerOrder order) {
        return new Row(
                order,
                missionRepository.findByOrderId(order.getId()).orElse(null),
                pickupRepository.findByOrderId(order.getId()).orElse(null));
    }

    /**
     * KTV drone chỉ thấy việc của mình: đơn họ đang được mời/đã nhận lấy hàng/đã lấy, nhiệm vụ bay
     * họ phụ trách, hoặc đơn giao lại từ sự cố được giao cho chính họ. Đơn không có điểm lấy hàng
     * và chưa gán cho ai (`staffId == null`) thì vẫn là hàng chờ chung như cũ.
     */
    private static boolean visibleToTechnician(Row row, Long userId) {
        if (row.mission() != null) {
            return Objects.equals(userId, row.mission().getAssignedByUserId());
        }
        DronePickup pickup = row.pickup();
        if (pickup != null) {
            return Objects.equals(userId, pickup.getTechnicianId())
                    && !DronePickup.SEARCHING.equals(pickup.getStatus())
                    && !DronePickup.CANCELED.equals(pickup.getStatus());
        }
        if (row.order().getPickupLatitude() == null) {
            return row.order().getStaffId() == null || Objects.equals(userId, row.order().getStaffId());
        }
        return false;
    }

    /// Tra tủ, ô và người dùng một lần cho cả danh sách (không gọi Feign theo từng đơn).
    /// Tra cứu lỗi thì các field tên để null, màn theo dõi vẫn hiện được chặng và mốc giờ.
    private List<DroneDeliveryOrderResponse> buildAll(List<Row> rows) {
        return buildAll(rows, false, true);
    }

    private List<DroneDeliveryOrderResponse> buildAll(List<Row> rows, boolean revealPickupCode, boolean staffView) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Set<Long> lockerIds = new HashSet<>();
        Set<Long> boxIds = new HashSet<>();
        Set<Long> userIds = new HashSet<>();
        Set<Long> paidOrderIds = new HashSet<>();
        List<List<OrderStatusHistory>> histories = new ArrayList<>(rows.size());
        for (Row row : rows) {
            LockerOrder order = row.order();
            DroneMission mission = row.mission();
            // Chỉ đơn đã trả (hoặc đã hoàn) mới có mã giao dịch — không hỏi payment-service cho đơn chưa trả.
            if (PAID_PAYMENT_STATUSES.contains(order.getPaymentStatus())) {
                paidOrderIds.add(order.getId());
            }
            lockerIds.add(sourceLockerId(order, mission));
            lockerIds.add(destinationLockerId(order));
            boxIds.add(boxId(order));
            boxIds.add(order.getSourceBoxId());
            userIds.add(order.getUserId());
            userIds.add(receiverUserId(order));
            if (mission != null) {
                userIds.add(mission.getAssignedByUserId());
                userIds.add(mission.getLoadedByUserId());
                userIds.add(mission.getDepositedByUserId());
                userIds.add(mission.getWeightMismatchApprovedBy());
                userIds.add(mission.getReturnedByUserId());
                lockerIds.add(mission.getReturnStationId());
            }
            if (row.pickup() != null) {
                userIds.add(row.pickup().getTechnicianId());
            }
            List<OrderStatusHistory> history =
                    historyRepository.findByOrderIdOrderByCreatedAtDescIdDesc(order.getId());
            history.forEach(h -> userIds.add(h.getChangedByUserId()));
            histories.add(history);
        }
        Lookup<LockerInfo> lockers = references.lockers(lockerIds);
        Lookup<BoxInfo> boxes = references.boxes(boxIds);
        Lookup<UserSummary> users = references.users(userIds);
        Lookup<OrderPaymentSummary> payments = references.paymentSummaries(paidOrderIds);

        List<DroneDeliveryOrderResponse> result = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            result.add(toResponse(
                    rows.get(i), histories.get(i), lockers, boxes, users, payments, revealPickupCode, staffView));
        }
        return result;
    }

    private DroneDeliveryOrderResponse toResponse(
            Row row,
            List<OrderStatusHistory> history,
            Lookup<LockerInfo> lockers,
            Lookup<BoxInfo> boxes,
            Lookup<UserSummary> users,
            Lookup<OrderPaymentSummary> payments,
            boolean revealPickupCode,
            boolean staffView) {
        LockerOrder order = row.order();
        DroneMission mission = row.mission();
        OrderPaymentSummary payment = payments == null ? null : payments.get(order.getId());
        Long sourceId = sourceLockerId(order, mission);
        Long destinationId = destinationLockerId(order);
        Long boxId = boxId(order);
        Long receiverUserId = receiverUserId(order);
        BoxInfo box = boxes.get(boxId);
        BoxInfo sourceBox = boxes.get(order.getSourceBoxId());
        UserSummary customer = users.get(order.getUserId());
        UserSummary receiver = users.get(receiverUserId);
        List<DroneJourneyEventResponse> events = journeyEvents(history, users);
        double[] position = currentPosition(order, mission, lockers.get(sourceId), lockers.get(destinationId),
                mission == null ? null : lockers.get(returnStationId(order, mission)));

        return new DroneDeliveryOrderResponse(
                order.getId(), order.getOrderCode(), order.getUserId(), receiverUserId,
                destinationId, boxId,
                order.getType(), order.getStatus(), order.getDeliveryStage(), order.getPaymentStatus(),
                order.getParcelWeightGrams(), order.getDescription(), order.getTotalPrice(),
                order.getCreatedAt(), order.getUpdatedAt(), order.getFulfillmentMode(),
                mission == null ? null : mission.getId(),
                mission == null ? null : mission.getStatus(),
                mission == null ? null : mission.getDroneUnitId(),
                mission == null ? null : mission.getDroneCode(),
                sourceId, etaMinutes(order.getDeliveryStage()),
                mission == null ? null : mission.getAssignedByUserId(),
                mission == null ? null : mission.getPayloadWeightGrams(),
                mission == null ? null : mission.getSealCode(),
                mission == null ? null : mission.getLoadedByUserId(),
                mission == null ? null : mission.getLoadedAt(),
                mission == null ? null : mission.getReadyToLaunchAt(),
                mission == null ? null : mission.getLaunchingAt(),
                mission == null ? null : mission.getCreatedAt(),
                mission == null ? null : mission.getUpdatedAt(),
                order.getPaidAt(), order.getPickupDeadline(), order.getCompletedAt(),
                point(lockers.get(sourceId)), point(lockers.get(destinationId)), events,
                box == null ? null : box.boxNumber(),
                name(customer),
                customer == null ? null : customer.phoneNumber(),
                StringUtils.hasText(order.getReceiverName()) ? order.getReceiverName() : name(receiver),
                StringUtils.hasText(order.getReceiverPhone())
                        ? order.getReceiverPhone()
                        : receiver == null ? null : receiver.phoneNumber(),
                mission == null ? null : name(users.get(mission.getAssignedByUserId())),
                mission == null ? null : name(users.get(mission.getLoadedByUserId())),
                mission == null ? null : mission.getLoadingNote(),
                // Checklist chỉ có nghĩa sau khi đã xác nhận nạp hàng.
                mission == null || mission.getLoadedAt() == null ? null : mission.isParcelMatched(),
                mission == null || mission.getLoadedAt() == null ? null : mission.isPayloadSecured(),
                mission == null || mission.getLoadedAt() == null ? null : mission.isCompartmentLocked(),
                order.getCancelReason(),
                "CANCELED".equals(order.getStatus()) ? order.getStaffNote() : null,
                order.getSourceBoxId(),
                sourceBox == null ? null : sourceBox.boxNumber(),
                payment == null ? null : payment.lastPaidMethod(),
                payment == null ? null : payment.lastPaidReference(),
                payment == null ? null : payment.lastPaidTransactionId(),
                mission == null ? null : mission.getWeightSurcharge(),
                amountDue(order),
                liveTracking(order, mission),
                position == null ? null : position[0],
                position == null ? null : position[1],
                order.getParcelLengthCm(), order.getParcelWidthCm(), order.getParcelHeightCm(),
                order.getParcelCategory(), order.getParcelDeclaredValue(), order.getParcelFragile(),
                order.getRouteDistanceMeters(),
                order.getParcelDroppedAt(),
                DroneParcelCustody.returnPending(order, mission),
                DroneParcelCustody.returnPending(order, mission) ? DroneParcelCustody.heldAt(order, mission) : null,
                order.getParcelReturnedAt(), order.getParcelReturnNote(),
                mission == null ? null : mission.getBatteryPercentAtLaunch(),
                mission == null ? null : mission.getLandedAt(),
                mission == null ? null : mission.getDepositedAt(),
                mission == null ? null : name(users.get(mission.getDepositedByUserId())),
                mission == null ? null : mission.getEndedAt(),
                mission == null ? null : mission.getFailedStage(),
                pickupView(order, row.pickup(), users, revealPickupCode),
                new DroneContactView(
                        StringUtils.hasText(order.getSenderName()) ? order.getSenderName() : name(customer),
                        StringUtils.hasText(order.getSenderPhone())
                                ? order.getSenderPhone()
                                : customer == null ? null : customer.phoneNumber(),
                        StringUtils.hasText(order.getSenderEmail())
                                ? order.getSenderEmail()
                                : customer == null ? null : customer.email()),
                order.getReceiverEmail(),
                blockView(order),
                failureView(order),
                order.getOriginalPrice(),
                order.getDiscount(),
                order.getPromotionCode(),
                order.getPointsUsed(),
                order.getPointsDiscount(),
                loadingCheckView(mission, row.pickup(), users),
                staffView ? returnView(order, mission, lockers, users) : customerReturnView(order, mission, lockers),
                staffView && order.getSourceBoxId() != null && "AWAITING_DISPATCH".equals(order.getStatus())
                        ? order.getPinCode() : null);
    }

    /// F1-G21 — khách thấy drone đang bay về / đã về trạm (để bản đồ vẽ chặng về), không thấy việc nội bộ của đội
    /// bay: hạn về, quá hạn (vẫn là "đang bay về"), người xác nhận, pin, ghi chú. Chặng về đã đóng ⇒ không hiện.
    private DroneReturnView customerReturnView(LockerOrder order, DroneMission mission, Lookup<LockerInfo> lockers) {
        if (mission == null || mission.getReturnStatus() == null
                || DroneReturnFlightService.CLOSED.equals(mission.getReturnStatus())) {
            return null;
        }
        Long stationId = returnStationId(order, mission);
        LockerInfo station = lockers.get(stationId);
        boolean pending = DroneReturnFlightService.isPending(mission.getReturnStatus());
        return new DroneReturnView(
                pending ? DroneReturnFlightService.RETURNING : mission.getReturnStatus(),
                false,
                stationId,
                station == null ? null : station.name(),
                station == null ? null : station.latitude(),
                station == null ? null : station.longitude(),
                mission.getReturnStartedAt(),
                null, null,
                mission.getReturnedAt(),
                null, null, null, null, null,
                null, null, null);
    }

    /// Trạm drone bay về; nhiệm vụ cũ chưa ghi thì là tủ gửi.
    private static Long returnStationId(LockerOrder order, DroneMission mission) {
        return mission.getReturnStationId() != null ? mission.getReturnStationId() : sourceLockerId(order, mission);
    }

    /// F1-G19 — chặng drone bay về trạm; null khi nhiệm vụ chưa thả hàng hoặc giao trước khi có bước này.
    private DroneReturnView returnView(
            LockerOrder order, DroneMission mission, Lookup<LockerInfo> lockers, Lookup<UserSummary> users) {
        if (mission == null || mission.getReturnStatus() == null) {
            return null;
        }
        LockerInfo station = lockers.get(returnStationId(order, mission));
        int timeout = rules.droneReturnTimeoutMinutes();
        DroneTelemetryRegistry.LiveBattery live = DroneReturnFlightService.isPending(mission.getReturnStatus())
                ? telemetry.liveBattery(mission.getDroneCode()).orElse(null)
                : null;
        return new DroneReturnView(
                mission.getReturnStatus(),
                DroneReturnFlightService.isPending(mission.getReturnStatus()),
                mission.getReturnStationId(),
                station == null ? null : station.name(),
                station == null ? null : station.latitude(),
                station == null ? null : station.longitude(),
                mission.getReturnStartedAt(),
                timeout <= 0 || mission.getReturnStartedAt() == null
                        ? null : mission.getReturnStartedAt().plusMinutes(timeout),
                mission.getReturnOverdueAt(),
                mission.getReturnedAt(),
                mission.getReturnedByUserId(),
                name(users.get(mission.getReturnedByUserId())),
                mission.getReturnConfirmSource(),
                mission.getReturnBatteryPercent(),
                mission.getReturnNote(),
                live == null ? null : live.percent(),
                live == null ? null : live.source(),
                live == null ? null : DroneReturnFlightService.toLocalTime(live.receivedAtMs()));
    }

    /// Hành trình cho khách, điều phối viên và admin: mọi dòng lịch sử (mới nhất trước) kèm người
    /// thao tác và ghi chú.
    static List<DroneJourneyEventResponse> journeyEvents(List<OrderStatusHistory> newestFirst, Lookup<UserSummary> users) {
        return newestFirst.stream()
                .map(h -> new DroneJourneyEventResponse(
                        h.getId(), h.getOldStatus(), h.getNewStatus(), h.getChangedByUserId(),
                        name(users.get(h.getChangedByUserId())), h.getNote(), h.getCreatedAt(),
                        h.getLatitude(), h.getLongitude(), h.getLocationSource()))
                .toList();
    }

    /// Hành trình cho người nhận/người lấy hộ: chỉ các lần thật sự đổi chặng (bỏ dòng ghi chú cũ = mới),
    /// không có người thao tác và ghi chú nội bộ của đội bay. Toạ độ chỉ giữ khi kiện ở trạm, trên drone
    /// hoặc ở tủ — không lộ điểm lấy hàng của người gửi hay vị trí KTV. Thứ tự giữ như `newestFirst`.
    /// Dòng chặng drone bay về không phải chặng của kiện (bản đồ đã vẽ drone bay về) ⇒ bỏ.
    static List<DroneJourneyEventResponse> stageChanges(List<OrderStatusHistory> newestFirst) {
        return newestFirst.stream()
                .filter(h -> h.getNewStatus() != null && !Objects.equals(h.getOldStatus(), h.getNewStatus()))
                .filter(h -> !DroneReturnFlightService.HISTORY_STAGE.equals(h.getNewStatus()))
                .map(h -> new DroneJourneyEventResponse(
                        h.getId(), h.getOldStatus(), h.getNewStatus(), null, null, null, h.getCreatedAt(),
                        sharedLocation(h) ? h.getLatitude() : null, sharedLocation(h) ? h.getLongitude() : null,
                        sharedLocation(h) ? h.getLocationSource() : null))
                .toList();
    }

    static boolean sharedLocation(OrderStatusHistory h) {
        return h.getLocationSource() != null
                && !OrderHistoryLocator.PICKUP_ADDRESS.equals(h.getLocationSource())
                && !OrderHistoryLocator.TECHNICIAN.equals(h.getLocationSource());
    }

    private DronePickupView pickupView(
            LockerOrder order, DronePickup pickup, Lookup<UserSummary> users, boolean revealPickupCode) {
        if (order.getPickupLatitude() == null && pickup == null) {
            return null;
        }
        UserSummary technician = pickup == null ? null : users.get(pickup.getTechnicianId());
        return new DronePickupView(
                pickup == null ? null : pickup.getStatus(),
                order.getPickupAddress(),
                order.getPickupLatitude(),
                order.getPickupLongitude(),
                order.getPickupNote(),
                order.getPickupDistanceMeters(),
                pickup == null ? null : pickup.getTechnicianId(),
                name(technician),
                technician == null ? null : technician.phoneNumber(),
                pickup == null ? null : pickup.getTechnicianDistanceMeters(),
                pickup == null ? null : pickup.getOfferedAt(),
                pickup == null ? null : pickup.getOfferExpiresAt(),
                pickup == null ? null : pickup.getAcceptedAt(),
                pickup == null ? null : pickup.getPickedUpAt(),
                pickup != null && revealPickupCode ? pickup.getPickupCode() : null,
                pickup == null ? null : pickup.getFailureReason(),
                pickup == null ? null : pickup.getFailureNote(),
                pickup == null ? null : pickup.getPickupNote(),
                pickup == null ? null : pickup.getPickupPhotoUrl(),
                pickup == null ? null : pickup.getPickupPhotoCapturedAt(),
                pickup == null ? null : pickup.getWeighedGrams(),
                pickup == null ? null : pickup.getWeighedAt(),
                pickup == null ? null : pickup.getWeighCount(),
                pickup == null ? null : pickup.getScalePhotoUrl(),
                pickup == null ? null : pickup.getWeightSurcharge(),
                pickup == null ? null : pickup.getSignerName(),
                pickup == null ? null : pickup.getSignatureUrl(),
                pickup == null ? List.of() : DronePickupAnomalies.split(pickup.getAnomalies()));
    }

    /// Kiểm hàng ở trạm (F1-G15); null khi chưa có chuyến bay hoặc chưa có gì để hiện.
    private DroneLoadingCheckView loadingCheckView(
            DroneMission mission, DronePickup pickup, Lookup<UserSummary> users) {
        Integer homeGrams = pickup == null ? null : pickup.getWeighedGrams();
        if (mission == null) {
            return null;
        }
        boolean nothing = homeGrams == null
                && mission.getLoadingPhotoUrl() == null
                && mission.getOperatorNote() == null
                && mission.getWeightMismatchGrams() == null;
        if (nothing) {
            return null;
        }
        return new DroneLoadingCheckView(
                homeGrams,
                mission.getLoadedAt() == null ? null : mission.getPayloadWeightGrams(),
                mission.getWeightMismatchGrams(),
                mission.getWeightMismatchGrams() != null && mission.getWeightMismatchApprovedAt() == null,
                mission.getWeightMismatchApprovedAt(),
                name(users.get(mission.getWeightMismatchApprovedBy())),
                mission.getWeightMismatchNote(),
                mission.getLoadingPhotoUrl(),
                mission.getLoadingPhotoCapturedAt(),
                mission.getOperatorNote());
    }

    private DroneIncidentLinkView blockView(LockerOrder order) {
        if (order.getDeliveryBlockReason() == null) {
            return null;
        }
        int timeout = rules.droneBlockedTimeoutMinutes();
        boolean inFlight = DroneMissionProgressService.IN_FLIGHT_STAGES.contains(order.getDeliveryStage());
        return new DroneIncidentLinkView(
                order.getDeliveryBlockReason(),
                DroneFailureReasons.label(order.getDeliveryBlockReason()),
                order.getDeliveryBlockTicketId(),
                order.getDeliveryBlockNote(),
                order.getDeliveryBlockedAt(),
                // Drone đang bay thì đơn không tự đóng.
                inFlight || timeout <= 0 || order.getDeliveryBlockedAt() == null
                        ? null
                        : order.getDeliveryBlockedAt().plusMinutes(timeout));
    }

    private static DroneIncidentLinkView failureView(LockerOrder order) {
        if (order.getFailureReason() == null) {
            return null;
        }
        return new DroneIncidentLinkView(
                order.getFailureReason(),
                DroneFailureReasons.label(order.getFailureReason()),
                order.getFailureTicketId(),
                "CANCELED".equals(order.getStatus()) ? order.getStaffNote() : null,
                order.getFailedAt(),
                null);
    }

    /// Vị trí drone hiện tại cho khách, admin và KTV — cùng số với luồng STOMP `/topic/deliveries/{id}/position`:
    /// drone thật còn gửi telemetry có GPS ⇒ toạ độ telemetry mới nhất; đơn DEMO đang bay ⇒ điểm nội suy đang phát;
    /// kiện đã vào ô ⇒ toạ độ tủ nhận. Chưa cất cánh, hoặc drone thật mất tín hiệu ⇒ null (không đoán).
    /// F1-G21 — sau khi thả hàng drone bay về trạm: telemetry nếu còn số đo, không thì ước theo thời gian
    /// ({@link DronePositionBroadcaster#returnPoint}); đã xác nhận về ⇒ toạ độ trạm (drone đậu ở tủ gửi).
    private double[] currentPosition(
            LockerOrder order, DroneMission mission, LockerInfo source, LockerInfo destination, LockerInfo station) {
        if (mission == null) {
            return null;
        }
        String status = mission.getStatus();
        if (DroneMissionProgressService.IN_FLIGHT_STAGES.contains(status)) {
            double[] live = livePosition(mission);
            if (live != null) {
                return live;
            }
            if ("DEMO".equalsIgnoreCase(order.getFulfillmentMode())) {
                return DronePositionBroadcaster.interpolate(status, mission.getUpdatedAt(), LocalDateTime.now(),
                        rules.droneDemoStageDelayMs(), coordinates(source), coordinates(destination));
            }
            return null;
        }
        if (!"DEPOSITED".equals(status)) {
            return null;
        }
        if (mission.getReturnStatus() == null) {
            return coordinates(destination);
        }
        if (DroneReturnFlightService.isPending(mission.getReturnStatus())) {
            double[] live = livePosition(mission);
            if (live != null) {
                return live;
            }
        }
        return DronePositionBroadcaster.returnPoint(order, mission, coordinates(destination), coordinates(station),
                LocalDateTime.now(), rules.droneDemoStageDelayMs());
    }

    /// Toạ độ telemetry mới nhất khi drone còn gửi số đo có GPS.
    private double[] livePosition(DroneMission mission) {
        if (mission.getDroneCode() == null || !telemetry.isLive(mission.getDroneCode())) {
            return null;
        }
        DroneTelemetryFrame frame = telemetry.latest(mission.getDroneCode()).orElse(null);
        return frame != null && frame.hasPosition() ? new double[] {frame.lat(), frame.lng()} : null;
    }

    private static double[] coordinates(LockerInfo locker) {
        return locker == null || locker.latitude() == null || locker.longitude() == null
                ? null
                : new double[] {locker.latitude(), locker.longitude()};
    }

    /// Có luồng vị trí trực tiếp (STOMP) cho đơn này không: drone đang bay đi, hoặc đang bay về trạm (F1-G21) —
    /// đơn DEMO do bộ giả lập phát, đơn thật khi drone còn gửi telemetry.
    private boolean liveTracking(LockerOrder order, DroneMission mission) {
        if (mission == null) {
            return false;
        }
        boolean flying = DroneMissionProgressService.IN_FLIGHT_STAGES.contains(mission.getStatus())
                || ("DEPOSITED".equals(mission.getStatus())
                        && DroneReturnFlightService.isPending(mission.getReturnStatus()));
        if (!flying) {
            return false;
        }
        return "DEMO".equalsIgnoreCase(order.getFulfillmentMode()) || telemetry.isLive(mission.getDroneCode());
    }

    private static BigDecimal amountDue(LockerOrder order) {
        BigDecimal total = order.getTotalPrice() == null ? BigDecimal.ZERO : order.getTotalPrice();
        BigDecimal paid = order.getPaidAmount() == null ? BigDecimal.ZERO : order.getPaidAmount();
        return total.subtract(paid).max(BigDecimal.ZERO);
    }

    private static Long sourceLockerId(LockerOrder order, DroneMission mission) {
        return mission != null && mission.getSourceLockerId() != null
                ? mission.getSourceLockerId() : order.getSourceLockerId();
    }

    private static Long destinationLockerId(LockerOrder order) {
        return order.getDestinationLockerId() != null ? order.getDestinationLockerId() : order.getLockerId();
    }

    private static Long boxId(LockerOrder order) {
        return order.getReservedBoxId() != null ? order.getReservedBoxId() : order.getSendBoxId();
    }

    private static Long receiverUserId(LockerOrder order) {
        return order.getReceiverUserId() != null ? order.getReceiverUserId() : order.getReceiverId();
    }

    private static String name(UserSummary user) {
        return user == null || !StringUtils.hasText(user.fullName()) ? null : user.fullName();
    }

    private DroneLockerPointResponse point(LockerInfo locker) {
        return locker == null ? null : new DroneLockerPointResponse(
                locker.id(), locker.code(), locker.name(), locker.address(),
                locker.latitude(), locker.longitude());
    }

    /// Phút ước tính tới tủ nhận theo chặng. null khi drone chưa phóng (chờ điều phối, đã nhận,
    /// đang nạp hàng): chưa biết bao giờ bay nên không hứa một con số.
    static Integer etaMinutes(String stage) {
        return switch (stage == null ? "" : stage.toUpperCase()) {
            case "LAUNCHING" -> 9;
            case "DEPARTED" -> 8;
            case "EN_ROUTE" -> 6;
            case "APPROACHING" -> 2;
            case "ARRIVED", "READY_FOR_PICKUP" -> 0;
            default -> null;
        };
    }

    private record Row(LockerOrder order, DroneMission mission, DronePickup pickup) {
    }
}
