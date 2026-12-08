package com.huynqb.laundrylocker.locker.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.SQLRestriction;

import java.time.LocalDateTime;

@Entity
@EntityListeners(MaintenanceChangeListener.class)
@Table(name = "locker_reports")
// Phiếu admin đã xoá (xoá mềm, ADR-0009) không hiện ở bất kỳ truy vấn nào.
@SQLRestriction("deleted_at IS NULL")
@Getter
@Setter
public class LockerReport {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "locker_id", nullable = false)
    private Long lockerId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, length = 255)
    private String title;

    @Column(nullable = false, length = 2000)
    private String description;

    @Column(nullable = false, length = 30)
    private String status = "OPEN";

    @Column(name = "box_id")
    private Long boxId;

    /// Đơn hàng phát sinh sự cố (nếu sự cố xảy ra khi ô đang phục vụ đơn).
    @Column(name = "order_id")
    private Long orderId;

    @Column(name = "order_code", length = 64)
    private String orderCode;

    /// Khi phieu su co gan voi 1 drone vat ly (box_id se NULL).
    @Column(name = "drone_unit_id")
    private Long droneUnitId;

    @Column(name = "external_incident_id")
    private Long externalIncidentId;

    @Column(name = "incident_code", length = 64)
    private String incidentCode;

    @Column(name = "ticket_type", length = 40)
    private String ticketType;

    @Column(name = "assigned_to_user_id")
    private Long assignedToUserId;

    @Column(name = "assigned_at")
    private LocalDateTime assignedAt;

    @Column(name = "resolved_by_user_id")
    private Long resolvedByUserId;

    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;

    @Column(name = "sla_due_at")
    private LocalDateTime slaDueAt;

    @Column(name = "sla_extended_hours")
    private Integer slaExtendedHours = 0;

    @Column(name = "sla_extension_reason", length = 1000)
    private String slaExtensionReason;

    /// Số lần KTV đã tự gia hạn SLA (giới hạn bởi `app.maintenance.sla-max-extensions`);
    /// lần gia hạn của admin không tính.
    @Column(name = "sla_extension_count", nullable = false)
    private Integer slaExtensionCount = 0;

    /// KTV được báo khi phiếu còn OPEN (KTV phụ trách tủ). NULL = đã báo mọi KTV tủ.
    @Column(name = "routed_to_user_id")
    private Long routedToUserId;

    /// Lịch kiểm tra định kỳ sinh ra phiếu này (lần kiểm tra KHÔNG ĐẠT).
    @Column(name = "schedule_id")
    private Long scheduleId;

    /// Xem {@link ReportCategory}.
    @Column(length = 20)
    private String category = ReportCategory.LOCKER;

    /// Phiếu đưa cả tủ vào MAINTENANCE; đóng phiếu cuối cùng loại này thì tủ về ACTIVE.
    @Column(name = "blocks_locker", nullable = false)
    private Boolean blocksLocker = false;

    /// Phiếu STORAGE_RETRIEVAL: mã OTP mở ô của KTV (chính là mã mở ô của đơn bên order-service).
    @Column(name = "retrieval_code", length = 12)
    private String retrievalCode;

    @Column(name = "retrieval_code_expires_at")
    private LocalDateTime retrievalCodeExpiresAt;

    /// KTV đã lấy đồ ra khỏi ô (ô đã nhả); phiếu còn mở tới khi KTV bấm "Đã cho vào kho".
    @Column(name = "retrieved_at")
    private LocalDateTime retrievedAt;

    /// KTV xin chuyển giao phiếu (nghỉ, bận); admin duyệt và giao KTV khác.
    @Column(name = "transfer_requested_at")
    private LocalDateTime transferRequestedAt;

    @Column(name = "transfer_requested_by")
    private Long transferRequestedBy;

    @Column(name = "transfer_reason", length = 500)
    private String transferReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    @Column(name = "deleted_by")
    private Long deletedBy;

    @Column(name = "deleted_reason", length = 500)
    private String deletedReason;

    @PrePersist
    void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = createdAt;
        if (slaDueAt == null) {
            slaDueAt = createdAt.plusHours(4);
        }
        if (slaExtendedHours == null) {
            slaExtendedHours = 0;
        }
        if (slaExtensionCount == null) {
            slaExtensionCount = 0;
        }
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
