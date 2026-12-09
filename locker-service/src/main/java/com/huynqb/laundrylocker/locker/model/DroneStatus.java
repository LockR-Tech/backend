package com.huynqb.laundrylocker.locker.model;

import java.util.Set;

/**
 * Trạng thái của một con drone vật lý (drone_units.status), khác với
 * {@link CellType#DRONE} là loại ô tủ nhận hàng từ drone thả xuống.
 */
public final class DroneStatus {

    private DroneStatus() {
    }

    /**
     * Sẵn sàng nhận nhiệm vụ mới.
     */
    public static final String IDLE = "IDLE";

    /**
     * Da duoc giu rieng cho mot mission, chua duoc phep cat canh.
     */
    public static final String RESERVED = "RESERVED";

    /**
     * Đang sạc pin.
     */
    public static final String CHARGING = "CHARGING";

    /**
     * Đang thực hiện chuyến bay/giao hàng.
     */
    public static final String IN_FLIGHT = "IN_FLIGHT";

    /**
     * Đang được kỹ thuật viên bảo trì định kỳ.
     */
    public static final String MAINTENANCE = "MAINTENANCE";

    /**
     * Gặp lỗi, cần kỹ thuật viên xử lý trước khi dùng lại.
     */
    public static final String FAULT = "FAULT";

    /**
     * Đã thả hàng ở tủ nhận, đang bay về trạm nhà (F1-G19). Chưa nhận nhiệm vụ mới cho tới khi
     * KTV / telemetry / admin xác nhận drone đã về trạm.
     */
    public static final String RETURNING = "RETURNING";

    public static final Set<String> ALL = Set.of(IDLE, RESERVED, CHARGING, IN_FLIGHT, RETURNING, MAINTENANCE, FAULT);

    /// Trạng thái do luồng điều phối đơn drone quản lý: đổi tay, bảo trì, sửa, xoá đều bị chặn
    /// (trừ báo FAULT khẩn cấp).
    public static final Set<String> ON_MISSION = Set.of(RESERVED, IN_FLIGHT, RETURNING);

    public static boolean onMission(String status) {
        return status != null && ON_MISSION.contains(status);
    }
}
