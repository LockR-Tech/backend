package com.huynqb.laundrylocker.iot.service;

import com.huynqb.laundrylocker.iot.client.OrderClient;
import com.huynqb.laundrylocker.iot.client.PaymentClient;
import com.huynqb.laundrylocker.iot.dto.KioskOvertimeView;
import com.huynqb.laundrylocker.iot.dto.KioskPaymentView;
import com.huynqb.laundrylocker.iot.dto.OrderLookupResponse;
import com.huynqb.laundrylocker.iot.dto.OverdueFeeRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/// F2-G19 — người cầm mã lấy hàng trả phí quá hạn ngay tại kiosk bằng VietQR, không cần đăng nhập.
///
/// Quyền đến từ chính mã: tra đơn qua [IotService#findOrderAtLocker] (mã phải của đơn ở đúng tủ này, có chống dò
/// mã theo nơi gọi) — người có mã vốn đã mở được ô khi hết phí. Giao dịch tạo dưới tên chủ đơn (người gửi), như
/// khi người gửi trả thay trên ứng dụng; số tiền do payment-service tính từ đơn, kiosk không gửi số tiền. Trả xong
/// thì order-service mở lại mã như thường và kiosk nhập lại mã để mở ô.
@Service
@RequiredArgsConstructor
public class KioskOverdueFeeService {

    static final String OVERTIME_FEE_UNPAID = "OVERTIME_FEE_UNPAID";
    static final String NO_OVERDUE_FEE = "NO_OVERDUE_FEE";
    static final String PAYMENT_DESCRIPTION = "Phí quá hạn lấy hàng (trả tại kiosk)";

    private final IotService iotService;
    private final OrderClient orderClient;
    private final PaymentClient paymentClient;

    /// Chốt phí quá hạn và tạo (hoặc dùng lại) giao dịch VietQR của đơn.
    public Map<String, Object> checkout(OverdueFeeRequest request, String callerIp) {
        IotService.KioskLookup lookup = iotService.findOrderAtLocker(request.asCodeRequest(), callerIp);
        if (lookup.denial() != null) {
            return lookup.denial();
        }
        OrderLookupResponse order = lookup.order();
        if (!OVERTIME_FEE_UNPAID.equals(order.accessBlockReason())) {
            return noFeeDue(order);
        }
        KioskOvertimeView overtime;
        try {
            overtime = orderClient.kioskOvertime(order.id()).data();
        } catch (Exception ex) {
            return IotService.remoteDenied(ex, "Chưa tính được phí quá hạn, vui lòng thử lại.");
        }
        if (overtime == null) {
            return IotService.denied(null, "Chưa tính được phí quá hạn, vui lòng thử lại.", null);
        }
        if (overtime.accessBlockReason() == null) {
            return paid(order);
        }
        KioskPaymentView payment;
        try {
            payment = paymentClient.checkout(checkoutBody(order, overtime), order.userId()).data();
        } catch (Exception ex) {
            return IotService.remoteDenied(ex, "Chưa tạo được mã thanh toán, vui lòng thử lại.");
        }
        if (payment == null) {
            return IotService.denied(null, "Chưa tạo được mã thanh toán, vui lòng thử lại.", null);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("accepted", true);
        result.put("paid", false);
        result.put("orderId", order.id());
        result.put("orderCode", overtime.orderCode());
        result.put("overtimeFee", overtime.overtimeFee());
        result.put("amount", payment.amount() != null ? payment.amount() : overtime.amountDue());
        result.put("paymentId", payment.id());
        result.put("referenceId", payment.referenceId());
        result.put("qrCodeUrl", payment.qrCodeUrl());
        result.put("paymentUrl", payment.paymentUrl());
        result.put("content", payment.content());
        return result;
    }

    /// Kiosk hỏi lại sau mỗi vài giây: phí đã được trả chưa (bằng chuyển khoản tại kiosk, hay người gửi / người
    /// nhận trả trên ứng dụng). `paid` ⇒ kiosk nhập lại mã để mở ô.
    public Map<String, Object> status(OverdueFeeRequest request, String callerIp) {
        IotService.KioskLookup lookup = iotService.findOrderAtLocker(request.asCodeRequest(), callerIp);
        if (lookup.denial() != null) {
            return lookup.denial();
        }
        OrderLookupResponse order = lookup.order();
        String reason = order.accessBlockReason();
        if (reason == null) {
            return paid(order);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("accepted", true);
        result.put("paid", false);
        result.put("orderId", order.id());
        result.put("reasonCode", reason);
        if (!OVERTIME_FEE_UNPAID.equals(reason)) {
            // Đơn vướng việc khác (ô chờ KTV…): trả phí tại kiosk không giải quyết được, kiosk dừng và báo câu này.
            result.put("message", IotService.blockMessage(reason));
        }
        return result;
    }

    /// Nút "Giả lập thanh toán" khi admin bật giả lập (payment-service tự kiểm quyền giả lập theo chủ đơn).
    /// Giao dịch được tìm lại theo chính đơn của mã — kiosk không chọn được giao dịch của đơn khác.
    public Map<String, Object> simulate(OverdueFeeRequest request, String callerIp) {
        IotService.KioskLookup lookup = iotService.findOrderAtLocker(request.asCodeRequest(), callerIp);
        if (lookup.denial() != null) {
            return lookup.denial();
        }
        OrderLookupResponse order = lookup.order();
        if (!OVERTIME_FEE_UNPAID.equals(order.accessBlockReason())) {
            return order.accessBlockReason() == null ? paid(order) : noFeeDue(order);
        }
        try {
            KioskPaymentView payment = paymentClient.checkout(checkoutBody(order, null), order.userId()).data();
            if (payment == null || payment.id() == null) {
                return IotService.denied(null, "Chưa tạo được mã thanh toán, vui lòng thử lại.", null);
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("paymentId", payment.id());
            paymentClient.simulate(body, order.userId());
        } catch (Exception ex) {
            return IotService.remoteDenied(ex, "Không giả lập được thanh toán, vui lòng thử lại.");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("accepted", true);
        result.put("orderId", order.id());
        result.put("message", "Đã giả lập thanh toán.");
        return result;
    }

    private static Map<String, Object> checkoutBody(OrderLookupResponse order, KioskOvertimeView overtime) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("orderId", order.id());
        body.put("method", "SEPAY");
        body.put("description", PAYMENT_DESCRIPTION);
        if (overtime != null && overtime.orderCode() != null) {
            body.put("orderCode", overtime.orderCode());
        }
        return body;
    }

    private static Map<String, Object> paid(OrderLookupResponse order) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("accepted", true);
        result.put("paid", true);
        result.put("orderId", order.id());
        result.put("message", "Phí quá hạn đã được thanh toán.");
        return result;
    }

    private static Map<String, Object> noFeeDue(OrderLookupResponse order) {
        String reason = order.accessBlockReason();
        String message = reason == null
                ? "Đơn này không có phí quá hạn cần trả. Bạn nhập lại mã để mở ô."
                : IotService.blockMessage(reason);
        return IotService.denied(null, message, reason == null ? NO_OVERDUE_FEE : reason);
    }
}
