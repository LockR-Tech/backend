package com.huynqb.laundrylocker.iot.dto;

import java.math.BigDecimal;

/// Phần của PaymentResponse (payment-service) kiosk cần để hiện VietQR trả phí quá hạn.
public record KioskPaymentView(
        Long id,
        Long orderId,
        String referenceId,
        BigDecimal amount,
        String qrCodeUrl,
        String paymentUrl,
        /// Nội dung chuyển khoản phải giữ nguyên để SePay khớp giao dịch với đơn.
        String content,
        String status) {
}
