package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.common.dto.NotificationRequest;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.order.client.LockerDroneClient;
import com.huynqb.laundrylocker.order.client.NotificationClient;
import com.huynqb.laundrylocker.order.dto.DroneStatusTransitionRequest;
import com.huynqb.laundrylocker.order.dto.DroneTelemetryFrame;
import com.huynqb.laundrylocker.order.dto.DroneUnitDto;
import com.huynqb.laundrylocker.order.dto.admin.LockerInfo;
import com.huynqb.laundrylocker.order.model.DroneMission;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.model.OrderStatusHistory;
import com.huynqb.laundrylocker.order.repository.DroneMissionRepository;
import com.huynqb.laundrylocker.order.repository.LockerOrderRepository;
import com.huynqb.laundrylocker.order.repository.OrderStatusHistoryRepository;
import com.huynqb.laundrylocker.order.settings.TestOrderRules;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/// F1-G19 — drone bay về trạm nhà sau khi thả hàng và được xác nhận đã về.
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DroneReturnFlightServiceTest {

    private static final long ORDER_ID = 21L;
    private static final long DRONE_ID = 9L;
    private static final long STATION_ID = 3L;
    private static final long TECHNICIAN_ID = 77L;
    private static final long STATION_TECHNICIAN_ID = 55L;

    @Mock private DroneMissionRepository missionRepository;
    @Mock private LockerOrderRepository orderRepository;
    @Mock private OrderStatusHistoryRepository historyRepository;
    @Mock private LockerDroneClient lockerDroneClient;
    @Mock private NotificationClient notificationClient;
    @Mock private AdminReferenceResolver references;
    @Mock private PlatformTransactionManager transactionManager;

    private LockerOrder order;
    private DroneMission mission;
    private DroneReturnFlightService service;

    @BeforeEach
    void setUp() {
        service = service(Map.of());
        order = new LockerOrder();
        order.setId(ORDER_ID);
        order.setType("DRONE_DELIVERY");
        order.setOrderCode("ORD-21");
        order.setStatus("READY_FOR_PICKUP");
        order.setDeliveryStage("PARCEL_IN_LOCKER");
        order.setFulfillmentMode("STANDARD");
        mission = new DroneMission();
        mission.setId(1L);
        mission.setOrderId(ORDER_ID);
        mission.setDroneUnitId(DRONE_ID);
        mission.setDroneCode("DRN-01");
        mission.setSourceLockerId(STATION_ID);
        mission.setAssignedByUserId(TECHNICIAN_ID);
        when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.of(order));
        when(missionRepository.findByOrderIdForUpdate(ORDER_ID)).thenReturn(Optional.of(mission));
        when(missionRepository.save(any(DroneMission.class))).thenAnswer(inv -> inv.getArgument(0));
        when(references.lockers(anyCollection())).thenReturn(new AdminReferenceResolver.Lookup<>(
                Map.of(STATION_ID, new LockerInfo(STATION_ID, 1L, "TU01", "Tủ FPT", "ACTIVE", "FPT",
                        10.8411, 106.8098, true, "7", "READY", 12, 4)), true));
        drone("RETURNING");
        when(lockerDroneClient.transitionDroneStatus(eq(DRONE_ID), any()))
                .thenAnswer(inv -> ApiResponse.ok("OK", "ok", new DroneUnitDto(DRONE_ID, STATION_ID, "DRN-01",
                        ((DroneStatusTransitionRequest) inv.getArgument(1)).status(), 50, true)));
    }

    private DroneReturnFlightService service(Map<String, ?> settings) {
        return new DroneReturnFlightService(missionRepository, orderRepository, historyRepository, lockerDroneClient,
                notificationClient, references, TestOrderRules.of(settings),
                new TransactionTemplate(transactionManager));
    }

    private void drone(String status) {
        when(lockerDroneClient.getDroneUnit(DRONE_ID))
                .thenReturn(ApiResponse.ok("OK", "ok", new DroneUnitDto(DRONE_ID, STATION_ID, "DRN-01", status, 50, true)));
    }

    /// Trạm về có KTV tủ phụ trách (F1-G23).
    private void stationTechnician(Long technicianId) {
        when(references.lockers(anyCollection())).thenReturn(new AdminReferenceResolver.Lookup<>(
                Map.of(STATION_ID, new LockerInfo(STATION_ID, 1L, "TU01", "Tủ FPT", "ACTIVE", "FPT",
                        10.8411, 106.8098, true, "7", "READY", 12, 4, technicianId, true, null)), true));
    }

    private void returning(LocalDateTime startedAt) {
        mission.setReturnStatus(DroneReturnFlightService.RETURNING);
        mission.setReturnStationId(STATION_ID);
        mission.setReturnStartedAt(startedAt);
    }

    @Test
    void parcelInLockerStartsReturnFlightToHomeStationAndTellsTechnician() {
        drone("IN_FLIGHT");

        service.start(order, mission);

        assertEquals("RETURNING", mission.getReturnStatus());
        assertEquals(STATION_ID, mission.getReturnStationId());
        assertNotNull(mission.getReturnStartedAt());
        verify(lockerDroneClient).transitionDroneStatus(DRONE_ID,
                new DroneStatusTransitionRequest("IN_FLIGHT", "RETURNING", null));
        ArgumentCaptor<OrderStatusHistory> history = ArgumentCaptor.forClass(OrderStatusHistory.class);
        verify(historyRepository).save(history.capture());
        // Chặng đơn không đổi; chặng đích riêng để không lẫn với dòng "đã gửi mã nhận hàng" (F1-G21).
        assertEquals("PARCEL_IN_LOCKER", history.getValue().getOldStatus());
        assertEquals(DroneReturnFlightService.HISTORY_STAGE, history.getValue().getNewStatus());
        assertTrue(history.getValue().getNote().contains("Tủ FPT"));
        ArgumentCaptor<NotificationRequest> notice = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(notificationClient).requestNotification(notice.capture());
        assertEquals(TECHNICIAN_ID, notice.getValue().userId());
        // F1-G22 — loại riêng để hộp thư KTV drone không lọc mất.
        assertEquals("DRONE_RETURN_FLIGHT", notice.getValue().type());
    }

    @Test
    void startStillRecordsReturnWhenLockerServiceIsDown() {
        when(lockerDroneClient.transitionDroneStatus(eq(DRONE_ID), any())).thenThrow(new RuntimeException("down"));

        service.start(order, mission);

        assertEquals("RETURNING", mission.getReturnStatus());
    }

    @Test
    void startIsIdempotent() {
        returning(LocalDateTime.now());

        service.start(order, mission);

        verify(lockerDroneClient, never()).transitionDroneStatus(eq(DRONE_ID), any());
    }

    @Test
    void technicianConfirmsWithBatteryAndDroneBecomesIdle() {
        returning(LocalDateTime.now().minusMinutes(5));

        service.confirmByTechnician(ORDER_ID, TECHNICIAN_ID, 64, "  Đáp êm  ");

        assertEquals("RETURNED", mission.getReturnStatus());
        assertEquals("TECHNICIAN", mission.getReturnConfirmSource());
        assertEquals(TECHNICIAN_ID, mission.getReturnedByUserId());
        assertEquals(64, mission.getReturnBatteryPercent());
        assertEquals("Đáp êm", mission.getReturnNote());
        assertNotNull(mission.getReturnedAt());
        verify(lockerDroneClient).transitionDroneStatus(DRONE_ID,
                new DroneStatusTransitionRequest("RETURNING", "IDLE", null, true, TECHNICIAN_ID, 64));
        // KTV tự bấm thì không cần báo lại chính họ.
        verify(notificationClient, never()).requestNotification(any());
    }

    @Test
    void lowBatteryOnReturnSendsDroneToCharging() {
        returning(LocalDateTime.now());

        service.confirmByTechnician(ORDER_ID, TECHNICIAN_ID, 20, null);

        verify(lockerDroneClient).transitionDroneStatus(DRONE_ID,
                new DroneStatusTransitionRequest("RETURNING", "CHARGING", null, true, TECHNICIAN_ID, 20));
    }

    @Test
    void onlyTheLaunchingTechnicianCanConfirm() {
        returning(LocalDateTime.now());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.confirmByTechnician(ORDER_ID, 99L, 60, null));

        assertEquals("DRONE_MISSION_NOT_ASSIGNED_TO_USER", ex.getCode());
        assertEquals("RETURNING", mission.getReturnStatus());
    }

    @Test
    void stationLockerTechnicianConfirmsAndLaunchingTechnicianIsNotified() {
        stationTechnician(STATION_TECHNICIAN_ID);
        returning(LocalDateTime.now().minusMinutes(4));

        service.confirmByStationTechnician(ORDER_ID, STATION_TECHNICIAN_ID, 70, "Thấy drone đáp ở bãi");

        assertEquals("RETURNED", mission.getReturnStatus());
        assertEquals("STATION_TECHNICIAN", mission.getReturnConfirmSource());
        assertEquals(STATION_TECHNICIAN_ID, mission.getReturnedByUserId());
        assertEquals(70, mission.getReturnBatteryPercent());
        verify(lockerDroneClient).transitionDroneStatus(DRONE_ID,
                new DroneStatusTransitionRequest("RETURNING", "IDLE", null, true, STATION_TECHNICIAN_ID, 70));
        ArgumentCaptor<OrderStatusHistory> history = ArgumentCaptor.forClass(OrderStatusHistory.class);
        verify(historyRepository).save(history.capture());
        assertTrue(history.getValue().getNote().contains("KTV tủ ở trạm xác nhận"));
        ArgumentCaptor<NotificationRequest> notice = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(notificationClient).requestNotification(notice.capture());
        assertEquals(TECHNICIAN_ID, notice.getValue().userId());
        assertEquals("DRONE_RETURN_FLIGHT", notice.getValue().type());
    }

    @Test
    void lockerTechnicianOfAnotherStationCannotConfirm() {
        stationTechnician(STATION_TECHNICIAN_ID);
        returning(LocalDateTime.now());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.confirmByStationTechnician(ORDER_ID, 99L, 60, null));

        assertEquals("DRONE_RETURN_NOT_STATION_TECHNICIAN", ex.getCode());
        assertEquals("RETURNING", mission.getReturnStatus());
    }

    @Test
    void stationWithoutLockerTechnicianCannotBeConfirmedFromTheLockerApp() {
        returning(LocalDateTime.now());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.confirmByStationTechnician(ORDER_ID, STATION_TECHNICIAN_ID, 60, null));

        assertEquals("DRONE_RETURN_NOT_STATION_TECHNICIAN", ex.getCode());
    }

    @Test
    void startAlsoTellsTheStationLockerTechnician() {
        stationTechnician(STATION_TECHNICIAN_ID);
        drone("IN_FLIGHT");

        service.start(order, mission);

        ArgumentCaptor<NotificationRequest> notice = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(notificationClient, org.mockito.Mockito.times(2)).requestNotification(notice.capture());
        NotificationRequest toStation = notice.getAllValues().stream()
                .filter(n -> n.userId().equals(STATION_TECHNICIAN_ID)).findFirst().orElseThrow();
        assertEquals("DRONE_RETURN_STATION", toStation.type());
        assertTrue(toStation.message().contains("Drone đã về trạm"));
    }

    @Test
    void stationTechnicianWhoLaunchedTheFlightIsNotToldTwice() {
        stationTechnician(TECHNICIAN_ID);
        drone("IN_FLIGHT");

        service.start(order, mission);

        verify(notificationClient).requestNotification(any());
    }

    @Test
    void overdueReturnAlsoAlertsTheStationLockerTechnician() {
        stationTechnician(STATION_TECHNICIAN_ID);
        returning(LocalDateTime.now().minusMinutes(31));
        when(missionRepository.findByReturnStatusIn(any())).thenReturn(List.of(mission));

        service.sweep(LocalDateTime.now());

        ArgumentCaptor<NotificationRequest> notice = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(notificationClient, atLeastOnce()).requestNotification(notice.capture());
        assertTrue(notice.getAllValues().stream().anyMatch(n -> n.userId().equals(STATION_TECHNICIAN_ID)
                && "DRONE_RETURN_STATION".equals(n.type())));
    }

    @Test
    void stationListShowsOnlyDronesReturningToTheTechniciansStations() {
        stationTechnician(STATION_TECHNICIAN_ID);
        returning(LocalDateTime.now().minusMinutes(10));
        DroneMission elsewhere = new DroneMission();
        elsewhere.setOrderId(22L);
        elsewhere.setReturnStatus("RETURNING");
        elsewhere.setReturnStationId(404L);
        elsewhere.setReturnStartedAt(LocalDateTime.now());
        when(missionRepository.findByReturnStatusIn(any())).thenReturn(List.of(mission, elsewhere));
        when(orderRepository.findAllById(any())).thenReturn(List.of(order));
        when(references.users(any())).thenReturn(new AdminReferenceResolver.Lookup<>(Map.of(), true));

        var mine = service.pendingAtStationsOf(STATION_TECHNICIAN_ID);
        var others = service.pendingAtStationsOf(99L);

        assertEquals(1, mine.size());
        assertEquals(ORDER_ID, mine.get(0).orderId());
        assertEquals("ORD-21", mine.get(0).orderCode());
        assertEquals("DRN-01", mine.get(0).droneCode());
        assertEquals("Tủ FPT", mine.get(0).stationName());
        assertEquals("RETURNING", mine.get(0).status());
        assertEquals(mission.getReturnStartedAt().plusMinutes(30), mine.get(0).deadlineAt());
        assertTrue(others.isEmpty());
    }

    @Test
    void batteryIsRequired() {
        returning(LocalDateTime.now());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.confirmByTechnician(ORDER_ID, TECHNICIAN_ID, null, null));

        assertEquals("DRONE_RETURN_BATTERY_REQUIRED", ex.getCode());
    }

    /// F1-G26 — KTV không nhập pin: dùng pin Pi vừa đọc từ Pixhawk, pin thấp vẫn chuyển drone sang sạc.
    @Test
    void missingBatteryUsesLiveTelemetryFromThePi() {
        returning(LocalDateTime.now());
        DroneTelemetryRegistry registry = mock(DroneTelemetryRegistry.class);
        when(registry.liveBattery("DRN-01")).thenReturn(Optional.of(
                new DroneTelemetryRegistry.LiveBattery(18, "AUTOPILOT", System.currentTimeMillis())));
        service.setTelemetry(registry);

        service.confirmByTechnician(ORDER_ID, TECHNICIAN_ID, null, null);

        assertEquals(18, mission.getReturnBatteryPercent());
        verify(lockerDroneClient).transitionDroneStatus(DRONE_ID,
                new DroneStatusTransitionRequest("RETURNING", "CHARGING", null, true, TECHNICIAN_ID, 18));
    }

    /// F1-G26 — số KTV nhập vẫn thắng pin telemetry (KTV đọc trên drone khi Pixhawk báo sai).
    @Test
    void enteredBatteryWinsOverTelemetry() {
        returning(LocalDateTime.now());
        DroneTelemetryRegistry registry = mock(DroneTelemetryRegistry.class);
        when(registry.liveBattery("DRN-01")).thenReturn(Optional.of(
                new DroneTelemetryRegistry.LiveBattery(18, "AUTOPILOT", System.currentTimeMillis())));
        service.setTelemetry(registry);

        service.confirmByTechnician(ORDER_ID, TECHNICIAN_ID, 70, null);

        assertEquals(70, mission.getReturnBatteryPercent());
    }

    @Test
    void stationListCarriesLiveBattery() {
        stationTechnician(STATION_TECHNICIAN_ID);
        returning(LocalDateTime.now());
        when(missionRepository.findByReturnStatusIn(any())).thenReturn(List.of(mission));
        when(orderRepository.findAllById(any())).thenReturn(List.of(order));
        when(references.users(any())).thenReturn(new AdminReferenceResolver.Lookup<>(Map.of(), true));
        DroneTelemetryRegistry registry = mock(DroneTelemetryRegistry.class);
        when(registry.liveBattery("DRN-01")).thenReturn(Optional.of(
                new DroneTelemetryRegistry.LiveBattery(76, "VOLTAGE_ESTIMATE", System.currentTimeMillis())));
        service.setTelemetry(registry);

        var view = service.pendingAtStationsOf(STATION_TECHNICIAN_ID).get(0);

        assertEquals(76, view.liveBatteryPercent());
        assertEquals("VOLTAGE_ESTIMATE", view.liveBatterySource());
        assertNotNull(view.liveBatteryAt());
    }

    @Test
    void secondConfirmationIsRejected() {
        returning(LocalDateTime.now());
        service.confirmByTechnician(ORDER_ID, TECHNICIAN_ID, 60, null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.confirmByAdmin(ORDER_ID, 1L, 60, null));

        assertEquals("DRONE_RETURN_NOT_PENDING", ex.getCode());
    }

    @Test
    void adminConfirmsOnBehalfAndTechnicianIsNotified() {
        returning(LocalDateTime.now());

        service.confirmByAdmin(ORDER_ID, 1L, 80, "KTV hết ca");

        assertEquals("ADMIN", mission.getReturnConfirmSource());
        assertEquals(1L, mission.getReturnedByUserId());
        ArgumentCaptor<NotificationRequest> notice = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(notificationClient).requestNotification(notice.capture());
        assertEquals(TECHNICIAN_ID, notice.getValue().userId());
    }

    @Test
    void confirmationFailsWhenDroneStatusCannotBeUpdated() {
        returning(LocalDateTime.now());
        when(lockerDroneClient.transitionDroneStatus(eq(DRONE_ID), any())).thenThrow(new RuntimeException("down"));
        when(lockerDroneClient.getDroneUnit(DRONE_ID)).thenThrow(new RuntimeException("down"));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.confirmByTechnician(ORDER_ID, TECHNICIAN_ID, 60, null));

        assertEquals("DRONE_STATUS_SYNC_FAILED", ex.getCode());
        assertEquals("RETURNING", mission.getReturnStatus());
    }

    @Test
    void confirmationAcceptsDroneAlreadyMovedElsewhere() {
        returning(LocalDateTime.now());
        when(lockerDroneClient.transitionDroneStatus(eq(DRONE_ID), any())).thenThrow(new RuntimeException("409"));
        drone("FAULT");

        service.confirmByTechnician(ORDER_ID, TECHNICIAN_ID, 60, null);

        assertEquals("RETURNED", mission.getReturnStatus());
    }

    @Test
    void overdueReturnFaultsDroneWithIncidentAndAlerts() {
        returning(LocalDateTime.now().minusMinutes(31));
        when(missionRepository.findByReturnStatusIn(any())).thenReturn(List.of(mission));

        service.sweep(LocalDateTime.now());

        assertEquals("OVERDUE", mission.getReturnStatus());
        assertNotNull(mission.getReturnOverdueAt());
        ArgumentCaptor<DroneStatusTransitionRequest> request = ArgumentCaptor.forClass(DroneStatusTransitionRequest.class);
        verify(lockerDroneClient).transitionDroneStatus(eq(DRONE_ID), request.capture());
        assertEquals("RETURNING", request.getValue().expectedStatus());
        assertEquals("FAULT", request.getValue().status());
        assertTrue(request.getValue().createFaultReport());
        verify(notificationClient, atLeastOnce()).requestNotification(any());
    }

    @Test
    void notOverdueBeforeTimeoutAndNeverWhenTimeoutDisabled() {
        returning(LocalDateTime.now().minusMinutes(29));
        when(missionRepository.findByReturnStatusIn(any())).thenReturn(List.of(mission));
        service.sweep(LocalDateTime.now());
        assertEquals("RETURNING", mission.getReturnStatus());

        returning(LocalDateTime.now().minusDays(2));
        service(Map.of("app.order.drone-return-timeout-minutes", 0)).sweep(LocalDateTime.now());
        assertEquals("RETURNING", mission.getReturnStatus());
        verify(lockerDroneClient, never()).transitionDroneStatus(eq(DRONE_ID), any());
    }

    @Test
    void lateConfirmationAfterOverdueKeepsDroneFaulted() {
        returning(LocalDateTime.now().minusMinutes(40));
        mission.setReturnStatus(DroneReturnFlightService.OVERDUE);

        service.confirmByTechnician(ORDER_ID, TECHNICIAN_ID, 30, null);

        assertEquals("RETURNED", mission.getReturnStatus());
        verify(lockerDroneClient, never()).transitionDroneStatus(eq(DRONE_ID), any());
    }

    @Test
    void sweepClosesReturnWhenDroneWasMovedElsewhere() {
        returning(LocalDateTime.now().minusMinutes(3));
        drone("MAINTENANCE");
        when(missionRepository.findByReturnStatusIn(any())).thenReturn(List.of(mission));

        service.sweep(LocalDateTime.now());

        assertEquals("CLOSED", mission.getReturnStatus());
    }

    @Test
    void sweepRetriesMissedSwitchToReturning() {
        returning(LocalDateTime.now().minusMinutes(1));
        drone("IN_FLIGHT");
        when(missionRepository.findByReturnStatusIn(any())).thenReturn(List.of(mission));

        service.sweep(LocalDateTime.now());

        verify(lockerDroneClient).transitionDroneStatus(DRONE_ID,
                new DroneStatusTransitionRequest("IN_FLIGHT", "RETURNING", null));
        assertEquals("RETURNING", mission.getReturnStatus());
    }

    /// F1-G24 — đơn DEMO cũng phải có người bấm "Drone đã về trạm": bộ giả lập chỉ vẽ drone bay về, không tự xác nhận.
    @Test
    void demoOrderWaitsForTechnicianLikeRealOrder() {
        order.setFulfillmentMode("DEMO");
        when(missionRepository.findByReturnStatusIn(any())).thenReturn(List.of(mission));
        returning(LocalDateTime.now().minusMinutes(10));

        service.sweep(LocalDateTime.now());

        assertEquals("RETURNING", mission.getReturnStatus());
        assertNull(mission.getReturnConfirmSource());
        verify(lockerDroneClient, never()).transitionDroneStatus(eq(DRONE_ID), any());
        verify(historyRepository, never()).save(any());
    }

    /// F1-G24 — đơn DEMO quá 30 phút chưa ai bấm ⇒ drone FAULT kèm phiếu sự cố, như đơn thật.
    @Test
    void demoOrderOverdueFaultsDroneWithIncident() {
        order.setFulfillmentMode("DEMO");
        when(missionRepository.findByReturnStatusIn(any())).thenReturn(List.of(mission));
        returning(LocalDateTime.now().minusMinutes(31));

        service.sweep(LocalDateTime.now());

        assertEquals("OVERDUE", mission.getReturnStatus());
        ArgumentCaptor<DroneStatusTransitionRequest> request = ArgumentCaptor.forClass(DroneStatusTransitionRequest.class);
        verify(lockerDroneClient).transitionDroneStatus(eq(DRONE_ID), request.capture());
        assertEquals("FAULT", request.getValue().status());
        assertTrue(request.getValue().createFaultReport());
    }

    /// F1-G24 — KTV đã phóng chuyến xác nhận được đơn DEMO như đơn thật.
    @Test
    void technicianConfirmsDemoOrder() {
        order.setFulfillmentMode("DEMO");
        returning(LocalDateTime.now().minusMinutes(2));

        service.confirmByTechnician(ORDER_ID, TECHNICIAN_ID, 70, null);

        assertEquals("RETURNED", mission.getReturnStatus());
        assertEquals("TECHNICIAN", mission.getReturnConfirmSource());
        assertEquals(TECHNICIAN_ID, mission.getReturnedByUserId());
    }

    /// F1-G24 — thông báo lúc bắt đầu bay về của đơn DEMO không hứa hệ thống tự xác nhận.
    @Test
    void demoStartAsksTechnicianToConfirm() {
        order.setFulfillmentMode("DEMO");
        drone("IN_FLIGHT");

        service.start(order, mission);

        ArgumentCaptor<NotificationRequest> notice = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(notificationClient).requestNotification(notice.capture());
        assertTrue(notice.getValue().message().contains("Drone đã về trạm"));
        assertTrue(!notice.getValue().message().contains("tự xác nhận"));
    }

    /// Dữ liệu cũ (trước F1-G24) do bộ giả lập xác nhận: nhãn ghi rõ không có người bấm.
    @Test
    void simulatorSourceLabelSaysNobodyPressed() {
        assertTrue(DroneReturnFlightService.sourceLabel("SIMULATOR").contains("không phải KTV bấm"));
    }

    @Test
    void telemetryLandingAtStationConfirmsReturn() {
        returning(LocalDateTime.now());
        when(missionRepository.findFirstByDroneCodeAndReturnStatusInOrderByIdDesc(eq("DRN-01"), any()))
                .thenReturn(Optional.of(mission));

        service.onTelemetry("DRN-01", frame(10.84112, 106.80981, 55));

        assertEquals("RETURNED", mission.getReturnStatus());
        assertEquals("TELEMETRY", mission.getReturnConfirmSource());
        assertEquals(55, mission.getReturnBatteryPercent());
    }

    /// F1-G24 — bán kính mặc định 3 m: đáp cách trạm ~5 m thì không tự xác nhận, KTV bấm tay.
    @Test
    void telemetryLandingFiveMetresAwayIsNotConfirmedByDefault() {
        returning(LocalDateTime.now());
        when(missionRepository.findFirstByDroneCodeAndReturnStatusInOrderByIdDesc(eq("DRN-01"), any()))
                .thenReturn(Optional.of(mission));

        service.onTelemetry("DRN-01", frame(10.84115, 106.8098, 55));

        assertEquals("RETURNING", mission.getReturnStatus());
    }

    /// F1-G24 — admin đặt 0,3 m: đáp lệch ~2,5 m không tự xác nhận nữa.
    @Test
    void adminCanTightenStationRadiusToThirtyCentimetres() {
        service = service(Map.of("app.drone.telemetry.arrival-radius-m", "0.3"));
        returning(LocalDateTime.now());
        when(missionRepository.findFirstByDroneCodeAndReturnStatusInOrderByIdDesc(eq("DRN-01"), any()))
                .thenReturn(Optional.of(mission));

        service.onTelemetry("DRN-01", frame(10.84112, 106.80981, 55));
        assertEquals("RETURNING", mission.getReturnStatus());

        service.onTelemetry("DRN-01", frame(10.8411, 106.8098, 55));
        assertEquals("RETURNED", mission.getReturnStatus());
    }

    @Test
    void telemetryLandingFarFromStationIsIgnored() {
        returning(LocalDateTime.now());
        when(missionRepository.findFirstByDroneCodeAndReturnStatusInOrderByIdDesc(eq("DRN-01"), any()))
                .thenReturn(Optional.of(mission));

        service.onTelemetry("DRN-01", frame(10.8500, 106.8098, 55));

        assertEquals("RETURNING", mission.getReturnStatus());
        assertNull(mission.getReturnConfirmSource());
    }

    private static DroneTelemetryFrame frame(double lat, double lng, int battery) {
        DroneTelemetryFrame frame = mock(DroneTelemetryFrame.class);
        when(frame.onGround()).thenReturn(true);
        when(frame.hasPosition()).thenReturn(true);
        when(frame.lat()).thenReturn(lat);
        when(frame.lng()).thenReturn(lng);
        when(frame.batteryPercent()).thenReturn(battery);
        return frame;
    }
}
