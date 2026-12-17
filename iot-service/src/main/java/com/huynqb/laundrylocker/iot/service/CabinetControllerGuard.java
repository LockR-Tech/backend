package com.huynqb.laundrylocker.iot.service;

import com.huynqb.laundrylocker.iot.model.GatewayDevice;
import com.huynqb.laundrylocker.iot.repository.GatewayDeviceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/// Chỉ nhận trạng thái cửa, kết quả lệnh và heartbeat của một tủ từ bộ điều khiển admin đã gán cho tủ đó
/// (`gateway_devices.locker_id`, so MAC trong payload — mqtt-contract § 4). Một máy giả lập chạy nhầm trên
/// cùng broker (VD `simulate_demo_cabinet.py` với cấu hình cũ) trả lời lệnh mở rồi báo "cửa đã đóng" thay tủ
/// thì máy chủ không bao giờ thấy cửa quên đóng (F3-G26) và có thể nhận "mở thành công" khi Pi thật mở hỏng.
///
/// Tủ chưa gán bộ điều khiển nào: nhận như cũ (môi trường phát triển chạy giả lập). MAC đã gán được nhớ
/// [#CACHE_MS] để không tra DB mỗi bản tin; gán / gỡ thiết bị có hiệu lực sau tối đa chừng đó.
@Slf4j
@Component
@RequiredArgsConstructor
public class CabinetControllerGuard {

    static final long CACHE_MS = 30_000;
    /// Cùng một nguồn lạ trên cùng tủ chỉ ghi cảnh báo một lần trong khoảng này.
    static final long WARN_EVERY_MS = 10 * 60_000;

    private final GatewayDeviceRepository repository;
    private final ConcurrentHashMap<Long, Assigned> assigned = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> lastWarned = new ConcurrentHashMap<>();
    LongSupplier clock = System::currentTimeMillis;

    private record Assigned(String mac, long expiresAt) {
    }

    /// `true` nếu bản tin của tủ `lockerId` mang `payloadMac` được nhận.
    public boolean accepts(Long lockerId, String payloadMac, String topic) {
        if (lockerId == null) {
            return true;
        }
        String expected = assignedMac(lockerId);
        if (expected == null) {
            return true;
        }
        if (payloadMac != null && expected.equalsIgnoreCase(payloadMac.trim())) {
            return true;
        }
        String source = payloadMac == null || payloadMac.isBlank() ? "(no MAC)" : payloadMac.trim();
        long now = clock.getAsLong();
        String key = lockerId + "|" + source;
        Long previous = lastWarned.get(key);
        if (previous == null || now - previous >= WARN_EVERY_MS) {
            if (lastWarned.size() > 1_000) {
                lastWarned.clear();
            }
            lastWarned.put(key, now);
            log.warn("Ignored {} from controller {}: locker {} is assigned to {}", topic, source, lockerId, expected);
        }
        return false;
    }

    /// Xoá cache MAC của tủ khi gán / gỡ bộ điều khiển để hiệu lực ngay lập tức.
    public void evict(Long lockerId) {
        if (lockerId != null) {
            assigned.remove(lockerId);
        }
    }

    private String assignedMac(Long lockerId) {
        long now = clock.getAsLong();
        Assigned cached = assigned.get(lockerId);
        if (cached != null && cached.expiresAt() > now) {
            return cached.mac();
        }
        try {
            String mac = repository.findByLockerId(lockerId).map(GatewayDevice::getMacAddress).orElse(null);
            assigned.put(lockerId, new Assigned(mac, now + CACHE_MS));
            return mac;
        } catch (Exception e) {
            // Không tra được DB: giữ MAC đã biết; chưa biết thì nhận như tủ chưa gán để tủ vẫn chạy.
            log.warn("Could not look up the controller assigned to locker {}: {}", lockerId, e.getMessage());
            return cached == null ? null : cached.mac();
        }
    }
}
