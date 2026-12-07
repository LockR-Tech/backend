package com.huynqb.laundrylocker.locker.dto;

import jakarta.validation.constraints.NotBlank;

/** Internal compare-and-set request used to prevent two missions from taking the same drone. */
public record DroneStatusTransitionRequest(
        @NotBlank String expectedStatus,
        @NotBlank String status,
        String reason,
        Boolean createFaultReport,
        Long actorUserId) {

    public DroneStatusTransitionRequest(String expectedStatus, String status, String reason) {
        this(expectedStatus, status, reason, true, null);
    }

    public DroneStatusTransitionRequest(
            String expectedStatus, String status, String reason, Boolean createFaultReport) {
        this(expectedStatus, status, reason, createFaultReport, null);
    }

    public boolean shouldCreateFaultReport() {
        return createFaultReport == null || createFaultReport;
    }
}
