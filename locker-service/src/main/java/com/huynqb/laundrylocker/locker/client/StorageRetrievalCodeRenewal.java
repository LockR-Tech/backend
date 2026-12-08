package com.huynqb.laundrylocker.locker.client;

import java.time.LocalDateTime;

/// Xin order-service cấp mã OTP mở ô mới cho đơn đang chờ KTV lấy đồ, hết hạn lúc `expiresAt`.
public record StorageRetrievalCodeRenewal(LocalDateTime expiresAt) {
}
