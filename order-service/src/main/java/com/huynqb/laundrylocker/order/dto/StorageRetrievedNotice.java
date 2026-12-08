package com.huynqb.laundrylocker.order.dto;

/// locker-service báo: KTV `technicianId` đã lấy đồ ra khỏi ô theo phiếu `reportId`, đang mang về quầy.
public record StorageRetrievedNotice(Long technicianId, Long reportId) {
}
