package com.huynqb.laundrylocker.order.dto;

import com.huynqb.laundrylocker.common.media.MediaUpload;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/// KTV drone xác nhận đã nhận kiện tại nhà người gửi — bước cuối của checklist tại nhà (F1-G15): đã cân (ảnh kiện
/// trên cân ở `/pickup/weigh`), phụ phí cân lệch (nếu có) đã được người gửi trả, người giao kiện ký xác nhận.
public record DronePickupConfirmRequest(
        /// Mã lấy hàng người gửi đọc cho KTV.
        @NotBlank @Size(max = 6) String pickupCode,
        @AssertTrue(message = "Parcel must match the declaration") boolean parcelMatched,
        /// Ảnh kiện thêm (tuỳ chọn) — ảnh kiện trên cân đã chụp ở bước cân.
        @Valid MediaUpload pickupPhoto,
        @Size(max = 500) String note,
        /// Họ tên người giao kiện (người gửi hoặc người được nhờ).
        @NotBlank @Size(max = 120) String signerName,
        /// Ảnh chữ ký người giao kiện trên máy KTV.
        @NotNull @Valid MediaUpload signature,
        /// Mã điểm bất thường (DronePickupAnomalies); chọn OTHER thì bắt buộc ghi chú.
        List<@Size(max = 40) String> anomalies) {

    /// Tương thích client cũ (chưa có checklist): thiếu chữ ký ⇒ server từ chối.
    public DronePickupConfirmRequest(String pickupCode, boolean parcelMatched, MediaUpload pickupPhoto, String note) {
        this(pickupCode, parcelMatched, pickupPhoto, note, null, null, List.of());
    }
}
