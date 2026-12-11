package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.order.dto.DroneTelemetryFrame;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/// Bản tin telemetry mới nhất của từng drone, giữ trong bộ nhớ: chỉ để biết drone còn
/// tín hiệu hay không và chặn bản tin cũ. Khởi động lại service thì bản tin kế tiếp điền lại.
@Component
public class DroneTelemetryRegistry {

    private final long liveWindowMs;
    private final Map<String, Entry> latest = new ConcurrentHashMap<>();

    public DroneTelemetryRegistry(@Value("${app.drone.telemetry.live-window-seconds:15}") long liveWindowSeconds) {
        this.liveWindowMs = liveWindowSeconds * 1000;
    }

    /**
     * Ghi nhận một bản tin. Trả false nếu nó không mới hơn bản đã nhận (tới trễ, hoặc bị
     * phát lại) — trừ khi drone đã im quá khoảng "còn tín hiệu", lúc đó coi như phiên mới
     * (Pi khởi động lại, đồng hồ vừa được chỉnh).
     */
    public boolean accept(String droneCode, DroneTelemetryFrame frame, long nowMs) {
        boolean[] accepted = {false};
        latest.compute(droneCode, (code, previous) -> {
            boolean stale = previous != null
                    && nowMs - previous.receivedAtMs() <= liveWindowMs
                    && frame.observedAtMs() != null
                    && previous.frame().observedAtMs() != null
                    && frame.observedAtMs() <= previous.frame().observedAtMs();
            if (stale) {
                return previous;
            }
            accepted[0] = true;
            return new Entry(frame, nowMs);
        });
        return accepted[0];
    }

    public boolean isLive(String droneCode) {
        return isLive(droneCode, System.currentTimeMillis());
    }

    boolean isLive(String droneCode, long nowMs) {
        Entry entry = droneCode == null ? null : latest.get(droneCode);
        // Pi còn gửi nhưng không nghe được autopilot thì cũng là mất tín hiệu drone.
        return entry != null && nowMs - entry.receivedAtMs() <= liveWindowMs && entry.frame().autopilotConnected();
    }

    /// Pi companion còn gửi telemetry (không yêu cầu Pixhawk/autopilot đang cắm).
    public boolean isPiOnline(String droneCode, long windowMs) {
        return isPiOnline(droneCode, windowMs, System.currentTimeMillis());
    }

    boolean isPiOnline(String droneCode, long windowMs, long nowMs) {
        Entry entry = droneCode == null ? null : latest.get(droneCode);
        return entry != null && nowMs - entry.receivedAtMs() <= windowMs;
    }

    /// F1-G22 — Pi drone coi là "đang được dùng" (drone DEMO thử trong nhà có Pi thật) khi còn gửi telemetry trong
    /// khoảng này. Trước đây chỉ hỏi "đã từng gửi" ({@link #latest}, không bao giờ hết hạn từ lúc service khởi
    /// động): Pi bật một lần rồi tắt là mọi đơn DEMO sau đó của drone ấy không được giả lập bay về, kẹt ở 95 %
    /// quãng về rồi quá hạn ⇒ drone "Gặp sự cố" oan.
    public static final long PI_ACTIVE_WINDOW_MS = 120_000;

    public boolean isPiActive(String droneCode) {
        return isPiOnline(droneCode, PI_ACTIVE_WINDOW_MS);
    }

    boolean isPiActive(String droneCode, long nowMs) {
        return isPiOnline(droneCode, PI_ACTIVE_WINDOW_MS, nowMs);
    }

    /// F1-G26 — pin "sống" dùng khi KTV xác nhận drone đã về trạm: Pi còn gửi telemetry trong khoảng này và Pixhawk
    /// báo pin dùng được (`batteryPercent()` đã loại pin cũ, 0 V cấp qua USB). Dài hơn khoảng "còn tín hiệu" vì drone
    /// đứng ở trạm Pi gửi thưa hơn lúc bay.
    public static final long LIVE_BATTERY_WINDOW_MS = 60_000;

    /// Pin đọc từ drone: phần trăm, nguồn (`AUTOPILOT` / `VOLTAGE_ESTIMATE` / null) và lúc máy chủ nhận bản tin.
    public record LiveBattery(int percent, String source, long receivedAtMs) {
    }

    public Optional<LiveBattery> liveBattery(String droneCode) {
        return liveBattery(droneCode, System.currentTimeMillis());
    }

    Optional<LiveBattery> liveBattery(String droneCode, long nowMs) {
        Entry entry = droneCode == null ? null : latest.get(droneCode);
        if (entry == null || nowMs - entry.receivedAtMs() > LIVE_BATTERY_WINDOW_MS) {
            return Optional.empty();
        }
        Integer percent = entry.frame().batteryPercent();
        return percent == null
                ? Optional.empty()
                : Optional.of(new LiveBattery(percent, entry.frame().batteryPercentSource(), entry.receivedAtMs()));
    }

    public Optional<DroneTelemetryFrame> latest(String droneCode) {
        Entry entry = droneCode == null ? null : latest.get(droneCode);
        return entry == null ? Optional.empty() : Optional.of(entry.frame());
    }

    private record Entry(DroneTelemetryFrame frame, long receivedAtMs) {
    }
}
