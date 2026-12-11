package com.huynqb.laundrylocker.order.dto;

import java.time.LocalDateTime;

/// F1-G19 — chặng drone bay về trạm sau khi thả hàng. Đội bay và admin thấy đủ; khách (F1-G21) chỉ thấy trạng thái,
/// trạm, giờ bắt đầu / giờ về để bản đồ vẽ drone bay về — các field nội bộ để null.
/// {@code status}: RETURNING (đang bay về) · OVERDUE (quá hạn, drone đã chuyển lỗi) · RETURNED (đã về) · CLOSED.
/// Khách không thấy OVERDUE (vẫn là RETURNING) và không thấy chặng CLOSED.
/// {@code confirmable}: còn chờ người xác nhận "Drone đã về trạm".
public record DroneReturnView(
        String status,
        boolean confirmable,
        Long stationLockerId,
        String stationName,
        /// Toạ độ trạm về — điểm cuối của chặng bay về trên bản đồ (thường là tủ gửi).
        Double stationLatitude,
        Double stationLongitude,
        LocalDateTime startedAt,
        /// Hạn phải về; null khi admin tắt giới hạn.
        LocalDateTime deadlineAt,
        LocalDateTime overdueAt,
        LocalDateTime returnedAt,
        Long confirmedByUserId,
        String confirmedByName,
        /// TECHNICIAN / STATION_TECHNICIAN (KTV tủ ở trạm, F1-G23) / ADMIN / TELEMETRY / SIMULATOR.
        String confirmSource,
        Integer batteryPercent,
        String note,
        /// F1-G26 — pin đọc từ drone lúc này (Pi gửi trong 60 giây gần nhất), chỉ khi chặng về còn chờ xác nhận:
        /// app hiện sẵn số, KTV chỉ bấm xác nhận. null ⇒ KTV nhập tay.
        Integer liveBatteryPercent,
        /// `AUTOPILOT` (Pixhawk báo) · `VOLTAGE_ESTIMATE` (Pi ước tính theo điện áp) · null.
        String liveBatterySource,
        LocalDateTime liveBatteryAt) {
}
