package com.huynqb.laundrylocker.locker.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

/**
 * Internal compare-and-set request used to prevent two missions from taking the same drone.
 * {@code batteryPercent} (tuỳ chọn) ghi mức pin đo lúc chuyển — dùng khi xác nhận drone đã về trạm.
 */
public record DroneStatusTransitionRequest(
        @NotBlank String expectedStatus,
        @NotBlank String status,
        String reason,
        Boolean createFaultReport,
        Long actorUserId,
        @Min(0) @Max(100) Integer batteryPercent) {

    public DroneStatusTransitionRequest(String expectedStatus, String status, String reason) {
        this(expectedStatus, status, reason, true, null, null);
    }

    public DroneStatusTransitionRequest(
            String expectedStatus, String status, String reason, Boolean createFaultReport) {
        this(expectedStatus, status, reason, createFaultReport, null, null);
    }

    public DroneStatusTransitionRequest(
            String expectedStatus, String status, String reason, Boolean createFaultReport, Long actorUserId) {
        this(expectedStatus, status, reason, createFaultReport, actorUserId, null);
    }

    public boolean shouldCreateFaultReport() {
        return createFaultReport == null || createFaultReport;
    }
}
