package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.order.model.LockerOrder;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/// Bước tiếp theo của đơn (nextAction/nextActionMessage/paymentRequired) — tách khỏi
/// OrderService để OrderResponse của mobile và AdminOrderResponse dùng chung một quy tắc.
public final class OrderNextActions {

    private OrderNextActions() {
    }

    public static String nextAction(LockerOrder order) {
        if ("DRONE_DELIVERY".equalsIgnoreCase(order.getType())) {
            String deliveryStage = order.getDeliveryStage() == null ? "" : order.getDeliveryStage().toUpperCase();
            if ("READY_FOR_PICKUP".equals(deliveryStage)) {
                return "PAID".equalsIgnoreCase(order.getPaymentStatus()) ? "PICKUP" : "PAY_BEFORE_PICKUP";
            }
            // Đã báo rơi kiện: đơn vẫn AWAITING_DISPATCH nhưng chuyến bay đã dừng — không được hiện như
            // đang chờ đội bay; khách theo dõi ở mục sự cố (/api/orders/drone-incidents).
            if ("DROP_REPORTED".equals(deliveryStage) && "AWAITING_DISPATCH".equals(order.getStatus())) {
                return "INCIDENT_IN_PROGRESS";
            }
            return switch (order.getStatus()) {
                // Đội bay chỉ tiếp nhận / chỉ phóng khi đơn đã trả đủ (kể cả phụ thu cân lệch).
                case "AWAITING_DISPATCH" -> {
                    if (!"PAID".equalsIgnoreCase(order.getPaymentStatus())) {
                        yield "PAY_FOR_DRONE";
                    }
                    if (order.getPickupLatitude() != null) {
                        // Lấy hàng tận nhà: chờ KTV drone tới lấy, sau đó chờ drone bay.
                        yield "AWAITING_DISPATCH".equals(deliveryStage) || "PICKUP_ASSIGNED".equals(deliveryStage)
                                ? "WAIT_FOR_PICKUP"
                                : "WAIT_FOR_DRONE";
                    }
                    // Đơn cũ: đội bay chỉ tiếp nhận khi người gửi đã xác nhận bỏ kiện vào ô gửi.
                    yield "AWAITING_DISPATCH".equals(deliveryStage) && order.getParcelDroppedAt() == null
                            ? "DROP_PARCEL_FOR_DRONE"
                            : "WAIT_FOR_DRONE";
                }
                case "COMPLETED" -> "DONE";
                case "CANCELED" -> "CANCELED";
                case "EXPIRED" -> storageAction(order);
                default -> "UNKNOWN";
            };
        }
        if (OrderAccessPolicy.boxIncidentBlocksAccess(order)) {
            return "WAIT_FOR_BOX_INCIDENT";
        }
        return switch (order.getStatus()) {
            case "INITIALIZED" -> isPaidOrFree(order) ? "DROP_ITEMS" : "PAY_AND_DROP";
            case "STORING" -> "PICKUP";
            case "COMPLETED" -> "DONE";
            case "CANCELED" -> "CANCELED";
            case "EXPIRED" -> storageAction(order);
            default -> "UNKNOWN";
        };
    }

    public static String nextActionMessage(LockerOrder order) {
        return switch (nextAction(order)) {
            case "PAY_AND_DROP" -> "Pay and place storage items in locker.";
            case "DROP_ITEMS" -> "Place storage items in locker.";
            case "WAIT_FOR_DRONE" -> "Maintenance will accept and launch the drone delivery.";
            case "WAIT_FOR_PICKUP" -> "A drone technician will come to the pickup address to collect the parcel.";
            case "DROP_PARCEL_FOR_DRONE" ->
                    "Place the parcel in the drone cell at the source locker and confirm the drop-off.";
            case "PAY_FOR_DRONE" -> "Pay for the drone delivery so the flight team can dispatch it.";
            case "PAY_BEFORE_PICKUP" -> "Pay for the drone delivery before opening the locker.";
            case "INCIDENT_IN_PROGRESS" -> "A delivery incident is being handled; follow the incident for updates.";
            case "WAIT_FOR_BOX_INCIDENT" ->
                    "The box is being handled by a technician; overtime fees are paused until it is fixed.";
            case "PICKUP" -> "Pick up items from locker.";
            case "WAIT_FOR_COUNTER" ->
                    "Pickup expired; staff are bringing the items to the store counter. Wait for the ready notice.";
            case "PICKUP_AT_COUNTER" -> "Items are at the store counter; pay what is owed and collect them there.";
            default -> order.getStatus();
        };
    }

    /// Đơn "quá hạn": còn mở (chưa hoàn tất/huỷ) mà đã qua hạn lấy hàng / hết giờ thuê, hoặc đã kết thúc
    /// và thực sự bị thu phí quá hạn (`extraFee` > 0). Đơn đã lấy hàng đúng hạn thì không bao giờ quá hạn,
    /// dù bây giờ đã qua mốc hạn.
    public static boolean overdue(LockerOrder order, LocalDateTime now) {
        String status = order.getStatus();
        if ("COMPLETED".equals(status) || "CANCELED".equals(status)) {
            return order.getExtraFee() != null && order.getExtraFee().compareTo(BigDecimal.ZERO) > 0;
        }
        return order.getPickupDeadline() != null && now.isAfter(order.getPickupDeadline());
    }

    public static boolean paymentRequired(LockerOrder order) {
        if ("DRONE_DELIVERY".equalsIgnoreCase(order.getType())) {
            boolean active = "AWAITING_DISPATCH".equals(order.getStatus())
                    || "READY_FOR_PICKUP".equalsIgnoreCase(order.getDeliveryStage());
            return active && "UNPAID".equalsIgnoreCase(order.getPaymentStatus());
        }
        return "INITIALIZED".equals(order.getStatus()) && !isPaidOrFree(order);
    }

    static boolean isPaidOrFree(LockerOrder order) {
        if ("PAID".equalsIgnoreCase(order.getPaymentStatus())) {
            return true;
        }
        BigDecimal total = order.getTotalPrice();
        if (total == null || total.compareTo(BigDecimal.ZERO) <= 0) {
            return true;
        }
        BigDecimal paid = order.getPaidAmount();
        return paid != null && paid.compareTo(total) >= 0;
    }

    /// Đơn EXPIRED: đồ chưa tới quầy (KTV chưa lấy / đang mang về) ⇒ chờ; đã ở quầy (hoặc đơn luồng cũ) ⇒ tới nhận.
    private static String storageAction(LockerOrder order) {
        String stage = order.getStorageStage();
        return "AWAITING_RETRIEVAL".equals(stage) || "IN_TRANSIT".equals(stage) || "DELIVERED".equals(stage)
                ? "WAIT_FOR_COUNTER" : "PICKUP_AT_COUNTER";
    }
}
