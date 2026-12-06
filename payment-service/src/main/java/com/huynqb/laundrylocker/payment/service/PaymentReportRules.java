package com.huynqb.laundrylocker.payment.service;

import com.huynqb.laundrylocker.payment.model.PaymentRecord;
import com.huynqb.laundrylocker.payment.model.RefundRecord;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Set;

/**
 * Quy tắc dùng chung cho báo cáo thanh toán/doanh thu.
 *
 * <ul>
 *   <li>Giao dịch nạp ví cũ (method {@code *_TOPUP}, orderId = 0 — tính năng ví đã gỡ) là tiền gửi, không
 *       phải doanh thu, và không hiện ở trang quản trị.</li>
 *   <li>Tiền đã thu của một đơn = payment COMPLETED, orderId &gt; 0, không phải giao dịch nạp (gồm cả các
 *       khoản cũ trả bằng ví, nay hiện là "phương thức cũ").</li>
 *   <li>Bảng payments không có cột paid_at: thời điểm thu = updatedAt của payment COMPLETED
 *       (CASH hoàn tất ngay lúc tạo; SEPAY cập nhật khi webhook về).</li>
 *   <li>Hoàn tiền trừ doanh thu = refund COMPLETED có orderId &gt; 0, tính theo processedAt.</li>
 * </ul>
 */
public final class PaymentReportRules {

    public static final String STATUS_COMPLETED = "COMPLETED";
    /// Method của giao dịch nạp ví cũ (tính năng đã gỡ) — chỉ còn trong dữ liệu cũ; giữ để báo cáo loại chúng ra.
    public static final Set<String> TOPUP_METHODS = Set.of("SEPAY_TOPUP", "VNPAY_TOPUP");
    public static final String KIND_ORDER = "ORDER";
    public static final String KIND_TOPUP = "TOPUP";

    private PaymentReportRules() {
    }

    public static boolean isTopupMethod(String method) {
        return method != null && TOPUP_METHODS.contains(method.toUpperCase(Locale.ROOT));
    }

    public static boolean isTopup(PaymentRecord payment) {
        return isTopupMethod(payment.getMethod())
                || payment.getOrderId() == null
                || payment.getOrderId() <= 0;
    }

    public static String kind(PaymentRecord payment) {
        return isTopup(payment) ? KIND_TOPUP : KIND_ORDER;
    }

    public static boolean isCompleted(PaymentRecord payment) {
        return STATUS_COMPLETED.equalsIgnoreCase(payment.getStatus());
    }

    public static boolean isCollectedOrderPayment(PaymentRecord payment) {
        return isCompleted(payment) && !isTopup(payment);
    }

    public static LocalDateTime paidAt(PaymentRecord payment) {
        if (!isCompleted(payment)) {
            return null;
        }
        return payment.getUpdatedAt() != null ? payment.getUpdatedAt() : payment.getCreatedAt();
    }

    public static boolean isCompletedOrderRefund(RefundRecord refund) {
        return STATUS_COMPLETED.equalsIgnoreCase(refund.getStatus())
                && refund.getOrderId() != null
                && refund.getOrderId() > 0;
    }

    public static LocalDateTime refundedAt(RefundRecord refund) {
        return refund.getProcessedAt() != null ? refund.getProcessedAt() : refund.getRequestedAt();
    }

    public static BigDecimal amount(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    public static boolean isCompensationRefund(RefundRecord refund) {
        if (refund == null) {
            return false;
        }
        String txn = refund.getTransactionId();
        if (txn != null && txn.startsWith("RF-CMP-")) {
            return true;
        }
        String reason = refund.getReason();
        return reason != null && reason.contains("[Bồi thường sự cố");
    }

    /**
     * Giá trị gốc của đơn để tính tỷ lệ hoàn (%):
     * - Bồi thường sự cố rơi kiện: ưu tiên giá trị khai báo kiện hàng, sau đó tổng tiền đơn / số đã thu.
     * - Hoàn tiền đơn hàng thông thường: ưu tiên tổng tiền đã thu của đơn, sau đó giao dịch thanh toán gốc, cuối cùng tổng giá đơn.
     */
    public static BigDecimal refundBaseAmount(
            RefundRecord refund,
            BigDecimal paymentAmount,
            BigDecimal orderCompletedAmount,
            BigDecimal orderPaidAmount,
            BigDecimal orderTotalPrice,
            BigDecimal parcelDeclaredValue) {
        if (isCompensationRefund(refund)) {
            if (parcelDeclaredValue != null && parcelDeclaredValue.signum() > 0) {
                return parcelDeclaredValue;
            }
            if (orderTotalPrice != null && orderTotalPrice.signum() > 0) {
                return orderTotalPrice;
            }
            if (orderPaidAmount != null && orderPaidAmount.signum() > 0) {
                return orderPaidAmount;
            }
            if (orderCompletedAmount != null && orderCompletedAmount.signum() > 0) {
                return orderCompletedAmount;
            }
            return null;
        }
        BigDecimal collected = null;
        if (orderCompletedAmount != null && orderCompletedAmount.signum() > 0) {
            collected = orderCompletedAmount;
        } else if (orderPaidAmount != null && orderPaidAmount.signum() > 0) {
            collected = orderPaidAmount;
        }
        if (collected != null && collected.signum() > 0) {
            return collected;
        }
        if (paymentAmount != null && paymentAmount.signum() > 0) {
            return paymentAmount;
        }
        if (orderTotalPrice != null && orderTotalPrice.signum() > 0) {
            return orderTotalPrice;
        }
        return null;
    }

    public static BigDecimal refundPercentage(
            RefundRecord refund,
            BigDecimal paymentAmount,
            BigDecimal orderCompletedAmount,
            BigDecimal orderPaidAmount,
            BigDecimal orderTotalPrice,
            BigDecimal parcelDeclaredValue) {
        if (refund == null || refund.getAmount() == null || refund.getAmount().signum() <= 0) {
            return null;
        }
        BigDecimal base = refundBaseAmount(
                refund, paymentAmount, orderCompletedAmount, orderPaidAmount, orderTotalPrice, parcelDeclaredValue);
        if (base == null || base.signum() <= 0) {
            return null;
        }
        BigDecimal pct = refund.getAmount()
                .multiply(BigDecimal.valueOf(100))
                .divide(base, 1, RoundingMode.HALF_UP)
                .stripTrailingZeros();
        return pct.scale() < 0 ? pct.setScale(0) : pct;
    }
}
