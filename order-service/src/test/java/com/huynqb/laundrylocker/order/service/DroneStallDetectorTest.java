package com.huynqb.laundrylocker.order.service;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// F1-G30 — phân tích đường bay: đứng yên / mất tín hiệu / vẫn bay.
class DroneStallDetectorTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 16, 10, 0);
    private static final Duration LIMIT = Duration.ofMinutes(10);

    @Test
    void hoveringWithGpsJitterForTenMinutesIsStationary() {
        List<DroneStallDetector.Sample> window = new ArrayList<>();
        for (int second = 630; second >= 0; second -= 2) {
            // Lệch tới ~11 m quanh một điểm.
            window.add(sample(second, 10.7100 + (second % 4 == 0 ? 0.0001 : 0), 106.7050));
        }
        var stall = DroneStallDetector.analyze(window, window.get(window.size() - 1), NOW, LIMIT).orElseThrow();
        assertEquals("STATIONARY", stall.reason());
        assertEquals(NOW.minusSeconds(630), stall.since());
    }

    @Test
    void stillForNineMinutesAfterFlyingIsNotYetAStall() {
        List<DroneStallDetector.Sample> window = new ArrayList<>();
        window.add(sample(620, 10.7000, 106.7050));
        for (int second = 540; second >= 0; second -= 30) {
            window.add(sample(second, 10.7100, 106.7050));
        }
        assertTrue(DroneStallDetector.analyze(window, window.get(window.size() - 1), NOW, LIMIT).isEmpty());
    }

    @Test
    void movingDroneIsNeverStationary() {
        List<DroneStallDetector.Sample> window = new ArrayList<>();
        for (int step = 0; step <= 22; step++) {
            window.add(sample(660 - step * 30, 10.7000 + step * 0.0005, 106.7050));
        }
        assertTrue(DroneStallDetector.analyze(window, window.get(window.size() - 1), NOW, LIMIT).isEmpty());
    }

    @Test
    void silenceLongerThanTheLimitIsSignalLostAtTheLastPoint() {
        DroneStallDetector.Sample last = sample(605, 10.7200, 106.7100);
        var stall = DroneStallDetector.analyze(List.of(last), last, NOW, LIMIT).orElseThrow();
        assertEquals("SIGNAL_LOST", stall.reason());
        assertEquals(10.7200, stall.latitude());
        assertEquals(NOW.minusSeconds(605), stall.since());
    }

    @Test
    void testModeOpensStationaryWhilePiStillSendsGps() {
        List<DroneStallDetector.Sample> window = new ArrayList<>();
        for (int second = 640; second >= 10; second -= 2) {
            window.add(sample(second, 10.8411 + (second % 4 == 0 ? 0.0001 : 0), 106.8101));
        }
        var stall = DroneStallDetector.analyzeTest(window, window.get(window.size() - 1), NOW, LIMIT).orElseThrow();
        assertEquals("STATIONARY", stall.reason());
        assertEquals(NOW.minusSeconds(640), stall.since());
    }

    @Test
    void testModeIgnoresADroneThatStoppedSendingGps() {
        // Đứng yên đủ lâu nhưng điểm mới nhất đã cũ: Pi không còn gửi GPS / không nghe Pixhawk ⇒ không kết luận,
        // cũng không mở sự cố mất tín hiệu.
        List<DroneStallDetector.Sample> window = new ArrayList<>();
        for (int second = 1300; second >= 90; second -= 30) {
            window.add(sample(second, 10.8411, 106.8101));
        }
        assertTrue(DroneStallDetector.analyzeTest(window, window.get(window.size() - 1), NOW, LIMIT).isEmpty());
        DroneStallDetector.Sample last = sample(905, 10.8411, 106.8101);
        assertTrue(DroneStallDetector.analyzeTest(List.of(last), last, NOW, LIMIT).isEmpty());
    }

    @Test
    void testModeStillNeedsTheConfiguredMinutes() {
        List<DroneStallDetector.Sample> window = new ArrayList<>();
        for (int second = 540; second >= 0; second -= 2) {
            window.add(sample(second, 10.8411, 106.8101));
        }
        assertTrue(DroneStallDetector.analyzeTest(window, window.get(window.size() - 1), NOW, LIMIT).isEmpty());
    }

    private static DroneStallDetector.Sample sample(int secondsAgo, double latitude, double longitude) {
        return new DroneStallDetector.Sample(NOW.minusSeconds(secondsAgo), latitude, longitude);
    }
}
