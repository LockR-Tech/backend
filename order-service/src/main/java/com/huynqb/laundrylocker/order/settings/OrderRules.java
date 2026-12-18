package com.huynqb.laundrylocker.order.settings;

import com.huynqb.laundrylocker.common.settings.BusinessSettings;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Objects;

import static com.huynqb.laundrylocker.order.settings.OrderSettingsCatalog.*;

/// Đọc có kiểu các quy tắc nghiệp vụ của order-service. Mỗi lần gọi lấy giá trị đang áp dụng
/// (admin sửa có hiệu lực tối đa sau 30 giây, ngay lập tức trên instance nhận lệnh sửa).
@Component
@RequiredArgsConstructor
public class OrderRules {

    private final BusinessSettings settings;

    public BigDecimal sendBaseFee() {
        return BigDecimal.valueOf(settings.getLong(SEND_BASE_FEE));
    }

    /// Phí gửi gốc theo loại ô: ô vali (XL) có phí riêng, đắt hơn ô thường (F2-G18).
    public BigDecimal sendBaseFee(String cellType) {
        return "XL".equalsIgnoreCase(cellType)
                ? BigDecimal.valueOf(settings.getLong(SEND_BASE_FEE_XL))
                : sendBaseFee();
    }

    public BigDecimal droneDeliveryFee() {
        return BigDecimal.valueOf(settings.getLong(DRONE_DELIVERY_FEE));
    }

    /// Phí giao drone theo khối lượng: phí cơ bản gồm sẵn khối lượng cơ bản, mỗi nấc
    /// vượt (kể cả nấc chưa trọn) cộng một lần phụ phí. Dùng chung cho lúc đặt đơn và
    /// lúc đội bay cân lại, nên hai nơi luôn ra cùng một bảng giá.
    public BigDecimal droneDeliveryFee(int weightGrams) {
        long over = Math.max(0, (long) weightGrams - settings.getInt(DRONE_BASE_WEIGHT));
        long step = Math.max(1, settings.getInt(DRONE_WEIGHT_STEP));
        long steps = (over + step - 1) / step;
        return droneDeliveryFee().add(BigDecimal.valueOf(steps * settings.getLong(DRONE_WEIGHT_STEP_FEE)));
    }

    public int droneWeightToleranceGrams() {
        return settings.getInt(DRONE_WEIGHT_TOLERANCE);
    }

    public BigDecimal rentalRate(String cellType) {
        return BigDecimal.valueOf(settings.getLong("XL".equalsIgnoreCase(cellType) ? RENTAL_RATE_XL : RENTAL_RATE_STANDARD));
    }

    /// Giá mỗi 24 giờ thuê; 0 = loại ô này không có giá ngày.
    public BigDecimal rentalDailyRate(String cellType) {
        return BigDecimal.valueOf(settings.getLong(
                "XL".equalsIgnoreCase(cellType) ? RENTAL_DAILY_RATE_XL : RENTAL_DAILY_RATE_STANDARD));
    }

    /// Giá thuê [hours] giờ: mỗi 24 giờ trọn tính một giá ngày, giờ lẻ tính theo giờ nhưng
    /// không vượt giá ngày. Không có giá ngày thì thuần theo giờ. Giá ngày đặt cao hơn 24 giờ
    /// lẻ thì hạ về 24 × giá giờ, để thuê thêm một giờ không bao giờ đắt vọt lên. Dùng chung
    /// cho lúc đặt và lúc gia hạn, nên app/kiosk tính lại được đúng số tiền server thu.
    public BigDecimal rentalPrice(String cellType, long hours) {
        if (hours <= 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal hourly = rentalRate(cellType);
        BigDecimal daily = rentalDailyRate(cellType).min(hourly.multiply(BigDecimal.valueOf(24)));
        if (daily.signum() <= 0) {
            return hourly.multiply(BigDecimal.valueOf(hours));
        }
        BigDecimal rest = hourly.multiply(BigDecimal.valueOf(hours % 24)).min(daily);
        return daily.multiply(BigDecimal.valueOf(hours / 24)).add(rest);
    }

    public BigDecimal storageItemFee() {
        return BigDecimal.valueOf(settings.getLong(STORAGE_ITEM_FEE));
    }

    public long overtimeFeePerHour() {
        return settings.getLong(OVERTIME_FEE_PER_HOUR);
    }

    public BigDecimal maxOvertimeFee() {
        return BigDecimal.valueOf(settings.getLong(MAX_OVERTIME_FEE));
    }

    public int maxOvertimePercent() {
        return settings.getInt(MAX_OVERTIME_PERCENT);
    }

    /// Giá mỗi giờ ở quá hạn thuê = giá thuê mỗi giờ của loại ô × tỉ lệ này / 100 (≥ 100%).
    public int rentalOvertimeRatePercent() {
        return Math.max(100, settings.getInt(RENTAL_OVERTIME_RATE_PERCENT));
    }

    public int sendPickupHours() {
        return settings.getInt(SEND_PICKUP_HOURS);
    }

    /// Tổng số giờ giữ hàng gửi tối đa; không nhỏ hơn số giờ đã gồm trong phí gửi.
    public int sendStorageMaxHours() {
        return Math.max(sendPickupHours(), settings.getInt(SEND_STORAGE_MAX_HOURS));
    }

    /// Giá đơn gửi hàng giữ [hours] giờ ở ô loại [cellType]: phí gửi của loại ô (ô vali có phí riêng, đắt hơn)
    /// đã gồm [#sendPickupHours] giờ, phần giờ vượt tính như thuê ô cùng loại — ô vali (XL) theo giá thuê ô vali,
    /// ô thường theo giá ô STANDARD (giá giờ, trần giá ngày). F2-G18: đơn gửi dùng được cả ô vali.
    public BigDecimal sendStoragePrice(String cellType, int hours) {
        String type = "XL".equalsIgnoreCase(cellType) ? "XL" : "STANDARD";
        return sendBaseFee(type).add(rentalPrice(type, Math.max(0, hours - sendPickupHours())));
    }

    public int dronePickupHours() {
        return settings.getInt(DRONE_PICKUP_HOURS);
    }

    /// 0 = không tự huỷ đơn drone chưa thanh toán.
    public int droneUnpaidCancelMinutes() {
        return settings.getInt(DRONE_UNPAID_CANCEL_MINUTES);
    }

    /// 0 = không tự huỷ đơn drone đã trả tiền mà chưa được tiếp nhận.
    public int droneDispatchTimeoutMinutes() {
        return settings.getInt(DRONE_DISPATCH_TIMEOUT_MINUTES);
    }

    public int dronePickupOfferSeconds() {
        return settings.getInt(DRONE_PICKUP_OFFER_SECONDS);
    }

    /// 0 = KTV đã nhận việc không bị thu hồi dù chưa tới lấy.
    public int dronePickupTimeoutMinutes() {
        return settings.getInt(DRONE_PICKUP_TIMEOUT_MINUTES);
    }

    /// 0 = không đánh dấu sự cố khi đã lấy hàng mà chậm phóng.
    public int droneLaunchTimeoutMinutes() {
        return settings.getInt(DRONE_LAUNCH_TIMEOUT_MINUTES);
    }

    /// 0 = đơn đang gặp sự cố chỉ đóng khi điều phối/admin xác nhận.
    public int droneBlockedTimeoutMinutes() {
        return settings.getInt(DRONE_BLOCKED_TIMEOUT_MINUTES);
    }

    /// F1-G19 — quá số phút này sau khi thả hàng mà drone chưa được xác nhận về trạm thì báo động.
    /// 0 = không giới hạn.
    public int droneReturnTimeoutMinutes() {
        return settings.getInt(DRONE_RETURN_TIMEOUT_MINUTES);
    }

    /// F1-G30 — drone dừng bất thường quá số phút này thì tự mở sự cố. 0 = tắt.
    public int droneStallMinutes() {
        return settings.getInt(DRONE_STALL_MINUTES);
    }

    /// F1-G30 — bán kính báo KTV đi thu hồi (mét); bán kính mở rộng không nhỏ hơn bán kính đầu.
    public int droneRecoveryOfferRadiusM() {
        return settings.getInt(DRONE_RECOVERY_OFFER_RADIUS_KM) * 1000;
    }

    public int droneRecoveryOfferMaxRadiusM() {
        return Math.max(droneRecoveryOfferRadiusM(), settings.getInt(DRONE_RECOVERY_OFFER_MAX_RADIUS_KM) * 1000);
    }
    public int droneMaxPickupMeters() {
        return settings.getInt(DRONE_MAX_PICKUP_METERS);
    }

    public int droneTechnicianLocationMaxAgeMinutes() {
        return settings.getInt(DRONE_TECHNICIAN_LOCATION_MAX_AGE_MINUTES);
    }

    /// 0 = không tự huỷ đơn drone nợ phụ thu cân lệch.
    public int droneSurchargeTimeoutMinutes() {
        return settings.getInt(DRONE_SURCHARGE_TIMEOUT_MINUTES);
    }

    public boolean droneFlightsSuspended() {
        return settings.getBoolean(DRONE_FLIGHTS_SUSPENDED);
    }

    /// Ngưỡng thời tiết đang áp dụng cho đặt đơn, phóng drone và bảng thời tiết.
    public record WeatherLimits(
            double maxWindSpeedKmh,
            double maxWindGustKmh,
            double minVisibilityMeters,
            double maxPrecipitationMm,
            boolean blockPrecipitationCodes,
            int windowMinutes,
            boolean blockWhenUnavailable,
            boolean checkEnabled) {
    }

    /// Tắt = admin đang thử nghiệm khi trời xấu: vẫn lấy dự báo để hiển thị nhưng không chặn bay ở đâu cả.
    public boolean weatherCheckEnabled() {
        return settings.getBoolean(WEATHER_CHECK_ENABLED);
    }

    public boolean weatherAutoStationPause() {
        return settings.getBoolean(WEATHER_AUTO_STATION_PAUSE);
    }

    public WeatherLimits weatherLimits() {
        return new WeatherLimits(
                settings.getInt(WEATHER_MAX_WIND_SPEED),
                settings.getInt(WEATHER_MAX_WIND_GUST),
                settings.getInt(WEATHER_MIN_VISIBILITY),
                settings.getDecimal(WEATHER_MAX_PRECIPITATION).doubleValue(),
                settings.getBoolean(WEATHER_BLOCK_PRECIPITATION_CODES),
                settings.getInt(WEATHER_WINDOW_MINUTES),
                settings.getBoolean(WEATHER_BLOCK_WHEN_UNAVAILABLE),
                weatherCheckEnabled());
    }

    public int droneReturnMinBatteryPercent() {
        return settings.getInt(DRONE_RETURN_MIN_BATTERY);
    }

    public int dronePickupConfirmMaxDistanceMeters() {
        return settings.getInt(DRONE_PICKUP_CONFIRM_MAX_DISTANCE);
    }

    public int dronePickupReofferCooldownMinutes() {
        return settings.getInt(DRONE_PICKUP_REOFFER_COOLDOWN_MINUTES);
    }

    public long lidAckTimeoutSeconds() {
        return settings.getLong(LID_ACK_TIMEOUT_SECONDS);
    }

    public long lidMotionTimeoutSeconds() {
        return settings.getLong(LID_MOTION_TIMEOUT_SECONDS);
    }

    public int lidMaxRetries() {
        return settings.getInt(LID_MAX_RETRIES);
    }

    public long lockerOfflineAfterSeconds() {
        return settings.getLong(LOCKER_OFFLINE_AFTER_SECONDS);
    }

    public double telemetryDepartedDistanceM() {
        return settings.getInt(TELEMETRY_DEPARTED_DISTANCE);
    }

    public double telemetryApproachDistanceM() {
        return settings.getInt(TELEMETRY_APPROACH_DISTANCE);
    }

    /// F1-G24 — số thập phân 0,3–3 m, dùng cho cả tủ nhận (chặng "Đã tới") và trạm về (tự xác nhận đã về).
    public double telemetryArrivalRadiusM() {
        return settings.getDecimal(TELEMETRY_ARRIVAL_RADIUS).doubleValue();
    }

    /// Được phóng trong khung [giờ bắt đầu, giờ kết thúc) theo giờ Việt Nam. Khung 0–24,
    /// hoặc cấu hình ngược (bắt đầu ≥ kết thúc), coi như không giới hạn.
    public boolean droneFlightAllowedAt(int hourOfDay) {
        int start = settings.getInt(DRONE_FLIGHT_START_HOUR);
        int end = settings.getInt(DRONE_FLIGHT_END_HOUR);
        if (start >= end) {
            return true;
        }
        return hourOfDay >= start && hourOfDay < end;
    }

    public String droneFlightWindowLabel() {
        return settings.getInt(DRONE_FLIGHT_START_HOUR) + ":00–" + settings.getInt(DRONE_FLIGHT_END_HOUR) + ":00";
    }

    /// 0 = không giới hạn tầm bay.
    public int droneMaxRouteMeters() {
        return settings.getInt(DRONE_MAX_ROUTE_METERS);
    }

    /// Quãng bay ngắn nhất giữa tủ gửi và tủ nhận; 0 = không giới hạn.
    public int droneMinRouteMeters() {
        return settings.getInt(DRONE_MIN_ROUTE_METERS);
    }

    /// Đơn DEMO được bay giữa hai tủ sát nhau (quay demo trong phòng) chỉ khi bật Indoor Demo ArUco.
    public boolean droneShortRouteAllowed(String fulfillmentMode) {
        return droneDemoIndoorArucoEnabled() && "DEMO".equalsIgnoreCase(fulfillmentMode);
    }

    /// 0 = không giới hạn số đơn drone đang mở của một khách.
    public int droneMaxOpenOrdersPerUser() {
        return settings.getInt(DRONE_MAX_OPEN_ORDERS);
    }

    /// Kích thước khoang hàng {dài, rộng, cao} cm.
    public int[] droneMaxParcelSizeCm() {
        return new int[] {
            settings.getInt(DRONE_MAX_PARCEL_LENGTH),
            settings.getInt(DRONE_MAX_PARCEL_WIDTH),
            settings.getInt(DRONE_MAX_PARCEL_HEIGHT)
        };
    }

    public BigDecimal droneMaxDeclaredValue() {
        return BigDecimal.valueOf(settings.getLong(DRONE_MAX_DECLARED_VALUE));
    }

    public int autoCancelHours() {
        return settings.getInt(AUTO_CANCEL_HOURS);
    }

    public int autoCancelUnpaidMinutes() {
        return settings.getInt(AUTO_CANCEL_UNPAID_MINUTES);
    }

    public int overdueReleaseHours() {
        return settings.getInt(OVERDUE_RELEASE_HOURS);
    }

    public int overtimeGracePeriodMinutes() {
        return settings.getInt(OVERTIME_GRACE_PERIOD_MINUTES);
    }

    public int boxIncidentPickupGraceHours() {
        return settings.getInt(BOX_INCIDENT_PICKUP_GRACE_HOURS);
    }

    public boolean rentalAutoReleaseEnabled() {
        return settings.getBoolean(RENTAL_AUTO_RELEASE_ENABLED);
    }

    public int reminderCooldownMinutes() {
        return settings.getInt(REMINDER_COOLDOWN_MINUTES);
    }

    public int rentalMinHours() {
        return settings.getInt(RENTAL_MIN_HOURS);
    }

    public int rentalMaxHours() {
        return Math.max(rentalMinHours(), settings.getInt(RENTAL_MAX_HOURS));
    }

    public int extendMaxHours() {
        return settings.getInt(EXTEND_MAX_HOURS);
    }

    /// Số mã giảm giá tối đa mỗi đơn; 0 = tạm ngưng mã giảm giá.
    public int maxVouchersPerOrder() {
        return Math.max(0, settings.getInt(MAX_VOUCHERS_PER_ORDER));
    }

    public boolean requirePaymentBeforeDrop() {
        return settings.getBoolean(REQUIRE_PAYMENT_BEFORE_DROP);
    }

    public boolean sendConfirmRequiresOpen() {
        return settings.getBoolean(SEND_CONFIRM_REQUIRES_OPEN);
    }

    public boolean blockUnpaidRentalAccess() {
        return settings.getBoolean(BLOCK_UNPAID_RENTAL_ACCESS);
    }

    /// Gửi mã mở tủ cho người nhận qua SMS. Bật mà máy chủ chưa nạp khoá nhà cung cấp
    /// thì vẫn không gửi được — notification-service báo lại `smsChannelAvailable=false`.
    public boolean receiverNotifySms() {
        return settings.getBoolean(RECEIVER_NOTIFY_SMS);
    }

    public boolean receiverNotifyEmail() {
        return settings.getBoolean(RECEIVER_NOTIFY_EMAIL);
    }

    /// Demo "drone cầm tay": camera tự tạo nhiệm vụ cho đơn DEMO chưa được KTV phóng. Chỉ có hiệu lực cùng Chế độ B.
    public boolean droneDemoIndoorHandheldEnabled() {
        return droneDemoIndoorArucoEnabled() && settings.getBoolean(DRONE_DEMO_INDOOR_HANDHELD_ENABLED);
    }

    public boolean droneDemoIndoorArucoEnabled() {
        return settings.getBoolean(DRONE_DEMO_INDOOR_ARUCO_ENABLED);
    }

    public int droneDemoHoldOpenSeconds() {
        return settings.getInt(DRONE_DEMO_HOLD_OPEN_SECONDS);
    }

    public int droneOpenLidMaxWaitSeconds() {
        return settings.getInt(DRONE_OPEN_LID_MAX_WAIT_SECONDS);
    }

    /// Độ cao tối đa (cm) tới mã ArUco ô đích để Pi drone được nhả hàng; 0 = tắt điều kiện độ cao.
    public int droneReleaseMaxHeightCm() {
        return settings.getInt(DRONE_RELEASE_MAX_HEIGHT_CM);
    }

    /// Số giây Pi drone chờ hạ đủ thấp trước khi báo không nhả hàng; 0 = chờ mãi.
    public int droneReleaseHeightTimeoutSeconds() {
        return settings.getInt(DRONE_RELEASE_HEIGHT_TIMEOUT_SECONDS);
    }

    /// Chế độ thử nắp theo ArUco (không cần đơn) — bật/tắt ở trang Nhật ký Drone & Tủ.
    public boolean droneLidTestEnabled() {
        return settings.getBoolean(DRONE_LID_TEST_ENABLED);
    }

    public long droneLidTestLockerId() {
        return settings.getLong(DRONE_LID_TEST_LOCKER_ID);
    }

    public int droneLidTestHoldSeconds() {
        return Math.max(1, settings.getInt(DRONE_LID_TEST_HOLD_SECONDS));
    }

    /// {mã ArUco → box id} từ chuỗi "0:39,1:40" (giữ thứ tự khai báo, bỏ mục viết sai).
    public java.util.Map<Integer, Long> droneLidTestTargets() {
        java.util.Map<Integer, Long> targets = new java.util.LinkedHashMap<>();
        String raw = settings.getString(DRONE_LID_TEST_MARKERS);
        if (raw == null) {
            return targets;
        }
        for (String item : raw.split(",")) {
            String[] pair = item.trim().split(":");
            if (pair.length != 2) {
                continue;
            }
            try {
                targets.put(Integer.parseInt(pair[0].trim()), Long.parseLong(pair[1].trim()));
            } catch (NumberFormatException ignored) {
                // mục sai định dạng: bỏ qua
            }
        }
        return targets;
    }

    public boolean droneDemoEnabled() {
        return settings.getBoolean(DRONE_DEMO_ENABLED);
    }

    /// F1-G30 — chế độ thử sự cố drone đứng yên (chỉ GPS + kết nối Pixhawk, không xét toạ độ tủ).
    public boolean droneStallTestEnabled() {
        return settings.getBoolean(DRONE_STALL_TEST_ENABLED);
    }

    /// Danh sách rỗng = mọi người được dùng DEMO.
    public boolean droneDemoAllowedFor(Long userId) {
        String allowed = settings.getString(DRONE_DEMO_ALLOWED_USER_IDS);
        if (allowed.isBlank()) {
            return true;
        }
        String expected = String.valueOf(userId);
        return Arrays.stream(allowed.split(",")).map(String::trim).anyMatch(expected::equals);
    }

    public long droneDemoStageDelayMs() {
        return settings.getLong(DRONE_DEMO_STAGE_DELAY_MS);
    }

    public int droneMinPreflightBatteryPercent() {
        return settings.getInt(DRONE_MIN_PREFLIGHT_BATTERY);
    }

    public int droneMaxPayloadWeightGrams() {
        return settings.getInt(DRONE_MAX_PAYLOAD_WEIGHT);
    }

    public IncidentPolicy incidentPolicy() {
        boolean enabled = settings.getBoolean(INCIDENT_POLICY_ENABLED);
        BigDecimal rate = settings.getDecimal(INCIDENT_COMPENSATION_RATE);
        BigDecimal cap = settings.getDecimal(INCIDENT_COMPENSATION_CAP);
        boolean freeRedelivery = settings.getBoolean(INCIDENT_FREE_REDELIVERY);
        boolean refundShippingFee = settings.getBoolean(INCIDENT_REFUND_SHIPPING_FEE);
        int recoverySlaHours = settings.getInt(INCIDENT_RECOVERY_SLA_HOURS);
        boolean approvalRequired = settings.getBoolean(INCIDENT_APPROVAL_REQUIRED);
        boolean disputeAllowed = settings.getBoolean(INCIDENT_DISPUTE_ALLOWED);
        String version = "INCIDENT-" + Integer.toUnsignedString(Objects.hash(
                enabled, rate, cap, freeRedelivery, refundShippingFee,
                recoverySlaHours, approvalRequired, disputeAllowed), 16);
        return new IncidentPolicy(
                version, enabled, rate, cap, freeRedelivery, refundShippingFee,
                recoverySlaHours, approvalRequired, disputeAllowed);
    }

    public boolean droneBlackboxTelemetrySnapshotEnabled() {
        return settings.getBoolean(DRONE_BLACKBOX_SNAPSHOT_ENABLED);
    }

    public int droneBlackboxTelemetrySnapshotIntervalSeconds() {
        return settings.getInt(DRONE_BLACKBOX_SNAPSHOT_INTERVAL_SECONDS);
    }

    public int droneBlackboxTelemetrySnapshotMaxPoints() {
        return settings.getInt(DRONE_BLACKBOX_SNAPSHOT_MAX_POINTS);
    }

    public int droneBlackboxTrackPointMinIntervalMs() {
        return settings.getInt(DRONE_BLACKBOX_TRACK_MIN_INTERVAL_MS);
    }

    public double droneBlackboxImpactThresholdMs2() {
        return settings.getDecimal(DRONE_BLACKBOX_IMPACT_THRESHOLD_MS2).doubleValue();
    }

    public double droneBlackboxExtremeTiltDeg() {
        return settings.getDecimal(DRONE_BLACKBOX_EXTREME_TILT_DEG).doubleValue();
    }

    public boolean droneBlackboxDemoAutoRecordEnabled() {
        return settings.getBoolean(DRONE_BLACKBOX_DEMO_AUTO_RECORD);
    }

    public String droneBlackboxDefaultDroneCode() {
        return settings.getString(DRONE_BLACKBOX_DEFAULT_DRONE_CODE);
    }

    public boolean droneIncidentRequireStorageReceiptConfirmation() {
        return settings.getBoolean(DRONE_INCIDENT_REQUIRE_STORAGE_RECEIPT);
    }

    public int droneIncidentStationHoldHours() {
        return settings.getInt(DRONE_INCIDENT_STATION_HOLD_HOURS);
    }

    public record IncidentPolicy(
            String version,
            boolean enabled,
            BigDecimal compensationRate,
            BigDecimal compensationCap,
            boolean freeRedelivery,
            boolean refundShippingFee,
            int recoverySlaHours,
            boolean approvalRequired,
            boolean disputeAllowed) {
    }
}
