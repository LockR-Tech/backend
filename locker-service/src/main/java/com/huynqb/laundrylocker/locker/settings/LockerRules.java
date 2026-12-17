package com.huynqb.laundrylocker.locker.settings;

import com.huynqb.laundrylocker.common.settings.BusinessSettings;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import static com.huynqb.laundrylocker.locker.settings.LockerSettingsCatalog.*;

/// Đọc có kiểu các quy tắc nghiệp vụ của locker-service. Mỗi lần gọi lấy giá trị đang áp dụng
/// (admin sửa có hiệu lực tối đa sau 30 giây, ngay lập tức trên instance nhận lệnh sửa).
@Component
@RequiredArgsConstructor
public class LockerRules {

    private final BusinessSettings settings;

    public int slaHours() {
        return settings.getInt(SLA_HOURS);
    }

    /// Hạn (giờ) của phiếu "mang đồ quá hạn về kho" giao cho KTV phụ trách tủ.
    public int storageRetrievalSlaHours() {
        return settings.getInt(STORAGE_RETRIEVAL_SLA_HOURS);
    }

    /// Số lần KTV được tự gia hạn SLA trên một phiếu (0 = không được tự gia hạn).
    public int slaMaxExtensions() {
        return settings.getInt(SLA_MAX_EXTENSIONS);
    }

    /// Số giờ tối đa mỗi lần KTV tự gia hạn SLA.
    public int slaMaxHoursPerExtension() {
        return settings.getInt(SLA_MAX_HOURS_PER_EXTENSION);
    }

    public int technicianClaimBlockOverdue() {
        return settings.getInt(TECHNICIAN_CLAIM_BLOCK_OVERDUE);
    }

    /// Ba mức chế tài luôn tăng dần: cảnh báo ≤ hạn chế ≤ đình chỉ (mức sau nhỏ hơn thì nâng lên bằng mức trước).
    public PenaltyThresholds penaltyThresholds() {
        int warning = settings.getInt(PENALTY_WARNING_OVERDUE);
        int restricted = Math.max(warning, settings.getInt(PENALTY_RESTRICTED_OVERDUE));
        int suspended = Math.max(restricted, settings.getInt(PENALTY_SUSPENDED_OVERDUE));
        return new PenaltyThresholds(warning, restricted, suspended);
    }

    public boolean requireResolutionPhoto() {
        return settings.getBoolean(REQUIRE_RESOLUTION_PHOTO);
    }

    public int scheduleReminderLeadHours() {
        return settings.getInt(SCHEDULE_REMINDER_LEAD_HOURS);
    }

    /// Số ngày nhắc trước hạn = số giờ cấu hình làm tròn lên theo ngày (24 giờ ⇒ 1 ngày, 25 giờ ⇒ 2 ngày, 0 ⇒ 0).
    public int scheduleReminderLeadDays() {
        int hours = Math.max(0, scheduleReminderLeadHours());
        return (hours + 23) / 24;
    }

    /// Giờ (theo giờ VN) gửi nhắc lịch kiểm tra định kỳ mỗi ngày.
    public java.time.LocalTime scheduleReminderTime() {
        try {
            return java.time.LocalTime.parse(settings.getString(SCHEDULE_REMINDER_TIME));
        } catch (java.time.format.DateTimeParseException ex) {
            return java.time.LocalTime.parse(DEFAULT_SCHEDULE_REMINDER_TIME);
        }
    }

    /// Số ngày quá hạn kiểm tra định kỳ để bắt đầu gửi cảnh báo hằng ngày cho Admin (cân nhắc đổi KTV).
    public int scheduleOverdueAdminAlertDays() {
        return settings.getInt(SCHEDULE_OVERDUE_ADMIN_ALERT_DAYS);
    }

    public int reportPhotosPerRequestReporter() {
        return settings.getInt(REPORT_PHOTOS_PER_REQUEST_REPORTER);
    }

    public int reportPhotosPerRequestStaff() {
        return settings.getInt(REPORT_PHOTOS_PER_REQUEST_STAFF);
    }

    public int reportPhotosReporterTotal() {
        return settings.getInt(REPORT_PHOTOS_REPORTER_TOTAL);
    }

    public int reportPhotosTotal() {
        return settings.getInt(REPORT_PHOTOS_TOTAL);
    }

    /// Số giờ giữ ô PENDING_CHECK trước khi tự trả ô về hoạt động (0 = không tự gỡ).
    public int pendingCheckHoldHours() {
        return settings.getInt(PENDING_CHECK_HOLD_HOURS);
    }

    public int reservedTtlHours() {
        return settings.getInt(RESERVED_TTL_HOURS);
    }

    public int droneLowBatteryPercent() {
        return settings.getInt(DRONE_LOW_BATTERY_PERCENT);
    }

    public int technicianLocationMaxAgeMinutes() {
        return settings.getInt(TECHNICIAN_LOCATION_MAX_AGE_MINUTES);
    }

    public String cellDimensionsStandard() {
        return settings.getString(CELL_DIMENSIONS_STANDARD);
    }

    public String cellDimensionsXl() {
        return settings.getString(CELL_DIMENSIONS_XL);
    }

    /// Tủ có nằm trong danh sách tủ demo cấu hình sẵn hay không.
    public boolean isDemoLockerId(Long lockerId) {
        return lockerId != null && settings.getIntList(DEMO_LOCKER_IDS).contains(lockerId.intValue());
    }

    /// Tủ demo đang ẩn với người này (F3-G14). Tủ không nằm trong danh sách tủ demo luôn hiện.
    public boolean demoLockerHiddenFor(Long lockerId, Long userId, String roles) {
        if (lockerId == null || settings.getBoolean(DEMO_VISIBLE)) {
            return false;
        }
        if (!settings.getIntList(DEMO_LOCKER_IDS).contains(lockerId.intValue())) {
            return false;
        }
        return !demoViewer(userId, roles);
    }

    /// Admin và tài khoản trong danh sách được phép vẫn thấy tủ demo đã ẩn.
    public boolean demoViewer(Long userId, String roles) {
        if (roles != null && java.util.Arrays.stream(roles.split(","))
                .map(String::trim).anyMatch(r -> r.equalsIgnoreCase("ADMIN") || r.equalsIgnoreCase("ROLE_ADMIN"))) {
            return true;
        }
        return userId != null && userId > 0 && settings.getIntList(DEMO_ALLOWED_USER_IDS).contains(userId.intValue());
    }

    /// Số phiếu trễ hạn tối thiểu cho từng mức chế tài KTV.
    public record PenaltyThresholds(int warning, int restricted, int suspended) {
    }
}
