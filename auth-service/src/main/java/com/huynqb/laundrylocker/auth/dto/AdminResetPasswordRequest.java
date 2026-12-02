package com.huynqb.laundrylocker.auth.dto;

/// user-service gọi khi admin đặt hoặc cấp lại mật khẩu mới cho người dùng.
public record AdminResetPasswordRequest(String newPassword) {
}
