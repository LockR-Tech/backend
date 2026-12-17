package com.huynqb.laundrylocker.order.dto;

import java.time.LocalDateTime;

/// Một mốc toạ độ đã lưu trong quá trình KTV tiếp nhận, di chuyển và thu hồi kiện hàng sự cố drone.
public record DroneRecoveryTrackPointResponse(
        Long id,
        Long technicianId,
        String recoveryStatus,
        String source,
        Double latitude,
        Double longitude,
        Double accuracyM,
        LocalDateTime recordedAt) {
}
