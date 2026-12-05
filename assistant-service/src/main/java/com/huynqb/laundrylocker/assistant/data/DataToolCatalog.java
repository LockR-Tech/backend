package com.huynqb.laundrylocker.assistant.data;

import com.huynqb.laundrylocker.assistant.data.DataTool.Param;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.huynqb.laundrylocker.assistant.data.DataTool.Param.choice;
import static com.huynqb.laundrylocker.assistant.data.DataTool.Param.flag;
import static com.huynqb.laundrylocker.assistant.data.DataTool.Param.id;
import static com.huynqb.laundrylocker.assistant.data.DataTool.Param.number;
import static com.huynqb.laundrylocker.assistant.data.DataTool.Param.path;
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
                    text("status", "Trạng thái."))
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
