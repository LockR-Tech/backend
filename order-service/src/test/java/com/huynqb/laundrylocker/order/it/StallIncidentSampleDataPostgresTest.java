package com.huynqb.laundrylocker.order.it;

import com.huynqb.laundrylocker.order.dto.AcceptDroneOrderRequest;
import com.huynqb.laundrylocker.order.dto.ConfirmDroneLoadingRequest;
import com.huynqb.laundrylocker.order.dto.DroneParcelIncidentResponse;
import com.huynqb.laundrylocker.order.service.DroneOrderMaintenanceService;
import com.huynqb.laundrylocker.order.service.DroneParcelIncidentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.testcontainers.containers.Container;
import org.testcontainers.utility.MountableFile;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Script data mẫu F1-G30 (`scripts/sample-data`) chạy được bằng psql trên schema thật (Flyway tới bản mới nhất), app
/// đọc lại đúng sự cố mẫu, và script dọn xoá sạch. Giữ để script không lệch khi bảng đổi.
class StallIncidentSampleDataPostgresTest extends DroneFlowPostgresTestBase {

    private static final Path SCRIPTS = Path.of("..", "scripts", "sample-data").toAbsolutePath().normalize();

    @Autowired
    private DroneOrderMaintenanceService maintenanceService;
    @Autowired
    private DroneParcelIncidentService incidentService;

    @BeforeEach
    void cleanIncidents() {
        jdbc.execute("TRUNCATE order_schema.drone_recovery_offers, order_schema.drone_incident_timeline, "
                + "order_schema.drone_parcel_incidents, order_schema.drone_flight_track_points RESTART IDENTITY CASCADE");
    }

    @Test
    void sampleScriptCreatesAStallIncidentTheAppCanReadAndTheCleanScriptRemovesIt() throws Exception {
        // Một đơn drone thật đã được tiếp nhận để script sao làm mẫu.
        bothTechniciansOnDuty();
        long sourceOrder = bookedAndPickedUpBy(TECH_NEAR);
        maintenanceService.accept(sourceOrder, TECH_NEAR, "acc-" + sourceOrder, new AcceptDroneOrderRequest(DRONE_A1));
        maintenanceService.confirmLoading(sourceOrder, TECH_NEAR, "load-" + sourceOrder,
                new ConfirmDroneLoadingRequest(1200, null, true, true, true, null));
        long ordersBefore = orderRepository.count();
        String sourceStage = order(sourceOrder).getDeliveryStage();
        String sourceMissionStatus = mission(sourceOrder).getStatus();

        psql("f1_g30_stall_incident_sample.sql", "-v", "techs={201,202}", "-v", "lat=10.8475", "-v", "lng=106.8010");

        long incidentId = jdbc.queryForObject("select id from order_schema.drone_parcel_incidents "
                + "where incident_code = 'DPI-SAMPLE-G30-1'", Long.class);
        DroneParcelIncidentResponse admin = incidentService.get(incidentId, ADMIN, "ADMIN");
        assertEquals("SAMPLE-G30-1", admin.orderCode());
        assertEquals("DRONE_STALLED", admin.incidentKind());
        assertEquals("OFFERED", admin.recoveryStatus());
        assertTrue(admin.autoDetected());
        assertEquals(2, admin.recoveryOffers().size());
        assertTrue(admin.timeline().stream().anyMatch(item -> "DRONE_STALL_DETECTED".equals(item.eventType())
                && item.note().contains("đứng yên một chỗ 12 phút")));
        assertEquals("DROP_REPORTED", admin.deliveryStage());
        // KTV được mời thấy việc và nhận được.
        assertTrue(incidentService.list(202L, "LOCKER_TECHNICIAN", true).stream()
                .anyMatch(item -> item.id() == incidentId));
        assertEquals("ACCEPTED", incidentService.claimRecovery(incidentId, 202L).recoveryStatus());
        assertTrue(jdbc.queryForObject("select count(*) from order_schema.drone_flight_track_points "
                + "where order_id = ?", Integer.class, admin.orderId()) >= 90);
        // Đơn gốc không bị đụng.
        assertEquals(sourceStage, order(sourceOrder).getDeliveryStage());
        assertEquals(sourceMissionStatus, mission(sourceOrder).getStatus());

        psql("f1_g30_stall_incident_sample_clean.sql");

        assertEquals(ordersBefore, orderRepository.count());
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from order_schema.drone_parcel_incidents", Integer.class));
        assertEquals(List.of(), jdbc.queryForList(
                "select id from order_schema.drone_recovery_offers", Long.class));
    }

    private void psql(String file, String... variables) throws Exception {
        POSTGRES.copyFileToContainer(MountableFile.forHostPath(SCRIPTS.resolve(file)), "/tmp/" + file);
        List<String> command = new java.util.ArrayList<>(List.of(
                "psql", "-U", POSTGRES.getUsername(), "-d", POSTGRES.getDatabaseName()));
        command.addAll(List.of(variables));
        command.addAll(List.of("-f", "/tmp/" + file));
        Container.ExecResult result = POSTGRES.execInContainer(command.toArray(String[]::new));
        assertEquals(0, result.getExitCode(), result.getStdout() + "\n" + result.getStderr());
        assertTrue(!result.getStderr().contains("ERROR"), result.getStderr());
    }
}
