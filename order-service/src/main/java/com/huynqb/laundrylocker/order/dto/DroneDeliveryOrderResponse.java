package com.huynqb.laundrylocker.order.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record DroneDeliveryOrderResponse(
        Long orderId,
        String orderCode,
        Long userId,
        Long receiverUserId,
        Long destinationLockerId,
        Long reservedBoxId,
        String type,
        String status,
        String deliveryStage,
        String paymentStatus,
        Integer parcelWeightGrams,
        String description,
        BigDecimal totalPrice,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        String fulfillmentMode,
        Long missionId,
        String missionStatus,
        Long droneUnitId,
        String droneCode,
        Long sourceLockerId,
        Integer etaMinutes,
        Long assignedByUserId,
        Integer payloadWeightGrams,
        String sealCode,
        Long loadedByUserId,
        LocalDateTime loadedAt,
        LocalDateTime readyToLaunchAt,
        LocalDateTime launchingAt,
        LocalDateTime missionCreatedAt,
        LocalDateTime missionUpdatedAt,
        LocalDateTime paidAt,
        LocalDateTime pickupDeadline,
        LocalDateTime completedAt,
        DroneLockerPointResponse sourceLocker,
        DroneLockerPointResponse destinationLocker,
        List<DroneJourneyEventResponse> journeyEvents,
        /// Số ô in trên tủ đích — người dùng không đọc được id nội bộ của ô.
        Integer reservedBoxNumber,
        String customerName,
        String customerPhone,
        String receiverName,
        String receiverPhone,
        String assignedByName,
        String loadedByName,
        String loadingNote,
        Boolean parcelMatched,
        Boolean payloadSecured,
        Boolean compartmentLocked,
        Integer cancelReason,
        String cancelNote,
        /// Ô DRONE tại tủ gửi đang giữ cho kiện này; null sau khi đã nạp lên drone.
        Long sourceBoxId,
        Integer sourceBoxNumber,
        /// Lần thanh toán thành công gần nhất (payment-service); null khi chưa trả hoặc tra cứu lỗi.
        String paymentMethod,
        /// Mã tham chiếu Lock.R của giao dịch — nội dung chuyển khoản / mã đơn gửi sang cổng.
        String paymentReference,
        /// Mã giao dịch phía cổng thanh toán/ngân hàng; null với ví Lock.R và tiền mặt.
        String paymentTransactionId,
        /// Phí thu thêm vì kiện cân thực tế nặng hơn khai báo; null khi không lệch.
        BigDecimal weightSurcharge,
        /// Phần khách còn phải trả (tổng hiện tại trừ phần đã trả).
        BigDecimal amountDue,
        /// Đang có nguồn vị trí trực tiếp cho bản đồ: đơn DEMO đang bay (vị trí nội suy), hoặc
        /// drone thật còn gửi telemetry. false ⇒ mở bản đồ sẽ không có tín hiệu.
        Boolean liveTracking,
        /// Vị trí drone hiện tại, cùng số với luồng STOMP vị trí: telemetry thật khi drone còn tín hiệu GPS,
        /// điểm nội suy với đơn DEMO đang bay, toạ độ tủ nhận khi kiện đã vào ô; null khi chưa cất cánh / mất tín hiệu.
        Double currentLatitude,
        Double currentLongitude,
        /// Khai báo kiện hàng lúc đặt đơn; kích thước và giá trị khai báo có thể null.
        Integer parcelLengthCm,
        Integer parcelWidthCm,
        Integer parcelHeightCm,
        String parcelCategory,
        BigDecimal declaredValue,
        Boolean fragile,
        /// Khoảng cách đường chim bay tủ gửi → tủ nhận, mét; null khi tủ chưa có toạ độ.
        Integer routeDistanceMeters,
        /// Người gửi xác nhận đã bỏ kiện vào ô gửi; null ⇒ đội bay chưa tiếp nhận được.
        LocalDateTime parcelDroppedAt,
        /// Đơn đã đóng mà không giao được và kiện chưa được trả cho người gửi.
        Boolean parcelReturnPending,
        /// Kiện chờ trả đang ở đâu: SOURCE_BOX (ô gửi) | FLIGHT_TEAM (đội bay giữ); null khi không chờ trả.
        String parcelHeldAt,
        LocalDateTime parcelReturnedAt,
        String parcelReturnNote,
        Integer batteryPercentAtLaunch,
        LocalDateTime landedAt,
        LocalDateTime depositedAt,
        String depositedByName,
        /// Nhiệm vụ kết thúc không giao được (huỷ trước khi phóng / chuyến bay thất bại).
        LocalDateTime missionEndedAt,
        String failedStage,
        /// Lấy hàng tận nhà; null với đơn cũ (người gửi tự mang kiện ra tủ).
        DronePickupView pickup,
        DroneContactView sender,
        String receiverEmail,
        /// Đơn đang gặp sự cố nhưng chưa kết thúc; null khi không bị chặn.
        DroneIncidentLinkView block,
        /// Đơn đã kết thúc "giao không hoàn tất"; null với đơn khác.
        DroneIncidentLinkView failure,
        /// Giá gốc, mã giảm giá và điểm thưởng: totalPrice = max(originalPrice − discount − pointsDiscount, 0)
        /// (phụ thu cân lệch cộng thêm vào cả originalPrice lẫn totalPrice).
        BigDecimal originalPrice,
        BigDecimal discount,
        String promotionCode,
        Integer pointsUsed,
        BigDecimal pointsDiscount,
        /// F1-G15 — kiểm hàng ở trạm; null khi chưa có nhiệm vụ bay.
        DroneLoadingCheckView loadingCheck,
        /// F1-G19 — drone bay về trạm sau khi thả hàng; null khi chưa thả hàng hoặc với khách.
        DroneReturnView returnFlight,
        /// Mã mở ô ở tủ gửi dành riêng cho KTV drone khi kiện đang nằm trong ô chờ nạp (vd. giao lại từ sự cố).
        String sourceBoxPin) {

    /** Constructor tương thích cho response ngay sau khi tạo đơn/chưa có mission. */
    public DroneDeliveryOrderResponse(
            Long orderId, String orderCode, Long userId, Long receiverUserId,
            Long destinationLockerId, Long reservedBoxId, String type, String status,
            String deliveryStage, String paymentStatus, Integer parcelWeightGrams,
            String description, BigDecimal totalPrice, LocalDateTime createdAt,
            LocalDateTime updatedAt, String fulfillmentMode, Long missionId,
            String missionStatus, Long droneUnitId, String droneCode,
            Long sourceLockerId, Integer etaMinutes) {
        this(orderId, orderCode, userId, receiverUserId, destinationLockerId,
                reservedBoxId, type, status, deliveryStage, paymentStatus,
                parcelWeightGrams, description, totalPrice, createdAt, updatedAt,
                fulfillmentMode, missionId, missionStatus, droneUnitId, droneCode,
                sourceLockerId, etaMinutes, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, List.of(),
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, false, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null,
                null, null, null, null, null,
                null, null, null, null, null, null, null, null);
    }
}
