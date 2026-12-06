package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.common.dto.NotificationRequest;
import com.huynqb.laundrylocker.order.client.NotificationClient;
import com.huynqb.laundrylocker.order.client.PaymentRefundClient;
import com.huynqb.laundrylocker.order.dto.OrderRefundResult;
import com.huynqb.laundrylocker.order.model.DroneFailureReasons;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.model.OrderStatusHistory;
import com.huynqb.laundrylocker.order.repository.LockerOrderRepository;
import com.huynqb.laundrylocker.order.repository.OrderStatusHistoryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Tạo yêu cầu hoàn tiền cho đơn đã thu tiền mà bị huỷ — đơn drone huỷ trước khi bay, và cả đơn
 * gửi hàng / thuê ô đã trả tiền nhưng huỷ (hoặc bị tự huỷ) trước khi bỏ hàng.
 *
 * <p>Đơn drone phải trả tiền trước khi đội bay tiếp nhận, nên đơn bị huỷ (khách huỷ lúc
 * chờ điều phối, hoặc đội bay huỷ trước khi phóng) là đơn đã thu tiền mà không giao.
 * Chạy SAU khi việc huỷ đã commit: tạo yêu cầu lỗi thì đơn vẫn huỷ, ô và drone vẫn được
 * nhả, còn đơn giữ `PAID` để admin thấy và xử lý tay.
 *
 * <p>Tiền KHÔNG về ngay: payment-service chỉ ghi yêu cầu hoàn ở trạng thái chờ, admin chuyển
 * khoản rồi xác nhận. Đơn vì thế sang `REFUND_PENDING`; payment-service tự đổi sang
 * `REFUNDED` khi admin xác nhận đã chuyển, hoặc trả về `PAID` nếu admin từ chối.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DroneRefundService {

    private final LockerOrderRepository orderRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final PaymentRefundClient paymentRefundClient;
    private final NotificationClient notificationClient;

    /// Đơn đã có yêu cầu hoàn (đang chờ hoặc đã chuyển khoản xong).
    private static final java.util.Set<String> REFUND_STATUSES = java.util.Set.of("REFUND_PENDING", "REFUNDED");

    /// Trả về true nếu lần gọi này tạo được yêu cầu hoàn tiền (đơn sang REFUND_PENDING).
    @Transactional
    public boolean refundCanceledOrder(Long orderId, Long actorUserId) {
        return refund(orderId, actorUserId, false);
    }

    /// Yêu cầu hoàn khoản tiền tới sau khi đơn đã huỷ. Khác lần lúc huỷ: đơn có thể đã có yêu
    /// cầu hoàn cho các khoản trước, và payment-service chỉ tạo yêu cầu cho khoản chưa có.
    @Transactional
    public boolean refundLatePayment(Long orderId) {
        return refund(orderId, null, true);
    }

    private boolean refund(Long orderId, Long actorUserId, boolean latePayment) {
        LockerOrder order = orderRepository.findByIdForUpdate(orderId).orElse(null);
        if (order == null
                || !"CANCELED".equals(order.getStatus())
                || !(latePayment || hasCollectedMoney(order))) {
            return false;
        }
        OrderRefundResult result;
        List<OrderStatusHistory> history = historyRepository.findByOrderIdOrderByCreatedAtAscIdAsc(orderId);
        String reason = refundReason(order, actorUserId, history);
        try {
            ApiResponse<OrderRefundResult> response =
                    paymentRefundClient.refundOrder(orderId, reason, actorUserId);
            result = response == null ? null : response.data();
        } catch (RuntimeException ex) {
            log.warn("Refund request for canceled order {} failed, order stays PAID: {}", orderId, ex.getMessage());
            addHistory(order, actorUserId, "Chưa tạo được yêu cầu hoàn tiền — cần admin xử lý tay");
            return false;
        }
        if (result == null) {
            addHistory(order, actorUserId, "Chưa tạo được yêu cầu hoàn tiền — cần admin xử lý tay");
            return false;
        }
        BigDecimal amount = result.refundedAmount() == null ? BigDecimal.ZERO : result.refundedAmount();
        if (amount.signum() <= 0) {
            // Không có khoản nào cần hoàn thêm: không được báo "hoàn 0 đ" rồi đổi trạng thái đơn.
            if (!REFUND_STATUSES.contains(order.getPaymentStatus())) {
                addHistory(order, actorUserId, "Chưa tạo được yêu cầu hoàn khoản đã thu — cần admin kiểm tra");
            }
            return false;
        }

        order.setPaymentStatus("REFUND_PENDING");
        orderRepository.save(order);
        addHistory(order, actorUserId, "Đã ghi nhận yêu cầu hoàn " + amount.toBigInteger()
                + " đ — chờ admin chuyển khoản cho người đặt");
        try {
            notificationClient.requestNotification(new NotificationRequest(
                    order.getUserId(),
                    "Đã ghi nhận yêu cầu hoàn tiền",
                    "Đơn " + order.getOrderCode() + " đã huỷ. Yêu cầu hoàn " + amount.toBigInteger()
                            + " đ đã được ghi nhận; admin sẽ chuyển khoản về tài khoản ngân hàng của bạn.",
                    "DRONE_DELIVERY".equals(order.getType()) ? "DRONE_DELIVERY_STATUS_CHANGED" : "ORDER_REFUND_PENDING",
                    order.getId(),
                    "ORDER"));
        } catch (RuntimeException ignored) {
            // Yêu cầu hoàn đã được ghi; thông báo chỉ là kênh báo nhanh.
        }
        return true;
    }

    static String refundReason(LockerOrder order) {
        return refundReason(order, null, List.of());
    }

    /// Lý do ghi trên phiếu hoàn (admin duyệt, khách đọc): phải nói rõ AI huỷ (khách / quản trị viên /
    /// đội bay / hệ thống) và VÌ SAO (lỗi bay, lý do huỷ, quá hạn bỏ đồ, hoặc sự cố ô tủ kiosk).
    static String refundReason(LockerOrder order, Long actorUserId, List<OrderStatusHistory> historyOldestFirst) {
        String head = ("DRONE_DELIVERY".equals(order.getType()) ? "Đơn drone " : "Đơn ") + order.getOrderCode();
        if (order.getFailureReason() != null) {
            String note = trimToNull(order.getStaffNote());
            return head + " giao không hoàn tất: " + DroneFailureReasons.label(order.getFailureReason())
                    + (note == null ? "" : " (" + note + ")");
        }

        List<OrderStatusHistory> safeHistory = historyOldestFirst == null ? List.of() : historyOldestFirst;
        OrderStatusHistory cancelEntry = latestCancelHistory(safeHistory);
        String cancelNote = cancelEntry == null ? null : trimToNull(cancelEntry.getNote());
        String faultNote = latestBoxFaultNote(order, safeHistory, cancelEntry);
        Long effectiveActor = actorUserId != null
                ? actorUserId
                : (cancelEntry == null ? null : cancelEntry.getChangedByUserId());

        if (order.getCancelReason() != null) {
            String base;
            if (effectiveActor != null && Objects.equals(effectiveActor, order.getUserId())) {
                base = " do khách hàng chủ động huỷ trước khi bay: "
                        + DroneFailureReasons.cancelLabel(order.getCancelReason());
            } else if (effectiveActor != null) {
                base = " bị đội bay/điều phối huỷ trước khi bay: "
                        + DroneFailureReasons.cancelLabel(order.getCancelReason());
            } else {
                base = " bị huỷ trước khi bay: " + DroneFailureReasons.cancelLabel(order.getCancelReason());
            }
            return appendExtraNotes(head + base, order.getStaffNote(), faultNote);
        }

        if (cancelNote != null) {
            String lower = cancelNote.toLowerCase(Locale.ROOT);
            if ("order canceled by admin".equals(lower)) {
                return appendExtraNotes(head + " bị quản trị viên huỷ đơn", order.getStaffNote(), faultNote);
            }
            if ("order canceled".equals(lower)) {
                return appendExtraNotes(head + " do khách hàng chủ động huỷ đơn", order.getStaffNote(), faultNote);
            }
            if (lower.startsWith("tự hủy") || lower.startsWith("tự huỷ")) {
                return appendExtraNotes(
                        head + " bị hệ thống " + decapitalizeFirst(cancelNote),
                        order.getStaffNote(),
                        faultNote);
            }
            if (lower.contains("khách hàng chủ động")
                    || lower.contains("quản trị viên")
                    || lower.contains("hệ thống tự huỷ")
                    || lower.contains("hệ thống tự hủy")
                    || lower.contains("đội bay")) {
                String connector;
                if (lower.startsWith("khách")) {
                    connector = " do ";
                } else if (lower.startsWith("quản trị viên")
                        || lower.startsWith("đội bay")
                        || lower.startsWith("hệ thống")) {
                    connector = " bị ";
                } else {
                    connector = " — ";
                }
                String body = head + connector + decapitalizeFirst(cancelNote);
                String extraFault = (lower.contains("kiosk") || lower.contains("ô tủ")) ? null : faultNote;
                return appendExtraNotes(body, order.getStaffNote(), extraFault);
            }
            return appendExtraNotes(
                    head + resolveWhoPrefix(order, effectiveActor) + ": " + cancelNote,
                    order.getStaffNote(),
                    faultNote);
        }

        if (effectiveActor != null && Objects.equals(effectiveActor, order.getUserId())) {
            return appendExtraNotes(head + " do khách hàng chủ động huỷ đơn", order.getStaffNote(), faultNote);
        }
        if (effectiveActor != null) {
            return appendExtraNotes(
                    head + " bị quản trị viên / nhân viên vận hành huỷ đơn",
                    order.getStaffNote(),
                    faultNote);
        }
        if (faultNote != null) {
            return appendExtraNotes(
                    head + " bị hệ thống huỷ do sự cố ô tủ kiosk (" + faultNote + ")",
                    order.getStaffNote(),
                    null);
        }
        String fallback = "DRONE_DELIVERY".equals(order.getType())
                ? " bị hệ thống/điều phối huỷ (chưa rõ lý do)"
                : " bị hệ thống huỷ tự động";
        return appendExtraNotes(head + fallback, order.getStaffNote(), null);
    }

    private static OrderStatusHistory latestCancelHistory(List<OrderStatusHistory> historyOldestFirst) {
        for (int i = historyOldestFirst.size() - 1; i >= 0; i--) {
            OrderStatusHistory item = historyOldestFirst.get(i);
            if (item != null && "CANCELED".equalsIgnoreCase(item.getNewStatus())) {
                return item;
            }
        }
        return null;
    }

    private static String latestBoxFaultNote(
            LockerOrder order, List<OrderStatusHistory> historyOldestFirst, OrderStatusHistory cancelEntry) {
        for (int i = historyOldestFirst.size() - 1; i >= 0; i--) {
            OrderStatusHistory item = historyOldestFirst.get(i);
            if (item == null || item == cancelEntry) {
                continue;
            }
            String note = trimToNull(item.getNote());
            if (note == null) {
                continue;
            }
            String lower = note.toLowerCase(Locale.ROOT);
            if (lower.contains("sự cố ô") || lower.contains("lỗi ô tủ") || lower.contains("lỗi ô")) {
                return note;
            }
        }
        return order.getBoxIncidentOpenedAt() != null ? "Ô tủ kiosk ghi nhận sự cố" : null;
    }

    private static String resolveWhoPrefix(LockerOrder order, Long effectiveActor) {
        if (effectiveActor != null && Objects.equals(effectiveActor, order.getUserId())) {
            return " do khách hàng huỷ";
        }
        if (effectiveActor != null) {
            return " bị quản trị viên / điều phối huỷ";
        }
        return " bị hệ thống huỷ";
    }

    private static String appendExtraNotes(String base, String staffNote, String faultNote) {
        StringBuilder out = new StringBuilder(base);
        String trimmedFault = trimToNull(faultNote);
        if (trimmedFault != null) {
            out.append(" (").append(trimmedFault).append(')');
        }
        String trimmedStaff = trimToNull(staffNote);
        if (trimmedStaff != null) {
            out.append(" (").append(trimmedStaff).append(')');
        }
        return out.toString();
    }

    private static String trimToNull(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String decapitalizeFirst(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        return Character.toLowerCase(text.charAt(0)) + text.substring(1);
    }

    /// Đơn đã PAID, hoặc đang nợ phụ thu cân lệch (UNPAID) nhưng đã trả phần phí ban đầu.
    /// Đơn 0đ nhờ mã giảm giá/điểm thưởng (PAID, chưa thu đồng nào) không có gì để hoàn.
    private static boolean hasCollectedMoney(LockerOrder order) {
        if ("PAID".equalsIgnoreCase(order.getPaymentStatus())) {
            return OrderBenefitService.collectedMoney(order);
        }
        return "UNPAID".equalsIgnoreCase(order.getPaymentStatus())
                && order.getPaidAmount() != null
                && order.getPaidAmount().signum() > 0;
    }

    private void addHistory(LockerOrder order, Long actorUserId, String note) {
        OrderStatusHistory history = new OrderStatusHistory();
        history.setOrderId(order.getId());
        history.setOldStatus(order.getStatus());
        history.setNewStatus(order.getStatus());
        history.setChangedByUserId(actorUserId);
        history.setNote(note);
        historyRepository.save(history);
    }
}
