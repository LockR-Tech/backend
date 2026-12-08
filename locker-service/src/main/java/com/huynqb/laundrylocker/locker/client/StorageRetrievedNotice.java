package com.huynqb.laundrylocker.locker.client;

/// Báo order-service: KTV `technicianId` đã lấy đồ của đơn ra khỏi ô theo phiếu `reportId`, đang mang về quầy.
public record StorageRetrievedNotice(Long technicianId, Long reportId) {
}
