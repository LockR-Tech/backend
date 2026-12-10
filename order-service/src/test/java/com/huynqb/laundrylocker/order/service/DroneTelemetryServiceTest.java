package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.order.client.DronePositionClient;
import com.huynqb.laundrylocker.order.client.LockerDroneClient;
import com.huynqb.laundrylocker.order.dto.DronePositionUpdate;
import com.huynqb.laundrylocker.order.dto.DroneTelemetryFrame;
import com.huynqb.laundrylocker.order.dto.DroneTelemetryReport;
import com.huynqb.laundrylocker.order.dto.admin.LockerInfo;
import com.huynqb.laundrylocker.order.model.DroneMission;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.repository.DroneMissionRepository;
import com.huynqb.laundrylocker.order.repository.LockerOrderRepository;
import com.huynqb.laundrylocker.order.service.AdminReferenceResolver.Lookup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class DroneTelemetryServiceTest {

    private static final String DRONE = "DRONE-S550-01";
    /// Tủ gửi và tủ nhận cách nhau khoảng 1,1 km theo hướng bắc.
    private static final double[] SOURCE = {10.8400, 106.8100};
    private static final double[] DESTINATION = {10.8500, 106.8100};

    @Mock
    private DroneMissionRepository missionRepository;
    @Mock
    private LockerOrderRepository orderRepository;
    @Mock
    private DroneMissionProgressService progressService;
    @Mock
    private AdminReferenceResolver references;
    @Mock
    private DronePositionClient positionClient;
    @Mock
    private LockerDroneClient lockerDroneClient;
    @Mock
    private DroneFlightTrackRecorder trackRecorder;

    private DroneTelemetryService service;
    private LockerOrder order;
    private DroneMission mission;
    private long clock = Instant.now().toEpochMilli();

    @BeforeEach
    void setUp() {
        service = new DroneTelemetryService(
                missionRepository, orderRepository, progressService, references, positionClient, lockerDroneClient,
                new DroneTelemetryRegistry(15), new TransactionTemplate(mock(PlatformTransactionManager.class)),
                com.huynqb.laundrylocker.order.settings.TestOrderRules.defaults(), trackRecorder);
        order = new LockerOrder();
        order.setId(21L);
        order.setType("DRONE_DELIVERY");
        order.setFulfillmentMode("STANDARD");
        order.setSourceLockerId(1L);
        order.setDestinationLockerId(5L);
        mission = new DroneMission();
        mission.setOrderId(21L);
        mission.setDroneCode(DRONE);
        mission.setSourceLockerId(1L);

        lenient().when(missionRepository.findFirstByDroneCodeAndStatusInOrderByIdDesc(eq(DRONE), anyList()))
                .thenAnswer(call -> DroneMissionProgressService.IN_FLIGHT_STAGES.contains(mission.getStatus())
                        ? Optional.of(mission) : Optional.empty());
        lenient().when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission));
        lenient().when(orderRepository.findById(21L)).thenReturn(Optional.of(order));
        lenient().when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order));
        lenient().when(references.lockers(any())).thenAnswer(call -> Lookup.of(Map.of(
                1L, locker(1L, SOURCE), 5L, locker(5L, DESTINATION))));
        // Bản thật đổi trạng thái mission; ở đây chỉ cần chặng nhích lên để vòng lặp dừng đúng chỗ.
        lenient().doAnswer(call -> {
            DroneMission target = call.getArgument(1);
            target.setStatus(DroneMissionProgressService.nextStage(target.getStatus()));
            return null;
        }).when(progressService).advance(any(), any(), any(), any());
    }

    @Test
    void takeoffMovesAStandardMissionFromLaunchingToDeparted() {
        mission.setStatus("LAUNCHING");

        service.ingest(DRONE, frame("IN_AIR", SOURCE[0], SOURCE[1], 3, 0.5, 14.8));

        assertEquals("DEPARTED", mission.getStatus());
        verify(progressService).advance(eq(order), eq(mission), isNull(), any());
    }

    @Test
    void everyInFlightPositionIsKeptInTheFlightTrack() {
        mission.setStatus("DEPARTED");
        mission.setId(9L);

        service.ingest(DRONE, frame("IN_AIR", 10.8450, 106.8100, 3, 8.0, 14.8));

        ArgumentCaptor<DroneFlightTrackRecorder.Point> point = ArgumentCaptor.forClass(DroneFlightTrackRecorder.Point.class);
        verify(trackRecorder).record(point.capture());
        assertEquals(21L, point.getValue().orderId());
        assertEquals(9L, point.getValue().missionId());
        assertEquals("EN_ROUTE", point.getValue().stage());
        assertEquals(10.8450, point.getValue().latitude());
        assertEquals(106.8100, point.getValue().longitude());
        assertEquals(DroneFlightTrackRecorder.DRONE, point.getValue().source());
    }

    @Test
    void positionsOutsideAFlightAreNotTracked() {
        mission.setStatus("DEPOSITED");

        service.ingest(DRONE, frame("ON_GROUND", 10.8499, 106.8100, 3, 0.0, 14.8));

        verify(trackRecorder, never()).record(any());
    }

    @Test
    void sittingOnThePadArmedDoesNotCountAsDeparted() {
        mission.setStatus("LAUNCHING");

        service.ingest(DRONE, frame("ON_GROUND", SOURCE[0], SOURCE[1], 3, 0.0, 14.8));

        assertEquals("LAUNCHING", mission.getStatus());
        verify(progressService, never()).advance(any(), any(), any(), any());
    }

    @Test
    void stagesFollowThePositionAlongTheRoute() {
        mission.setStatus("DEPARTED");

        service.ingest(DRONE, frame("IN_AIR", 10.8405, 106.8100, 3, 8.0, 14.8));   // ~55 m khỏi tủ gửi
        assertEquals("EN_ROUTE", mission.getStatus());

        service.ingest(DRONE, frame("IN_AIR", 10.8450, 106.8100, 3, 8.0, 14.8));   // giữa đường
        assertEquals("EN_ROUTE", mission.getStatus());

        service.ingest(DRONE, frame("IN_AIR", 10.8490, 106.8100, 3, 8.0, 14.8));   // ~110 m tới tủ nhận
        assertEquals("APPROACHING", mission.getStatus());

        service.ingest(DRONE, frame("LANDING", 10.8499, 106.8100, 3, 0.5, 14.8));  // đang hạ, chưa chạm đất
        assertEquals("APPROACHING", mission.getStatus());

        // F1-G24 — bán kính "đáp đúng tủ" mặc định 3 m: đáp lệch ~11 m chưa tính là đã tới (trước đây 30 m thì có).
        service.ingest(DRONE, frame("ON_GROUND", 10.8499, 106.8100, 3, 0.0, 14.8));
        assertEquals("APPROACHING", mission.getStatus());

        service.ingest(DRONE, frame("ON_GROUND", 10.84999, 106.8100, 3, 0.0, 14.8));   // ~1 m
        assertEquals("ARRIVED", mission.getStatus());
    }

    @Test
    void depositIsNeverConfirmedByTelemetry() {
        mission.setStatus("ARRIVED");

        service.ingest(DRONE, frame("ON_GROUND", DESTINATION[0], DESTINATION[1], 3, 0.0, 14.8));

        assertEquals("ARRIVED", mission.getStatus());
        verify(progressService, never()).advance(any(), any(), any(), any());
    }

    @Test
    void landingAwayFromTheDestinationDoesNotArrive() {
        mission.setStatus("APPROACHING");

        service.ingest(DRONE, frame("ON_GROUND", 10.8450, 106.8100, 3, 0.0, 14.8));

        assertEquals("APPROACHING", mission.getStatus());
    }

    @Test
    void withoutAGpsFixOnlyTakeoffIsDetected() {
        mission.setStatus("DEPARTED");

        service.ingest(DRONE, frame("IN_AIR", 10.8490, 106.8100, 1, 8.0, 14.8));

        assertEquals("DEPARTED", mission.getStatus());
        verify(positionClient, never()).publish(any(), any());
    }

    @Test
    void demoMissionsAreLeftToTheSimulator() {
        mission.setStatus("LAUNCHING");
        order.setFulfillmentMode("DEMO");

        service.ingest(DRONE, frame("IN_AIR", SOURCE[0], SOURCE[1], 3, 0.5, 14.8));

        assertEquals("LAUNCHING", mission.getStatus());
        verify(positionClient, never()).publish(any(), any());
    }

    @Test
    void publishesTheRealPositionWithAnEtaFromDistanceAndSpeed() {
        mission.setStatus("EN_ROUTE");

        service.ingest(DRONE, frame("IN_AIR", 10.8450, 106.8100, 3, 5.0, 14.8));

        ArgumentCaptor<DronePositionUpdate> position = ArgumentCaptor.forClass(DronePositionUpdate.class);
        verify(positionClient).publish(eq(21L), position.capture());
        assertEquals("en_route", position.getValue().status());
        assertEquals(10.8450, position.getValue().lat());
        assertEquals(76, position.getValue().battery());
        // ~556 m còn lại ở 5 m/s ≈ 111 giây ⇒ làm tròn lên 2 phút.
        assertEquals(2, position.getValue().etaMinutes());
    }

    @Test
    void realBatteryIsSyncedToTheFleetButUsbPowerIsIgnored() {
        mission.setStatus("READY_TO_LAUNCH");

        service.ingest(DRONE, frame("ON_GROUND", SOURCE[0], SOURCE[1], 3, 0.0, 0.0));
        verify(lockerDroneClient, times(1)).reportTelemetry(argThat(r -> DRONE.equals(r.code()) && r.batteryPercent() == null));

        clock += 1_000;
        DroneTelemetryFrame disconnectedPi = new DroneTelemetryFrame(
                1, DRONE, clock, Instant.ofEpochMilli(clock).toString(),
                new DroneTelemetryFrame.Link("disconnected", null),
                new DroneTelemetryFrame.Position(null, null, null, null, null, true),
                new DroneTelemetryFrame.Gps(null, null, null, true),
                new DroneTelemetryFrame.Battery(null, null, null, null, true),
                new DroneTelemetryFrame.Velocity(null, null, null, true),
                new DroneTelemetryFrame.Flight(null, null, null, null, true),
                new DroneTelemetryFrame.Landed(null, null, true),
                new DroneTelemetryFrame.PiInfo("88:A2:9E:D9:FD:67", "10.3.78.45", "v1.0.0", "http://10.3.78.45:8080/stream.mjpg", "LIVE"));
        service.ingest(DRONE, disconnectedPi);
        verify(lockerDroneClient, times(1)).reportTelemetry(argThat(r -> DRONE.equals(r.code()) && "disconnected".equals(r.mavlinkStatus())));

        service.ingest(DRONE, frame("ON_GROUND", SOURCE[0], SOURCE[1], 3, 0.0, 14.8));
        verify(lockerDroneClient, times(1)).reportTelemetry(argThat(r -> DRONE.equals(r.code()) && Integer.valueOf(76).equals(r.batteryPercent())));
    }

    /// F1-G25 — drone đứng yên ở trạm (không có chuyến) vẫn báo vị trí, tốc độ, pin ước tính theo điện áp; không gửi độ cao.
    @Test
    void idleDroneReportsPositionSpeedAndEstimatedBattery() {
        mission.setStatus("READY_TO_LAUNCH");
        clock += 1_000;
        DroneTelemetryFrame idle = new DroneTelemetryFrame(
                1, DRONE, clock, Instant.ofEpochMilli(clock).toString(),
                new DroneTelemetryFrame.Link("connected", 300L),
                new DroneTelemetryFrame.Position(SOURCE[0], SOURCE[1], 0.1, 90.0, 100L, false),
                new DroneTelemetryFrame.Gps(3, 12, 100L, false),
                new DroneTelemetryFrame.Battery(50, 15.36, 0.4, 100L, false, "VOLTAGE_ESTIMATE"),
                new DroneTelemetryFrame.Velocity(0.2, 0.0, 100L, false),
                new DroneTelemetryFrame.Flight("STABILIZE", false, "STANDBY", 300L, false),
                new DroneTelemetryFrame.Landed("ON_GROUND", 100L, false));

        service.ingest(DRONE, idle);

        verify(lockerDroneClient).reportTelemetry(argThat(r -> DRONE.equals(r.code())
                && Integer.valueOf(50).equals(r.batteryPercent())
                && "VOLTAGE_ESTIMATE".equals(r.batteryPercentSource())
                && Double.valueOf(SOURCE[0]).equals(r.latitude())
                && Double.valueOf(SOURCE[1]).equals(r.longitude())
                && Double.valueOf(0.2).equals(r.groundSpeedMs())));
    }

    @Test
    void withoutA3dFixThePositionIsNotReported() {
        mission.setStatus("READY_TO_LAUNCH");

        service.ingest(DRONE, frame("ON_GROUND", SOURCE[0], SOURCE[1], 2, 0.0, 15.0));

        // GPS mới khoá 2D: toạ độ chưa tin được ⇒ không ghi đè vị trí cũ. Pi bản cũ không gửi percentSource ⇒ null.
        verify(lockerDroneClient).reportTelemetry(argThat(r -> r.latitude() == null && r.longitude() == null
                && Integer.valueOf(76).equals(r.batteryPercent()) && r.batteryPercentSource() == null));
    }

    @Test
    void publicCameraTunnelUrlIsPreferredWhenSyncingToLockerService() {
        clock += 1_000;
        DroneTelemetryFrame withTunnel = new DroneTelemetryFrame(
                1, DRONE, clock, Instant.ofEpochMilli(clock).toString(),
                new DroneTelemetryFrame.Link("disconnected", null),
                new DroneTelemetryFrame.Position(null, null, null, null, null, true),
                new DroneTelemetryFrame.Gps(null, null, null, true),
                new DroneTelemetryFrame.Battery(null, null, null, null, true),
                new DroneTelemetryFrame.Velocity(null, null, null, true),
                new DroneTelemetryFrame.Flight(null, null, null, null, true),
                new DroneTelemetryFrame.Landed(null, null, true),
                new DroneTelemetryFrame.PiInfo(
                        "88:A2:9E:D9:FD:67",
                        "192.168.0.178",
                        "v1.0.0",
                        "http://192.168.0.178:8080/stream.mjpg",
                        "LIVE",
                        "https://quick-cam-test.trycloudflare.com/stream.mjpg"));

        service.ingest(DRONE, withTunnel);

        verify(lockerDroneClient, times(1)).reportTelemetry(argThat(r ->
                DRONE.equals(r.code())
                        && "https://quick-cam-test.trycloudflare.com/stream.mjpg".equals(r.cameraStreamUrl())));
    }

    @Test
    void anOlderFrameArrivingLateIsDropped() {
        mission.setStatus("LAUNCHING");
        DroneTelemetryFrame airborne = frame("IN_AIR", SOURCE[0], SOURCE[1], 3, 0.5, 14.8);
        clock -= 5_000;
        DroneTelemetryFrame older = frame("ON_GROUND", SOURCE[0], SOURCE[1], 3, 0.0, 14.8);

        service.ingest(DRONE, airborne);
        service.ingest(DRONE, older);

        // Bản tin cũ bị bỏ trước khi đụng tới database.
        verify(missionRepository, times(1)).findFirstByDroneCodeAndStatusInOrderByIdDesc(eq(DRONE), anyList());
        assertEquals("DEPARTED", mission.getStatus());
    }

    private DroneTelemetryFrame frame(
            String landedState, double lat, double lng, int gpsFix, double speed, double voltage) {
        clock += 1_000;
        return new DroneTelemetryFrame(
                1, DRONE, clock, Instant.ofEpochMilli(clock).toString(),
                new DroneTelemetryFrame.Link("connected", 300L),
                new DroneTelemetryFrame.Position(lat, lng, 20.0, 0.0, 100L, false),
                new DroneTelemetryFrame.Gps(gpsFix, 14, 100L, false),
                new DroneTelemetryFrame.Battery(76, voltage, 12.5, 100L, false),
                new DroneTelemetryFrame.Velocity(speed, 0.0, 100L, false),
                new DroneTelemetryFrame.Flight("AUTO", true, "ACTIVE", 300L, false),
                new DroneTelemetryFrame.Landed(landedState, 100L, false));
    }

    private static LockerInfo locker(Long id, double[] at) {
        return new LockerInfo(id, 1L, "LK-" + id, "Locker " + id, "ACTIVE", "addr", at[0], at[1], true, null, 8, 4);
    }
}
