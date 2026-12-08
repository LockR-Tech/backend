package com.huynqb.laundrylocker.order.dto;

import java.time.LocalDateTime;

/// locker-service xin mã OTP mở ô mới cho KTV, hết hạn lúc `expiresAt`.
public record StorageRetrievalCodeRenewal(LocalDateTime expiresAt) {
}
