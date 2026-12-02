package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.common.dto.NotificationRequest;
import com.huynqb.laundrylocker.common.dto.UserSummary;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.order.client.LockerDroneClient;
import com.huynqb.laundrylocker.order.client.NotificationClient;
import com.huynqb.laundrylocker.order.client.UserClient;
import com.huynqb.laundrylocker.order.dto.DroneFlightControlViews;
import com.huynqb.laundrylocker.order.dto.DroneTechnicianViews.SuspendStationRequest;
import com.huynqb.laundrylocker.order.dto.DroneUnitDto;
import com.huynqb.laundrylocker.order.dto.admin.LockerInfo;
import com.huynqb.laundrylocker.order.model.DroneMission;
import com.huynqb.laundrylocker.order.model.DroneTechnicianPresence;
import com.huynqb.laundrylocker.order.repository.DroneMissionRepository;
import com.huynqb.laundrylocker.order.repository.DroneTechnicianPresenceRepository;
import com.huynqb.laundrylocker.order.service.AdminReferenceResolver.Lookup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/// KTV drone tạm dừng bay ở trạm mình đang trực — chỉ dừng, mở lại là việc của admin (F3-G19).
class DroneTechnicianStationServiceTest {

    static final long TECH = 77L, ADMIN = 1L, HOME = 1L, DEST = 5L, ELSEWHERE = 6L;

    private final DroneTechnicianPresenceRepository presence = mock(DroneTechnicianPresenceRepository.class);
    private final DroneMissionRepository missions = mock(DroneMissionRepository.class);
    private final LockerDroneClient drones = mock(LockerDroneClient.class);
    private final DroneFlightControl flightControl = mock(DroneFlightControl.class);
    private final AdminReferenceResolver references = mock(AdminReferenceResolver.class);
    private final UserClient users = mock(UserClient.class);
    private final NotificationClient notifications = mock(NotificationClient.class);
    private DroneTechnicianStationService service;

    @BeforeEach
    void setUp() {
        service = new DroneTechnicianStationService(
                presence, missions, drones, flightControl, references, users, notifications);
        onDuty(true);
        when(drones.listDroneUnits(null)).thenReturn(ApiResponse.ok(List.of(
                new DroneUnitDto(9L, HOME, "DRONE-09", "AVAILABLE", 80, true, TECH),
                new DroneUnitDto(10L, ELSEWHERE, "DRONE-10", "AVAILABLE", 80, true, 88L))));
        DroneMission running = new DroneMission();
        running.setSourceLockerId(HOME);
        running.setDestinationLockerId(DEST);
        when(missions.findByAssignedByUserIdAndStatusIn(eq(TECH), any())).thenReturn(List.of(running));
        when(flightControl.suspend(anyLong(), any(), anyLong())).thenAnswer(inv -> {
            DroneFlightControlViews.SuspendStationRequest r = inv.getArgument(1);
            return new DroneFlightControlViews.StationSuspension(inv.getArgument(0), r.reason(), "Bảo trì bãi đáp",
                    r.note(), inv.getArgument(2), LocalDateTime.now(), r.resumeAt());
        });
        when(references.lockers(any())).thenReturn(Lookup.of(Map.of(
                DEST, new LockerInfo(DEST, 1L, "DST", "Trạm Nguyễn Huệ", "ACTIVE", "B", 10.1, 106.1, true, null, 4, 2))));
        when(references.users(any())).thenReturn(Lookup.of(Map.of(
                TECH, new UserSummary(TECH, "t@lockr.vn", "0900000077", "KTV Bay", "ACTIVE"))));
        when(users.getUsersByRole("ADMIN")).thenReturn(ApiResponse.ok(List.of(
                new UserSummary(ADMIN, "a@lockr.vn", "0900000001", "Quản trị", "ACTIVE"))));
    }

    private void onDuty(boolean onDuty) {
        DroneTechnicianPresence p = new DroneTechnicianPresence();
        p.setUserId(TECH);
        p.setOnDuty(onDuty);
        when(presence.findById(TECH)).thenReturn(Optional.of(p));
    }

    @Test
    void myStationsAreTheDroneHomesAndBothEndsOfRunningFlights() {
        var mine = service.mine(TECH);
        assertTrue(mine.onDuty());
        assertEquals(List.of(HOME, DEST), mine.lockerIds());
    }

    @Test
    void suspendsWithoutAResumeTimeAndTellsEveryAdmin() {
        var view = service.suspend(DEST, new SuspendStationRequest("LANDING_PAD", "  Có người vào bãi đáp  "), TECH);

        var request = ArgumentCaptor.forClass(DroneFlightControlViews.SuspendStationRequest.class);
        verify(flightControl).suspend(eq(DEST), request.capture(), eq(TECH));
        assertEquals("Có người vào bãi đáp", request.getValue().note());
        assertNull(request.getValue().resumeAt());
        assertEquals(TECH, view.suspendedByUserId());
        var sent = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(notifications).requestNotification(sent.capture());
        assertEquals(ADMIN, sent.getValue().userId());
        assertEquals("DRONE_STATION_SUSPENDED", sent.getValue().type());
        assertEquals("DRONE_STATION", sent.getValue().referenceType());
        assertEquals(DEST, sent.getValue().referenceId());
        assertTrue(sent.getValue().message().contains("KTV Bay"));
        assertTrue(sent.getValue().title().contains("Trạm Nguyễn Huệ"));
    }

    @Test
    void offDutyTechnicianCannotSuspend() {
        onDuty(false);
        assertEquals("DRONE_STATION_OFF_DUTY", error(HOME, "Mưa to"));
    }

    @Test
    void cannotSuspendAStationThatIsNotMine() {
        assertEquals("DRONE_STATION_NOT_YOURS", error(ELSEWHERE, "Mưa to"));
    }

    @Test
    void aReasonNoteIsRequired() {
        assertEquals("DRONE_STATION_NOTE_REQUIRED", error(HOME, "   "));
    }

    @Test
    void neverOverridesAnExistingStop() {
        when(flightControl.suspended(HOME)).thenReturn(true);
        assertEquals("DRONE_STATION_ALREADY_SUSPENDED", error(HOME, "Mưa to"));
    }

    @Test
    void notificationFailureDoesNotUndoTheStop() {
        when(users.getUsersByRole("ADMIN")).thenThrow(new RuntimeException("down"));
        assertNotNull(service.suspend(HOME, new SuspendStationRequest("WEATHER", "Mưa to"), TECH));
        verify(flightControl).suspend(eq(HOME), any(), eq(TECH));
    }

    private String error(long lockerId, String note) {
        String code = assertThrows(BusinessException.class,
                () -> service.suspend(lockerId, new SuspendStationRequest("WEATHER", note), TECH)).getCode();
        verify(flightControl, never()).suspend(anyLong(), any(), anyLong());
        return code;
    }
}
