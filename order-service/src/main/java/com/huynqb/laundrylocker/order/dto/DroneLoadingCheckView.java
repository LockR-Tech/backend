package com.huynqb.laundrylocker.order.dto;

import java.time.LocalDateTime;

/// Kiểm hàng ở trạm trước khi gắn lên drone (F1-G15): ảnh lúc nạp, lưu ý cho người vận hành, đối chiếu cân ở trạm với
/// cân tại nhà người gửi. `weightMismatchPending` ⇒ chưa được phóng tới khi admin duyệt.
public record DroneLoadingCheckView(
        Integer pickupWeighedGrams,
        Integer stationWeighedGrams,
        /// Cân ở trạm trừ cân tại nhà (gram), chỉ có khi lệch quá sai số.
        Integer weightMismatchGrams,
        boolean weightMismatchPending,
        LocalDateTime weightMismatchApprovedAt,
        String weightMismatchApprovedByName,
        String weightMismatchNote,
        String loadingPhotoUrl,
        LocalDateTime loadingPhotoCapturedAt,
        String operatorNote) {
}
