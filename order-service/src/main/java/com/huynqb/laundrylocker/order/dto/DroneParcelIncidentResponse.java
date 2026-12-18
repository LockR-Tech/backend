package com.huynqb.laundrylocker.order.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

public record DroneParcelIncidentResponse(
        Long id,
        String incidentCode,
        Long orderId,
        String orderCode,
        Long missionId,
        Long droneUnitId,
        String droneCode,
        Long customerUserId,
        Long reportedByUserId,
        String reason,
        String status,
        String parcelStatus,
        String recoveryStatus,
        String inspectionStatus,
        String redeliveryStatus,
        String compensationStatus,
        String returnFlightStatus,
        Double dropLatitude,
        Double dropLongitude,
        Double gpsAccuracyM,
        String gpsSource,
        Instant telemetryObservedAt,
        boolean telemetryStale,
        String telemetryJson,
        String cameraStatus,
        String cameraSnapshotUrl,
        Long inspectionReportId,
        Long recoveryAssignedToUserId,
        Long recoveryLockerId,
        String recoveryOutcome,
        String parcelCondition,
        String recoveryNote,
        Double recoveredLatitude,
        Double recoveredLongitude,
        Double recoveredGpsAccuracyM,
        LocalDateTime returnedToHubAt,
        Long redeliveryOrderId,
        String compensationReference,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        List<DroneIncidentEvidenceResponse> evidence,
        List<DroneIncidentTimelineResponse> timeline,
        List<DroneIncidentProposalResponse> proposals,
        /// Mức bồi thường gợi ý theo chính sách của đơn (giá trị khai báo × tỉ lệ, chặn trần) —
        /// cùng công thức dùng khi lập đề xuất; null khi đơn tắt chính sách bồi thường sự cố.
        BigDecimal suggestedCompensation,
        /// Chính sách của đơn cho phép khách yêu cầu xem xét lại đề xuất (REQUEST_REVIEW). Chỉ có
        /// nghĩa khi đề xuất mới nhất đang AWAITING_CUSTOMER_ACCEPTANCE.
        boolean disputeAllowed,
        /// Trạng thái và chặng giao hiện tại của đơn — đơn bị báo rơi kiện có deliveryStage
        /// DROP_REPORTED và không còn nằm trong hàng chờ điều phối.
        String orderStatus,
        String deliveryStage,
        BigDecimal compensationRate,
        BigDecimal declaredValue,
        String recoveryTechnicianName,
        String recoveryTechnicianPhone,
        String recoveryTechnicianRole,
        BigDecimal compensationCap,
        Boolean freeRedeliveryAllowed,
        Boolean refundShippingFeeAllowed,
        Integer recoverySlaHours,
        Boolean approvalRequired,
        Boolean incidentPolicyEnabled,
        /// Trạm bay kiện đã tìm thấy được điều phối về (recoveryLockerId) lúc admin xác minh — KTV mang kiện tới đây
        /// rồi bàn giao; đơn giao lại bay từ trạm này. null khi chưa điều phối (chưa xác minh / không tìm thấy kiện).
        String recoveryStationName,
        String recoveryStationAddress,
        Double recoveryStationLatitude,
        Double recoveryStationLongitude,
        Integer recoveryStationDistanceM,
        Boolean recoveryStationDroneAvailable,
        LocalDateTime recoveryStationDispatchedAt,
        /// F1-G30 — PARCEL_DROP (báo rơi kiện) | DRONE_STALLED (hệ thống thấy drone dừng bất thường giữa chuyến).
        String incidentKind,
        /// STATIONARY (đứng yên một chỗ) | SIGNAL_LOST (mất tín hiệu, toạ độ là điểm cuối) — chỉ có ở DRONE_STALLED.
        String stallReason,
        LocalDateTime stalledSince,
        /// Hệ thống tự mở (người báo là hệ thống, reportedByUserId = 0).
        boolean autoDetected,
        /// Bán kính đã báo KTV đi thu hồi (5 km, không ai thì 10 km) và lúc báo; null khi phân công kiểu cũ.
        Integer recoveryOfferRadiusM,
        LocalDateTime recoveryOfferedAt,
        /// KTV được báo, gần nhất trước: OFFERED (đang chờ) | CLAIMED (người nhận) | WITHDRAWN (đã rút).
        List<DroneRecoveryOfferResponse> recoveryOffers,
        /// Hành trình toạ độ GPS đã lưu của KTV trong quá trình nhận việc, di chuyển và thu hồi.
        List<DroneRecoveryTrackPointResponse> recoveryTrackPoints,
        /// Ô tủ & mã PIN được cấp ở trạm bay gần nhất (hoặc kiosk bàn giao) để KTV bỏ hàng / KTV drone mở lấy nạp.
        Long recoveryBoxId,
        Integer recoveryBoxNumber,
        String recoveryBoxPin,
        LocalDateTime recoveryBoxDepositedAt,
        LocalDateTime recoveryStorageConfirmedAt,
        LocalDateTime recoveryStationHoldUntil,
        /// Đơn giao lại (redeliveryOrderId): mã, trạng thái, chặng giao — khách thấy "đơn của bạn đang được giao lại
        /// ORD-…" rồi "đã giao lại xong"; null khi chưa tạo đơn giao lại.
        String redeliveryOrderCode,
        String redeliveryOrderStatus,
        String redeliveryDeliveryStage,
        /// Lúc sự cố đóng (RESOLVED); null khi còn mở.
        LocalDateTime resolvedAt) {
}
