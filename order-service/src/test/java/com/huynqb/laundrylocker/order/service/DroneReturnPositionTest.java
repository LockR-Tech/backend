package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.order.model.DroneMission;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

    /// F1-G25 — điểm bay DEMO có tốc độ theo chặng thay vì "—"; đứng yên = 0, ngoài chặng bay = không có.
    @Test
    void demoSpeedFollowsTheStageInsteadOfBeingBlank() {
        assertEquals(0.0, DronePositionBroadcaster.simulatedSpeedMs("LAUNCHING"));
        assertEquals(DronePositionBroadcaster.RETURN_FALLBACK_SPEED_MS, DronePositionBroadcaster.simulatedSpeedMs("EN_ROUTE"));
        assertEquals(0.0, DronePositionBroadcaster.simulatedSpeedMs("ARRIVED"));
        assertNull(DronePositionBroadcaster.simulatedSpeedMs("DEPOSITED"));

        DroneMission flying = returning(NOW);
        assertEquals(DronePositionBroadcaster.RETURN_FALLBACK_SPEED_MS, DronePositionBroadcaster.returnSpeedMs(flying));
        flying.setReturnStatus(DroneReturnFlightService.RETURNED);
        assertEquals(0.0, DronePositionBroadcaster.returnSpeedMs(flying));
        assertNull(DronePositionBroadcaster.returnSpeedMs(new DroneMission()));
    }

    @Test
    void pendingCheckAcceptsMissionsWithoutReturnLeg() {
        assertTrue(DroneReturnFlightService.isPending("RETURNING"));
        assertTrue(DroneReturnFlightService.isPending("OVERDUE"));
        assertEquals(false, DroneReturnFlightService.isPending(null));
        assertEquals(false, DroneReturnFlightService.isPending("RETURNED"));
    }
}
