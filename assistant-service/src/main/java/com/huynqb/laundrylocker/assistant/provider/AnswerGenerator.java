package com.huynqb.laundrylocker.assistant.provider;

import com.huynqb.laundrylocker.assistant.knowledge.RetrievedChunk;

import java.util.List;
import java.util.Map;

/// Sinh câu trả lời từ các đoạn tài liệu truy xuất được, dữ liệu đơn của người hỏi (nếu có) và — khi
/// bật — dữ liệu hệ thống tra bằng công cụ chỉ-đọc theo vai trò người hỏi đang dùng (F4-G12).
public interface AnswerGenerator {

    boolean configured();

    String model();

    GeneratedAnswer generate(Request request);

    /// `history` là các lượt trước, xen kẽ USER/ASSISTANT, bắt đầu bằng USER. `extra` (có thể null) là
    /// tài liệu dựng lúc hỏi — hiện là "Đơn hàng của bạn" — gửi sau các đoạn, nên trích dẫn trỏ vào nó
    /// có `chunkIndex == chunks.size()`.
    default GeneratedAnswer generate(
            String question, List<RetrievedChunk> chunks, List<ChatTurn> history, ContextDocument extra) {
        return generate(new Request(question, chunks, history, extra, false, null, null));
    }

    /// [english] = người hỏi dùng app bằng tiếng Anh ⇒ trả lời bằng tiếng Anh (F3-G15).
    default GeneratedAnswer generate(
            String question, List<RetrievedChunk> chunks, List<ChatTurn> history, ContextDocument extra,
            boolean english) {
        return generate(new Request(question, chunks, history, extra, english, null, null));
    }

    default GeneratedAnswer generate(String question, List<RetrievedChunk> chunks, List<ChatTurn> history) {
        return generate(question, chunks, history, null);
    }

    /// Một câu hỏi cần trả lời. `role` = vai trò người hỏi đang dùng (CUSTOMER, LOCKER_TECHNICIAN,
    /// DRONE_TECHNICIAN, ADMIN; null = không rõ). `liveData` null ⇒ không có công cụ tra dữ liệu.
    record Request(
            String question, List<RetrievedChunk> chunks, List<ChatTurn> history, ContextDocument extra,
            boolean english, String role, LiveData liveData) {

        public Request {
            chunks = chunks == null ? List.of() : chunks;
            history = history == null ? List.of() : history;
        }
    }

    record ChatTurn(boolean fromUser, String content) {
    }

    /// Tài liệu không nằm trong kho tri thức, dựng riêng cho câu hỏi này. `context` là dòng mô tả
    /// ngắn (ví dụ thời điểm lấy dữ liệu), cũng dùng làm "mục" của nguồn trả về app.
    record ContextDocument(String title, String context, String content) {
    }

    /// Bộ công cụ chỉ-đọc của người hỏi cho câu hỏi này. Gọi công cụ không bao giờ ném lỗi: lỗi trả về
    /// [ToolOutput] có `error = true` để mô hình biết và nói lại với người hỏi.
    interface LiveData {

        List<ToolSpec> tools();

        ToolOutput call(String name, Map<String, Object> input);

        /// Số lượt mô hình được gọi công cụ tối đa cho một câu hỏi; hết lượt thì phải trả lời.
        int maxRounds();
    }

    /// `properties` là JSON Schema của từng tham số (`type`, `description`, `enum`…).
    record ToolSpec(String name, String label, String description, Map<String, Map<String, Object>> properties,
                    List<String> required) {
    }

    record ToolOutput(String content, boolean error) {

        public static ToolOutput ok(String content) {
            return new ToolOutput(content, false);
        }

        public static ToolOutput error(String message) {
            return new ToolOutput(message, true);
        }
    }

    /// `chunkIndex` là vị trí đoạn trong danh sách `chunks` đã gửi (bằng `chunks.size()` ⇒ tài liệu `extra`).
    record Citation(int chunkIndex, String citedText) {
    }

    /// `dataSources` = nhãn các công cụ đã trả dữ liệu thành công, theo thứ tự gọi, không trùng.
    record GeneratedAnswer(String text, boolean refused, List<Citation> citations, long inputTokens,
                           long outputTokens, List<String> dataSources) {

        public GeneratedAnswer {
            citations = citations == null ? List.of() : citations;
            dataSources = dataSources == null ? List.of() : dataSources;
        }

        public GeneratedAnswer(String text, boolean refused, List<Citation> citations, long inputTokens,
                               long outputTokens) {
            this(text, refused, citations, inputTokens, outputTokens, List.of());
        }
    }
}
