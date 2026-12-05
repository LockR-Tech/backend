package com.huynqb.laundrylocker.assistant.data;

import org.springframework.util.MultiValueMap;

import java.util.Map;

/// Gọi GET một service nội bộ theo tên Eureka, trả body JSON. Lỗi HTTP ⇒ [ServiceCallException].
interface ServiceCaller {

    String get(String service, String path, MultiValueMap<String, String> query, Map<String, String> headers);

    /// `status` = mã HTTP (0 = không kết nối được); `message` = câu `message` trong ApiResponse lỗi, nếu có.
    final class ServiceCallException extends RuntimeException {

        private final int status;
        private final String body;

        ServiceCallException(int status, String body, Throwable cause) {
            super("HTTP " + status, cause);
            this.status = status;
            this.body = body;
        }

        int status() {
            return status;
        }

        String body() {
            return body;
        }
    }
}
