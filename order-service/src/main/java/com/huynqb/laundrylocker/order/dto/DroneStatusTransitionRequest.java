package com.huynqb.laundrylocker.order.dto;

public record DroneStatusTransitionRequest(
        String expectedStatus,
        String status,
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
}
