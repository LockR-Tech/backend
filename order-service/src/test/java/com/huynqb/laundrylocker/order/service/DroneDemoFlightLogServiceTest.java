package com.huynqb.laundrylocker.order.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.order.dto.DroneFlightLogViews;
import com.huynqb.laundrylocker.order.dto.DroneFlightTrackPointResponse;
import com.huynqb.laundrylocker.order.dto.DroneTelemetryFrame;
import com.huynqb.laundrylocker.order.model.DroneFlightLog;
import com.huynqb.laundrylocker.order.model.DroneFlightLogEvent;
import com.huynqb.laundrylocker.order.model.DroneMission;
import com.huynqb.laundrylocker.order.model.DroneParcelIncident;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.repository.DroneFlightLogEventRepository;
import com.huynqb.laundrylocker.order.repository.DroneFlightLogRepository;
import com.huynqb.laundrylocker.order.repository.DroneMissionRepository;
import com.huynqb.laundrylocker.order.repository.LockerOrderRepository;
import com.huynqb.laundrylocker.order.settings.TestOrderRules;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DroneDemoFlightLogServiceTest {

    @TempDir
    Path tempDir;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private Fixture newFixture(Map<String, ?> ruleOverrides) {
        DroneFlightLogRepository logRepo = mock(DroneFlightLogRepository.class);
        DroneFlightLogEventRepository eventRepo = mock(DroneFlightLogEventRepository.class);
        DroneMissionRepository missionRepo = mock(DroneMissionRepository.class);
        LockerOrderRepository orderRepo = mock(LockerOrderRepository.class);
        DroneFlightLogStorage storage = new DroneFlightLogStorage(tempDir.toString());
        DroneTelemetryRegistry telemetry = new DroneTelemetryRegistry(15);
        DroneFlightTrackRecorder trackRecorder = mock(DroneFlightTrackRecorder.class);
        TransactionTemplate tx = mock(TransactionTemplate.class);
        DroneFlightLogService flightLogService = new DroneFlightLogService(
                logRepo, eventRepo, missionRepo, orderRepo, storage, tx, objectMapper,
                "test-secret", 300, 10);
        DroneBlackboxWriter writer = new DroneBlackboxWriter(logRepo, eventRepo, storage, objectMapper);
        var rules = TestOrderRules.of(ruleOverrides);

        AtomicReference<DroneFlightLog> savedLog = new AtomicReference<>();
        AtomicReference<List<DroneFlightLogEvent>> savedEvents = new AtomicReference<>(List.of());

        when(logRepo.findByDroneCodeAndSessionId(any(), any())).thenReturn(Optional.empty());
        when(logRepo.save(any())).thenAnswer(inv -> {
            DroneFlightLog row = inv.getArgument(0);
            if (row.getId() == null) {
                row.setId(99L);
            }
            savedLog.set(row);
            return row;
        });
        when(eventRepo.saveAll(any())).thenAnswer(inv -> {
            List<DroneFlightLogEvent> list = inv.getArgument(0);
            savedEvents.set(list);
            return list;
        });
        when(logRepo.findById(99L)).thenAnswer(inv -> Optional.ofNullable(savedLog.get()));
        when(eventRepo.findByFlightLogIdOrderByOccurredAtAscIdAsc(99L)).thenAnswer(inv -> savedEvents.get());

        DroneLiveTelemetryBlackboxService liveService = new DroneLiveTelemetryBlackboxService(
                logRepo, missionRepo, writer, rules);
        DroneDemoFlightLogService service = new DroneDemoFlightLogService(
                logRepo, orderRepo, telemetry, trackRecorder, flightLogService, writer, rules);
        ReflectionTestUtils.setField(service, "liveTelemetryBlackbox", liveService);
        return new Fixture(service, liveService, flightLogService, logRepo, telemetry, trackRecorder, savedLog, savedEvents);
    }

    @Test
    void incidentCreatesNineGroupDemoBlackboxWhenPiOffline() {
        Fixture f = newFixture(Map.of());
        when(f.trackRecorder.track(101L)).thenReturn(List.of(
                new DroneFlightTrackPointResponse(LocalDateTime.now().minusSeconds(10), "DEPARTED",
                        10.897767, 106.397321, 25.0, 0.0, 8.2, 89, "DRONE-S550-07", "DRONE_SIMULATED"),
                new DroneFlightTrackPointResponse(LocalDateTime.now(), "EN_ROUTE",
                        10.899140, 106.397310, 28.0, 0.0, 9.1, 86, "DRONE-S550-07", "DRONE_SIMULATED")));

        DroneParcelIncident incident = new DroneParcelIncident();
        incident.setId(15L);
        incident.setIncidentCode("DPI-341");
        incident.setOrderId(101L);
        incident.setMissionId(55L);
        incident.setDroneCode("DRONE-S550-07");
        incident.setDropLatitude(10.899140);
        incident.setDropLongitude(106.397310);
        incident.setReason("Mất lực nâng giữa tuyến");

        DroneMission mission = new DroneMission();
        mission.setId(55L);
        mission.setOrderId(101L);
        mission.setDroneCode("DRONE-S550-07");

        LockerOrder order = new LockerOrder();
        order.setId(101L);
        order.setOrderCode("ORD-20261217-7AFOM5");

        f.service.recordForIncidentIfOffline(incident, mission, order);

        DroneFlightLog saved = f.savedLog.get();
        assertNotNull(saved);
        assertEquals("DROP_REPORTED", saved.getEndReason());
        assertEquals(0, saved.getRecorderVersion());
        assertTrue(saved.getSessionId().startsWith("demo-"));
        assertTrue(saved.getCriticalCount() >= 1);

        List<DroneFlightLogViews.TrackPoint> track = f.flightLogService.track(99L);
        assertFalse(track.isEmpty());
        DroneFlightLogViews.TrackPoint first = track.get(0);
        assertNotNull(first.airspeedMs());
        assertNotNull(first.rollDeg());
        assertNotNull(first.motorPwms());
        assertNotNull(first.motorRpms());
        assertNotNull(first.voltageV());
        assertNotNull(first.rcChannels());
        assertNotNull(first.gyroX());
        assertNotNull(first.accelZ());
        assertNotNull(first.pressureHpa());
        assertEquals("DEMO", first.dataSource());
    }

    @Test
    void skipsDemoWhenRealPiIsOnlineForDroneS55007() {
        Fixture f = newFixture(Map.of());
        f.telemetry.accept("DRONE-S550-07", new DroneTelemetryFrame(
                1, "DRONE-S550-07", 1L, java.time.Instant.now().toString(),
                null, null, null, null, null, null, null), System.currentTimeMillis());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> f.service.generateDemoForAdmin("DRONE-S550-07", null, true));
        assertEquals("REAL_DRONE_CONNECTED", ex.getCode());
        verify(f.logRepo, never()).save(any());
    }

    @Test
    void respectsDisabledDemoAutoRecordSetting() {
        Fixture f = newFixture(Map.of("app.drone.blackbox.demo-auto-record-enabled", false));
        DroneMission mission = new DroneMission();
        mission.setId(88L);
        mission.setOrderId(202L);
        mission.setDroneCode("DRONE-S550-07");

        f.service.recordForCompletedDemoFlightIfOffline(null, mission);
        verify(f.logRepo, never()).save(any());
    }

    @Test
    void liveTelemetrySnapshotsRecordAtConfigurableIntervalAndFlushRealFallbackOnIncident() {
        Fixture f = newFixture(Map.of(
                "app.drone.blackbox.telemetry-snapshot-interval-seconds", 3,
                "app.drone.blackbox.impact-threshold-ms2", 34.3));

        long t0 = 1_797_490_000_000L;
        DroneTelemetryFrame.Blackbox normalBb = new DroneTelemetryFrame.Blackbox(
                8.8, 0.9, 5.2, -4.1, List.of(1520, 1525, 1515, 1518), List.of(6100, 6110, 6090, 6105),
                42.0, "OK", List.of(1500, 1500, 1620, 1500), 92, 0.05, -0.02, 0.01,
                0.5, 0.2, -9.81, 1012.5, 31.2);
        // t0: sampled
        f.liveService.onTelemetry("DRONE-S550-07", frameAt(t0, true, 10.8977, 106.3973, normalBb));
        // t0 + 1s: within 3s configurable window & no anomaly -> skipped
        f.liveService.onTelemetry("DRONE-S550-07", frameAt(t0 + 1000L, true, 10.8979, 106.3973, normalBb));
        // t0 + 3s: meets 3s interval -> sampled
        f.liveService.onTelemetry("DRONE-S550-07", frameAt(t0 + 3000L, true, 10.8982, 106.3973, normalBb));
        // t0 + 4s: high-G impact anomaly (> 34.3 m/s²) -> immediately sampled + flagged IMPACT_DETECTED
        DroneTelemetryFrame.Blackbox impactBb = new DroneTelemetryFrame.Blackbox(
                11.2, 1.1, 12.0, -9.0, List.of(1880, 1890, 1875, 1885), List.of(7200, 7250, 7180, 7210),
                46.5, "OK", List.of(1500, 1500, 1700, 1500), 90, 2.4, -1.8, 0.4,
                28.0, 22.0, -15.0, 1012.1, 31.5);
        f.liveService.onTelemetry("DRONE-S550-07", frameAt(t0 + 4000L, true, 10.8991, 106.3973, impactBb));

        DroneParcelIncident incident = new DroneParcelIncident();
        incident.setId(77L);
        incident.setIncidentCode("DPI-77");
        incident.setOrderId(303L);
        incident.setMissionId(66L);
        incident.setDroneCode("DRONE-S550-07");

        DroneMission mission = new DroneMission();
        mission.setId(66L);
        mission.setOrderId(303L);
        mission.setDroneCode("DRONE-S550-07");

        LockerOrder order = new LockerOrder();
        order.setId(303L);
        order.setOrderCode("ORD-LIVE-77");

        f.service.recordForIncidentIfOffline(incident, mission, order);

        DroneFlightLog saved = f.savedLog.get();
        assertNotNull(saved);
        assertTrue(saved.getSessionId().startsWith("live-"));
        assertEquals(3, saved.getTrackPoints());
        assertTrue(saved.getCriticalCount() >= 1);

        List<DroneFlightLogViews.TrackPoint> track = f.flightLogService.track(99L);
        assertEquals(3, track.size());
        assertEquals("REAL_DRONE", track.get(0).dataSource());
        assertEquals(List.of(1520, 1525, 1515, 1518), track.get(0).motorPwms());
        assertEquals(46.5, track.get(2).escTempC());
    }

    private static DroneTelemetryFrame frameAt(
            long epochMs, boolean armed, double lat, double lng, DroneTelemetryFrame.Blackbox bb) {
        return new DroneTelemetryFrame(
                1,
                "DRONE-S550-07",
                epochMs,
                java.time.Instant.ofEpochMilli(epochMs).toString(),
                new DroneTelemetryFrame.Link("connected", 100L),
                new DroneTelemetryFrame.Position(lat, lng, 28.0, 90.0, 100L, false),
                new DroneTelemetryFrame.Gps(3, 14, 100L, false),
                new DroneTelemetryFrame.Battery(82, 15.8, 21.0, 100L, false, "AUTOPILOT"),
                new DroneTelemetryFrame.Velocity(8.5, 0.2, 100L, false),
                new DroneTelemetryFrame.Flight("AUTO", armed, "ACTIVE", 100L, false),
                new DroneTelemetryFrame.Landed("IN_AIR", 100L, false),
                null,
                bb);
    }

    private record Fixture(
            DroneDemoFlightLogService service,
            DroneLiveTelemetryBlackboxService liveService,
            DroneFlightLogService flightLogService,
            DroneFlightLogRepository logRepo,
            DroneTelemetryRegistry telemetry,
            DroneFlightTrackRecorder trackRecorder,
            AtomicReference<DroneFlightLog> savedLog,
            AtomicReference<List<DroneFlightLogEvent>> savedEvents) {
    }
}
