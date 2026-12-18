package com.huynqb.laundrylocker.order.it;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.common.dto.NotificationRequest;
import com.huynqb.laundrylocker.common.dto.UserSummary;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.order.dto.AcceptDroneOrderRequest;
import com.huynqb.laundrylocker.order.dto.AssignDroneRecoveryRequest;
import com.huynqb.laundrylocker.order.dto.ConfirmDroneLoadingRequest;
import com.huynqb.laundrylocker.order.dto.DroneParcelIncidentResponse;
import com.huynqb.laundrylocker.order.dto.DroneRecoveryUpdateRequest;
import com.huynqb.laundrylocker.order.dto.DroneStatusTransitionRequest;
import com.huynqb.laundrylocker.order.dto.IncidentTicketBundle;
import com.huynqb.laundrylocker.order.dto.RecoveryCandidate;
import com.huynqb.laundrylocker.order.service.DroneOrderMaintenanceService;
import com.huynqb.laundrylocker.order.service.DroneParcelIncidentService;
import com.huynqb.laundrylocker.order.service.DroneStallDetector;
import com.huynqb.laundrylocker.order.settings.OrderSettingsCatalog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;

/// F1-G30 — drone dừng bất thường giữa chuyến trên Postgres THẬT (Flyway V49): bộ quét đọc đường bay đã lưu, tự mở
/// sự cố theo quy trình rơi kiện, báo mọi KTV trực trong 5 km (không ai thì 10 km), người bấm "Nhận việc" trước được
/// giao rồi đi tiếp luồng thu hồi cũ; chặng bay về thì drone lỗi + phiếu kiểm tra, không đụng đơn.
class DroneStallRecoveryPostgresTest extends DroneFlowPostgresTestBase {

    /// Điểm drone dừng: cách tủ C ~550 m, tủ A ~1 km, tủ B ~1,5 km — ngoài vùng cất/hạ cánh.
    private static final double STALL_LAT = 10.7100;
    private static final double STALL_LNG = 106.7050;
    private static final long LOCKER_TECH_1 = 201L;
    private static final long LOCKER_TECH_2 = 202L;
    private static final long DRONE_TECH_3 = 203L;

    @Autowired
    private DroneOrderMaintenanceService maintenanceService;
    @Autowired
    private DroneParcelIncidentService incidentService;
    @Autowired
    private DroneStallDetector detector;

    @BeforeEach
    void cleanIncidents() {
        jdbc.execute("TRUNCATE order_schema.drone_recovery_offers, order_schema.drone_incident_timeline, "
                + "order_schema.drone_incident_evidence, order_schema.drone_incident_resolution_proposals, "
                + "order_schema.drone_parcel_incidents, order_schema.drone_flight_track_points RESTART IDENTITY CASCADE");
        settings.update(Map.of(
                OrderSettingsCatalog.DRONE_STALL_MINUTES, 10,
                OrderSettingsCatalog.DRONE_RECOVERY_OFFER_RADIUS_KM, 5,
                OrderSettingsCatalog.DRONE_RECOVERY_OFFER_MAX_RADIUS_KM, 10), null);
        lenient().when(lockerDroneClient.createIncidentTickets(any())).thenAnswer(call -> ApiResponse.ok(
                new IncidentTicketBundle(501L, null, TECH_FAR, LOCKER_A)));
        lenient().when(lockerDroneClient.recoveryCandidates(anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(ApiResponse.ok(List.of()));
        // KTV tủ admin chọn trên bản đồ: tài khoản đang hoạt động, đúng vai trò.
        lenient().when(userClient.getUser(TECH_NEAR)).thenReturn(ApiResponse.ok(new UserSummary(
                TECH_NEAR, "ktv@lockr.test", "0900000099", "KTV Gần", "ACTIVE", Set.of("LOCKER_TECHNICIAN"))));
        clearInvocations(notificationClient, lockerDroneClient);
    }

    @Test
    void droneStandingStillTenMinutesOpensAStallIncidentAndTheFirstTechnicianToClaimGetsIt() {
        long orderId = flyingOrder("EN_ROUTE");
        lenient().when(lockerDroneClient.recoveryCandidates(anyDouble(), anyDouble(), eq(5000.0)))
                .thenReturn(ApiResponse.ok(List.of(
                        candidate(LOCKER_TECH_1, "LOCKER_TECHNICIAN", 1200, LOCKER_C),
                        candidate(LOCKER_TECH_2, "LOCKER_TECHNICIAN", 3400, LOCKER_B))));
        LocalDateTime now = LocalDateTime.now();
        // Đang bay rồi đứng yên tại một chỗ 11 phút (GPS lệch vài mét).
        track(orderId, "EN_ROUTE", now.minusMinutes(14), 10.7050, 106.7020);
        for (int second = 11 * 60; second >= 0; second -= 30) {
            track(orderId, "EN_ROUTE", now.minusSeconds(second), STALL_LAT + (second % 60 == 0 ? 0.00002 : 0),
                    STALL_LNG);
        }

        detector.sweep(now);

        Map<String, Object> incident = jdbc.queryForMap(
                "select id, incident_kind, stall_reason, auto_detected, reported_by_user_id, recovery_status, "
                        + "parcel_status, recovery_offer_radius_m, gps_source, drop_latitude, stalled_since, reason "
                        + "from order_schema.drone_parcel_incidents where order_id = ?", orderId);
        long incidentId = ((Number) incident.get("id")).longValue();
        assertEquals("DRONE_STALLED", incident.get("incident_kind"));
        assertEquals("STATIONARY", incident.get("stall_reason"));
        assertEquals(true, incident.get("auto_detected"));
        assertEquals(0L, ((Number) incident.get("reported_by_user_id")).longValue());
        assertEquals("OFFERED", incident.get("recovery_status"));
        assertEquals("RECOVERY_PENDING", incident.get("parcel_status"));
        assertEquals(5000, incident.get("recovery_offer_radius_m"));
        assertEquals("TELEMETRY", incident.get("gps_source"));
        assertEquals(STALL_LAT, (Double) incident.get("drop_latitude"), 0.0001);
        assertTrue(String.valueOf(incident.get("reason")).contains("đứng yên một chỗ 11 phút"),
                String.valueOf(incident.get("reason")));
        // Cùng quy trình rơi kiện: nhiệm vụ dừng, đơn DROP_REPORTED, drone lỗi.
        assertEquals("DROP_REPORTED", mission(orderId).getStatus());
        assertEquals("DROP_REPORTED", order(orderId).getDeliveryStage());
        assertEquals("FAULT", drones.get(DRONE_A1).status());
        assertEquals(List.of("OFFERED", "OFFERED"), offerStatuses(incidentId));
        List<NotificationRequest> sent = notifications();
        assertTrue(sent.stream().anyMatch(n -> n.userId() == LOCKER_TECH_1
                && "DRONE_PARCEL_RECOVERY_OFFERED".equals(n.type()) && n.title().contains("Drone dừng bất thường")));
        assertTrue(sent.stream().anyMatch(n -> n.userId() == LOCKER_TECH_2
                && "DRONE_PARCEL_RECOVERY_OFFERED".equals(n.type())));
        assertTrue(sent.stream().anyMatch(n -> n.userId() == SENDER && n.message().contains("dừng bất thường")));

        // Lượt quét sau không mở sự cố thứ hai.
        detector.sweep(now.plusSeconds(30));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from order_schema.drone_parcel_incidents", Integer.class));

        // Cả hai KTV được báo đều thấy việc trong hàng thu hồi của mình.
        assertTrue(incidentService.list(LOCKER_TECH_2, "LOCKER_TECHNICIAN", true).stream()
                .anyMatch(item -> item.id() == incidentId));
        DroneParcelIncidentResponse view = incidentService.get(incidentId, LOCKER_TECH_2, "LOCKER_TECHNICIAN");
        assertEquals("DRONE_STALLED", view.incidentKind());
        assertEquals(2, view.recoveryOffers().size());
        assertEquals(1200, view.recoveryOffers().get(0).distanceM());
        // Khách thấy loại sự cố nhưng không thấy danh sách KTV được báo.
        DroneParcelIncidentResponse customerView = incidentService.listForCustomer(SENDER).stream()
                .filter(item -> item.id() == incidentId).findFirst().orElseThrow();
        assertEquals("DRONE_STALLED", customerView.incidentKind());
        assertTrue(customerView.recoveryOffers().isEmpty());

        // Người nhận trước được giao (đi thẳng ACCEPTED), người sau bị từ chối và lời mời rút lại.
        DroneParcelIncidentResponse claimed = incidentService.claimRecovery(incidentId, LOCKER_TECH_1);
        assertEquals("ACCEPTED", claimed.recoveryStatus());
        assertEquals(LOCKER_TECH_1, claimed.recoveryAssignedToUserId());
        assertEquals(LOCKER_C, claimed.recoveryLockerId());
        assertEquals(List.of("CLAIMED", "WITHDRAWN"), offerStatuses(incidentId));
        // F1-G31 — khách được báo đã có KTV đi tìm kiện (như phiếu tủ báo "đã có KTV nhận"), mở theo dõi đơn.
        assertEquals(1, notifications().stream().filter(n -> n.userId() == SENDER
                && "DRONE_INCIDENT_TECHNICIAN_ASSIGNED".equals(n.type()) && n.referenceId() == orderId).count());
        BusinessException late = assertThrows(BusinessException.class,
                () -> incidentService.claimRecovery(incidentId, LOCKER_TECH_2));
        assertEquals("RECOVERY_ALREADY_CLAIMED", late.getCode());
        assertTrue(notifications().stream().anyMatch(n -> n.userId() == LOCKER_TECH_2
                && "DRONE_PARCEL_RECOVERY_OFFER_WITHDRAWN".equals(n.type())));
        assertTrue(incidentService.list(LOCKER_TECH_2, "LOCKER_TECHNICIAN", true).stream()
                .noneMatch(item -> item.id() == incidentId), "withdrawn offer leaves the queue");

        // Rồi đi tiếp luồng thu hồi hiện tại.
        DroneParcelIncidentResponse searching = incidentService.recoveryAction(
                incidentId, LOCKER_TECH_1, new DroneRecoveryUpdateRequest("START_SEARCHING"));
        assertEquals("SEARCHING", searching.recoveryStatus());
        assertTrue(timelineEvents(incidentId).containsAll(
                List.of("DRONE_STALL_DETECTED", "RECOVERY_OFFERED", "RECOVERY_CLAIMED", "RECOVERY_START_SEARCHING")));
    }

    @Test
    void lostSignalUsesTheLastPointAndWidensTheSearchToTenKilometres() {
        long orderId = flyingOrder("APPROACHING");
        lenient().when(lockerDroneClient.recoveryCandidates(anyDouble(), anyDouble(), eq(10000.0)))
                .thenReturn(ApiResponse.ok(List.of(candidate(DRONE_TECH_3, "DRONE_TECHNICIAN", 7800, null))));
        LocalDateTime now = LocalDateTime.now();
        track(orderId, "APPROACHING", now.minusMinutes(13), 10.7080, 106.7040);
        track(orderId, "APPROACHING", now.minusMinutes(11), STALL_LAT, STALL_LNG);

        detector.sweep(now);

        Map<String, Object> incident = jdbc.queryForMap(
                "select id, stall_reason, gps_source, recovery_status, recovery_offer_radius_m, return_flight_status "
                        + "from order_schema.drone_parcel_incidents where order_id = ?", orderId);
        assertEquals("SIGNAL_LOST", incident.get("stall_reason"));
        assertEquals("LAST_TELEMETRY", incident.get("gps_source"));
        assertEquals("OFFERED", incident.get("recovery_status"));
        assertEquals(10000, incident.get("recovery_offer_radius_m"));
        // Mất tín hiệu thì không gửi được lệnh quay về.
        assertEquals("MANUAL_INTERVENTION_REQUIRED", incident.get("return_flight_status"));
        long incidentId = ((Number) incident.get("id")).longValue();
        assertTrue(incidentService.listForDroneTechnician(DRONE_TECH_3, "DRONE_TECHNICIAN").stream()
                .anyMatch(item -> item.id() == incidentId));
    }

    @Test
    void nobodyWithinTenKilometresLeavesTheIncidentForTheAdminMap() {
        long orderId = flyingOrder("DEPARTED");
        LocalDateTime now = LocalDateTime.now();
        stationaryTrack(orderId, "DEPARTED", now, 11);

        detector.sweep(now);

        Map<String, Object> incident = jdbc.queryForMap(
                "select id, recovery_status, recovery_assigned_to_user_id from order_schema.drone_parcel_incidents "
                        + "where order_id = ?", orderId);
        assertEquals("AWAITING_ASSIGNMENT", incident.get("recovery_status"));
        assertNull(incident.get("recovery_assigned_to_user_id"));
        long incidentId = ((Number) incident.get("id")).longValue();
        assertTrue(timelineEvents(incidentId).contains("RECOVERY_NO_CANDIDATES"));

        DroneParcelIncidentResponse assigned = incidentService.assignRecovery(incidentId, ADMIN, "ADMIN",
                new AssignDroneRecoveryRequest(TECH_NEAR, LOCKER_A, "Gần nhất trên bản đồ"));
        assertEquals("ASSIGNED", assigned.recoveryStatus());
        // Admin phân công lần đầu ⇒ khách biết có KTV đi tìm; đổi người sau đó thì không báo lại.
        assertEquals(1, notifications().stream().filter(n -> n.userId() == SENDER
                && "DRONE_INCIDENT_TECHNICIAN_ASSIGNED".equals(n.type())).count());
        incidentService.assignRecovery(incidentId, ADMIN, "ADMIN",
                new AssignDroneRecoveryRequest(TECH_NEAR, LOCKER_A, "Giao lại cùng người"));
        assertEquals(1, notifications().stream().filter(n -> n.userId() == SENDER
                && "DRONE_INCIDENT_TECHNICIAN_ASSIGNED".equals(n.type())).count());
    }

    @Test
    void adminAssignmentWithdrawsOpenOffers() {
        long orderId = flyingOrder("EN_ROUTE");
        lenient().when(lockerDroneClient.recoveryCandidates(anyDouble(), anyDouble(), eq(5000.0)))
                .thenReturn(ApiResponse.ok(List.of(candidate(LOCKER_TECH_1, "LOCKER_TECHNICIAN", 900, LOCKER_C))));
        LocalDateTime now = LocalDateTime.now();
        stationaryTrack(orderId, "EN_ROUTE", now, 12);
        detector.sweep(now);
        long incidentId = jdbc.queryForObject(
                "select id from order_schema.drone_parcel_incidents where order_id = ?", Long.class, orderId);

        incidentService.assignRecovery(incidentId, ADMIN, "ADMIN",
                new AssignDroneRecoveryRequest(TECH_NEAR, LOCKER_A, null));

        assertEquals(List.of("WITHDRAWN"), offerStatuses(incidentId));
        assertThrows(BusinessException.class, () -> incidentService.claimRecovery(incidentId, LOCKER_TECH_1));
    }

    @Test
    void movingDroneNearTheReceiverLockerOrAlreadyStoppedFeatureNeverOpensAnIncident() {
        long orderId = flyingOrder("EN_ROUTE");
        LocalDateTime now = LocalDateTime.now();
        // Đang bay đều: mỗi 30 giây đi ~110 m.
        for (int step = 0; step <= 24; step++) {
            track(orderId, "EN_ROUTE", now.minusSeconds(720 - step * 30L), 10.7000 + step * 0.001, 106.7050);
        }
        detector.sweep(now);
        assertEquals(0, incidents());

        // Đứng yên nhưng ngay trên tủ nhận (đang chờ ô tủ / hạ cánh) — không tính.
        jdbc.execute("TRUNCATE order_schema.drone_flight_track_points RESTART IDENTITY");
        for (int second = 11 * 60; second >= 0; second -= 30) {
            track(orderId, "APPROACHING", now.minusSeconds(second), 10.7201, 106.7100);
        }
        detector.sweep(now);
        assertEquals(0, incidents());

        // Admin tắt (0 phút) ⇒ không quét.
        jdbc.execute("TRUNCATE order_schema.drone_flight_track_points RESTART IDENTITY");
        stationaryTrack(orderId, "EN_ROUTE", now, 15);
        settings.update(Map.of(OrderSettingsCatalog.DRONE_STALL_MINUTES, 0), null);
        detector.sweep(now);
        assertEquals(0, incidents());
    }

    @Test
    void stallOnTheReturnFlightFaultsTheDroneWithoutTouchingTheOrder() {
        long orderId = flyingOrder("EN_ROUTE");
        LocalDateTime now = LocalDateTime.now();
        jdbc.update("update order_schema.drone_missions set status = 'DEPOSITED', return_status = 'RETURNING', "
                + "return_station_id = ?, return_started_at = ? where order_id = ?", LOCKER_A, now.minusMinutes(14), orderId);
        jdbc.update("update order_schema.orders set delivery_stage = 'READY_FOR_PICKUP' where id = ?", orderId);
        setDroneStatus(DRONE_A1, "RETURNING");
        stationaryTrack(orderId, "RETURNING", now, 11);

        detector.sweep(now);

        assertEquals("OVERDUE", mission(orderId).getReturnStatus());
        assertEquals("FAULT", drones.get(DRONE_A1).status());
        ArgumentCaptor<DroneStatusTransitionRequest> transition = ArgumentCaptor.forClass(DroneStatusTransitionRequest.class);
        verify(lockerDroneClient, atLeastOnce()).transitionDroneStatus(eq(DRONE_A1), transition.capture());
        DroneStatusTransitionRequest fault = transition.getAllValues().stream()
                .filter(value -> "FAULT".equals(value.status())).findFirst().orElseThrow();
        assertEquals("RETURNING", fault.expectedStatus());
        assertEquals(true, fault.createFaultReport());
        assertTrue(fault.reason().contains("đứng yên một chỗ 11 phút") && fault.reason().contains("bay về trạm")
                && fault.reason().contains("10.710000, 106.705000"), fault.reason());
        // Đơn và khách không bị đụng: không sự cố, chặng đơn giữ nguyên.
        assertEquals(0, incidents());
        assertEquals("READY_FOR_PICKUP", order(orderId).getDeliveryStage());
        assertTrue(notifications().stream().noneMatch(n -> n.userId() == SENDER));
        assertTrue(notifications().stream().anyMatch(n -> n.userId() == TECH_NEAR
                && n.title().contains("Drone dừng bất thường khi bay về")));
    }

    /// Phiếu sự cố trên app khách: thấy mã + trạng thái đơn giao lại ("đơn của bạn đang được giao lại ORD-…"), không
    /// thấy PIN ô cất kiện ở trạm; khách là chủ đơn xem được kể cả khi tài khoản còn vai trò KTV tủ; người ngoài bị chặn.
    @Test
    void customerSeesRedeliveryOrderButNeverTheStationBoxPin() {
        long orderId = flyingOrder("EN_ROUTE");
        LocalDateTime now = LocalDateTime.now();
        stationaryTrack(orderId, "EN_ROUTE", now, 11);
        detector.sweep(now);
        long incidentId = jdbc.queryForObject(
                "select id from order_schema.drone_parcel_incidents where order_id = ?", Long.class, orderId);

        // Như luồng thật: ô nhận chuyển sang đơn giao lại (đơn cũ bỏ giữ ô) ⇒ tủ nhận lại có ô drone trống.
        boxStatus.put(DEST_BOX, "AVAILABLE");
        long redeliveryId = bookedAndPickedUpBy(TECH_NEAR);
        String redeliveryCode = order(redeliveryId).getOrderCode();
        jdbc.update("update order_schema.drone_parcel_incidents set recovery_outcome = 'FOUND', parcel_status = 'FOUND', "
                        + "redelivery_status = 'PREPARING', redelivery_order_id = ?, recovery_box_id = 905, "
                        + "recovery_box_number = 5, recovery_box_pin = '456789' where id = ?",
                redeliveryId, incidentId);

        DroneParcelIncidentResponse mine = incidentService.listForCustomer(SENDER).stream()
                .filter(item -> item.id() == incidentId).findFirst().orElseThrow();
        assertEquals(redeliveryId, mine.redeliveryOrderId());
        assertEquals(redeliveryCode, mine.redeliveryOrderCode());
        assertEquals(order(redeliveryId).getStatus(), mine.redeliveryOrderStatus());
        assertEquals(order(redeliveryId).getDeliveryStage(), mine.redeliveryDeliveryStage());
        assertEquals(5, mine.recoveryBoxNumber());
        assertNull(mine.recoveryBoxPin(), "khách không được thấy PIN ô cất kiện ở trạm");
        assertTrue(mine.recoveryTrackPoints().isEmpty());

        DroneParcelIncidentResponse single = incidentService.getForCustomer(incidentId, SENDER);
        assertEquals(redeliveryCode, single.redeliveryOrderCode());
        assertNull(single.recoveryBoxPin());
        BusinessException stranger = assertThrows(BusinessException.class,
                () -> incidentService.getForCustomer(incidentId, 99_999L));
        assertEquals("INCIDENT_FORBIDDEN", stranger.getCode());

        // Admin / KTV vẫn thấy PIN để mở ô lấy kiện.
        assertEquals("456789", incidentService.get(incidentId, 1L, "ADMIN").recoveryBoxPin());
        assertEquals(redeliveryCode, incidentService.get(incidentId, 1L, "ADMIN").redeliveryOrderCode());
    }

    @Test
    void stallTestModeOpensAnIncidentForADroneStillPreparingRightAtTheSourceLocker() {
        long orderId = flyingOrder("LAUNCHING");
        LocalDateTime now = LocalDateTime.now();
        // Autopilot chưa bao giờ báo đã cất cánh nên chặng vẫn LAUNCHING; drone đứng ngay trên tủ gửi A 11 phút.
        for (int second = 11 * 60; second >= 0; second -= 30) {
            track(orderId, "LAUNCHING", now.minusSeconds(second), 10.7010 + (second % 60 == 0 ? 0.00002 : 0), 106.7000);
        }

        // Chế độ thường: chặng chuẩn bị cất cánh và vùng quanh tủ không tính.
        detector.sweep(now);
        assertEquals(0, incidents());

        settings.update(Map.of(OrderSettingsCatalog.DRONE_STALL_TEST_ENABLED, true), null);
        assertEquals(false, settings.getBoolean(OrderSettingsCatalog.DRONE_DEMO_ENABLED), "test mode turns the simulator off");
        try {
            detector.sweep(now);

            Map<String, Object> incident = jdbc.queryForMap(
                    "select incident_kind, stall_reason, auto_detected, reason from order_schema.drone_parcel_incidents "
                            + "where order_id = ?", orderId);
            assertEquals("DRONE_STALLED", incident.get("incident_kind"));
            assertEquals("STATIONARY", incident.get("stall_reason"));
            assertEquals(true, incident.get("auto_detected"));
            assertTrue(String.valueOf(incident.get("reason")).contains("chế độ thử sự cố đứng yên"),
                    String.valueOf(incident.get("reason")));
            assertEquals("DROP_REPORTED", mission(orderId).getStatus());
        } finally {
            settings.update(Map.of(OrderSettingsCatalog.DRONE_STALL_TEST_ENABLED, false), null);
        }
        assertEquals(true, settings.getBoolean(OrderSettingsCatalog.DRONE_DEMO_ENABLED), "turning it off restores the simulator");
    }

    @Test
    void stallTestModeWaitsWhileThePiNoLongerSendsGps() {
        long orderId = flyingOrder("EN_ROUTE");
        LocalDateTime now = LocalDateTime.now();
        // Đứng yên 11 phút nhưng điểm cuối đã cách 2 phút: Pi không còn gửi GPS kèm kết nối Pixhawk.
        for (int second = 13 * 60; second >= 120; second -= 30) {
            track(orderId, "EN_ROUTE", now.minusSeconds(second), STALL_LAT, STALL_LNG);
        }
        settings.update(Map.of(OrderSettingsCatalog.DRONE_STALL_TEST_ENABLED, true), null);
        try {
            detector.sweep(now);
            assertEquals(0, incidents());
        } finally {
            settings.update(Map.of(OrderSettingsCatalog.DRONE_STALL_TEST_ENABLED, false), null);
        }
    }

    // ------------------------------------------------------------------ helpers

    /// Đơn thật (STANDARD) đã phóng drone A1, đang ở chặng {@code stage}.
    private long flyingOrder(String stage) {
        bothTechniciansOnDuty();
        long orderId = bookedAndPickedUpBy(TECH_NEAR);
        maintenanceService.accept(orderId, TECH_NEAR, "acc-" + orderId, new AcceptDroneOrderRequest(DRONE_A1));
        maintenanceService.confirmLoading(orderId, TECH_NEAR, "load-" + orderId,
                new ConfirmDroneLoadingRequest(1200, null, true, true, true, null));
        maintenanceService.launch(orderId, TECH_NEAR, "launch-" + orderId);
        jdbc.update("update order_schema.drone_missions set status = ? where order_id = ?", stage, orderId);
        jdbc.update("update order_schema.orders set delivery_stage = ? where id = ?", stage, orderId);
        setDroneStatus(DRONE_A1, "IN_FLIGHT");
        clearInvocations(notificationClient, lockerDroneClient);
        return orderId;
    }

    private void stationaryTrack(long orderId, String stage, LocalDateTime now, int minutes) {
        for (int second = minutes * 60; second >= 0; second -= 30) {
            track(orderId, stage, now.minusSeconds(second), STALL_LAT, STALL_LNG);
        }
    }

    private void track(long orderId, String stage, LocalDateTime at, double latitude, double longitude) {
        jdbc.update("insert into order_schema.drone_flight_track_points "
                        + "(order_id, mission_id, drone_code, stage, latitude, longitude, source, recorded_at) "
                        + "values (?, ?, 'DRONE-A1', ?, ?, ?, 'DRONE', ?)",
                orderId, mission(orderId).getId(), stage, latitude, longitude, at);
    }

    private static RecoveryCandidate candidate(long technicianId, String type, int distanceM, Long lockerId) {
        return new RecoveryCandidate(technicianId, type, distanceM, lockerId, STALL_LAT, STALL_LNG, LocalDateTime.now());
    }

    private List<String> offerStatuses(long incidentId) {
        return jdbc.queryForList("select status from order_schema.drone_recovery_offers where incident_id = ? "
                + "order by distance_m", String.class, incidentId);
    }

    private List<String> timelineEvents(long incidentId) {
        return jdbc.queryForList("select event_type from order_schema.drone_incident_timeline where incident_id = ? "
                + "order by id", String.class, incidentId);
    }

    private int incidents() {
        return jdbc.queryForObject("select count(*) from order_schema.drone_parcel_incidents", Integer.class);
    }

    private List<NotificationRequest> notifications() {
        ArgumentCaptor<NotificationRequest> sent = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(notificationClient, atLeastOnce()).requestNotification(sent.capture());
        return sent.getAllValues();
    }
}
