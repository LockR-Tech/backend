package com.huynqb.laundrylocker.iot.controller;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.iot.dto.OverdueFeeRequest;
import com.huynqb.laundrylocker.iot.service.KioskOverdueFeeService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/// F2-G19 — kiosk trả phí quá hạn bằng mã lấy hàng (không JWT; gateway mở công khai đúng 3 đường này).
@RestController
@RequiredArgsConstructor
public class KioskOverdueFeeController {

    private final KioskOverdueFeeService service;

    @PostMapping("/api/iot/overdue-fee/checkout")
    public ApiResponse<Map<String, Object>> checkout(
            @Valid @RequestBody OverdueFeeRequest request,
            @RequestHeader(value = IotController.CALLER_IP_HEADER, required = false) String callerIp) {
        return ApiResponse.ok("IOT_OVERDUE_FEE_CHECKOUT", "Overdue fee checkout processed",
                service.checkout(request, callerIp));
    }

    @PostMapping("/api/iot/overdue-fee/status")
    public ApiResponse<Map<String, Object>> status(
            @Valid @RequestBody OverdueFeeRequest request,
            @RequestHeader(value = IotController.CALLER_IP_HEADER, required = false) String callerIp) {
        return ApiResponse.ok("IOT_OVERDUE_FEE_STATUS", "Overdue fee status", service.status(request, callerIp));
    }

    @PostMapping("/api/iot/overdue-fee/simulate")
    public ApiResponse<Map<String, Object>> simulate(
            @Valid @RequestBody OverdueFeeRequest request,
            @RequestHeader(value = IotController.CALLER_IP_HEADER, required = false) String callerIp) {
        return ApiResponse.ok("IOT_OVERDUE_FEE_SIMULATE", "Overdue fee simulation processed",
                service.simulate(request, callerIp));
    }
}
