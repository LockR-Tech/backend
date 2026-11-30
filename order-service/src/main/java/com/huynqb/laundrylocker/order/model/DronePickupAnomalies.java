package com.huynqb.laundrylocker.order.model;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/// Điểm bất thường KTV drone đánh dấu khi nhận kiện tại nhà người gửi (F1-G15) — lưu ở `drone_pickups.anomalies`,
/// mã cách nhau dấu phẩy. Người vận hành ở trạm thấy lại trước khi gắn kiện lên drone.
public final class DronePickupAnomalies {

    public static final String BOX_DENTED = "BOX_DENTED";
    public static final String BOX_TORN = "BOX_TORN";
    public static final String WET = "WET";
    public static final String POOR_PACKAGING = "POOR_PACKAGING";
    /// Người gửi không cho mở / kiểm hàng bên trong.
    public static final String NOT_INSPECTED = "NOT_INSPECTED";
    public static final String OTHER = "OTHER";

    private static final Map<String, String> LABELS = Map.of(
            BOX_DENTED, "Hộp móp sẵn",
            BOX_TORN, "Hộp rách sẵn",
            WET, "Kiện bị ướt",
            POOR_PACKAGING, "Đóng gói sơ sài",
            NOT_INSPECTED, "Người gửi không cho kiểm hàng",
            OTHER, "Khác");

    private DronePickupAnomalies() {
    }

    public static boolean known(String code) {
        return code != null && LABELS.containsKey(code);
    }

    public static String label(String code) {
        return LABELS.getOrDefault(code, code);
    }

    /// Chuẩn hoá danh sách mã (bỏ trùng, in hoa); null/rỗng ⇒ null.
    public static String join(List<String> codes) {
        if (codes == null || codes.isEmpty()) {
            return null;
        }
        Set<String> clean = codes.stream()
                .filter(code -> code != null && !code.isBlank())
                .map(code -> code.trim().toUpperCase(Locale.ROOT))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        return clean.isEmpty() ? null : String.join(",", clean);
    }

    public static List<String> split(String stored) {
        if (stored == null || stored.isBlank()) {
            return List.of();
        }
        return Arrays.stream(stored.split(",")).map(String::trim).filter(code -> !code.isEmpty()).toList();
    }
}
