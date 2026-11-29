package com.huynqb.laundrylocker.locker.dto;

import java.util.List;

/// Trang danh sách lịch kiểm tra định kỳ kèm thống kê theo trạng thái vòng đời.
public record PagedMaintenanceSchedulesResponse(
        List<MaintenanceScheduleResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        long ongoingCount,
        long upcomingCount,
        long endedCount) {
}
