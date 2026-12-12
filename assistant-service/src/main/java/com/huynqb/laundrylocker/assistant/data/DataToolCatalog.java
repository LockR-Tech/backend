package com.huynqb.laundrylocker.assistant.data;

import com.huynqb.laundrylocker.assistant.data.DataTool.Param;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.huynqb.laundrylocker.assistant.data.DataTool.Param.choice;
import static com.huynqb.laundrylocker.assistant.data.DataTool.Param.code;
import static com.huynqb.laundrylocker.assistant.data.DataTool.Param.view;
import static com.huynqb.laundrylocker.assistant.data.DataTool.Param.flag;
import static com.huynqb.laundrylocker.assistant.data.DataTool.Param.id;
import static com.huynqb.laundrylocker.assistant.data.DataTool.Param.number;
import static com.huynqb.laundrylocker.assistant.data.DataTool.Param.path;
import static com.huynqb.laundrylocker.assistant.data.DataTool.Param.requiredChoice;
import static com.huynqb.laundrylocker.assistant.data.DataTool.Param.text;

/// Bộ công cụ chỉ-đọc theo vai trò (F4-G12). Mỗi công cụ là một API GET mà màn hình của đúng vai trò đó
/// đang gọi qua gateway, nên phạm vi dữ liệu trợ lý đọc được = phạm vi người dùng tự xem được trong app
/// hoặc trang quản trị. Khách hàng không có công cụ tra theo id (chỉ danh sách của chính họ).
final class DataToolCatalog {

    static final String CUSTOMER = "CUSTOMER";
    static final String LOCKER_TECHNICIAN = "LOCKER_TECHNICIAN";
    static final String DRONE_TECHNICIAN = "DRONE_TECHNICIAN";
    static final String ADMIN = "ADMIN";

    private static final String ORDER = "order-service";
    private static final String LOCKER = "locker-service";
    private static final String PAYMENT = "payment-service";
    private static final String USER = "user-service";
    private static final String IOT = "iot-service";
    private static final String LOYALTY = "loyalty-service";
    private static final String STORE = "store-service";
    private static final String NOTIFICATION = "notification-service";

    private static final Param PAGE = number("page", "Trang, bắt đầu từ 0 (mặc định 0).", 0, 1000);
    private static final Param SIZE = number("size", "Số dòng mỗi trang (mặc định 20, tối đa 50).", 1, 50);
    private static final Param FROM = text("from", "Từ ngày yyyy-MM-dd (giờ Việt Nam), bỏ trống = không giới hạn.");
    private static final Param SCOPE = view("scope", "Nhóm quy tắc.", DataTool.SETTINGS_SCOPES);
    private static final Param TO = text("to", "Đến hết ngày yyyy-MM-dd (giờ Việt Nam), bỏ trống = không giới hạn.");

    private static final List<DataTool> TOOLS = List.of(
            // ── Khách hàng ────────────────────────────────────────────────────────────────────────
            tool("my_orders", CUSTOMER, "Đơn hàng của bạn",
                    "Đơn của chính người hỏi: đơn họ tạo (gửi hàng, thuê tủ, giao drone) và hàng người khác gửi "
                            + "cho họ — trạng thái, thanh toán, tủ, ô, hạn lấy hàng, giờ hết thuê, phí. Truyền "
                            + "câu hỏi (có mã đơn nếu người hỏi nhắc) để ưu tiên đúng đơn.",
                    DataTool.ORDER_CONTEXT, "", Map.of(),
                    text("question", "Câu hỏi hoặc mã đơn người hỏi nhắc tới.")),
            tool("my_refunds", CUSTOMER, "Hoàn tiền của bạn",
                    "Các yêu cầu hoàn tiền của người hỏi: số tiền, trạng thái, thời gian, đơn liên quan.",
                    PAYMENT, "/api/payments/my-refunds", Map.of()),
            tool("my_reports", CUSTOMER, "Báo cáo sự cố của bạn",
                    "Các báo cáo sự cố / ô lỗi người hỏi đã gửi và tiến độ xử lý.",
                    LOCKER, "/api/lockers/my-reports", Map.of(),
                    text("orderCode", "Lọc theo mã đơn (tuỳ chọn).")),
            tool("my_drone_incidents", CUSTOMER, "Sự cố giao drone của bạn",
                    "Sự cố rơi kiện / giao drone liên quan tới đơn của người hỏi và phương án xử lý.",
                    ORDER, "/api/orders/drone-incidents", Map.of()),
            tool("loyalty_summary", CUSTOMER, "Điểm thưởng của bạn",
                    "Điểm thưởng, hạng thành viên của người hỏi.",
                    LOYALTY, "/api/loyalty/summary", Map.of()),
            tool("my_points_history", CUSTOMER, "Lịch sử điểm của bạn",
                    "Các lần người hỏi được cộng / bị trừ / đổi điểm thưởng: số điểm, lý do, đơn liên quan, thời gian.",
                    LOYALTY, "/api/loyalty/points/history", Map.of()),
            tool("my_payments", CUSTOMER, "Lịch sử thanh toán của bạn",
                    "Các giao dịch tiền của người hỏi (thanh toán đơn, hoàn tiền…): số tiền, loại, nguồn, mô tả, "
                            + "mã đơn, thời gian — mới nhất trước.",
                    PAYMENT, "/api/wallet/transactions", Map.of()),
            tool("my_spending", CUSTOMER, "Thống kê chi tiêu của bạn",
                    "Tổng tiền người hỏi đã chi, chia theo dịch vụ (thuê ô, gửi hàng, khác) và phương thức.",
                    PAYMENT, "/api/wallet/spending-stats", Map.of(),
                    choice("period", "Khoảng thời gian: DAY = hôm nay, MONTH = tháng này, YEAR = năm nay, "
                            + "ALL = từ trước tới nay (mặc định).", "DAY", "MONTH", "YEAR", "ALL")),
            tool("my_vouchers", CUSTOMER, "Mã giảm giá của bạn",
                    "Mã giảm giá người hỏi đã lưu / đổi bằng điểm: mức giảm, điều kiện, hạn dùng, đã dùng chưa.",
                    ORDER, "/api/promotions/vouchers/my", Map.of(),
                    choice("status", "Lọc theo trạng thái mã (tuỳ chọn).", "SAVED", "USED", "EXPIRED")),
            tool("active_promotions", CUSTOMER, "Khuyến mãi đang chạy",
                    "Các chương trình khuyến mãi đang áp dụng (toàn hệ thống hoặc theo tủ).",
                    ORDER, "/api/promotions/active", Map.of(),
                    id("lockerId", "Chỉ khuyến mãi dùng được ở tủ này (tuỳ chọn).")),
            tool("my_notifications", CUSTOMER, "Thông báo của bạn",
                    "Thông báo trong app gửi cho người hỏi: tiêu đề, nội dung, đã đọc chưa, thời gian.",
                    NOTIFICATION, "/api/notifications", Map.of()),
            tool("my_ratings", CUSTOMER, "Đánh giá của bạn",
                    "Các đánh giá sao người hỏi đã gửi cho đơn hàng.",
                    ORDER, "/api/orders/my-ratings", Map.of()),
            tool("my_complaints", CUSTOMER, "Khiếu nại của bạn",
                    "Các khiếu nại người hỏi đã gửi về đơn hàng và trạng thái xử lý.",
                    ORDER, "/api/orders/my-complaints", Map.of()),
            tool("lockers", CUSTOMER, "Danh sách tủ",
                    "Các tủ Lock.R: tên, địa chỉ, trạng thái hoạt động, số ô trống theo cỡ.",
                    LOCKER, "/api/lockers", Map.of()),
            tool("available_boxes", CUSTOMER, "Ô trống của tủ",
                    "Ô còn trống của một tủ (lấy lockerId từ công cụ lockers).",
                    LOCKER, "/api/lockers/{lockerId}/boxes/available", Map.of(),
                    path("lockerId", "Id tủ.")),

            // Chi tiết theo id: service tự kiểm người hỏi là chủ / người tham gia (khác ⇒ 403/404).
            tool("my_order_timeline", CUSTOMER, "Lịch sử đơn của bạn",
                    "Các mốc của một đơn của người hỏi (tạo, thanh toán, bỏ hàng, vào tủ, lấy hàng, huỷ…) kèm "
                            + "thời gian. orderId là \"Id đơn\" trong kết quả my_orders.",
                    ORDER, "/api/orders/{orderId}/timeline", Map.of(),
                    path("orderId", "Id đơn (số) lấy từ my_orders.")),
            tool("my_drone_delivery", CUSTOMER, "Giao drone của đơn",
                    "Tiến trình giao bằng drone của một đơn giao drone của người hỏi: chặng, kỹ thuật viên, "
                            + "tủ gửi / tủ nhận, giờ dự kiến.",
                    ORDER, "/api/orders/{orderId}/drone-delivery", Map.of(),
                    path("orderId", "Id đơn (số) lấy từ my_orders.")),
            tool("my_report_detail", CUSTOMER, "Chi tiết báo cáo sự cố của bạn",
                    "Chi tiết một báo cáo sự cố người hỏi đã gửi (reportId lấy từ my_reports).",
                    LOCKER, "/api/lockers/reports/{reportId}", Map.of(),
                    path("reportId", "Id báo cáo.")),
            tool("my_report_progress", CUSTOMER, "Tiến độ xử lý báo cáo của bạn",
                    "Các bước kỹ thuật viên đã làm với một báo cáo sự cố của người hỏi.",
                    LOCKER, "/api/lockers/reports/{reportId}/logs", Map.of(),
                    path("reportId", "Id báo cáo.")),
            tool("my_drone_incident_detail", CUSTOMER, "Chi tiết sự cố giao drone",
                    "Chi tiết một sự cố giao drone liên quan tới đơn của người hỏi (incidentId từ my_drone_incidents).",
                    ORDER, "/api/orders/drone-incidents/{incidentId}", Map.of(),
                    path("incidentId", "Id sự cố.")),
            tool("exchangeable_vouchers", CUSTOMER, "Mã đổi bằng điểm",
                    "Các mã giảm giá người hỏi đổi được bằng điểm thưởng: số điểm cần, mức giảm, hạn.",
                    ORDER, "/api/promotions/exchangeable", Map.of()),
            tool("check_voucher", CUSTOMER, "Kiểm tra mã giảm giá",
                    "Kiểm tra một mã giảm giá người hỏi nhập có dùng được không, giảm bao nhiêu (không áp mã).",
                    ORDER, "/api/promotions/validate/{code}", Map.of(),
                    code("code", "Mã giảm giá, chỉ chữ và số."), id("lockerId", "Tủ định dùng (tuỳ chọn)."),
                    number("orderTotal", "Tổng tiền đơn định trả, đồng (tuỳ chọn).", 0, 100_000_000)),
            tool("stores", CUSTOMER, "Địa điểm Lock.R",
                    "Các địa điểm đặt tủ: tên, địa chỉ, giờ mở cửa.",
                    STORE, "/api/stores", Map.of()),
            tool("my_profile", CUSTOMER, "Hồ sơ của bạn",
                    "Hồ sơ tài khoản của người hỏi: tên, ngôn ngữ, ngày tạo, vai trò (SĐT/email đã che).",
                    USER, "/api/user/profile", Map.of()),
            tool("payment_refund_rules", CUSTOMER, "Chính sách hoàn tiền hiện hành",
                    "Các quy tắc thanh toán và hoàn tiền đang áp dụng do quản trị viên cấu hình: bật/tắt hoàn tiền "
                            + "(app.payment.refund-enabled), số tiền hoàn tối thiểu VND (app.payment.refund-min-amount), "
                            + "thời hạn tối đa yêu cầu hoàn tiền theo ngày (app.payment.refund-max-days), danh sách lý do "
                            + "gợi ý (app.payment.refund-allowed-reasons), và mức hoàn (%) theo từng tình huống: sự cố ô "
                            + "tủ Lock.R (app.payment.refund-rate-locker-fault), sự cố giao drone "
                            + "(app.payment.refund-rate-drone-fault), khách huỷ đơn hợp lệ trước khi sử dụng "
                            + "(app.payment.refund-rate-user-cancel), lỗi thanh toán / trừ tiền trùng "
                            + "(app.payment.refund-rate-double-pay).",
                    PAYMENT, "/api/settings/payment/public", Map.of()),
            tool("order_policy_rules", CUSTOMER, "Chính sách giá, thời hạn và bồi thường hiện hành",
                    "Các quy tắc đơn hàng, giá dịch vụ, thời hạn và chính sách sự cố rơi kiện đang áp dụng do quản "
                            + "trị viên cấu hình: bật chính sách sự cố (app.order.incident-policy-enabled), tỷ lệ bồi "
                            + "thường đề xuất % giá trị khai báo (app.order.incident-compensation-rate), trần bồi "
                            + "thường VND với 0 = không đặt trần (app.order.incident-compensation-cap), hoàn phí giao "
                            + "hàng khi bồi thường (app.order.incident-refund-shipping-fee), cho phép giao lại miễn phí "
                            + "(app.order.incident-free-redelivery), SLA thu hồi kiện theo giờ "
                            + "(app.order.incident-recovery-sla-hours), cùng các mức giá/phí/thời hạn gửi hàng, thuê "
                            + "ô và giao drone.",
                    ORDER, "/api/settings/order/public", Map.of()),
            tool("public_rules", CUSTOMER, "Quy tắc đang áp dụng",
                    "Quy tắc nghiệp vụ công khai đang áp dụng do quản trị viên cấu hình, theo nhóm: locker = giữ ô, "
                            + "hạn lấy hàng, thuê ô, phiếu sự cố / SLA; iot = mở ô tại tủ, khoá mã nhập sai, báo cửa ô "
                            + "quên đóng, thời hạn xác nhận tại tủ; loyalty = điểm thưởng, hạng; store = cửa hàng; "
                            + "auth = đăng nhập, OTP; assistant = trợ lý; order = đơn, giá, drone; payment = thanh "
                            + "toán, hoàn tiền. Mỗi quy tắc có giá trị hiện tại, đơn vị và mô tả.",
                    DataTool.SETTINGS_BY_SCOPE, "/api/settings/{scope}/public", Map.of(), SCOPE),
            tool("my_drone_weather", CUSTOMER, "Thời tiết tuyến bay đơn drone của bạn",
                    "Thời tiết dọc tuyến bay của một đơn giao drone người hỏi gửi hoặc nhận (gió, mưa, có bay "
                            + "được không). orderId lấy từ my_orders.",
                    ORDER, "/api/orders/{orderId}/drone-delivery/weather", Map.of(), path("orderId", "Id đơn.")),

            // ── Kỹ thuật viên tủ ──────────────────────────────────────────────────────────────────
            tool("ktv_reports", LOCKER_TECHNICIAN, "Phiếu sự cố tủ",
                    "Phiếu sự cố tủ. mine=true: phiếu tôi đang giữ; routed=true: phiếu đang chờ chuyển tới tôi; "
                            + "all=true: mọi phiếu KTV tủ xem được. Không truyền gì = như màn hình mặc định.",
                    LOCKER, "/api/locker-technician/reports", Map.of(),
                    flag("mine", "Chỉ phiếu tôi đang giữ."), flag("routed", "Phiếu đang chuyển tới tôi."),
                    flag("all", "Mọi phiếu.")),
            tool("ktv_report_detail", LOCKER_TECHNICIAN, "Chi tiết phiếu sự cố",
                    "Chi tiết một phiếu sự cố tủ theo id (lấy id từ ktv_reports).",
                    LOCKER, "/api/locker-technician/reports/{id}", Map.of(),
                    path("id", "Id phiếu.")),
            tool("ktv_my_lockers", LOCKER_TECHNICIAN, "Tủ tôi phụ trách",
                    "Các tủ người hỏi đang phụ trách: trạng thái, địa chỉ, ô.",
                    LOCKER, "/api/locker-technician/lockers", Map.of("mine", "true")),
            tool("ktv_faults", LOCKER_TECHNICIAN, "Ô đang lỗi",
                    "Các ô đang lỗi / chờ kiểm tra ở các tủ.",
                    LOCKER, "/api/locker-technician/faults", Map.of()),
            tool("ktv_box_health", LOCKER_TECHNICIAN, "Tình trạng ô của tủ",
                    "Tình trạng từng ô của một tủ (cảm biến, khoá, lỗi gần đây).",
                    LOCKER, "/api/locker-technician/lockers/{lockerId}/box-health", Map.of(),
                    path("lockerId", "Id tủ.")),
            tool("ktv_box_anomalies", LOCKER_TECHNICIAN, "Ô bất thường",
                    "Ô có tín hiệu bất thường (cửa mở lâu, cảm biến lệch…).",
                    LOCKER, "/api/locker-technician/box-anomalies", Map.of()),
            tool("ktv_locker_schedules", LOCKER_TECHNICIAN, "Lịch kiểm tra tủ của tôi",
                    "Lịch kiểm tra định kỳ tủ của người hỏi (gồm kỳ được giao kiểm tra thay).",
                    LOCKER, "/api/maintenance/schedules", Map.of("mine", "true", "target", "LOCKER"),
                    text("status", "Lọc trạng thái lịch (tuỳ chọn).")),
            tool("ktv_shift", LOCKER_TECHNICIAN, "Ca trực của tôi",
                    "Người hỏi đang trong ca hay ngoài ca, vị trí GPS cập nhật lúc nào.",
                    LOCKER, "/api/maintenance/technician/presence", Map.of()),
            tool("ktv_performance", LOCKER_TECHNICIAN, "Hiệu suất của tôi",
                    "Hiệu suất xử lý phiếu của người hỏi: số phiếu, phiếu trễ SLA, mức chế tài.",
                    LOCKER, "/api/locker-technician/my-performance", Map.of()),
            tool("ktv_installations", LOCKER_TECHNICIAN, "Lắp đặt tủ",
                    "Các đợt lắp đặt tủ giao cho người hỏi và tiến độ kiểm tra.",
                    LOCKER, "/api/locker-technician/installations", Map.of(),
                    flag("includeClosed", "Gồm cả đợt đã đóng.")),
            tool("ktv_drone_recoveries", LOCKER_TECHNICIAN, "Việc tìm kiện rơi",
                    "Việc tìm kiện drone rơi được giao cho người hỏi.",
                    ORDER, "/api/locker-technician/drone-recoveries", Map.of()),
            tool("ktv_devices", LOCKER_TECHNICIAN, "Thiết bị tủ",
                    "Trạng thái kết nối bộ điều khiển các tủ (trực tuyến, lần cuối báo).",
                    IOT, "/api/locker-technician/devices", Map.of()),
            tool("ktv_report_history", LOCKER_TECHNICIAN, "Lịch sử xử lý phiếu",
                    "Các bước đã làm với một phiếu sự cố tủ: nhận, chuyển, sửa, đóng, ai làm, lúc nào.",
                    LOCKER, "/api/locker-technician/reports/{id}/logs", Map.of(),
                    path("id", "Id phiếu.")),
            tool("ktv_cabinet", LOCKER_TECHNICIAN, "Điều khiển & nhật ký tủ",
                    "Thông tin bộ điều khiển của một tủ người hỏi đang giữ phiếu: view=logs nhật ký điều khiển, "
                            + "access-logs nhật ký mở ô, panel trạng thái bảng điều khiển, hardware cấu hình phần cứng, network Wi-Fi của tủ "
                            + "(mạng đang dùng, độ mạnh sóng, các mạng đã lưu và thứ tự ưu tiên).",
                    IOT, "/api/locker-technician/cabinet/{lockerId}/{view}", Map.of(),
                    path("lockerId", "Id tủ."),
                    view("view", "Phần cần xem.", "logs", "access-logs", "panel", "hardware", "network"),
                    number("limit", "Số dòng nhật ký (mặc định của hệ thống).", 1, 50)),
            tool("ktv_device_detail", LOCKER_TECHNICIAN, "Chi tiết thiết bị tủ",
                    "Chi tiết một bộ điều khiển tủ (id từ ktv_devices): kết nối, phiên bản, lần cuối báo.",
                    IOT, "/api/locker-technician/devices/{id}", Map.of(),
                    path("id", "Id thiết bị.")),
            tool("ktv_device_logs", LOCKER_TECHNICIAN, "Nhật ký thiết bị tủ",
                    "Nhật ký gần đây của một bộ điều khiển tủ.",
                    IOT, "/api/locker-technician/devices/{id}/logs", Map.of(),
                    path("id", "Id thiết bị.")),
            tool("ktv_drone_recovery_detail", LOCKER_TECHNICIAN, "Chi tiết thu hồi kiện drone",
                    "Chi tiết một nhiệm vụ thu hồi kiện drone giao cho người hỏi (id từ ktv_drone_recoveries).",
                    ORDER, "/api/locker-technician/drone-recoveries/{id}", Map.of(),
                    path("id", "Id sự cố / nhiệm vụ.")),
            tool("ktv_installation_detail", LOCKER_TECHNICIAN, "Chi tiết hồ sơ lắp đặt",
                    "Chi tiết một hồ sơ lắp đặt tủ (id từ ktv_installations): các bước, kết quả, lý do huỷ.",
                    LOCKER, "/api/locker-technician/installations/{id}", Map.of(),
                    path("id", "Id hồ sơ lắp đặt.")),
            tool("ktv_locker_installation", LOCKER_TECHNICIAN, "Lắp đặt gần nhất của tủ",
                    "Hồ sơ lắp đặt gần nhất của một tủ.",
                    LOCKER, "/api/locker-technician/lockers/{lockerId}/installation", Map.of(),
                    path("lockerId", "Id tủ.")),
            tool("ktv_box_active_order", LOCKER_TECHNICIAN, "Đơn đang giữ ô",
                    "Đơn đang chiếm một ô (nếu có): mã đơn, loại, trạng thái, hạn — để biết ô có đang giữ hàng.",
                    LOCKER, "/api/locker-technician/boxes/{boxId}/active-order", Map.of(),
                    path("boxId", "Id ô.")),
            tool("ktv_rating", LOCKER_TECHNICIAN, "Điểm đánh giá của tôi",
                    "Điểm đánh giá trung bình khách chấm cho các phiếu người hỏi đã xử lý.",
                    LOCKER, "/api/locker-technician/my-rating-average", Map.of()),
            tool("ktv_schedule_history", LOCKER_TECHNICIAN, "Lịch sử kiểm tra định kỳ",
                    "Các lượt kiểm tra của một lịch định kỳ người hỏi xem được (id từ ktv_locker_schedules).",
                    LOCKER, "/api/maintenance/schedules/{id}/logs", Map.of(),
                    path("id", "Id lịch.")),
            tool("ktv_on_shift", LOCKER_TECHNICIAN, "KTV đang trong ca",
                    "Các kỹ thuật viên đang trong ca trực.",
                    LOCKER, "/api/maintenance/technicians/presence", Map.of(),
                    choice("type", "Loại kỹ thuật viên (tuỳ chọn).", "LOCKER_TECHNICIAN", "DRONE_TECHNICIAN")),
            tool("ktv_returning_drones", LOCKER_TECHNICIAN, "Drone đang bay về trạm của tôi",
                    "Drone đang bay về (hoặc quá hạn chưa về) các trạm người hỏi phụ trách, chờ xác nhận \"Drone đã "
                            + "về trạm\": đơn, drone, giờ dự kiến về, pin đọc từ drone.",
                    ORDER, "/api/locker-technician/drone-orders/returning", Map.of()),
            tool("ktv_rules", LOCKER_TECHNICIAN, "Quy tắc đang áp dụng",
                    "Quy tắc nghiệp vụ công khai đang áp dụng do quản trị viên cấu hình, theo nhóm: locker = giữ ô, "
                            + "hạn lấy hàng, thuê ô, phiếu sự cố / SLA; iot = mở ô tại tủ, khoá mã nhập sai, báo cửa ô "
                            + "quên đóng, thời hạn xác nhận tại tủ; loyalty = điểm thưởng, hạng; store = cửa hàng; "
                            + "auth = đăng nhập, OTP; assistant = trợ lý; order = đơn, giá, drone; payment = thanh "
                            + "toán, hoàn tiền. Mỗi quy tắc có giá trị hiện tại, đơn vị và mô tả.",
                    DataTool.SETTINGS_BY_SCOPE, "/api/settings/{scope}/public", Map.of(), SCOPE),

            // ── Kỹ thuật viên drone ───────────────────────────────────────────────────────────────
            tool("drone_orders", DRONE_TECHNICIAN, "Đơn drone của tôi",
                    "Đơn drone người hỏi đang được mời / đang làm: chặng giao, tủ gửi, tủ nhận, drone, hạn.",
                    ORDER, "/api/drone-technician/drone-orders", Map.of(),
                    text("deliveryStage", "Lọc theo chặng giao (tuỳ chọn), ví dụ PICKUP_ASSIGNED, PICKED_UP.")),
            tool("drone_order_detail", DRONE_TECHNICIAN, "Chi tiết đơn drone",
                    "Chi tiết một đơn drone người hỏi đang hoặc đã làm (orderId từ drone_orders).",
                    ORDER, "/api/drone-technician/drone-orders/{orderId}", Map.of(),
                    path("orderId", "Id đơn.")),
            tool("drone_finished_orders", DRONE_TECHNICIAN, "Đơn drone đã xong",
                    "Đơn drone người hỏi từng phụ trách đã hoàn tất / huỷ / quá hạn, mới nhất trước.",
                    ORDER, "/api/drone-technician/drone-orders/history", Map.of(), PAGE, SIZE),
            tool("drone_shift", DRONE_TECHNICIAN, "Ca trực drone của tôi",
                    "Người hỏi đang trong ca giao drone hay không, GPS, có đang bận việc lấy hàng không.",
                    ORDER, "/api/drone-technician/drone-orders/presence", Map.of()),
            tool("drone_weather", DRONE_TECHNICIAN, "Thời tiết các trạm",
                    "Thời tiết và trạng thái bay (đang dừng hay không) của các trạm tủ.",
                    ORDER, "/api/drone-technician/drone-orders/weather/lockers", Map.of()),
            tool("drone_my_stations", DRONE_TECHNICIAN, "Trạm của tôi",
                    "Các trạm gắn với drone người hỏi phụ trách và chuyến đang chạy.",
                    ORDER, "/api/drone-technician/drone-orders/stations/mine", Map.of()),
            tool("drone_flights", DRONE_TECHNICIAN, "Lịch sử bay của drone",
                    "Lịch sử chuyến bay của một drone người hỏi phụ trách (droneUnitId từ drone_fleet).",
                    ORDER, "/api/drone-technician/drone-orders/drones/{droneUnitId}/flights", Map.of(),
                    path("droneUnitId", "Id drone."), PAGE, SIZE),
            tool("drone_incidents", DRONE_TECHNICIAN, "Sự cố rơi kiện",
                    "Sự cố rơi kiện người hỏi được giao hoặc liên quan.",
                    ORDER, "/api/drone-technician/drone-incidents", Map.of()),
            tool("drone_fleet", DRONE_TECHNICIAN, "Đội drone",
                    "Danh sách drone: trạng thái, pin, tủ đang đỗ, KTV phụ trách.",
                    LOCKER, "/api/drone-technician/drones", Map.of()),
            tool("drone_reports", DRONE_TECHNICIAN, "Phiếu sự cố drone",
                    "Phiếu sự cố drone. mine=true: phiếu tôi đang giữ; routed=true: phiếu đang chuyển tới tôi; "
                            + "all=true: mọi phiếu.",
                    LOCKER, "/api/drone-technician/reports", Map.of(),
                    flag("mine", "Chỉ phiếu tôi đang giữ."), flag("routed", "Phiếu đang chuyển tới tôi."),
                    flag("all", "Mọi phiếu.")),
            tool("drone_schedules", DRONE_TECHNICIAN, "Lịch bảo trì drone của tôi",
                    "Lịch bảo trì định kỳ drone của người hỏi (gồm kỳ được giao kiểm tra thay).",
                    LOCKER, "/api/maintenance/schedules", Map.of("mine", "true", "target", "DRONE"),
                    text("status", "Lọc trạng thái lịch (tuỳ chọn).")),
            tool("drone_performance", DRONE_TECHNICIAN, "Hiệu suất của tôi",
                    "Hiệu suất xử lý phiếu drone của người hỏi.",
                    LOCKER, "/api/drone-technician/my-performance", Map.of()),
            tool("drone_dispatch_queue", DRONE_TECHNICIAN, "Hàng chờ phóng drone",
                    "Các yêu cầu giao drone đang chờ / đang điều phối ở trạm.",
                    LOCKER, "/api/drone-technician/drone-deliveries", Map.of(),
                    text("status", "Lọc theo trạng thái (tuỳ chọn).")),
            tool("drone_incident_detail", DRONE_TECHNICIAN, "Chi tiết sự cố drone",
                    "Chi tiết một sự cố rơi kiện / giao drone (id từ drone_incidents).",
                    ORDER, "/api/drone-technician/drone-incidents/{id}", Map.of(),
                    path("id", "Id sự cố.")),
            tool("drone_report_detail", DRONE_TECHNICIAN, "Chi tiết phiếu drone",
                    "Chi tiết một phiếu sự cố / bảo trì drone (id từ drone_reports).",
                    LOCKER, "/api/drone-technician/reports/{id}", Map.of(),
                    path("id", "Id phiếu.")),
            tool("drone_report_history", DRONE_TECHNICIAN, "Lịch sử xử lý phiếu drone",
                    "Các bước đã làm với một phiếu drone: nhận, sửa, đóng, ai làm, lúc nào.",
                    LOCKER, "/api/drone-technician/reports/{id}/logs", Map.of(),
                    path("id", "Id phiếu.")),
            tool("drone_order_comm_logs", DRONE_TECHNICIAN, "Nhật ký drone ↔ tủ của đơn",
                    "Nhật ký giao tiếp drone – tủ của một đơn drone (thả hàng, mở nắp, servo, lỗi).",
                    ORDER, "/api/drone-technician/drone-orders/{orderId}/comm-logs", Map.of(),
                    path("orderId", "Id đơn."), number("limit", "Số dòng (tuỳ chọn).", 1, 50)),
            tool("drone_order_weather", DRONE_TECHNICIAN, "Thời tiết chặng bay của đơn",
                    "Thời tiết ở tủ gửi / tủ nhận của một đơn drone và có bay được không.",
                    ORDER, "/api/drone-technician/drone-orders/{orderId}/weather", Map.of(),
                    path("orderId", "Id đơn.")),
            tool("drone_unit_logs", DRONE_TECHNICIAN, "Nhật ký drone",
                    "Nhật ký vận hành / bảo trì của một drone (id từ drone_fleet).",
                    LOCKER, "/api/drone-technician/drones/{id}/logs", Map.of(),
                    path("id", "Id drone.")),
            tool("drone_rating", DRONE_TECHNICIAN, "Điểm đánh giá của tôi",
                    "Điểm đánh giá trung bình người hỏi nhận được.",
                    LOCKER, "/api/drone-technician/my-rating-average", Map.of()),
            tool("drone_schedule_history", DRONE_TECHNICIAN, "Lịch sử kiểm tra định kỳ drone",
                    "Các lượt kiểm tra của một lịch định kỳ drone người hỏi xem được (id từ drone_schedules).",
                    LOCKER, "/api/maintenance/schedules/{id}/logs", Map.of(),
                    path("id", "Id lịch.")),
            tool("drone_on_shift", DRONE_TECHNICIAN, "KTV đang trong ca",
                    "Các kỹ thuật viên đang trong ca trực.",
                    LOCKER, "/api/maintenance/technicians/presence", Map.of(),
                    choice("type", "Loại kỹ thuật viên (tuỳ chọn).", "LOCKER_TECHNICIAN", "DRONE_TECHNICIAN")),
            tool("drone_recoveries", DRONE_TECHNICIAN, "Thu hồi kiện được giao",
                    "Nhiệm vụ thu hồi kiện drone rơi mà admin giao cho người hỏi.",
                    ORDER, "/api/locker-technician/drone-recoveries", Map.of()),
            tool("drone_rules", DRONE_TECHNICIAN, "Quy tắc đang áp dụng",
                    "Quy tắc nghiệp vụ công khai đang áp dụng do quản trị viên cấu hình, theo nhóm: locker = giữ ô, "
                            + "hạn lấy hàng, thuê ô, phiếu sự cố / SLA; iot = mở ô tại tủ, khoá mã nhập sai, báo cửa ô "
                            + "quên đóng, thời hạn xác nhận tại tủ; loyalty = điểm thưởng, hạng; store = cửa hàng; "
                            + "auth = đăng nhập, OTP; assistant = trợ lý; order = đơn, giá, drone; payment = thanh "
                            + "toán, hoàn tiền. Mỗi quy tắc có giá trị hiện tại, đơn vị và mô tả.",
                    DataTool.SETTINGS_BY_SCOPE, "/api/settings/{scope}/public", Map.of(), SCOPE),

            // ── Quản trị viên ─────────────────────────────────────────────────────────────────────
            tool("admin_dashboard", ADMIN, "Tổng quan hệ thống",
                    "Số liệu tổng quan: đơn hôm nay, đơn đang chạy, doanh thu, tủ, cảnh báo.",
                    ORDER, "/api/admin/dashboard/overview", Map.of()),
            tool("admin_search_orders", ADMIN, "Tìm đơn",
                    "Tìm đơn toàn hệ thống. q = mã đơn hoặc từ khoá; lọc trạng thái, loại, thanh toán, khoảng "
                            + "ngày, người tạo, tủ. Kết quả có totalElements = tổng số đơn khớp.",
                    ORDER, "/api/admin/orders/search", Map.of(),
                    text("q", "Mã đơn hoặc từ khoá."), text("status", "Trạng thái đơn, ví dụ COMPLETED, CANCELLED."),
                    choice("type", "Loại đơn.", "SEND", "RENTAL", "DRONE_DELIVERY"),
                    choice("paymentStatus", "Trạng thái thanh toán.", "UNPAID", "PAID", "REFUND_PENDING", "REFUNDED"),
                    FROM, TO, id("userId", "Id người tạo đơn."), id("lockerId", "Id tủ."), PAGE, SIZE),
            tool("admin_order_detail", ADMIN, "Chi tiết đơn",
                    "Chi tiết một đơn theo id (lấy id từ admin_search_orders).",
                    ORDER, "/api/admin/orders/{id}/detail", Map.of(), path("id", "Id đơn.")),
            tool("admin_revenue", ADMIN, "Doanh thu",
                    "Tổng hợp doanh thu trong khoảng ngày.",
                    ORDER, "/api/admin/revenue/summary", Map.of(), FROM, TO),
            tool("admin_users", ADMIN, "Người dùng",
                    "Tìm tài khoản: tên, email, vai trò, trạng thái.",
                    USER, "/api/admin/users", Map.of(),
                    text("search", "Tên, email hoặc số điện thoại."),
                    choice("role", "Vai trò.", "CUSTOMER", "LOCKER_TECHNICIAN", "DRONE_TECHNICIAN", "ADMIN"),
                    text("status", "Trạng thái tài khoản (tuỳ chọn).")),
            tool("admin_user_detail", ADMIN, "Chi tiết người dùng",
                    "Chi tiết một tài khoản theo id.",
                    USER, "/api/admin/users/{id}", Map.of(), path("id", "Id người dùng.")),
            tool("admin_lockers", ADMIN, "Tủ",
                    "Danh sách tủ: trạng thái, địa chỉ, KTV phụ trách.",
                    LOCKER, "/api/admin/lockers", Map.of(), id("technicianId", "Lọc theo KTV phụ trách.")),
            tool("admin_locker_stats", ADMIN, "Thống kê tủ",
                    "Thống kê ô theo tủ: tổng, trống, đang dùng, lỗi.",
                    LOCKER, "/api/admin/lockers/stats", Map.of()),
            tool("admin_reports", ADMIN, "Phiếu sự cố",
                    "Phiếu sự cố tủ và drone toàn hệ thống.",
                    LOCKER, "/api/admin/lockers/reports", Map.of(),
                    id("userId", "Người báo."), id("technicianId", "KTV đang giữ phiếu.")),
            tool("admin_schedules", ADMIN, "Lịch bảo trì",
                    "Lịch bảo trì định kỳ tủ hoặc drone, có phân trang.",
                    LOCKER, "/api/admin/lockers/schedules/paged", Map.of(),
                    choice("target", "Loại thiết bị.", "LOCKER", "DRONE"), text("status", "Trạng thái lịch."),
                    id("technicianId", "KTV."), text("search", "Từ khoá."), PAGE, SIZE),
            tool("admin_technician_presence", ADMIN, "KTV trong ca",
                    "KTV đang trong ca (all=true: cả KTV ngoài ca).",
                    LOCKER, "/api/admin/maintenance/technicians/presence", Map.of(),
                    choice("type", "Loại KTV.", "LOCKER", "DRONE"), flag("all", "Gồm cả KTV ngoài ca.")),
            tool("admin_drones", ADMIN, "Drone",
                    "Danh sách drone: trạng thái, pin, tủ, KTV phụ trách.",
                    LOCKER, "/api/admin/drones", Map.of(), text("status", "Trạng thái drone."),
                    id("lockerId", "Tủ đang đỗ.")),
            tool("admin_drone_orders", ADMIN, "Đơn drone",
                    "Đơn giao drone toàn hệ thống.",
                    ORDER, "/api/admin/drone-orders", Map.of(),
                    text("deliveryStage", "Chặng giao."), flag("includeFinished", "Gồm đơn đã xong (mặc định có)."),
                    id("droneUnitId", "Id drone.")),
            tool("admin_drone_incidents", ADMIN, "Sự cố rơi kiện",
                    "Sự cố rơi kiện toàn hệ thống và trạng thái xử lý.",
                    ORDER, "/api/admin/drone-incidents", Map.of()),
            tool("admin_flight_stations", ADMIN, "Thời tiết & bay",
                    "Trạng thái bay từng trạm: thời tiết, đang dừng, người dừng, lý do.",
                    ORDER, "/api/admin/drone-flight-control/stations", Map.of()),
            tool("admin_refunds", ADMIN, "Hoàn tiền",
                    "Yêu cầu hoàn tiền: trạng thái, số tiền, đơn, ngày.",
                    PAYMENT, "/api/admin/payments/refunds", Map.of(),
                    text("status", "Trạng thái hoàn tiền."), FROM, TO, id("orderId", "Id đơn."), PAGE, SIZE),
            tool("admin_payments", ADMIN, "Thanh toán",
                    "Giao dịch thanh toán: trạng thái, phương thức, số tiền, đơn.",
                    PAYMENT, "/api/admin/payments/search", Map.of(),
                    text("q", "Từ khoá / mã."), text("status", "Trạng thái."), FROM, TO,
                    id("orderId", "Id đơn."), id("userId", "Id người trả."), PAGE, SIZE),
            tool("admin_payment_stats", ADMIN, "Thống kê thanh toán",
                    "Thống kê thanh toán trong khoảng ngày.",
                    PAYMENT, "/api/admin/payments/stats", Map.of(), FROM, TO),
            tool("admin_feedback", ADMIN, "Đánh giá của khách",
                    "Đánh giá của khách: số sao, nội dung, đã xử lý chưa.",
                    ORDER, "/api/admin/feedback", Map.of(),
                    number("minRating", "Số sao tối thiểu.", 1, 5), number("maxRating", "Số sao tối đa.", 1, 5),
                    flag("isResolved", "Đã xử lý."), FROM, TO, PAGE, SIZE),
            tool("admin_audit_logs", ADMIN, "Nhật ký thao tác",
                    "Nhật ký thao tác của admin/KTV/hệ thống.",
                    USER, "/api/admin/audit-logs", Map.of(),
                    text("q", "Từ khoá."), id("actorUserId", "Người thao tác."), id("lockerId", "Tủ."),
                    FROM, TO, PAGE, SIZE),
            tool("admin_iot_devices", ADMIN, "Thiết bị IoT",
                    "Trạng thái kết nối bộ điều khiển các tủ.",
                    IOT, "/api/admin/iot/device-status", Map.of()),
            tool("admin_loyalty", ADMIN, "Thống kê điểm thưởng",
                    "Thống kê chương trình điểm thưởng.",
                    LOYALTY, "/api/admin/loyalty/statistics", Map.of()),
            tool("admin_stores", ADMIN, "Địa điểm",
                    "Danh sách địa điểm đặt tủ.",
                    STORE, "/api/admin/stores", Map.of(), text("search", "Từ khoá."),
                    text("status", "Trạng thái.")),
            tool("admin_store_detail", ADMIN, "Chi tiết địa điểm",
                    "Chi tiết một địa điểm đặt tủ.",
                    STORE, "/api/admin/stores/{id}", Map.of(), path("id", "Id địa điểm.")),

            // Báo cáo, thống kê
            tool("admin_revenue_report", ADMIN, "Báo cáo doanh thu",
                    "Doanh thu chi tiết: view=daily theo ngày, by-locker theo tủ, by-service theo dịch vụ, "
                            + "by-store theo địa điểm, by-customer theo khách, entries từng khoản đã thu / đã hoàn.",
                    ORDER, "/api/admin/revenue/{view}", Map.of(),
                    view("view", "Kiểu báo cáo.", "daily", "by-locker", "by-service", "by-store", "by-customer",
                            "entries"),
                    FROM, TO, id("storeId", "Chỉ tủ của địa điểm này (by-locker)."),
                    text("q", "Tìm khách theo tên / SĐT / email (by-customer)."),
                    choice("kind", "Loại khoản (entries).", "PAYMENTS", "REFUNDS", "NET"), PAGE, SIZE),
            tool("admin_revenue_by_method", ADMIN, "Doanh thu theo phương thức",
                    "Doanh thu chia theo phương thức thanh toán.",
                    ORDER, "/api/admin/revenue", Map.of(), FROM, TO),
            tool("admin_customer_revenue", ADMIN, "Chi tiêu của một khách",
                    "Doanh thu từ một khách hàng (userId) trong khoảng ngày.",
                    ORDER, "/api/admin/revenue/customers/{userId}", Map.of(),
                    path("userId", "Id người dùng."), FROM, TO),
            tool("admin_order_statistics", ADMIN, "Thống kê đơn",
                    "Thống kê đơn theo trạng thái, loại.",
                    ORDER, "/api/admin/orders/statistics", Map.of()),
            tool("admin_peak_hours", ADMIN, "Giờ cao điểm",
                    "Số đơn theo khung giờ trong khoảng ngày.",
                    ORDER, "/api/admin/dashboard/peak-hours", Map.of(), FROM, TO),
            tool("admin_user_growth", ADMIN, "Tăng trưởng người dùng",
                    "Số người dùng mới theo tháng.",
                    USER, "/api/admin/users/growth", Map.of(), number("months", "Số tháng gần nhất.", 1, 36)),
            tool("admin_deleted_users", ADMIN, "Tài khoản đã xoá",
                    "Các tài khoản đã xoá / yêu cầu xoá.",
                    USER, "/api/admin/users/deleted", Map.of()),
            tool("admin_feedback_detail", ADMIN, "Chi tiết đánh giá",
                    "Chi tiết một đánh giá của khách (id từ admin_feedback).",
                    ORDER, "/api/admin/feedback/{id}", Map.of(), path("id", "Id đánh giá.")),
            tool("admin_feedback_analytics", ADMIN, "Phân tích đánh giá",
                    "view=feedback: thống kê đánh giá theo kỳ; view=satisfaction: mức hài lòng.",
                    ORDER, "/api/admin/analytics/{view}", Map.of(),
                    view("view", "Loại phân tích.", "feedback", "satisfaction"),
                    text("period", "Kỳ (feedback), ví dụ WEEK, MONTH.")),

            // Tủ, lắp đặt, kỹ thuật viên
            tool("admin_locker_detail", ADMIN, "Chi tiết tủ",
                    "Chi tiết một tủ: trạng thái, địa chỉ, ô, KTV phụ trách.",
                    LOCKER, "/api/admin/lockers/{id}", Map.of(), path("id", "Id tủ.")),
            tool("admin_report_history", ADMIN, "Lịch sử xử lý phiếu",
                    "Các bước đã làm với một phiếu sự cố (id từ admin_reports).",
                    LOCKER, "/api/admin/lockers/reports/{id}/logs", Map.of(), path("id", "Id phiếu.")),
            tool("admin_installations", ADMIN, "Hồ sơ lắp đặt",
                    "Các hồ sơ lắp đặt tủ và trạng thái.",
                    LOCKER, "/api/admin/lockers/installations", Map.of(), text("status", "Lọc trạng thái.")),
            tool("admin_installation_detail", ADMIN, "Chi tiết hồ sơ lắp đặt",
                    "Chi tiết một hồ sơ lắp đặt tủ.",
                    LOCKER, "/api/admin/lockers/installations/{id}", Map.of(), path("id", "Id hồ sơ.")),
            tool("admin_technician_performance", ADMIN, "Hiệu suất kỹ thuật viên",
                    "Hiệu suất của một kỹ thuật viên (id người dùng).",
                    LOCKER, "/api/admin/lockers/technicians/{id}/performance", Map.of(),
                    path("id", "Id kỹ thuật viên.")),
            tool("admin_iot_box_status", ADMIN, "Trạng thái phần cứng ô",
                    "Trạng thái phần cứng các ô (khoá, cảm biến) theo tủ.",
                    IOT, "/api/admin/iot/box-status", Map.of(), id("lockerId", "Id tủ.")),
            tool("admin_iot_gateways", ADMIN, "Bộ điều khiển tủ",
                    "Danh sách bộ điều khiển (gateway) của các tủ.",
                    IOT, "/api/admin/iot/gateways", Map.of()),
            tool("admin_iot_locker_logs", ADMIN, "Nhật ký IoT của tủ",
                    "Nhật ký IoT gần đây của một tủ.",
                    IOT, "/api/admin/iot/lockers/{lockerId}/logs", Map.of(), path("lockerId", "Id tủ.")),

            // Drone
            tool("admin_drone_detail", ADMIN, "Chi tiết drone",
                    "Chi tiết một drone: trạng thái, pin, trạm, KTV.",
                    LOCKER, "/api/admin/drones/{id}", Map.of(), path("id", "Id drone.")),
            tool("admin_drone_history", ADMIN, "Lịch sử drone",
                    "view=logs nhật ký vận hành, iot-logs nhật ký thiết bị, maintenance-history lịch sử bảo trì, "
                            + "device thiết bị Pi / Pixhawk gắn trên drone (online, pin, lần báo gần nhất).",
                    LOCKER, "/api/admin/drones/{id}/{view}", Map.of(), path("id", "Id drone."),
                    view("view", "Phần cần xem.", "logs", "iot-logs", "maintenance-history", "device")),
            tool("admin_drone_devices", ADMIN, "Thiết bị drone",
                    "Bộ điều khiển gắn trên các drone.",
                    LOCKER, "/api/admin/drone-devices", Map.of()),
            tool("admin_drone_order_detail", ADMIN, "Chi tiết đơn drone",
                    "Chi tiết điều phối một đơn drone: chặng, KTV, drone, tủ.",
                    ORDER, "/api/admin/drone-orders/{orderId}", Map.of(), path("orderId", "Id đơn.")),
            tool("admin_drone_order_weather", ADMIN, "Thời tiết chặng bay",
                    "Thời tiết tủ gửi / tủ nhận của một đơn drone.",
                    ORDER, "/api/admin/drone-orders/{orderId}/weather", Map.of(), path("orderId", "Id đơn.")),
            tool("admin_station_weather", ADMIN, "Thời tiết các trạm",
                    "Thời tiết hiện tại ở các tủ / trạm bay.",
                    ORDER, "/api/admin/drone-orders/weather/lockers", Map.of()),
            tool("admin_drone_incident_detail", ADMIN, "Chi tiết sự cố drone",
                    "Chi tiết một sự cố drone (id từ admin_drone_incidents).",
                    ORDER, "/api/admin/drone-incidents/{id}", Map.of(), path("id", "Id sự cố.")),
            tool("admin_drone_comm_logs", ADMIN, "Nhật ký drone ↔ tủ",
                    "Nhật ký giao tiếp drone – tủ gom theo nhóm: ORDER theo đơn, LID_TEST thử nắp, SERVO_TEST "
                            + "thử servo, OTHER khác.",
                    ORDER, "/api/admin/drone-locker-logs/groups", Map.of(),
                    requiredChoice("category", "Nhóm.", "ORDER", "LID_TEST", "SERVO_TEST", "OTHER"),
                    text("order", "Mã đơn."), id("droneId", "Id drone."), id("lockerId", "Id tủ."),
                    text("eventType", "Loại sự kiện."), text("processingStatus", "Trạng thái xử lý."), PAGE, SIZE),
            tool("admin_order_comm_logs", ADMIN, "Nhật ký drone ↔ tủ của đơn",
                    "Toàn bộ nhật ký giao tiếp drone – tủ của một đơn.",
                    ORDER, "/api/admin/drone-locker-logs/orders/{orderId}", Map.of(), path("orderId", "Id đơn.")),
            tool("admin_flight_control", ADMIN, "Chặn bay & tạm dừng trạm",
                    "view=blocks các lần hệ thống chặn bay, blocks/summary tổng hợp, suspension-logs lịch sử "
                            + "tạm dừng / mở lại bay ở trạm.",
                    ORDER, "/api/admin/drone-flight-control/{view}", Map.of(),
                    view("view", "Phần cần xem.", "blocks", "blocks/summary", "suspension-logs"),
                    text("cause", "Lý do chặn (blocks)."), id("lockerId", "Id tủ."),
                    text("orderCode", "Mã đơn (blocks)."), number("hours", "Trong N giờ gần nhất.", 1, 720),
                    number("limit", "Số dòng (suspension-logs).", 1, 50), PAGE, SIZE),

            // Thanh toán, khuyến mãi, điểm, thông báo, hệ thống
            tool("admin_payment_detail", ADMIN, "Chi tiết thanh toán",
                    "Chi tiết một giao dịch thanh toán (id từ admin_payments).",
                    PAYMENT, "/api/admin/payments/{id}/detail", Map.of(), path("id", "Id thanh toán.")),
            tool("admin_promotions", ADMIN, "Khuyến mãi",
                    "Các chương trình khuyến mãi / mã giảm giá.",
                    ORDER, "/api/admin/promotions/search", Map.of(), text("keyword", "Từ khoá hoặc mã.")),
            tool("admin_promotion_detail", ADMIN, "Chi tiết khuyến mãi",
                    "Chi tiết một chương trình khuyến mãi.",
                    ORDER, "/api/admin/promotions/{promotionId}", Map.of(), path("promotionId", "Id khuyến mãi.")),
            tool("admin_loyalty_members", ADMIN, "Thành viên điểm thưởng",
                    "Thành viên chương trình điểm: điểm, hạng, hoạt động gần nhất.",
                    LOYALTY, "/api/admin/loyalty/members", Map.of()),
            tool("admin_loyalty_transactions", ADMIN, "Giao dịch điểm",
                    "Giao dịch điểm: scope=ISSUED điểm đã phát, REDEEMED đã dùng, ALL tất cả.",
                    LOYALTY, "/api/admin/loyalty/transactions", Map.of(),
                    choice("scope", "Phạm vi.", "ISSUED", "REDEEMED", "ALL"), flag("thisMonth", "Chỉ tháng này."),
                    FROM, TO, id("userId", "Id người dùng."), text("orderType", "Loại đơn."), PAGE, SIZE),
            tool("admin_loyalty_period", ADMIN, "Tổng hợp điểm theo kỳ",
                    "Điểm đã phát / đã dùng trong khoảng ngày.",
                    LOYALTY, "/api/admin/loyalty/period-summary", Map.of(), FROM, TO),
            tool("admin_user_loyalty", ADMIN, "Điểm của một người",
                    "Điểm thưởng, hạng của một người dùng.",
                    LOYALTY, "/api/admin/loyalty/users/{userId}", Map.of(), path("userId", "Id người dùng.")),
            tool("admin_user_loyalty_history", ADMIN, "Lịch sử điểm của một người",
                    "Lịch sử cộng / trừ điểm của một người dùng.",
                    LOYALTY, "/api/admin/loyalty/users/{userId}/history", Map.of(), path("userId", "Id người dùng.")),
            tool("admin_notifications", ADMIN, "Thông báo đã gửi",
                    "Tìm thông báo đã gửi cho người dùng.",
                    NOTIFICATION, "/api/admin/notifications/search", Map.of(), text("status", "Trạng thái gửi."),
                    text("type", "Loại thông báo."), text("search", "Từ khoá."), PAGE, SIZE),
            tool("admin_notification_stats", ADMIN, "Thống kê thông báo",
                    "Số thông báo theo kênh / trạng thái.",
                    NOTIFICATION, "/api/admin/notifications/stats", Map.of()),
            tool("admin_settings", ADMIN, "Cấu hình nghiệp vụ",
                    "Mọi quy tắc nghiệp vụ (cả loại không công khai) của một nhóm, như trang Cấu hình nghiệp vụ: "
                            + "khoá, tên, giá trị hiện tại, mặc định, giới hạn, đơn vị, mô tả. scope: order = đơn, giá, "
                            + "drone; locker = ô, phiếu sự cố, SLA, KTV; iot = mở ô, khoá mã, cửa quên đóng; payment = "
                            + "thanh toán, hoàn tiền; loyalty = điểm; store = cửa hàng; auth = đăng nhập; assistant = "
                            + "trợ lý, kho tri thức.",
                    DataTool.SETTINGS_BY_SCOPE, "/api/admin/settings/{scope}", Map.of(), SCOPE),
            tool("admin_settings_audits", ADMIN, "Lịch sử đổi cấu hình",
                    "Ai đổi quy tắc nghiệp vụ nào của một nhóm, từ giá trị nào sang giá trị nào, lúc nào.",
                    DataTool.SETTINGS_BY_SCOPE, "/api/admin/settings/{scope}/audits", Map.of(), SCOPE),
            tool("admin_cabinet", ADMIN, "Bộ điều khiển & Wi-Fi của tủ",
                    "Bộ điều khiển (Pi) của một tủ, như trang Điều khiển tủ: view=network Wi-Fi đang dùng, độ mạnh "
                            + "sóng, các mạng đã lưu và thứ tự ưu tiên; panel trạng thái ô / nắp; hardware sơ đồ chân; "
                            + "logs nhật ký điều khiển; access-logs nhật ký mở ô.",
                    IOT, "/api/locker-technician/cabinet/{lockerId}/{view}", Map.of(), path("lockerId", "Id tủ."),
                    view("view", "Phần cần xem.", "network", "panel", "hardware", "logs", "access-logs"),
                    number("limit", "Số dòng nhật ký (mặc định của hệ thống).", 1, 50)),
            tool("admin_locker_installation", ADMIN, "Hồ sơ lắp đặt của tủ",
                    "Hồ sơ lắp đặt / nghiệm thu gần nhất của một tủ: KTV, các bước, ảnh, trạng thái duyệt.",
                    LOCKER, "/api/admin/lockers/{lockerId}/installation", Map.of(), path("lockerId", "Id tủ.")),
            tool("admin_drone_sessions", ADMIN, "Phiên drone ↔ tủ đang chạy",
                    "Các phiên giao nhận drone ↔ tủ đang diễn ra: đơn, drone, tủ, bước hiện tại.",
                    ORDER, "/api/admin/drone-locker-logs/active-sessions", Map.of()),
            tool("admin_scheduler_status", ADMIN, "Tác vụ tự động",
                    "Trạng thái các tác vụ chạy định kỳ (hết hạn đơn, nhắc lấy hàng…).",
                    ORDER, "/api/admin/scheduler/status", Map.of())
    );

    private DataToolCatalog() {
    }

    static List<DataTool> forRole(String role) {
        if (role == null) {
            return List.of();
        }
        return TOOLS.stream().filter(tool -> tool.role().equals(role)).toList();
    }

    static List<DataTool> all() {
        return TOOLS;
    }

    private static DataTool tool(String name, String role, String label, String description, String service,
                                 String path, Map<String, String> fixedQuery, Param... params) {
        return new DataTool(name, role, label, description, service, path, fixedQuery,
                new ArrayList<>(List.of(params)));
    }
}
