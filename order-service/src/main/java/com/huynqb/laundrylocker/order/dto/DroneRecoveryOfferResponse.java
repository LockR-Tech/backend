package com.huynqb.laundrylocker.order.dto;

import java.time.LocalDateTime;

/// F1-G30 — một KTV được báo đi thu hồi sự cố drone.
public record DroneRecoveryOfferResponse(
        Long technicianId,
        /// LOCKER_TECHNICIAN | DRONE_TECHNICIAN
        String technicianType,
        String technicianName,
        /// Ảnh đại diện (bản đồ admin, app KTV); null khi chưa có ảnh.
        String technicianImageUrl,
        Integer distanceM,
        Integer radiusM,
        /// OFFERED | CLAIMED | WITHDRAWN
        String status,
        LocalDateTime offeredAt,
        LocalDateTime respondedAt,
        Double offeredLatitude,
        Double offeredLongitude,
        Double claimedLatitude,
        Double claimedLongitude) {
}