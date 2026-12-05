package com.huynqb.laundrylocker.assistant.settings;

import com.huynqb.laundrylocker.common.settings.SettingDefinition;
import com.huynqb.laundrylocker.common.settings.SettingsCatalog;
import org.springframework.stereotype.Component;

import java.util.List;

import static com.huynqb.laundrylocker.common.settings.SettingDefinition.bool;
import static com.huynqb.laundrylocker.common.settings.SettingDefinition.integer;

/// Quy tắc của trợ lý admin chỉnh được (ADR-0005) — /api/admin/settings/assistant.
@Component
public class AssistantSettingsCatalog implements SettingsCatalog {

    public static final String ENABLED = "app.assistant.enabled";
    public static final String MIN_SCORE_PERCENT = "app.assistant.min-score-percent";
    public static final String TOP_K = "app.assistant.top-k";
    public static final String QUESTIONS_PER_HOUR = "app.assistant.questions-per-hour";
    public static final String HISTORY_TURNS = "app.assistant.history-turns";
    public static final String ORDER_CONTEXT_ENABLED = "app.assistant.order-context-enabled";
    public static final String RESTORE_DIACRITICS = "app.assistant.restore-diacritics";
    public static final String LIVE_DATA_ENABLED = "app.assistant.live-data-enabled";
    public static final String LIVE_DATA_MAX_ROUNDS = "app.assistant.live-data-max-rounds";

    private static final String ASSISTANT = "Trợ lý hỏi đáp";

    @Override
    public List<SettingDefinition> definitions() {
        return List.of(
                bool(ENABLED, ASSISTANT, "Bật trợ lý hỏi đáp",
                        "Tắt thì app ẩn màn hình trợ lý và API hỏi đáp trả lỗi.", true).asPublic(),
                integer(MIN_SCORE_PERCENT, ASSISTANT, "Ngưỡng liên quan tối thiểu",
                        "Đoạn tài liệu giống câu hỏi dưới ngưỡng này bị bỏ qua; không đoạn nào đạt thì trợ lý trả "
                                + "lời \"tài liệu chưa đề cập\" mà không gọi mô hình. Tinh chỉnh bằng bộ đánh giá.",
                        35, 0, 100, "%"),
                integer(TOP_K, ASSISTANT, "Số đoạn tài liệu gửi kèm mỗi câu hỏi",
                        "Nhiều đoạn hơn thì trả lời đầy đủ hơn nhưng tốn chi phí hơn.", 5, 1, 10, "đoạn"),
                integer(QUESTIONS_PER_HOUR, ASSISTANT, "Số câu hỏi tối đa mỗi giờ của một người",
                        "Khống chế chi phí gọi mô hình.", 30, 1, 1000, "câu"),
                integer(HISTORY_TURNS, ASSISTANT, "Số lượt hội thoại trước gửi kèm",
                        "Giúp hiểu câu hỏi nối tiếp (\"còn phí thì sao?\"). 0 = mỗi câu độc lập.",
                        3, 0, 10, "lượt"),
                bool(ORDER_CONTEXT_ENABLED, ASSISTANT, "Trả lời về đơn hàng của chính người hỏi",
                        "Câu hỏi về đơn của chính người hỏi (trạng thái, thanh toán, hạn lấy hàng, giờ hết thuê, "
                                + "hàng người khác gửi tới) được trả lời từ dữ liệu đơn thật lúc hỏi, gửi kèm cho mô "
                                + "hình. Không bao giờ gửi mã PIN/QR, mã lấy hàng, số điện thoại đầy đủ hay email. "
                                + "Tắt thì trợ lý chỉ dựa vào tài liệu.", true),
                bool(RESTORE_DIACRITICS, ASSISTANT, "Thêm dấu cho câu hỏi gõ không dấu",
                        "Câu hỏi tiếng Việt gõ không dấu được mô hình thêm dấu trước khi tìm tài liệu, giúp tìm "
                                + "đúng hơn. Tốn thêm một lượt gọi mô hình ngắn cho mỗi câu như vậy; lỗi thì dùng "
                                + "nguyên câu gốc.", true),
                bool(LIVE_DATA_ENABLED, ASSISTANT, "Trả lời từ dữ liệu hệ thống theo vai trò",
                        "Trợ lý được tra dữ liệu thật lúc hỏi (đơn, phiếu sự cố, lịch bảo trì, tủ, drone, thanh "
                                + "toán…) bằng các công cụ chỉ-đọc của đúng vai trò người hỏi đang dùng — cùng phạm "
                                + "vi dữ liệu họ tự xem được trong app hoặc trang quản trị. Không bao giờ gửi mã "
                                + "PIN/QR, mã lấy hàng, OTP, mật khẩu, số tài khoản; số điện thoại và email bị che. "
                                + "Tắt thì trợ lý chỉ dựa vào tài liệu (và dữ liệu đơn của khách).", true),
                integer(LIVE_DATA_MAX_ROUNDS, ASSISTANT, "Số lượt tra dữ liệu tối đa mỗi câu hỏi",
                        "Mỗi lượt mô hình có thể tra nhiều công cụ cùng lúc. Nhiều lượt hơn thì trả lời được câu "
                                + "phức tạp hơn nhưng chậm và tốn chi phí hơn.", 3, 1, 6, "lượt"));
    }
}
