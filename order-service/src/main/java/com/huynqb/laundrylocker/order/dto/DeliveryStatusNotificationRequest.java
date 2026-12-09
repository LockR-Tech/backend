package com.huynqb.laundrylocker.order.dto;

/// `note`: câu ghép sau nội dung mặc định của mốc, vd hạn lấy hàng ở mốc ready_for_pickup.
/// `audience`: {@link #SENDER} khi người nhận thông báo là người gửi đơn cho người khác — họ không ra tủ lấy
/// hàng nên không nhận câu "vui lòng ra nhận"; null = người nhận hàng (mặc định).
public record DeliveryStatusNotificationRequest(
        Long orderId,
        Long receiverUserId,
        String status,
        String eta,
        String note,
        String audience) {

    public static final String SENDER = "SENDER";

    public DeliveryStatusNotificationRequest(Long orderId, Long receiverUserId, String status, String eta) {
        this(orderId, receiverUserId, status, eta, null, null);
    }

    public DeliveryStatusNotificationRequest(
            Long orderId, Long receiverUserId, String status, String eta, String note) {
        this(orderId, receiverUserId, status, eta, note, null);
    }
}
