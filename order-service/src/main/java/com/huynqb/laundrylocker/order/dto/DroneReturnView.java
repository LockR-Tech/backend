package com.huynqb.laundrylocker.order.dto;

import java.time.LocalDateTime;

/// F1-G19 — chặng drone bay về trạm sau khi thả hàng. Chỉ đội bay và admin thấy (khách nhận {@code null}).
/// {@code status}: RETURNING (đang bay về) · OVERDUE (quá hạn, drone đã chuyển lỗi) · RETURNED (đã về) · CLOSED.
/// {@code confirmable}: còn chờ người xác nhận "Drone đã về trạm".
public record DroneReturnView(
        String status,
        boolean confirmable,
        Long stationLockerId,
        String stationName,
        LocalDateTime startedAt,
        /// Hạn phải về; null khi admin tắt giới hạn.
        LocalDateTime deadlineAt,
        LocalDateTime overdueAt,
        LocalDateTime returnedAt,
        Long confirmedByUserId,
        String confirmedByName,
        /// TECHNICIAN / ADMIN / TELEMETRY / SIMULATOR.
        String confirmSource,
        Integer batteryPercent,
        String note) {
}
