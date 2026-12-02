package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.common.dto.UserSummary;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.order.client.LockerDroneClient;
import com.huynqb.laundrylocker.order.dto.DroneUnitDto;
import com.huynqb.laundrylocker.order.dto.admin.LockerInfo;
import com.huynqb.laundrylocker.order.model.DroneMission;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.repository.DroneMissionRepository;
import com.huynqb.laundrylocker.order.repository.LockerOrderRepository;
import com.huynqb.laundrylocker.order.service.AdminReferenceResolver.Lookup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/// Lịch sử chuyến bay của drone cho KTV phụ trách (F3-G19).
class DroneTechnicianFlightServiceTest {

    static final long DRONE = 9L, TECH = 77L, OTHER = 88L;

    private final LockerDroneClient drones = mock(LockerDroneClient.class);
    private final DroneMissionRepository missions = mock(DroneMissionRepository.class);
    private final LockerOrderRepository orders = mock(LockerOrderRepository.class);
    private final AdminReferenceResolver references = mock(AdminReferenceResolver.class);
    private DroneTechnicianFlightService service;

    @BeforeEach
    void setUp() {
        service = new DroneTechnicianFlightService(drones, missions, orders, references);
        when(drones.getDroneUnit(DRONE)).thenReturn(ApiResponse.ok(
                new DroneUnitDto(DRONE, 1L, "DRONE-09", "AVAILABLE", 80, true, TECH)));
        when(references.lockers(any())).thenReturn(Lookup.of(Map.of(
                1L, new LockerInfo(1L, 1L, "SRC", "Tủ gửi", "ACTIVE", "A", 10.0, 106.0, true, null, 4, 2),
                5L, new LockerInfo(5L, 1L, "DST", "Tủ nhận", "ACTIVE", "B", 10.1, 106.1, true, null, 4, 2))));
        when(references.users(any())).thenReturn(Lookup.of(Map.of(
                OTHER, new UserSummary(OTHER, "k@lockr.vn", "0900000088", "KTV Khác", "ACTIVE"))));
    }

    private DroneMission mission(long id, long orderId, Long assignedBy) {
        DroneMission mission = new DroneMission();
        mission.setId(id);
        mission.setOrderId(orderId);
        mission.setDroneUnitId(DRONE);
        mission.setStatus("DEPOSITED");
        mission.setSourceLockerId(1L);
        mission.setDestinationLockerId(5L);
        mission.setAssignedByUserId(assignedBy);
        mission.setLaunchingAt(LocalDateTime.now().minusHours(2));
        mission.setDepositedAt(LocalDateTime.now().minusHours(1));
        return mission;
    }

    @Test
    void assignedTechnicianSeesEveryFlightOfTheDroneWithoutCustomerData() {
        when(missions.findByDroneUnitIdOrderByIdDesc(DRONE, PageRequest.of(0, 20))).thenReturn(new PageImpl<>(
                List.of(mission(302L, 22L, OTHER), mission(301L, 21L, TECH)), PageRequest.of(0, 20), 2));
        LockerOrder order = new LockerOrder();
        order.setId(22L);
        order.setOrderCode("ORD-22");
        order.setStatus("COMPLETED");
        order.setDeliveryStage("DELIVERED");
        when(orders.findAllById(any())).thenReturn(List.of(order));

        var page = service.flights(DRONE, TECH, false, 0, 20);

        assertEquals(2, page.totalElements());
        var first = page.content().get(0);
        assertEquals("ORD-22", first.orderCode());
        assertEquals("Tủ gửi", first.sourceLockerName());
        assertEquals("Tủ nhận", first.destinationLockerName());
        assertEquals("KTV Khác", first.technicianName());
        assertFalse(first.handledByMe());
        assertNotNull(first.endedAt());
        assertTrue(page.content().get(1).handledByMe());
        assertNull(page.content().get(1).orderCode());
    }

    @Test
    void otherTechniciansCannotReadTheHistory() {
        assertEquals("DRONE_NOT_ASSIGNED_TO_YOU",
                assertThrows(BusinessException.class, () -> service.flights(DRONE, OTHER, false, 0, 20)).getCode());
        verify(missions, never()).findByDroneUnitIdOrderByIdDesc(anyLong(), any());
    }

    @Test
    void adminSkipsTheOwnershipCheckAndPageSizeIsCapped() {
        when(missions.findByDroneUnitIdOrderByIdDesc(DRONE, PageRequest.of(0, 50)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 50), 0));
        when(orders.findAllById(any())).thenReturn(List.of());
        assertEquals(0, service.flights(DRONE, OTHER, true, 0, 500).totalElements());
        verify(drones, never()).getDroneUnit(anyLong());
    }

    @Test
    void droneLookupFailureIsReportedNotHidden() {
        when(drones.getDroneUnit(DRONE)).thenThrow(new RuntimeException("down"));
        assertEquals("DRONE_LOOKUP_FAILED",
                assertThrows(BusinessException.class, () -> service.flights(DRONE, TECH, false, 0, 20)).getCode());
    }
}
