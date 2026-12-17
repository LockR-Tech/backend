package com.huynqb.laundrylocker.order.dto;

import java.time.LocalDateTime;

public record DroneMissionResponse(
        Long orderId,
        Long missionId,
        String missionStatus,
        String deliveryStage,
        Long droneUnitId,
        String droneCode,
        Long sourceLockerId,
        Long destinationLockerId,
        Long reservedBoxId,
        String description,
        Long assignedByUserId,
        Integer expectedWeightGrams,
        Integer payloadWeightGrams,
        String sealCode,
        Long loadedByUserId,
        LocalDateTime loadedAt,
        LocalDateTime readyToLaunchAt,
        /// Phí thu thêm do cân lệch; khác 0 và đơn chưa PAID thì chưa được phóng.
        java.math.BigDecimal weightSurcharge,
        String paymentStatus,
        Long sourceBoxId,
        Integer sourceBoxNumber,
        String sourceBoxPin) {

    public DroneMissionResponse(
            Long orderId,
            Long missionId,
            String missionStatus,
            String deliveryStage,
            Long droneUnitId,
            String droneCode,
            Long sourceLockerId,
            Long destinationLockerId,
            Long reservedBoxId,
            String description,
            Long assignedByUserId,
            Integer expectedWeightGrams,
            Integer payloadWeightGrams,
            String sealCode,
            Long loadedByUserId,
            LocalDateTime loadedAt,
            LocalDateTime readyToLaunchAt,
            java.math.BigDecimal weightSurcharge,
            String paymentStatus) {
        this(orderId, missionId, missionStatus, deliveryStage, droneUnitId, droneCode, sourceLockerId,
                destinationLockerId, reservedBoxId, description, assignedByUserId, expectedWeightGrams,
                payloadWeightGrams, sealCode, loadedByUserId, loadedAt, readyToLaunchAt, weightSurcharge,
                paymentStatus, null, null, null);
    }
}
