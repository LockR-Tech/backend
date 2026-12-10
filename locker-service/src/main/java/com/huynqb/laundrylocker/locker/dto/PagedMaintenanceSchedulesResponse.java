package com.huynqb.laundrylocker.locker.dto;

import java.util.List;
import java.util.Map;

/// Trang danh sách lịch kiểm tra định kỳ kèm thống kê theo trạng thái vòng đời, thiết bị và KTV.
public record PagedMaintenanceSchedulesResponse(
        List<MaintenanceScheduleResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        long awaitingReviewCount,
        long ongoingCount,
        long upcomingCount,
        long endedCount,
        Map<Long, Long> deviceCounts,
        Map<Long, Long> technicianCounts,
        long deviceTotalCount,
        long technicianTotalCount,
        // Card "Đến hạn hôm nay / Quá hạn" và số lịch quá hạn (được giao KTV thay thế)
        long dueOrOverdueCount,
        long overdueCount,
        // Trong nhóm "Đã kết thúc": số lịch Admin đã xoá (phần còn lại là lịch hết hạn tự nhiên)
        long deletedCount) {
}
