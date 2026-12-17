package com.huynqb.laundrylocker.order.dto.admin;

import com.huynqb.laundrylocker.order.dto.OrderDetailResponse;
import com.huynqb.laundrylocker.order.dto.OrderParcelView;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Đơn hàng cho trang admin: toàn bộ field của OrderResponse (cùng tên, cùng nghĩa)
 * + các cột entity OrderResponse bỏ sót + dữ liệu ghép từ user/locker/store/payment-service.
 *
 * <p>Object ghép (customer, locker, store, payment…) là null khi không có dữ liệu hoặc
 * service nguồn lỗi — danh sách vẫn trả về. Thời gian là LocalDateTime theo múi giờ JVM
 * (UTC trên container), web tự đổi sang Asia/Ho_Chi_Minh.
 */
public record AdminOrderResponse(
        // ---- giống OrderResponse ----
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
        // ---- cột entity OrderResponse chưa có ----
        Long receiverUserId,
        String receiverPhone,
        String receiverName,
        Long destinationLockerId,
        Long reservedBoxId,
        String fulfillmentMode,
        LocalDateTime paidAt,
        Integer parcelWeightGrams,
        BigDecimal reservationFee,
        BigDecimal storagePrice,
        BigDecimal shippingFee,
        LocalDateTime pinCodeIssuedAt,
        LocalDateTime receiveAt,
        LocalDateTime intendedReceiveAt,
        Integer rentalDurationHours,
        LocalDateTime lastReminderAt,
        String description,
        String customerNote,
        String staffNote,
        Integer cancelReason,
        String deliveryAddress,
        // ---- dữ liệu ghép ----
        Person customer,
        Receiver receiver,
        LockerRef locker,
        LockerRef destinationLocker,
        StoreRef store,
        Integer sendBoxNumber,
        Integer receiveBoxNumber,
        Integer reservedBoxNumber,
        Fees fees,
        PaymentInfo payment,
        DroneInfo drone,
        /// Chỉ có ở API chi tiết; null ở danh sách.
        List<TimelineEvent> timeline,
        /// Điểm thưởng đã dùng cho đơn và số tiền được giảm nhờ điểm (giống OrderResponse).
        Integer pointsUsed,
        BigDecimal pointsDiscount,
        /// Đơn EXPIRED (đồ đã dời vào kho vì quá hạn lấy): lúc vào kho và ai chuyển. null ở trạng thái khác.
        Storage storage,
        /// Biên bản trao đồ lưu kho tại quầy (POST /storage-handover). Chỉ có ở API chi tiết; null ở danh sách.
        Handover handover,
        /// Gia hạn đang chờ thanh toán (SEND / RENTAL). Null khi không có gia hạn chờ trả tiền.
        Integer pendingExtensionHours,
        BigDecimal pendingExtensionFee,
        /// Mốc mở ô bỏ hàng & xác nhận bỏ hàng, sự cố ô đang mở, loại ô thuê, mốc hoàn điểm.
        LocalDateTime dropOpenedAt,
        LocalDateTime parcelDroppedAt,
        LocalDateTime boxIncidentOpenedAt,
        Boolean boxIncidentBlocksAccess,
        String rentalCellType,
        LocalDateTime pointsRefundedAt,
        /// Tổng số giờ gia hạn đã áp dụng và thời gian ban đầu (chỉ tính ở `/detail`; null khi chưa gia hạn).
        Integer extendedHours,
        Integer initialDurationHours,
        /// Nhân viên phụ trách gắn với đơn (khi có `staffId`).
        Person staff,
        /// Tủ & ô nguồn của đơn (đặc biệt đơn drone bỏ tại tủ nguồn).
        Long sourceLockerId,
        LockerRef sourceLocker,
        Long sourceBoxId,
        Integer sourceBoxNumber,
        /// Khai báo kiện đọc trực tiếp từ đơn (độc lập với `GET /api/orders/{id}`).
        OrderParcelView parcel,
        /// Thông tin ủy quyền lấy hộ trực tiếp từ đơn.
        DelegateInfo delegate,
        /// Snapshot chính sách sự cố đóng băng lúc tạo đơn drone.
        IncidentPolicy incidentPolicy,
        /// Đánh giá & khiếu nại của đơn (chỉ nạp ở `/detail`; null ở danh sách).
        RatingSummary rating,
        List<ComplaintSummary> complaints,
        /// Người xác nhận & ghi chú trả kiện cho người gửi (đơn drone thất bại).
        Person parcelReturnedBy,
        String parcelReturnNote,
        /// Sự cố rơi kiện của đơn drone (null khi không có) — trang "Đồ lưu kho" dẫn sang trang sự cố (F1-G27).
        DropIncident dropIncident) {

    /// atHub: kiện đã niêm phong về hub và sự cố chưa đóng ⇒ đơn hiện ở "Đồ lưu kho".
    /// hubName: trạm/tủ KTV bàn giao kiện về (recoveryLockerId).
    public record DropIncident(
            Long id, String incidentCode, String status, String parcelStatus, String redeliveryStatus,
            String compensationStatus, boolean atHub, LocalDateTime returnedToHubAt, Long returnedToHubByUserId,
            String returnedToHubByName, Long hubLockerId, String hubName,
            Integer recoveryBoxNumber, String recoveryBoxPin, LocalDateTime recoveryStorageConfirmedAt) {

        public DropIncident(
                Long id, String incidentCode, String status, String parcelStatus, String redeliveryStatus,
                String compensationStatus, boolean atHub, LocalDateTime returnedToHubAt, Long returnedToHubByUserId,
                String returnedToHubByName, Long hubLockerId, String hubName) {
            this(id, incidentCode, status, parcelStatus, redeliveryStatus, compensationStatus, atHub,
                    returnedToHubAt, returnedToHubByUserId, returnedToHubByName, hubLockerId, hubName,
                    null, null, null);
        }
    }

    public record DelegateInfo(String name, String phone, String note, LocalDateTime delegatedAt) {
    }

    public record IncidentPolicy(
            String version,
            Boolean compensationEnabled,
            BigDecimal compensationRate,
            BigDecimal compensationCap,
            Boolean freeRedelivery,
            Boolean refundShippingFee,
            Integer recoverySlaHours,
            Boolean approvalRequired,
            Boolean disputeAllowed) {
    }

    public record RatingSummary(
            Long id,
            Integer rating,
            String comment,
            String adminReply,
            boolean resolved,
            LocalDateTime createdAt,
            LocalDateTime repliedAt) {
    }

    public record ComplaintSummary(
            Long id,
            String type,
            String description,
            String status,
            LocalDateTime createdAt) {
    }

    /// recipientType SENDER | RECEIVER | DELEGATE | OTHER; collectionMethod CASH | TRANSFER (null = không thu).
    public record Handover(
            LocalDateTime handedOverAt, Long handedOverByUserId, String handedOverByName,
            String recipientType, String recipientName, String recipientPhone,
            String photoUrl, BigDecimal collectedAmount, String collectionMethod, String note) {
    }

    /// storedAt: mốc chuyển sang EXPIRED gần nhất. movedByUserId/movedByName null ⇒ job quá hạn tự chuyển.
    /// stage: AWAITING_RETRIEVAL (KTV chưa lấy đồ ra khỏi ô) → IN_TRANSIT (đang mang về kho) → DELIVERED (KTV báo đã
    /// cho vào kho) → IN_STORAGE (admin xác nhận đã lưu kho, trao trả được); null = đơn của luồng cũ (đã ở kho).
    /// retrieval*: phiếu và ô KTV lấy đồ; delivered*: KTV cho vào kho; received*: admin xác nhận (ảnh, ghi chú).
    public record Storage(
            LocalDateTime storedAt, Long movedByUserId, String movedByName, String note,
            String stage, Long retrievalTicketId, Long retrievalBoxId,
            LocalDateTime retrievedAt, Long retrievedByUserId, String retrievedByName,
            LocalDateTime receivedAt, Long receivedByUserId, String receivedByName,
            LocalDateTime deliveredAt, Long deliveredByUserId, String deliveredByName,
            String receivedPhotoUrl, String receivedNote) {
    }

    public record Person(Long id, String fullName, String phoneNumber, String email, String status) {
    }

    /// name/phone/email: người nhận ghi trên đơn (SEND/ủy quyền). account*: tài khoản người nhận nếu có.
    public record Receiver(
            Long userId, String name, String phone, String email, String accountFullName,
            String accountPhoneNumber, String accountEmail) {
    }

    public record LockerRef(Long id, String code, String name, String address, Long storeId, String status) {
    }

    public record StoreRef(Long id, String name, String address, String contactPhone) {
    }

    /// overtimeFee = extraFee (phí quá hạn là khoản duy nhất cộng vào extraFee);
    /// basePrice = totalPrice − extraFee.
    public record Fees(
            BigDecimal originalPrice,
            BigDecimal reservationFee,
            BigDecimal storagePrice,
            BigDecimal shippingFee,
            BigDecimal extraFee,
            BigDecimal overtimeFee,
            BigDecimal discount,
            BigDecimal basePrice,
            BigDecimal totalPrice) {
    }

    /// Từ payment-service. paymentCount=0 ⇒ chưa có giao dịch; cả object null ⇒ không tra được.
    public record PaymentInfo(
            int paymentCount,
            Long latestPaymentId,
            String latestMethod,
            String latestStatus,
            BigDecimal latestAmount,
            LocalDateTime latestCreatedAt,
            BigDecimal paidAmount,
            String lastPaidMethod,
            LocalDateTime lastPaidAt,
            BigDecimal refundedAmount,
            BigDecimal outstandingAmount) {
    }

    public record DroneInfo(
            Long missionId,
            String missionStatus,
            String deliveryStage,
            Long droneUnitId,
            String droneCode,
            Long sourceLockerId,
            LockerRef sourceLocker,
            Long destinationLockerId,
            Long assignedByUserId,
            LocalDateTime readyToLaunchAt,
            LocalDateTime launchingAt,
            LocalDateTime createdAt,
            LocalDateTime updatedAt) {
    }

    public record TimelineEvent(
            String oldStatus, String newStatus, Long changedByUserId, String changedByName, String note,
            LocalDateTime createdAt,
            /// Vị trí kiện lúc ghi mốc (chỉ đơn drone) — cùng số khách và KTV thấy.
            Double latitude, Double longitude, String locationSource) {
    }
}
