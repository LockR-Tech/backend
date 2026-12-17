package com.huynqb.laundrylocker.order.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/// F1-G29 — hộp đen chuyến bay: manifest Pi gửi lên và các view admin xem.
public final class DroneFlightLogViews {

    private DroneFlightLogViews() {
    }

    // ------------------------------------------------------------------ manifest (Pi → máy chủ)

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Manifest(
            Integer schemaVersion,
            Integer recorderVersion,
            String droneId,
            String sessionId,
            String startedAt,
            String armedAt,
            String disarmedAt,
            String endedAt,
            String endReason,
            Long missionId,
            Long orderId,
            Summary summary,
            Map<String, FileInfo> files,
            String signedAt) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Summary(
            Double durationS,
            Double airborneS,
            Double maxRelativeAltM,
            Double maxGroundSpeedMs,
            Double maxClimbMs,
            Double maxTiltDeg,
            Double distanceM,
            Integer batteryStartPercent,
            Integer batteryEndPercent,
            Integer batteryMinPercent,
            Double voltageMinV,
            Double currentMaxA,
            Integer minSatellites,
            Double startLat,
            Double startLng,
            Double endLat,
            Double endLng,
            List<String> modes,
            Integer messageCount,
            Integer trackPoints,
            Integer eventCount,
            Integer warningCount,
            Integer criticalCount) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FileInfo(String name, String sha256, Long bytes, Long rawBytes) {
    }

    /// Kết quả tải lên. `duplicate` = phiên này đã có (Pi gửi lại), trả lại bản đã lưu.
    public record UploadResult(Long id, String droneCode, String sessionId, Long missionId, Long orderId,
                               String missionLink, boolean duplicate) {
    }

    // ------------------------------------------------------------------ admin

    public record FlightLogItem(
            Long id,
            String droneCode,
            String sessionId,
            Long missionId,
            Long orderId,
            String orderCode,
            String missionLink,
            LocalDateTime startedAt,
            LocalDateTime armedAt,
            LocalDateTime disarmedAt,
            LocalDateTime endedAt,
            String endReason,
            Double durationS,
            Double airborneS,
            Double distanceM,
            Double maxRelativeAltM,
            Double maxGroundSpeedMs,
            Double maxTiltDeg,
            Integer batteryStartPercent,
            Integer batteryEndPercent,
            Integer batteryMinPercent,
            List<String> modes,
            int eventCount,
            int warningCount,
            int criticalCount,
            long tlogBytes,
            LocalDateTime uploadedAt) {
    }

    public record FlightLogEventView(
            Long id,
            LocalDateTime occurredAt,
            String type,
            String severity,
            String message,
            JsonNode data) {
    }

    public record FlightLogDetail(
            FlightLogItem flight,
            Double maxClimbMs,
            Double voltageMinV,
            Double currentMaxA,
            Integer minSatellites,
            Double startLatitude,
            Double startLongitude,
            Double endLatitude,
            Double endLongitude,
            Integer messageCount,
            Integer trackPoints,
            Long tlogRawBytes,
            String tlogSha256,
            String eventsSha256,
            String trackSha256,
            Integer recorderVersion,
            List<FlightLogEventView> events) {
    }

    /// Một điểm của đường bay rút gọn (mỗi giây một điểm), mang đủ 9 nhóm dữ liệu hộp đen.
    public record TrackPoint(
            LocalDateTime at,
            double lat,
            double lng,
            Double altM,
            Double headingDeg,
            Double speedMs,
            Integer battery,
            String mode,
            String landed,
            Boolean armed,
            Double airspeedMs,
            Double climbMs,
            Double rollDeg,
            Double pitchDeg,
            Double voltageV,
            Double currentA,
            Integer satellites,
            Integer gpsFixType,
            Double gpsHdop,
            List<Integer> motorPwms,
            List<Integer> motorRpms,
            Double escTempC,
            String escStatus,
            List<Integer> rcChannels,
            Integer rcRssi,
            Double gyroX,
            Double gyroY,
            Double gyroZ,
            Double accelX,
            Double accelY,
            Double accelZ,
            Double pressureHpa,
            Double baroTempC,
            String dataSource) {
    }

    /// Thẻ tổng quan trên trang hộp đen: bấm vào con số ra đúng danh sách (cùng bộ lọc).
    public record FlightLogStats(long flights, long withWarnings, long withCritical, long unlinked,
                                 double totalDistanceM, double totalAirborneS, List<String> droneCodes) {
    }
}
