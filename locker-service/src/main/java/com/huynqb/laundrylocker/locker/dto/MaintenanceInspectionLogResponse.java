package com.huynqb.laundrylocker.locker.dto;

import java.time.LocalDateTime;
import java.util.List;

public record MaintenanceInspectionLogResponse(
        Long id,
        Long scheduleId,
        Long lockerId,
        String lockerName,
        String lockerCode,
        Long droneUnitId,
        String droneCode,
        Long technicianId,
        String technicianName,
        String status,
        String note,
        List<String> photoUrls,
        String checklistResults,
        Long createdReportId,
        LocalDateTime createdAt,
        String createdReportStatus,
        Long adminReviewerId,
        String adminReviewerName,
        String adminStatus,
        String adminNote,
        List<String> adminPhotoUrls,
        String adminChecklistResults,
        LocalDateTime adminReviewedAt,
        String remediationReason,
        LocalDateTime remediatedAt,
        // Biên bản do KTV thay thế (Admin giao riêng kỳ quá hạn) thực hiện
        Long substitutionId,
        Boolean bySubstitute,
        // Vòng từ chối nghiệm thu của QTV & leo thang sự cố khẩn cấp (tối đa 2 lần)
        Integer adminRejectionCount,
        Long adminCreatedReportId,
        String adminCreatedReportStatus,
        Boolean escalated,
        Long escalatedReportId,
        String escalatedReportStatus,
        String adminRejectionHistory) {

    public MaintenanceInspectionLogResponse(
            Long id,
            Long scheduleId,
            Long lockerId,
            String lockerName,
            String lockerCode,
            Long droneUnitId,
            String droneCode,
            Long technicianId,
            String technicianName,
            String status,
            String note,
            List<String> photoUrls,
            String checklistResults,
            Long createdReportId,
            LocalDateTime createdAt) {
        this(id, scheduleId, lockerId, lockerName, lockerCode, droneUnitId, droneCode,
                technicianId, technicianName, status, note, photoUrls, checklistResults, createdReportId, createdAt,
                null, null, null, null, null, List.of(), null, null, null, null, null, false,
                0, null, null, false, null, null, null);
    }
}
