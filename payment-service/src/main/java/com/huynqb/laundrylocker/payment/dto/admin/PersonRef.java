package com.huynqb.laundrylocker.payment.dto.admin;

/// Khách/nhân viên ghép từ user-service; null khi không tra được.
/// `deleted` = tài khoản đã bị xoá: vẫn giữ tên để lịch sử thanh toán/hoàn tiền đọc được.
public record PersonRef(Long id, String fullName, String phoneNumber, String email, boolean deleted) {

    public PersonRef(Long id, String fullName, String phoneNumber, String email) {
        this(id, fullName, phoneNumber, email, false);
    }
}
