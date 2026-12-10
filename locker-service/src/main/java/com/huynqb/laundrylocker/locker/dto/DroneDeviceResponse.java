package com.huynqb.laundrylocker.locker.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record DroneDeviceResponse(
        Long id,
        String macAddress,
        Long droneId,
        String droneCode,
        String ipAddress,
        String firmwareVersion,
        String mavlinkStatus,
        String flightMode,
        Boolean armed,
        String landedState,
        Integer gpsFixType,
        Integer gpsSatellites,
        Integer batteryPercent,
        BigDecimal voltageV,
        BigDecimal currentA,
        String cameraStatus,
        String cameraStreamUrl,
        LocalDateTime lastSeenAt,
        Boolean online,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        /// F1-G25 — vị trí cuối cùng drone tự báo (giữ cả khi Pi mất kết nối, xem positionUpdatedAt), không lưu độ cao.
        Double lastLatitude,
        Double lastLongitude,
        LocalDateTime positionUpdatedAt,
        /// Tốc độ mặt đất (m/s) lúc báo gần nhất; null khi mất kết nối autopilot.
        BigDecimal groundSpeedMs,
        /// AUTOPILOT | VOLTAGE_ESTIMATE | null.
        String batteryPercentSource) {

    /// Cửa sổ phát hiện trực tuyến cho máy tính nhúng drone (companion computer heartbeat):
    /// Pi gửi telemetry mỗi 1-3s; đặt 60s để không chập chờn khi broker MQTT rớt keepalive ngắn
    /// nhưng vẫn báo mất kết nối sau 1 phút nếu Pi tắt nguồn / mất mạng.
    public static final long ONLINE_WINDOW_SECONDS = 60;

    public static boolean isOnline(LocalDateTime lastSeenAt) {
        return lastSeenAt != null && lastSeenAt.isAfter(LocalDateTime.now().minusSeconds(ONLINE_WINDOW_SECONDS));
    }
}
