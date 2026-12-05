package com.huynqb.laundrylocker.assistant.chat;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;
import java.util.List;

/// DTO của API hỏi đáp.
public final class ChatDtos {

    private ChatDtos() {
    }

    /// `conversationId` null ⇒ mở hội thoại mới. `role` = vai trò người hỏi đang dùng trong app/web
    /// (CUSTOMER, LOCKER_TECHNICIAN, DRONE_TECHNICIAN, ADMIN) — chỉ nhận khi tài khoản có vai trò đó;
    /// bỏ trống ⇒ khách hàng nếu tài khoản là khách, không thì vai trò đầu tiên tài khoản có (F4-G12).
    public record AskRequest(Long conversationId, @NotBlank @Size(max = 2000) String question,
                             @Size(max = 40) String role) {

        public AskRequest(Long conversationId, String question) {
            this(conversationId, question, null);
        }
    }

    /// Đoạn tài liệu làm căn cứ cho câu trả lời; `citedText` là câu được trích nguyên văn. Nguồn không thuộc
    /// kho tri thức — "Đơn hàng của bạn" và "Dữ liệu hệ thống" (dữ liệu tra bằng công cụ, F4-G12) — có
    /// `documentId = chunkId = 0`, `heading` là thời điểm lấy dữ liệu (kèm tên dữ liệu) và `citedText` rỗng.
    public record SourceView(long documentId, String documentTitle, long chunkId, String heading, String citedText) {
    }

    public record AskResponse(
            long conversationId, long messageId, String answer, boolean refused, List<SourceView> sources,
            LocalDateTime createdAt) {
    }

    public record ConversationView(
            long id, long userId, String title, int messageCount, LocalDateTime createdAt, LocalDateTime updatedAt,
            String lastAnswer, boolean lastAnswerRefused) {
    }

    public record MessageView(
            long id, String role, String content, boolean refused, List<SourceView> sources, Double topScore,
            LocalDateTime createdAt) {
    }

    public record ConversationDetail(ConversationView conversation, List<MessageView> messages) {
    }

    /// App dùng để ẩn/hiện lối vào trợ lý. `configured` = cả hai khoá; hai cờ sau để admin biết thiếu
    /// khoá nào (thiếu khoá nhúng thì tài liệu nằm PENDING).
    public record AssistantStatus(
            boolean enabled, boolean configured, boolean embeddingConfigured, boolean chatConfigured) {
    }
}
