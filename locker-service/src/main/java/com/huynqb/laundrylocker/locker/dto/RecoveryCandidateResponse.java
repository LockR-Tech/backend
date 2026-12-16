package com.huynqb.laundrylocker.locker.dto;

import java.time.LocalDateTime;

/// F1-G30 — một KTV đang trực trong bán kính sự cố drone, có thể nhận việc thu hồi.
public record RecoveryCandidateResponse(
        Long technicianId,
        /// LOCKER_TECHNICIAN | DRONE_TECHNICIAN
        String technicianType,
        Integer distanceM,
        /// Tủ KTV tủ phụ trách (nơi bàn giao kiện mặc định); null với KTV drone.
        Long responsibilityLockerId,
        Double latitude,
        Double longitude,
        LocalDateTime lastLocatedAt) {
}
