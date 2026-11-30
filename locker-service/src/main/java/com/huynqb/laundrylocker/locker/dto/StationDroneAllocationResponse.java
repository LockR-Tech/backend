package com.huynqb.laundrylocker.locker.dto;

import java.time.LocalDate;
import java.util.List;

/// Thống kê phân bổ lịch bảo trì Drone theo từng trạm (locker) và kiểm tra xung đột
/// để đảm bảo không bao giờ toàn bộ Drone tại cùng 1 trạm đều bảo trì trong cùng 1 ngày.
public record StationDroneAllocationResponse(
        Long lockerId,
        String lockerName,
        String lockerCode,
        int totalActiveDrones,
        int maxConcurrentMaintenance,
        List<DroneScheduleSlot> drones,
        List<DayAllocation> busyDays,
        List<ConflictDay> conflictDays,
        boolean blocked,
        String warningMessage,
        LocalDate suggestedStartDate) {

    public record DroneScheduleSlot(
            Long droneUnitId,
            String droneCode,
            String status,
            List<LocalDate> scheduledDates) {
    }

    public record DayAllocation(
            LocalDate date,
            List<String> droneCodes,
            int maintenanceCount,
            int availableCount) {
    }

    public record ConflictDay(
            LocalDate date,
            List<String> otherDroneCodes) {
    }
}
