package com.huynqb.laundrylocker.locker.controller;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.common.dto.LockerBoxSummary;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.common.security.UserRoles;
import com.huynqb.laundrylocker.locker.dto.*;
import com.huynqb.laundrylocker.locker.service.LockerService;
import com.huynqb.laundrylocker.locker.service.ReportAttachmentService;
import com.huynqb.laundrylocker.locker.service.TechnicianPresenceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class LockerController {

    private final LockerService lockerService;
    private final ReportAttachmentService attachmentService;
    private final TechnicianPresenceService presenceService;

    @PostMapping("/api/lockers")
    public ApiResponse<LockerResponse> createLocker(@Valid @RequestBody LockerRequest request) {
        return ApiResponse.ok("LOCKER_CREATED", "Locker created", lockerService.createLocker(request));
    }

    @GetMapping("/api/lockers")
    public ApiResponse<List<LockerResponse>> listLockers(
            @RequestParam(required = false) Long storeId,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        return ApiResponse.ok(lockerService.listLockers(storeId, userId, roles));
    }

    // Public endpoint for Kiosk to list lockers without token
    @GetMapping("/api/iot/lockers")
    public ApiResponse<List<LockerResponse>> listLockersForKiosk(
            @RequestParam(required = false) Long storeId,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        return ApiResponse.ok(lockerService.listLockers(storeId, userId, roles));
    }

    /// Tủ có nhận đơn mới của người này không — order-service gọi khi tạo đơn. `visible=false`: tủ demo đã ẩn
    /// (F3-G14). `acceptingOrders=false` kèm `orderPauseReason`: bảo trì / đang lắp đặt / chưa có KTV phụ trách (F3-G16).
    @GetMapping("/internal/lockers/{id}/customer-visible")
    public ApiResponse<Map<String, Object>> customerVisible(
            @PathVariable Long id,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) String roles) {
        String pauseReason = lockerService.orderPauseReasonOf(id);
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("lockerId", id);
        body.put("visible", lockerService.lockerOpenToCustomer(id, userId, roles));
        body.put("acceptingOrders", pauseReason == null);
        body.put("orderPauseReason", pauseReason);
        return ApiResponse.ok(body);
    }

    @GetMapping("/api/lockers/{id}")
    public ApiResponse<LockerResponse> getLocker(@PathVariable Long id) {
        return ApiResponse.ok(lockerService.getLocker(id));
    }

    // Public endpoint for Kiosk to get locker by id without token
    @GetMapping("/api/iot/lockers/{id}")
    public ApiResponse<LockerResponse> getLockerForKiosk(@PathVariable Long id) {
        return ApiResponse.ok(lockerService.getLocker(id));
    }

    @PostMapping("/api/boxes")
    public ApiResponse<LockerBoxSummary> createBox(@Valid @RequestBody BoxRequest request) {
        return ApiResponse.ok("BOX_CREATED", "Box created", lockerService.createBox(request));
    }

    @GetMapping("/api/lockers/{lockerId}/boxes")
    public ApiResponse<List<LockerBoxSummary>> listBoxes(@PathVariable Long lockerId) {
        return ApiResponse.ok(lockerService.listBoxes(lockerId));
    }

    @GetMapping("/api/lockers/{lockerId}/boxes/available")
    public ApiResponse<List<LockerBoxSummary>> listAvailableBoxes(@PathVariable Long lockerId) {
        return ApiResponse.ok(lockerService.listAvailableBoxes(lockerId));
    }

    @PostMapping("/api/boxes/{id}/open")
    public ApiResponse<LockerBoxSummary> openBox(@PathVariable Long id) {
        return ApiResponse.ok("BOX_OPENED", "Box open event published", lockerService.openBox(id));
    }

    @GetMapping("/internal/boxes/{id}")
    public ApiResponse<LockerBoxSummary> getBoxInternal(@PathVariable Long id) {
        return ApiResponse.ok(lockerService.getBox(id));
    }

    @PostMapping("/internal/boxes/{id}/reserve")
    public ApiResponse<LockerBoxSummary> reserveBox(
            @PathVariable Long id, @RequestParam(required = false, defaultValue = "CUSTOMER") String channel) {
        return ApiResponse.ok("BOX_RESERVED", "Box reserved", lockerService.reserveBox(id, channel));
    }

    @PostMapping("/internal/boxes/{id}/occupy")
    public ApiResponse<LockerBoxSummary> occupyBox(@PathVariable Long id) {
        return ApiResponse.ok("BOX_OCCUPIED", "Box occupied", lockerService.occupyBox(id));
    }

    @PostMapping("/internal/boxes/{id}/release")
    public ApiResponse<LockerBoxSummary> releaseBox(@PathVariable Long id) {
        return ApiResponse.ok("BOX_RELEASED", "Box released", lockerService.releaseBox(id));
    }

    /// order-service: KTV thu hồi / KTV drone mở khóa ô tủ qua app bằng phần cứng IoT.
    @PostMapping("/internal/boxes/{id}/unlock")
    public ApiResponse<Map<String, Object>> unlockBoxInternal(
            @PathVariable Long id,
            @RequestParam(required = false) Long actorUserId,
            @RequestParam(required = false) String reason,
            @RequestParam(required = false) String note) {
        return ApiResponse.ok(lockerService.unlockBoxInternal(id, actorUserId, reason, note));
    }

    // Gọi nội bộ không có X-User-Roles ⇒ service tự tra vai trò người báo.
    @PostMapping("/internal/boxes/{id}/fault")
    public ApiResponse<CellResponse> markFaultInternal(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) BoxFaultRequest body,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        // order-service gọi (khách báo qua đơn) và tự mở sự cố trên đơn ⇒ không gọi ngược lại.
        return markFaultFor(id, body, userId, null, false);
    }

    // F3-G26: iot-service báo cửa ô mở quá thời gian cho phép ⇒ báo KTV phụ trách tủ + người có đơn giữ ô.
    @PostMapping("/internal/boxes/{id}/door-left-open")
    public ApiResponse<Map<String, Object>> doorLeftOpen(
            @PathVariable Long id, @RequestBody(required = false) Map<String, Object> body) {
        Object seconds = body == null ? null : body.get("openSeconds");
        Long openSeconds = seconds instanceof Number n ? n.longValue() : null;
        return ApiResponse.ok(lockerService.notifyDoorLeftOpen(id, openSeconds));
    }

    // Nguồn dữ liệu cho job đối soát ô ↔ đơn của order-service (Gap G4).
    @GetMapping("/internal/boxes")
    public ApiResponse<List<Map<String, Object>>> listBoxesInternal() {
        return ApiResponse.ok(lockerService.listBoxesForReconcile());
    }

    @GetMapping("/api/lockers/{id}/layout")
    public ApiResponse<LockerLayoutResponse> layout(@PathVariable Long id) {
        return ApiResponse.ok(lockerService.layout(id));
    }

    @GetMapping("/internal/lockers/{id}/layout")
    public ApiResponse<LockerLayoutResponse> layoutInternal(@PathVariable Long id) {
        return ApiResponse.ok(lockerService.layout(id));
    }

    // Báo hỏng thẳng một ô bất kỳ (khoá ô, mở phiếu) là việc của KTV tủ/ADMIN (SEC-06). Khách báo
    // hỏng qua đơn của mình: order-service kiểm chủ đơn rồi gọi /internal/boxes/{id}/fault.
    @PostMapping("/api/boxes/{id}/fault")
    public ApiResponse<CellResponse> markFault(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) BoxFaultRequest body,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        if (!UserRoles.hasAny(roles, "ADMIN", "LOCKER_TECHNICIAN")) {
            throw new BusinessException(
                    "BOX_FAULT_FORBIDDEN", "Chỉ kỹ thuật viên tủ hoặc quản trị viên được báo hỏng ô trực tiếp",
                    org.springframework.http.HttpStatus.FORBIDDEN);
        }
        return markFaultFor(id, body, userId, roles);
    }

    private ApiResponse<CellResponse> markFaultFor(Long id, BoxFaultRequest body, Long userId, String roles) {
        return markFaultFor(id, body, userId, roles, true);
    }

    private ApiResponse<CellResponse> markFaultFor(
            Long id, BoxFaultRequest body, Long userId, String roles, boolean notifyOrder) {
        String reason = body == null ? null : body.reason();
        List<ReportAttachmentRequest> attachments = body == null ? null : body.attachments();
        Long orderId = body == null ? null : body.orderId();
        String orderCode = body == null ? null : body.orderCode();
        return ApiResponse.ok(
                "BOX_FAULT_REPORTED", "Box marked as faulty",
                lockerService.markFault(id, reason, userId, attachments, roles, orderId, orderCode, notifyOrder));
    }

    @PostMapping("/api/admin/lockers/boxes/{id}/clear-fault")
    public ApiResponse<CellResponse> clearFault(
            @PathVariable Long id, @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        return ApiResponse.ok("BOX_FAULT_CLEARED", "Box fault cleared", lockerService.clearFault(id, userId, true));
    }

    // ---- Admin ops (role ADMIN qua gateway; MANAGER/STAFF đã bỏ) ----

    @GetMapping("/api/admin/lockers/stats")
    public ApiResponse<List<LockerStatsResponse>> adminStats(@RequestParam(required = false) Long storeId) {
        return ApiResponse.ok(lockerService.stats(storeId));
    }

    // ---- Việc của KTV tủ (role LOCKER_TECHNICIAN/ADMIN qua gateway) ----
    // Riêng /api/maintenance/schedules* và /inspection-logs ở dưới là dùng chung
    // với KTV drone.

    @GetMapping("/api/locker-technician/faults")
    public ApiResponse<List<FaultCellResponse>> maintenanceFaults() {
        return ApiResponse.ok(lockerService.openFaults());
    }

    // mine = phiếu mình đang được giao; routed = phiếu OPEN của các tủ mình phụ trách, chờ nhận.
    @GetMapping("/api/locker-technician/reports")
    public ApiResponse<List<LockerReportResponse>> maintenanceReports(
            @RequestParam(required = false, defaultValue = "false") boolean mine,
            @RequestParam(required = false, defaultValue = "false") boolean routed,
            @RequestParam(required = false, defaultValue = "false") boolean all,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        if (mine && userId != null) {
            return ApiResponse.ok(lockerService.assignedKioskReports(userId));
        }
        if (routed && userId != null) {
            return ApiResponse.ok(lockerService.routedKioskReports(userId));
        }
        if (all) {
            return ApiResponse.ok(!UserRoles.isAdmin(roles) && userId != null
                    ? lockerService.visibleKioskReportsForTechnician(userId)
                    : lockerService.allReports());
        }
        return ApiResponse.ok(lockerService.openKioskReports());
    }

    @PutMapping("/api/locker-technician/reports/{id}/claim")
    public ApiResponse<LockerReportResponse> maintenanceClaim(
            @PathVariable Long id, @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok("REPORT_CLAIMED", "Report claimed", lockerService.claimKioskReport(id, userId));
    }

    @GetMapping("/api/locker-technician/reports/{id}")
    public ApiResponse<LockerReportResponse> maintenanceReport(@PathVariable Long id) {
        return ApiResponse.ok(lockerService.getKioskReport(id));
    }

    @PutMapping("/api/locker-technician/reports/{id}/resolve")
    public ApiResponse<LockerReportResponse> maintenanceResolve(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) ResolveReportRequest body,
            @RequestHeader("X-User-Id") Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        return ApiResponse.ok(
                "REPORT_RESOLVED", "Report resolved and cell cleared",
                lockerService.resolveKioskReport(id, userId, body, UserRoles.isAdmin(roles)));
    }

    /// Phiếu "mang đồ quá hạn về kho" — bước 1: KTV đã lấy hàng ra khỏi ô (kèm ảnh) ⇒ nhả ô, đơn sang "Đang
    /// mang về kho". Admin gọi được thay KTV.
    @PostMapping("/api/locker-technician/reports/{id}/storage-retrieved")
    public ApiResponse<LockerReportResponse> maintenanceStorageRetrieved(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) StorageRetrievedRequest body,
            @RequestHeader("X-User-Id") Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        return ApiResponse.ok(
                "STORAGE_RETRIEVED", "Parcel taken out of the box",
                lockerService.completeStorageRetrieval(id, userId, body, UserRoles.isAdmin(roles)));
    }

    /// Bước 2: KTV đã cho đồ vào kho tại quầy (kèm ảnh) ⇒ đóng phiếu, đơn chờ admin xác nhận đã lưu kho.
    @PostMapping("/api/locker-technician/reports/{id}/storage-delivered")
    public ApiResponse<LockerReportResponse> maintenanceStorageDelivered(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) StorageRetrievedRequest body,
            @RequestHeader("X-User-Id") Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        return ApiResponse.ok(
                "STORAGE_DELIVERED", "Parcel put into storage",
                lockerService.completeStorageDelivery(id, userId, body, UserRoles.isAdmin(roles)));
    }

    /// KTV xin chuyển giao việc mang đồ về kho (nghỉ, bận) — admin duyệt và giao KTV khác.
    @PostMapping("/api/locker-technician/reports/{id}/transfer-request")
    public ApiResponse<LockerReportResponse> maintenanceStorageTransferRequest(
            @PathVariable Long id,
            @Valid @RequestBody StorageRetrievalTransferRequest body,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(
                "STORAGE_TRANSFER_REQUESTED", "Transfer requested",
                lockerService.requestStorageRetrievalTransfer(id, userId, body.reason()));
    }

    /// Mã OTP mở ô mới khi mã cũ hết hạn (chưa lấy đồ ra).
    @PostMapping("/api/locker-technician/reports/{id}/retrieval-code")
    public ApiResponse<LockerReportResponse> maintenanceStorageRetrievalCode(
            @PathVariable Long id,
            @RequestHeader("X-User-Id") Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        return ApiResponse.ok(
                "STORAGE_CODE_RENEWED", "Retrieval code renewed",
                lockerService.renewStorageRetrievalCode(id, userId, UserRoles.isAdmin(roles)));
    }

    /// Admin giao việc mang đồ về kho cho KTV khác (duyệt chuyển giao): hạn và mã OTP mới.
    @PostMapping("/api/admin/lockers/reports/{id}/storage-retrieval-assign")
    public ApiResponse<LockerReportResponse> adminStorageRetrievalAssign(
            @PathVariable Long id,
            @Valid @RequestBody StorageRetrievalAssignRequest body,
            @RequestHeader("X-User-Id") Long adminId) {
        return ApiResponse.ok(
                "STORAGE_RETRIEVAL_ASSIGNED", "Storage retrieval reassigned",
                lockerService.assignStorageRetrieval(id, body.technicianId(), adminId));
    }

    // ---- Ảnh phiếu sự cố (Cloudinary, ADR-0004) ----

    @GetMapping("/api/locker-technician/reports/{id}/attachments")
    public ApiResponse<List<ReportAttachmentResponse>> maintenanceReportAttachments(
            @PathVariable Long id, @RequestParam(required = false) String stage) {
        lockerService.assertKioskReport(id);
        return ApiResponse.ok(attachmentService.list(id, stage));
    }

    @PostMapping("/api/locker-technician/reports/{id}/attachments")
    public ApiResponse<List<ReportAttachmentResponse>> maintenanceAddReportAttachments(
            @PathVariable Long id,
            @Valid @RequestBody ReportAttachmentsRequest body,
            @RequestHeader("X-User-Id") Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        lockerService.assertKioskReport(id);
        return ApiResponse.ok(
                "REPORT_ATTACHMENTS_ADDED", "Report photos added",
                attachmentService.addByStaff(
                        id, body.stage(), body.note(), body.attachments(), userId, UserRoles.isAdmin(roles)));
    }

    @DeleteMapping("/api/locker-technician/reports/{id}/attachments/{attachmentId}")
    public ApiResponse<Void> maintenanceDeleteReportAttachment(
            @PathVariable Long id,
            @PathVariable Long attachmentId,
            @RequestHeader("X-User-Id") Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        lockerService.assertKioskReport(id);
        attachmentService.delete(id, attachmentId, userId, UserRoles.isAdmin(roles));
        return ApiResponse.ok("REPORT_ATTACHMENT_DELETED", "Report photo deleted");
    }

    // Ô có phiếu mở ⇒ phải là KTV được giao phiếu (hoặc admin); đóng phiếu áp luật ảnh nghiệm thu.
    @PostMapping("/api/locker-technician/boxes/{id}/clear-fault")
    public ApiResponse<CellResponse> maintenanceClearFault(
            @PathVariable Long id,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        return ApiResponse.ok(
                "BOX_FAULT_CLEARED", "Box fault cleared", lockerService.clearFault(id, userId, UserRoles.isAdmin(roles)));
    }

    // Danh sách tủ kèm KTV phụ trách; mine=true ⇒ chỉ tủ mình phụ trách.
    @GetMapping("/api/locker-technician/lockers")
    public ApiResponse<List<LockerResponse>> maintenanceLockers(
            @RequestParam(required = false, defaultValue = "false") boolean mine,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        return ApiResponse.ok(lockerService.listLockersForStaff(null, mine ? userId : null));
    }

    @PostMapping("/api/locker-technician/boxes/{id}/out-of-service")
    public ApiResponse<CellResponse> maintenanceOutOfService(
            @PathVariable Long id, @RequestBody(required = false) Map<String, String> body) {
        String reason = body == null ? null : body.get("reason");
        return ApiResponse.ok(
                "BOX_OUT_OF_SERVICE", "Box taken out of service", lockerService.setOutOfService(id, reason));
    }

    @PostMapping("/api/locker-technician/boxes/{id}/cleaning")
    public ApiResponse<CellResponse> maintenanceCleaning(@PathVariable Long id) {
        return ApiResponse.ok("BOX_CLEANING", "Box marked as cleaning", lockerService.setCleaning(id));
    }

    @PostMapping("/api/locker-technician/boxes/{id}/return-to-service")
    public ApiResponse<CellResponse> maintenanceReturnToService(@PathVariable Long id) {
        return ApiResponse.ok(
                "BOX_RETURNED_TO_SERVICE", "Box returned to service", lockerService.returnToService(id));
    }

    // Emergency override: open a box without the customer's PIN/QR. Always
    // audited (credential type MASTER) by iot-service's box_access_logs.
    // Body {reason, note?, attachments?, reportId?} không bắt buộc (web admin cũ không gửi).
    @PostMapping("/api/locker-technician/boxes/{id}/force-open")
    public ApiResponse<Map<String, Object>> maintenanceForceOpen(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) ForceOpenRequest body,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        Map<String, Object> result = lockerService.forceOpen(id, userId, body, UserRoles.isAdmin(roles));
        // Vẫn 200 để client đọc `data.accepted`/`data.status`/`data.message`; mã phản hồi nói đúng kết quả.
        return Boolean.TRUE.equals(result.get("accepted"))
                ? ApiResponse.ok("BOX_FORCE_OPEN_ACCEPTED", "Force open accepted", result)
                : ApiResponse.ok("BOX_FORCE_OPEN_FAILED", String.valueOf(result.get("message")), result);
    }

    @GetMapping("/api/locker-technician/boxes/{id}/active-order")
    public ApiResponse<ActiveBoxOrderDto> maintenanceActiveOrder(@PathVariable Long id) {
        return ApiResponse.ok(lockerService.getActiveOrderByBox(id));
    }

    @PostMapping("/api/locker-technician/reports/{id}/resolve-box-incident")
    public ApiResponse<LockerReportResponse> maintenanceResolveBoxIncident(
            @PathVariable Long id,
            @Valid @RequestBody BoxIncidentResolutionRequest body,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        lockerService.assertKioskReport(id);
        return ApiResponse.ok(
                "BOX_INCIDENT_RESOLVED", "Đã xử lý sự cố ô tủ",
                lockerService.resolveBoxIncident(id, body, userId, roles));
    }

    /// KTV kiểm tra thấy không đúng như mô tả: đóng phiếu (REJECTED) kèm phản hồi cho người báo, ô trở lại hoạt động.
    @PostMapping("/api/locker-technician/reports/{id}/reject")
    public ApiResponse<LockerReportResponse> maintenanceRejectReport(
            @PathVariable Long id,
            @RequestBody RejectReportRequest body,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        lockerService.assertKioskReport(id);
        return ApiResponse.ok(
                "REPORT_REJECTED", "Đã từ chối phiếu và phản hồi người báo",
                lockerService.rejectReport(id, body.feedback(), body.attachments(), userId, roles));
    }

    @GetMapping("/api/locker-technician/my-rating-average")
    public ApiResponse<Map<String, Object>> maintenanceMyRatingAverage(@RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(lockerService.myRatingAverage(userId));
    }

    @GetMapping("/api/locker-technician/my-performance")
    public ApiResponse<Map<String, Object>> maintenanceMyPerformance(@RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(lockerService.technicianPerformance(userId));
    }

    // Chỉ KTV đang được giao phiếu; giới hạn số lần / số giờ mỗi lần theo cấu hình nghiệp vụ.
    @PutMapping("/api/locker-technician/reports/{id}/extend-sla")
    public ApiResponse<LockerReportResponse> maintenanceExtendReportSla(
            @PathVariable Long id,
            @Valid @RequestBody ExtendSlaRequest body,
            @RequestHeader("X-User-Id") Long actorUserId) {
        lockerService.assertKioskReport(id);
        return ApiResponse.ok(
                "SLA_EXTENDED",
                "Đã gia hạn SLA",
                lockerService.extendSlaAsTechnician(id, body.hours(), body.reason(), actorUserId));
    }

    // KTV đang giữ phiếu trả về hàng chờ (OPEN, bỏ người được giao) kèm lý do.
    @PutMapping("/api/locker-technician/reports/{id}/release")
    public ApiResponse<LockerReportResponse> maintenanceReleaseReport(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) ReleaseReportRequest body,
            @RequestHeader("X-User-Id") Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        lockerService.assertKioskReport(id);
        return ApiResponse.ok(
                "REPORT_RELEASED", "Đã trả phiếu về hàng chờ",
                lockerService.releaseReport(id, userId, body == null ? null : body.reason(), UserRoles.isAdmin(roles)));
    }

    @GetMapping({"/api/locker-technician/reports/{id}/logs", "/api/admin/lockers/reports/{id}/logs"})
    public ApiResponse<List<RepairLogResponse>> maintenanceReportLogs(
            @PathVariable Long id,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        if (!UserRoles.isAdmin(roles)) {
            lockerService.assertKioskReport(id);
        }
        return ApiResponse.ok(lockerService.repairLogs(id));
    }

    @PostMapping("/api/locker-technician/reports/{id}/logs")
    public ApiResponse<RepairLogResponse> maintenanceAddReportLog(
            @PathVariable Long id,
            @Valid @RequestBody RepairLogRequest body,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        lockerService.assertKioskReport(id);
        return ApiResponse.ok(
                "REPAIR_LOG_ADDED", "Repair log added",
                lockerService.addRepairLog(id, body.note(), userId, body.attachments(), UserRoles.isAdmin(roles)));
    }

    // L5 — bảo trì phòng ngừa (lịch kiểm tra định kỳ)
    // mine=true ⇒ lịch mình phụ trách; target=LOCKER|DRONE lọc theo đối tượng.
    @GetMapping("/api/maintenance/schedules")
    public ApiResponse<List<MaintenanceScheduleResponse>> maintenanceSchedules(
            @RequestParam(required = false, defaultValue = "false") boolean mine,
            @RequestParam(required = false) String target,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long lockerId,
            @RequestParam(required = false) Long droneUnitId,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        String allowedTarget = scheduleTargetForRoles(target, roles);
        return ApiResponse.ok(lockerService.listSchedules(
                mine ? userId : null, allowedTarget, status, lockerId, droneUnitId));
    }

    @GetMapping({"/api/admin/lockers/schedules/paged", "/api/maintenance/schedules/paged"})
    public ApiResponse<PagedMaintenanceSchedulesResponse> maintenanceSchedulesPaged(
            @RequestParam(required = false) String target,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long technicianId,
            @RequestParam(required = false) Long lockerId,
            @RequestParam(required = false) Long droneUnitId,
            @RequestParam(required = false) String search,
            @RequestParam(required = false, defaultValue = "0") int page,
            @RequestParam(required = false, defaultValue = "10") int size,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        String allowedTarget = scheduleTargetForRoles(target, roles);
        return ApiResponse.ok(
                lockerService.listSchedulesPaged(
                        allowedTarget, status, technicianId, lockerId, droneUnitId, search, page, size));
    }

    /// Phân bổ lịch bảo trì Drone theo trạm (locker) và kiểm tra xung đột cùng ngày cho UI Admin.
    @GetMapping({
        "/api/admin/lockers/schedules/drone-station-allocation",
        "/api/maintenance/schedules/drone-station-allocation"
    })
    public ApiResponse<StationDroneAllocationResponse> droneStationAllocation(
            @RequestParam Long droneUnitId,
            @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE)
                    java.time.LocalDate startDate,
            @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE)
                    java.time.LocalDate endDate,
            @RequestParam(required = false) Integer intervalDays,
            @RequestParam(required = false) Long excludeScheduleId) {
        return ApiResponse.ok(lockerService.getStationDroneAllocation(
                droneUnitId, startDate, endDate, intervalDays, excludeScheduleId));
    }

    @PostMapping("/api/maintenance/schedules")
    public ApiResponse<MaintenanceScheduleResponse> maintenanceCreateSchedule(
            @Valid @RequestBody MaintenanceScheduleRequest request,
            @RequestHeader(value = "X-User-Id", required = false) Long actorUserId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        return ApiResponse.ok(
                "SCHEDULE_CREATED",
                "Schedule created",
                lockerService.createSchedule(request, actorUserId, roles));
    }

    /// KTV bấm "Bắt đầu kiểm tra" lịch drone ⇒ drone chuyển MAINTENANCE tới khi nộp biên bản.
    @PostMapping("/api/maintenance/schedules/{id}/start")
    public ApiResponse<MaintenanceScheduleResponse> maintenanceStartScheduleInspection(
            @PathVariable Long id,
            @RequestHeader(value = "X-User-Id", required = false) Long actorUserId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        return ApiResponse.ok(
                "SCHEDULE_INSPECTION_STARTED", "Inspection started",
                lockerService.startScheduleInspection(
                        id, actorUserId, UserRoles.isAdmin(roles), scheduleTargetForRoles(null, roles)));
    }

    @PostMapping("/api/maintenance/schedules/{id}/complete")
    public ApiResponse<MaintenanceScheduleResponse> maintenanceCompleteSchedule(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) CompleteScheduleRequest body,
            @RequestHeader(value = "X-User-Id", required = false) Long actorUserId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        return ApiResponse.ok(
                "SCHEDULE_COMPLETED", "Inspection completed",
                lockerService.completeSchedule(
                        id, body, actorUserId, UserRoles.isAdmin(roles), scheduleTargetForRoles(null, roles)));
    }

    @GetMapping("/api/maintenance/schedules/{id}/logs")
    public ApiResponse<List<MaintenanceInspectionLogResponse>> scheduleInspectionLogs(
            @PathVariable Long id,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        lockerService.requireScheduleTarget(id, scheduleTargetForRoles(null, roles));
        return ApiResponse.ok(lockerService.listScheduleInspectionLogsForViewer(id, userId, UserRoles.isAdmin(roles)));
    }

    private String scheduleTargetForRoles(String requestedTarget, String rolesHeader) {
        if (UserRoles.isAdmin(rolesHeader)) {
            return requestedTarget;
        }
        List<String> roles = UserRoles.parse(rolesHeader);
        boolean droneTechnician = roles.contains("DRONE_TECHNICIAN");
        boolean lockerTechnician = roles.contains("LOCKER_TECHNICIAN");
        if (droneTechnician && !lockerTechnician) {
            return "DRONE";
        }
        if (lockerTechnician && !droneTechnician) {
            return "LOCKER";
        }
        if (droneTechnician && lockerTechnician
                && ("DRONE".equalsIgnoreCase(requestedTarget) || "LOCKER".equalsIgnoreCase(requestedTarget))) {
            return requestedTarget.toUpperCase(java.util.Locale.ROOT);
        }
        throw new BusinessException(
                "TECHNICIAN_ROLE_REQUIRED",
                "Cần vai trò kỹ thuật viên phù hợp để truy cập lịch bảo trì",
                org.springframework.http.HttpStatus.FORBIDDEN);
    }

    @GetMapping("/api/maintenance/inspection-logs")
    public ApiResponse<List<MaintenanceInspectionLogResponse>> allInspectionLogs(
            @RequestParam(required = false) Long lockerId,
            @RequestParam(required = false) Long technicianId,
            @RequestParam(required = false) Long droneUnitId) {
        return ApiResponse.ok(lockerService.listInspectionLogs(null, lockerId, technicianId, droneUnitId));
    }

    @GetMapping("/api/admin/drones/{id}/maintenance-history")
    public ApiResponse<DroneMaintenanceHistoryResponse> adminDroneMaintenanceHistory(@PathVariable Long id) {
        return ApiResponse.ok(lockerService.droneMaintenanceHistory(id));
    }

    @GetMapping("/api/admin/drones/{id}")
    public ApiResponse<DroneUnitResponse> adminDrone(@PathVariable Long id) {
        return ApiResponse.ok(lockerService.getDroneUnit(id));
    }

    @PutMapping("/api/admin/drones/{id}/assign")
    public ApiResponse<DroneUnitResponse> adminAssignDroneTechnician(
            @PathVariable Long id,
            @RequestBody AssignTechnicianScheduleRequest request,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        return ApiResponse.ok(
                "DRONE_TECHNICIAN_ASSIGNED", "Drone technician assigned",
                lockerService.assignDroneTechnician(id, request.technicianId(), userId));
    }

    @GetMapping("/api/admin/drones/{id}/iot-logs")
    public ApiResponse<List<DroneIotLogResponse>> adminDroneIotLogs(
            @PathVariable Long id,
            @RequestParam(required = false) String component,
            @RequestParam(required = false) String eventType,
            @RequestParam(required = false) String result,
            @RequestParam(required = false) String search) {
        return ApiResponse.ok(lockerService.getDroneIotLogs(id, component, eventType, result, search));
    }

    @PostMapping({"/api/admin/drones/{id}/iot-logs", "/internal/drones/{id}/iot-logs"})
    public ApiResponse<DroneIotLogResponse> adminCreateDroneIotLog(
            @PathVariable Long id,
            @Valid @RequestBody CreateDroneIotLogRequest request) {
        CreateDroneIotLogRequest finalReq = request.droneId() == null || !request.droneId().equals(id)
                ? new CreateDroneIotLogRequest(
                        id,
                        request.droneCode(),
                        request.component(),
                        request.eventType(),
                        request.result(),
                        request.actorType(),
                        request.actorId(),
                        request.orderId(),
                        request.message())
                : request;
        return ApiResponse.ok("DRONE_IOT_LOG_CREATED", "Drone IoT log created", lockerService.createDroneIotLog(finalReq));
    }

    @GetMapping({"/api/admin/drones/{id}/logs", "/api/admin/drones/{id}/operation-logs"})
    public ApiResponse<List<DroneMaintenanceLogResponse>> adminDroneLogs(@PathVariable Long id) {
        return ApiResponse.ok(lockerService.droneLogs(id));
    }

    @PostMapping({"/api/admin/drones/{id}/logs", "/api/admin/drones/{id}/operation-logs"})
    public ApiResponse<DroneMaintenanceLogResponse> adminAddDroneLog(
            @PathVariable Long id,
            @RequestBody Map<String, String> body,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        return ApiResponse.ok(
                "DRONE_LOG_ADDED", "Drone log added",
                lockerService.addDroneLogAsAdmin(id, body != null ? body.get("note") : null, userId));
    }

    @PostMapping("/api/admin/lockers/schedules")
    public ApiResponse<MaintenanceScheduleResponse> adminCreateSchedule(
            @Valid @RequestBody MaintenanceScheduleRequest request) {
        return ApiResponse.ok("SCHEDULE_CREATED", "Schedule created", lockerService.createSchedule(request));
    }

    /// Admin giao KTV khác cho RIÊNG kỳ kiểm tra đang quá hạn (KTV phụ trách lịch vẫn là KTV phụ trách thiết bị).
    @PutMapping({"/api/admin/lockers/schedules/{id}/assign", "/api/maintenance/schedules/{id}/assign"})
    public ApiResponse<MaintenanceScheduleResponse> assignTechnicianToSchedule(
            @PathVariable Long id,
            @RequestBody AssignTechnicianScheduleRequest request,
            @RequestHeader(value = "X-User-Id", required = false) Long actorUserId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        if (roles != null && !UserRoles.isAdmin(roles)) {
            throw new BusinessException(
                    "ADMIN_REQUIRED",
                    "Chỉ quản trị viên được đổi KTV cho kỳ kiểm tra quá hạn",
                    org.springframework.http.HttpStatus.FORBIDDEN);
        }
        return ApiResponse.ok(
                "SCHEDULE_SUBSTITUTE_ASSIGNED",
                "Substitute technician assigned to the overdue cycle",
                lockerService.assignSubstituteTechnician(id, request.technicianId(), request.reason(), actorUserId));
    }

    @PutMapping({"/api/admin/lockers/schedules/{id}", "/api/maintenance/schedules/{id}"})
    public ApiResponse<MaintenanceScheduleResponse> adminUpdateSchedule(
            @PathVariable Long id,
            @RequestBody MaintenanceScheduleRequest request) {
        return ApiResponse.ok(
                "SCHEDULE_UPDATED",
                "Schedule updated",
                lockerService.updateSchedule(id, request));
    }

    /// Xoá mềm lịch bảo trì: bắt buộc lý do (`DELETE_REASON_REQUIRED`).
    @DeleteMapping("/api/admin/lockers/schedules/{id}")
    public ApiResponse<Void> adminDeleteSchedule(
            @PathVariable Long id,
            @RequestParam(required = false) String reason,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        lockerService.deleteSchedule(id, userId, reason);
        return ApiResponse.ok("SCHEDULE_DELETED", "Schedule deleted", null);
    }

    // ---- Technician Presence & Live Location (LOCKER_TECHNICIAN & DRONE_TECHNICIAN) ----

    @PostMapping("/api/maintenance/technician/presence")
    public ApiResponse<TechnicianPresenceResponse> updateTechnicianPresence(
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles,
            @RequestBody TechnicianPresenceRequest request) {
        return ApiResponse.ok(
                "TECHNICIAN_PRESENCE_UPDATED",
                "Technician presence updated",
                presenceService.updatePresence(userId, roles, request));
    }

    @GetMapping("/api/maintenance/technician/presence")
    public ApiResponse<TechnicianPresenceResponse> getTechnicianPresence(
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        return ApiResponse.ok(presenceService.getPresence(userId, roles));
    }

    @GetMapping({"/api/maintenance/technicians/presence", "/api/admin/maintenance/technicians/presence"})
    public ApiResponse<List<TechnicianPresenceResponse>> listActiveTechnicianPresences(
            @RequestParam(required = false) String type,
            @RequestParam(required = false, defaultValue = "false") boolean all) {
        if (all) {
            return ApiResponse.ok(presenceService.getAllPresences(type));
        }
        return ApiResponse.ok(presenceService.getActivePresences(type));
    }

    @GetMapping("/internal/technicians/presence")
    public ApiResponse<List<TechnicianPresenceResponse>> internalActiveTechnicians(
            @RequestParam(required = false) String type) {
        return ApiResponse.ok(presenceService.getActivePresences(type));
    }

    @GetMapping("/internal/technicians/{userId}/presence")
    public ApiResponse<TechnicianPresenceResponse> internalTechnicianPresence(@PathVariable Long userId) {
        return ApiResponse.ok(presenceService.getPresence(userId, null));
    }

    // ---- Drone fleet (role DRONE_TECHNICIAN/ADMIN qua gateway) ----

    // Phiếu sự cố Drone có route riêng để KTV Drone không thể đọc/xử lý phiếu Kiosk.
    // mine = phiếu đã nhận; routed = phiếu OPEN gửi riêng cho mình hoặc broadcast đội Drone;
    // all = toàn bộ hồ sơ Drone phục vụ tab Sự cố.
    @GetMapping("/api/drone-technician/reports")
    public ApiResponse<List<LockerReportResponse>> droneTechnicianReports(
            @RequestParam(required = false, defaultValue = "false") boolean mine,
            @RequestParam(required = false, defaultValue = "false") boolean routed,
            @RequestParam(required = false, defaultValue = "false") boolean all,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        if (mine && userId != null) {
            return ApiResponse.ok(lockerService.assignedDroneReports(userId));
        }
        if (routed && userId != null) {
            return ApiResponse.ok(lockerService.routedDroneReports(userId));
        }
        if (all) {
            if (userId != null) {
                return ApiResponse.ok(lockerService.visibleDroneReportsForTechnician(userId));
            }
            return ApiResponse.ok(lockerService.allDroneReports());
        }
        if (userId != null) {
            return ApiResponse.ok(lockerService.routedDroneReports(userId));
        }
        return ApiResponse.ok(routedDroneReports(lockerService.openReports(), userId));
    }

    @PutMapping("/api/drone-technician/reports/{id}/claim")
    public ApiResponse<LockerReportResponse> droneTechnicianClaimReport(
            @PathVariable Long id, @RequestHeader("X-User-Id") Long userId) {
        LockerReportResponse report = requireDroneReport(id);
        if (report.routedToUserId() != null && !report.routedToUserId().equals(userId)) {
            throw new BusinessException(
                    "DRONE_REPORT_ROUTED_TO_ANOTHER_TECHNICIAN",
                    "Phiếu Drone đã được điều phối cho kỹ thuật viên khác",
                    org.springframework.http.HttpStatus.FORBIDDEN);
        }
        return ApiResponse.ok("DRONE_REPORT_CLAIMED", "Drone report claimed", lockerService.claimReport(id, userId));
    }

    @GetMapping("/api/drone-technician/reports/{id}")
    public ApiResponse<LockerReportResponse> droneTechnicianReport(@PathVariable Long id) {
        return ApiResponse.ok(requireDroneReport(id));
    }

    @PutMapping("/api/drone-technician/reports/{id}/resolve")
    public ApiResponse<LockerReportResponse> droneTechnicianResolveReport(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) ResolveReportRequest body,
            @RequestHeader("X-User-Id") Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        return ApiResponse.ok(
                "DRONE_REPORT_RESOLVED",
                "Drone report resolved",
                resolveDroneReport(id, userId, body, UserRoles.isAdmin(roles)));
    }

    @GetMapping("/api/drone-technician/reports/{id}/attachments")
    public ApiResponse<List<ReportAttachmentResponse>> droneTechnicianReportAttachments(
            @PathVariable Long id, @RequestParam(required = false) String stage) {
        requireDroneReport(id);
        return ApiResponse.ok(attachmentService.list(id, stage));
    }

    @PostMapping("/api/drone-technician/reports/{id}/attachments")
    public ApiResponse<List<ReportAttachmentResponse>> droneTechnicianAddReportAttachments(
            @PathVariable Long id,
            @Valid @RequestBody ReportAttachmentsRequest body,
            @RequestHeader("X-User-Id") Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        requireDroneReport(id);
        return ApiResponse.ok(
                "DRONE_REPORT_ATTACHMENTS_ADDED",
                "Drone report photos added",
                attachmentService.addByStaff(
                        id, body.stage(), body.note(), body.attachments(), userId, UserRoles.isAdmin(roles)));
    }

    @PutMapping("/api/drone-technician/reports/{id}/extend-sla")
    public ApiResponse<LockerReportResponse> droneTechnicianExtendReportSla(
            @PathVariable Long id,
            @Valid @RequestBody ExtendSlaRequest body,
            @RequestHeader("X-User-Id") Long actorUserId) {
        requireDroneReport(id);
        return ApiResponse.ok(
                "SLA_EXTENDED",
                "Đã gia hạn SLA",
                lockerService.extendSlaAsTechnician(id, body.hours(), body.reason(), actorUserId));
    }

    @PutMapping("/api/drone-technician/reports/{id}/release")
    public ApiResponse<LockerReportResponse> droneTechnicianReleaseReport(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) ReleaseReportRequest body,
            @RequestHeader("X-User-Id") Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        requireDroneReport(id);
        return ApiResponse.ok(
                "DRONE_REPORT_RELEASED", "Đã trả phiếu Drone về hàng chờ",
                lockerService.releaseReport(id, userId, body == null ? null : body.reason(), UserRoles.isAdmin(roles)));
    }

    @GetMapping("/api/drone-technician/my-rating-average")
    public ApiResponse<Map<String, Object>> droneTechnicianMyRatingAverage(@RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(lockerService.myRatingAverage(userId));
    }

    @GetMapping("/api/drone-technician/my-performance")
    public ApiResponse<Map<String, Object>> droneTechnicianMyPerformance(@RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(lockerService.technicianPerformance(userId));
    }

    @GetMapping("/api/drone-technician/reports/{id}/logs")
    public ApiResponse<List<RepairLogResponse>> droneTechnicianReportLogs(@PathVariable Long id) {
        requireDroneReport(id);
        return ApiResponse.ok(lockerService.repairLogs(id));
    }

    @PostMapping("/api/drone-technician/reports/{id}/logs")
    public ApiResponse<RepairLogResponse> droneTechnicianAddReportLog(
            @PathVariable Long id,
            @Valid @RequestBody RepairLogRequest body,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        requireDroneReport(id);
        return ApiResponse.ok(
                "DRONE_REPAIR_LOG_ADDED",
                "Drone repair log added",
                lockerService.addRepairLog(id, body.note(), userId, body.attachments(), UserRoles.isAdmin(roles)));
    }

    private List<LockerReportResponse> droneReportsOnly(List<LockerReportResponse> reports) {
        return reports.stream().filter(this::isDroneReport).toList();
    }

    private List<LockerReportResponse> routedDroneReports(
            List<LockerReportResponse> reports, Long userId) {
        return reports.stream()
                .filter(this::isDroneReport)
                .filter(report -> report.routedToUserId() == null || report.routedToUserId().equals(userId))
                .toList();
    }

    private LockerReportResponse requireDroneReport(Long reportId) {
        LockerReportResponse report = lockerService.getReport(reportId);
        if (!isDroneReport(report)) {
            throw new BusinessException("DRONE_REPORT_REQUIRED", "Phiếu này không thuộc đội kỹ thuật Drone");
        }
        return report;
    }

    private LockerReportResponse resolveDroneReport(
            Long reportId, Long userId, ResolveReportRequest body, boolean admin) {
        requireDroneReport(reportId);
        return lockerService.resolveReportAndClearFault(reportId, userId, body, admin);
    }

    private boolean isDroneReport(LockerReportResponse report) {
        return "DRONE".equalsIgnoreCase(report.category()) || report.droneUnitId() != null;
    }

    @GetMapping("/api/drone-technician/drones")
    public ApiResponse<List<DroneUnitResponse>> maintenanceDrones() {
        return ApiResponse.ok(lockerService.listDroneUnits());
    }

    /// order-service chọn tủ gửi cho đơn drone: cần biết tủ nào còn drone dùng được.
    @GetMapping("/internal/drones")
    public ApiResponse<List<DroneUnitResponse>> internalDrones(@RequestParam(required = false) Long lockerId) {
        return ApiResponse.ok(lockerService.listDroneUnits(null, lockerId));
    }

    /// order-service giao phiếu "mang đồ quá hạn về kho" cho KTV phụ trách tủ (idempotent theo đơn).
    @PostMapping("/internal/reports/storage-retrieval")
    public ApiResponse<LockerReportResponse> internalStorageRetrievalTask(
            @Valid @RequestBody StorageRetrievalTaskRequest request) {
        return ApiResponse.ok("STORAGE_RETRIEVAL_TASK_CREATED", "Storage retrieval task created",
                lockerService.createStorageRetrievalTask(request));
    }

    /// order-service gắn đơn drone đang bị sự cố chặn với đúng phiếu còn mở.
    @GetMapping("/internal/reports/open")
    public ApiResponse<List<LockerReportResponse>> internalOpenReports() {
        return ApiResponse.ok(lockerService.openReports());
    }

    @GetMapping("/internal/drones/{id}")
    public ApiResponse<DroneUnitResponse> internalDrone(@PathVariable Long id) {
        return ApiResponse.ok(lockerService.getDroneUnit(id));
    }

    @PostMapping("/internal/drones/{id}/status")
    public ApiResponse<DroneUnitResponse> internalDroneStatus(
            @PathVariable Long id, @Valid @RequestBody DroneStatusRequest request) {
        return ApiResponse.ok(lockerService.updateDroneStatusInternal(id, request.status(), request.reason()));
    }

    @PostMapping("/internal/drones/{id}/status-transition")
    public ApiResponse<DroneUnitResponse> internalDroneStatusTransition(
            @PathVariable Long id, @Valid @RequestBody DroneStatusTransitionRequest request) {
        return ApiResponse.ok(lockerService.transitionDroneStatusInternal(
                id,
                request.expectedStatus(),
                request.status(),
                request.reason(),
                request.shouldCreateFaultReport(),
                request.actorUserId(),
                request.batteryPercent()));
    }

    @PostMapping("/internal/drone-incidents/tickets")
    public ApiResponse<IncidentTicketBundleResponse> createIncidentTickets(
            @Valid @RequestBody CreateIncidentTicketsRequest request) {
        return ApiResponse.ok(
                "INCIDENT_TICKETS_CREATED",
                "Incident tickets created or reused",
                lockerService.createIncidentTickets(request));
    }

    /// F1-G30 — KTV đang trực trong bán kính quanh điểm sự cố drone (order-service báo tất cả, ai nhận trước thì đi).
    @GetMapping("/internal/drone-incidents/recovery-candidates")
    public ApiResponse<List<RecoveryCandidateResponse>> recoveryCandidates(
            @RequestParam double latitude,
            @RequestParam double longitude,
            @RequestParam double radiusMeters) {
        return ApiResponse.ok(lockerService.recoveryCandidates(latitude, longitude, radiusMeters));
    }

    @GetMapping("/internal/drone-incidents/inspection-reports/{id}")
    public ApiResponse<LockerReportResponse> incidentInspectionReport(@PathVariable Long id) {
        LockerReportResponse report = lockerService.getReport(id);
        if (!"DRONE_INSPECTION".equalsIgnoreCase(report.ticketType())) {
            throw new com.huynqb.laundrylocker.common.exception.BusinessException(
                    "DRONE_INSPECTION_REPORT_REQUIRED", "Report is not a drone inspection ticket");
        }
        return ApiResponse.ok(report);
    }

    /// Pin drone tự báo qua telemetry. Không ghi nhật ký bảo trì: đây là số đo máy gửi liên tục.
    @PostMapping("/internal/drones/telemetry")
    public ApiResponse<DroneUnitResponse> internalDroneTelemetry(@Valid @RequestBody DroneTelemetryRequest request) {
        return ApiResponse.ok(lockerService.recordDroneTelemetry(request));
    }

    @GetMapping({"/api/admin/drones/{id}/device", "/api/admin/drones/{id}/hardware"})
    public ApiResponse<DroneDeviceResponse> adminDroneDevice(@PathVariable Long id) {
        return ApiResponse.ok(lockerService.getDroneDevice(id));
    }

    @PostMapping({"/api/admin/drones/{id}/device", "/api/admin/drones/{id}/hardware"})
    public ApiResponse<DroneDeviceResponse> adminRegisterDroneDevice(
            @PathVariable Long id,
            @RequestBody DroneTelemetryRequest request,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        DroneDeviceResponse saved = lockerService.registerOrUpdateDroneDevice(
                id,
                request.macAddress(),
                request.ipAddress(),
                request.cameraStreamUrl(),
                userId
        );
        return ApiResponse.ok("DRONE_DEVICE_SAVED", "Drone device saved", saved);
    }

    @GetMapping({"/api/admin/drone-devices", "/api/admin/drones/devices"})
    public ApiResponse<List<DroneDeviceResponse>> adminListDroneDevices() {
        return ApiResponse.ok(lockerService.listDroneDevices());
    }

    @PostMapping({"/api/admin/drone-devices/{id}/assign", "/api/admin/drones/devices/{id}/assign"})
    public ApiResponse<DroneDeviceResponse> adminAssignDroneDevice(
            @PathVariable Long id,
            @Valid @RequestBody AssignDroneDeviceRequest request,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        return ApiResponse.ok(
                "DRONE_DEVICE_ASSIGNED", "Drone device assigned",
                lockerService.assignDroneDevice(id, request.droneId(), request.ipAddress(), userId));
    }

    @PostMapping({"/api/admin/drone-devices/{id}/unassign", "/api/admin/drones/devices/{id}/unassign"})
    public ApiResponse<DroneDeviceResponse> adminUnassignDroneDevice(
            @PathVariable Long id,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        return ApiResponse.ok(
                "DRONE_DEVICE_UNASSIGNED", "Drone device unassigned",
                lockerService.unassignDroneDevice(id, userId));
    }

    @PostMapping("/api/drone-technician/drones/{id}/claim")
    public ApiResponse<DroneUnitResponse> maintenanceClaimDrone(
            @PathVariable Long id, @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok("DRONE_CLAIMED", "Drone claimed", lockerService.claimDrone(id, userId));
    }

    @PostMapping("/api/drone-technician/drones/{id}/release")
    public ApiResponse<DroneUnitResponse> maintenanceReleaseDrone(
            @PathVariable Long id, @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok("DRONE_RELEASED", "Drone released", lockerService.releaseDrone(id, userId));
    }

    @PostMapping("/api/drone-technician/drones/{id}/status")
    public ApiResponse<DroneUnitResponse> maintenanceDroneStatus(
            @PathVariable Long id,
            @Valid @RequestBody DroneStatusRequest request,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(
                "DRONE_STATUS_UPDATED", "Drone status updated",
                lockerService.updateDroneStatus(id, request.status(), request.reason(), userId));
    }

    @PostMapping("/api/drone-technician/drones/{id}/reports")
    public ApiResponse<LockerReportResponse> technicianCreateDroneIncidentReport(
            @PathVariable Long id,
            @Valid @RequestBody CreateDroneIncidentReportRequest request,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(
                "DRONE_INCIDENT_CREATED",
                "Drone incident report created",
                lockerService.createDroneIncidentReportByTechnician(id, request, userId));
    }

    @PostMapping("/api/drone-technician/drones/{id}/battery")
    public ApiResponse<DroneUnitResponse> maintenanceDroneBattery(
            @PathVariable Long id,
            @Valid @RequestBody DroneBatteryRequest request,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(
                "DRONE_BATTERY_UPDATED", "Drone battery updated",
                lockerService.updateDroneBattery(id, request.batteryPercent(), userId));
    }

    @GetMapping("/api/drone-technician/drones/{id}/logs")
    public ApiResponse<List<DroneMaintenanceLogResponse>> maintenanceDroneLogs(@PathVariable Long id) {
        return ApiResponse.ok(lockerService.droneLogs(id));
    }

    @PostMapping("/api/drone-technician/drones/{id}/logs")
    public ApiResponse<DroneMaintenanceLogResponse> maintenanceAddDroneLog(
            @PathVariable Long id,
            @RequestBody Map<String, String> body,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(
                "DRONE_LOG_ADDED", "Drone log added",
                lockerService.addDroneLog(id, body.get("note"), userId));
    }

    @PostMapping("/api/admin/lockers/drones")
    public ApiResponse<DroneUnitResponse> adminCreateDrone(@Valid @RequestBody DroneUnitRequest request) {
        return ApiResponse.ok("DRONE_CREATED", "Drone created", lockerService.createDroneUnit(request));
    }

    @PutMapping("/api/admin/drones/{id}")
    public ApiResponse<DroneUnitResponse> adminUpdateDrone(
            @PathVariable Long id,
            @RequestBody DroneUpdateRequest request,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        return ApiResponse.ok("DRONE_UPDATED", "Drone updated", lockerService.updateDroneUnit(id, request, userId));
    }

    @PostMapping("/api/admin/drones/{id}/status")
    public ApiResponse<DroneUnitResponse> adminDroneStatus(
            @PathVariable Long id,
            @Valid @RequestBody DroneStatusRequest request,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(
                "DRONE_STATUS_UPDATED", "Drone status updated",
                lockerService.updateDroneStatusAsAdmin(id, request.status(), request.reason(), userId));
    }

    @PostMapping("/api/admin/drones/{id}/reports")
    public ApiResponse<LockerReportResponse> adminCreateDroneIncidentReport(
            @PathVariable Long id,
            @Valid @RequestBody CreateDroneIncidentReportRequest request,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        return ApiResponse.ok(
                "DRONE_INCIDENT_CREATED",
                "Drone incident report created",
                lockerService.createDroneIncidentReport(id, request, userId));
    }

    @PostMapping("/api/admin/drones/{id}/battery")
    public ApiResponse<DroneUnitResponse> adminDroneBattery(
            @PathVariable Long id,
            @Valid @RequestBody DroneBatteryRequest request,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(
                "DRONE_BATTERY_UPDATED", "Drone battery updated",
                lockerService.updateDroneBatteryAsAdmin(id, request.batteryPercent(), userId));
    }

    @DeleteMapping("/api/admin/drones/{id}")
    public ApiResponse<Void> adminDecommissionDrone(
            @PathVariable Long id,
            @RequestParam(required = false) String reason,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        lockerService.decommissionDrone(id, reason, userId);
        return ApiResponse.ok("DRONE_DECOMMISSIONED", "Drone decommissioned", null);
    }

    // Maintenance box-health: logical (order-driven) status side-by-side with the
    // cabinet-reported hardware door state (iot-service, GAP 2), flagging doors open
    // on non-occupied boxes. Role LOCKER_TECHNICIAN/ADMIN (gateway-guarded
    // /api/locker-technician/**).
    @GetMapping("/api/locker-technician/lockers/{lockerId}/box-health")
    public ApiResponse<List<BoxHealthResponse>> maintenanceBoxHealth(@PathVariable Long lockerId) {
        return ApiResponse.ok(lockerService.boxHealth(lockerId));
    }

    // Shift overview: every box across all lockers whose hardware door is OPEN while
    // not OCCUPIED (likely left ajar), with locker location for directions.
    @GetMapping("/api/locker-technician/box-anomalies")
    public ApiResponse<List<BoxAnomalyResponse>> maintenanceBoxAnomalies() {
        return ApiResponse.ok(lockerService.boxAnomalies());
    }

    // #6 — bao tri bai dap drone (role LOCKER_TECHNICIAN/ADMIN)
    @PostMapping("/api/locker-technician/lockers/{id}/landing-pad")
    public ApiResponse<LockerLayoutResponse> maintenanceLandingPadStatus(
            @PathVariable Long id,
            @RequestBody Map<String, String> body,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        return ApiResponse.ok(
                "LANDING_PAD_UPDATED", "Landing pad status updated",
                lockerService.updateLandingPadStatus(id, body.get("status"), body.get("reason"), userId, roles));
    }

    @GetMapping("/api/admin/drones")
    public ApiResponse<List<DroneUnitResponse>> adminDrones(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long lockerId) {
        return ApiResponse.ok(lockerService.listDroneUnits(status, lockerId));
    }

    @GetMapping("/internal/lockers/{id}/boxes/find")
    public ApiResponse<CellResponse> findAvailable(
            @PathVariable Long id,
            @RequestParam(required = false) String size,
            @RequestParam(required = false) String cellType) {
        return ApiResponse.ok(lockerService.findAvailableBox(id, size, cellType));
    }

    @GetMapping("/internal/lockers/boxes/{boxId}/cell")
    public ApiResponse<CellResponse> getCellInternal(@PathVariable Long boxId) {
        return ApiResponse.ok(lockerService.getCell(boxId));
    }

    @PostMapping("/api/lockers/{id}/report")
    public ApiResponse<LockerReportResponse> report(
            @PathVariable Long id,
            @Valid @RequestBody LockerReportRequest request,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-User-Roles", required = false) String roles) {
        return ApiResponse.ok(
                "LOCKER_REPORTED", "Locker report created", lockerService.report(id, request, userId, roles));
    }

    @GetMapping("/api/lockers/my-reports")
    public ApiResponse<List<LockerReportResponse>> myReports(
            @RequestHeader("X-User-Id") Long userId,
            @RequestParam(required = false) Long orderId,
            @RequestParam(required = false) String orderCode) {
        return ApiResponse.ok(lockerService.myReports(userId, orderId, orderCode));
    }

    @GetMapping("/api/lockers/reports/{id}")
    public ApiResponse<LockerReportResponse> myReport(
            @PathVariable Long id, @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(lockerService.getReportForUser(id, userId));
    }

    @GetMapping("/api/lockers/reports/{id}/logs")
    public ApiResponse<List<RepairLogResponse>> myReportLogs(
            @PathVariable Long id, @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(lockerService.repairLogsForUser(id, userId));
    }

    // Người báo xem/bổ sung ảnh hiện trường của phiếu mình (gateway cho phép hậu tố /attachments).
    @GetMapping("/api/lockers/reports/{id}/attachments")
    public ApiResponse<List<ReportAttachmentResponse>> myReportAttachments(
            @PathVariable Long id, @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(attachmentService.listForReporter(id, userId));
    }

    @PostMapping("/api/lockers/reports/{id}/attachments")
    public ApiResponse<List<ReportAttachmentResponse>> addMyReportAttachments(
            @PathVariable Long id,
            @Valid @RequestBody ReportAttachmentsRequest body,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(
                "REPORT_ATTACHMENTS_ADDED", "Report photos added",
                attachmentService.addByReporter(id, userId, body.attachments()));
    }

    // Closes the loop the other way: customer rates how maintenance handled
    // their RESOLVED report. Owner-only, mirrors order-service's rate()/rating().
    @PostMapping("/api/lockers/reports/{id}/rate")
    public ApiResponse<LockerReportRatingResponse> rateReport(
            @PathVariable Long id,
            @Valid @RequestBody LockerReportRatingRequest request,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok("REPORT_RATED", "Report rated", lockerService.rateReport(id, userId, request));
    }

    @GetMapping("/api/lockers/reports/{id}/rating")
    public ApiResponse<LockerReportRatingResponse> reportRating(@PathVariable Long id) {
        return ApiResponse.ok(lockerService.getReportRating(id));
    }

    @GetMapping("/api/admin/lockers/reports")
    public ApiResponse<List<LockerReportResponse>> adminReports(
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) Long technicianId) {
        if (technicianId != null) {
            return ApiResponse.ok(lockerService.assignedReports(technicianId));
        }
        return ApiResponse.ok(userId == null ? lockerService.allReports() : lockerService.myReports(userId));
    }

    @PutMapping("/api/admin/lockers/reports/{id}/assign")
    public ApiResponse<LockerReportResponse> adminAssignReport(
            @PathVariable Long id, @RequestParam Long technicianId) {
        return ApiResponse.ok("REPORT_ASSIGNED", "Report assigned to technician", lockerService.assignReport(id, technicianId));
    }

    @PutMapping("/api/admin/lockers/reports/{id}/unassign")
    public ApiResponse<LockerReportResponse> adminUnassignReport(@PathVariable Long id) {
        return ApiResponse.ok("REPORT_UNASSIGNED", "Report unassigned", lockerService.unassignReport(id));
    }

    // Admin gia hạn: không giới hạn số lần, không tính vào lượt tự gia hạn của KTV; nhận `hours` hoặc `extensionHours`.
    @PutMapping("/api/admin/lockers/reports/{id}/extend-sla")
    public ApiResponse<LockerReportResponse> adminExtendReportSla(
            @PathVariable Long id,
            @Valid @RequestBody ExtendSlaRequest body,
            @RequestHeader(value = "X-User-Id", required = false) Long actorUserId) {
        return ApiResponse.ok(
                "SLA_EXTENDED",
                "Đã gia hạn SLA",
                lockerService.extendSla(id, body.hours(), body.reason(), actorUserId));
    }

    @GetMapping("/api/admin/lockers/technicians/{id}/performance")
    public ApiResponse<Map<String, Object>> adminTechnicianPerformance(@PathVariable Long id) {
        return ApiResponse.ok(lockerService.technicianPerformance(id));
    }

    @PutMapping("/api/admin/lockers/reports/{id}/resolve")
    public ApiResponse<LockerReportResponse> resolve(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) ResolveReportRequest body,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(
                "LOCKER_REPORT_RESOLVED", "Locker report resolved", lockerService.resolveReport(id, userId, body));
    }

    /// Admin xác minh không có sự cố (vd. qua camera / KTV báo qua điện thoại): như KTV từ chối phiếu.
    @PutMapping("/api/admin/lockers/reports/{id}/reject")
    public ApiResponse<LockerReportResponse> adminRejectReport(
            @PathVariable Long id,
            @RequestBody RejectReportRequest body,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(
                "REPORT_REJECTED", "Đã từ chối phiếu và phản hồi người báo",
                lockerService.rejectReport(id, body.feedback(), body.attachments(), userId, "ADMIN"));
    }

    @GetMapping("/api/admin/lockers/reports/{id}/attachments")
    public ApiResponse<List<ReportAttachmentResponse>> adminReportAttachments(
            @PathVariable Long id, @RequestParam(required = false) String stage) {
        return ApiResponse.ok(attachmentService.list(id, stage));
    }

    // Gateway chỉ cho ADMIN vào /api/admin/** ⇒ admin = true.
    @PostMapping("/api/admin/lockers/reports/{id}/attachments")
    public ApiResponse<List<ReportAttachmentResponse>> adminAddReportAttachments(
            @PathVariable Long id,
            @Valid @RequestBody ReportAttachmentsRequest body,
            @RequestHeader("X-User-Id") Long userId) {
        return ApiResponse.ok(
                "REPORT_ATTACHMENTS_ADDED", "Report photos added",
                attachmentService.addByStaff(id, body.stage(), body.note(), body.attachments(), userId, true));
    }

    @DeleteMapping("/api/admin/lockers/reports/{id}/attachments/{attachmentId}")
    public ApiResponse<Void> adminDeleteReportAttachment(
            @PathVariable Long id, @PathVariable Long attachmentId, @RequestHeader("X-User-Id") Long userId) {
        attachmentService.delete(id, attachmentId, userId, true);
        return ApiResponse.ok("REPORT_ATTACHMENT_DELETED", "Report photo deleted");
    }

    /// Xoá mềm phiếu sự cố: bắt buộc lý do (`DELETE_REASON_REQUIRED`); ảnh và nhật ký sửa chữa được giữ lại.
    @DeleteMapping({"/api/admin/lockers/reports/{id}", "/api/admin/lockers/reports/kiosk/{id}", "/api/admin/lockers/reports/drone/{id}"})
    public ApiResponse<Void> adminDeleteReport(
            @PathVariable Long id,
            @RequestParam(required = false) String reason,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        lockerService.deleteReport(id, userId, reason);
        return ApiResponse.ok("REPORT_DELETED", "Report deleted");
    }

    @PostMapping({"/api/admin/lockers/reports/batch-delete", "/api/admin/lockers/reports/kiosk/batch-delete", "/api/admin/lockers/reports/drone/batch-delete"})
    public ApiResponse<Map<String, Object>> adminDeleteReportsBatch(
            @RequestBody(required = false) BatchDeleteReportsRequest request,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        int count = lockerService.deleteReportsBatch(request, userId);
        return ApiResponse.ok("REPORTS_DELETED", "Deleted " + count + " reports successfully", Map.of("deletedCount", count));
    }

    @DeleteMapping("/api/admin/lockers/reports")
    public ApiResponse<Map<String, Object>> adminDeleteReportsBatchWithDelete(
            @RequestParam(name = "all", defaultValue = "false") boolean all,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String reason,
            @RequestBody(required = false) BatchDeleteReportsRequest request,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        BatchDeleteReportsRequest req = request != null ? request : new BatchDeleteReportsRequest(null, all, category, reason);
        int count = lockerService.deleteReportsBatch(req, userId);
        return ApiResponse.ok("REPORTS_DELETED", "Deleted " + count + " reports successfully", Map.of("deletedCount", count));
    }

    @DeleteMapping("/api/admin/lockers/reports/kiosk")
    public ApiResponse<Map<String, Object>> adminDeleteKioskReportsBatchWithDelete(
            @RequestParam(name = "all", defaultValue = "false") boolean all,
            @RequestParam(required = false) String reason,
            @RequestBody(required = false) BatchDeleteReportsRequest request,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        List<Long> ids = request != null ? request.reportIds() : null;
        boolean isAll = (request != null && Boolean.TRUE.equals(request.deleteAll())) || all;
        String why = request != null && request.reason() != null ? request.reason() : reason;
        int count = lockerService.deleteReportsBatch(new BatchDeleteReportsRequest(ids, isAll, "KIOSK", why), userId);
        return ApiResponse.ok("REPORTS_DELETED", "Deleted " + count + " kiosk reports successfully", Map.of("deletedCount", count));
    }

    @DeleteMapping("/api/admin/lockers/reports/drone")
    public ApiResponse<Map<String, Object>> adminDeleteDroneReportsBatchWithDelete(
            @RequestParam(name = "all", defaultValue = "false") boolean all,
            @RequestParam(required = false) String reason,
            @RequestBody(required = false) BatchDeleteReportsRequest request,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        List<Long> ids = request != null ? request.reportIds() : null;
        boolean isAll = (request != null && Boolean.TRUE.equals(request.deleteAll())) || all;
        String why = request != null && request.reason() != null ? request.reason() : reason;
        int count = lockerService.deleteReportsBatch(new BatchDeleteReportsRequest(ids, isAll, "DRONE", why), userId);
        return ApiResponse.ok("REPORTS_DELETED", "Deleted " + count + " drone reports successfully", Map.of("deletedCount", count));
    }

    @GetMapping("/api/admin/lockers")
    public ApiResponse<List<LockerResponse>> adminList(
            @RequestParam(required = false) Long storeId, @RequestParam(required = false) Long technicianId) {
        return ApiResponse.ok(lockerService.listLockersForStaff(storeId, technicianId));
    }

    @PostMapping("/api/admin/lockers")
    public ApiResponse<LockerResponse> adminCreate(@Valid @RequestBody LockerRequest request) {
        return createLocker(request);
    }

    @GetMapping("/api/admin/lockers/{id}")
    public ApiResponse<LockerResponse> adminGet(@PathVariable Long id) {
        return ApiResponse.ok(lockerService.getLockerForStaff(id));
    }

    @GetMapping("/api/admin/lockers/store/{storeId}")
    public ApiResponse<List<LockerResponse>> adminByStore(@PathVariable Long storeId) {
        return ApiResponse.ok(lockerService.listLockersForStaff(storeId, null));
    }

    // Endpoint riêng thay vì trường trong LockerRequest: updateLocker ghi đè cả tủ, client cũ
    // không gửi trường này sẽ vô tình xoá việc gán.
    @PutMapping("/api/admin/lockers/{id}/technician")
    public ApiResponse<LockerResponse> adminAssignLockerTechnician(
            @PathVariable Long id, @RequestBody LockerTechnicianRequest request) {
        return ApiResponse.ok(
                "LOCKER_TECHNICIAN_ASSIGNED", "Locker technician updated",
                lockerService.assignLockerTechnician(id, request.technicianId()));
    }

    @PutMapping("/api/admin/lockers/{id}/location")
    public ApiResponse<LockerResponse> adminUpdateLocation(
            @PathVariable Long id, @RequestBody LockerLocationRequest request) {
        return ApiResponse.ok(
                "LOCKER_LOCATION_UPDATED", "Locker location updated",
                lockerService.updateLockerLocation(id, request));
    }

    @PutMapping("/api/admin/lockers/{id}")
    public ApiResponse<LockerResponse> adminUpdate(@PathVariable Long id, @Valid @RequestBody LockerRequest request) {
        return ApiResponse.ok("LOCKER_UPDATED", "Locker updated", lockerService.updateLocker(id, request));
    }

    @DeleteMapping("/api/admin/lockers/{id}")
    public ApiResponse<Void> adminDelete(
            @PathVariable Long id,
            @RequestParam(required = false) String reason,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        lockerService.deleteLocker(id, reason, userId);
        return ApiResponse.ok("LOCKER_DELETED", "Locker deleted");
    }

    @PostMapping("/api/admin/lockers/batch-delete")
    public ApiResponse<Map<String, Object>> adminDeleteLockersBatch(
            @RequestBody(required = false) BatchDeleteLockersRequest request,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        int count = lockerService.deleteLockersBatch(request, userId);
        return ApiResponse.ok("LOCKERS_DELETED", "Deleted " + count + " lockers successfully", Map.of("deletedCount", count));
    }

    @DeleteMapping("/api/admin/lockers")
    public ApiResponse<Map<String, Object>> adminDeleteAllLockers(
            @RequestParam(name = "all", defaultValue = "false") boolean all,
            @RequestParam(required = false) String reason,
            @RequestBody(required = false) BatchDeleteLockersRequest request,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        BatchDeleteLockersRequest req = request != null ? request : new BatchDeleteLockersRequest(null, all, reason);
        int count = lockerService.deleteLockersBatch(req, userId);
        return ApiResponse.ok("LOCKERS_DELETED", "Deleted " + count + " lockers successfully", Map.of("deletedCount", count));
    }

    @PutMapping("/api/admin/lockers/{id}/maintenance")
    public ApiResponse<LockerResponse> maintenance(@PathVariable Long id, @RequestBody Map<String, Object> request) {
        boolean maintenance = Boolean.parseBoolean(String.valueOf(request.getOrDefault("maintenance", "true")));
        return ApiResponse.ok("LOCKER_MAINTENANCE_UPDATED", "Locker maintenance updated", lockerService.setMaintenance(id, maintenance));
    }

    @PostMapping("/api/admin/lockers/{id}/boxes")
    public ApiResponse<LockerBoxSummary> adminAddBox(@PathVariable Long id, @Valid @RequestBody BoxRequest request) {
        return createBox(new BoxRequest(
                id, request.boxNumber(), request.size(), request.status(),
                request.cellType(), request.rowIndex(), request.colIndex()));
    }

    @PostMapping("/api/admin/lockers/{id}/boxes/batch")
    public ApiResponse<List<CellResponse>> adminAddBoxesBatch(
            @PathVariable Long id, @RequestBody BatchCreateBoxesRequest request) {
        return ApiResponse.ok("BOXES_CREATED", "Boxes created successfully", lockerService.createBoxesBatch(id, request));
    }

    @PutMapping("/api/admin/lockers/boxes/{boxId}/status")
    public ApiResponse<LockerBoxSummary> adminBoxStatus(@PathVariable Long boxId, @RequestBody Map<String, Object> request) {
        return ApiResponse.ok("BOX_STATUS_UPDATED", "Box status updated", lockerService.updateBoxStatus(boxId, String.valueOf(request.get("status"))));
    }

    @PutMapping("/api/admin/lockers/boxes/{boxId}")
    public ApiResponse<LockerBoxSummary> adminUpdateBox(
            @PathVariable Long boxId, @RequestBody UpdateBoxRequest request) {
        return ApiResponse.ok("BOX_UPDATED", "Box updated", lockerService.updateBox(boxId, request));
    }

    @DeleteMapping("/api/admin/lockers/boxes/{boxId}")
    public ApiResponse<Void> adminDeleteBox(
            @PathVariable Long boxId,
            @RequestParam(required = false) String reason,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        lockerService.deleteBox(boxId, reason, userId);
        return ApiResponse.ok("BOX_DELETED", "Box deleted");
    }

    @DeleteMapping("/api/admin/lockers/{id}/boxes/by-number/{boxNumber}")
    public ApiResponse<Void> adminDeleteBoxByNumber(
            @PathVariable Long id,
            @PathVariable Integer boxNumber,
            @RequestParam(required = false) String reason,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        lockerService.deleteBoxByNumber(id, boxNumber, reason, userId);
        return ApiResponse.ok("BOX_DELETED", "Box deleted");
    }

    @PostMapping("/api/admin/lockers/{id}/boxes/batch-delete")
    public ApiResponse<Map<String, Object>> adminDeleteBoxesBatch(
            @PathVariable Long id,
            @RequestBody BatchDeleteBoxesRequest request,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        int count = lockerService.deleteBoxesBatch(id, request, userId);
        return ApiResponse.ok("BOXES_DELETED", "Deleted " + count + " boxes successfully", Map.of("deletedCount", count));
    }

    @DeleteMapping("/api/admin/lockers/{id}/boxes")
    public ApiResponse<Map<String, Object>> adminDeleteBoxesBatchWithDelete(
            @PathVariable Long id,
            @RequestBody(required = false) BatchDeleteBoxesRequest request,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        int count = lockerService.deleteBoxesBatch(id, request, userId);
        return ApiResponse.ok("BOXES_DELETED", "Deleted " + count + " boxes successfully", Map.of("deletedCount", count));
    }

    @DeleteMapping("/api/admin/lockers/{id}/boxes/all")
    public ApiResponse<Map<String, Object>> adminDeleteAllBoxesInLocker(
            @PathVariable Long id,
            @RequestParam(required = false) String reason,
            @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        int count = lockerService.deleteAllBoxesInLocker(id, reason, userId);
        return ApiResponse.ok("BOXES_DELETED", "Deleted all " + count + " boxes successfully", Map.of("deletedCount", count));
    }

    @PostMapping("/api/admin/lockers/boxes/{boxId}/assign-aruco")
    public ApiResponse<CellResponse> assignArucoMarker(
            @PathVariable Long boxId,
            @RequestHeader(value = "X-User-Id", required = false) String userId) {
        return ApiResponse.ok("ARUCO_ASSIGNED", "ArUco marker assigned successfully",
                lockerService.assignArucoMarker(boxId, userId));
    }

    @DeleteMapping("/api/admin/lockers/boxes/{boxId}/aruco")
    public ApiResponse<CellResponse> unassignArucoMarker(@PathVariable Long boxId) {
        return ApiResponse.ok("ARUCO_UNASSIGNED", "ArUco marker unassigned successfully",
                lockerService.unassignArucoMarker(boxId));
    }

}
