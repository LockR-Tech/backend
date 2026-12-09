package com.huynqb.laundrylocker.order.dto;

/// {@code batteryPercent} (tuỳ chọn): mức pin đo lúc chuyển — gửi khi xác nhận drone đã về trạm (F1-G19).
public record DroneStatusTransitionRequest(
        String expectedStatus,
        String status,
        String reason,
        Boolean createFaultReport,
        Long actorUserId,
        Integer batteryPercent) {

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
}
