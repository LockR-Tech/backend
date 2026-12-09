package com.huynqb.laundrylocker.order.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/// F1-G19 — body của "Drone đã về trạm": mức pin đo khi drone đáp (pin thấp ⇒ drone chuyển sạc) và ghi chú.
public record ConfirmDroneReturnRequest(
        @NotNull(message = "Nhập mức pin của drone") @Min(0) @Max(100) Integer batteryPercent,
        @Size(max = 500) String note) {
}
