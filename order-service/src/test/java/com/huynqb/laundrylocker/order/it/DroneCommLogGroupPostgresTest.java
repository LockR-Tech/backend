package com.huynqb.laundrylocker.order.it;

import com.huynqb.laundrylocker.order.service.DroneCommLogGroupService;
import com.huynqb.laundrylocker.order.service.DroneCommLogGroupService.Category;
import com.huynqb.laundrylocker.order.service.DroneCommLogGroupService.Filter;
import com.huynqb.laundrylocker.order.service.DroneCommLogGroupService.Group;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// SQL gom nhật ký drone ↔ tủ chạy trên Postgres thật (schema do Flyway dựng), cùng kết quả với test H2.
class DroneCommLogGroupPostgresTest extends OrderServicePostgresTestBase {

    private static final String DRONE = "DRONE-IT-GROUP";
    private static final Filter MINE = new Filter(null, DRONE, null, null, null);
    private static final LocalDateTime T0 = LocalDateTime.of(2026, 11, 29, 12, 0, 0);

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private DroneCommLogGroupService service;

    @BeforeEach
    void seed() {
        jdbc.update("INSERT INTO order_schema.drone_delivery_sessions (session_id, order_id, mission_id, drone_id, locker_id, "
                + "compartment_id, mode, state, created_at) VALUES ('IT-LT-1', 0, 0, ?, 7, 40, 'LID_TEST', 'COMPLETED', ?)",
                DRONE, T0.plusMinutes(10).plusSeconds(1));
        log(T0, "TARGET_REQUEST", null, 990501L, "SUCCESS", null, "Gửi mục tiêu");
        log(T0.plusMinutes(30), "LID_OPEN_FAILED", "IT-S", 990501L, "FAILED", "LID_TIMEOUT", "Tủ không phản hồi");
        log(T0.plusMinutes(10), "TARGET_REQUEST", null, null, "SUCCESS", null, "Chế độ thử nắp: gửi mục tiêu ô 3");
        log(T0.plusMinutes(10).plusSeconds(50), "LID_CLOSED", "IT-LT-1", null, "SUCCESS", null, "Nắp đã đóng");
        log(T0.plusMinutes(20), "SERVO_TEST_REQUESTED", "SERVOTEST-IT", null, "PENDING", null, "Xoay thử");
        log(T0.plusMinutes(40), "MARKER_DETECTED", null, null, "REJECTED", "NO_ACTIVE_MISSION", "Không có nhiệm vụ");
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM order_schema.drone_locker_comm_logs WHERE drone_id = ?", DRONE);
        jdbc.update("DELETE FROM order_schema.drone_delivery_sessions WHERE drone_id = ?", DRONE);
    }

    @Test
    void groupsCountsAndLogsRunOnRealPostgres() {
        assertEquals(Map.of(Category.ORDER, 1L, Category.LID_TEST, 1L, Category.SERVO_TEST, 1L, Category.OTHER, 1L),
                service.counts(MINE));

        Group order = service.groups(Category.ORDER, MINE, 0, 20).content().get(0);
        assertEquals("O990501", order.key());
        assertEquals(2, order.messageCount());
        assertEquals(1, order.errorCount());
        assertEquals(T0, order.firstAt());
        assertEquals("LID_OPEN_FAILED", order.latest().getEventType());

        Group lidTest = service.groups(Category.LID_TEST, MINE, 0, 20).content().get(0);
        assertEquals("SIT-LT-1", lidTest.key());
        assertEquals(List.of("LID_CLOSED", "TARGET_REQUEST"),
                service.logs(lidTest.key(), MINE).stream().map(log -> log.getEventType()).toList());

        assertEquals(1, service.groups(Category.SERVO_TEST, new Filter(null, DRONE, 7L, "SERVO_TEST_REQUESTED", "PENDING"), 0, 20)
                .totalElements());
        assertEquals(1, service.groups(Category.ORDER, new Filter("990501", DRONE, null, null, null), 0, 20).totalElements());
    }

    private void log(LocalDateTime at, String event, String session, Long order, String status, String code, String message) {
        jdbc.update("INSERT INTO order_schema.drone_locker_comm_logs (timestamp, event_type, session_id, order_id, drone_id, "
                        + "locker_id, direction, processing_status, error_code, error_message) VALUES (?, ?, ?, ?, ?, 7, 'INBOUND', ?, ?, ?)",
                at, event, session, order, DRONE, status, code, message);
    }
}
