package com.huynqb.laundrylocker.order.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/// F1-G19 — body của "Drone đã về trạm": mức pin đo khi drone đáp (pin thấp ⇒ drone chuyển sạc) và ghi chú.
/// F1-G26: bỏ trống pin ⇒ máy chủ dùng pin Pi đọc từ Pixhawk; drone không gửi pin thì báo lỗi để KTV nhập tay.
public record ConfirmDroneReturnRequest(
        @Min(0) @Max(100) Integer batteryPercent,
        @Size(max = 500) String note) {
}
