package com.huynqb.laundrylocker.notification.service;

import org.springframework.util.StringUtils;

import java.util.Locale;

/// Phân loại thông báo theo UI vai trò đang mở trên app (`CUSTOMER`, `LOCKER_TECHNICIAN`, `DRONE_TECHNICIAN`)
/// để tài khoản có nhiều vai trò không bị lẫn thông báo giữa giao diện khách và giao diện KTV.
public final class NotificationRoleScope {

    private NotificationRoleScope() {
    }

    /// `DRONE_RETURN_STATION` sau khi chuẩn hoá: thông báo chặng bay về gửi KTV tủ phụ trách trạm.
    private static final String STATION_RETURN_KIND = "drone.return.station";

    public static boolean matchesRole(String type, String referenceType, String role) {
        if (!StringUtils.hasText(role)) {
            return true;
        }
        String normalizedRole = normalizeRole(role);
        if ("ADMIN".equals(normalizedRole)) {
            return true;
        }
        String kind = type == null ? "" : type.trim().toLowerCase(Locale.ROOT).replace('_', '.');
        String refType = referenceType == null ? "" : referenceType.trim().toUpperCase(Locale.ROOT);

        return switch (normalizedRole) {
            case "LOCKER_TECHNICIAN" -> isLockerTechnicianNotification(kind, refType);
            case "DRONE_TECHNICIAN" -> isDroneTechnicianNotification(kind, refType);
            case "CUSTOMER" -> !isLockerTechnicianNotification(kind, refType)
                    && !isDroneTechnicianNotification(kind, refType);
            default -> true;
        };
    }

    private static boolean isLockerTechnicianNotification(String kind, String refType) {
        if (isReporterCustomerOverride(kind)) {
            return false;
        }
        // F1-G23 — `DRONE_RETURN_STATION`: drone đang bay về / quá hạn về trạm (tủ) mà KTV tủ này phụ trách.
        if (STATION_RETURN_KIND.equals(kind)) {
            return true;
        }
        if (kind.startsWith("drone.report.")
                || kind.startsWith("drone.schedule.")
                || kind.startsWith("drone.return.")
                || "drone.order.created".equals(kind)
                || "DRONE_REPORT".equals(refType)) {
            return false;
        }
        if (kind.startsWith("drone.parcel.recovery.")
                || "DRONE_PARCEL_INCIDENT".equals(refType)
                || "RECOVERY".equals(refType)) {
            return true;
        }
        if (kind.startsWith("locker.installation.") || "LOCKER_INSTALLATION".equals(refType)) {
            return true;
        }
        if ("locker.schedule.due".equals(kind)
                || "locker.report.routed".equals(kind)
                || "locker.report.assigned".equals(kind)
                || "locker.report.rated".equals(kind)
                || "locker.box.fault".equals(kind)
                || "iot.device.status.changed".equals(kind)) {
            return true;
        }
        return "MAINTENANCE_SCHEDULE".equals(refType)
                || "SCHEDULE".equals(refType)
                || "LOCKER".equals(refType)
                || "LOCKER_REPORT_RATING".equals(refType)
                || "DEVICE".equals(refType)
                || "LOCKER_REPORT".equals(refType)
                || "REPORT".equals(refType);
    }

    private static boolean isDroneTechnicianNotification(String kind, String refType) {
        if (isReporterCustomerOverride(kind)) {
            return false;
        }
        // F1-G22 — `DRONE_RETURN_FLIGHT`: drone đang bay về / quá hạn / đã về trạm, báo KTV đã phóng chuyến.
        // Trừ bản gửi KTV tủ ở trạm (F1-G23).
        if (kind.startsWith("drone.report.")
                || kind.startsWith("drone.schedule.")
                || (kind.startsWith("drone.return.") && !STATION_RETURN_KIND.equals(kind))
                || "drone.order.created".equals(kind)
                || "DRONE_REPORT".equals(refType)) {
            return true;
        }
        return kind.startsWith("drone.parcel.recovery.")
                || "DRONE_PARCEL_INCIDENT".equals(refType)
                || "RECOVERY".equals(refType);
    }

    /// Thông báo tiến độ phiếu gửi về cho NGƯỜI BÁO (khách hàng) hoặc cập nhật đơn cho khách.
    private static boolean isReporterCustomerOverride(String kind) {
        return "locker.report.claimed".equals(kind)
                || "locker.report.resolved".equals(kind)
                || "drone.parcel.recovery.verified".equals(kind)
                || "drone.parcel.drop.reported".equals(kind)
                || "drone.incident.resolution.proposed".equals(kind);
    }

    private static String normalizeRole(String role) {
        String upper = role.trim().toUpperCase(Locale.ROOT);
        return upper.startsWith("ROLE_") ? upper.substring(5) : upper;
    }
}
