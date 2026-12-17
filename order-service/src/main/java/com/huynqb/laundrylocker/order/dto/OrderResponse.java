package com.huynqb.laundrylocker.order.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record OrderResponse(
        Long id,
        String orderCode,
        Long userId,
        Long receiverId,
        Long lockerId,
        Long sendBoxId,
        Long receiveBoxId,
        Long storeId,
        Long staffId,
        String type,
        String serviceCategory,
        String status,
        String deliveryStage,
        String pinCode,
        String qrToken,
        BigDecimal actualWeight,
        String weightUnit,
        BigDecimal extraFee,
        BigDecimal discount,
        BigDecimal totalPrice,
        BigDecimal originalPrice,
        String promotionCode,
        String appliedPromotionCodes,
        String nextAction,
        String nextActionMessage,
        Boolean paymentRequired,
        String paymentStatus,
        Boolean overtime,
        LocalDateTime pickupDeadline,
        LocalDateTime returnedAt,
        LocalDateTime completedAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        List<OrderDetailResponse> orderDetails,
        // Có sẵn trên entity + được ghi từ OrderCreateRequest/DelegateRequest nhưng trước
        // đây không trả về cho khách hàng — AdminOrderResponse có, OrderResponse thì không.
        // Khách gửi hàng (SEND) không thấy lại tên/SĐT người nhận mình vừa nhập; khách thuê
        // tủ (RENTAL) không thấy lại số giờ đã đặt; ghi chú lúc tạo đơn cũng mất tăm.
        String receiverName,
        String receiverPhone,
        String receiverEmail,
        String customerNote,
        String deliveryAddress,
        Integer rentalDurationHours,
        // Mã đúng nhưng tạm chưa mở được ô (null = mở được) — xem OrderAccessPolicy.
        String accessBlockReason,
        BigDecimal pickupOvertimeFee,
        /// Đã trả bao nhiêu và còn phải trả bao nhiêu.
        ///
        /// Gia hạn thuê tủ và phí quá hạn cộng thêm vào `totalPrice` rồi đặt lại
        /// `paymentStatus = UNPAID`. Client phải thu `amountDue`, không phải
        /// `totalPrice`, nếu không khách trả lại cả phần đã thanh toán trước đó.
        BigDecimal paidAmount,
        BigDecimal amountDue,
        // Phần chi tiết cho màn "Đơn của tôi" — cùng nguồn với chi tiết đơn phía người nhận
        // (OrderDetailViews) để hai màn hiện giống nhau.
        /// Các mốc đã xảy ra, cũ → mới.
        List<OrderMilestone> milestones,
        /// Khai báo kiện (mô tả, cân nặng, kích thước, loại hàng, giá trị, dễ vỡ); null khi không khai.
        OrderParcelView parcel,
        LocalDateTime paidAt,
        LocalDateTime dropOpenedAt,
        /// Thời điểm người gửi dự kiến người nhận tới lấy (nếu khai).
        LocalDateTime intendedReceiveAt,
        /// Người được ủy quyền lấy hộ; receiverName/receiverPhone cũng đã đổi sang người này.
        String delegateName,
        String delegatePhone,
        String delegateNote,
        LocalDateTime delegatedAt,
        /// Tủ gửi / tủ nhận của đơn drone (lockerId của đơn drone là tủ nhận).
        Long sourceLockerId,
        Long destinationLockerId,
        Integer routeDistanceMeters,
        LocalDateTime parcelDroppedAt,
        LocalDateTime parcelReturnedAt,
        /// Đơn drone đang tạm dừng / đã giao không hoàn tất: mã + nhãn trong DroneFailureReasons.
        String deliveryBlockReason,
        String deliveryBlockReasonLabel,
        LocalDateTime deliveryBlockedAt,
        String failureReason,
        String failureReasonLabel,
        LocalDateTime failedAt,
        /// Điểm thưởng đã dùng cho đơn và số tiền được giảm nhờ điểm (sau mã giảm giá).
        Integer pointsUsed,
        BigDecimal pointsDiscount,
        /// Đơn giá mỗi giờ quá hạn đang áp cho đơn này: đơn thuê = giá thuê loại ô × tỉ lệ admin đặt;
        /// đơn khác = phí quá hạn mỗi giờ. `overtimeCapped` = có áp trần phí quá hạn (chỉ đơn không phải thuê).
        BigDecimal overtimeRatePerHour,
        boolean overtimeCapped,
        /// Ô của đơn (đang có hàng) bị báo sự cố, chờ KTV: phí quá giờ dừng từ mốc này, chưa thu tiền /
        /// chưa mở ô bằng mã. Null = không có sự cố đang mở.
        LocalDateTime boxIncidentOpenedAt,
        /// Đơn drone lấy hàng tận nhà, KTV chưa cầm kiện: mã người gửi đọc cho KTV. Null các trường hợp khác.
        String dronePickupCode,
        /// Đơn gửi hàng: lần gia hạn giữ hàng đang chờ thanh toán (giờ, tiền). Null khi không có.
        Integer pendingExtensionHours,
        BigDecimal pendingExtensionFee,
        /// Tổng số giờ gia hạn đã được cộng vào đơn và thời gian ban đầu (null nếu chưa gia hạn).
        Integer extendedHours,
        Integer initialDurationHours,
        /// Đơn EXPIRED (quá hạn, đồ chuyển vào kho): AWAITING_RETRIEVAL (chờ KTV mang về) → IN_TRANSIT (đang mang
        /// về) → IN_STORAGE (đã ở quầy, tới nhận được). Null ở trạng thái khác.
        String storageStage,
        /// Quầy nhận đồ lưu kho (chỉ đơn EXPIRED; null khi không tra được cửa hàng).
        StoragePlace storagePlace,
        /// Loại ô tính giá của đơn thuê / gửi hàng (`XL` = ô vali, `STANDARD`); null ở đơn cũ và đơn khác.
        /// App dùng để báo đúng giá gia hạn (F2-G18: đơn gửi vào ô vali tính giờ vượt theo giá ô vali).
        String rentalCellType) {

    /// Bản trả cho người xem `viewerId`. Đơn gửi hàng đã bỏ hàng vào ô (`STORING`): mã lấy hàng mới chỉ dành cho
    /// người nhận (gửi qua email / thông báo của họ), nên người gửi nhận bản không có PIN / QR — cả khi người nhận
    /// trùng tài khoản người gửi (đơn cũ trước khi cấm tự gửi cho mình). Người khác (admin, người nhận) nhận nguyên.
    public OrderResponse forViewer(Long viewerId) {
        boolean senderOfHandedOverParcel = "SEND".equalsIgnoreCase(type) && "STORING".equalsIgnoreCase(status)
                && viewerId != null && viewerId.equals(userId);
        return senderOfHandedOverParcel ? withoutPickupCode() : this;
    }

    /// Cùng đơn, bỏ mã mở ô (PIN, QR).
    public OrderResponse withoutPickupCode() {
        return new OrderResponse(
                id, orderCode, userId, receiverId, lockerId, sendBoxId, receiveBoxId, storeId, staffId, type,
                serviceCategory, status, deliveryStage, null, null, actualWeight, weightUnit, extraFee, discount,
                totalPrice, originalPrice, promotionCode, appliedPromotionCodes, nextAction, nextActionMessage,
                paymentRequired, paymentStatus, overtime, pickupDeadline, returnedAt, completedAt, createdAt,
                updatedAt, orderDetails, receiverName, receiverPhone, receiverEmail, customerNote, deliveryAddress,
                rentalDurationHours, accessBlockReason, pickupOvertimeFee, paidAmount, amountDue, milestones, parcel,
                paidAt, dropOpenedAt, intendedReceiveAt, delegateName, delegatePhone, delegateNote, delegatedAt,
                sourceLockerId, destinationLockerId, routeDistanceMeters, parcelDroppedAt, parcelReturnedAt,
                deliveryBlockReason, deliveryBlockReasonLabel, deliveryBlockedAt, failureReason, failureReasonLabel,
                failedAt, pointsUsed, pointsDiscount, overtimeRatePerHour, overtimeCapped, boxIncidentOpenedAt,
                dronePickupCode, pendingExtensionHours, pendingExtensionFee, extendedHours, initialDurationHours,
                storageStage, storagePlace, rentalCellType);
    }

    /// Trả thông tin tủ/ô nguồn cho kiosk (`iot-service`) khi KTV nhập PIN mở ô lấy kiện giao lại.
    public OrderResponse forSourceBoxKioskLookup(Long kioskLockerId, Long boxId) {
        return new OrderResponse(
                id, orderCode, userId, receiverId, kioskLockerId != null ? kioskLockerId : lockerId,
                boxId != null ? boxId : sendBoxId, null, storeId, staffId, type,
                serviceCategory, status, deliveryStage, pinCode, qrToken, actualWeight, weightUnit, extraFee, discount,
                totalPrice, originalPrice, promotionCode, appliedPromotionCodes, nextAction, nextActionMessage,
                paymentRequired, paymentStatus, overtime, pickupDeadline, returnedAt, completedAt, createdAt,
                updatedAt, orderDetails, receiverName, receiverPhone, receiverEmail, customerNote, deliveryAddress,
                rentalDurationHours, null, pickupOvertimeFee, paidAmount, amountDue, milestones, parcel,
                paidAt, dropOpenedAt, intendedReceiveAt, delegateName, delegatePhone, delegateNote, delegatedAt,
                sourceLockerId, destinationLockerId, routeDistanceMeters, parcelDroppedAt, parcelReturnedAt,
                deliveryBlockReason, deliveryBlockReasonLabel, deliveryBlockedAt, failureReason, failureReasonLabel,
                failedAt, pointsUsed, pointsDiscount, overtimeRatePerHour, overtimeCapped, boxIncidentOpenedAt,
                dronePickupCode, pendingExtensionHours, pendingExtensionFee, extendedHours, initialDurationHours,
                storageStage, storagePlace, rentalCellType);
    }

    /// Phản hồi chuẩn cho `iot-service` khi KTV nhập PIN trực tiếp tại tủ kiosk để cất/lấy kiện sự cố.
    public static OrderResponse forIncidentCustody(
            Long orderId, String incidentCode, Long lockerId, Long boxId, String pinCode) {
        return new OrderResponse(
                orderId, incidentCode, null, null, lockerId, boxId, null, null, null, "DRONE_RECOVERY",
                "DRONE_RECOVERY", "INCIDENT_CUSTODY", null, pinCode, null, null, null, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, null, null, null,
                Boolean.FALSE, "PAID", Boolean.FALSE, null, null, null, null, null, List.of(),
                null, null, null, null, null, null, null, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                List.of(), null, null, null, null, null, null, null, null,
                lockerId, null, null, null, null, null, null, null, null, null, null,
                0, BigDecimal.ZERO, BigDecimal.ZERO, false, null, null, null, null, null, null,
                null, null, null);
    }
}
