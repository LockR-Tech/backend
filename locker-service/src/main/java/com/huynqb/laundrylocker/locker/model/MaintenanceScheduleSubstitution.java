package com.huynqb.laundrylocker.locker.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/// Admin giao MỘT kỳ kiểm tra định kỳ đã quá hạn cho KTV khác (KTV thay thế).
/// KTV phụ trách lịch (= KTV phụ trách thiết bị) không đổi; các kỳ sau vẫn do người đó kiểm tra.
@Entity
@EntityListeners(MaintenanceChangeListener.class)
@Table(name = "maintenance_schedule_substitutions")
@Getter
@Setter
public class MaintenanceScheduleSubstitution {

    public static final String ACTIVE = "ACTIVE";
    public static final String COMPLETED = "COMPLETED";
    public static final String CANCELLED = "CANCELLED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "schedule_id", nullable = false)
    private Long scheduleId;

    /// Hạn (`next_due_at`) của kỳ được giao thay.
    @Column(name = "cycle_due_at", nullable = false)
    private LocalDateTime cycleDueAt;

    @Column(name = "original_technician_id")
    private Long originalTechnicianId;

    @Column(name = "original_technician_name")
    private String originalTechnicianName;

    @Column(name = "substitute_technician_id", nullable = false)
    private Long substituteTechnicianId;

    @Column(name = "substitute_technician_name")
    private String substituteTechnicianName;

    @Column(name = "assigned_by")
    private Long assignedBy;

    @Column(name = "assigned_by_name")
    private String assignedByName;

    @Column(length = 1000)
    private String reason;

    @Column(nullable = false, length = 20)
    private String status = ACTIVE;

    @Column(name = "inspection_log_id")
    private Long inspectionLogId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }

    public boolean isActive() {
        return ACTIVE.equals(status);
    }
}
