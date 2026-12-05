package com.huynqb.laundrylocker.assistant.chat;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/// Vai trò người hỏi đang dùng (F4-G12). App gửi vai trò đang chọn (`AskRequest.role`); chỉ nhận khi JWT
/// thật sự có vai trò đó (X-User-Roles). Không gửi / không hợp lệ ⇒ theo thứ tự mặc định: khách hàng trước
/// (app cũ chưa gửi vai trò, đa số là khách), rồi KTV tủ, KTV drone, quản trị viên.
final class ActiveRole {

    static final String CUSTOMER = "CUSTOMER";
    static final String ADMIN = "ADMIN";
    static final List<String> DEFAULT_ORDER = List.of(CUSTOMER, "LOCKER_TECHNICIAN", "DRONE_TECHNICIAN", ADMIN);

    private ActiveRole() {
    }

    /// null khi tài khoản không có vai trò nào trợ lý biết.
    static String resolve(String requested, List<String> held) {
        Set<String> roles = normalize(held);
        String wanted = normalize(requested);
        if (wanted != null && DEFAULT_ORDER.contains(wanted) && roles.contains(wanted)) {
            return wanted;
        }
        return DEFAULT_ORDER.stream().filter(roles::contains).findFirst().orElse(null);
    }

    /// App gửi đúng một vai trò hợp lệ mà tài khoản có.
    static boolean chosen(String requested, List<String> held) {
        String wanted = normalize(requested);
        return wanted != null && DEFAULT_ORDER.contains(wanted) && normalize(held).contains(wanted);
    }

    private static Set<String> normalize(List<String> held) {
        Set<String> roles = new LinkedHashSet<>();
        if (held != null) {
            held.forEach(role -> {
                String value = normalize(role);
                if (value != null) {
                    roles.add(value);
                }
            });
        }
        // Tài khoản cũ mang role USER = khách hàng (như app).
        if (roles.contains("USER")) {
            roles.add(CUSTOMER);
        }
        return roles;
    }

    private static String normalize(String role) {
        if (role == null || role.isBlank()) {
            return null;
        }
        String value = role.trim().toUpperCase(Locale.ROOT);
        return value.startsWith("ROLE_") ? value.substring(5) : value;
    }
}
