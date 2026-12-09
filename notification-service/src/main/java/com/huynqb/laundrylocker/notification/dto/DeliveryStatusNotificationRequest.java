package com.huynqb.laundrylocker.notification.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Yêu cầu gửi noti trạng thái giao hàng (drone) cho người nhận.
 *
 * <p>Được gọi nội bộ (service-to-service) bởi luồng giao drone/order, KHÔNG expose
 * ra ngoài qua gateway. Backend gửi tới mọi thiết bị của {@code receiverUserId}.
 *
 * @param orderId        đơn hàng để mobile deep-link sang chi tiết đơn
 * @param receiverUserId user nhận thông báo (đích gửi noti)
 * @param status         một trong: dispatched/approaching/arrived/delivered/delayed/failed
 * @param eta            thời gian dự kiến (tuỳ chọn, chỉ dùng cho mốc delayed)
 * @param note           câu ghép sau nội dung mặc định (tuỳ chọn), vd hạn lấy hàng ở mốc ready_for_pickup
 * @param audience       {@code SENDER} khi người nhận thông báo là người gửi đơn cho người khác: họ không ra tủ
 *                       lấy hàng nên các mốc tới tủ nhận dùng câu trung tính; null = người nhận hàng
 */
public record DeliveryStatusNotificationRequest(
        @NotNull Long orderId,
        @NotNull Long receiverUserId,
        @NotBlank String status,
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

    public boolean forSender() {
        return SENDER.equalsIgnoreCase(audience == null ? "" : audience.trim());
    }
}
