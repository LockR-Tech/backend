package com.huynqb.laundrylocker.locker.dto;

import jakarta.validation.constraints.NotNull;

/// Admin giao phiếu "mang đồ quá hạn về kho" cho KTV khác (duyệt yêu cầu chuyển giao).
public record StorageRetrievalAssignRequest(@NotNull Long technicianId) {
}
