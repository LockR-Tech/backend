package com.huynqb.laundrylocker.notification.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.springframework.util.StringUtils;

/// Gửi tin cho người KHÔNG có tài khoản Lock.R (người nhận hàng, người được uỷ quyền
/// lấy hộ). Khác {@code NotificationRequest} ở chỗ đích đến là số điện thoại / email
/// chứ không phải `userId`, nên không tạo bản ghi thông báo trong app.
///
/// `phone` và `email` đều tuỳ chọn nhưng phải có ít nhất một; `smsMessage` ngắn gọn cho
/// SMS, `emailBody` dài hơn cho email. Nơi gọi luôn soạn tiếng Việt; `language = en` ⇒ dịch trước khi gửi
/// (ADR-0010), null/`vi` ⇒ gửi nguyên.
public record GuestNotificationRequest(
        String phone,
        @Email(message = "email không hợp lệ") String email,
        @NotBlank(message = "subject không được rỗng") String subject,
        String smsMessage,
        String emailBody,
        String emailHtml,
        String language) {

    @AssertTrue(message = "Cần có ít nhất số điện thoại hoặc email và nội dung tương ứng")
    public boolean hasValidRecipientAndContent() {
        boolean hasPhone = phone != null && !phone.isBlank();
        boolean hasEmail = email != null && !email.isBlank();
        if (!hasPhone && !hasEmail) {
            return false;
        }
        boolean hasSms = smsMessage != null && !smsMessage.isBlank();
        if (hasPhone && !hasSms) {
            return false;
        }
        boolean hasMailBody =
                (emailBody != null && !emailBody.isBlank()) || (emailHtml != null && !emailHtml.isBlank()) || hasSms;
        return !hasEmail || hasMailBody;
    }

    public GuestNotificationRequest(String phone, String email, String subject, String smsMessage, String emailBody) {
        this(phone, email, subject, smsMessage, emailBody, null, null);
    }

    /// Nội dung email; rơi về nội dung SMS khi nơi gọi không soạn riêng.
    public String emailBodyOrSms() {
        return emailBody == null || emailBody.isBlank() ? smsMessage : emailBody;
    }
}
