package com.huynqb.laundrylocker.locker.model;

import com.huynqb.laundrylocker.common.audit.ActionLog;
import com.huynqb.laundrylocker.common.audit.RequestActor;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Nhật ký thao tác (F3-G16): ghi đúng hành động và từ → thành cho tủ, ô, drone; không ghi việc tự động theo đơn /
/// chuyến bay trừ khi admin / KTV bấm.
class ActionAuditListenerTest {

    private static final RequestActor ADMIN = new RequestActor(1L, "ADMIN");

    @Test
    void lockerMaintenanceActivationAndTechnicianAreLogged() {
        LockerUnit locker = locker();
        Map<String, String> before = locker.auditFields();
        locker.setStatus("MAINTENANCE");
        locker.setMaintenanceSource("ADMIN");
        locker.setAssignedTechnicianId(7L);

        List<ActionLog.Entry> entries = ActionAuditListener.lockerChanges(locker, before, locker.auditFields());

        assertEquals(List.of("LOCKER_MAINTENANCE_ON", "LOCKER_TECHNICIAN_ASSIGNED"),
                entries.stream().map(ActionLog.Entry::action).toList());
        assertEquals("ACTIVE", entries.get(0).fromValue());
        assertEquals("MAINTENANCE", entries.get(0).toValue());
        assertEquals(5L, entries.get(0).lockerId());
        assertEquals("HCM-01 · Tủ A", entries.get(0).targetLabel());
        assertNull(entries.get(1).fromValue());
        assertEquals("7", entries.get(1).toValue());

        before = locker.auditFields();
        locker.setStatus("ACTIVE");
        locker.setAssignedTechnicianId(null);
        entries = ActionAuditListener.lockerChanges(locker, before, locker.auditFields());
        assertEquals(List.of("LOCKER_ACTIVATED", "LOCKER_TECHNICIAN_UNASSIGNED"),
                entries.stream().map(ActionLog.Entry::action).toList());
    }

    @Test
    void ticketBlockAndSoftDeleteKeepTheirOwnActions() {
        LockerUnit locker = locker();
        Map<String, String> before = locker.auditFields();
        locker.setStatus("MAINTENANCE");
        locker.setMaintenanceSource("TICKET");
        assertEquals("LOCKER_MAINTENANCE_BY_TICKET",
                ActionAuditListener.lockerChanges(locker, before, locker.auditFields()).getFirst().action());

        before = locker.auditFields();
        locker.setDeletedAt(LocalDateTime.now());
        locker.setDeletedReason("Gỡ tủ");
        List<ActionLog.Entry> deleted = ActionAuditListener.lockerChanges(locker, before, locker.auditFields());
        assertEquals(1, deleted.size());
        assertEquals("LOCKER_DELETED", deleted.getFirst().action());
        assertEquals("Gỡ tủ", deleted.getFirst().note());
    }

    @Test
    void boxOrderFlowIsQuietButFaultsAndStaffActionsAreLogged() {
        LockerBox box = box("AVAILABLE");
        Map<String, String> before = box.auditFields();
        box.setStatus("RESERVED");
        assertTrue(ActionAuditListener.boxChanges(box, before, box.auditFields()).isEmpty(), "đặt đơn giữ ô: không ghi");

        AtomicReference<List<ActionLog.Entry>> staff = new AtomicReference<>();
        Map<String, String> reserved = box.auditFields();
        box.setStatus("AVAILABLE");
        RequestActor.runAs(ADMIN, () -> staff.set(ActionAuditListener.boxChanges(box, reserved, box.auditFields())));
        assertEquals("BOX_STATUS_CHANGED", staff.get().getFirst().action(), "admin nhả ô tay: có ghi");

        before = box.auditFields();
        box.setStatus("FAULT");
        box.setFaultReason("Kẹt khoá");
        List<ActionLog.Entry> fault = ActionAuditListener.boxChanges(box, before, box.auditFields());
        assertEquals("BOX_FAULT", fault.getFirst().action());
        assertEquals("Kẹt khoá", fault.getFirst().note());
        assertEquals(9L, fault.getFirst().lockerId());
        assertEquals("#3", fault.getFirst().targetLabel());

        before = box.auditFields();
        box.setStatus("OUT_OF_SERVICE");
        box.setFaultReason("Hư chốt cửa");
        List<ActionLog.Entry> outOfService = ActionAuditListener.boxChanges(box, before, box.auditFields());
        assertEquals("BOX_OUT_OF_SERVICE", outOfService.getFirst().action());
        assertEquals("Hư chốt cửa", outOfService.getFirst().note());

        before = box.auditFields();
        box.setStatus("AVAILABLE");
        assertEquals("BOX_BACK_IN_SERVICE",
                ActionAuditListener.boxChanges(box, before, box.auditFields()).getFirst().action());

        LockerUnit locker = locker();
        Map<String, String> lockerBefore = locker.auditFields();
        locker.setLandingPadStatus("DISABLED");
        locker.setAuditNote("Gió lớn");
        List<ActionLog.Entry> padEntries = ActionAuditListener.lockerChanges(locker, lockerBefore, locker.auditFields());
        assertEquals("LANDING_PAD_STATUS_CHANGED", padEntries.getFirst().action());
        assertEquals("Gió lớn", padEntries.getFirst().note());
    }

    @Test
    void droneFlightFlowIsQuietButMaintenanceAndAssignmentAreLogged() {
        DroneUnit drone = new DroneUnit();
        drone.setId(4L);
        drone.setCode("DRN-004");
        drone.setLockerId(2L);
        drone.setStatus(DroneStatus.IDLE);
        Map<String, String> before = drone.auditFields();
        drone.setStatus(DroneStatus.IN_FLIGHT);
        assertTrue(ActionAuditListener.droneChanges(drone, before, drone.auditFields()).isEmpty());

        before = drone.auditFields();
        drone.setStatus(DroneStatus.MAINTENANCE);
        drone.setAssignedTechnicianId(11L);
        drone.setLockerId(3L);
        List<ActionLog.Entry> entries = ActionAuditListener.droneChanges(drone, before, drone.auditFields());
        assertEquals(List.of("DRONE_STATUS_CHANGED", "DRONE_TECHNICIAN_ASSIGNED", "DRONE_MOVED"),
                entries.stream().map(ActionLog.Entry::action).toList());
        assertEquals("IN_FLIGHT", entries.getFirst().fromValue());
        assertEquals("2", entries.get(2).fromValue());
        assertEquals("3", entries.get(2).toValue());
    }

    @Test
    void droneReturnFlightIsQuietButOverdueFaultIsLogged() {
        DroneUnit drone = new DroneUnit();
        drone.setId(5L);
        drone.setCode("DRN-005");
        drone.setLockerId(2L);
        drone.setStatus(DroneStatus.IN_FLIGHT);
        Map<String, String> before = drone.auditFields();
        drone.setStatus(DroneStatus.RETURNING);
        assertTrue(ActionAuditListener.droneChanges(drone, before, drone.auditFields()).isEmpty(),
                "thả hàng xong, drone bay về trạm: không ghi");

        before = drone.auditFields();
        drone.setStatus(DroneStatus.CHARGING);
        assertTrue(ActionAuditListener.droneChanges(drone, before, drone.auditFields()).isEmpty(),
                "xác nhận đã về, pin yếu ⇒ sạc: không ghi");

        drone.setStatus(DroneStatus.RETURNING);
        before = drone.auditFields();
        drone.setStatus(DroneStatus.FAULT);
        drone.setFaultReason("Chưa về trạm sau 30 phút");
        List<ActionLog.Entry> overdue = ActionAuditListener.droneChanges(drone, before, drone.auditFields());
        assertEquals("DRONE_STATUS_CHANGED", overdue.getFirst().action(), "quá hạn chưa về ⇒ lỗi: có ghi");
        assertEquals("RETURNING", overdue.getFirst().fromValue());
        assertEquals("Chưa về trạm sau 30 phút", overdue.getFirst().note());
    }

    private static LockerUnit locker() {
        LockerUnit locker = new LockerUnit();
        locker.setId(5L);
        locker.setCode("HCM-01");
        locker.setName("Tủ A");
        locker.setStatus("ACTIVE");
        return locker;
    }

    private static LockerBox box(String status) {
        LockerBox box = new LockerBox();
        box.setId(31L);
        box.setLockerId(9L);
        box.setBoxNumber(3);
        box.setStatus(status);
        return box;
    }
}
