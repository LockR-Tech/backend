package com.huynqb.laundrylocker.order.dto;

import com.huynqb.laundrylocker.common.media.MediaUpload;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/// KTV cân kiện tại nhà người gửi (F1-G15): số cân + ảnh kiện trên cân (thấy số). Nặng hơn khai báo quá sai số ⇒
/// phụ phí, người gửi trả bằng QR trên app trước khi KTV được nhận kiện. Người gửi bớt hàng thì cân lại.
public record DronePickupWeighRequest(
        @Min(1) @Max(100_000) int weightGrams,
        @NotNull @Valid MediaUpload scalePhoto) {
}
