package com.huynqb.laundrylocker.notification.service;

import com.huynqb.laundrylocker.common.dto.NotificationRequest;
import com.huynqb.laundrylocker.common.event.DomainEvent;
import com.huynqb.laundrylocker.notification.dto.DeliveryStatusNotificationRequest;
import com.huynqb.laundrylocker.notification.dto.NotificationResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.HashMap;
import java.util.Map;

/**
 * Gửi noti theo 6 mốc trạng thái của chuyến giao hàng (drone) tới người nhận.
 *
 * <p>Nhắm theo {@code receiverUserId} (tái dùng {@code fcm_tokens} theo user). Mỗi
 * message gửi kèm phần data {@code {orderId, status, eta, message}} để mobile chọn
 * icon/màu theo status và deep-link sang chi tiết đơn theo orderId; đồng thời giữ
 * {@code type=ORDER_STATUS_CHANGED} + {@code referenceId=orderId} để client tự
 * refresh trạng thái đơn qua cơ chế sẵn có. Noti cũng được lưu vào lịch sử.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeliveryNotificationService {

    private final NotificationService notificationService;

    /**
     * 6 mốc trạng thái + tiêu đề/nội dung tiếng Việt mặc định.
     */
    public enum DeliveryStatus {
        AWAITING_DISPATCH("awaiting_dispatch", "Đơn drone đang chờ tiếp nhận", "Đội bay đã nhận được yêu cầu của bạn"),
        ACCEPTED("accepted", "Đội bay đã tiếp nhận", "Điều phối viên đã gán drone cho đơn hàng"),
        LOADING_CONFIRMED("loading_confirmed", "Đã nạp hàng lên drone", "Kiện hàng đã được cân, niêm phong và khóa an toàn"),
        LAUNCHING("launching", "Drone đang khởi phóng", "Đội bay đang thực hiện quy trình khởi phóng"),
        DISPATCHED("dispatched", "Drone đang giao hàng", "Drone đang trên đường giao hàng của bạn"),
        DEPARTED("departed", "Drone đã rời trạm", "Drone đã cất cánh khỏi tủ nguồn"),
        EN_ROUTE("en_route", "Drone đang trên đường", "Drone đang bay tới tủ nhận"),
        APPROACHING("approaching", "Drone sắp đến", "Drone sắp đến nơi, vui lòng chuẩn bị ra nhận"),
        ARRIVED("arrived", "Drone đã đến nơi", "Drone đã đến nơi, vui lòng ra nhận hàng"),
        DELIVERED("delivered", "Giao hàng thành công", "Đã giao hàng thành công. Cảm ơn bạn!"),
        READY_FOR_PICKUP("ready_for_pickup", "Hàng sẵn sàng để nhận", "Kiện hàng đã được gửi an toàn vào tủ nhận"),
        CANCELED("canceled", "Nhiệm vụ drone đã hủy", "Nhiệm vụ đã được hủy trước khi cất cánh"),
        DELAYED("delayed", "Đơn hàng bị chậm", "Đơn của bạn đang bị chậm"),
        FAILED("failed", "Giao hàng không thành công", "Giao không thành công, drone đang quay về"),
        UNKNOWN("unknown", "Cập nhật đơn hàng", "Đơn hàng của bạn có cập nhật mới");

        private final String code;
        private final String title;
        private final String body;

        DeliveryStatus(String code, String title, String body) {
            this.code = code;
            this.title = title;
            this.body = body;
        }

        public String code() {
            return code;
        }

        public String title() {
            return title;
        }

        /**
         * Nội dung mặc định; mốc delayed chèn thêm eta nếu có.
         */
        public String body(String eta) {
            if (this == DELAYED && StringUtils.hasText(eta)) {
                return "Đơn của bạn đang bị chậm, dự kiến tới " + eta;
            }
            return body;
        }

        /**
         * Tiêu đề / nội dung cho người GỬI đơn tới người khác: ở các mốc tới tủ nhận, họ không phải người ra tủ
         * nên không nhận câu "vui lòng ra nhận". Mốc khác dùng chung câu với người nhận.
         */
        String senderTitle() {
            return switch (this) {
                case APPROACHING -> "Drone sắp tới tủ nhận";
                case ARRIVED -> "Drone đã tới tủ nhận";
                case READY_FOR_PICKUP -> "Kiện đã vào tủ nhận";
                default -> title;
            };
        }

        String senderBody(String eta) {
            return switch (this) {
                case APPROACHING -> "Drone sắp tới tủ nhận, người nhận sẽ được gửi mã khi kiện vào ô";
                case ARRIVED -> "Drone đã tới tủ nhận và đang thả kiện vào ô";
                case READY_FOR_PICKUP -> "Kiện hàng đã vào ô tủ nhận, mã lấy hàng đã gửi cho người nhận";
                default -> body(eta);
            };
        }

        static DeliveryStatus fromCode(String raw) {
            if (raw != null) {
                for (DeliveryStatus s : values()) {
                    if (s.code.equalsIgnoreCase(raw.trim())) {
                        return s;
                    }
                }
            }
            return UNKNOWN;
        }
    }

    /**
     * Gửi noti trạng thái giao hàng (gọi từ internal endpoint).
     */
    public NotificationResponse notifyDeliveryStatus(DeliveryStatusNotificationRequest request) {
        DeliveryStatus status = DeliveryStatus.fromCode(request.status());
        boolean sender = request.forSender();
        String title = sender ? status.senderTitle() : status.title();
        String base = sender ? status.senderBody(request.eta()) : status.body(request.eta());
        String body = StringUtils.hasText(request.note()) ? base + ". " + request.note().trim() : base;

        Map<String, String> data = new HashMap<>();
        data.put("orderId", String.valueOf(request.orderId()));
        data.put("status", status.code());
        data.put("message", body);
        if (sender) {
            // App dựa vào cờ này để không bật nhắc "ra nhận hàng" cho người gửi.
            data.put("audience", DeliveryStatusNotificationRequest.SENDER);
        }
        if (StringUtils.hasText(request.eta())) {
            data.put("eta", request.eta());
        }

        // type=ORDER_STATUS_CHANGED + referenceId=orderId để client tự refresh đơn;
        // referenceType=DELIVERY để phân biệt nguồn.
        NotificationRequest notification =
                new NotificationRequest(
                        request.receiverUserId(), title, body, "ORDER_STATUS_CHANGED", request.orderId(), "DELIVERY");

        log.info("Gửi noti giao hàng status={} order={} user={}", status.code(), request.orderId(), request.receiverUserId());
        return notificationService.create(notification, data);
    }

    /**
     * Xử lý khi nhận event {@code delivery.status.changed} từ RabbitMQ (luồng giao
     * drone tương lai sẽ bắn event này). Payload kỳ vọng: orderId, userId (người
     * nhận), status, eta.
     */
    public void notifyFromEvent(DomainEvent event) {
        Map<String, Object> payload = event.payload();
        Long orderId = asLong(payload.get("orderId"));
        Long userId = asLong(payload.get("userId"));
        if (orderId == null || userId == null) {
            log.debug("Bỏ qua delivery.status.changed thiếu orderId/userId");
            return;
        }
        String status = String.valueOf(payload.getOrDefault("status", "unknown"));
        String eta = payload.get("eta") == null ? null : String.valueOf(payload.get("eta"));
        notifyDeliveryStatus(new DeliveryStatusNotificationRequest(orderId, userId, status, eta));
    }

    private Long asLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && StringUtils.hasText(text)) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        return null;
    }
}
