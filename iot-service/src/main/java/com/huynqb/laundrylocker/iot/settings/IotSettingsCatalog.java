package com.huynqb.laundrylocker.iot.settings;

import com.huynqb.laundrylocker.common.settings.SettingDefinition;
import com.huynqb.laundrylocker.common.settings.SettingsCatalog;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.huynqb.laundrylocker.common.settings.SettingDefinition.bool;
import static com.huynqb.laundrylocker.common.settings.SettingDefinition.integer;
import static com.huynqb.laundrylocker.common.settings.SettingDefinition.integerList;

/// Quy tắc nghiệp vụ của iot-service admin chỉnh được (ADR-0005).
/// Key giữ nguyên tên property cũ ⇒ biến môi trường đang đặt trên VM vẫn là mặc định.
@Component
public class IotSettingsCatalog implements SettingsCatalog {

    public static final String LOCKOUT_MAX_ATTEMPTS = "app.iot.lockout.max-attempts";
    public static final String LOCKOUT_MINUTES = "app.iot.lockout.minutes";
    public static final String UNLOCK_WAIT_SECONDS = "app.iot.unlock-wait-seconds";
    public static final String DOOR_OPEN_TIMEOUT_SECONDS = "app.iot.door-open-timeout-seconds";
    public static final String DOOR_LEFT_OPEN_ALERT_SECONDS = "app.iot.door-left-open-alert-seconds";
    public static final String KIOSK_CONFIRM_WINDOW_MINUTES = "app.iot.kiosk-confirm-window-minutes";
    public static final String TEST_OPEN_ENABLED = "app.iot.test-open.enabled";
    public static final String TEST_OPEN_USER_IDS = "app.iot.test-open.user-ids";
    public static final String TEST_OPEN_LOCKER_IDS = "app.iot.test-open.locker-ids";
    public static final String BLE_TOKEN_TTL_SECONDS = "app.iot.ble-token-ttl-seconds";
    public static final String BLE_TEST_ENABLED = "app.iot.ble-test.enabled";

    private static final String UNLOCK = "Mở tủ & chống dò mã";
    private static final String TEST_OPEN = "Thử tủ bằng QR (không cần đơn)";

    @Override
    public List<SettingDefinition> definitions() {
        return List.of(
                integer(LOCKOUT_MAX_ATTEMPTS, UNLOCK, "Số lần nhập sai mã trước khi khoá ô",
                        "Nhập sai PIN/QR liên tiếp đến số lần này thì ô bị tạm khoá chống dò mã.", 5, 1, 50, "lần").asPublic(),
                integer(LOCKOUT_MINUTES, UNLOCK, "Thời gian tạm khoá ô",
                        "Ô bị khoá trong khoảng này sau khi nhập sai quá số lần cho phép.", 15, 1, 1440, "phút").asPublic(),
                integer(UNLOCK_WAIT_SECONDS, UNLOCK, "Thời gian chờ tủ phản hồi lệnh mở",
                        "Hết thời gian này mà tủ chưa báo kết quả thì lệnh mở bị coi là quá hạn. "
                                + "Đặt trên 20 giây thì cần tăng thời gian chờ của hệ thống tủ (biến APP_RESILIENCE4J_TL_TIMEOUT).",
                        20, 5, 60, "giây"),
                integer(DOOR_OPEN_TIMEOUT_SECONDS, UNLOCK, "Thời gian cửa ô mở chờ lấy/bỏ hàng",
                        "Thời gian cửa ô được mở, gửi xuống tủ cùng lệnh mở cửa.", 15, 5, 120, "giây"),
                // Công khai: kiosk giữ màn "Vui lòng đóng cửa ô" tối đa chừng này rồi báo đã gọi KTV (F3-G26).
                integer(DOOR_LEFT_OPEN_ALERT_SECONDS, UNLOCK, "Báo cửa ô quên đóng sau",
                        "Cảm biến báo cửa ô mở liên tục quá khoảng này thì hệ thống gửi thông báo cho KTV phụ trách tủ, "
                                + "và cho người có đơn đang giữ ô nếu ô đang có đơn. Mỗi lần mở cửa chỉ báo một lần.",
                        120, 30, 3600, "giây").asPublic(),
                integer(KIOSK_CONFIRM_WINDOW_MINUTES, UNLOCK, "Thời hạn xác nhận tại tủ sau khi mở ô",
                        "Xác nhận đã bỏ hàng / kết thúc thuê trên màn hình tủ chỉ được chấp nhận trong "
                                + "khoảng này kể từ lần mở ô thành công gần nhất của đơn.",
                        15, 1, 120, "phút"),
                // Danh sách mặc định "0" = chưa cho ai/tủ nào (danh sách số không được rỗng).
                bool(TEST_OPEN_ENABLED, TEST_OPEN, "Cho tài khoản thử mở ô bằng QR",
                        "Bật thì tài khoản trong danh sách quét QR mở ô của tủ trong danh sách mà không cần đơn. "
                                + "Chỉ bật khi đang thử tủ, thử xong tắt ngay.", false),
                integerList(TEST_OPEN_USER_IDS, TEST_OPEN, "Tài khoản được mở thử",
                        "Id người dùng được mở thử, cách nhau bởi dấu phẩy. 0 = chưa có ai.", "0", 0, null, null),
                integerList(TEST_OPEN_LOCKER_IDS, TEST_OPEN, "Tủ được mở thử",
                        "Id tủ cho phép mở thử, cách nhau bởi dấu phẩy. 0 = chưa có tủ nào.", "0", 0, null, null),
                // Cụm "Giả lập & demo" trên web admin tắt/bật cờ này cùng các cờ giả lập khác (F3-G14).
                bool(BLE_TEST_ENABLED, TEST_OPEN, "Cho tài khoản thử mở ô qua Bluetooth",
                        "Bật thì tài khoản admin đã cấp quyền ở từng tủ thấy mục \"Thử mở ô qua Bluetooth\" trong app "
                                + "và xin được mã thử. Tắt khi vận hành chính thức; quyền đã cấp vẫn giữ để bật lại.", true),
                integer(BLE_TOKEN_TTL_SECONDS, TEST_OPEN, "Thời hạn mã thử mở ô qua Bluetooth",
                        "Mã ký cấp cho tài khoản thử mở ô qua Bluetooth chỉ dùng một lần và hết hạn sau khoảng này.",
                        120, 30, 900, "giây"));
    }
}
