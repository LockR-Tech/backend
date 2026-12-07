package com.huynqb.laundrylocker.locker.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/// L5: Nhật ký / Lịch sử một lượt kiểm tra định kỳ Kiosk hoặc Drone của KTV.
@Entity
@EntityListeners(MaintenanceChangeListener.class)
@Table(name = "maintenance_inspection_logs")
@Getter
@Setter
public class MaintenanceInspectionLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "schedule_id", nullable = false)
    private Long scheduleId;

    @Column(name = "locker_id")
    private Long lockerId;

    @Column(name = "drone_unit_id")
    private Long droneUnitId;

    @Column(name = "technician_id")
    private Long technicianId;

    @Column(name = "technician_name")
    private String technicianName;

    @Column(nullable = false, length = 50)
    private String status = "PASSED";

    @Column(length = 2000)
    private String note;

    @Column(name = "photo_urls", columnDefinition = "TEXT")
    private String photoUrls;

    @Column(name = "checklist_results", columnDefinition = "TEXT")
    private String checklistResults;

    @Column(name = "created_report_id")
    private Long createdReportId;

    /// Biên bản do KTV thay thế (Admin giao riêng kỳ quá hạn) thực hiện; null = KTV phụ trách thiết bị tự làm.
    @Column(name = "substitution_id")
    private Long substitutionId;

    @Column(name = "remediation_reason", length = 2000)
    private String remediationReason;

    @Column(name = "remediated_at")
    private LocalDateTime remediatedAt;

    @Column(name = "admin_reviewer_id")
    private Long adminReviewerId;

    @Column(name = "admin_reviewer_name")
    private String adminReviewerName;

    @Column(name = "admin_status", length = 50)
    private String adminStatus;

    @Column(name = "admin_note", length = 2000)
    private String adminNote;

    @Column(name = "admin_photo_urls", columnDefinition = "TEXT")
    private String adminPhotoUrls;

    @Column(name = "admin_checklist_results", columnDefinition = "TEXT")
    private String adminChecklistResults;

    @Column(name = "admin_reviewed_at")
    private LocalDateTime adminReviewedAt;

    /// Số lần QTV từ chối nghiệm thu cho lượt kiểm tra này (tối đa 2; lần 2 sẽ leo thang sự cố khẩn cấp).
    @Column(name = "admin_rejection_count", nullable = false)
    private Integer adminRejectionCount = 0;

    /// Mã phiếu sự cố mới do QTV mở khi từ chối nghiệm thu lần 1 (tách biệt với `createdReportId` của KTV).
    @Column(name = "admin_created_report_id")
    private Long adminCreatedReportId;

    /// true khi QTV từ chối lần 2 ⇒ đã leo thang thành sự cố khẩn cấp độc lập, tách khỏi vòng lặp lịch định kỳ.
    @Column(name = "escalated", nullable = false)
    private Boolean escalated = false;

    /// Mã phiếu sự cố khẩn cấp (độc lập) sinh ra khi leo thang ở lần từ chối thứ 2.
    @Column(name = "escalated_report_id")
    private Long escalatedReportId;

    /// Lịch sử JSON các vòng từ chối của QTV (vòng 1, vòng 2 leo thang, lý do, mã phiếu, KTV được giao lại).
    @Column(name = "admin_rejection_history", columnDefinition = "TEXT")
    private String adminRejectionHistory;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }
}
