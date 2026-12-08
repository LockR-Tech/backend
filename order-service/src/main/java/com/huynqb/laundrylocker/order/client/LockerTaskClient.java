package com.huynqb.laundrylocker.order.client;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.order.dto.StorageRetrievalTaskCommand;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.Map;

/// Việc giao cho KTV tủ bên locker-service.
@FeignClient(name = "locker-service", contextId = "lockerTaskClient")
public interface LockerTaskClient {

    /// Phiếu "mang đồ quá hạn về kho" (idempotent theo đơn); trả về phiếu (có `id`).
    @PostMapping("/internal/reports/storage-retrieval")
    ApiResponse<Map<String, Object>> createStorageRetrievalTask(@RequestBody StorageRetrievalTaskCommand command);
}
