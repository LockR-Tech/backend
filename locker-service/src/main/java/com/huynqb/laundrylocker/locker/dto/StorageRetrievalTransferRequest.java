package com.huynqb.laundrylocker.locker.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/// KTV xin chuyển giao phiếu "mang đồ quá hạn về kho" (nghỉ, bận) — admin duyệt và giao KTV khác.
public record StorageRetrievalTransferRequest(@NotBlank @Size(max = 500) String reason) {
}
