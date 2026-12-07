package com.huynqb.laundrylocker.payment.settings;

import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.common.settings.BusinessSettings;
import com.huynqb.laundrylocker.common.settings.SettingView;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.huynqb.laundrylocker.payment.settings.PaymentSettingsCatalog.ENABLED_METHODS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Danh sách phương thức thanh toán đang bật sau khi ngừng hỗ trợ VNPay/MoMo và gỡ ví Lock.R (F3-G14).
class PaymentRulesTest {

    @Test
    void defaultEnabledMethodsIsSepayOnly() {
        BusinessSettings settings = TestPaymentRules.settings(Map.of());

        assertEquals(List.of("SEPAY"), List.copyOf(new PaymentRules(settings).enabledMethods()));
        assertEquals("SEPAY", settings.publicValues().get(ENABLED_METHODS));

        SettingView view = settings.list().stream().filter(v -> v.key().equals(ENABLED_METHODS)).findFirst().orElseThrow();
        assertEquals(List.of("SEPAY", "CASH"), view.allowedItems());
        // allowedValues rỗng ⇒ web admin vẫn hiện ô nhập tự do, không thành dropdown chọn một.
        assertEquals(List.of(), view.allowedValues());
    }

    @Test
    void adminCanNoLongerEnableRetiredOrUnknownMethods() {
        for (String value : new String[]{"CASH,VNPAY", "momo", "wallet", "SEPAY,BITCOIN"}) {
            BusinessException error = assertThrows(
                    BusinessException.class, () -> TestPaymentRules.of(Map.of(ENABLED_METHODS, value)), value);
            assertEquals("SETTING_INVALID", error.getCode(), value);
            assertTrue(error.getMessage().contains("không được hỗ trợ"), error.getMessage());
        }

        PaymentRules rules = TestPaymentRules.of(Map.of(ENABLED_METHODS, " sepay ,cash,,SEPAY"));
        assertEquals(List.of("SEPAY", "CASH"), List.copyOf(rules.enabledMethods()));
        assertTrue(rules.isMethodEnabled("sepay"));
        assertFalse(rules.isMethodEnabled("WALLET"));
    }

    /// Giá trị admin lưu trước khi ngừng hỗ trợ vẫn đọc được: chỉ bỏ WALLET/VNPAY/MOMO, giữ lựa chọn còn lại
    /// (CASH vẫn tắt nếu admin đã tắt), và giá trị công khai cho app cũng đã được lọc.
    @Test
    void storedLegacyValueIsFilteredOnRead() {
        BusinessSettings settings = TestPaymentRules.preexisting(
                Map.of(ENABLED_METHODS, "WALLET,VNPAY,MOMO,SEPAY"), Map.of());
        PaymentRules rules = new PaymentRules(settings);

        assertEquals(List.of("SEPAY"), List.copyOf(rules.enabledMethods()));
        assertFalse(rules.isMethodEnabled("WALLET"));
        assertFalse(rules.isMethodEnabled("VNPAY"));
        assertFalse(rules.isMethodEnabled("MOMO"));
        assertFalse(rules.isMethodEnabled("CASH"));
        assertEquals("SEPAY", settings.publicValues().get(ENABLED_METHODS));
    }

    @Test
    void legacyValueWithOnlyRetiredMethodsFallsBackToDefault() {
        PaymentRules rules = new PaymentRules(
                TestPaymentRules.preexisting(Map.of(ENABLED_METHODS, "VNPAY,MOMO"), Map.of()));

        assertEquals(List.of("SEPAY"), List.copyOf(rules.enabledMethods()));
    }

    @Test
    void legacyEnvironmentValueIsFilteredOnRead() {
        PaymentRules rules = new PaymentRules(
                TestPaymentRules.preexisting(Map.of(), Map.of(ENABLED_METHODS, "CASH,VNPAY,MOMO,SEPAY")));

        assertEquals(List.of("CASH", "SEPAY"), List.copyOf(rules.enabledMethods()));
    }

    @Test
    void retiredMethodsAreRecognisedWithTopupSuffix() {
        assertTrue(PaymentRules.isRetiredMethod("VNPAY"));
        assertTrue(PaymentRules.isRetiredMethod(" momo "));
        assertTrue(PaymentRules.isRetiredMethod("VNPAY_TOPUP"));
        assertFalse(PaymentRules.isRetiredMethod("SEPAY"));
        assertFalse(PaymentRules.isRetiredMethod("SEPAY_TOPUP"));
        assertFalse(PaymentRules.isRetiredMethod(null));
    }

    @Test
    void resolvesConfiguredScenarioRefundRatesByReason() {
        BusinessSettings settings = TestPaymentRules.settings(Map.of(
                PaymentSettingsCatalog.REFUND_RATE_LOCKER_FAULT, 95,
                PaymentSettingsCatalog.REFUND_RATE_DRONE_FAULT, 90,
                PaymentSettingsCatalog.REFUND_RATE_USER_CANCEL, 80,
                PaymentSettingsCatalog.REFUND_RATE_DOUBLE_PAY, 100));
        PaymentRules rules = new PaymentRules(settings);

        assertEquals(95, rules.resolveRefundRateForReason("Tủ lỗi không mở được"));
        assertEquals(90, rules.resolveRefundRateForReason("Đơn drone ORD-1 giao không hoàn tất: Thời tiết xấu"));
        assertEquals(80, rules.resolveRefundRateForReason("Đơn ORD-2 do khách hàng chủ động huỷ đơn"));
        assertEquals(100, rules.resolveRefundRateForReason("Thanh toán trùng đơn"));
        assertEquals(100, rules.resolveRefundRateForReason("Lý do khác"));
        assertEquals(95L, settings.publicValues().get(PaymentSettingsCatalog.REFUND_RATE_LOCKER_FAULT));
        assertEquals(80L, settings.publicValues().get(PaymentSettingsCatalog.REFUND_RATE_USER_CANCEL));
    }
}
