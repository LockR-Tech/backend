package com.huynqb.laundrylocker.order.dto;

import java.time.LocalDateTime;
import java.util.List;

/// Dữ liệu chỉ-xem cho KTV drone (F3-G19): lịch sử chuyến bay của drone mình phụ trách, nhật ký drone ↔ tủ của
/// đơn mình làm, các trạm mình được tạm dừng bay.
public final class DroneTechnicianViews {

    private DroneTechnicianViews() {
    }

    /// Một chuyến của drone. Không có thông tin người gửi / người nhận: chuyến có thể do KTV khác làm.
    /// `handledByMe` = KTV đang xem là người nhận nhiệm vụ — chỉ khi đó app mở được chi tiết đơn.
    public record FlightHistoryItem(
            Long missionId,
            Long orderId,
            String orderCode,
            String orderStatus,
            String deliveryStage,
            String missionStatus,
            String failedStage,
            Long sourceLockerId,
            String sourceLockerName,
            Long destinationLockerId,
            String destinationLockerName,
            Integer payloadWeightGrams,
            Integer batteryPercentAtLaunch,
            LocalDateTime acceptedAt,
            LocalDateTime launchedAt,
            LocalDateTime landedAt,
            LocalDateTime endedAt,
            String technicianName,
            boolean handledByMe) {
    }

    /// Một thông điệp drone ↔ tủ, bỏ payload MQTT thô.
    public record CommLogEntry(
            Long id,
            LocalDateTime timestamp,
            String eventType,
            String direction,
            String sourceDevice,
            String destinationDevice,
            String droneId,
            Long lockerId,
            Long compartmentId,
            Integer markerId,
            String publishStatus,
            String ackStatus,
            String processingStatus,
            String errorCode,
            String errorMessage,
            Long processingDurationMs) {
    }

    /// Trạm KTV được tạm dừng bay: trạm của drone mình phụ trách và hai đầu các chuyến mình đang chạy.
    /// Chỉ dùng được khi đang trong ca (`onDuty`).
    public record MyStations(boolean onDuty, List<Long> lockerIds) {
    }

    /// KTV tạm dừng bay ở trạm: lý do (WEATHER, LANDING_PAD, AIRSPACE, OPERATIONAL, OTHER) và ghi chú bắt buộc.
    /// Không có giờ tự mở lại — chỉ admin mở lại.
    public record SuspendStationRequest(String reason, String note) {
    }
}
