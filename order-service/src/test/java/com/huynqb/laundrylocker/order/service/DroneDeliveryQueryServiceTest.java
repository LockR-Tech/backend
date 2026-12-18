package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.dto.UserSummary;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.order.dto.DroneDeliveryOrderResponse;
import com.huynqb.laundrylocker.order.dto.admin.BoxInfo;
import com.huynqb.laundrylocker.order.dto.admin.LockerInfo;
import com.huynqb.laundrylocker.order.dto.admin.OrderPaymentSummary;
import com.huynqb.laundrylocker.order.model.DroneMission;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.model.OrderStatusHistory;
import com.huynqb.laundrylocker.order.repository.DroneMissionRepository;
import com.huynqb.laundrylocker.order.repository.LockerOrderRepository;
import com.huynqb.laundrylocker.order.repository.OrderStatusHistoryRepository;
import com.huynqb.laundrylocker.order.service.AdminReferenceResolver.Lookup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DroneDeliveryQueryServiceTest {

    @Mock
    private LockerOrderRepository orderRepository;
    @Mock
    private DroneMissionRepository missionRepository;
    @Mock
    private OrderStatusHistoryRepository historyRepository;
    @Mock
    private AdminReferenceResolver references;
    @Mock
    private com.huynqb.laundrylocker.order.repository.DronePickupRepository pickupRepository;

    private DroneDeliveryQueryService service;

    @BeforeEach
    void setUp() {
        service = new DroneDeliveryQueryService(
                orderRepository, missionRepository, historyRepository, references, new DroneTelemetryRegistry(15),
                pickupRepository, com.huynqb.laundrylocker.order.settings.TestOrderRules.defaults());
        lenient().when(references.lockers(any())).thenReturn(Lookup.of(Map.of()));
        lenient().when(references.boxes(any())).thenReturn(Lookup.of(Map.of()));
        lenient().when(references.users(any())).thenReturn(Lookup.of(Map.of()));
    }

    @Test
    void returnsOrderAndMissionAsOneCustomerReadModel() {
        when(orderRepository.findById(21L)).thenReturn(Optional.of(order()));
        when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission(77L)));

        DroneDeliveryOrderResponse response = service.get(21L, 44L);

        assertEquals("EN_ROUTE", response.deliveryStage());
        assertEquals(301L, response.missionId());
        assertEquals("DRONE-09", response.droneCode());
        assertEquals(1L, response.sourceLockerId());
        assertEquals(5L, response.destinationLockerId());
        assertEquals(6, response.etaMinutes());
    }

    @Test
    void resolvesLockerBoxAndPeopleNamesForDisplay() {
        when(orderRepository.findById(21L)).thenReturn(Optional.of(order()));
        when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission(77L)));
        OrderStatusHistory accepted = new OrderStatusHistory();
        accepted.setOrderId(21L);
        accepted.setOldStatus("AWAITING_DISPATCH");
        accepted.setNewStatus("ACCEPTED");
        accepted.setChangedByUserId(77L);
        when(historyRepository.findByOrderIdOrderByCreatedAtDescIdDesc(21L)).thenReturn(List.of(accepted));
        when(references.lockers(any())).thenReturn(Lookup.of(Map.of(
                1L, new LockerInfo(1L, 1L, "LK-A", "Locker A", "ACTIVE", "1 Le Loi", 10.77, 106.70, true, null, 8, 4),
                5L, new LockerInfo(5L, 1L, "LK-B", "Locker B", "ACTIVE", "9 Nguyen Hue", 10.78, 106.71, true, null, 8, 4))));
        when(references.boxes(any())).thenReturn(Lookup.of(Map.of(
                9001L, new BoxInfo(9001L, 5L, 7, "MEDIUM", "DRONE", "RESERVED", true))));
        when(references.users(any())).thenReturn(Lookup.of(Map.of(
                44L, new UserSummary(44L, "a@lockr.vn", "0900000044", "Khach A", "ACTIVE"),
                77L, new UserSummary(77L, "t@lockr.vn", "0900000077", "Dieu Phoi Vien", "ACTIVE"))));

        DroneDeliveryOrderResponse response = service.get(21L, 44L);

        assertEquals("Locker A", response.sourceLocker().name());
        assertEquals(10.78, response.destinationLocker().latitude());
        assertEquals(7, response.reservedBoxNumber());
        assertEquals("Khach A", response.customerName());
        assertEquals("Dieu Phoi Vien", response.assignedByName());
        assertEquals("Dieu Phoi Vien", response.journeyEvents().getFirst().actorName());
        // Chưa xác nhận nạp hàng thì checklist chưa có giá trị, không phải "không đạt".
        assertNull(response.parcelMatched());
    }

    @Test
    void paidOrderShowsTheTransactionThatPaidIt() {
        LockerOrder order = order();
        order.setPaymentStatus("PAID");
        when(orderRepository.findById(21L)).thenReturn(Optional.of(order));
        when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission(77L)));
        when(references.paymentSummaries(any())).thenReturn(Lookup.of(Map.of(21L, new OrderPaymentSummary(
                21L, 1, 90L, "VNPAY", "COMPLETED", BigDecimal.valueOf(30000), null,
                BigDecimal.valueOf(30000), "VNPAY", null, BigDecimal.ZERO, "PAY-21-ABC", "14523311"))));

        DroneDeliveryOrderResponse response = service.get(21L, 44L);

        assertEquals("VNPAY", response.paymentMethod());
        assertEquals("PAY-21-ABC", response.paymentReference());
        assertEquals("14523311", response.paymentTransactionId());
    }

    @Test
    void unpaidOrderDoesNotAskPaymentServiceForATransaction() {
        when(orderRepository.findById(21L)).thenReturn(Optional.of(order()));
        when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission(77L)));

        DroneDeliveryOrderResponse response = service.get(21L, 44L);

        assertNull(response.paymentReference());
        verify(references).paymentSummaries(Set.of());
    }

    @Test
    void rejectsReadByAnotherCustomer() {
        when(orderRepository.findById(21L)).thenReturn(Optional.of(order()));

        BusinessException error = assertThrows(BusinessException.class, () -> service.get(21L, 99L));

        assertEquals("ORDER_FORBIDDEN", error.getCode());
    }

    @Test
    void technicianSeesQueueAndOwnMissionsOnly() {
        LockerOrder waiting = order();
        waiting.setId(22L);
        waiting.setDeliveryStage("AWAITING_DISPATCH");
        LockerOrder mine = order();
        LockerOrder others = order();
        others.setId(23L);
        when(orderRepository.findByTypeAndStatusNotInOrderByUpdatedAtDesc(any(), any()))
                .thenReturn(List.of(waiting, mine, others));
        when(missionRepository.findByOrderId(22L)).thenReturn(Optional.empty());
        when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission(77L)));
        when(missionRepository.findByOrderId(23L)).thenReturn(Optional.of(mission(88L)));

        List<DroneDeliveryOrderResponse> visible = service.operations(null, 77L, false);

        assertEquals(List.of(22L, 21L), visible.stream().map(DroneDeliveryOrderResponse::orderId).toList());
    }

    @Test
    void preassignedRedeliveryOrderIsVisibleOnlyToAssignedDroneTechnician() {
        LockerOrder sharedQueue = order();
        sharedQueue.setId(22L);
        sharedQueue.setDeliveryStage("AWAITING_DISPATCH");
        LockerOrder assignedTo77 = order();
        assignedTo77.setId(25L);
        assignedTo77.setDeliveryStage("AWAITING_DISPATCH");
        assignedTo77.setStaffId(77L);
        when(orderRepository.findByTypeAndStatusNotInOrderByUpdatedAtDesc(any(), any()))
                .thenReturn(List.of(sharedQueue, assignedTo77));
        when(missionRepository.findByOrderId(22L)).thenReturn(Optional.empty());
        when(missionRepository.findByOrderId(25L)).thenReturn(Optional.empty());

        List<DroneDeliveryOrderResponse> for77 = service.operations(null, 77L, false);
        List<DroneDeliveryOrderResponse> for88 = service.operations(null, 88L, false);

        assertEquals(List.of(22L, 25L), for77.stream().map(DroneDeliveryOrderResponse::orderId).toList());
        assertEquals(List.of(22L), for88.stream().map(DroneDeliveryOrderResponse::orderId).toList());
    }

    @Test
    void dropReportedOrderLeavesTheActiveQueueButCanStillBeFiltered() {
        LockerOrder active = order();
        LockerOrder dropped = order();
        dropped.setId(24L);
        dropped.setDeliveryStage("DROP_REPORTED");
        when(orderRepository.findByTypeAndStatusNotInOrderByUpdatedAtDesc(any(), any()))
                .thenReturn(List.of(active, dropped));
        DroneMission droppedMission = mission(77L);
        droppedMission.setOrderId(24L);
        droppedMission.setStatus("DROP_REPORTED");
        lenient().when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission(77L)));
        when(missionRepository.findByOrderId(24L)).thenReturn(Optional.of(droppedMission));

        List<DroneDeliveryOrderResponse> queue = service.operations(null, 77L, false);
        List<DroneDeliveryOrderResponse> incidents = service.operations("DROP_REPORTED", 77L, false);

        assertEquals(List.of(21L), queue.stream().map(DroneDeliveryOrderResponse::orderId).toList());
        assertEquals(List.of(24L), incidents.stream().map(DroneDeliveryOrderResponse::orderId).toList());
        assertEquals("DROP_REPORTED", incidents.getFirst().deliveryStage());
        assertEquals("DROP_REPORTED", incidents.getFirst().missionStatus());
        assertNull(incidents.getFirst().etaMinutes());
    }

    @Test
    void etaIsUnknownBeforeLaunch() {
        assertNull(DroneDeliveryQueryService.etaMinutes("AWAITING_DISPATCH"));
        assertNull(DroneDeliveryQueryService.etaMinutes("ACCEPTED"));
        assertNull(DroneDeliveryQueryService.etaMinutes(null));
        assertEquals(9, DroneDeliveryQueryService.etaMinutes("LAUNCHING"));
        assertEquals(0, DroneDeliveryQueryService.etaMinutes("READY_FOR_PICKUP"));
    }

    @Test
    void adminCanFilterDroneOrdersByDroneUnit() {
        LockerOrder unassigned = order();
        unassigned.setId(22L);
        LockerOrder flownByNine = order();
        LockerOrder flownByOther = order();
        flownByOther.setId(23L);
        DroneMission otherMission = mission(88L);
        otherMission.setDroneUnitId(4L);
        when(orderRepository.findByTypeOrderByUpdatedAtDesc("DRONE_DELIVERY"))
                .thenReturn(List.of(unassigned, flownByNine, flownByOther));
        when(missionRepository.findByOrderId(22L)).thenReturn(Optional.empty());
        when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission(77L)));
        when(missionRepository.findByOrderId(23L)).thenReturn(Optional.of(otherMission));

        List<DroneDeliveryOrderResponse> filtered = service.operations(null, null, true, true, 9L);
        List<DroneDeliveryOrderResponse> all = service.operations(null, null, true, true, null);

        assertEquals(List.of(21L), filtered.stream().map(DroneDeliveryOrderResponse::orderId).toList());
        assertEquals(3, all.size());
    }

    private DroneMission mission(Long assignedBy) {
        DroneMission mission = new DroneMission();
        mission.setId(301L);
        mission.setOrderId(21L);
        mission.setStatus("EN_ROUTE");
        mission.setDroneUnitId(9L);
        mission.setDroneCode("DRONE-09");
        mission.setSourceLockerId(1L);
        mission.setDestinationLockerId(5L);
        mission.setAssignedByUserId(assignedBy);
        return mission;
    }

    private void lockersAt(double sourceLat, double sourceLng, double destinationLat, double destinationLng) {
        when(references.lockers(any())).thenReturn(Lookup.of(Map.of(
                1L, new LockerInfo(1L, 1L, "SRC", "Tủ gửi", "ACTIVE", "A", sourceLat, sourceLng, true, null, 4, 2),
                5L, new LockerInfo(5L, 1L, "DST", "Tủ nhận", "ACTIVE", "B", destinationLat, destinationLng, true, null, 4, 2))));
    }

    @Test
    void demoFlightReportsTheSameInterpolatedPointTheLiveMapShows() {
        lockersAt(10.0, 106.0, 11.0, 107.0);
        when(orderRepository.findById(21L)).thenReturn(Optional.of(order()));
        when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission(77L)));

        DroneDeliveryOrderResponse response = service.get(21L, 44L);

        // EN_ROUTE bắt đầu ở 25 % quãng đường; nhiệm vụ chưa có updatedAt ⇒ vừa vào chặng.
        assertEquals(10.25, response.currentLatitude(), 1e-9);
        assertEquals(106.25, response.currentLongitude(), 1e-9);
    }

    @Test
    void depositedParcelIsLocatedAtTheDestinationLocker() {
        lockersAt(10.0, 106.0, 11.0, 107.0);
        LockerOrder order = order();
        order.setStatus("STORING");
        order.setDeliveryStage("READY_FOR_PICKUP");
        DroneMission mission = mission(77L);
        mission.setStatus("DEPOSITED");
        when(orderRepository.findById(21L)).thenReturn(Optional.of(order));
        when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission));

        DroneDeliveryOrderResponse response = service.get(21L, 44L);

        assertEquals(11.0, response.currentLatitude(), 1e-9);
        assertEquals(107.0, response.currentLongitude(), 1e-9);
    }

    @Test
    void realDroneWithoutTelemetryHasNoGuessedPosition() {
        lockersAt(10.0, 106.0, 11.0, 107.0);
        LockerOrder order = order();
        order.setFulfillmentMode("STANDARD");
        when(orderRepository.findById(21L)).thenReturn(Optional.of(order));
        when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission(77L)));

        DroneDeliveryOrderResponse response = service.get(21L, 44L);

        assertNull(response.currentLatitude());
        assertNull(response.currentLongitude());
    }

    // ---- F1-G21: chặng drone bay về trạm ----

    private DroneMission returningMission(String returnStatus) {
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        DroneMission mission = mission(77L);
        mission.setStatus("DEPOSITED");
        mission.setLaunchingAt(now.minusMinutes(30));
        mission.setLandedAt(now.minusMinutes(20));
        mission.setReturnStatus(returnStatus);
        mission.setReturnStationId(1L);
        mission.setReturnStartedAt(now.minusMinutes(5));
        mission.setReturnBatteryPercent(41);
        mission.setReturnNote("Pin yếu");
        return mission;
    }

    private LockerOrder depositedStandardOrder() {
        LockerOrder order = order();
        order.setFulfillmentMode("STANDARD");
        order.setStatus("STORING");
        order.setDeliveryStage("READY_FOR_PICKUP");
        return order;
    }

    @Test
    void customerSeesTheDroneHalfWayBackWithoutTheCrewDetails() {
        lockersAt(10.0, 106.0, 11.0, 107.0);
        when(orderRepository.findById(21L)).thenReturn(Optional.of(depositedStandardOrder()));
        when(missionRepository.findByOrderId(21L))
                .thenReturn(Optional.of(returningMission(DroneReturnFlightService.OVERDUE)));

        DroneDeliveryOrderResponse response = service.get(21L, 44L);

        // Bay đi mất 10 phút, đã bay về được 5 phút ⇒ ước giữa tủ nhận và trạm (tủ gửi).
        assertEquals(10.5, response.currentLatitude(), 0.01);
        assertEquals(106.5, response.currentLongitude(), 0.01);
        assertEquals(DroneReturnFlightService.RETURNING, response.returnFlight().status());
        assertEquals(10.0, response.returnFlight().stationLatitude());
        assertEquals(106.0, response.returnFlight().stationLongitude());
        assertEquals("Tủ gửi", response.returnFlight().stationName());
        assertNull(response.returnFlight().deadlineAt());
        assertNull(response.returnFlight().overdueAt());
        assertNull(response.returnFlight().batteryPercent());
        assertNull(response.returnFlight().note());
    }

    @Test
    void droneThatCameBackIsParkedAtTheStation() {
        lockersAt(10.0, 106.0, 11.0, 107.0);
        when(orderRepository.findById(21L)).thenReturn(Optional.of(depositedStandardOrder()));
        DroneMission mission = returningMission(DroneReturnFlightService.RETURNED);
        mission.setReturnedAt(java.time.LocalDateTime.now());
        when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission));

        DroneDeliveryOrderResponse response = service.get(21L, 44L);

        assertEquals(10.0, response.currentLatitude(), 1e-9);
        assertEquals(106.0, response.currentLongitude(), 1e-9);
        assertEquals(DroneReturnFlightService.RETURNED, response.returnFlight().status());
    }

    @Test
    void customerDoesNotSeeAClosedReturnLeg() {
        lockersAt(10.0, 106.0, 11.0, 107.0);
        when(orderRepository.findById(21L)).thenReturn(Optional.of(depositedStandardOrder()));
        when(missionRepository.findByOrderId(21L))
                .thenReturn(Optional.of(returningMission(DroneReturnFlightService.CLOSED)));

        DroneDeliveryOrderResponse response = service.get(21L, 44L);

        assertNull(response.returnFlight());
        assertNull(response.currentLatitude());
    }

    // ---- F3-G19: đơn đã xong của KTV ----

    private LockerOrder finished(long id, String status, java.time.LocalDateTime updatedAt) {
        LockerOrder order = order();
        order.setId(id);
        order.setOrderCode("ORD-" + id);
        order.setStatus(status);
        order.setDeliveryStage("DELIVERED");
        order.setUpdatedAt(updatedAt);
        return order;
    }

    private DroneMission missionFor(long orderId, Long assignedBy) {
        DroneMission mission = mission(assignedBy);
        mission.setId(1000L + orderId);
        mission.setOrderId(orderId);
        return mission;
    }

    @Test
    void finishedHistoryKeepsOnlyMyFinishedOrdersNewestFirstAndPages() {
        var now = java.time.LocalDateTime.now();
        when(missionRepository.findByAssignedByUserId(77L)).thenReturn(List.of(
                missionFor(31L, 77L), missionFor(32L, 77L), missionFor(33L, 77L)));
        when(pickupRepository.findByTechnicianId(77L)).thenReturn(List.of());
        when(missionRepository.findByOrderIdIn(any())).thenReturn(List.of(
                missionFor(31L, 77L), missionFor(32L, 77L), missionFor(33L, 77L)));
        when(pickupRepository.findByOrderIdIn(any())).thenReturn(List.of());
        when(orderRepository.findAllById(any())).thenReturn(List.of(
                finished(31L, "COMPLETED", now.minusDays(2)),
                finished(32L, "CANCELED", now.minusHours(1)),
                finished(33L, "STORING", now)));

        var first = service.finishedForTechnician(77L, 0, 1);
        assertEquals(2, first.totalElements());
        assertEquals(2, first.totalPages());
        assertEquals(List.of("ORD-32"), first.content().stream().map(DroneDeliveryOrderResponse::orderCode).toList());
        assertEquals(List.of("ORD-31"), service.finishedForTechnician(77L, 1, 1).content().stream()
                .map(DroneDeliveryOrderResponse::orderCode).toList());
    }

    @Test
    void finishedHistoryHidesOrdersWhoseFlightAnotherTechnicianTook() {
        when(missionRepository.findByAssignedByUserId(77L)).thenReturn(List.of());
        var pickup = new com.huynqb.laundrylocker.order.model.DronePickup();
        pickup.setOrderId(31L);
        pickup.setTechnicianId(77L);
        pickup.setStatus(com.huynqb.laundrylocker.order.model.DronePickup.PICKED_UP);
        when(pickupRepository.findByTechnicianId(77L)).thenReturn(List.of(pickup));
        when(pickupRepository.findByOrderIdIn(any())).thenReturn(List.of(pickup));
        when(missionRepository.findByOrderIdIn(any())).thenReturn(List.of(missionFor(31L, 88L)));
        when(orderRepository.findAllById(any())).thenReturn(List.of(
                finished(31L, "COMPLETED", java.time.LocalDateTime.now())));

        assertEquals(0, service.finishedForTechnician(77L, 0, 20).totalElements());
    }

    @Test
    void finishedHistoryIsEmptyForATechnicianWithoutWork() {
        when(missionRepository.findByAssignedByUserId(77L)).thenReturn(List.of());
        when(pickupRepository.findByTechnicianId(77L)).thenReturn(List.of());
        var page = service.finishedForTechnician(77L, 0, 500);
        assertEquals(0, page.totalElements());
        assertEquals(DroneDeliveryQueryService.MAX_HISTORY_PAGE_SIZE, page.size());
    }

    private LockerOrder order() {
        LockerOrder order = new LockerOrder();
        order.setId(21L);
        order.setOrderCode("ORD-21");
        order.setUserId(44L);
        order.setReceiverUserId(44L);
        order.setDestinationLockerId(5L);
        order.setReservedBoxId(9001L);
        order.setType("DRONE_DELIVERY");
        order.setFulfillmentMode("DEMO");
        order.setStatus("AWAITING_DISPATCH");
        order.setDeliveryStage("EN_ROUTE");
        order.setPaymentStatus("UNPAID");
        return order;
    }
}
