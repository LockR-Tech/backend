package com.huynqb.laundrylocker.order.dto;

/// Quầy (cửa hàng của tủ) nơi khách tới nhận đồ đã chuyển vào kho — để app hiện bản đồ và chỉ đường.
public record StoragePlace(
        Long storeId,
        String name,
        String address,
        String contactPhone,
        Double latitude,
        Double longitude) {
}
