package com.huynqb.laundrylocker.order.controller;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.order.dto.DroneFlightLogViews;
import com.huynqb.laundrylocker.order.service.DroneFlightLogService;
import jakarta.servlet.http.Part;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/// F1-G29 — Pi trên drone tải hộp đen chuyến bay lên sau khi đáp. Không có JWT: gateway để `POST
/// /api/drone-flight-logs` công khai, xác thực bằng chữ ký HMAC của chính drone (`X-Drone-Signature`) trên manifest,
/// manifest mang SHA-256 từng file (docs/01-overview/drone-telemetry-contract.md § 7).
@RestController
@RequestMapping("/api/drone-flight-logs")
@RequiredArgsConstructor
public class DroneFlightLogUploadController {

    static final int MAX_MANIFEST_BYTES = 256 * 1024;

    private final DroneFlightLogService service;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<DroneFlightLogViews.UploadResult>> upload(
            @RequestHeader(value = "X-Drone-Id", required = false) String droneId,
            @RequestHeader(value = "X-Drone-Signature", required = false) String signature,
            @RequestPart("manifest") Part manifest,
            @RequestPart("tlog") MultipartFile tlog,
            @RequestPart("events") MultipartFile events,
            @RequestPart("track") MultipartFile track) {
        // Chữ ký tính trên đúng byte của manifest: đọc thẳng phần multipart (UTF-8), không qua bộ chuyển đổi.
        String manifestJson = read(manifest);
        DroneFlightLogViews.UploadResult result = service.ingest(droneId, signature, manifestJson, tlog, events, track);
        return ResponseEntity.status(result.duplicate() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(ApiResponse.ok(result.duplicate() ? "FLIGHT_LOG_ALREADY_STORED" : "FLIGHT_LOG_STORED",
                        result.duplicate() ? "Phiên bay này đã được lưu" : "Đã lưu hộp đen chuyến bay", result));
    }

    private static String read(Part part) {
        if (part.getSize() > MAX_MANIFEST_BYTES) {
            throw new BusinessException("FLIGHT_LOG_INVALID", "Manifest too large", HttpStatus.PAYLOAD_TOO_LARGE);
        }
        try (InputStream in = part.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new BusinessException("FLIGHT_LOG_INVALID", "Manifest cannot be read", HttpStatus.BAD_REQUEST);
        }
    }
}
