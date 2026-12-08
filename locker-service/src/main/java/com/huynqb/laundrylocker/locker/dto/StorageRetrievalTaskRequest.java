package com.huynqb.laundrylocker.locker.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/// order-service giao phiếu "mang đồ quá hạn về kho": đơn đã quá hạn lấy hàng quá lâu, đồ còn trong ô `boxId`
/// và phải được KTV phụ trách tủ lấy ra, mang về quầy của cửa hàng.
public record StorageRetrievalTaskRequest(
        @NotNull Long orderId,
        @Size(max = 60) String orderCode,
        @NotNull Long lockerId,
        @NotNull Long boxId,
        Integer boxNumber,
        @Size(max = 255) String storeName,
        @Size(max = 500) String storeAddress,
        @Size(max = 1000) String note,
        /// Mã OTP mở ô cấp cho KTV (mã mở ô của đơn); hết hạn cùng hạn phiếu.
        @Size(max = 12) String accessCode) {
}
