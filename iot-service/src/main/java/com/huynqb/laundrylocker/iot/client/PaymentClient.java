package com.huynqb.laundrylocker.iot.client;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.iot.dto.KioskPaymentView;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

import java.util.Map;

/// F2-G19 — kiosk trả phí quá hạn: iot-service gọi thẳng payment-service (không qua gateway) thay mặt chủ đơn,
/// sau khi đã kiểm mã lấy hàng đúng của đơn ở đúng tủ. Số tiền do payment-service tính từ đơn, không lấy từ kiosk.
@FeignClient(name = "payment-service")
public interface PaymentClient {

    @PostMapping("/api/payments/checkout")
    ApiResponse<KioskPaymentView> checkout(
            @RequestBody Map<String, Object> body, @RequestHeader("X-User-Id") Long userId);

    @PostMapping("/api/payments/simulate")
    ApiResponse<KioskPaymentView> simulate(
            @RequestBody Map<String, Object> body, @RequestHeader("X-User-Id") Long userId);
}
