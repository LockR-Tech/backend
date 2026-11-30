package com.huynqb.laundrylocker.order.dto;

import com.huynqb.laundrylocker.common.media.MediaUpload;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ConfirmDroneLoadingRequest(
        @Min(1) @Max(100_000) int payloadWeightGrams,
        /// Bỏ trống thì hệ thống tự sinh mã niêm phong.
        @Size(max = 80) String sealCode,
        @AssertTrue(message = "Parcel identity must be verified") boolean parcelMatched,
        @AssertTrue(message = "Payload must be secured") boolean payloadSecured,
        @AssertTrue(message = "Cargo compartment must be locked") boolean compartmentLocked,
        @Size(max = 500) String note,
        /// F1-G15 — ảnh lúc gắn kiện lên drone ở trạm (bắt buộc qua API).
        @NotNull @Valid MediaUpload loadingPhoto,
        /// Lưu ý về hàng cho người vận hành kiểm tra trước khi phóng.
        @Size(max = 500) String operatorNote) {

    /// Dùng trong test dịch vụ (không qua kiểm tra API).
    public ConfirmDroneLoadingRequest(
            int payloadWeightGrams, String sealCode, boolean parcelMatched, boolean payloadSecured,
            boolean compartmentLocked, String note) {
        this(payloadWeightGrams, sealCode, parcelMatched, payloadSecured, compartmentLocked, note, null, null);
    }
}
