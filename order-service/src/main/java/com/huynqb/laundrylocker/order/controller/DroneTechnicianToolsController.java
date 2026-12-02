package com.huynqb.laundrylocker.order.controller;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.common.dto.PageResponse;
import com.huynqb.laundrylocker.common.security.UserRoles;
import com.huynqb.laundrylocker.order.dto.DroneDeliveryOrderResponse;
import com.huynqb.laundrylocker.order.dto.DroneFlightControlViews;
import com.huynqb.laundrylocker.order.dto.DroneTechnicianViews;
import com.huynqb.laundrylocker.order.model.DroneLockerCommLog;
import com.huynqb.laundrylocker.order.service.DroneCommLogGroupService;
import com.huynqb.laundrylocker.order.service.DroneDeliveryQueryService;
import com.huynqb.laundrylocker.order.service.DroneDispatchSweeper;
import com.huynqb.laundrylocker.order.service.DroneTechnicianFlightService;
import com.huynqb.laundrylocker.order.service.DroneTechnicianStationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;

/// Công cụ chỉ-xem và lệnh dừng an toàn cho KTV drone (F3-G19). Gateway cho DRONE_TECHNICIAN (và ADMIN) tới
/// `/api/drone-technician/drone-orders/**`.
@Slf4j
@RestController
@RequestMapping("/api/drone-technician/drone-orders")
@RequiredArgsConstructor
public class DroneTechnicianToolsController {

    static final int DEFAULT_COMM_LOGS = 100;

    private final DroneDeliveryQueryService queryService;
    private final DroneTechnicianFlightService flightService;
    private final DroneTechnicianStationService stationService;
    private final DroneCommLogGroupService commLogGroups;
    private final DroneDispatchSweeper dispatchSweeper;

    /// Đơn đã xong (hoàn tất / huỷ / quá hạn) mà KTV từng phụ trách, mới cập nhật trước.
    @GetMapping("/history")
    public ApiResponse<PageResponse<DroneDeliveryOrderResponse>> history(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(queryService.finishedForTechnician(userId, page, size));
    }

    /// Các chuyến của một drone, mới nhất trước — chỉ KTV phụ trách drone (hoặc admin).
    @GetMapping("/drones/{droneUnitId}/flights")
    public ApiResponse<PageResponse<DroneTechnicianViews.FlightHistoryItem>> droneFlights(
            @PathVariable Long droneUnitId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestHeader("X-User-Id") Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        return ApiResponse.ok(flightService.flights(droneUnitId, userId, UserRoles.isAdmin(roles), page, size));
    }

    /// Nhật ký drone ↔ tủ của một đơn KTV đang / đã phụ trách, mới nhất trước (bỏ payload MQTT thô).
    @GetMapping("/{orderId}/comm-logs")
    public ApiResponse<List<DroneTechnicianViews.CommLogEntry>> commLogs(
            @PathVariable Long orderId,
            @RequestParam(required = false) Integer limit,
            @RequestHeader("X-User-Id") Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        if (UserRoles.isAdmin(roles)) {
            queryService.getForAdmin(orderId);
        } else {
            queryService.getForTechnician(orderId, userId);
        }
        int max = limit == null || limit <= 0 ? DEFAULT_COMM_LOGS : limit;
        return ApiResponse.ok(commLogGroups.logs("O" + orderId,
                        new DroneCommLogGroupService.Filter(null, null, null, null, null)).stream()
                .limit(max)
                .map(DroneTechnicianToolsController::entry)
                .toList());
    }

    /// Trạm KTV được tạm dừng bay và KTV có đang trong ca không.
    @GetMapping("/stations/mine")
    public ApiResponse<DroneTechnicianViews.MyStations> myStations(@RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(stationService.mine(userId));
    }

    /// KTV tạm dừng bay ở trạm mình đang trực. Chỉ dừng — mở lại ở trang Thời tiết & bay của admin.
    @PutMapping("/stations/{lockerId}/suspension")
    public ApiResponse<DroneFlightControlViews.StationSuspension> suspendStation(
            @PathVariable Long lockerId,
            @RequestBody(required = false) DroneTechnicianViews.SuspendStationRequest request,
            @RequestHeader("X-User-Id") Long userId) {
        var suspension = stationService.suspend(lockerId, request, userId);
        try {
            dispatchSweeper.reviewBlocksAt(LocalDateTime.now());
        } catch (RuntimeException ex) {
            log.warn("Immediate drone block review after a technician station stop failed: {}", ex.getMessage());
        }
        return ApiResponse.ok("DRONE_STATION_SUSPENDED", "Đã tạm dừng bay ở trạm", suspension);
    }

    private static DroneTechnicianViews.CommLogEntry entry(DroneLockerCommLog log) {
        return new DroneTechnicianViews.CommLogEntry(
                log.getId(), log.getTimestamp(), log.getEventType(), log.getDirection(), log.getSourceDevice(),
                log.getDestinationDevice(), log.getDroneId(), log.getLockerId(), log.getCompartmentId(),
                log.getMarkerId(), log.getPublishStatus(), log.getAckStatus(), log.getProcessingStatus(),
                log.getErrorCode(), log.getErrorMessage(), log.getProcessingDurationMs());
    }
}
