package com.huynqb.laundrylocker.locker.dto;

/// DTO gán KTV: dùng cho phân công thiết bị (Drone) và giao KTV thay thế cho kỳ kiểm tra quá hạn
/// (`reason` = lý do Admin giao thay, ví dụ KTV phụ trách nghỉ phép / không phản hồi).
public record AssignTechnicianScheduleRequest(
        Long technicianId,
        String reason
) {
    public AssignTechnicianScheduleRequest(Long technicianId) {
        this(technicianId, null);
    }
}
