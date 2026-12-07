package com.huynqb.laundrylocker.payment.settings;

import com.huynqb.laundrylocker.common.settings.SettingDefinition;
import com.huynqb.laundrylocker.common.settings.SettingsCatalog;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.huynqb.laundrylocker.common.settings.SettingDefinition.bool;
import static com.huynqb.laundrylocker.common.settings.SettingDefinition.integer;
import static com.huynqb.laundrylocker.common.settings.SettingDefinition.integerList;
import static com.huynqb.laundrylocker.common.settings.SettingDefinition.string;
import static com.huynqb.laundrylocker.common.settings.SettingDefinition.stringList;

/// Quy tắc nghiệp vụ của payment-service admin chỉnh được (ADR-0005).
/// Không gồm khoá/URL cổng thanh toán (SePay) — đó là cấu hình hạ tầng, giữ ở biến môi trường.
@Component
public class PaymentSettingsCatalog implements SettingsCatalog {

    public static final String ENABLED_METHODS = "app.payment.enabled-methods";
    public static final String CASH_AUTO_COMPLETE = "app.payment.cash-auto-complete";

    /// Phương thức thanh toán đơn đang hỗ trợ — giá trị hợp lệ của {@link #ENABLED_METHODS}. Ví Lock.R đã gỡ:
    /// giá trị cũ admin đã lưu còn WALLET thì khi đọc chỉ bỏ phần tử đó.
    public static final List<String> PAYMENT_METHODS = List.of("SEPAY", "CASH");

    // Quy tắc hoàn tiền & khiếu nại (ADR-0005)
    public static final String REFUND_ENABLED = "app.payment.refund-enabled";
    public static final String REFUND_MIN_AMOUNT = "app.payment.refund-min-amount";
    public static final String REFUND_MAX_DAYS = "app.payment.refund-max-days";
    public static final String REFUND_ALLOWED_REASONS = "app.payment.refund-allowed-reasons";
    public static final String REFUND_REQUIRE_TRANSFER_REF = "app.payment.refund-require-transfer-ref";
    public static final String REFUND_RATE_LOCKER_FAULT = "app.payment.refund-rate-locker-fault";
    public static final String REFUND_RATE_DRONE_FAULT = "app.payment.refund-rate-drone-fault";
    public static final String REFUND_RATE_USER_CANCEL = "app.payment.refund-rate-user-cancel";
    public static final String REFUND_RATE_DOUBLE_PAY = "app.payment.refund-rate-double-pay";

    // Giả lập thanh toán để test (không có tiền thật)
    public static final String SIMULATION_ENABLED = "app.payment.simulation-enabled";
    public static final String SIMULATION_ALLOWED_USER_IDS = "app.payment.simulation-allowed-user-ids";

    private static final String METHODS = "Phương thức thanh toán";
    private static final String REFUND = "Hoàn tiền & khiếu nại";
    private static final String SIMULATION = "Giả lập thanh toán (thử nghiệm)";

    @Override
    public List<SettingDefinition> definitions() {
        return List.of(
                stringList(ENABLED_METHODS, METHODS, "Phương thức thanh toán đang bật",
                        "Phương thức khách được dùng để thanh toán đơn: SEPAY là chuyển khoản VietQR, CASH là tiền mặt "
                                + "tại quầy. Thanh toán bằng phương thức không có trong danh sách bị từ chối. "
                                + "Mặc định chỉ chuyển khoản VietQR.",
                        "SEPAY", PAYMENT_METHODS).asPublic(),
                bool(CASH_AUTO_COMPLETE, METHODS, "Tự hoàn tất thanh toán tiền mặt",
                        "Bật: thanh toán tiền mặt được ghi nhận thành công ngay. Tắt: giữ ở trạng thái chờ để nhân viên xác nhận.",
                        true),

                bool(REFUND_ENABLED, REFUND, "Bật tính năng hoàn tiền ngân hàng",
                        "Bật: cho phép khách gửi yêu cầu hoàn tiền khi có sự cố. Tắt: tạm khóa tạo yêu cầu hoàn tiền.",
                        true).asPublic(),
                integer(REFUND_MIN_AMOUNT, REFUND, "Số tiền hoàn tối thiểu",
                        "Yêu cầu hoàn tiền nhỏ hơn số này bị từ chối.", 1000, 1000, 100_000_000, "VND").asPublic(),
                integer(REFUND_MAX_DAYS, REFUND, "Thời hạn tối đa yêu cầu hoàn tiền",
                        "Số ngày tối đa kể từ khi phát sinh đơn hàng mà khách được gửi yêu cầu hoàn tiền.", 7, 1, 90, "ngày").asPublic(),
                string(REFUND_ALLOWED_REASONS, REFUND, "Danh sách lý do hoàn tiền gợi ý",
                        "Các lý do hoàn tiền hợp lệ hiển thị trên ứng dụng, phân tách bằng dấu phẩy.",
                        "Tủ lỗi không mở được,Đơn bị huỷ sau khi đã thanh toán,Thanh toán trùng đơn,Phí quá hạn tính sai,Giao drone không thành công",
                        List.of()).asPublic(),
                bool(REFUND_REQUIRE_TRANSFER_REF, REFUND, "Bắt buộc nhập mã GD ngân hàng khi duyệt",
                        "Bật: Quản trị viên bắt buộc phải điền mã giao dịch / UNC ngân hàng trước khi xác nhận đã chuyển tiền.",
                        false),
                integer(REFUND_RATE_LOCKER_FAULT, REFUND, "Mức hoàn tiền sự cố ô tủ",
                        "Tỷ lệ (%) hoàn trên cước phí đơn khi khách không mở được ô hoặc giao dịch gián đoạn do sự cố ô tủ Lock.R.",
                        100, 0, 100, "%").asPublic(),
                integer(REFUND_RATE_DRONE_FAULT, REFUND, "Mức hoàn cước phí sự cố giao drone",
                        "Tỷ lệ (%) hoàn cước phí giao hàng khi chuyến bay drone gặp sự cố (rơi kiện, huỷ bay, quá thời gian chờ). Phần bồi thường giá trị kiện dùng cấu hình bên Đơn hàng.",
                        100, 0, 100, "%").asPublic(),
                integer(REFUND_RATE_USER_CANCEL, REFUND, "Mức hoàn tiền khi khách huỷ đơn hợp lệ",
                        "Tỷ lệ (%) hoàn trên số tiền đã thanh toán khi khách chủ động huỷ đơn hợp lệ trước khi sử dụng (chưa bỏ đồ vào tủ / trước khi drone tiếp nhận).",
                        100, 0, 100, "%").asPublic(),
                integer(REFUND_RATE_DOUBLE_PAY, REFUND, "Mức hoàn tiền lỗi thanh toán / trừ trùng",
                        "Tỷ lệ (%) hoàn trên khoản tiền bị thu thừa hoặc trừ trùng do lỗi cổng thanh toán.",
                        100, 0, 100, "%").asPublic(),

                bool(SIMULATION_ENABLED, SIMULATION, "Hiện nút giả lập thanh toán",
                        "Bật: màn thanh toán VietQR trên app và kiosk có nút \"Giả lập thanh toán\" — bấm là coi như "
                                + "đã nhận chuyển khoản (đủ hoặc một phần), không có tiền thật. CHỈ BẬT KHI THỬ NGHIỆM: giao dịch "
                                + "giả lập vẫn tính như thật (đơn đã thanh toán, tích điểm, doanh thu, yêu cầu hoàn tiền).",
                        false).asPublic(),
                string(SIMULATION_ALLOWED_USER_IDS, SIMULATION, "Tài khoản được giả lập thanh toán",
                        "Mã người dùng (id), cách nhau bởi dấu phẩy. Để trống = mọi tài khoản (nút hiện với mọi khách).",
                        "", List.of()));
    }
}
