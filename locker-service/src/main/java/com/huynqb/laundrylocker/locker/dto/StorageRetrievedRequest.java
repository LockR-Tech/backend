package com.huynqb.laundrylocker.locker.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import java.util.List;

/// KTV xác nhận đã lấy đồ quá hạn ra khỏi ô: ghi chú tuỳ chọn và ảnh (bắt buộc ít nhất một ảnh).
public record StorageRetrievedRequest(
        @Size(max = 2000) String note,
        List<@Valid ReportAttachmentRequest> attachments) {
}
