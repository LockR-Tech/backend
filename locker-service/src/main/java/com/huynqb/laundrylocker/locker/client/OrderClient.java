package com.huynqb.laundrylocker.locker.client;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.locker.dto.BoxIncidentNotice;
import com.huynqb.laundrylocker.locker.dto.ActiveBoxOrderDto;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Map;

@FeignClient(name = "order-service", path = "/internal/orders")
public interface OrderClient {

    @GetMapping("/active-by-box/{boxId}")
    ApiResponse<ActiveBoxOrderDto> getActiveOrderByBox(@PathVariable("boxId") Long boxId);

    @GetMapping("/lockers/{lockerId}/held-boxes")
    ApiResponse<Map<Long, String>> getHeldBoxStatesByLocker(@PathVariable("lockerId") Long lockerId);

    @PostMapping("/{id}/relocate-box")
    ApiResponse<Map<String, Object>> relocateBox(
            @PathVariable("id") Long id,
            @RequestParam("newBoxId") Long newBoxId,
            @RequestParam(value = "newBoxNumber", required = false) Integer newBoxNumber,
            @RequestParam(value = "oldBoxId", required = false) Long oldBoxId);

    default ApiResponse<Map<String, Object>> relocateBox(Long id, Long newBoxId, Integer newBoxNumber) {
        return relocateBox(id, newBoxId, newBoxNumber, null);
    }

    @PostMapping("/{id}/direct-handover")
    ApiResponse<Map<String, Object>> directHandover(
            @PathVariable("id") Long id,
            @RequestParam(value = "otp", required = false) String otp);

    @PostMapping("/{id}/hub-escrow")
    ApiResponse<Map<String, Object>> hubEscrow(
            @PathVariable("id") Long id,
            @RequestParam("sealNumber") String sealNumber);

    @PostMapping("/{id}/box-incident-opened")
    ApiResponse<Map<String, Object>> boxIncidentOpened(
            @PathVariable("id") Long id,
            @RequestBody BoxIncidentNotice notice);

    @PostMapping("/{id}/box-incident-resolved")
    ApiResponse<Map<String, Object>> boxIncidentResolved(
            @PathVariable("id") Long id,
            @RequestParam(value = "note", required = false) String note);

    @PostMapping("/{id}/incident-note")
    ApiResponse<Void> addIncidentNote(
            @PathVariable("id") Long id,
            @RequestParam("note") String note);

    @PostMapping("/{id}/storage-retrieved")
    ApiResponse<Map<String, Object>> storageRetrieved(
            @PathVariable("id") Long id,
            @RequestBody StorageRetrievedNotice notice);

    @PostMapping("/{id}/storage-delivered")
    ApiResponse<Map<String, Object>> storageDelivered(
            @PathVariable("id") Long id,
            @RequestBody StorageRetrievedNotice notice);

    /// Mã OTP mở ô mới cho đơn chờ KTV lấy đồ; trả `{code, expiresAt}`.
    @PostMapping("/{id}/storage-retrieval-code")
    ApiResponse<Map<String, Object>> renewStorageRetrievalCode(
            @PathVariable("id") Long id,
            @RequestBody StorageRetrievalCodeRenewal renewal);

    @GetMapping("/drone-technicians/busy-ids")
    ApiResponse<java.util.Set<Long>> getBusyDroneTechnicianIds();

    @PostMapping("/drone-blocks/review")
    ApiResponse<Integer> reviewDroneBlocks();
}
