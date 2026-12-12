package com.huynqb.laundrylocker.order.controller;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.common.dto.PageResponse;
import com.huynqb.laundrylocker.order.dto.OrderResponse;
import com.huynqb.laundrylocker.order.dto.StorageHandoverRequest;
import com.huynqb.laundrylocker.order.dto.StorageReceivedRequest;
import com.huynqb.laundrylocker.order.dto.UpdateOrderStatusRequest;
import com.huynqb.laundrylocker.order.dto.admin.AdminOrderResponse;
import com.huynqb.laundrylocker.order.dto.admin.OrderBriefResponse;
import com.huynqb.laundrylocker.order.service.AdminOrderQueryService;
import com.huynqb.laundrylocker.order.service.DroneRefundService;
import com.huynqb.laundrylocker.order.service.OrderService;
import com.huynqb.laundrylocker.order.service.StorageHandoverService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/// API admin mới cho trang /admin/orders. `GET /api/admin/orders` (danh sách phẳng) giữ
/// nguyên trong OrderController vì màn hình web khác đang dùng.
@RestController
@RequiredArgsConstructor
public class AdminOrderController {

    private final AdminOrderQueryService queryService;
    private final OrderService orderService;
    private final StorageHandoverService storageHandoverService;
    private final DroneRefundService droneRefundService;

    /// status/type/paymentStatus nhận nhiều giá trị: `status=STORING,EXPIRED` hoặc lặp tham số.
    @GetMapping("/api/admin/orders/search")
    public ApiResponse<PageResponse<AdminOrderResponse>> search(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) List<String> status,
            @RequestParam(required = false) List<String> type,
            @RequestParam(required = false) List<String> paymentStatus,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) Long receiverUserId,
            @RequestParam(required = false) Long lockerId,
            @RequestParam(required = false) Long storeId,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) List<String> storageStage,
            /// Trang "Đồ lưu kho": OVERDUE (đơn quá hạn đã vào kho) và/hoặc DRONE_DROP (kiện rơi đã niêm phong về hub).
            @RequestParam(required = false) List<String> storageReason) {
        return ApiResponse.ok(queryService.search(new AdminOrderQueryService.SearchCriteria(
                page, size, status, type, paymentStatus, from, to, userId, receiverUserId, lockerId, storeId, q, sort,
                storageStage, storageReason)));
    }

    @GetMapping("/api/admin/orders/{id}/detail")
    public ApiResponse<AdminOrderResponse> detail(@PathVariable Long id) {
        return ApiResponse.ok(queryService.detail(id));
    }

    /// Alias PATCH của `PUT /api/admin/orders/{id}/status` — cùng body JSON {status}; người thao tác
    /// lấy từ JWT (X-User-Id).
    @PatchMapping("/api/admin/orders/{id}/status")
    public ApiResponse<OrderResponse> patchStatus(
            @PathVariable Long id,
            @Valid @RequestBody UpdateOrderStatusRequest request,
            @RequestHeader("X-User-Id") Long adminId) {
        OrderResponse updated = orderService.updateStatus(id, request.status(), adminId);
        if ("CANCELED".equalsIgnoreCase(updated.status())) {
            if (droneRefundService.refundCanceledOrder(id, adminId)) {
                updated = orderService.get(id);
            }
        }
        return ApiResponse.ok("ORDER_STATUS_UPDATED", "Order status updated", updated);
    }

    /// Trao đồ lưu kho (EXPIRED) tại quầy và chốt đơn: đối chiếu SĐT người nhận, ảnh xác minh,
    /// còn nợ thì phải khai đã thu đủ. Thay cho `PUT /status` COMPLETED trên trang /admin/storage.
    @PostMapping("/api/admin/orders/{id}/storage-handover")
    public ApiResponse<OrderResponse> storageHandover(
            @PathVariable Long id,
            @Valid @RequestBody StorageHandoverRequest request,
            @RequestHeader("X-User-Id") Long adminId) {
        return ApiResponse.ok(
                "ORDER_STORAGE_HANDED_OVER", "Storage items handed over", storageHandoverService.handOver(id, request, adminId));
    }

    /// Admin xác nhận đã lưu kho đồ KTV mang về (ảnh, ghi chú tuỳ chọn); sau đó mới báo khách và trao trả được.
    @PostMapping("/api/admin/orders/{id}/storage-received")
    public ApiResponse<OrderResponse> storageReceived(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) StorageReceivedRequest request,
            @RequestHeader("X-User-Id") Long adminId) {
        return ApiResponse.ok("ORDER_STORAGE_RECEIVED", "Items received into storage",
                storageHandoverService.receive(id, request, adminId));
    }

    /// Admin gỡ sự cố ô trên đơn bằng tay — dùng cho đơn được đánh dấu từ lịch sử khi nâng cấp mà phiếu
    /// sự cố đã xử lý từ trước (không còn sự kiện "xử lý xong" nào gửi tới nữa).
    @PostMapping("/api/admin/orders/{id}/box-incident-resolved")
    public ApiResponse<OrderResponse> resolveBoxIncident(
            @PathVariable Long id,
            @RequestHeader("X-User-Id") Long adminId) {
        return ApiResponse.ok("ORDER_BOX_INCIDENT_RESOLVED", "Box incident resolved",
                orderService.resumeAfterBoxIncident(id, adminId, "Admin xác nhận đã xử lý sự cố ô"));
    }

    /// Mã đơn, loại, trạng thái theo danh sách id — web admin đổi "Đơn #id" thành mã đơn có link ở mọi bảng
    /// nhật ký (drone IoT, tủ, liên lạc drone ↔ tủ) bằng một lần gọi cho cả trang (F1-G17).
    @GetMapping("/api/admin/orders/briefs")
    public ApiResponse<List<OrderBriefResponse>> adminBriefs(@RequestParam List<Long> ids) {
        if (ids.size() > 500) {
            throw new com.huynqb.laundrylocker.common.exception.BusinessException(
                    "TOO_MANY_IDS", "At most 500 ids per request");
        }
        return ApiResponse.ok(queryService.briefs(ids));
    }

    @GetMapping("/internal/orders/batch")
    public ApiResponse<List<OrderBriefResponse>> briefs(@RequestParam(required = false) List<Long> ids) {
        if (ids != null && ids.size() > 500) {
            throw new com.huynqb.laundrylocker.common.exception.BusinessException(
                    "TOO_MANY_IDS", "At most 500 ids per request");
        }
        return ApiResponse.ok(queryService.briefs(ids));
    }
}
