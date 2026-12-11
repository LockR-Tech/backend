package com.huynqb.laundrylocker.iot.service;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/// Wi-Fi gần nhất mỗi tủ báo trong heartbeat (`network`, mqtt-contract § 2.2) — admin web vẫn thấy tủ đang
/// ở mạng nào, sóng bao nhiêu lúc tủ vừa mất kết nối. Chỉ giữ trong bộ nhớ: iot-service khởi động lại thì
/// có lại sau nhịp heartbeat kế tiếp (≤ 60 giây).
@Component
public class CabinetNetworkCache {

    private record Entry(JsonNode network, Instant receivedAt) {
    }

    private final Map<Long, Entry> latest = new ConcurrentHashMap<>();

    public void record(Long lockerId, JsonNode network) {
        if (lockerId != null && network != null && network.isObject()) {
            latest.put(lockerId, new Entry(network, Instant.now()));
        }
    }

    /// `{network, receivedAt}` hoặc null khi chưa nhận heartbeat nào có Wi-Fi từ tủ.
    public Map<String, Object> latest(Long lockerId) {
        Entry entry = lockerId == null ? null : latest.get(lockerId);
        if (entry == null) {
            return null;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("network", entry.network());
        out.put("receivedAt", entry.receivedAt().toString());
        return out;
    }
}
