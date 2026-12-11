package com.huynqb.laundrylocker.order.dto;

import java.time.LocalDateTime;

/// F1-G23 — một drone đang bay về (hoặc quá hạn chưa về) trạm do KTV tủ phụ trách, cho tab "Kiểm tra tủ" trên app KTV tủ.
/// Chỉ thông tin drone và trạm: KTV tủ không cần (và không được thấy) người gửi / người nhận của đơn.
/// {@code status}: RETURNING (đang bay về) · OVERDUE (quá hạn, drone đã chuyển lỗi kèm phiếu sự cố).
public record StationDroneReturnView(
        Long orderId,
        String orderCode,
        Long droneUnitId,
        String droneCode,
        Long stationLockerId,
        String stationName,
        String status,
        LocalDateTime startedAt,
        /// Hạn phải về; null khi admin tắt giới hạn.
        LocalDateTime deadlineAt,
        LocalDateTime overdueAt,
        /// KTV drone đã phóng chuyến (để gọi khi cần).
        String launchedByName,
        /// F1-G26 — pin đọc từ drone lúc này (xem {@link DroneReturnView#liveBatteryPercent()}); null ⇒ nhập tay.
        Integer liveBatteryPercent,
        String liveBatterySource,
        LocalDateTime liveBatteryAt) {
}
