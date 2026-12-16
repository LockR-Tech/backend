package com.huynqb.laundrylocker.order.dto;

import java.math.BigDecimal;

/// F2-G19 — phí quá hạn của một đơn đang chờ lấy, sau khi chốt cho người trả tại kiosk (iot-service gọi
/// `/internal/orders/{id}/kiosk-overtime`). Không có PIN/QR hay thông tin người gửi / người nhận.
public record KioskOvertimeResponse(
        Long orderId,
        String orderCode,
        BigDecimal overtimeFee,
        /// Số còn phải trả của đơn (đã gồm phí quá hạn vừa chốt).
        BigDecimal amountDue,
        String paymentStatus,
        /// null ⇒ mã mở được ô ngay (vd phí vừa được trả ở nơi khác).
        String accessBlockReason) {
}
