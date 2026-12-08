package com.huynqb.laundrylocker.locker.dto;

import java.time.LocalDateTime;
import java.util.List;

public record LockerReportResponse(
        Long id,
        Long lockerId,
        Long boxId,
        Long userId,
        String title,
        String description,
        String status,
        Long assignedToUserId,
        LocalDateTime assignedAt,
        Long resolvedByUserId,
        LocalDateTime resolvedAt,
        LocalDateTime createdAt,
        String lockerCode,
        String lockerName,
        String lockerAddress,
        Double lockerLatitude,
        Double lockerLongitude,
        Integer boxNumber,
        String cellType,
        Integer slaHours,
        LocalDateTime slaDueAt,
        Boolean overdue,
        Integer slaExtendedHours,
        String slaExtensionReason,
        String reporterName,
        String reporterPhone,
        List<ReportAttachmentResponse> attachments,
        // BOX / DRONE / LANDING_PAD / LOCKER
        String category,
        Boolean blocksLocker,
        // KTV được báo khi phiếu còn OPEN; null = đã báo mọi KTV tủ
        Long routedToUserId,
        // Lịch kiểm tra định kỳ sinh ra phiếu (lần kiểm tra KHÔNG ĐẠT)
        Long scheduleId,
        // Đơn hàng gắn với sự cố (nếu có)
        Long orderId,
        String orderCode,
        // Drone gắn với phiếu (null với sự cố Kiosk/ô tủ)
        Long droneUnitId,
        String droneCode,
        Long externalIncidentId,
        String incidentCode,
        String ticketType,
        // Họ tên KTV đang được giao phiếu (null khi chưa giao / không tra được)
        String assignedToTechnicianName,
        // Số lần KTV đã tự gia hạn SLA và số lần tối đa admin cho phép
        Integer slaExtensionsUsed,
        Integer slaExtensionsMax,
        // Phiếu STORAGE_RETRIEVAL: mã OTP mở ô (null khi đã lấy đồ ra) và hạn mã, mốc đã lấy đồ ra
        String retrievalCode,
        LocalDateTime retrievalCodeExpiresAt,
        LocalDateTime retrievedAt,
        // KTV xin chuyển giao, chờ admin duyệt (null = không có yêu cầu)
        LocalDateTime transferRequestedAt,
        Long transferRequestedByUserId,
        String transferReason) {
}
