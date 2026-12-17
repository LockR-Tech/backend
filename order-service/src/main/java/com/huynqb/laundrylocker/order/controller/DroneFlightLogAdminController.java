package com.huynqb.laundrylocker.order.controller;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.common.dto.PageResponse;
import com.huynqb.laundrylocker.order.dto.DroneFlightLogViews;
import com.huynqb.laundrylocker.order.service.DroneDemoFlightLogService;
import com.huynqb.laundrylocker.order.service.DroneFlightLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.List;
import java.util.zip.GZIPInputStream;

/// F1-G29 — trang "Hộp đen chuyến bay" của admin (ADMIN — gateway chặn /api/admin/**): danh sách chuyến bay, thẻ
/// tổng quan (cùng bộ lọc), chi tiết + dòng thời gian sự kiện, đường bay, tải file gốc.
@RestController
@RequestMapping("/api/admin/drone-flight-logs")
@RequiredArgsConstructor
public class DroneFlightLogAdminController {

    private final DroneFlightLogService service;
    private final DroneDemoFlightLogService demoService;

    public record DemoFlightLogRequest(String droneCode, Long orderId, Boolean withIncident) {
    }

    @PostMapping("/demo")
    public ApiResponse<DroneFlightLogViews.FlightLogDetail> createDemo(
            @RequestBody(required = false) DemoFlightLogRequest request) {
        String droneCode = request == null ? null : request.droneCode();
        Long orderId = request == null ? null : request.orderId();
        boolean withIncident = request != null && Boolean.TRUE.equals(request.withIncident());
        return ApiResponse.ok(demoService.generateDemoForAdmin(droneCode, orderId, withIncident));
    }

    /// `severity`: WARNING (có cảnh báo hoặc nghiêm trọng) | CRITICAL · `link`: LINKED | UNLINKED ·
    /// `from`/`to`: ngày bắt đầu chuyến (yyyy-MM-dd), `to` tính trọn ngày.
    @GetMapping
    public ApiResponse<PageResponse<DroneFlightLogViews.FlightLogItem>> list(
            @RequestParam(required = false) String droneCode,
            @RequestParam(required = false) Long orderId,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) String link,
            @RequestParam(required = false) String endReason,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(service.search(
                new DroneFlightLogService.Filter(droneCode, orderId, severity, link, endReason, from, to), page, size));
    }

    @GetMapping("/stats")
    public ApiResponse<DroneFlightLogViews.FlightLogStats> stats(
            @RequestParam(required = false) String droneCode,
            @RequestParam(required = false) Long orderId,
            @RequestParam(required = false) String endReason,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(service.stats(
                new DroneFlightLogService.Filter(droneCode, orderId, null, null, endReason, from, to)));
    }

    @GetMapping("/orders/{orderId}")
    public ApiResponse<List<DroneFlightLogViews.FlightLogItem>> forOrder(@PathVariable Long orderId) {
        return ApiResponse.ok(service.forOrder(orderId));
    }

    @GetMapping("/{id}")
    public ApiResponse<DroneFlightLogViews.FlightLogDetail> detail(@PathVariable Long id) {
        return ApiResponse.ok(service.detail(id));
    }

    @GetMapping("/{id}/track")
    public ApiResponse<List<DroneFlightLogViews.TrackPoint>> track(@PathVariable Long id) {
        return ApiResponse.ok(service.track(id));
    }

    /// `kind` = tlog | events | track. Trả file đã giải nén (`.tlog` mở thẳng bằng Mission Planner / UAV Log Viewer).
    @GetMapping("/{id}/files/{kind}")
    public ResponseEntity<StreamingResponseBody> download(@PathVariable Long id, @PathVariable String kind) {
        DroneFlightLogService.Download file = service.download(id, kind);
        StreamingResponseBody body = out -> {
            try (InputStream in = new GZIPInputStream(Files.newInputStream(file.gzipFile()))) {
                in.transferTo(out);
            }
        };
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(file.filename(), StandardCharsets.UTF_8).build().toString())
                .contentType(MediaType.parseMediaType(file.contentType()))
                .body(body);
    }
}
