package com.huynqb.laundrylocker.order.dto;

/// Một địa điểm tra được cho điểm lấy hàng drone (toạ độ + địa chỉ dễ đọc). {@code source}: PHOTON | NOMINATIM.
public record GeoPlaceResponse(double latitude, double longitude, String address, String source) {
}
