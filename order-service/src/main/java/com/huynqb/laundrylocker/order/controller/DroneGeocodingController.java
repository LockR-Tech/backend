package com.huynqb.laundrylocker.order.controller;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.order.dto.GeoPlaceResponse;
import com.huynqb.laundrylocker.order.service.DroneGeocodingService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/// F1-G20 — app khách tra địa chỉ điểm lấy hàng drone qua máy chủ (không gọi thẳng dịch vụ bản đồ từ điện thoại).
@RestController
@RequiredArgsConstructor
public class DroneGeocodingController {

    private final DroneGeocodingService geocodingService;

    /// Địa chỉ của điểm đang ghim; `data = null` khi chưa tra được (app cho khách tự nhập).
    @GetMapping("/api/orders/drone-deliveries/geocode/reverse")
    public ApiResponse<GeoPlaceResponse> reverse(@RequestParam double lat, @RequestParam double lng) {
        return geocodingService.reverse(lat, lng)
                .map(place -> ApiResponse.ok("GEOCODE_FOUND", "Address found", place))
                .orElseGet(() -> ApiResponse.ok("GEOCODE_NOT_FOUND", "Address not found", null));
    }

    /// Gợi ý địa chỉ theo chữ khách gõ (≥ 3 ký tự, chỉ Việt Nam, tối đa 6).
    @GetMapping("/api/orders/drone-deliveries/geocode/search")
    public ApiResponse<List<GeoPlaceResponse>> search(@RequestParam(name = "q", required = false) String query) {
        return ApiResponse.ok("GEOCODE_SEARCH", "Places found", geocodingService.search(query));
    }
}
