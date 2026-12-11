package com.huynqb.laundrylocker.order.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.huynqb.laundrylocker.order.dto.DroneTelemetryFrame;
import org.junit.jupiter.api.Test;

/// F1-G26 — pin "sống" cho hộp "Drone đã về trạm": chỉ khi Pi còn gửi trong 60 giây và Pixhawk báo pin dùng được.
class DroneTelemetryRegistryLiveBatteryTest {

    private static final long NOW = 1_000_000_000L;

    private static DroneTelemetryFrame frame(Integer percent, String source) {
        DroneTelemetryFrame frame = mock(DroneTelemetryFrame.class);
        when(frame.batteryPercent()).thenReturn(percent);
        when(frame.batteryPercentSource()).thenReturn(source);
        return frame;
    }

    @Test
    void freshFrameGivesPercentAndSource() {
        DroneTelemetryRegistry registry = new DroneTelemetryRegistry(15);
        registry.accept("DRN-01", frame(82, "AUTOPILOT"), NOW);

        var live = registry.liveBattery("DRN-01", NOW + 30_000).orElseThrow();

        assertEquals(82, live.percent());
        assertEquals("AUTOPILOT", live.source());
        assertEquals(NOW, live.receivedAtMs());
    }

    @Test
    void olderThanSixtySecondsIsNotLive() {
        DroneTelemetryRegistry registry = new DroneTelemetryRegistry(15);
        registry.accept("DRN-01", frame(82, "AUTOPILOT"), NOW);

        assertTrue(registry.liveBattery("DRN-01", NOW + 60_001).isEmpty());
    }

    @Test
    void frameWithoutUsableBatteryIsNotLive() {
        DroneTelemetryRegistry registry = new DroneTelemetryRegistry(15);
        registry.accept("DRN-01", frame(null, null), NOW);

        assertTrue(registry.liveBattery("DRN-01", NOW).isEmpty());
        assertTrue(registry.liveBattery("DRN-02", NOW).isEmpty());
        assertTrue(registry.liveBattery(null, NOW).isEmpty());
    }
}
