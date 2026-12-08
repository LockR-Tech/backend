package com.huynqb.laundrylocker.order.dto;

/// Giao phiếu "mang đồ quá hạn về kho" cho KTV phụ trách tủ (locker-service `/internal/reports/storage-retrieval`).
public record StorageRetrievalTaskCommand(
        Long orderId,
        String orderCode,
        Long lockerId,
        Long boxId,
        Integer boxNumber,
        String storeName,
        String storeAddress,
        String note) {
}
