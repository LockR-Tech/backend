package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.order.dto.OrderMilestone;
import com.huynqb.laundrylocker.order.dto.OrderParcelView;
import com.huynqb.laundrylocker.order.model.DroneFailureReasons;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.model.OrderStatusHistory;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/// Phần chi tiết đơn dùng chung cho người gửi (`OrderResponse`) và người nhận/người lấy hộ
/// (`ReceiverOrderDetailResponse`): khai báo kiện và các mốc thời gian, để hai màn chi tiết đọc
/// cùng một nguồn và cùng một nhãn.
public final class OrderDetailViews {

    private OrderDetailViews() {
    }

    /// Ghi chú lịch sử OrderService viết khi ô của đơn có sự cố — các mốc sự cố đọc lại từ đây vì đơn
    /// không có cột thời gian riêng cho chúng (một đơn có thể bị sự cố nhiều lần).
    static final String NOTE_BOX_INCIDENT_OPENED = "Ô của đơn đang có sự cố: tạm dừng phí quá giờ tới khi KTV xử lý";
    static final String NOTE_BOX_RELOCATED_PREFIX = "KTV điều chuyển hàng sang ô ";
    static final String NOTE_BOX_RELOCATED_SUFFIX = " do sự cố ô cũ";
    static final String NOTE_BOX_INCIDENT_CLOSED = "Đã xử lý sự cố ô";

    /// null khi đơn không khai gì về kiện — client khỏi vẽ một mục rỗng.
    public static OrderParcelView parcel(LockerOrder order) {
        boolean empty = !StringUtils.hasText(order.getDescription())
                && order.getParcelWeightGrams() == null
                && order.getActualWeight() == null
                && order.getParcelLengthCm() == null
                && order.getParcelWidthCm() == null
                && order.getParcelHeightCm() == null
                && !StringUtils.hasText(order.getParcelCategory())
                && order.getParcelDeclaredValue() == null
                && order.getParcelFragile() == null
                && order.getProhibitedItemsDeclaredAt() == null;
        if (empty) {
            return null;
        }
        return new OrderParcelView(
                StringUtils.hasText(order.getDescription()) ? order.getDescription().trim() : null,
                order.getParcelWeightGrams(),
                order.getActualWeight(),
                order.getActualWeight() == null ? null : order.getWeightUnit(),
                order.getParcelLengthCm(),
                order.getParcelWidthCm(),
                order.getParcelHeightCm(),
                order.getParcelCategory(),
                order.getParcelDeclaredValue(),
                order.getParcelFragile(),
                order.getProhibitedItemsDeclaredAt());
    }

    /// Các mốc đã xảy ra, cũ → mới. Mốc có cột thời gian riêng (tạo, thanh toán, bỏ hàng, ủy quyền,
    /// hoàn tất…) đọc từ đơn; mốc không có cột riêng (hàng vào ô, quá hạn, huỷ) lấy lần đầu đơn
    /// chuyển sang trạng thái/chặng đó trong `historyOldestFirst` (rỗng ⇒ bỏ qua các mốc này).
    /// Không đưa ghi chú hay người thao tác của lịch sử ra ngoài.
    public static List<OrderMilestone> milestones(LockerOrder order, List<OrderStatusHistory> historyOldestFirst) {
        return milestones(order, historyOldestFirst, true);
    }

    /// Như trên; đơn drone kèm vị trí kiện lúc đạt mốc — lấy từ dòng lịch sử mới nhất tới thời điểm đó.
    /// `revealPrivateLocations` = false (người nhận): bỏ điểm lấy hàng của người gửi và vị trí KTV.
    public static List<OrderMilestone> milestones(
            LockerOrder order, List<OrderStatusHistory> historyOldestFirst, boolean revealPrivateLocations) {
        List<OrderStatusHistory> history = historyOldestFirst == null ? List.of() : historyOldestFirst;
        boolean drone = "DRONE_DELIVERY".equalsIgnoreCase(order.getType());
        List<OrderMilestone> result = new ArrayList<>();
        add(result, "CREATED", "Đơn được tạo", order.getCreatedAt());
        add(result, "PAID", "Đã thanh toán", order.getPaidAt());
        add(result, "DROP_OPENED", "Ô được mở để bỏ hàng", order.getDropOpenedAt());
        // Đơn drone lấy hàng tận nhà: mốc này là lúc KTV nhận kiện, không có bước bỏ vào tủ gửi.
        boolean homePickup = drone && order.getPickupLatitude() != null;
        add(result, "PARCEL_DROPPED",
                homePickup ? "Kỹ thuật viên đã nhận kiện tại nơi gửi" : "Kiện đã được bỏ vào tủ gửi",
                order.getParcelDroppedAt());
        add(result, "STORED", drone ? "Kiện đã vào ô tủ nhận" : "Hàng đã vào ô, chờ lấy",
                firstReached(history, drone ? "READY_FOR_PICKUP" : "STORING"));
        add(result, "DELEGATED", "Đã ủy quyền lấy hộ", order.getDelegatedAt());
        addBoxIncidents(result, history);
        if (order.getDeliveryBlockReason() != null) {
            add(result, "BLOCKED", "Tạm dừng: " + DroneFailureReasons.label(order.getDeliveryBlockReason()),
                    order.getDeliveryBlockedAt());
        }
        if (order.getFailureReason() != null) {
            add(result, "FAILED", "Giao không hoàn tất: " + DroneFailureReasons.label(order.getFailureReason()),
                    order.getFailedAt());
        }
        add(result, "EXPIRED", "Quá hạn lấy hàng", firstReached(history, "EXPIRED"));
        add(result, "PARCEL_RETURNED", "Kiện đã được trả lại người gửi", order.getParcelReturnedAt());
        add(result, "CANCELED", "Đơn đã hủy", firstReached(history, "CANCELED"));
        add(result, "COMPLETED", "Đã lấy hàng, đơn hoàn tất",
                order.getCompletedAt() != null ? order.getCompletedAt() : firstReached(history, "COMPLETED"));
        // Sắp xếp ổn định: hai mốc cùng thời điểm giữ thứ tự nghiệp vụ ở trên.
        result.sort(Comparator.comparing(OrderMilestone::occurredAt));
        return drone ? located(result, history, revealPrivateLocations) : List.copyOf(result);
    }

    /// Mốc đọc từ cột thời gian của đơn có thể lệch vài trăm mili-giây so với dòng lịch sử cùng giao dịch.
    private static final java.time.Duration LOCATION_MATCH_TOLERANCE = java.time.Duration.ofSeconds(2);

    private static List<OrderMilestone> located(
            List<OrderMilestone> milestones, List<OrderStatusHistory> history, boolean revealPrivate) {
        List<OrderMilestone> result = new ArrayList<>(milestones.size());
        for (OrderMilestone m : milestones) {
            OrderStatusHistory at = null;
            for (OrderStatusHistory h : history) {
                if (h.getCreatedAt() == null || h.getCreatedAt().isAfter(m.occurredAt().plus(LOCATION_MATCH_TOLERANCE))) {
                    break;
                }
                if (h.getLatitude() != null && h.getLongitude() != null
                        && (revealPrivate || DroneDeliveryQueryService.sharedLocation(h))) {
                    at = h;
                }
            }
            result.add(at == null ? m : new OrderMilestone(m.code(), m.label(), m.occurredAt(),
                    at.getLatitude(), at.getLongitude(), at.getLocationSource()));
        }
        return List.copyOf(result);
    }

    /// Mỗi lần ô báo sự cố / KTV chuyển ô / xử lý xong là một mốc (dòng chỉ ghi chú, trạng thái giữ nguyên).
    private static void addBoxIncidents(List<OrderMilestone> result, List<OrderStatusHistory> history) {
        for (OrderStatusHistory h : history) {
            String note = h.getNote();
            if (note == null || !Objects.equals(h.getOldStatus(), h.getNewStatus())) {
                continue;
            }
            if (note.startsWith(NOTE_BOX_INCIDENT_OPENED)) {
                add(result, "BOX_INCIDENT_OPENED", "Ô báo sự cố, tạm dừng phí quá giờ", h.getCreatedAt());
            } else if (note.contains(NOTE_BOX_INCIDENT_CLOSED)) {
                add(result, "BOX_INCIDENT_RESOLVED", "Đã xử lý xong sự cố ô", h.getCreatedAt());
            } else if (note.startsWith(NOTE_BOX_RELOCATED_PREFIX) && note.endsWith(NOTE_BOX_RELOCATED_SUFFIX)) {
                String box = note.substring(
                        NOTE_BOX_RELOCATED_PREFIX.length(), note.length() - NOTE_BOX_RELOCATED_SUFFIX.length());
                add(result, "BOX_RELOCATED", "KTV chuyển đồ sang ô " + box, h.getCreatedAt());
            }
        }
    }

    private static void add(List<OrderMilestone> result, String code, String label, LocalDateTime at) {
        if (at != null) {
            result.add(new OrderMilestone(code, label, at));
        }
    }

    /// Lần đầu đơn thực sự chuyển sang `target` (bỏ các dòng chỉ ghi chú, cũ = mới).
    private static LocalDateTime firstReached(List<OrderStatusHistory> history, String target) {
        for (OrderStatusHistory h : history) {
            if (target.equalsIgnoreCase(h.getNewStatus()) && !Objects.equals(h.getOldStatus(), h.getNewStatus())) {
                return h.getCreatedAt();
            }
        }
        return null;
    }

    private static final Pattern EXTENDED_HOURS_NOTE = Pattern.compile(
            "^(?:Đã thanh toán gia hạn (?:giữ hàng|thuê) thêm (\\d+) giờ(?:$|\\s)|Gia hạn giữ hàng thêm (\\d+) giờ$|Rental extended by (\\d+)h\\b)");

    /// Tổng số giờ gia hạn đã được cộng vào đơn (đã thanh toán hoặc đơn 0đ/chưa trả). Bỏ qua các lần
    /// gia hạn đang chờ thanh toán vì chưa cộng vào `rentalDurationHours`.
    public static int extendedHours(List<OrderStatusHistory> historyOldestFirst) {
        if (historyOldestFirst == null || historyOldestFirst.isEmpty()) {
            return 0;
        }
        int total = 0;
        for (OrderStatusHistory h : historyOldestFirst) {
            String note = h.getNote();
            if (note == null || note.contains("chờ thanh toán")) {
                continue;
            }
            var m = EXTENDED_HOURS_NOTE.matcher(note.trim());
            if (!m.find()) {
                continue;
            }
            for (int i = 1; i <= m.groupCount(); i++) {
                if (m.group(i) != null) {
                    total += Integer.parseInt(m.group(i));
                    break;
                }
            }
        }
        return total;
    }

    /// Thời gian ban đầu (trước khi gia hạn): `totalDurationHours - extendedHours`, null nếu chưa gia hạn
    /// hoặc không đủ dữ liệu để tách.
    public static Integer initialDurationHours(Integer totalDurationHours, int extendedHours) {
        if (totalDurationHours == null || extendedHours <= 0 || totalDurationHours <= extendedHours) {
            return null;
        }
        return totalDurationHours - extendedHours;
    }
}
