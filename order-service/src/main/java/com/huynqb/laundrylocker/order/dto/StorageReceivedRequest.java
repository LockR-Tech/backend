package com.huynqb.laundrylocker.order.dto;

import com.huynqb.laundrylocker.common.media.MediaUpload;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

/// Admin xác nhận đã lưu kho: ảnh (purpose STORAGE_HANDOVER) và ghi chú đều tuỳ chọn.
public record StorageReceivedRequest(@Valid MediaUpload photo, @Size(max = 500) String note) {
}
