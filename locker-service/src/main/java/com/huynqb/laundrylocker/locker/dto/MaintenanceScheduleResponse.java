package com.huynqb.laundrylocker.locker.dto;

import java.time.LocalDateTime;
import java.util.List;

public record MaintenanceScheduleResponse(
        Long id,
        Long lockerId,
        String lockerName,
        String lockerCode,
        Long droneUnitId,
        String droneCode,
        String title,
        Integer intervalDays,
        LocalDateTime lastDoneAt,
        LocalDateTime nextDueAt,
        Boolean active,
        Boolean due,
        Long assignedTechnicianId,
        String assignedTechnicianName,
        String priority,
        String description,
        String checklist,
        Long storeId,
        String address,
        String locationNote,
        String scheduledTimeSlot,
        // Checklist tách theo dòng hoặc ';' — dữ liệu cũ lưu nối bằng "; " vẫn đọc được
        List<String> checklistItems,
        // PASSED / FAILED của lần kiểm tra gần nhất
        String lastResult,
        // Phiếu sinh từ lần kiểm tra KHÔNG ĐẠT; hạn kế tiếp chỉ dời khi phiếu này đóng
        Long pendingReportId,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        // Ngày kết thúc lịch định kỳ
        LocalDateTime endDate,
        // Trạng thái vòng đời lịch theo [startDate, endDate]: UPCOMING (Chưa bắt đầu) | ONGOING (Đang hiệu lực) | ENDED (Đã kết thúc)
        String lifecycleStatus,
        // true khi KTV đã hoàn tất ghi nhận kiểm tra kỳ hiện tại và đang chờ quản trị viên xác nhận
        Boolean awaitingAdminReview,
        // ID biên bản kiểm tra gần nhất
        Long latestLogId,
        // true khi đang có KTV kiểm tra / chờ nghiệm thu / phiếu sự cố mở -> khóa Xóa & Đổi KTV
        Boolean inspectionInProgress,
        // Trạng thái hiện tại của pendingReportId (OPEN / IN_PROGRESS / RESOLVED / REJECTED)
        String pendingReportStatus,
        // Ngày bắt đầu hiệu lực của kế hoạch
        LocalDateTime startDate,
        // true khi KTV đang xem đã từng kiểm tra lịch này nhưng hiện lịch đã được phân công cho KTV khác
        Boolean reassignedToOther,
        // Kỳ hiện tại đến hạn hôm nay (theo ngày VN) và chưa được kiểm tra
        Boolean dueToday,
        // Kỳ hiện tại đã quá hạn (hạn trước hôm nay theo ngày VN) mà chưa được kiểm tra ⇒ Admin được giao KTV thay thế
        Boolean overdue,
        // Số ngày quá hạn của kỳ hiện tại (0 khi chưa quá hạn)
        Integer overdueDays,
        // KTV thay thế đang được giao riêng kỳ hiện tại (null khi KTV phụ trách thiết bị tự làm)
        Long substituteTechnicianId,
        String substituteTechnicianName,
        LocalDateTime substituteAssignedAt,
        String substituteReason,
        // Góc nhìn của người gọi: ADMIN | PRIMARY (KTV phụ trách thiết bị) | SUBSTITUTE (KTV thay thế 1 kỳ) | FORMER (KTV cũ)
        String viewerRole,
        // Khi viewerRole = SUBSTITUTE: lượt giao thay của chính người xem (ACTIVE | COMPLETED) và hạn của kỳ đó
        Long substitutionId,
        String substitutionStatus,
        LocalDateTime substitutionCycleDueAt,
        // Lịch đã bị Admin xoá (xoá mềm): luôn ở trạng thái ENDED, kèm thời điểm, người xoá và lý do
        Boolean deleted,
        LocalDateTime deletedAt,
        String deletedReason,
        String deletedByName) {

    public MaintenanceScheduleResponse(
            Long id,
            Long lockerId,
            String lockerName,
            String lockerCode,
            Long droneUnitId,
            String droneCode,
            String title,
            Integer intervalDays,
            LocalDateTime lastDoneAt,
            LocalDateTime nextDueAt,
            Boolean active,
            Boolean due) {
        this(id, lockerId, lockerName, lockerCode, droneUnitId, droneCode, title, intervalDays,
                lastDoneAt, nextDueAt, active, due, null, null, "NORMAL", null, null, null, null, null, null,
                List.of(), null, null, null, null, null, Boolean.TRUE.equals(active) ? (Boolean.TRUE.equals(due) ? "ONGOING" : "UPCOMING") : "ENDED",
                false, null, false, null, nextDueAt, false,
                false, false, 0, null, null, null, null, "ADMIN", null, null, null,
                false, null, null, null);
    }

    public MaintenanceScheduleResponse(
            Long id,
            Long lockerId,
            String lockerName,
            String lockerCode,
            Long droneUnitId,
            String droneCode,
            String title,
            Integer intervalDays,
            LocalDateTime lastDoneAt,
            LocalDateTime nextDueAt,
            Boolean active,
            Boolean due,
            Long assignedTechnicianId,
            String assignedTechnicianName,
            String priority,
            String description,
            String checklist,
            Long storeId,
            String address) {
        this(id, lockerId, lockerName, lockerCode, droneUnitId, droneCode, title, intervalDays,
                lastDoneAt, nextDueAt, active, due, assignedTechnicianId, assignedTechnicianName,
                priority, description, checklist, storeId, address, null, null, List.of(), null, null, null, null,
                null, Boolean.TRUE.equals(active) ? (Boolean.TRUE.equals(due) ? "ONGOING" : "UPCOMING") : "ENDED",
                false, null, false, null, nextDueAt, false,
                false, false, 0, null, null, null, null, "ADMIN", null, null, null,
                false, null, null, null);
    }
}

