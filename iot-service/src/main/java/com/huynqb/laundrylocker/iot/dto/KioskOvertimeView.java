package com.huynqb.laundrylocker.iot.dto;

import java.math.BigDecimal;

/// F2-G19 — phí quá hạn order-service vừa chốt cho đơn đang chờ lấy (`/internal/orders/{id}/kiosk-overtime`).
public record KioskOvertimeView(
        Long orderId,
        String orderCode,
        BigDecimal overtimeFee,
        BigDecimal amountDue,
        String paymentStatus,
        /// null ⇒ mã mở được ô ngay.
        String accessBlockReason) {
}
