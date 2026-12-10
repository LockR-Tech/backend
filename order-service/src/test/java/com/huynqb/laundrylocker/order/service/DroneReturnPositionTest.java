package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.order.model.DroneMission;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.client.DronePositionClient;
import com.huynqb.laundrylocker.order.dto.admin.LockerInfo;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/// F1-G21 — vị trí drone trong chặng bay về trạm khi không có số đo thật.
class DroneReturnPositionTest {

    private static final double[] RECEIVER = {10.8414, 106.8100};
    private static final double[] STATION = {10.8414, 106.8400};
    private static final long STAGE_DELAY_MS = 15_000;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 9, 22, 0);

    private static LockerOrder order(String mode) {
        LockerOrder order = new LockerOrder();
        order.setId(1L);
        order.setFulfillmentMode(mode);
        return order;
    }

    private static DroneMission returning(LocalDateTime startedAt) {
        DroneMission mission = new DroneMission();
        mission.setStatus("DEPOSITED");
        mission.setReturnStatus(DroneReturnFlightService.RETURNING);
        mission.setReturnStartedAt(startedAt);
        return mission;
    }

    @Test
    void demoReturnTakesThreeStagesLikeTheSimulatorConfirmation() {
        DroneMission mission = returning(NOW.minusSeconds(15));

        assertEquals(45_000, DronePositionBroadcaster.returnDurationMs(order("DEMO"), mission, RECEIVER, STATION,
                STAGE_DELAY_MS));
        double[] point = DronePositionBroadcaster.returnPoint(order("DEMO"), mission, RECEIVER, STATION, NOW,
                STAGE_DELAY_MS);
        // Một phần ba quãng đường từ tủ nhận về trạm.
        assertEquals(10.8414, point[0], 1e-9);
        assertEquals(106.8100 + 0.0300 / 3, point[1], 1e-6);
    }

    @Test
    void realDroneWithoutTelemetryIsEstimatedFromTheOutboundFlightTime() {
        DroneMission mission = returning(NOW.minusMinutes(5));
        mission.setLaunchingAt(NOW.minusMinutes(30));
        mission.setLandedAt(NOW.minusMinutes(20));

        assertEquals(600_000, DronePositionBroadcaster.returnDurationMs(order("STANDARD"), mission, RECEIVER, STATION,
                STAGE_DELAY_MS));
        double[] halfway = DronePositionBroadcaster.returnPoint(order("STANDARD"), mission, RECEIVER, STATION, NOW,
                STAGE_DELAY_MS);
        assertEquals(106.8250, halfway[1], 1e-6);
    }

    @Test
    void estimateNeverClaimsTheDroneHasLandedAtTheStation() {
        DroneMission mission = returning(NOW.minusHours(2));
        mission.setLaunchingAt(NOW.minusHours(3));
        mission.setLandedAt(NOW.minusHours(3).plusMinutes(10));

        double[] point = DronePositionBroadcaster.returnPoint(order("STANDARD"), mission, RECEIVER, STATION, NOW,
                STAGE_DELAY_MS);

        assertTrue(point[1] < STATION[1]);
        assertEquals(106.8100 + 0.0300 * DronePositionBroadcaster.RETURN_ESTIMATE_CAP, point[1], 1e-6);
    }

    @Test
    void overdueDroneIsStillShownOnTheWayBack() {
        DroneMission mission = returning(NOW.minusMinutes(40));
        mission.setReturnStatus(DroneReturnFlightService.OVERDUE);

        double[] point = DronePositionBroadcaster.returnPoint(order("STANDARD"), mission, RECEIVER, STATION, NOW,
                STAGE_DELAY_MS);

        assertTrue(point != null && point[1] > RECEIVER[1] && point[1] < STATION[1]);
    }

    @Test
    void returnedDroneIsParkedAtTheStation() {
        DroneMission mission = returning(NOW.minusMinutes(5));
        mission.setReturnStatus(DroneReturnFlightService.RETURNED);

        assertArrayEquals(STATION, DronePositionBroadcaster.returnPoint(order("DEMO"), mission, RECEIVER, STATION, NOW,
                STAGE_DELAY_MS));
    }

    @Test
    void closedOrMissingReturnHasNoPosition() {
        DroneMission closed = returning(NOW.minusMinutes(5));
        closed.setReturnStatus(DroneReturnFlightService.CLOSED);
        DroneMission none = new DroneMission();

        assertNull(DronePositionBroadcaster.returnPoint(order("DEMO"), closed, RECEIVER, STATION, NOW, STAGE_DELAY_MS));
        assertNull(DronePositionBroadcaster.returnPoint(order("DEMO"), none, RECEIVER, STATION, NOW, STAGE_DELAY_MS));
    }

    @Test
    void withoutFlightTimesTheDurationFollowsTheDistance() {
        DroneMission mission = returning(NOW);
        long expected = (long) (DronePositionBroadcaster.distanceM(RECEIVER, STATION)
                / DronePositionBroadcaster.RETURN_FALLBACK_SPEED_MS * 1000);

        assertEquals(Math.max(DronePositionBroadcaster.RETURN_MIN_DURATION_MS, expected),
                DronePositionBroadcaster.returnDurationMs(order("STANDARD"), mission, RECEIVER, STATION, STAGE_DELAY_MS));
    }

    /// F1-G25 — điểm bay DEMO ghi pin lúc cất cánh (trước để "—"), không ghi độ cao / tốc độ: tốc độ giả làm
    /// bản đồ tính sai giờ đến vì chuyến DEMO nén vào vài nhịp 15 giây.
    @Test
    void demoTrackPointCarriesLaunchBatteryButNoSpeed() {
        AdminReferenceResolver references = mock(AdminReferenceResolver.class);
        DronePositionClient positionClient = mock(DronePositionClient.class);
        DroneFlightTrackRecorder recorder = mock(DroneFlightTrackRecorder.class);
        when(references.lockers(any())).thenReturn(AdminReferenceResolver.Lookup.of(Map.of(
                1L, new LockerInfo(1L, 1L, "LK-1", "A", "ACTIVE", "addr", STATION[0], STATION[1], true, null, 8, 4),
                5L, new LockerInfo(5L, 1L, "LK-5", "B", "ACTIVE", "addr", RECEIVER[0], RECEIVER[1], true, null, 8, 4))));
        LockerOrder order = order("DEMO");
        order.setSourceLockerId(1L);
        order.setDestinationLockerId(5L);
        DroneMission mission = new DroneMission();
        mission.setId(9L);
        mission.setDroneCode("DRONE-S550-07");
        mission.setStatus("EN_ROUTE");
        mission.setUpdatedAt(NOW);
        mission.setBatteryPercentAtLaunch(87);

        new DronePositionBroadcaster(references, positionClient, recorder).broadcast(order, mission, NOW, STAGE_DELAY_MS);

        ArgumentCaptor<DroneFlightTrackRecorder.Point> point = ArgumentCaptor.forClass(DroneFlightTrackRecorder.Point.class);
        verify(recorder).record(point.capture());
        assertEquals(87, point.getValue().batteryPercent());
        assertNull(point.getValue().speedMps());
        assertNull(point.getValue().altitudeM());
    }
    @Test
    void pendingCheckAcceptsMissionsWithoutReturnLeg() {
        assertTrue(DroneReturnFlightService.isPending("RETURNING"));
        assertTrue(DroneReturnFlightService.isPending("OVERDUE"));
        assertEquals(false, DroneReturnFlightService.isPending(null));
        assertEquals(false, DroneReturnFlightService.isPending("RETURNED"));
    }
}
