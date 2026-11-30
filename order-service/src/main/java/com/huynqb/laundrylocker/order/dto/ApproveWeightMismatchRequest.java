package com.huynqb.laundrylocker.order.dto;

import jakarta.validation.constraints.Size;

/// Admin cho phóng dù cân ở trạm lệch so với lúc lấy tại nhà (F1-G15), kèm ghi chú lý do.
public record ApproveWeightMismatchRequest(@Size(max = 500) String note) {
}
