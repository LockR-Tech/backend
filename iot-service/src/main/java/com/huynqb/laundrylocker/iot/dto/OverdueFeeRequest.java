package com.huynqb.laundrylocker.iot.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/// F2-G19 — kiosk trả phí quá hạn bằng chính mã lấy hàng (PIN / QR / mã ủy quyền), không đăng nhập.
public record OverdueFeeRequest(@NotNull Long lockerId, @NotBlank String code) {

    public UnlockWithCodeRequest asCodeRequest() {
        return new UnlockWithCodeRequest(lockerId, code);
    }
}
