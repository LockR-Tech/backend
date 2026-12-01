package com.huynqb.laundrylocker.order.repository;

import com.huynqb.laundrylocker.common.dto.PageResponse;
import com.huynqb.laundrylocker.order.model.DroneDeliverySession;
import com.huynqb.laundrylocker.order.model.DroneLockerCommLog;
import com.huynqb.laundrylocker.order.service.DroneCommLogGroupService;
import com.huynqb.laundrylocker.order.service.DroneCommLogGroupService.Category;
import com.huynqb.laundrylocker.order.service.DroneCommLogGroupService.Filter;
import com.huynqb.laundrylocker.order.service.DroneCommLogGroupService.Group;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Nhật ký drone ↔ tủ gom theo mục đích, chạy trên H2: mỗi đơn / lượt thử nắp / lượt thử servo một nhóm,
/// phân trang theo nhóm, bộ lọc, số nhóm từng mục đích.
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(DroneCommLogGroupService.class)
@TestPropertySource(properties = {
        "spring.flyway.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:comm-log-groups;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=false;INIT=CREATE SCHEMA IF NOT EXISTS order_schema",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.hbm2ddl.create_namespaces=true"
})
class DroneCommLogGroupJpaTest {

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 11, 29, 12, 0, 0);
    private static final Filter ALL = new Filter(null, null, null, null, null);

    @Autowired
    private TestEntityManager em;
    @Autowired
    private DroneCommLogGroupService service;

    @BeforeEach
    void seed() {
        // Đơn 501: hai thông điệp trước và sau một lượt thử nắp, một thông điệp chỉ có phiên (chưa gắn đơn).
        session("SES-501", 501L, "REAL_OUTDOOR", "DRONE-01", T0);
        log(T0, "TARGET_REQUEST", null, 501L, "DRONE-01", "SUCCESS", null, "Gửi mục tiêu");
        log(T0.plusSeconds(5), "MARKER_DETECTED", "SES-501", null, "DRONE-01", "SUCCESS", null, "Thấy mã");
        log(T0.plusMinutes(30), "LID_CLOSED", "SES-501", 501L, "DRONE-01", "SUCCESS", null, "Nắp đã đóng");
        // Đơn 502: có lỗi.
        log(T0.plusMinutes(2), "LID_OPEN_FAILED", "SES-502", 502L, "DRONE-02", "FAILED", "LID_TIMEOUT", "Tủ không phản hồi");

        // Một lượt thử nắp: drone hỏi ô đích (không có phiên) ngay trước khi phiên mở.
        session("LT-1", 0L, "LID_TEST", "DRONE-01", T0.plusMinutes(10).plusSeconds(1));
        log(T0.plusMinutes(10), "TARGET_REQUEST", null, null, "DRONE-01", "SUCCESS", null, "Chế độ thử nắp: gửi mục tiêu ô 3");
        log(T0.plusMinutes(10).plusSeconds(1), "MARKER_DETECTED", "LT-1", null, "DRONE-01", "SUCCESS", null, "Chế độ thử nắp: thấy mã");
        log(T0.plusMinutes(10).plusSeconds(50), "LID_CLOSED", "LT-1", null, "DRONE-01", "SUCCESS", null, "Nắp đã đóng");
        // Thử nắp đang tắt: không có phiên nào gần đó ⇒ đứng riêng, vẫn thuộc thử nắp.
        log(T0.plusHours(5), "MARKER_DETECTED", null, null, "DRONE-01", "REJECTED", "LID_TEST_DISABLED", "Chế độ thử nắp đang tắt — bỏ qua");

        // Hai lượt thử servo.
        log(T0.plusMinutes(20), "SERVO_TEST_REQUESTED", "SERVOTEST-A", null, "DRONE-01", "SUCCESS", null, "Xoay thử");
        log(T0.plusMinutes(20).plusSeconds(6), "SERVO_TEST_COMPLETED", "SERVOTEST-A", null, "DRONE-01", "SUCCESS", null, "Xong");
        log(T0.plusMinutes(21), "SERVO_TEST_REQUESTED", "SERVOTEST-B", null, "DRONE-02", "PENDING", null, "Xoay thử");

        // Không thuộc mục đích nào.
        log(T0.plusMinutes(40), "MARKER_DETECTED", null, null, "DRONE-03", "REJECTED", "NO_ACTIVE_MISSION", "Không có nhiệm vụ");
        em.flush();
        em.clear();
    }

    @Test
    void eachOrderIsOneGroupWithEveryMessageIncludingSessionOnlyOnes() {
        PageResponse<Group> page = service.groups(Category.ORDER, ALL, 0, 20);

        assertEquals(2, page.totalElements());
        Group first = page.content().get(0);
        assertEquals("O501", first.key());
        assertEquals(501L, first.orderId());
        assertEquals(3, first.messageCount());
        assertEquals(0, first.errorCount());
        assertEquals(T0, first.firstAt());
        assertEquals(T0.plusMinutes(30), first.lastAt());
        assertEquals("LID_CLOSED", first.latest().getEventType());
        Group second = page.content().get(1);
        assertEquals("O502", second.key());
        assertEquals(1, second.errorCount());

        assertEquals(List.of("LID_CLOSED", "MARKER_DETECTED", "TARGET_REQUEST"), events(service.logs("O501", ALL)));
    }

    @Test
    void groupsArePagedSoAGroupIsNeverSplit() {
        PageResponse<Group> page0 = service.groups(Category.ORDER, ALL, 0, 1);
        PageResponse<Group> page1 = service.groups(Category.ORDER, ALL, 1, 1);

        assertEquals(2, page0.totalPages());
        assertEquals(List.of("O501"), page0.content().stream().map(Group::key).toList());
        assertEquals(3, page0.content().get(0).messageCount());
        assertEquals(List.of("O502"), page1.content().stream().map(Group::key).toList());
    }

    @Test
    void lidTestRunsIncludeTheTargetRequestSentJustBeforeTheSession() {
        PageResponse<Group> page = service.groups(Category.LID_TEST, ALL, 0, 20);

        assertEquals(2, page.totalElements());
        Group lonely = page.content().get(0);
        assertTrue(lonely.key().startsWith("L"));
        assertEquals(1, lonely.messageCount());
        assertEquals(1, lonely.errorCount());
        Group run = page.content().get(1);
        assertEquals("SLT-1", run.key());
        assertEquals(3, run.messageCount());
        assertNull(run.orderId());
        assertEquals(List.of("LID_CLOSED", "MARKER_DETECTED", "TARGET_REQUEST"), events(service.logs("SLT-1", ALL)));
    }

    @Test
    void servoTestsAreGroupedPerRunAndOthersStandAlone() {
        assertEquals(List.of("SSERVOTEST-B", "SSERVOTEST-A"),
                service.groups(Category.SERVO_TEST, ALL, 0, 20).content().stream().map(Group::key).toList());
        List<Group> others = service.groups(Category.OTHER, ALL, 0, 20).content();
        assertEquals(1, others.size());
        assertEquals("NO_ACTIVE_MISSION", others.get(0).latest().getErrorCode());
    }

    @Test
    void countsMatchTheGroupsOfEachTabUnderTheSameFilter() {
        assertEquals(Map.of(Category.ORDER, 2L, Category.LID_TEST, 2L, Category.SERVO_TEST, 2L, Category.OTHER, 1L),
                service.counts(ALL));
        Filter drone2 = new Filter(null, "drone-02", null, null, null);
        assertEquals(Map.of(Category.ORDER, 1L, Category.LID_TEST, 0L, Category.SERVO_TEST, 1L, Category.OTHER, 0L),
                service.counts(drone2));
        for (Category category : Category.values()) {
            assertEquals(service.counts(drone2).get(category), service.groups(category, drone2, 0, 20).totalElements());
        }
    }

    @Test
    void filtersByOrderIdEventAndStatusFamily() {
        assertEquals(1, service.groups(Category.ORDER, new Filter("502", null, null, null, null), 0, 20).totalElements());
        assertEquals(0, service.groups(Category.ORDER, new Filter("ORD-KHONG-CO", null, null, null, null), 0, 20).totalElements());
        assertEquals(List.of("O502"), service.groups(Category.ORDER, new Filter(null, null, null, null, "FAILED"), 0, 20)
                .content().stream().map(Group::key).toList());
        assertEquals(List.of("SSERVOTEST-B"), service.groups(Category.SERVO_TEST,
                new Filter(null, null, null, null, "PROCESSING"), 0, 20).content().stream().map(Group::key).toList());
        assertEquals(List.of("SSERVOTEST-A"), service.groups(Category.SERVO_TEST,
                new Filter(null, null, null, "SERVO_TEST_COMPLETED", null), 0, 20).content().stream().map(Group::key).toList());
        // Ký tự đại diện của LIKE trong ô lọc được hiểu nguyên văn.
        assertEquals(0L, service.counts(new Filter(null, "%", null, null, null)).get(Category.ORDER));
    }

    private static List<String> events(List<DroneLockerCommLog> logs) {
        return logs.stream().map(DroneLockerCommLog::getEventType).toList();
    }

    private void session(String id, Long orderId, String mode, String drone, LocalDateTime createdAt) {
        DroneDeliverySession session = new DroneDeliverySession();
        session.setSessionId(id);
        session.setOrderId(orderId);
        session.setMissionId(0L);
        session.setDroneId(drone);
        session.setLockerId(7L);
        session.setCompartmentId(40L);
        session.setMode(mode);
        session.setState(DroneDeliverySession.OPEN_LID_REQUESTED);
        em.persistAndFlush(session);
        // @PrePersist luôn đặt giờ hiện tại ⇒ sửa lại bằng SQL.
        em.getEntityManager().createNativeQuery(
                        "UPDATE order_schema.drone_delivery_sessions SET created_at = :at WHERE session_id = :id")
                .setParameter("at", createdAt).setParameter("id", id).executeUpdate();
    }

    private void log(LocalDateTime at, String event, String sessionId, Long orderId, String drone, String status,
                     String errorCode, String message) {
        DroneLockerCommLog log = new DroneLockerCommLog();
        log.setTimestamp(at);
        log.setEventType(event);
        log.setSessionId(sessionId);
        log.setOrderId(orderId);
        log.setDroneId(drone);
        log.setLockerId(7L);
        log.setDirection("INBOUND");
        log.setProcessingStatus(status);
        log.setErrorCode(errorCode);
        log.setErrorMessage(message);
        em.persist(log);
    }
}
