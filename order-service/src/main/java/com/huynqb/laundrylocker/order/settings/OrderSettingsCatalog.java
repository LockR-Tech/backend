package com.huynqb.laundrylocker.order.settings;

import com.huynqb.laundrylocker.common.settings.SettingDefinition;
import com.huynqb.laundrylocker.common.settings.SettingsCatalog;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

import static com.huynqb.laundrylocker.common.settings.SettingDefinition.bool;
import static com.huynqb.laundrylocker.common.settings.SettingDefinition.decimal;
import static com.huynqb.laundrylocker.common.settings.SettingDefinition.integer;
import static com.huynqb.laundrylocker.common.settings.SettingDefinition.integerList;
import static com.huynqb.laundrylocker.common.settings.SettingDefinition.string;

/// Quy tắc nghiệp vụ của order-service admin chỉnh được (ADR-0005).
/// Key giữ nguyên tên property cũ ⇒ biến môi trường đang đặt trên VM vẫn là mặc định.
@Component
public class OrderSettingsCatalog implements SettingsCatalog {

    public static final String SEND_BASE_FEE = "app.order.send-base-fee";
    public static final String SEND_BASE_FEE_XL = "app.order.send-base-fee-xl";
    public static final String DRONE_DELIVERY_FEE = "app.order.drone-delivery-fee";
    public static final String RENTAL_RATE_STANDARD = "app.order.rental-rate-standard";
    public static final String RENTAL_RATE_XL = "app.order.rental-rate-xl";
    public static final String RENTAL_DAILY_RATE_STANDARD = "app.order.rental-daily-rate-standard";
    public static final String RENTAL_DAILY_RATE_XL = "app.order.rental-daily-rate-xl";
    public static final String STORAGE_ITEM_FEE = "app.order.storage-item-fee";
    public static final String OVERTIME_FEE_PER_HOUR = "app.order.pickup-overtime-fee-per-hour";
    public static final String MAX_OVERTIME_FEE = "app.order.pickup-max-overtime-fee";
    public static final String MAX_OVERTIME_PERCENT = "app.order.pickup-max-overtime-percent";
    public static final String RENTAL_OVERTIME_RATE_PERCENT = "app.order.rental-overtime-rate-percent";
    public static final String SEND_PICKUP_HOURS = "app.order.send-pickup-hours-limit";
    public static final String SEND_STORAGE_MAX_HOURS = "app.order.send-storage-max-hours";
    public static final String SEND_STORAGE_QUICK_HOURS = "app.order.send-storage-quick-hours";
    public static final String DRONE_PICKUP_HOURS = "app.order.drone-pickup-hours-limit";
    public static final String AUTO_CANCEL_HOURS = "app.order.auto-cancel-hours";
    public static final String DRONE_UNPAID_CANCEL_MINUTES = "app.order.drone-unpaid-cancel-minutes";
    public static final String DRONE_DISPATCH_TIMEOUT_MINUTES = "app.order.drone-dispatch-timeout-minutes";
    public static final String DRONE_SURCHARGE_TIMEOUT_MINUTES = "app.order.drone-surcharge-timeout-minutes";
    public static final String DRONE_PICKUP_OFFER_SECONDS = "app.order.drone-pickup-offer-seconds";
    public static final String DRONE_PICKUP_TIMEOUT_MINUTES = "app.order.drone-pickup-timeout-minutes";
    public static final String DRONE_LAUNCH_TIMEOUT_MINUTES = "app.order.drone-launch-timeout-minutes";
    public static final String DRONE_BLOCKED_TIMEOUT_MINUTES = "app.order.drone-blocked-timeout-minutes";
    public static final String DRONE_RETURN_TIMEOUT_MINUTES = "app.order.drone-return-timeout-minutes";
    public static final String DRONE_MAX_PICKUP_METERS = "app.order.drone-max-pickup-meters";
    public static final String DRONE_TECHNICIAN_LOCATION_MAX_AGE_MINUTES =
            "app.order.drone-technician-location-max-age-minutes";
    public static final String DRONE_FLIGHTS_SUSPENDED = "app.order.drone-flights-suspended";
    public static final String DRONE_FLIGHT_START_HOUR = "app.order.drone-flight-start-hour";
    public static final String DRONE_FLIGHT_END_HOUR = "app.order.drone-flight-end-hour";
    public static final String DRONE_MAX_ROUTE_METERS = "app.order.drone-max-route-meters";
    public static final String DRONE_MIN_ROUTE_METERS = "app.order.drone-min-route-meters";
    public static final String DRONE_MAX_OPEN_ORDERS = "app.order.drone-max-open-orders-per-user";
    public static final String DRONE_MAX_PARCEL_LENGTH = "app.order.drone-max-parcel-length-cm";
    public static final String DRONE_MAX_PARCEL_WIDTH = "app.order.drone-max-parcel-width-cm";
    public static final String DRONE_MAX_PARCEL_HEIGHT = "app.order.drone-max-parcel-height-cm";
    public static final String DRONE_MAX_DECLARED_VALUE = "app.order.drone-max-declared-value";
    public static final String AUTO_CANCEL_UNPAID_MINUTES = "app.order.auto-cancel-unpaid-minutes";
    public static final String OVERDUE_RELEASE_HOURS = "app.order.overdue-release-hours";
    public static final String OVERTIME_GRACE_PERIOD_MINUTES = "app.order.overtime-grace-period-minutes";
    public static final String BOX_INCIDENT_PICKUP_GRACE_HOURS = "app.order.box-incident-pickup-grace-hours";
    public static final String RENTAL_AUTO_RELEASE_ENABLED = "app.order.rental-auto-release-enabled";
    public static final String REMINDER_COOLDOWN_MINUTES = "app.order.reminder-cooldown-minutes";
    public static final String RENTAL_MIN_HOURS = "app.order.rental-min-hours";
    public static final String RENTAL_MAX_HOURS = "app.order.rental-max-hours";
    public static final String RENTAL_DEFAULT_HOURS = "app.order.rental-default-hours";
    public static final String RENTAL_QUICK_HOURS = "app.order.rental-quick-hours";
    public static final String EXTEND_DEFAULT_HOURS = "app.order.extend-default-hours";
    public static final String EXTEND_MAX_HOURS = "app.order.extend-max-hours";
    public static final String REQUIRE_PAYMENT_BEFORE_DROP = "app.order.require-payment-before-drop";
    public static final String SEND_CONFIRM_REQUIRES_OPEN = "app.order.send-confirm-requires-open";
    public static final String BLOCK_UNPAID_RENTAL_ACCESS = "app.order.block-unpaid-rental-access";
    public static final String DRONE_DEMO_ENABLED = "app.drone.demo.enabled";
    public static final String DRONE_DEMO_ALLOWED_USER_IDS = "app.drone.demo.allowed-user-ids";
    public static final String DRONE_DEMO_STAGE_DELAY_MS = "app.drone.demo.stage-delay-ms";
    public static final String DRONE_DEMO_INDOOR_ARUCO_ENABLED = "app.drone.demo.indoor-aruco-enabled";
    public static final String DRONE_DEMO_INDOOR_HANDHELD_ENABLED = "app.drone.demo.indoor-handheld-enabled";
    public static final String DRONE_DEMO_HOLD_OPEN_SECONDS = "app.drone.demo.hold-open-seconds";
    public static final String DRONE_OPEN_LID_MAX_WAIT_SECONDS = "app.drone.delivery.open-lid-max-wait-seconds";
    /// Nắp ô đã mở nhưng Pi drone chỉ nhả hàng khi camera đo độ cao tới mã ArUco ô đích ≤ ngưỡng này (cm). 0 = tắt.
    public static final String DRONE_RELEASE_MAX_HEIGHT_CM = "app.drone.delivery.release-max-height-cm";
    /// Pi drone chờ hạ xuống dưới ngưỡng độ cao chừng này giây (tính từ lúc nắp mở) rồi bỏ cuộc, báo không nhả. 0 = chờ mãi.
    public static final String DRONE_RELEASE_HEIGHT_TIMEOUT_SECONDS = "app.drone.delivery.release-height-timeout-seconds";
    /// Chế độ thử nắp theo ArUco (trang Nhật ký Drone & Tủ): camera thấy mã ⇒ mở nắp ô tương ứng, chờ, đóng. Không cần đơn.
    public static final String DRONE_LID_TEST_ENABLED = "app.drone.lid-test.enabled";
    public static final String DRONE_LID_TEST_LOCKER_ID = "app.drone.lid-test.locker-id";
    public static final String DRONE_LID_TEST_MARKERS = "app.drone.lid-test.markers";
    public static final String DRONE_LID_TEST_HOLD_SECONDS = "app.drone.lid-test.hold-seconds";
    /// F1-G30 — chế độ thử sự cố đứng yên: chỉ cần GPS + Pi nghe được Pixhawk, không cần autopilot báo đang bay,
    /// không cần toạ độ tủ. Bật ⇒ tắt bay giả lập; tắt ⇒ bật lại bay giả lập (xem `linkedChanges`).
    public static final String DRONE_STALL_TEST_ENABLED = "app.drone.stall-test.enabled";
    public static final String DRONE_MIN_PREFLIGHT_BATTERY = "app.order.drone-min-preflight-battery-percent";
    public static final String DRONE_DEFAULT_PARCEL_WEIGHT = "app.order.drone-default-parcel-weight-grams";
    public static final String DRONE_MAX_PAYLOAD_WEIGHT = "app.order.drone-max-payload-weight-grams";
    public static final String DRONE_BASE_WEIGHT = "app.order.drone-base-weight-grams";
    public static final String DRONE_WEIGHT_STEP = "app.order.drone-weight-step-grams";
    public static final String DRONE_WEIGHT_STEP_FEE = "app.order.drone-weight-step-fee";
    public static final String DRONE_WEIGHT_OPTIONS = "app.order.drone-weight-options-grams";
    public static final String DRONE_WEIGHT_TOLERANCE = "app.order.drone-weight-tolerance-grams";
    public static final String RECEIVER_NOTIFY_SMS = "app.order.receiver-notify-sms";
    public static final String RECEIVER_NOTIFY_EMAIL = "app.order.receiver-notify-email";
    public static final String INCIDENT_POLICY_ENABLED = "app.order.incident-policy-enabled";
    public static final String INCIDENT_COMPENSATION_RATE = "app.order.incident-compensation-rate";
    public static final String INCIDENT_COMPENSATION_CAP = "app.order.incident-compensation-cap";
    public static final String INCIDENT_FREE_REDELIVERY = "app.order.incident-free-redelivery";
    public static final String INCIDENT_REFUND_SHIPPING_FEE = "app.order.incident-refund-shipping-fee";
    public static final String INCIDENT_RECOVERY_SLA_HOURS = "app.order.incident-recovery-sla-hours";
    public static final String INCIDENT_APPROVAL_REQUIRED = "app.order.incident-approval-required";
    public static final String INCIDENT_DISPUTE_ALLOWED = "app.order.incident-dispute-allowed";
    public static final String DRONE_INCIDENT_REQUIRE_STORAGE_RECEIPT =
            "app.drone.incident.require-storage-receipt-confirmation";
    public static final String DRONE_INCIDENT_STATION_HOLD_HOURS = "app.drone.incident.station-hold-hours";
    public static final String MAX_VOUCHERS_PER_ORDER = "app.order.max-vouchers-per-order";
    public static final String DRONE_RETURN_MIN_BATTERY = "app.order.drone-return-min-battery-percent";
    public static final String DRONE_PICKUP_REOFFER_COOLDOWN_MINUTES = "app.order.drone-pickup-reoffer-cooldown-minutes";
    public static final String DRONE_PICKUP_CONFIRM_MAX_DISTANCE = "app.order.drone-pickup-confirm-max-distance-meters";
    /// F1-G30 — drone đứng yên / mất tín hiệu giữa chuyến quá số phút này ⇒ hệ thống tự mở sự cố. 0 = tắt.
    public static final String DRONE_STALL_MINUTES = "app.order.drone-stall-minutes";
    /// F1-G30 — báo mọi KTV đang trực trong bán kính này đi thu hồi; không ai thì mở rộng tới bán kính tối đa.
    public static final String DRONE_RECOVERY_OFFER_RADIUS_KM = "app.order.drone-recovery-offer-radius-km";
    public static final String DRONE_RECOVERY_OFFER_MAX_RADIUS_KM = "app.order.drone-recovery-offer-max-radius-km";
    // Key thời tiết, nắp tủ, telemetry giữ tên property cũ (trước chỉ đặt được bằng biến môi trường).
    public static final String WEATHER_CHECK_ENABLED = "app.drone.weather.check-enabled";
    public static final String WEATHER_MAX_WIND_SPEED = "app.drone.weather.max-wind-speed-kmh";
    public static final String WEATHER_MAX_WIND_GUST = "app.drone.weather.max-wind-gust-kmh";
    public static final String WEATHER_MIN_VISIBILITY = "app.drone.weather.min-visibility-meters";
    public static final String WEATHER_MAX_PRECIPITATION = "app.drone.weather.max-precipitation-mm";
    public static final String WEATHER_BLOCK_PRECIPITATION_CODES = "app.drone.weather.block-precipitation-codes";
    public static final String WEATHER_WINDOW_MINUTES = "app.drone.weather.forecast-window-minutes";
    public static final String WEATHER_BLOCK_WHEN_UNAVAILABLE = "app.drone.weather.block-when-unavailable";
    public static final String WEATHER_AUTO_STATION_PAUSE = "app.drone.weather.auto-station-pause";
    public static final String LID_ACK_TIMEOUT_SECONDS = "app.drone.delivery.lid-ack-timeout-seconds";
    public static final String LID_MOTION_TIMEOUT_SECONDS = "app.drone.delivery.lid-motion-timeout-seconds";
    public static final String LID_MAX_RETRIES = "app.drone.delivery.lid-max-retries";
    public static final String LOCKER_OFFLINE_AFTER_SECONDS = "app.drone.delivery.locker-offline-after-seconds";
    public static final String TELEMETRY_DEPARTED_DISTANCE = "app.drone.telemetry.departed-distance-m";
    public static final String TELEMETRY_APPROACH_DISTANCE = "app.drone.telemetry.approach-distance-m";
    public static final String TELEMETRY_ARRIVAL_RADIUS = "app.drone.telemetry.arrival-radius-m";
    public static final String DRONE_BLACKBOX_SNAPSHOT_ENABLED = "app.drone.blackbox.telemetry-snapshot-enabled";
    public static final String DRONE_BLACKBOX_SNAPSHOT_INTERVAL_SECONDS =
            "app.drone.blackbox.telemetry-snapshot-interval-seconds";
    public static final String DRONE_BLACKBOX_SNAPSHOT_MAX_POINTS = "app.drone.blackbox.telemetry-snapshot-max-points";
    public static final String DRONE_BLACKBOX_TRACK_MIN_INTERVAL_MS =
            "app.drone.blackbox.track-point-min-interval-ms";
    public static final String DRONE_BLACKBOX_IMPACT_THRESHOLD_MS2 = "app.drone.blackbox.impact-threshold-ms2";
    public static final String DRONE_BLACKBOX_EXTREME_TILT_DEG = "app.drone.blackbox.extreme-tilt-deg";
    public static final String DRONE_BLACKBOX_DEMO_AUTO_RECORD = "app.drone.blackbox.demo-auto-record-enabled";
    public static final String DRONE_BLACKBOX_DEFAULT_DRONE_CODE = "app.drone.blackbox.default-drone-code";

    private static final String PRICING = "Giá & phí";
    private static final String DEADLINES = "Thời hạn & tự động hoá";
    private static final String RENTAL = "Thuê tủ";
    private static final String PAYMENT = "Thanh toán";
    private static final String DRONE = "Giao hàng drone";
    private static final String DRONE_DEMO = "Mô phỏng & Thử nghiệm Drone";
    private static final String RECEIVER = "Thông báo cho người nhận";
    private static final String INCIDENT = "Sự cố & bồi thường";
    private static final String VOUCHER = "Mã giảm giá";
    private static final String WEATHER = "Thời tiết & điều kiện bay";
    private static final String DRONE_LINK = "Kết nối tủ & định vị drone";
    private static final String DRONE_BLACKBOX = "Hộp đen & Telemetry Drone";

    /// Thử sự cố đứng yên cần đơn drone thật (đơn DEMO không gửi telemetry vào đường bay) ⇒ bật nó thì tắt bay
    /// giả lập, tắt nó thì bật lại bay giả lập.
    @Override
    public Map<String, String> linkedChanges(String key, String value) {
        if (DRONE_STALL_TEST_ENABLED.equals(key)) {
            return Map.of(DRONE_DEMO_ENABLED, String.valueOf(!Boolean.parseBoolean(value)));
        }
        return Map.of();
    }

    @Override
    public List<SettingDefinition> definitions() {
        return List.of(
                integer(SEND_BASE_FEE, PRICING, "Phí gửi hàng qua tủ",
                        "Giá mỗi đơn gửi hàng vào ô thường; đã gồm số giờ ở \"Hạn người nhận lấy hàng gửi\". Giờ giữ hàng "
                                + "vượt mức tính theo giá thuê ô tiêu chuẩn. Ô vali có phí riêng. Áp dụng cho đơn tạo sau khi lưu.",
                        15000, 0, 100_000_000, "VND").asPublic(),
                integer(SEND_BASE_FEE_XL, PRICING, "Phí gửi hàng vào ô vali",
                        "Giá mỗi đơn gửi hàng vào ô vali (XL), thường cao hơn phí gửi ô thường; đã gồm số giờ ở \"Hạn người "
                                + "nhận lấy hàng gửi\". Giờ giữ hàng vượt mức tính theo giá thuê ô XL. Áp dụng cho đơn tạo sau khi lưu.",
                        30000, 0, 100_000_000, "VND").asPublic(),
                integer(DRONE_DELIVERY_FEE, PRICING, "Phí giao hàng drone",
                        "Giá cơ bản mỗi đơn giao bằng drone, đã gồm khối lượng cơ bản.", 15000, 0, 100_000_000, "VND").asPublic(),
                integer(DRONE_WEIGHT_STEP_FEE, PRICING, "Phụ phí drone mỗi nấc khối lượng",
                        "Cộng thêm cho mỗi nấc khối lượng (kể cả nấc chưa trọn) vượt khối lượng cơ bản. 0 = giá đồng nhất.",
                        3000, 0, 10_000_000, "VND").asPublic(),
                integer(RENTAL_RATE_STANDARD, PRICING, "Giá thuê ô tiêu chuẩn",
                        "Giá mỗi giờ thuê ô tiêu chuẩn (mọi loại ô không phải XL).", 5000, 0, 10_000_000, "VND/giờ").asPublic(),
                integer(RENTAL_RATE_XL, PRICING, "Giá thuê ô XL",
                        "Giá mỗi giờ thuê ô cỡ XL (ô vali); cũng là giá mỗi giờ giữ hàng vượt mức của đơn gửi vào ô vali.", 10000, 0, 10_000_000, "VND/giờ").asPublic(),
                integer(RENTAL_DAILY_RATE_STANDARD, PRICING, "Giá thuê ô tiêu chuẩn theo ngày",
                        "Giá mỗi 24 giờ thuê ô tiêu chuẩn, cũng là trần của phần giờ lẻ trong ngày: thuê 30 giờ = "
                                + "1 ngày + min(6 × giá giờ, giá ngày). 0 = không có giá ngày, chỉ tính theo giờ.",
                        40000, 0, 100_000_000, "VND/ngày").asPublic(),
                integer(RENTAL_DAILY_RATE_XL, PRICING, "Giá thuê ô XL theo ngày",
                        "Như giá ngày ô tiêu chuẩn, cho ô cỡ XL. 0 = chỉ tính theo giờ.",
                        80000, 0, 100_000_000, "VND/ngày").asPublic(),
                integer(STORAGE_ITEM_FEE, PRICING, "Phí lưu trữ mỗi món",
                        "Đơn giá mỗi dòng hàng khi tạo đơn lưu trữ có danh sách món.", 5000, 0, 10_000_000, "VND").asPublic(),
                integer(OVERTIME_FEE_PER_HOUR, PRICING, "Phí quá hạn mỗi giờ",
                        "Đơn gửi hàng: tính theo số giờ trọn vẹn sau hạn lấy hàng.", 500, 0, 10_000_000, "VND/giờ").asPublic(),
                integer(MAX_OVERTIME_FEE, PRICING, "Trần phí quá hạn",
                        "Đơn gửi hàng: phí quá hạn không vượt số tiền này.", 50000, 0, 100_000_000, "VND").asPublic(),
                integer(MAX_OVERTIME_PERCENT, PRICING, "Trần phí quá hạn theo % giá đơn",
                        "Đơn gửi hàng: phí quá hạn không vượt tỉ lệ này của giá đơn (không tính phí quá hạn đã cộng).",
                        50, 0, 1000, "%").asPublic(),

                integer(SEND_PICKUP_HOURS, DEADLINES, "Hạn người nhận lấy hàng gửi",
                        "Số giờ giữ hàng đã gồm trong phí gửi, tính từ lúc người gửi bỏ hàng vào ô. Người gửi chọn "
                                + "giữ lâu hơn thì trả thêm phần giờ vượt theo giá thuê của loại ô.", 48, 1, 720, "giờ").asPublic(),
                integer(SEND_STORAGE_MAX_HOURS, DEADLINES, "Số giờ giữ hàng gửi tối đa",
                        "Tổng số giờ người gửi được chọn (kể cả gia hạn). Nhỏ hơn hạn lấy hàng gửi thì coi bằng hạn đó.",
                        168, 1, 8760, "giờ").asPublic(),
                integerList(SEND_STORAGE_QUICK_HOURS, DEADLINES, "Nút chọn nhanh số giờ giữ hàng gửi",
                        "Danh sách giờ hiển thị trên app, phân tách bằng dấu phẩy.", "48,72,96,168", 1, 8760, "giờ").asPublic(),
                integer(DRONE_PICKUP_HOURS, DEADLINES, "Hạn lấy hàng giao bằng drone",
                        "Tính từ lúc drone thả hàng vào ô.", 24, 1, 720, "giờ").asPublic(),
                integer(AUTO_CANCEL_HOURS, DEADLINES, "Tự huỷ đơn chưa bỏ hàng sau",
                        "Đơn chưa xác nhận bỏ hàng sau thời gian này bị huỷ và nhả ô. Nên đặt ≤ quy tắc «Thời gian giữ chỗ ô» của tủ.", 24, 1, 720, "giờ"),
                integer(DRONE_UNPAID_CANCEL_MINUTES, DEADLINES, "Tự huỷ đơn drone chưa thanh toán sau",
                        "Đơn drone chưa trả tiền vẫn giữ ô ở tủ nhận; quá thời gian này thì huỷ và nhả ô. "
                                + "0 = không tự huỷ.", 30, 0, 10_080, "phút").asPublic(),
                integer(DRONE_DISPATCH_TIMEOUT_MINUTES, DEADLINES, "Tự đóng đơn drone đã trả tiền mà không có KTV nhận lấy hàng sau",
                        "Tính từ lúc thanh toán: không kỹ thuật viên drone nào nhận lấy hàng thì đơn kết thúc "
                                + "\"giao không hoàn tất\" và được hoàn tiền. 0 = không tự đóng.",
                        120, 0, 10_080, "phút").asPublic(),
                integer(DRONE_PICKUP_OFFER_SECONDS, DEADLINES, "Thời gian KTV drone trả lời lời mời lấy hàng",
                        "Quá thời gian này mà KTV chưa nhận thì hệ thống mời người rảnh gần kế tiếp.",
                        180, 30, 3600, "giây").asPublic(),
                integer(DRONE_PICKUP_TIMEOUT_MINUTES, DEADLINES, "Hạn KTV drone tới lấy hàng sau khi nhận việc",
                        "Quá hạn mà chưa xác nhận đã lấy hàng thì việc được chuyển cho KTV khác. 0 = không giới hạn.",
                        60, 0, 1440, "phút"),
                integer(DRONE_LAUNCH_TIMEOUT_MINUTES, DEADLINES, "Hạn phóng drone sau khi đã lấy hàng",
                        "Quá hạn mà drone chưa cất cánh thì đơn bị đánh dấu đang gặp sự cố để điều phối và admin xử lý. "
                                + "0 = không giới hạn.", 120, 0, 1440, "phút"),
                integer(DRONE_BLOCKED_TIMEOUT_MINUTES, DEADLINES, "Tự đóng đơn drone đang gặp sự cố sau",
                        "Đơn đã thanh toán nhưng không phục vụ được (phiếu sự cố drone/tủ/bãi đáp, tạm dừng bay). "
                                + "Quá thời gian này mà chưa hết sự cố và chưa ai xử lý thì đơn kết thúc "
                                + "\"giao không hoàn tất\" và được hoàn tiền. 0 = chỉ đóng khi có người xác nhận.",
                        30, 0, 10_080, "phút").asPublic(),
                integer(DRONE_RETURN_TIMEOUT_MINUTES, DEADLINES, "Hạn drone bay về trạm sau khi thả hàng",
                        "Tính từ lúc hàng vào ô tủ nhận. Quá hạn mà chưa ai xác nhận drone đã về trạm thì drone chuyển "
                                + "\"Lỗi\" kèm phiếu sự cố và báo admin, KTV phụ trách. 0 = không giới hạn.",
                        30, 0, 1440, "phút"),
                integer(DRONE_SURCHARGE_TIMEOUT_MINUTES, DEADLINES, "Tự huỷ đơn drone nợ phụ thu cân lệch sau",
                        "Tính từ lúc nạp hàng. Quá hạn thì huỷ, nhả drone, hoàn phần đã trả và trả kiện cho người gửi. "
                                + "0 = không tự huỷ.", 60, 0, 10_080, "phút").asPublic(),
                integer(AUTO_CANCEL_UNPAID_MINUTES, DEADLINES, "Tự huỷ đơn chưa thanh toán sau",
                        "Đơn mới tạo chưa thanh toán sẽ tự động bị huỷ và giải phóng ô tủ sau số phút này nếu khách không hoàn tất thanh toán.",
                        15, 1, 180, "phút").asPublic(),
                integer(OVERDUE_RELEASE_HOURS, DEADLINES, "Nhả ô quá hạn sau",
                        "Số giờ sau hạn lấy hàng thì đơn chuyển sang Quá hạn (đồ dời vào kho) và nhả ô. 0 = không tự nhả (tiếp tục lưu giữ tại tủ và tính phí quá hạn).", 72, 0, 720, "giờ").asPublic(),
                integer(BOX_INCIDENT_PICKUP_GRACE_HOURS, DEADLINES, "Thời gian lấy đồ thêm sau khi xử lý sự cố ô",
                        "Ô của đơn đang có hàng bị báo sự cố: phí quá giờ dừng trong lúc chờ KTV. Xử lý xong, hạn lấy "
                                + "đồ được cộng bù đúng thời gian bị kẹt và thêm số giờ này để khách kịp tới lấy.",
                        2, 0, 72, "giờ").asPublic(),
                integer(OVERTIME_GRACE_PERIOD_MINUTES, DEADLINES, "Thời gian ân hạn phí quá giờ khi thanh toán",
                        "Sau khi khách nộp phí quá hạn, hệ thống đóng băng phí trong số phút này để khách mở tủ lấy đồ mà không bị phát sinh thêm tiền. 0 = không ân hạn.", 15, 0, 180, "phút").asPublic(),
                integer(REMINDER_COOLDOWN_MINUTES, DEADLINES, "Khoảng cách nhắc quá hạn",
                        "Không gửi nhắc lấy hàng cho cùng một đơn dày hơn khoảng này.", 60, 5, 10_080, "phút"),

                bool(RENTAL_AUTO_RELEASE_ENABLED, RENTAL, "Tự động dời hàng thuê tủ về kho khi quá hạn",
                        "Bật để đơn thuê tủ quá hạn bị dời về kho sau 'Nhả ô quá hạn sau' giờ. Tắt (mặc định) để đồ luôn ở trong tủ và tiếp tục tính phí thuê/quá giờ đến khi khách tự lấy đồ.", false).asPublic(),
                integer(RENTAL_MIN_HOURS, RENTAL, "Số giờ thuê tối thiểu", "", 1, 1, 720, "giờ").asPublic(),
                integer(RENTAL_MAX_HOURS, RENTAL, "Số giờ thuê tối đa", "", 720, 1, 8760, "giờ").asPublic(),
                integer(RENTAL_DEFAULT_HOURS, RENTAL, "Số giờ thuê mặc định trên app", "", 4, 1, 8760, "giờ").asPublic(),
                integerList(RENTAL_QUICK_HOURS, RENTAL, "Nút chọn nhanh số giờ thuê",
                        "Danh sách giờ hiển thị trên app, phân tách bằng dấu phẩy.", "2,4,8,12,24", 1, 8760, "giờ").asPublic(),
                integer(EXTEND_DEFAULT_HOURS, RENTAL, "Số giờ gia hạn mặc định trên app", "", 2, 1, 8760, "giờ").asPublic(),
                integer(EXTEND_MAX_HOURS, RENTAL, "Số giờ gia hạn tối đa mỗi lần", "", 24, 1, 8760, "giờ").asPublic(),
                integer(RENTAL_OVERTIME_RATE_PERCENT, RENTAL, "Phí ở quá giờ thuê (theo % giá thuê)",
                        "Mỗi giờ ở quá hạn thuê (giờ đã bắt đầu tính trọn giờ) = giá thuê mỗi giờ của loại ô × tỉ lệ "
                                + "này. Tối thiểu 100% để ở quá giờ không rẻ hơn gia hạn; không áp trần phí quá hạn "
                                + "của đơn gửi hàng.", 100, 100, 1000, "%").asPublic(),

                integer(MAX_VOUCHERS_PER_ORDER, VOUCHER, "Số mã giảm giá tối đa mỗi đơn",
                        "Số mã giảm giá khách được áp vào một đơn (gửi hàng, thuê ô, giao drone). 0 = tạm ngưng "
                                + "mọi mã giảm giá. Lớn hơn 1 thì chỉ các mã đánh dấu \"dùng kèm được\" mới cộng dồn "
                                + "với nhau. Điểm thưởng luôn dùng được thêm, không tính vào số mã.",
                        1, 0, 5, "mã").asPublic(),

                bool(REQUIRE_PAYMENT_BEFORE_DROP, PAYMENT, "Bắt buộc thanh toán trước khi bỏ hàng",
                        "Chặn mở ô bỏ hàng, xác nhận bỏ hàng và kết thúc thuê khi đơn chưa thanh toán.",
                        true).asPublic(),
                bool(SEND_CONFIRM_REQUIRES_OPEN, PAYMENT, "Chỉ xác nhận bỏ hàng sau khi đã mở ô",
                        "Đơn gửi hàng chỉ được xác nhận đã bỏ hàng khi ô đã từng được mở bằng mã gửi.", true)
                        .asPublic(),
                bool(BLOCK_UNPAID_RENTAL_ACCESS, RENTAL, "Chặn mở ô thuê khi còn nợ tiền gia hạn",
                        "Gia hạn làm đơn thuê chưa thanh toán; bật để PIN không mở được ô cho tới khi trả.",
                        false).asPublic(),

                bool(RECEIVER_NOTIFY_SMS, RECEIVER, "Gửi mã mở tủ qua SMS",
                        "Nhắn mã và hạn lấy hàng tới số điện thoại người nhận, kể cả người chưa có "
                                + "tài khoản. Cần khoá nhà cung cấp SMS trên máy chủ; chưa có khoá thì "
                                + "bật cũng không gửi được.", true),
                bool(RECEIVER_NOTIFY_EMAIL, RECEIVER, "Gửi mã mở tủ qua email",
                        "Gửi mã tới email người nhận khi người gửi có nhập email.", true),

                bool(INCIDENT_POLICY_ENABLED, INCIDENT, "Bật chính sách xử lý sự cố rơi kiện",
                        "Cho phép đề xuất giao lại hoặc bồi thường sau khi Admin đã xác minh sự cố.", true).asPublic(),
                decimal(INCIDENT_COMPENSATION_RATE, INCIDENT, "Tỷ lệ bồi thường đề xuất",
                        "Tỷ lệ mặc định trên giá trị đủ điều kiện; đây không phải mức pháp lý bắt buộc.",
                        "60", "0", "100", "%").asPublic(),
                decimal(INCIDENT_COMPENSATION_CAP, INCIDENT, "Trần bồi thường",
                        "0 = không đặt trần; Admin vẫn phải thẩm định giá trị khai báo và điều khoản.",
                        "0", "0", "1000000000", "VND").asPublic(),
                bool(INCIDENT_FREE_REDELIVERY, INCIDENT, "Cho phép giao lại miễn phí",
                        "Chỉ áp dụng khi kiện đã về Hub/kho và drone đã được xác nhận an toàn.", true).asPublic(),
                bool(INCIDENT_REFUND_SHIPPING_FEE, INCIDENT, "Hoàn phí giao hàng khi bồi thường",
                        "Phân biệt với khoản bồi thường giá trị kiện hàng.", true).asPublic(),
                integer(INCIDENT_RECOVERY_SLA_HOURS, INCIDENT, "SLA thu hồi kiện",
                        "Thời gian mục tiêu từ lúc báo rơi tới khi KTV gửi kết quả tìm kiếm.", 4, 1, 720, "giờ").asPublic(),
                bool(INCIDENT_APPROVAL_REQUIRED, INCIDENT, "Bắt buộc duyệt bồi thường",
                        "Khoản bồi thường chỉ được thanh toán sau khi Admin duyệt.", true).asPublic(),
                bool(INCIDENT_DISPUTE_ALLOWED, INCIDENT, "Cho phép khách yêu cầu xem xét lại",
                        "Giữ phương án cũ và tạo phiên bản mới thay vì ghi đè lịch sử.", true).asPublic(),

                // === GIAO HÀNG DRONE (VẬN HÀNH) ===
                integer(DRONE_MIN_PREFLIGHT_BATTERY, DRONE, "Pin tối thiểu để nhận đơn drone",
                        "Drone có pin ≤ ngưỡng này không được nhận đơn.", 20, 0, 100, "%"),
                integer(DRONE_DEFAULT_PARCEL_WEIGHT, DRONE, "Khối lượng kiện mặc định trên app",
                        "", 1200, 1, 100_000, "gram").asPublic(),
                integer(DRONE_MAX_PAYLOAD_WEIGHT, DRONE, "Khối lượng tải tối đa của drone",
                        "Chặn đặt đơn và xác nhận nạp hàng nếu kiện vượt tải vận hành cho phép.",
                        5000, 1, 100_000, "gram").asPublic(),
                integer(DRONE_BASE_WEIGHT, DRONE, "Khối lượng cơ bản của phí drone",
                        "Kiện tới mức này chỉ trả phí giao hàng drone cơ bản.", 500, 1, 100_000, "gram").asPublic(),
                integer(DRONE_WEIGHT_STEP, DRONE, "Nấc khối lượng tính phụ phí drone",
                        "Mỗi nấc vượt khối lượng cơ bản cộng một lần phụ phí.", 250, 1, 100_000, "gram").asPublic(),
                integerList(DRONE_WEIGHT_OPTIONS, DRONE, "Các mức khối lượng khách chọn khi đặt drone",
                        "Danh sách gram hiển thị trên app, phân tách bằng dấu phẩy. Mức vượt tải tối đa bị ẩn.",
                        "500,1000,2000,3000,4000,5000", 1, 100_000, "gram").asPublic(),
                integer(DRONE_RELEASE_MAX_HEIGHT_CM, DRONE, "Độ cao tối đa để drone nhả hàng vào ô",
                        "Tủ báo nắp ô đã mở nhưng drone CHƯA nhả hàng ngay: camera phải đo được độ cao tới mã ArUco "
                                + "của ô đích (mã 8 cm) không quá mức này, liên tiếp vài khung hình, servo mới mở chốt. "
                                + "Hạ không tới trong thời gian chờ thì drone báo không nhả được, tủ đóng nắp an toàn. "
                                + "Đặt 0 để tắt điều kiện (nhả ngay khi nắp mở).", 50, 0, 500, "cm"),
                integer(DRONE_RELEASE_HEIGHT_TIMEOUT_SECONDS, DRONE, "Thời gian chờ drone hạ độ cao để nhả hàng",
                        "Tính từ lúc tủ báo nắp ô đã mở: Pi drone chờ chừng này giây để KTV hạ drone xuống dưới độ cao tối "
                                + "đa ở trên. Quá hạn mà chưa đủ thấp thì drone báo không nhả hàng, tủ đóng nắp an toàn, kiện "
                                + "vẫn trên drone để KTV xử lý. Đặt 0 để chờ mãi (nắp mở tới khi drone hạ đủ thấp).",
                        180, 0, 1800, "giây"),
                integer(DRONE_WEIGHT_TOLERANCE, DRONE, "Sai số cân cho phép khi nạp hàng drone",
                        "Cân thực tế vượt khối lượng khai báo không quá mức này thì không thu thêm.",
                        50, 0, 10_000, "gram").asPublic(),
                bool(DRONE_FLIGHTS_SUSPENDED, DRONE, "Tạm dừng bay",
                        "Bật khi thời tiết xấu hoặc có sự cố vận hành: không nhận đơn drone mới, đội bay không "
                                + "tiếp nhận và không phóng được.", false).asPublic(),
                integer(DRONE_FLIGHT_START_HOUR, DRONE, "Giờ bắt đầu được phóng drone",
                        "Giờ Việt Nam. Đặt 0 và 24 để không giới hạn khung giờ bay.", 0, 0, 23, "giờ").asPublic(),
                integer(DRONE_FLIGHT_END_HOUR, DRONE, "Giờ ngừng phóng drone",
                        "Sau giờ này (giờ Việt Nam) đội bay không phóng được.", 24, 1, 24, "giờ").asPublic(),
                integer(DRONE_MAX_ROUTE_METERS, DRONE, "Tầm bay tối đa giữa hai tủ",
                        "Khoảng cách đường chim bay tủ gửi → tủ nhận vượt mức này thì không đặt được đơn. "
                                + "0 = không giới hạn.", 5000, 0, 100_000, "mét").asPublic(),
                integer(DRONE_MIN_ROUTE_METERS, DRONE, "Quãng bay tối thiểu giữa hai tủ",
                        "Tủ gửi cách tủ nhận dưới mức này thì không được chọn làm tủ gửi — hai tủ cùng chỗ thì "
                                + "khách gửi thẳng vào tủ, không cần drone. Ngoại lệ: đơn thử nghiệm khi bật mô phỏng ArUco "
                                + "trong phòng. 0 = không giới hạn.", 200, 0, 10_000, "mét").asPublic(),
                integer(DRONE_MAX_PICKUP_METERS, DRONE, "Bán kính lấy hàng tận nhà",
                        "Điểm lấy hàng phải cách một tủ có bãi đáp không quá mức này (đường chim bay).",
                        5000, 100, 100_000, "mét").asPublic(),
                integer(DRONE_TECHNICIAN_LOCATION_MAX_AGE_MINUTES, DRONE, "Vị trí KTV drone còn hiệu lực trong",
                        "KTV đang trong ca nhưng app không gửi vị trí quá thời gian này thì không được mời lấy hàng.",
                        10, 1, 720, "phút"),
                integer(DRONE_MAX_OPEN_ORDERS, DRONE, "Số đơn drone đang mở tối đa mỗi khách",
                        "Mỗi đơn drone chưa giao xong giữ ô ở hai tủ. 0 = không giới hạn.", 3, 0, 100, "đơn").asPublic(),
                integer(DRONE_MAX_PARCEL_LENGTH, DRONE, "Chiều dài kiện tối đa", "Theo khoang hàng của drone.",
                        30, 1, 500, "cm").asPublic(),
                integer(DRONE_MAX_PARCEL_WIDTH, DRONE, "Chiều rộng kiện tối đa", "", 25, 1, 500, "cm").asPublic(),
                integer(DRONE_MAX_PARCEL_HEIGHT, DRONE, "Chiều cao kiện tối đa", "", 20, 1, 500, "cm").asPublic(),
                integer(DRONE_MAX_DECLARED_VALUE, DRONE, "Giá trị khai báo tối đa của kiện drone",
                        "Kiện có giá trị khai báo cao hơn không được nhận.", 2_000_000, 0, 1_000_000_000, "VND")
                        .asPublic(),
                integer(DRONE_RETURN_MIN_BATTERY, DRONE, "Pin tối thiểu để ra lệnh drone quay về",
                        "Khi báo rơi kiện, KTV chỉ yêu cầu drone đang bay quay về tủ gửi nếu pin còn từ mức này trở lên; "
                                + "thấp hơn thì drone tự hạ cánh an toàn theo autopilot.", 15, 0, 100, "%"),
                integer(DRONE_PICKUP_REOFFER_COOLDOWN_MINUTES, DRONE, "Không mời lại KTV vừa từ chối trong",
                        "KTV vừa từ chối hoặc để quá hạn lời mời lấy hàng tận nhà không được mời lại cùng đơn trong "
                                + "khoảng này. 0 = mời lại ngay.", 10, 0, 240, "phút"),
                integer(DRONE_STALL_MINUTES, DRONE, "Tự mở sự cố khi drone dừng bất thường giữa chuyến sau",
                        "Drone đang bay (đi giao hoặc bay về trạm) đứng yên một chỗ hoặc mất tín hiệu quá số phút này thì "
                                + "hệ thống tự mở sự cố \"Drone dừng bất thường\", chuyển drone \"Lỗi\" và báo KTV gần đó. "
                                + "Chỉ áp dụng cho drone có gửi telemetry. 0 = tắt.", 10, 0, 60, "phút"),
                integer(DRONE_RECOVERY_OFFER_RADIUS_KM, DRONE, "Bán kính báo KTV đi thu hồi",
                        "Khi có sự cố drone, báo mọi KTV đang trực có vị trí GPS trong bán kính này quanh điểm sự cố; "
                                + "ai bấm \"Nhận việc\" trước thì đi.", 5, 1, 50, "km"),
                integer(DRONE_RECOVERY_OFFER_MAX_RADIUS_KM, DRONE, "Mở rộng bán kính báo KTV tới",
                        "Không có KTV nào trong bán kính trên thì báo tới bán kính này; vẫn không có ai thì sự cố chờ "
                                + "admin phân công trên bản đồ.", 10, 1, 100, "km"),
                integer(DRONE_PICKUP_CONFIRM_MAX_DISTANCE, DRONE, "KTV phải ở gần điểm lấy hàng khi xác nhận đã lấy",
                        "Theo GPS ca trực (cập nhật trong hạn \"vị trí KTV còn hiệu lực\"): xa hơn mức này thì không cho "
                                + "bấm \"Đã lấy hàng\". 0 = không kiểm (chỉ dùng khi thử nghiệm tại bàn).", 300, 0, 50000, "mét"),
                bool(DRONE_INCIDENT_REQUIRE_STORAGE_RECEIPT, INCIDENT,
                        "Bắt buộc Đồ lưu kho xác nhận tiếp nhận trước khi đề xuất phương án",
                        "Bật (quy trình chặt 2 bước): sau khi KTV bỏ kiện rơi vào ô tủ tại trạm hoặc giao về kho, "
                                + "Admin/Kho phải bấm xác nhận đã tiếp nhận trên Đồ lưu kho rồi mới gửi phương án giao lại.",
                        true),
                integer(DRONE_INCIDENT_STATION_HOLD_HOURS, INCIDENT,
                        "Thời hạn giữ kiện rơi trong ô tủ tại trạm (giờ)",
                        "Sau số giờ này kể từ khi cấp ô tại trạm mà kiện chưa được giao lại, hệ thống nhắc hoặc "
                                + "chuyển thu hồi về Kho tổng để trả ô trống cho trạm.",
                        24, 1, 168, "giờ"),

                // === THỜI TIẾT & ĐIỀU KIỆN BAY ===
                // Chỉnh theo khung drone thật và giấy phép bay. Áp cho đặt đơn, đội bay phóng drone và bảng thời tiết.
                bool(WEATHER_CHECK_ENABLED, WEATHER, "Kiểm tra thời tiết trước khi bay",
                        "Bật (mặc định): đặt đơn, phóng drone, chặn đơn đang chờ và tự dừng trạm đều theo các ngưỡng bên "
                                + "dưới. Tắt: chỉ để thử nghiệm khi trời mưa bão — vẫn hiện dự báo nhưng không chặn bay, "
                                + "trạm do hệ thống dừng vì thời tiết được mở lại. Nhớ bật lại sau khi thử.", true),
                integer(WEATHER_MAX_WIND_SPEED, WEATHER, "Tốc độ gió tối đa",
                        "Dự báo gió (10 m) trên tuyến vượt mức này thì không bay.", 30, 1, 150, "km/h"),
                integer(WEATHER_MAX_WIND_GUST, WEATHER, "Gió giật tối đa",
                        "Dự báo gió giật trên tuyến vượt mức này thì không bay. Nguồn dự phòng MET Norway không có gió "
                                + "giật ở Việt Nam nên ước tính bằng 1,5 × tốc độ gió.", 40, 1, 200, "km/h"),
                integer(WEATHER_MIN_VISIBILITY, WEATHER, "Tầm nhìn tối thiểu",
                        "Tầm nhìn dự báo thấp hơn mức này (sương mù, mưa dày) thì không bay. 0 = không xét tầm nhìn.",
                        1500, 0, 50_000, "mét"),
                decimal(WEATHER_MAX_PRECIPITATION, WEATHER, "Lượng mưa tối đa",
                        "Lượng mưa dự báo mỗi 15 phút trên tuyến vượt mức này thì không bay. 0 = có mưa là không bay.",
                        "0", "0", "50", "mm"),
                bool(WEATHER_BLOCK_PRECIPITATION_CODES, WEATHER, "Chặn khi dự báo có mưa hoặc dông",
                        "Bật: dự báo mưa phùn, mưa, mưa rào, dông (mã WMO 51–99) là không bay dù lượng mưa dưới ngưỡng. "
                                + "Tắt: chỉ xét lượng mưa.", true),
                integer(WEATHER_WINDOW_MINUTES, WEATHER, "Xét dự báo trong",
                        "Khoảng thời gian dự báo được xét tính từ lúc kiểm tra — nên ≥ thời gian một chuyến bay.",
                        30, 15, 120, "phút"),
                bool(WEATHER_BLOCK_WHEN_UNAVAILABLE, WEATHER, "Chặn bay khi không có dữ liệu thời tiết",
                        "Bật (khuyến nghị): cả Open-Meteo lẫn MET Norway đều không trả lời thì không đặt đơn, không phóng "
                                + "drone. Tắt: vẫn bay khi không biết trời — chỉ dùng khi đội bay tự quan sát thời tiết.", true),
                bool(WEATHER_AUTO_STATION_PAUSE, WEATHER, "Tự dừng trạm khi dự báo xấu",
                        "Bật: mỗi 5 phút hệ thống xét dự báo tại từng trạm có bãi đáp; trạm vượt ngưỡng thì tự tạm dừng "
                                + "(lý do Thời tiết, ghi vào lịch sử dừng trạm) và tự mở lại khi trời đủ điều kiện. "
                                + "Lệnh dừng do admin tạo không bị hệ thống mở lại.", true),

                // === KẾT NỐI TỦ & ĐỊNH VỊ DRONE ===
                integer(LID_ACK_TIMEOUT_SECONDS, DRONE_LINK, "Chờ tủ xác nhận lệnh nắp",
                        "Tủ chưa xác nhận đã nhận lệnh mở/đóng nắp sau chừng này giây thì gửi lại đúng lệnh cũ. "
                                + "0 = gửi lại ở lượt quét kế tiếp.", 10, 0, 300, "giây"),
                integer(LID_MOTION_TIMEOUT_SECONDS, DRONE_LINK, "Chờ nắp chạy xong",
                        "Tủ đã nhận lệnh nhưng chưa báo nắp chạy xong sau chừng này giây thì hỏi lại (nắp chạy tối đa "
                                + "~100 giây, nên đặt lớn hơn). 0 = hỏi lại ở lượt quét kế tiếp.", 150, 0, 900, "giây"),
                integer(LID_MAX_RETRIES, DRONE_LINK, "Số lần gửi lại lệnh nắp tối đa",
                        "Hết số lần này mà tủ vẫn không phản hồi thì phiên giao báo lỗi, drone được báo không thả hàng.",
                        5, 0, 50, "lần"),
                integer(LOCKER_OFFLINE_AFTER_SECONDS, DRONE_LINK, "Coi tủ mất kết nối sau",
                        "Không nhận được tín hiệu định kỳ (heartbeat) của tủ quá chừng này giây thì chờ tủ quay lại thay vì gửi lại lệnh nắp. "
                                + "Pi gửi tín hiệu mỗi 60 giây.", 90, 30, 3600, "giây"),
                integer(TELEMETRY_DEPARTED_DISTANCE, DRONE_LINK, "Drone đã rời tủ gửi khi cách",
                        "Telemetry báo drone cách tủ gửi quá mức này thì chuyển chặng sang 'Đang bay' "
                                + "(tuyến ngắn thì lấy ¼ chiều dài tuyến).", 30, 5, 1000, "mét"),
                integer(TELEMETRY_APPROACH_DISTANCE, DRONE_LINK, "Drone đang tiếp cận khi còn cách",
                        "Còn cách tủ nhận dưới mức này thì chuyển chặng sang 'Đang tiếp cận' "
                                + "(tuyến ngắn thì lấy ⅓ chiều dài tuyến).", 150, 10, 5000, "mét"),
                // F1-G24 — 0,3–3 m (trước 2–500 m, mặc định 30 m: quá rộng để coi là đã đáp đúng tủ).
                decimal(TELEMETRY_ARRIVAL_RADIUS, DRONE_LINK, "Drone đáp đúng tủ trong bán kính",
                        "Drone báo đã đáp (theo GPS) và cách tủ không quá mức này thì: ở tủ nhận ⇒ chuyển chặng "
                                + "'Đã tới tủ nhận'; ở trạm về ⇒ tự xác nhận drone đã về (KTV vẫn bấm tay được). "
                                + "GPS thường lệch 2–3 m: đặt nhỏ hơn thì thường phải xác nhận tay.",
                        "3", "0.3", "3", "mét"),

                // === HỘP ĐEN & TELEMETRY DRONE ===
                bool(DRONE_BLACKBOX_SNAPSHOT_ENABLED, DRONE_BLACKBOX, "Lưu hộp đen dự phòng từ telemetry trực tiếp",
                        "Khi drone thật (như DRONE-S550-07) kết nối qua MQTT, tự động gom 9 nhóm số đo theo chu kỳ "
                                + "cấu hình để dựng hộp đen dự phòng nếu Pi chưa kịp upload file .tlog khi xảy ra sự cố.",
                        true),
                integer(DRONE_BLACKBOX_SNAPSHOT_INTERVAL_SECONDS, DRONE_BLACKBOX,
                        "Chu kỳ lưu snapshot telemetry hộp đen",
                        "Khoảng thời gian (giây) giữa hai lần lấy mẫu 9 nhóm telemetry từ drone thật làm hộp đen dự phòng.",
                        3, 1, 60, "giây"),
                integer(DRONE_BLACKBOX_SNAPSHOT_MAX_POINTS, DRONE_BLACKBOX, "Số điểm snapshot giữ tối đa mỗi drone",
                        "Giới hạn bộ đệm trong RAM cho mỗi drone trước khi chốt phiên hộp đen.",
                        600, 30, 3600, "điểm"),
                integer(DRONE_BLACKBOX_TRACK_MIN_INTERVAL_MS, DRONE_BLACKBOX,
                        "Chu kỳ tối thiểu lưu điểm đường bay live",
                        "Khoảng thời gian tối thiểu (ms) giữa hai lần ghi toạ độ đường bay vào CSDL để vẽ bản đồ theo dõi đơn.",
                        2000, 500, 30000, "ms"),
                decimal(DRONE_BLACKBOX_IMPACT_THRESHOLD_MS2, DRONE_BLACKBOX, "Ngưỡng gia tốc va chạm hộp đen",
                        "Tổng gia tốc IMU khi đang arm đạt từ mức này trở lên (~34,3 m/s² ≈ 3,5G) sẽ gắn cờ sự kiện "
                                + "IMPACT_DETECTED (nghiêm trọng).",
                        "34.3", "15", "100", "m/s²"),
                decimal(DRONE_BLACKBOX_EXTREME_TILT_DEG, DRONE_BLACKBOX, "Ngưỡng góc nghiêng bất thường hộp đen",
                        "Góc Roll hoặc Pitch khi đang arm đạt từ mức này trở lên sẽ gắn cờ sự kiện ATTITUDE_EXTREME.",
                        "60", "25", "89", "°"),
                bool(DRONE_BLACKBOX_DEMO_AUTO_RECORD, DRONE_BLACKBOX, "Tự tạo hộp đen Demo khi không có drone thật",
                        "Khi chưa có drone thật kết nối, đơn DEMO hoàn tất hoặc có sự cố sẽ tự sinh dữ liệu hộp đen mô phỏng.",
                        true),
                string(DRONE_BLACKBOX_DEFAULT_DRONE_CODE, DRONE_BLACKBOX, "Mã drone mặc định khi tạo hộp đen",
                        "Mã drone dùng mặc định cho hộp đen khi không chỉ định từ đơn/phiếu (vd. DRONE-S550-07).",
                        "DRONE-S550-07", List.of()),

                // === MÔ PHỎNG & THỬ NGHIỆM DRONE (DEMO) ===
                bool(DRONE_DEMO_INDOOR_ARUCO_ENABLED, DRONE_DEMO, "Bật mô phỏng giao hàng bằng nhận diện ArUco trong phòng",
                        "Khi bật (Chế độ B): camera ArUco thật nhận diện đúng mã ô tủ đích thì tủ trượt mở nắp THẬT; "
                                + "tủ báo mở xong thì Pi drone nhận lệnh nhả hàng, giả lập theo số giây cấu hình rồi báo đã nhả "
                                + "xong; hệ thống mới gửi lệnh đóng nắp thật, chỉ khi tủ báo đóng xong mới chuyển Sẵn sàng lấy "
                                + "hàng. Tắt (Chế độ A): quy trình vận hành ngoài trời có GPS, drone tự báo đã nhả hàng.", false),
                bool(DRONE_DEMO_INDOOR_HANDHELD_ENABLED, DRONE_DEMO, "Cho phép demo drone cầm tay (bỏ qua bước KTV)",
                        "Chỉ dùng khi trình diễn trong nhà: khi bật cùng Chế độ B và chỉ có đúng một đơn thử nghiệm đang chờ, "
                                + "camera thấy đúng mã ô là hệ thống tự tạo nhiệm vụ — KHÔNG cần KTV lấy hàng, nạp và phóng. "
                                + "Tắt (mặc định): drone phải được KTV phóng theo đúng quy trình mới được mở nắp tủ.", false),
                integer(DRONE_DEMO_HOLD_OPEN_SECONDS, DRONE_DEMO, "Thời gian giả lập drone nhả hàng (giây)",
                        "Chế độ mô phỏng trong phòng: sau khi tủ báo nắp trượt đã mở THẬT, Pi drone nhận lệnh nhả hàng, chờ "
                                + "chừng này giây (giả lập nhả hàng) rồi báo đã nhả xong; hệ thống mới gửi lệnh đóng nắp thật. "
                                + "Nắp chỉ đóng khi drone báo nhả xong (quá số giây này + 60 giây thì nhật ký báo cảnh báo, "
                                + "KTV đóng nắp ở trang Điều khiển tủ nếu cần). Không ảnh hưởng việc "
                                + "mở nắp — nắp luôn được tủ trượt mở thật khi camera nhận đúng mã ArUco.", 7, 1, 300, "giây"),
                integer(DRONE_OPEN_LID_MAX_WAIT_SECONDS, DRONE_DEMO, "Thời gian chờ tủ phản hồi lệnh mở nắp (giây)",
                        "Tủ mất kết nối thì lệnh mở nắp được gửi lại khi tủ kết nối lại. Quá số giây này mà tủ vẫn chưa "
                                + "phản hồi thì huỷ phiên giao (không mở nắp muộn khi drone đã rời đi); drone quét lại mã "
                                + "ArUco sẽ mở phiên mới.", 600, 30, 3600, "giây"),
                bool(DRONE_LID_TEST_ENABLED, DRONE_DEMO, "Chế độ thử nắp trượt theo mã ArUco",
                        "Bật: camera drone thấy một mã ArUco trong danh sách thử thì nắp trượt của ô tương ứng mở "
                                + "THẬT, chờ vài giây rồi đóng THẬT — không cần đơn hàng, không đổi trạng thái đơn nào. "
                                + "Trong lúc bật, camera không xử lý giao hàng của đơn. Bật/tắt ở trang Nhật ký Drone & Tủ.", false),
                integer(DRONE_LID_TEST_LOCKER_ID, DRONE_DEMO, "Tủ dùng cho chế độ thử nắp",
                        "Mã tủ có nắp trượt dùng khi thử. Mặc định tủ thật CAB-TU01 (#7).", 7, 1, null, null),
                string(DRONE_LID_TEST_MARKERS, DRONE_DEMO, "Mã ArUco → ô khi thử nắp",
                        "Danh sách cặp mã ArUco:mã ô, cách nhau dấu phẩy. Mặc định 0:39,1:40 = mã #0 → ô 2, "
                                + "mã #1 → ô 3 của tủ CAB-TU01.", "0:39,1:40", List.of()),
                integer(DRONE_LID_TEST_HOLD_SECONDS, DRONE_DEMO, "Thời gian giữ nắp mở khi thử (giây)",
                        "Sau khi drone báo nhả hàng xong (hoặc không nhả được), giữ nắp mở chừng này giây rồi gửi lệnh đóng.", 5, 1, 120, "giây"),
                bool(DRONE_DEMO_ENABLED, DRONE_DEMO, "Cho phép chế độ drone thử nghiệm",
                        "Bật bộ giả lập chặng bay cho đơn drone.", true),
                bool(DRONE_STALL_TEST_ENABLED, DRONE_DEMO, "Chế độ thử sự cố drone đứng yên",
                        "Bật: đơn drone thật đang bay (từ lúc chuẩn bị cất cánh tới trước khi tới tủ nhận) mà drone "
                                + "đứng yên quá số phút ở \"Tự mở sự cố khi drone dừng bất thường giữa chuyến sau\" thì "
                                + "hệ thống tự mở sự cố. Chỉ cần GPS đã khoá và Pi đang nghe được Pixhawk, không cần "
                                + "autopilot báo đang bay, không xét toạ độ tủ. Bật chế độ này sẽ tự tắt bay giả lập; "
                                + "tắt chế độ này sẽ tự bật lại bay giả lập.", false),
                integer(DRONE_DEMO_STAGE_DELAY_MS, DRONE_DEMO, "Thời gian mỗi chặng bay giả lập",
                        "Khoảng thời gian (ms) giữa các bước bay trong chế độ giả lập.", 15_000, 1000, 600_000, "ms"),
                string(DRONE_DEMO_ALLOWED_USER_IDS, DRONE_DEMO, "Người dùng được dùng drone thử nghiệm",
                        "Mã người dùng (id), cách nhau bởi dấu phẩy. Để trống = áp dụng cho mọi người.", "", List.of()));
    }
}
