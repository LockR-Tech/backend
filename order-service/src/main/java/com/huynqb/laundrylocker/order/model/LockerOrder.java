package com.huynqb.laundrylocker.order.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@EntityListeners({DroneWorkChangeListener.class, AdminDataChangeListener.class})
@Table(name = "orders")
@Getter
@Setter
public class LockerOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_code", nullable = false, unique = true)
    private String orderCode;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "receiver_id")
    private Long receiverId;

    @Column(name = "receiver_user_id")
    private Long receiverUserId;

    @Column(name = "receiver_phone")
    private String receiverPhone;

    @Column(name = "receiver_name")
    private String receiverName;

    /// Email người nhận, tuỳ chọn. Có giá trị thì mã mở tủ gửi được cho người nhận
    /// CHƯA có tài khoản Lock.R — trước đây chỉ người nhận đã có tài khoản mới nhận được.
    @Column(name = "receiver_email")
    private String receiverEmail;

    /// Người được chủ đơn ủy quyền lấy hộ (V23). Lúc ủy quyền receiverPhone/receiverName vẫn bị
    /// ghi đè như trước (kiosk, KTV đọc hai field đó); các cột này giữ riêng thông tin ủy quyền để
    /// người lấy hộ thấy đơn trong app.
    @Column(name = "delegate_phone")
    private String delegatePhone;

    @Column(name = "delegate_name")
    private String delegateName;

    @Column(name = "delegate_note", length = 500)
    private String delegateNote;

    @Column(name = "delegated_at")
    private LocalDateTime delegatedAt;

    @Column(name = "locker_id")
    private Long lockerId;

    @Column(name = "destination_locker_id")
    private Long destinationLockerId;

    /// Trạm người gửi mang kiện tới. Với DRONE_DELIVERY, drone được chọn phải
    /// đang đỗ tại đúng tủ nguồn này và bay tới destinationLockerId.
    @Column(name = "source_locker_id")
    private Long sourceLockerId;

    /// Ô DRONE tại tủ gửi mà người gửi bỏ kiện vào chờ nạp lên drone. Chỉ có ở
    /// DRONE_DELIVERY; được nhả khi đã nạp hàng lên drone hoặc khi đơn bị huỷ.
    @Column(name = "source_box_id")
    private Long sourceBoxId;

    @Column(name = "send_box_id")
    private Long sendBoxId;

    @Column(name = "reserved_box_id")
    private Long reservedBoxId;

    @Column(name = "receive_box_id")
    private Long receiveBoxId;

    @Column(name = "store_id")
    private Long storeId;

    @Column(name = "staff_id")
    private Long staffId;

    @Column(nullable = false, length = 30)
    private String type = "STORAGE";

    @Column(name = "service_category", length = 30)
    private String serviceCategory = "STORAGE";

    @Column(nullable = false, length = 30)
    private String status = "INITIALIZED";

    @Column(name = "payment_status", nullable = false, length = 20)
    private String paymentStatus = "UNPAID"; // UNPAID | PAID | REFUNDED

    @Column(name = "delivery_stage", length = 40)
    private String deliveryStage;

    @Column(name = "fulfillment_mode", length = 20)
    private String fulfillmentMode = "STANDARD";

    @Column(name = "paid_at")
    private LocalDateTime paidAt;

    @Column(name = "actual_weight", precision = 10, scale = 2)
    private BigDecimal actualWeight;

    @Column(name = "parcel_weight_grams")
    private Integer parcelWeightGrams;

    @Column(name = "weight_unit", length = 20)
    private String weightUnit = "kg";

    /// Loại ô của đơn thuê (STANDARD, XL…) đọc từ ô thật lúc tạo đơn — giá thuê, gia hạn và phí ở quá
    /// giờ tính theo cột này. Đơn cũ (null) tra lại từ locker-service.
    @Column(name = "rental_cell_type", length = 20)
    private String rentalCellType;

    @Column(name = "extra_fee", precision = 12, scale = 2)
    private BigDecimal extraFee = BigDecimal.ZERO;

    @Column(precision = 12, scale = 2)
    private BigDecimal discount = BigDecimal.ZERO;

    @Column(name = "reservation_fee", precision = 12, scale = 2)
    private BigDecimal reservationFee = BigDecimal.ZERO;

    @Column(name = "storage_price", precision = 12, scale = 2)
    private BigDecimal storagePrice = BigDecimal.ZERO;

    @Column(name = "shipping_fee", precision = 12, scale = 2)
    private BigDecimal shippingFee = BigDecimal.ZERO;

    @Column(name = "total_price", precision = 12, scale = 2)
    private BigDecimal totalPrice = BigDecimal.ZERO;

    @Column(name = "original_price", precision = 12, scale = 2)
    private BigDecimal originalPrice = BigDecimal.ZERO;

    /// Số tiền khách đã thực trả. Gia hạn thuê tủ và phí quá hạn cộng thêm vào
    /// `totalPrice` rồi đặt lại `paymentStatus = UNPAID`; không có cột này thì
    /// luồng thanh toán thu lại cả phần khách đã trả trước đó.
    @Column(name = "paid_amount", precision = 19, scale = 2, nullable = false)
    private BigDecimal paidAmount = BigDecimal.ZERO;

    /// Số điểm thưởng khách dùng cho đơn (loyalty-service đã trừ) và số tiền đơn được giảm nhờ điểm.
    @Column(name = "points_used", nullable = false)
    private Integer pointsUsed = 0;

    @Column(name = "points_discount", precision = 12, scale = 2, nullable = false)
    private BigDecimal pointsDiscount = BigDecimal.ZERO;

    /// Đã hoàn điểm cho đơn huỷ/hoàn tiền; null khi đơn dùng điểm mà chưa hoàn được (job thử lại).
    @Column(name = "points_refunded_at")
    private LocalDateTime pointsRefundedAt;

    @Column(name = "promotion_code")
    private String promotionCode;

    @Column(name = "applied_promotion_codes")
    private String appliedPromotionCodes;

    @Column(name = "pin_code")
    private String pinCode;

    @Column(name = "pin_code_issued_at")
    private LocalDateTime pinCodeIssuedAt;

    @Column(name = "receive_at")
    private LocalDateTime receiveAt;

    @Column(name = "intended_receive_at")
    private LocalDateTime intendedReceiveAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "returned_at")
    private LocalDateTime returnedAt;

    @Column(name = "pickup_deadline")
    private LocalDateTime pickupDeadline;

    /// Ô của đơn (đang có hàng) bị báo sự cố và chưa được KTV xử lý: phí quá giờ dừng ở mốc này,
    /// không thu tiền / không mở ô bằng mã tới khi xử lý xong. Null = không có sự cố đang mở.
    @Column(name = "box_incident_opened_at")
    private LocalDateTime boxIncidentOpenedAt;

    /// Sự cố ô đã được xác nhận (KTV khoá ô, ô báo hỏng phần cứng): không mở ô bằng mã tới khi xử lý xong.
    /// False khi khách mới báo, ô chờ KTV kiểm tra — phí quá giờ đã dừng nhưng chủ đồ vẫn tự mở ô được.
    @Column(name = "box_incident_blocks_access", nullable = false)
    private boolean boxIncidentBlocksAccess;

    /// Lần đầu ô được mở để BỎ hàng (đơn còn INITIALIZED). Xác nhận bỏ hàng SEND
    /// dựa vào mốc này để không cho xác nhận khi chưa từng mở ô.
    @Column(name = "drop_opened_at")
    private LocalDateTime dropOpenedAt;

    @Column(name = "rental_duration_hours")
    private Integer rentalDurationHours;

    /// Gia hạn giữ hàng của đơn gửi hàng đang chờ thanh toán (V40): chỉ cộng vào hạn lấy khi trả xong.
    @Column(name = "pending_extension_hours")
    private Integer pendingExtensionHours;

    @Column(name = "pending_extension_fee")
    private BigDecimal pendingExtensionFee;

    @Column(name = "last_reminder_at")
    private LocalDateTime lastReminderAt;

    @Column(length = 2000)
    private String description;

    @Column(name = "customer_note", length = 1000)
    private String customerNote;

    @Column(name = "staff_note", length = 1000)
    private String staffNote;

    @Column(name = "cancel_reason")
    private Integer cancelReason;

    @Column(name = "delivery_address")
    private String deliveryAddress;

    /// Khai báo kiện của đơn drone (V20). Kích thước và giá trị khai báo là tuỳ chọn.
    @Column(name = "parcel_length_cm")
    private Integer parcelLengthCm;

    @Column(name = "parcel_width_cm")
    private Integer parcelWidthCm;

    @Column(name = "parcel_height_cm")
    private Integer parcelHeightCm;

    @Column(name = "parcel_category", length = 30)
    private String parcelCategory;

    @Column(name = "parcel_declared_value", precision = 12, scale = 2)
    private BigDecimal parcelDeclaredValue;

    @Column(name = "parcel_fragile")
    private Boolean parcelFragile;

    /// Lúc người gửi cam kết kiện không chứa hàng cấm bay.
    @Column(name = "prohibited_items_declared_at")
    private LocalDateTime prohibitedItemsDeclaredAt;

    /// Khoảng cách đường chim bay tủ gửi → tủ nhận lúc đặt đơn drone.
    @Column(name = "route_distance_meters")
    private Integer routeDistanceMeters;

    /// Người gửi xác nhận đã bỏ kiện vào ô DRONE ở tủ gửi; đội bay chỉ tiếp nhận đơn đã có mốc này.
    @Column(name = "parcel_dropped_at")
    private LocalDateTime parcelDroppedAt;

    /// Đơn drone không giao được: lúc đội bay/admin xác nhận đã trả kiện cho người gửi.
    @Column(name = "parcel_returned_at")
    private LocalDateTime parcelReturnedAt;

    @Column(name = "parcel_returned_by_user_id")
    private Long parcelReturnedByUserId;

    @Column(name = "parcel_return_note", length = 500)
    private String parcelReturnNote;

    /// Lần thanh toán gần nhất đã cộng vào `paidAmount` của đơn drone — sự kiện lặp lại
    /// của cùng một lần thanh toán không được cộng hai lần.
    @Column(name = "last_payment_id")
    private Long lastPaymentId;

    // Immutable incident-policy snapshot captured when a drone order is created.
    // Later admin setting changes therefore do not retroactively alter this order.
    @Column(name = "incident_policy_version", length = 64)
    private String incidentPolicyVersion;

    @Column(name = "incident_compensation_enabled")
    private Boolean incidentCompensationEnabled;

    @Column(name = "incident_compensation_rate", precision = 5, scale = 2)
    private BigDecimal incidentCompensationRate;

    @Column(name = "incident_compensation_cap", precision = 12, scale = 2)
    private BigDecimal incidentCompensationCap;

    @Column(name = "incident_free_redelivery")
    private Boolean incidentFreeRedelivery;

    @Column(name = "incident_refund_shipping_fee")
    private Boolean incidentRefundShippingFee;

    @Column(name = "incident_recovery_sla_hours")
    private Integer incidentRecoverySlaHours;

    @Column(name = "incident_approval_required")
    private Boolean incidentApprovalRequired;

    @Column(name = "incident_dispute_allowed")
    private Boolean incidentDisputeAllowed;

    /// Liên hệ người gửi của đơn drone (V23) — bắt buộc với đơn lấy hàng tận nhà; thư báo
    /// "đơn đã được phóng" và "giao không hoàn tất" gửi tới `senderEmail`.
    @Column(name = "sender_name", length = 120)
    private String senderName;

    @Column(name = "sender_phone", length = 20)
    private String senderPhone;

    @Column(name = "sender_email")
    private String senderEmail;

    /// Điểm KTV drone tới lấy kiện: vị trí hiện tại của người gửi hoặc điểm họ ghim trên bản đồ.
    @Column(name = "pickup_address", length = 500)
    private String pickupAddress;

    @Column(name = "pickup_latitude")
    private Double pickupLatitude;

    @Column(name = "pickup_longitude")
    private Double pickupLongitude;

    @Column(name = "pickup_note", length = 500)
    private String pickupNote;

    /// Khoảng cách đường chim bay điểm lấy hàng → tủ gửi hệ thống chọn.
    @Column(name = "pickup_distance_meters")
    private Integer pickupDistanceMeters;

    /// Đơn đã thanh toán nhưng đang không phục vụ được (mã trong `DroneFailureReasons`); null
    /// khi không bị chặn. Xem `DroneDeliveryBlockService`.
    @Column(name = "delivery_block_reason", length = 40)
    private String deliveryBlockReason;

    @Column(name = "delivery_blocked_at")
    private LocalDateTime deliveryBlockedAt;

    /// Phiếu sự cố của locker-service gây chặn, nếu xác định được.
    @Column(name = "delivery_block_ticket_id")
    private Long deliveryBlockTicketId;

    @Column(name = "delivery_block_note", length = 500)
    private String deliveryBlockNote;

    /// Lý do đơn kết thúc "giao không hoàn tất" (`deliveryStage = FAILED`) và phiếu sự cố liên quan.
    @Column(name = "failure_reason", length = 40)
    private String failureReason;

    @Column(name = "failure_ticket_id")
    private Long failureTicketId;

    @Column(name = "failed_at")
    private LocalDateTime failedAt;

    /// Giai đoạn lưu kho của đơn EXPIRED (V44): AWAITING_RETRIEVAL (đồ còn trong ô, đã giao KTV mang về) →
    /// IN_TRANSIT (KTV đã lấy ra, ô đã nhả) → IN_STORAGE (quầy đã nhận). null ở các trạng thái khác.
    @Column(name = "storage_stage", length = 30)
    private String storageStage;

    /// Phiếu "mang đồ quá hạn về kho" bên locker-service; null ⇒ chưa giao được (job thử lại).
    @Column(name = "storage_retrieval_ticket_id")
    private Long storageRetrievalTicketId;

    /// Ô đang giữ đồ lúc chuyển sang lưu kho (giữ lại sau khi đơn bỏ tham chiếu ô, để tra cứu).
    @Column(name = "storage_retrieval_box_id")
    private Long storageRetrievalBoxId;

    @Column(name = "storage_retrieved_at")
    private LocalDateTime storageRetrievedAt;

    @Column(name = "storage_retrieved_by")
    private Long storageRetrievedBy;

    @Column(name = "storage_received_at")
    private LocalDateTime storageReceivedAt;

    @Column(name = "storage_received_by")
    private Long storageReceivedBy;

    /// Hạn mã OTP mở ô của KTV (giai đoạn AWAITING_RETRIEVAL, mã nằm ở `pinCode`).
    @Column(name = "storage_code_expires_at")
    private LocalDateTime storageCodeExpiresAt;

    /// KTV báo đã cho đồ vào kho (giai đoạn DELIVERED, chờ admin xác nhận).
    @Column(name = "storage_delivered_at")
    private LocalDateTime storageDeliveredAt;

    @Column(name = "storage_delivered_by")
    private Long storageDeliveredBy;

    /// Ảnh (tuỳ chọn) và ghi chú admin chụp khi xác nhận đã lưu kho.
    @Column(name = "storage_received_photo_url", length = 1000)
    private String storageReceivedPhotoUrl;

    @Column(name = "storage_received_note", length = 500)
    private String storageReceivedNote;

    @Column(name = "idempotency_key", length = 120)
    private String idempotencyKey;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}
