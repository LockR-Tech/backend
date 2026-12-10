package com.huynqb.laundrylocker.order.settings;

import static org.assertj.core.api.Assertions.assertThat;

import com.huynqb.laundrylocker.common.settings.SettingDefinition;
import org.junit.jupiter.api.Test;

class OrderSettingsCatalogPublicTest {

    /// App đọc luật này để làm mờ nút "Tôi đã bỏ hàng vào ô" cho tới khi ô đã được mở bằng mã gửi.
    @Test
    void sendConfirmRequiresOpenIsReadableByApp() {
        SettingDefinition definition = new OrderSettingsCatalog().definitions().stream()
                .filter(d -> d.key().equals(OrderSettingsCatalog.SEND_CONFIRM_REQUIRES_OPEN))
                .findFirst()
                .orElseThrow();

        assertThat(definition.publicValue()).isTrue();
    }
}
