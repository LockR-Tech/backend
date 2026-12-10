package com.huynqb.laundrylocker.locker.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

import java.math.BigDecimal;

/// Số đo drone tự báo qua telemetry (order-service chuyển tiếp), tra theo mã drone hoặc macAddress.
@JsonIgnoreProperties(ignoreUnknown = true)
public record DroneTelemetryRequest(
        @NotBlank String code,
        @Min(0) @Max(100) Integer batteryPercent,
        BigDecimal voltageV,
        BigDecimal currentA,
        String macAddress,
        String ipAddress,
        String firmwareVersion,
        String mavlinkStatus,
        String flightMode,
        Boolean armed,
        String landedState,
        Integer gpsFixType,
        Integer gpsSatellites,
        String cameraStatus,
        String cameraStreamUrl,
        /// F1-G25 — vị trí GPS mới nhất (chỉ khi GPS khoá 3D), tốc độ mặt đất, nguồn % pin
        /// (AUTOPILOT = Pixhawk báo · VOLTAGE_ESTIMATE = Pi ước tính theo điện áp).
        Double latitude,
        Double longitude,
        Double groundSpeedMs,
        String batteryPercentSource) {

    public DroneTelemetryRequest(
            String code, Integer batteryPercent, BigDecimal voltageV, BigDecimal currentA, String macAddress,
            String ipAddress, String firmwareVersion, String mavlinkStatus, String flightMode, Boolean armed,
            String landedState, Integer gpsFixType, Integer gpsSatellites, String cameraStatus, String cameraStreamUrl) {
        this(code, batteryPercent, voltageV, currentA, macAddress, ipAddress, firmwareVersion, mavlinkStatus, flightMode,
                armed, landedState, gpsFixType, gpsSatellites, cameraStatus, cameraStreamUrl, null, null, null, null);
    }
}
