package com.huynqb.laundrylocker.iot.client;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.common.dto.OrderSummary;
import com.huynqb.laundrylocker.iot.dto.KioskOvertimeView;
import com.huynqb.laundrylocker.iot.dto.OrderBleAccessView;
import com.huynqb.laundrylocker.iot.dto.OrderLookupResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

@FeignClient(name = "order-service")
public interface OrderClient {

    @GetMapping("/internal/orders/by-access")
    ApiResponse<OrderLookupResponse> getByAccess(@RequestParam("code") String code);

    /// Mở ô theo đơn qua Bluetooth (F3-G11): tài khoản `userId` có được mở ô của đơn lúc này không, để làm gì.
    @GetMapping("/internal/orders/{orderId}/ble-access")
    ApiResponse<OrderBleAccessView> bleAccess(@PathVariable Long orderId, @RequestParam("userId") Long userId);

    @GetMapping("/internal/orders/{orderId}")
    ApiResponse<OrderSummary> summary(@PathVariable Long orderId);

    // Các lệnh dưới gọi thẳng order-service (không qua gateway) thay mặt chủ đơn, sau
    // khi iot-service đã xác thực mã và thấy ô của đơn vừa được mở thật.

    @PutMapping("/api/orders/{orderId}/complete")
    ApiResponse<OrderLookupResponse> complete(
            @PathVariable Long orderId, @RequestHeader("X-User-Id") Long userId);

    @PutMapping("/api/orders/{orderId}/confirm")
    ApiResponse<OrderLookupResponse> confirm(
            @PathVariable Long orderId, @RequestHeader("X-User-Id") Long userId);

    @PostMapping("/api/orders/{orderId}/pickup-storage")
    ApiResponse<OrderLookupResponse> pickupStorage(
            @PathVariable Long orderId, @RequestHeader("X-User-Id") Long userId);

    @PostMapping("/internal/orders/{orderId}/drop-opened")
    ApiResponse<Void> dropOpened(@PathVariable Long orderId);

    /// Ô của đơn vừa mở để lấy hàng bằng mã / quyền đã xác thực ⇒ order-service chốt đơn thay người nhận.
    @PostMapping("/internal/orders/{orderId}/picked-up")
    ApiResponse<OrderLookupResponse> pickedUp(@PathVariable Long orderId);

    /// F2-G19 — chốt phí quá hạn của đơn đang chờ lấy để người cầm mã trả ngay tại kiosk.
    @PostMapping("/internal/orders/{orderId}/kiosk-overtime")
    ApiResponse<KioskOvertimeView> kioskOvertime(@PathVariable Long orderId);
}
