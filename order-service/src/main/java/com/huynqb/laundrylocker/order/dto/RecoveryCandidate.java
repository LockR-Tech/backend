package com.huynqb.laundrylocker.order.dto;

import java.time.LocalDateTime;

/// F1-G30 — KTV đang trực trong bán kính sự cố drone (locker-service trả, gần nhất trước).
public record RecoveryCandidate(
        Long technicianId,
        /// LOCKER_TECHNICIAN | DRONE_TECHNICIAN
        String technicianType,
        Integer distanceM,
        Long responsibilityLockerId,
        Double latitude,
        Double longitude,
        LocalDateTime lastLocatedAt) {
}
