package com.huynqb.laundrylocker.locker.service;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.common.dto.UserSummary;
import com.huynqb.laundrylocker.common.event.DomainEvent;
import com.huynqb.laundrylocker.common.event.DomainEventNames;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.locker.client.IotClient;
import com.huynqb.laundrylocker.locker.client.OrderClient;
import com.huynqb.laundrylocker.locker.client.UserClient;
import com.huynqb.laundrylocker.locker.dto.CompleteScheduleRequest;
import com.huynqb.laundrylocker.locker.dto.InspectionItemResult;
import com.huynqb.laundrylocker.locker.model.*;
import com.huynqb.laundrylocker.locker.repository.*;
import com.huynqb.laundrylocker.locker.settings.TestLockerRules;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/// Luồng 4b: kiểm tra định kỳ ĐẠT/KHÔNG ĐẠT theo từng mục, phiếu tự sinh và nhắc hạn.
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LockerServiceInspectionTest {

    private static final long LOCKER_ID = 10L;
    private static final long SCHEDULE_ID = 3L;
    private static final long TECH = 42L;
    private static final long OTHER_TECH = 43L;
    private static final String CHECKLIST = "Khoá điện; Cảm biến cửa\nMàn hình";

    @Mock private LockerUnitRepository lockerRepository;
    @Mock private LockerBoxRepository boxRepository;
    @Mock private LockerReportRepository reportRepository;
    @Mock private RepairLogRepository repairLogRepository;
    @Mock private MaintenanceScheduleRepository scheduleRepository;
    @Mock private MaintenanceInspectionLogRepository inspectionLogRepository;
    @Mock private LockerReportRatingRepository ratingRepository;
    @Mock private DroneUnitRepository droneUnitRepository;
    @Mock private DroneDeviceRepository droneDeviceRepository;
    @Mock private DroneMaintenanceLogRepository droneMaintenanceLogRepository;
    @Mock private DroneIotLogRepository droneIotLogRepository;
    @Mock private IotClient iotClient;
    @Mock private UserClient userClient;
    @Mock private OrderClient orderClient;
    @Mock private ReportAttachmentService attachmentService;
    @Mock private RabbitTemplate rabbitTemplate;
    @Mock private TechnicianPresenceRepository presenceRepository;

    private LockerService service;
    private MaintenanceSchedule schedule;
    private LocalDateTime originalDue;

    @BeforeEach
    void setUp() {
        service = new LockerService(
                lockerRepository, boxRepository, reportRepository, repairLogRepository, scheduleRepository,
                inspectionLogRepository, ratingRepository, droneUnitRepository, droneDeviceRepository, droneMaintenanceLogRepository,
                droneIotLogRepository,
                iotClient, userClient, orderClient, attachmentService, rabbitTemplate, TestLockerRules.defaults(),
                presenceRepository);
        LockerUnit locker = new LockerUnit();
        locker.setId(LOCKER_ID);
        locker.setName("Tủ A");
        locker.setStatus("ACTIVE");
        when(lockerRepository.findById(LOCKER_ID)).thenReturn(Optional.of(locker));

        originalDue = LocalDateTime.now().minusHours(2);
        schedule = new MaintenanceSchedule();
        schedule.setId(SCHEDULE_ID);
        schedule.setLockerId(LOCKER_ID);
        schedule.setTitle("Kiểm tra tháng");
        schedule.setIntervalDays(30);
        schedule.setNextDueAt(originalDue);
        schedule.setChecklist(CHECKLIST);
        schedule.setAssignedTechnicianId(TECH);
        schedule.setActive(true);
        when(scheduleRepository.findById(SCHEDULE_ID)).thenReturn(Optional.of(schedule));
        when(scheduleRepository.save(any(MaintenanceSchedule.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(reportRepository.save(any(LockerReport.class))).thenAnswer(invocation -> {
            LockerReport report = invocation.getArgument(0);
            if (report.getId() == null) {
                report.setId(200L);
            }
            return report;
        });
        when(userClient.getUser(TECH)).thenReturn(ApiResponse.ok(user(TECH, "LOCKER_TECHNICIAN")));
    }

    @Test
    void checklistIsSplitByLinesOrSemicolons() {
        assertEquals(List.of("Khoá điện", "Cảm biến cửa", "Màn hình"), LockerService.checklistItems(CHECKLIST));
        assertEquals(List.of(), LockerService.checklistItems("  "));
    }

    @Test
    void droneTechnicianCannotReadOrCompleteLockerSchedule() {
        BusinessException readError = assertThrows(
                BusinessException.class,
                () -> service.requireScheduleTarget(SCHEDULE_ID, "DRONE"));
        assertEquals("SCHEDULE_TARGET_FORBIDDEN", readError.getCode());

        BusinessException completeError = assertThrows(
                BusinessException.class,
                () -> service.completeSchedule(
                        SCHEDULE_ID, items("PASS", "PASS", "PASS"), TECH, false, "DRONE"));
        assertEquals("SCHEDULE_TARGET_FORBIDDEN", completeError.getCode());
        verify(scheduleRepository, never()).save(any(MaintenanceSchedule.class));
    }

    @Test
    void allItemsPassingAdvancesTheDueDate() {
        var response = service.completeSchedule(
                SCHEDULE_ID, items("PASS", "PASS", "NA"), TECH, false);

        assertEquals("PASSED", schedule.getLastResult());
        assertTrue(schedule.getNextDueAt().isAfter(LocalDateTime.now().plusDays(29)));
        assertNull(schedule.getPendingReportId());
        verify(reportRepository, never()).save(any(LockerReport.class));
        assertEquals(List.of("Khoá điện", "Cảm biến cửa", "Màn hình"), response.checklistItems());
        MaintenanceInspectionLog log = savedLog();
        assertEquals("PASSED", log.getStatus());
        assertTrue(log.getChecklistResults().contains("\"result\":\"NA\""));
    }

    @Test
    void aFailingItemKeepsTheDueDateAndOpensATicketForTheInspector() {
        service.completeSchedule(SCHEDULE_ID, items("PASS", "FAIL", "PASS"), TECH, false);

        assertEquals("FAILED", schedule.getLastResult());
        assertEquals(originalDue, schedule.getNextDueAt());
        assertEquals(200L, schedule.getPendingReportId());
        ArgumentCaptor<LockerReport> report = ArgumentCaptor.forClass(LockerReport.class);
        verify(reportRepository, atLeastOnce()).save(report.capture());
        LockerReport ticket = report.getValue();
        assertEquals(ReportCategory.LOCKER, ticket.getCategory());
        assertEquals(TECH, ticket.getAssignedToUserId());
        assertEquals("IN_PROGRESS", ticket.getStatus());
        assertEquals(SCHEDULE_ID, ticket.getScheduleId());
        assertTrue(ticket.getDescription().contains("Cảm biến cửa"));
        assertEquals(200L, savedLog().getCreatedReportId());
    }

    @Test
    void failingWithAFaultyBoxMarksThatBoxThroughTheFaultFlow() {
        LockerBox box = new LockerBox();
        box.setId(5L);
        box.setLockerId(LOCKER_ID);
        box.setBoxNumber(2);
        box.setStatus("AVAILABLE");
        when(boxRepository.findById(5L)).thenReturn(Optional.of(box));

        service.completeSchedule(SCHEDULE_ID, items(5L, "FAIL", "PASS", "PASS"), TECH, false);

        assertEquals("FAULT", box.getStatus());
        ArgumentCaptor<LockerReport> report = ArgumentCaptor.forClass(LockerReport.class);
        verify(reportRepository, atLeastOnce()).save(report.capture());
        assertEquals(ReportCategory.BOX, report.getValue().getCategory());
        assertEquals(5L, report.getValue().getBoxId());

        LockerBox elsewhere = new LockerBox();
        elsewhere.setId(6L);
        elsewhere.setLockerId(99L);
        when(boxRepository.findById(6L)).thenReturn(Optional.of(elsewhere));
        schedule.setPendingReportId(null);
        assertEquals(
                "FAULT_BOX_NOT_IN_LOCKER",
                assertThrows(BusinessException.class,
                        () -> service.completeSchedule(SCHEDULE_ID, items(6L, "FAIL", "PASS", "PASS"), TECH, false))
                        .getCode());
    }

    @Test
    void itemsMustMatchTheSchedulesChecklist() {
        CompleteScheduleRequest missing = request(null, List.of(
                new InspectionItemResult("Khoá điện", "PASS", null)));
        assertEquals("CHECKLIST_INCOMPLETE",
                assertThrows(BusinessException.class,
                        () -> service.completeSchedule(SCHEDULE_ID, missing, TECH, false)).getCode());

        CompleteScheduleRequest unknown = request(null, List.of(
                new InspectionItemResult("Khoá điện", "PASS", null),
                new InspectionItemResult("Cảm biến cửa", "PASS", null),
                new InspectionItemResult("Màn hình", "PASS", null),
                new InspectionItemResult("Bánh xe", "PASS", null)));
        assertEquals("CHECKLIST_ITEM_UNKNOWN",
                assertThrows(BusinessException.class,
                        () -> service.completeSchedule(SCHEDULE_ID, unknown, TECH, false)).getCode());

        assertEquals("INSPECTION_ITEM_RESULT_INVALID",
                assertThrows(BusinessException.class,
                        () -> service.completeSchedule(SCHEDULE_ID, items("PASS", "OK", "PASS"), TECH, false))
                        .getCode());
        assertEquals(originalDue, schedule.getNextDueAt());
    }

    @Test
    void onlyTheAssignedTechnicianOrAnAdminCompletes() {
        assertEquals("SCHEDULE_NOT_ASSIGNED",
                assertThrows(BusinessException.class,
                        () -> service.completeSchedule(SCHEDULE_ID, items("PASS", "PASS", "PASS"), OTHER_TECH, false))
                        .getCode());

        service.completeSchedule(SCHEDULE_ID, items("PASS", "PASS", "PASS"), 1L, true);
        assertEquals("PASSED", schedule.getLastResult());
    }

    // Admin ghi hộ trên web: phiếu giao cho KTV phụ trách lịch, không giao cho tài khoản admin.
    @Test
    void adminRecordedFailureGoesToTheSchedulesTechnicianNotTheAdmin() {
        service.completeSchedule(SCHEDULE_ID, items("FAIL", "PASS", "PASS"), 1L, true);

        ArgumentCaptor<LockerReport> report = ArgumentCaptor.forClass(LockerReport.class);
        verify(reportRepository, atLeastOnce()).save(report.capture());
        assertEquals(TECH, report.getValue().getAssignedToUserId());
        assertEquals(TECH, savedLog().getTechnicianId());

        schedule.setPendingReportId(null);
        schedule.setAssignedTechnicianId(null);
        clearInvocations(reportRepository);
        service.completeSchedule(SCHEDULE_ID, items("FAIL", "PASS", "PASS"), 1L, true);

        verify(reportRepository, atLeastOnce()).save(report.capture());
        assertNull(report.getValue().getAssignedToUserId());
        assertEquals("OPEN", report.getValue().getStatus());
    }

    @Test
    void aScheduleWaitingOnItsTicketCannotBeReinspected() {
        schedule.setPendingReportId(200L);
        LockerReport pending = new LockerReport();
        pending.setId(200L);
        pending.setStatus("IN_PROGRESS");
        when(reportRepository.findById(200L)).thenReturn(Optional.of(pending));

        assertEquals("SCHEDULE_PENDING_REPORT",
                assertThrows(BusinessException.class,
                        () -> service.completeSchedule(SCHEDULE_ID, items("PASS", "PASS", "PASS"), TECH, false))
                        .getCode());
    }

    @Test
    void resolvingThePendingTicketAdvancesTheDueDate() {
        schedule.setPendingReportId(200L);
        schedule.setLastDueNotifiedAt(LocalDateTime.now());
        LockerReport pending = new LockerReport();
        pending.setId(200L);
        pending.setLockerId(LOCKER_ID);
        pending.setUserId(TECH);
        pending.setTitle("Kiểm tra định kỳ không đạt");
        pending.setStatus("IN_PROGRESS");
        pending.setAssignedToUserId(TECH);
        pending.setScheduleId(SCHEDULE_ID);
        when(reportRepository.findById(200L)).thenReturn(Optional.of(pending));
        when(scheduleRepository.findByPendingReportId(200L)).thenReturn(List.of(schedule));

        service.resolveReportAndClearFault(200L, TECH, null, false);

        assertNull(schedule.getPendingReportId());
        assertNull(schedule.getLastDueNotifiedAt());
        assertTrue(schedule.getNextDueAt().isAfter(LocalDateTime.now().plusDays(29)));
    }

    @Test
    void legacyClientsStillSendAStatus() {
        CompleteScheduleRequest attention = new CompleteScheduleRequest(
                null, null, "ATTENTION", "Bụi nhiều", null, "Khoá điện", false, null, null);
        service.completeSchedule(SCHEDULE_ID, attention, TECH, false);
        assertEquals("PASSED", schedule.getLastResult());
        assertEquals("ATTENTION", savedLog().getStatus());

        schedule.setNextDueAt(originalDue);
        // Kết quả không đạt luôn mở phiếu, kể cả khi client cũ không bật autoCreateReport.
        CompleteScheduleRequest defect = new CompleteScheduleRequest(
                null, null, "DEFECT_DETECTED", "Khoá lỏng", null, null, false, null, null);
        service.completeSchedule(SCHEDULE_ID, defect, TECH, false);
        assertEquals("FAILED", schedule.getLastResult());
        assertEquals(originalDue, schedule.getNextDueAt());
        assertEquals(200L, schedule.getPendingReportId());

        schedule.setPendingReportId(null);
        CompleteScheduleRequest invalid = new CompleteScheduleRequest(
                null, null, "MAYBE", null, null, null, null, null, null);
        assertEquals("INSPECTION_STATUS_INVALID",
                assertThrows(BusinessException.class,
                        () -> service.completeSchedule(SCHEDULE_ID, invalid, TECH, false)).getCode());
    }

    // BUG-WF04-01 (WF04-026, WF04-027): lịch drone FAIL mở phiếu drone gắn scheduleId,
    // giữ nguyên hạn, set pendingReportId & createdReportId, chặn hoàn tất lại cho tới khi đóng phiếu.
    @Test
    void droneScheduleFailureLinksPendingReportKeepsDueDateAndBlocksReinspection() {
        schedule.setLockerId(null);
        schedule.setDroneUnitId(8L);
        DroneUnit drone = new DroneUnit();
        drone.setId(8L);
        drone.setLockerId(LOCKER_ID);
        drone.setCode("DRONE-08");
        drone.setStatus(DroneStatus.CHARGING);
        when(droneUnitRepository.findById(8L)).thenReturn(Optional.of(drone));
        when(droneUnitRepository.save(any(DroneUnit.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(scheduleRepository.existsByDroneUnitIdAndInspectionStartedAtIsNotNullAndDeletedAtIsNull(8L))
                .thenAnswer(invocation -> schedule.getInspectionStartedAt() != null);

        CompleteScheduleRequest failWithPhoto = new CompleteScheduleRequest(
                null, null, null, null,
                List.of("https://res.cloudinary.com/demo/image/upload/v1795849714/lockr/reports/u42/propeller.jpg"),
                null, null, null, "Cánh quạt lệch",
                List.of(
                        new InspectionItemResult("Khoá điện", "PASS", null),
                        new InspectionItemResult("Cảm biến cửa", "FAIL", "Cánh quạt lệch"),
                        new InspectionItemResult("Màn hình", "PASS", null)));

        service.completeSchedule(SCHEDULE_ID, failWithPhoto, TECH, false);

        assertEquals("FAILED", schedule.getLastResult());
        assertEquals(originalDue, schedule.getNextDueAt());
        assertEquals(200L, schedule.getPendingReportId());
        assertEquals(DroneStatus.FAULT, drone.getStatus());
        assertNotNull(drone.getLastChargedAt());
        assertEquals(200L, savedLog().getCreatedReportId());

        ArgumentCaptor<LockerReport> reportCaptor = ArgumentCaptor.forClass(LockerReport.class);
        verify(reportRepository, atLeastOnce()).save(reportCaptor.capture());
        LockerReport opened = reportCaptor.getValue();
        assertEquals(ReportCategory.DRONE, opened.getCategory());
        assertEquals(8L, opened.getDroneUnitId());
        assertEquals(SCHEDULE_ID, opened.getScheduleId());
        assertEquals(TECH, opened.getAssignedToUserId());
        assertEquals("IN_PROGRESS", opened.getStatus());
        assertNull(opened.getBoxId());
        verify(attachmentService).attachFromInspectionUrls(
                eq(opened), eq(failWithPhoto.photoUrls()), eq(TECH));

        // Hoàn tất lại khi RPT-200 còn mở phải bị chặn 409 SCHEDULE_PENDING_REPORT
        when(reportRepository.findById(200L)).thenReturn(Optional.of(opened));
        BusinessException pendingEx = assertThrows(BusinessException.class,
                () -> service.completeSchedule(SCHEDULE_ID, items("PASS", "PASS", "PASS"), TECH, false));
        assertEquals("SCHEDULE_PENDING_REPORT", pendingEx.getCode());

        // Đóng phiếu RPT-200 -> dời hạn kế tiếp, xóa pendingReportId, drone chờ QTV nghiệm thu (MAINTENANCE)
        // và gửi thông báo đúng tên drone
        when(scheduleRepository.findByPendingReportId(200L)).thenReturn(List.of(schedule));
        service.resolveReportAndClearFault(200L, TECH, null, false);

        assertNull(schedule.getPendingReportId());
        assertTrue(schedule.getNextDueAt().isAfter(LocalDateTime.now().plusDays(29)));
        assertEquals(DroneStatus.MAINTENANCE, drone.getStatus());

        ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
        verify(rabbitTemplate, atLeastOnce()).convertAndSend(
                eq(DomainEventNames.EXCHANGE), eq(DomainEventNames.LOCKER_REPORT_RESOLVED), events.capture());
        String resolvedMsg = String.valueOf(((DomainEvent) events.getValue()).payload().get("message"));
        assertTrue(resolvedMsg.contains("Báo cáo sự cố drone DRONE-08"), "Expected drone wording, got: " + resolvedMsg);
        assertFalse(resolvedMsg.contains("Báo cáo lỗi tủ"), "Must not mention locker wording for drone report");
    }

    // Drone chỉ chuyển MAINTENANCE khi KTV bấm "Bắt đầu kiểm tra"; KTV nộp ĐẠT vẫn giữ MAINTENANCE,
    // quản trị viên ghi nhận ĐẠT ⇒ về IDLE.
    @Test
    void startingDroneInspectionHoldsDroneInMaintenanceUntilAdminAcceptsPass() {
        DroneUnit drone = holdableDrone(DroneStatus.IDLE);

        service.startScheduleInspection(SCHEDULE_ID, TECH, false, "DRONE");

        assertNotNull(schedule.getInspectionStartedAt());
        assertEquals(DroneStatus.MAINTENANCE, drone.getStatus());

        // Bấm lại (mở lại màn biên bản) không đổi mốc bắt đầu.
        LocalDateTime startedAt = schedule.getInspectionStartedAt();
        service.startScheduleInspection(SCHEDULE_ID, TECH, false, "DRONE");
        assertEquals(startedAt, schedule.getInspectionStartedAt());

        service.completeSchedule(SCHEDULE_ID, items("PASS", "PASS", "PASS"), TECH, false, "DRONE");

        assertEquals("PASSED", schedule.getLastResult());
        assertEquals(startedAt, schedule.getInspectionStartedAt());
        assertEquals(DroneStatus.MAINTENANCE, drone.getStatus());

        // KTV không tự đưa drone về hoạt động được khi chưa nghiệm thu.
        drone.setAssignedTechnicianId(TECH);
        assertEquals("DRONE_INSPECTION_AWAITING_REVIEW", assertThrows(BusinessException.class,
                () -> service.updateDroneStatus(8L, DroneStatus.IDLE, null, TECH)).getCode());

        MaintenanceInspectionLog ktvLog = savedLog();
        ktvLog.setCreatedAt(LocalDateTime.now());
        when(inspectionLogRepository.findFirstByScheduleIdOrderByCreatedAtDesc(SCHEDULE_ID))
                .thenReturn(Optional.of(ktvLog));
        when(userClient.getUser(1L)).thenReturn(ApiResponse.ok(user(1L, "ADMIN")));

        service.completeSchedule(SCHEDULE_ID, items("PASS", "PASS", "PASS"), 1L, true, "DRONE");

        assertNotNull(ktvLog.getAdminReviewedAt());
        assertNull(schedule.getInspectionStartedAt());
        assertEquals(DroneStatus.IDLE, drone.getStatus());
    }

    // KTV nộp KHÔNG ĐẠT ⇒ FAULT theo phiếu; xử lý xong phiếu ⇒ MAINTENANCE chờ nghiệm thu; admin ghi nhận đạt ⇒ IDLE.
    @Test
    void failedDroneInspectionStaysOutOfServiceUntilAdminAcceptsAfterRepair() {
        DroneUnit drone = holdableDrone(DroneStatus.IDLE);
        service.startScheduleInspection(SCHEDULE_ID, TECH, false, "DRONE");

        service.completeSchedule(SCHEDULE_ID, items("PASS", "FAIL", "PASS"), TECH, false, "DRONE");
        assertEquals(DroneStatus.FAULT, drone.getStatus());
        assertNotNull(schedule.getInspectionStartedAt());

        ArgumentCaptor<LockerReport> reportCaptor = ArgumentCaptor.forClass(LockerReport.class);
        verify(reportRepository, atLeastOnce()).save(reportCaptor.capture());
        LockerReport opened = reportCaptor.getValue();
        when(reportRepository.findById(200L)).thenReturn(Optional.of(opened));
        when(scheduleRepository.findByPendingReportId(200L)).thenReturn(List.of(schedule));
        service.resolveReportAndClearFault(200L, TECH, null, false);

        assertEquals(DroneStatus.MAINTENANCE, drone.getStatus());

        MaintenanceInspectionLog ktvLog = savedLog();
        ktvLog.setCreatedAt(LocalDateTime.now());
        when(inspectionLogRepository.findFirstByScheduleIdOrderByCreatedAtDesc(SCHEDULE_ID))
                .thenReturn(Optional.of(ktvLog));
        when(userClient.getUser(1L)).thenReturn(ApiResponse.ok(user(1L, "ADMIN")));

        service.completeSchedule(SCHEDULE_ID, items("PASS", "PASS", "PASS"), 1L, true, "DRONE");

        assertNull(schedule.getInspectionStartedAt());
        assertEquals(DroneStatus.IDLE, drone.getStatus());
    }

    private DroneUnit holdableDrone(String status) {
        schedule.setLockerId(null);
        schedule.setDroneUnitId(8L);
        DroneUnit drone = new DroneUnit();
        drone.setId(8L);
        drone.setLockerId(LOCKER_ID);
        drone.setCode("DRONE-08");
        drone.setStatus(status);
        when(droneUnitRepository.findById(8L)).thenReturn(Optional.of(drone));
        when(droneUnitRepository.save(any(DroneUnit.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(scheduleRepository.existsByDroneUnitIdAndInspectionStartedAtIsNotNullAndDeletedAtIsNull(8L))
                .thenAnswer(invocation -> schedule.getDeletedAt() == null && schedule.getInspectionStartedAt() != null);
        return drone;
    }

    @Test
    void droneInspectionCannotStartBeforeDueOrByAnotherTechnician() {
        schedule.setLockerId(null);
        schedule.setDroneUnitId(8L);

        schedule.setNextDueAt(LocalDateTime.now().plusDays(3));
        assertEquals("SCHEDULE_NOT_DUE", assertThrows(BusinessException.class,
                () -> service.startScheduleInspection(SCHEDULE_ID, TECH, false, "DRONE")).getCode());

        schedule.setNextDueAt(originalDue);
        assertEquals("SCHEDULE_NOT_ASSIGNED", assertThrows(BusinessException.class,
                () -> service.startScheduleInspection(SCHEDULE_ID, OTHER_TECH, false, "DRONE")).getCode());

        assertNull(schedule.getInspectionStartedAt());
        verify(droneUnitRepository, never()).save(any(DroneUnit.class));
    }

    @Test
    void droneInspectionCannotStartWhileDroneIsFlying() {
        schedule.setLockerId(null);
        schedule.setDroneUnitId(8L);
        DroneUnit drone = new DroneUnit();
        drone.setId(8L);
        drone.setCode("DRONE-08");
        drone.setStatus(DroneStatus.IN_FLIGHT);
        when(droneUnitRepository.findById(8L)).thenReturn(Optional.of(drone));

        assertEquals("DRONE_ACTIVE_MISSION", assertThrows(BusinessException.class,
                () -> service.startScheduleInspection(SCHEDULE_ID, TECH, false, "DRONE")).getCode());
        assertNull(schedule.getInspectionStartedAt());
        assertEquals(DroneStatus.IN_FLIGHT, drone.getStatus());
    }

    // BUG-WF04-02 (WF04-041): KTV tủ không được thấy hay thao tác (claim/get/resolve) phiếu sự cố Drone.
    @Test
    void kioskReportEndpointsExcludeAndForbidDroneReports() {
        LockerReport kioskOpen = new LockerReport();
        kioskOpen.setId(301L);
        kioskOpen.setLockerId(LOCKER_ID);
        kioskOpen.setCategory(ReportCategory.BOX);
        kioskOpen.setStatus("OPEN");
        kioskOpen.setTitle("Ô hỏng");

        LockerReport droneOpen = new LockerReport();
        droneOpen.setId(302L);
        droneOpen.setLockerId(LOCKER_ID);
        droneOpen.setDroneUnitId(8L);
        droneOpen.setCategory(ReportCategory.DRONE);
        droneOpen.setStatus("OPEN");
        droneOpen.setTitle("Drone lỗi");

        when(reportRepository.findByStatusInOrderByCreatedAtDesc(anyList()))
                .thenReturn(List.of(kioskOpen, droneOpen));
        when(reportRepository.findById(302L)).thenReturn(Optional.of(droneOpen));

        List<Long> visibleIds = service.openKioskReports().stream().map(r -> r.id()).toList();
        assertEquals(List.of(301L), visibleIds);

        BusinessException claimEx = assertThrows(BusinessException.class,
                () -> service.claimKioskReport(302L, TECH));
        assertEquals("LOCKER_REPORT_REQUIRED", claimEx.getCode());
        assertEquals(org.springframework.http.HttpStatus.FORBIDDEN, claimEx.getStatus());

        BusinessException getEx = assertThrows(BusinessException.class,
                () -> service.getKioskReport(302L));
        assertEquals("LOCKER_REPORT_REQUIRED", getEx.getCode());
        assertEquals(org.springframework.http.HttpStatus.FORBIDDEN, getEx.getStatus());
    }

    // BUG-WF04-04 (WF04-040): Nhật ký gia hạn SLA hiển thị theo giờ Việt Nam (Asia/Ho_Chi_Minh).
    @Test
    void slaExtensionLogFormatsDueTimeInVietnamTimezone() {
        LockerReport rpt = new LockerReport();
        rpt.setId(401L);
        rpt.setLockerId(LOCKER_ID);
        rpt.setStatus("IN_PROGRESS");
        rpt.setAssignedToUserId(TECH);
        LocalDateTime baseDue = LocalDateTime.now().plusHours(2);
        rpt.setSlaDueAt(baseDue);
        when(reportRepository.findById(401L)).thenReturn(Optional.of(rpt));
        when(repairLogRepository.save(any(RepairLog.class))).thenAnswer(inv -> inv.getArgument(0));

        service.extendSlaAsTechnician(401L, 2, "Chờ linh kiện", TECH);

        ArgumentCaptor<RepairLog> logCaptor = ArgumentCaptor.forClass(RepairLog.class);
        verify(repairLogRepository).save(logCaptor.capture());
        LocalDateTime expectedVn = baseDue.plusHours(2)
                .atZone(java.time.ZoneId.systemDefault())
                .withZoneSameInstant(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))
                .toLocalDateTime();
        String expectedFormatted = expectedVn.format(
                java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss dd/MM/yyyy"));
        assertTrue(logCaptor.getValue().getNote().contains(expectedFormatted),
                "Expected VN due time " + expectedFormatted + " in note: " + logCaptor.getValue().getNote());
    }

    @Test
    void dueSchedulesAreRemindedOncePerPeriod() {
        MaintenanceSchedule unassigned = new MaintenanceSchedule();
        unassigned.setId(4L);
        unassigned.setLockerId(LOCKER_ID);
        unassigned.setTitle("Vệ sinh");
        unassigned.setNextDueAt(LocalDateTime.now().plusDays(1));
        MaintenanceSchedule waitingOnTicket = new MaintenanceSchedule();
        waitingOnTicket.setId(5L);
        waitingOnTicket.setLockerId(LOCKER_ID);
        waitingOnTicket.setNextDueAt(originalDue);
        waitingOnTicket.setPendingReportId(200L);
        MaintenanceSchedule alreadyTaken = new MaintenanceSchedule();
        alreadyTaken.setId(6L);
        alreadyTaken.setLockerId(LOCKER_ID);
        alreadyTaken.setAssignedTechnicianId(TECH);
        alreadyTaken.setNextDueAt(originalDue);
        when(scheduleRepository.findByActiveTrueAndDeletedAtIsNullAndNextDueAtBefore(any()))
                .thenReturn(List.of(schedule, unassigned, waitingOnTicket, alreadyTaken));
        when(scheduleRepository.markDueNotifiedForDay(eq(SCHEDULE_ID), any(), any())).thenReturn(1);
        when(scheduleRepository.markDueNotifiedForDay(eq(4L), any(), any())).thenReturn(1);
        when(scheduleRepository.markDueNotifiedForDay(eq(6L), any(), any())).thenReturn(0);
        when(userClient.listByRole("LOCKER_TECHNICIAN"))
                .thenReturn(ApiResponse.ok(List.of(user(TECH, "LOCKER_TECHNICIAN"), user(OTHER_TECH, "LOCKER_TECHNICIAN"))));

        assertEquals(2, service.remindDueSchedules());

        ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
        verify(rabbitTemplate, times(3)).convertAndSend(
                eq(DomainEventNames.EXCHANGE), eq(DomainEventNames.LOCKER_SCHEDULE_DUE), events.capture());
        List<Object> recipients = events.getAllValues().stream()
                .map(event -> ((DomainEvent) event).payload().get("userId"))
                .toList();
        assertEquals(List.of(TECH, TECH, OTHER_TECH), recipients);
        verify(scheduleRepository, never()).markDueNotifiedForDay(eq(5L), any(), any());
    }

    @Test
    void remindDueSchedulesNotifiesDayBeforeDueDayOverdueDailyAndAlertsAdmin() {
        java.time.ZoneId vnZone = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
        java.time.ZoneId sysZone = java.time.ZoneId.systemDefault();
        java.time.LocalDate todayVn = java.time.LocalDate.now(vnZone);
        LocalDateTime tomorrow = todayVn.plusDays(1).atTime(9, 0).atZone(vnZone).withZoneSameInstant(sysZone).toLocalDateTime();
        LocalDateTime today = todayVn.atTime(9, 0).atZone(vnZone).withZoneSameInstant(sysZone).toLocalDateTime();
        LocalDateTime overdue3Days = todayVn.minusDays(3).atTime(9, 0).atZone(vnZone).withZoneSameInstant(sysZone).toLocalDateTime();

        MaintenanceSchedule sTomorrow = new MaintenanceSchedule();
        sTomorrow.setId(301L);
        sTomorrow.setLockerId(LOCKER_ID);
        sTomorrow.setTitle("Lịch ngày mai");
        sTomorrow.setAssignedTechnicianId(TECH);
        sTomorrow.setNextDueAt(tomorrow);

        MaintenanceSchedule sToday = new MaintenanceSchedule();
        sToday.setId(302L);
        sToday.setLockerId(LOCKER_ID);
        sToday.setTitle("Lịch hôm nay");
        sToday.setAssignedTechnicianId(TECH);
        sToday.setNextDueAt(today);

        MaintenanceSchedule sOverdue = new MaintenanceSchedule();
        sOverdue.setId(303L);
        sOverdue.setLockerId(LOCKER_ID);
        sOverdue.setTitle("Lịch quá hạn");
        sOverdue.setAssignedTechnicianId(TECH);
        sOverdue.setNextDueAt(overdue3Days);

        when(scheduleRepository.findByActiveTrueAndDeletedAtIsNullAndNextDueAtBefore(any()))
                .thenReturn(List.of(sTomorrow, sToday, sOverdue));
        when(scheduleRepository.markDueNotifiedForDay(any(), any(), any())).thenReturn(1);
        when(userClient.listByRole("ADMIN"))
                .thenReturn(ApiResponse.ok(List.of(user(1L, "ADMIN"))));

        assertEquals(3, service.remindDueSchedules());

        ArgumentCaptor<DomainEvent> events = ArgumentCaptor.forClass(DomainEvent.class);
        // 3 thông báo cho KTV (trước 1 ngày, trong ngày, quá hạn 3 ngày) + 1 cảnh báo Admin cho lịch quá hạn >= 2 ngày
        verify(rabbitTemplate, times(4)).convertAndSend(
                eq(DomainEventNames.EXCHANGE), eq(DomainEventNames.LOCKER_SCHEDULE_DUE), events.capture());

        List<DomainEvent> all = events.getAllValues();
        assertTrue(all.get(0).payload().get("message").toString().contains("ngày mai"));
        assertEquals(TECH, all.get(0).payload().get("userId"));
        assertTrue(all.get(1).payload().get("message").toString().contains("Hôm nay"));
        assertEquals(TECH, all.get(1).payload().get("userId"));
        assertTrue(all.get(2).payload().get("message").toString().contains("quá hạn kiểm tra 3 ngày"));
        assertEquals(TECH, all.get(2).payload().get("userId"));
        // Cảnh báo Admin
        assertEquals(1L, all.get(3).payload().get("userId"));
        assertTrue(all.get(3).payload().get("title").toString().contains("quá hạn 3 ngày"));
        assertTrue(all.get(3).payload().get("message").toString().contains("đổi KTV"));
    }

    @Test
    void reminderLeadHoursRoundUpToDaysBeforeDue() {
        java.time.ZoneId vnZone = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
        java.time.ZoneId sysZone = java.time.ZoneId.systemDefault();
        java.time.LocalDate todayVn = java.time.LocalDate.now(vnZone);
        MaintenanceSchedule in3Days = new MaintenanceSchedule();
        in3Days.setId(311L);
        in3Days.setLockerId(LOCKER_ID);
        in3Days.setTitle("Lịch 3 ngày nữa");
        in3Days.setAssignedTechnicianId(TECH);
        in3Days.setNextDueAt(todayVn.plusDays(3).atTime(9, 0).atZone(vnZone).withZoneSameInstant(sysZone).toLocalDateTime());
        MaintenanceSchedule in4Days = new MaintenanceSchedule();
        in4Days.setId(312L);
        in4Days.setLockerId(LOCKER_ID);
        in4Days.setTitle("Lịch 4 ngày nữa");
        in4Days.setAssignedTechnicianId(TECH);
        in4Days.setNextDueAt(todayVn.plusDays(4).atTime(9, 0).atZone(vnZone).withZoneSameInstant(sysZone).toLocalDateTime());
        when(scheduleRepository.findByActiveTrueAndDeletedAtIsNullAndNextDueAtBefore(any()))
                .thenReturn(List.of(in3Days, in4Days));
        when(scheduleRepository.markDueNotifiedForDay(any(), any(), any())).thenReturn(1);

        // 49–72 giờ ⇒ nhắc từ 3 ngày trước hạn.
        LockerService withLead = serviceWith(java.util.Map.of(
                com.huynqb.laundrylocker.locker.settings.LockerSettingsCatalog.SCHEDULE_REMINDER_LEAD_HOURS, 50));
        assertEquals(1, withLead.remindDueSchedules());

        ArgumentCaptor<DomainEvent> events = ArgumentCaptor.forClass(DomainEvent.class);
        verify(rabbitTemplate).convertAndSend(
                eq(DomainEventNames.EXCHANGE), eq(DomainEventNames.LOCKER_SCHEDULE_DUE), events.capture());
        assertTrue(events.getValue().payload().get("message").toString().contains("sau 3 ngày"));
        verify(scheduleRepository, never()).markDueNotifiedForDay(eq(312L), any(), any());
        ArgumentCaptor<LocalDateTime> cutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(scheduleRepository).findByActiveTrueAndDeletedAtIsNullAndNextDueAtBefore(cutoff.capture());
        assertEquals(todayVn.plusDays(4).atStartOfDay(vnZone).withZoneSameInstant(sysZone).toLocalDateTime(),
                cutoff.getValue());
    }

    @Test
    void zeroLeadHoursSkipsTheDayBeforeReminder() {
        java.time.ZoneId vnZone = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
        java.time.ZoneId sysZone = java.time.ZoneId.systemDefault();
        java.time.LocalDate todayVn = java.time.LocalDate.now(vnZone);
        MaintenanceSchedule tomorrow = new MaintenanceSchedule();
        tomorrow.setId(321L);
        tomorrow.setLockerId(LOCKER_ID);
        tomorrow.setTitle("Lịch ngày mai");
        tomorrow.setAssignedTechnicianId(TECH);
        tomorrow.setNextDueAt(todayVn.plusDays(1).atTime(9, 0).atZone(vnZone).withZoneSameInstant(sysZone).toLocalDateTime());
        MaintenanceSchedule today = new MaintenanceSchedule();
        today.setId(322L);
        today.setLockerId(LOCKER_ID);
        today.setTitle("Lịch hôm nay");
        today.setAssignedTechnicianId(TECH);
        today.setNextDueAt(todayVn.atTime(9, 0).atZone(vnZone).withZoneSameInstant(sysZone).toLocalDateTime());
        when(scheduleRepository.findByActiveTrueAndDeletedAtIsNullAndNextDueAtBefore(any()))
                .thenReturn(List.of(tomorrow, today));
        when(scheduleRepository.markDueNotifiedForDay(any(), any(), any())).thenReturn(1);

        LockerService noLead = serviceWith(java.util.Map.of(
                com.huynqb.laundrylocker.locker.settings.LockerSettingsCatalog.SCHEDULE_REMINDER_LEAD_HOURS, 0));
        assertEquals(1, noLead.remindDueSchedules());

        verify(scheduleRepository, never()).markDueNotifiedForDay(eq(321L), any(), any());
        ArgumentCaptor<DomainEvent> events = ArgumentCaptor.forClass(DomainEvent.class);
        verify(rabbitTemplate).convertAndSend(
                eq(DomainEventNames.EXCHANGE), eq(DomainEventNames.LOCKER_SCHEDULE_DUE), events.capture());
        assertTrue(events.getValue().payload().get("message").toString().contains("Hôm nay"));
    }

    private LockerService serviceWith(java.util.Map<String, ?> overrides) {
        return new LockerService(
                lockerRepository, boxRepository, reportRepository, repairLogRepository, scheduleRepository,
                inspectionLogRepository, ratingRepository, droneUnitRepository, droneDeviceRepository, droneMaintenanceLogRepository,
                droneIotLogRepository,
                iotClient, userClient, orderClient, attachmentService, rabbitTemplate, TestLockerRules.of(overrides),
                presenceRepository);
    }

    @Test
    void technicianCompletionNotifiesAdminsToRecordAndAppearsInAwaitingReviewFilter() {
        when(userClient.listByRole("ADMIN"))
                .thenReturn(ApiResponse.ok(List.of(user(1L, "ADMIN"), user(2L, "ADMIN"))));

        service.completeSchedule(SCHEDULE_ID, items("PASS", "PASS", "PASS"), TECH, false, "LOCKER");

        ArgumentCaptor<DomainEvent> events = ArgumentCaptor.forClass(DomainEvent.class);
        verify(rabbitTemplate, times(2)).convertAndSend(
                eq(DomainEventNames.EXCHANGE), eq(DomainEventNames.LOCKER_SCHEDULE_DUE), events.capture());
        assertEquals(List.of(1L, 2L), events.getAllValues().stream().map(e -> e.payload().get("userId")).toList());
        assertEquals("KTV đã kiểm tra · Cần QTV ghi nhận", events.getAllValues().get(0).payload().get("title"));

        // Kiểm tra lọc AWAITING_REVIEW trên listSchedulesPaged
        MaintenanceInspectionLog unreviewedLog = savedLog();
        unreviewedLog.setId(777L);
        unreviewedLog.setCreatedAt(LocalDateTime.now());
        when(scheduleRepository.findByDeletedAtIsNullOrderByNextDueAtAsc()).thenReturn(List.of(schedule));
        when(inspectionLogRepository.findFirstByScheduleIdOrderByCreatedAtDesc(SCHEDULE_ID))
                .thenReturn(Optional.of(unreviewedLog));

        var awaitingPage = service.listSchedulesPaged("LOCKER", "AWAITING_REVIEW", null, null, null, null, 0, 10);
        assertEquals(1L, awaitingPage.awaitingReviewCount());
        assertEquals(1L, awaitingPage.totalElements());
        assertEquals(SCHEDULE_ID, awaitingPage.content().get(0).id());

        // Khi Admin ghi nhận kết quả kiểm tra xong ⇒ gửi thông báo lại cho KTV thực hiện
        when(userClient.getUser(1L)).thenReturn(ApiResponse.ok(user(1L, "ADMIN")));
        service.completeSchedule(SCHEDULE_ID, items("PASS", "PASS", "PASS"), 1L, true, "LOCKER");

        ArgumentCaptor<DomainEvent> allEvents = ArgumentCaptor.forClass(DomainEvent.class);
        verify(rabbitTemplate, times(3)).convertAndSend(
                eq(DomainEventNames.EXCHANGE), eq(DomainEventNames.LOCKER_SCHEDULE_DUE), allEvents.capture());
        DomainEvent techNotice = allEvents.getAllValues().get(2);
        assertEquals(TECH, techNotice.payload().get("userId"));
        assertEquals("QTV đã ghi nhận kết quả kiểm tra", techNotice.payload().get("title"));
        assertTrue(techNotice.payload().get("message").toString().contains("Đạt"));
    }

    @Test
    void oneTimeLockerMaintenanceSchedulePutsLockerInMaintenanceAndRestoresOnPass() {
        LockerUnit locker = lockerRepository.findById(LOCKER_ID).orElseThrow();
        locker.setAssignedTechnicianId(TECH);
        when(scheduleRepository.save(any(MaintenanceSchedule.class))).thenAnswer(inv -> {
            MaintenanceSchedule s = inv.getArgument(0);
            if (s.getId() == null) {
                s.setId(77L);
            }
            return s;
        });

        var created = service.createSchedule(
                new com.huynqb.laundrylocker.locker.dto.MaintenanceScheduleRequest(
                        LOCKER_ID, null, "Bảo trì tủ A", 0, null, "HIGH",
                        "Vệ sinh và kiểm tra nguồn", null, null, null, null, true),
                TECH,
                "LOCKER_TECHNICIAN");

        assertEquals(77L, created.id());
        assertEquals(TECH, created.assignedTechnicianId());
        assertEquals("MAINTENANCE", locker.getStatus());
        assertEquals("SCHEDULE", locker.getMaintenanceSource());
        verify(reportRepository, never()).save(any(LockerReport.class));

        MaintenanceSchedule adHoc = new MaintenanceSchedule();
        adHoc.setId(77L);
        adHoc.setLockerId(LOCKER_ID);
        adHoc.setTitle("Bảo trì tủ A");
        adHoc.setIntervalDays(0);
        adHoc.setAssignedTechnicianId(TECH);
        adHoc.setActive(true);
        when(scheduleRepository.findById(77L)).thenReturn(Optional.of(adHoc));

        var completed = service.completeSchedule(
                77L,
                new CompleteScheduleRequest(null, null, "PASSED", "Hoàn tất", null, null, null, null, null, null),
                TECH,
                false);

        assertEquals("PASSED", completed.lastResult());
        assertFalse(Boolean.TRUE.equals(adHoc.getActive()));
        assertEquals("ACTIVE", locker.getStatus());
        assertNull(locker.getMaintenanceSource());
    }

    @Test
    void oneTimeLockerMaintenanceScheduleOpensBlockingTicketOnFailAndRestoresWhenResolved() {
        LockerUnit locker = lockerRepository.findById(LOCKER_ID).orElseThrow();
        locker.setStatus("MAINTENANCE");
        locker.setMaintenanceSource("SCHEDULE");
        MaintenanceSchedule adHoc = new MaintenanceSchedule();
        adHoc.setId(88L);
        adHoc.setLockerId(LOCKER_ID);
        adHoc.setTitle("Bảo trì nguồn Kiosk");
        adHoc.setIntervalDays(0);
        adHoc.setAssignedTechnicianId(TECH);
        adHoc.setActive(true);
        when(scheduleRepository.findById(88L)).thenReturn(Optional.of(adHoc));

        service.completeSchedule(
                88L,
                new CompleteScheduleRequest(null, null, "FAILED", "Hỏng bộ nguồn", null, null, null, null, null, null),
                TECH,
                false);

        assertEquals(200L, adHoc.getPendingReportId());
        assertEquals("MAINTENANCE", locker.getStatus());
        ArgumentCaptor<LockerReport> reportCaptor = ArgumentCaptor.forClass(LockerReport.class);
        verify(reportRepository, atLeastOnce()).save(reportCaptor.capture());
        LockerReport opened = reportCaptor.getValue();
        assertTrue(Boolean.TRUE.equals(opened.getBlocksLocker()));

        opened.setStatus("IN_PROGRESS");
        opened.setAssignedToUserId(TECH);
        when(reportRepository.findById(200L)).thenReturn(Optional.of(opened));
        when(scheduleRepository.findByPendingReportId(200L)).thenReturn(List.of(adHoc));

        service.resolveReportAndClearFault(200L, TECH, null, false);

        assertNull(adHoc.getPendingReportId());
        assertFalse(Boolean.TRUE.equals(adHoc.getActive()));
        assertEquals("ACTIVE", locker.getStatus());
        assertNull(locker.getMaintenanceSource());
    }

    @Test
    void checklistRejectsDuplicateOrContainedCriteriaIgnoringCaseAndVietnameseAccents() {
        BusinessException ex = assertThrows(BusinessException.class, () -> service.createSchedule(
                new com.huynqb.laundrylocker.locker.dto.MaintenanceScheduleRequest(
                        LOCKER_ID, null, "Lịch trùng tiêu chí", 30, TECH, "NORMAL",
                        null, "Kiểm tra khoá điện\nKhoa dien", LocalDateTime.now().plusDays(1),
                        null, null, null, LocalDateTime.now().plusDays(60)),
                1L, "ADMIN"));
        assertEquals("CHECKLIST_ITEM_DUPLICATE", ex.getCode());
    }

    @Test
    void endDateValidationAndAutoEndAfterCompletion() {
        LocalDateTime start = LocalDateTime.now().plusDays(5);
        BusinessException invalidEnd = assertThrows(BusinessException.class, () -> service.createSchedule(
                new com.huynqb.laundrylocker.locker.dto.MaintenanceScheduleRequest(
                        LOCKER_ID, null, "Lịch sai ngày kết thúc", 7, TECH, "NORMAL",
                        null, "Khoá điện", start, null, null, null, start.minusDays(1)),
                1L, "ADMIN"));
        assertEquals("SCHEDULE_END_DATE_INVALID", invalidEnd.getCode());

        // Chu kỳ lặp lớn hơn (endDate - startDate + 1) phải bị chặn
        BusinessException intervalTooLarge = assertThrows(BusinessException.class, () -> service.createSchedule(
                new com.huynqb.laundrylocker.locker.dto.MaintenanceScheduleRequest(
                        LOCKER_ID, null, "Lịch chu kỳ vượt khung", 15, TECH, "NORMAL",
                        null, "Khoá điện", start, null, null, null, start.plusDays(9)),
                1L, "ADMIN"));
        assertEquals("SCHEDULE_INTERVAL_EXCEEDS_RANGE", intervalTooLarge.getCode());
        assertTrue(intervalTooLarge.getMessage().contains("10 ngày"));

        // Khi kỳ kế tiếp vượt endDate, lịch tự chuyển sang ENDED (active = false)
        schedule.setEndDate(LocalDateTime.now().plusDays(5));
        schedule.setIntervalDays(30);
        var res = service.completeSchedule(SCHEDULE_ID, items("PASS", "PASS", "PASS"), TECH, false);
        assertFalse(Boolean.TRUE.equals(schedule.getActive()));
        assertEquals("PASSED", res.lastResult());
    }

    @Test
    void ktvSubmitThenAdminReviewRecordsBothResultsAndBlocksDeleteOrReassignWhilePending() {
        List<String> itemPhotos = List.of("https://res.cloudinary.com/demo/image/upload/v1/lockr/item1.jpg");
        CompleteScheduleRequest ktvReq = request(null, List.of(
                new InspectionItemResult("Khoá điện", "PASS", "Tốt", itemPhotos),
                new InspectionItemResult("Cảm biến cửa", "PASS", null),
                new InspectionItemResult("Màn hình", "PASS", null)));

        service.completeSchedule(SCHEDULE_ID, ktvReq, TECH, false);
        MaintenanceInspectionLog ktvLog = savedLog();
        assertNull(ktvLog.getAdminReviewedAt());
        assertTrue(ktvLog.getChecklistResults().contains("item1.jpg"));

        // Khi đang chờ Admin nghiệm thu -> chặn Xóa & Đổi KTV
        when(inspectionLogRepository.findFirstByScheduleIdOrderByCreatedAtDesc(SCHEDULE_ID))
                .thenReturn(Optional.of(ktvLog));
        assertEquals("SCHEDULE_INSPECTION_IN_PROGRESS",
                assertThrows(BusinessException.class, () -> service.deleteSchedule(SCHEDULE_ID, 1L, "Huỷ lịch")).getCode());
        assertEquals("SCHEDULE_INSPECTION_IN_PROGRESS",
                assertThrows(BusinessException.class, () -> service.assignTechnician(SCHEDULE_ID, OTHER_TECH)).getCode());

        // Admin vào ghi nhận kiểm tra -> cập nhật kết quả Admin lên đúng biên bản KTV
        when(userClient.getUser(1L)).thenReturn(ApiResponse.ok(user(1L, "ADMIN")));
        CompleteScheduleRequest adminReq = new CompleteScheduleRequest(
                null, null, null, "Admin đã kiểm tra lại",
                List.of("https://res.cloudinary.com/demo/image/upload/v1/lockr/admin.jpg"),
                null, null, null, null,
                List.of(
                        new InspectionItemResult("Khoá điện", "PASS", "OK"),
                        new InspectionItemResult("Cảm biến cửa", "PASS", null),
                        new InspectionItemResult("Màn hình", "PASS", null)));
        service.completeSchedule(SCHEDULE_ID, adminReq, 1L, true);

        assertNotNull(ktvLog.getAdminReviewedAt());
        assertEquals(1L, ktvLog.getAdminReviewerId());
        assertEquals("PASSED", ktvLog.getAdminStatus());
        assertEquals("Admin đã kiểm tra lại", ktvLog.getAdminNote());
        assertTrue(ktvLog.getAdminPhotoUrls().contains("admin.jpg"));
    }

    @Test
    void failureReportTitleUsesFailedCriteriaContentForBothLockerAndDrone() {
        LockerUnit locker = lockerRepository.findById(LOCKER_ID).orElseThrow();
        locker.setCode("LK-01");
        service.completeSchedule(SCHEDULE_ID, items("PASS", "FAIL", "PASS"), TECH, false);
        ArgumentCaptor<LockerReport> lockerReportCap = ArgumentCaptor.forClass(LockerReport.class);
        verify(reportRepository, atLeastOnce()).save(lockerReportCap.capture());
        assertTrue(lockerReportCap.getValue().getTitle().contains("Cảm biến cửa"),
                "Expected failed criteria in locker report title, got: " + lockerReportCap.getValue().getTitle());
        assertTrue(lockerReportCap.getValue().getTitle().contains("LK-01"));
    }

    @Test
    void ktvCannotSubmitBeforeScheduleIsDue() {
        schedule.setNextDueAt(LocalDateTime.now().plusDays(3));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.completeSchedule(SCHEDULE_ID, items("PASS", "PASS", "PASS"), TECH, false));
        assertEquals("SCHEDULE_NOT_DUE", ex.getCode());
    }

    @Test
    void pagedSchedulesFiltersByLifecycleStatusAndPaginates() {
        MaintenanceSchedule ongoing = new MaintenanceSchedule();
        ongoing.setId(101L);
        ongoing.setLockerId(LOCKER_ID);
        ongoing.setTitle("Lịch đang đến hạn");
        ongoing.setIntervalDays(30);
        ongoing.setNextDueAt(LocalDateTime.now().minusHours(1));
        ongoing.setActive(true);

        MaintenanceSchedule upcoming = new MaintenanceSchedule();
        upcoming.setId(102L);
        upcoming.setLockerId(LOCKER_ID);
        upcoming.setTitle("Lịch sắp diễn ra");
        upcoming.setIntervalDays(30);
        upcoming.setNextDueAt(LocalDateTime.now().plusDays(5));
        upcoming.setActive(true);

        MaintenanceSchedule ended = new MaintenanceSchedule();
        ended.setId(103L);
        ended.setLockerId(LOCKER_ID);
        ended.setTitle("Lịch đã kết thúc");
        ended.setIntervalDays(30);
        ended.setNextDueAt(LocalDateTime.now().minusDays(10));
        ended.setEndDate(LocalDateTime.now().minusDays(1));
        ended.setActive(false);

        when(scheduleRepository.findByDeletedAtIsNullOrderByNextDueAtAsc())
                .thenReturn(List.of(ongoing, upcoming, ended));

        var allPage = service.listSchedulesPaged("LOCKER", "ALL", null, null, 0, 2);
        assertEquals(3, allPage.totalElements());
        assertEquals(2, allPage.totalPages());
        assertEquals(2, allPage.content().size());
        assertEquals(1, allPage.ongoingCount());
        assertEquals(1, allPage.upcomingCount());
        assertEquals(1, allPage.endedCount());
        assertEquals("ONGOING", allPage.content().get(0).lifecycleStatus());
        assertEquals("UPCOMING", allPage.content().get(1).lifecycleStatus());

        var endedPage = service.listSchedulesPaged("LOCKER", "ENDED", null, null, 0, 10);
        assertEquals(1, endedPage.totalElements());
        assertEquals("ENDED", endedPage.content().get(0).lifecycleStatus());
    }

    @Test
    void lifecycleStatusFollowsStartDateAndEndDateWindowNotNextCycleDue() {
        // Lịch đã bắt đầu hôm qua, kết thúc sau 30 ngày, kỳ tiếp theo còn 15 ngày nữa -> vẫn ĐANG HIỆU LỰC (ONGOING), due = false
        MaintenanceSchedule activeBetweenCycles = new MaintenanceSchedule();
        activeBetweenCycles.setId(104L);
        activeBetweenCycles.setLockerId(LOCKER_ID);
        activeBetweenCycles.setTitle("Lịch đang trong khoảng hiệu lực");
        activeBetweenCycles.setIntervalDays(15);
        activeBetweenCycles.setStartDate(LocalDateTime.now().minusDays(1));
        activeBetweenCycles.setNextDueAt(LocalDateTime.now().plusDays(15));
        activeBetweenCycles.setEndDate(LocalDateTime.now().plusDays(30));
        activeBetweenCycles.setActive(true);

        // Lịch bắt đầu sau 3 ngày -> CHƯA BẮT ĐẦU (UPCOMING)
        MaintenanceSchedule notStarted = new MaintenanceSchedule();
        notStarted.setId(105L);
        notStarted.setLockerId(LOCKER_ID);
        notStarted.setTitle("Lịch chưa bắt đầu");
        notStarted.setIntervalDays(7);
        notStarted.setStartDate(LocalDateTime.now().plusDays(3));
        notStarted.setNextDueAt(LocalDateTime.now().plusDays(3));
        notStarted.setEndDate(LocalDateTime.now().plusDays(30));
        notStarted.setActive(true);

        // Lịch đã qua ngày kết thúc -> ĐÃ KẾT THÚC (ENDED)
        MaintenanceSchedule pastEnd = new MaintenanceSchedule();
        pastEnd.setId(106L);
        pastEnd.setLockerId(LOCKER_ID);
        pastEnd.setTitle("Lịch quá ngày kết thúc");
        pastEnd.setIntervalDays(7);
        pastEnd.setStartDate(LocalDateTime.now().minusDays(20));
        pastEnd.setNextDueAt(LocalDateTime.now().minusDays(2));
        pastEnd.setEndDate(LocalDateTime.now().minusDays(1));
        pastEnd.setActive(true);

        when(scheduleRepository.findByDeletedAtIsNullOrderByNextDueAtAsc())
                .thenReturn(List.of(activeBetweenCycles, notStarted, pastEnd));

        var page = service.listSchedulesPaged("LOCKER", "ALL", null, null, 0, 10);
        assertEquals(1, page.ongoingCount());
        assertEquals(1, page.upcomingCount());
        assertEquals(1, page.endedCount());

        var ongoingDto = page.content().stream().filter(s -> s.id().equals(104L)).findFirst().orElseThrow();
        assertEquals("ONGOING", ongoingDto.lifecycleStatus());
        assertFalse(Boolean.TRUE.equals(ongoingDto.due()));

        var upcomingDto = page.content().stream().filter(s -> s.id().equals(105L)).findFirst().orElseThrow();
        assertEquals("UPCOMING", upcomingDto.lifecycleStatus());

        var endedDto = page.content().stream().filter(s -> s.id().equals(106L)).findFirst().orElseThrow();
        assertEquals("ENDED", endedDto.lifecycleStatus());
    }

    @Test
    void ongoingScheduleWithOldPreviousCycleLogCanBeDeletedAndReassigned() {
        MaintenanceSchedule activeSchedule = new MaintenanceSchedule();
        activeSchedule.setId(107L);
        activeSchedule.setLockerId(LOCKER_ID);
        activeSchedule.setTitle("Lịch đang hiệu lực không có KTV kiểm tra");
        activeSchedule.setIntervalDays(10);
        activeSchedule.setStartDate(LocalDateTime.now().minusDays(45));
        activeSchedule.setLastDoneAt(LocalDateTime.now().minusDays(45));
        activeSchedule.setNextDueAt(LocalDateTime.now().minusDays(35));
        activeSchedule.setEndDate(LocalDateTime.now().plusDays(1));
        activeSchedule.setAssignedTechnicianId(TECH);
        activeSchedule.setActive(true);

        // Biên bản cũ từ kỳ trước (trước nextDueAt) dù chưa có adminReviewedAt không được khoá lịch hiện tại
        MaintenanceInspectionLog oldLog = new MaintenanceInspectionLog();
        oldLog.setId(901L);
        oldLog.setScheduleId(107L);
        oldLog.setStatus("PASSED");
        oldLog.setCreatedAt(LocalDateTime.now().minusDays(45));

        when(scheduleRepository.findById(107L)).thenReturn(Optional.of(activeSchedule));
        when(scheduleRepository.findByDeletedAtIsNullOrderByNextDueAtAsc()).thenReturn(List.of(activeSchedule));
        when(inspectionLogRepository.findFirstByScheduleIdOrderByCreatedAtDesc(107L)).thenReturn(Optional.of(oldLog));

        var page = service.listSchedulesPaged("LOCKER", "ONGOING", null, null, 0, 10);
        var dto = page.content().get(0);
        assertEquals("ONGOING", dto.lifecycleStatus());
        assertFalse(Boolean.TRUE.equals(dto.awaitingAdminReview()));
        assertFalse(Boolean.TRUE.equals(dto.inspectionInProgress()));

        // Được phép xoá bình thường vì không có KTV nào đang kiểm tra kỳ hiện tại
        assertDoesNotThrow(() -> service.deleteSchedule(107L, 1L, "Không cần dùng nữa"));
        assertFalse(Boolean.TRUE.equals(activeSchedule.getActive()));
    }

    @Test
    void listSchedulesPagedFiltersByDeviceForBothKioskAndDrone() {
        MaintenanceSchedule kiosk1 = new MaintenanceSchedule();
        kiosk1.setId(201L);
        kiosk1.setLockerId(10L);
        kiosk1.setAssignedTechnicianId(TECH);
        kiosk1.setTitle("Kiểm tra Kiosk A");
        kiosk1.setIntervalDays(7);
        kiosk1.setStartDate(LocalDateTime.now().minusDays(2));
        kiosk1.setNextDueAt(LocalDateTime.now().plusDays(2));
        kiosk1.setEndDate(LocalDateTime.now().plusDays(30));
        kiosk1.setActive(true);

        MaintenanceSchedule kiosk2 = new MaintenanceSchedule();
        kiosk2.setId(202L);
        kiosk2.setLockerId(20L);
        kiosk2.setAssignedTechnicianId(OTHER_TECH);
        kiosk2.setTitle("Kiểm tra Kiosk B");
        kiosk2.setIntervalDays(7);
        kiosk2.setStartDate(LocalDateTime.now().plusDays(5));
        kiosk2.setNextDueAt(LocalDateTime.now().plusDays(5));
        kiosk2.setEndDate(LocalDateTime.now().plusDays(30));
        kiosk2.setActive(true);

        MaintenanceSchedule drone1 = new MaintenanceSchedule();
        drone1.setId(203L);
        drone1.setDroneUnitId(501L);
        drone1.setAssignedTechnicianId(TECH);
        drone1.setTitle("Kiểm tra Drone 01");
        drone1.setIntervalDays(14);
        drone1.setStartDate(LocalDateTime.now().minusDays(1));
        drone1.setNextDueAt(LocalDateTime.now().plusDays(3));
        drone1.setEndDate(LocalDateTime.now().plusDays(30));
        drone1.setActive(true);

        MaintenanceSchedule drone2 = new MaintenanceSchedule();
        drone2.setId(204L);
        drone2.setDroneUnitId(502L);
        drone2.setAssignedTechnicianId(TECH);
        drone2.setTitle("Kiểm tra Drone 02");
        drone2.setIntervalDays(14);
        drone2.setStartDate(LocalDateTime.now().minusDays(10));
        drone2.setNextDueAt(LocalDateTime.now().minusDays(2));
        drone2.setEndDate(LocalDateTime.now().minusDays(1));
        drone2.setActive(true);

        when(scheduleRepository.findByDeletedAtIsNullOrderByNextDueAtAsc())
                .thenReturn(List.of(kiosk1, kiosk2, drone1, drone2));

        var kioskFiltered = service.listSchedulesPaged("LOCKER", "ALL", null, 10L, null, null, 0, 10);
        assertEquals(1, kioskFiltered.totalElements());
        assertEquals(201L, kioskFiltered.content().get(0).id());
        assertEquals(1, kioskFiltered.ongoingCount());
        assertEquals(0, kioskFiltered.upcomingCount());
        // Facet đếm theo thiết bị giữ nguyên tổng số các thiết bị để chuyển nhanh; KTV lọc theo thiết bị đang chọn
        assertEquals(2L, kioskFiltered.deviceTotalCount());
        assertEquals(1L, kioskFiltered.deviceCounts().get(10L));
        assertEquals(1L, kioskFiltered.deviceCounts().get(20L));
        assertEquals(1L, kioskFiltered.technicianTotalCount());
        assertEquals(1L, kioskFiltered.technicianCounts().get(TECH));
        assertNull(kioskFiltered.technicianCounts().get(OTHER_TECH));

        var droneFiltered = service.listSchedulesPaged("DRONE", "ALL", null, null, 502L, null, 0, 10);
        assertEquals(1, droneFiltered.totalElements());
        assertEquals(204L, droneFiltered.content().get(0).id());
        assertEquals(1, droneFiltered.endedCount());
        assertEquals(0, droneFiltered.ongoingCount());
        assertEquals(2L, droneFiltered.deviceTotalCount());
        assertEquals(1L, droneFiltered.deviceCounts().get(501L));
        assertEquals(1L, droneFiltered.deviceCounts().get(502L));
        assertEquals(1L, droneFiltered.technicianTotalCount());
        assertEquals(1L, droneFiltered.technicianCounts().get(TECH));
    }

    @Test
    void createDroneScheduleBlockedWhenAllStationDronesMaintainSameDayAndSuggestsSafeDate() {
        java.time.ZoneId vnZone = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
        java.time.ZoneId sysZone = java.time.ZoneId.systemDefault();
        java.time.LocalDate todayVn = java.time.LocalDate.now(vnZone);
        java.time.LocalDate day2 = todayVn.plusDays(2);
        java.time.LocalDate day3 = todayVn.plusDays(3);
        java.time.LocalDate day30 = todayVn.plusDays(30);

        DroneUnit drn1 = new DroneUnit();
        drn1.setId(501L);
        drn1.setCode("DRN-01");
        drn1.setLockerId(LOCKER_ID);
        drn1.setStatus("IDLE");
        drn1.setActive(true);

        DroneUnit drn2 = new DroneUnit();
        drn2.setId(502L);
        drn2.setCode("DRN-02");
        drn2.setLockerId(LOCKER_ID);
        drn2.setStatus("IDLE");
        drn2.setActive(true);

        MaintenanceSchedule existingDrn1 = new MaintenanceSchedule();
        existingDrn1.setId(601L);
        existingDrn1.setDroneUnitId(501L);
        existingDrn1.setTitle("Bảo trì DRN-01");
        existingDrn1.setIntervalDays(7);
        existingDrn1.setStartDate(day2.atTime(9, 0).atZone(vnZone).withZoneSameInstant(sysZone).toLocalDateTime());
        existingDrn1.setNextDueAt(day2.atTime(9, 0).atZone(vnZone).withZoneSameInstant(sysZone).toLocalDateTime());
        existingDrn1.setEndDate(day30.atTime(23, 59).atZone(vnZone).withZoneSameInstant(sysZone).toLocalDateTime());
        existingDrn1.setActive(true);

        when(droneUnitRepository.findById(502L)).thenReturn(Optional.of(drn2));
        when(droneUnitRepository.findByLockerIdAndActiveTrueAndDeletedAtIsNullOrderByCodeAsc(LOCKER_ID))
                .thenReturn(List.of(drn1, drn2));
        when(scheduleRepository.findByDroneUnitIdInAndActiveTrueAndDeletedAtIsNullOrderByNextDueAtAsc(any()))
                .thenReturn(List.of(existingDrn1));
        when(userClient.getUser(TECH)).thenReturn(ApiResponse.ok(user(TECH, "DRONE_TECHNICIAN")));

        // 1. Trùng trực tiếp ngày bắt đầu (day2) ⇒ bị chặn và gợi ý sang day3
        var alloc = service.getStationDroneAllocation(502L, day2, day30, 7, null);
        assertTrue(alloc.blocked());
        assertEquals(2, alloc.totalActiveDrones());
        assertEquals(1, alloc.maxConcurrentMaintenance());
        assertFalse(alloc.conflictDays().isEmpty());
        assertEquals(day2, alloc.conflictDays().get(0).date());
        assertEquals(day3, alloc.suggestedStartDate());

        LocalDateTime day2Dt = day2.atTime(0, 0).atZone(vnZone).withZoneSameInstant(sysZone).toLocalDateTime();
        LocalDateTime day3Dt = day3.atTime(0, 0).atZone(vnZone).withZoneSameInstant(sysZone).toLocalDateTime();
        LocalDateTime day30Dt = day30.atTime(23, 59).atZone(vnZone).withZoneSameInstant(sysZone).toLocalDateTime();

        BusinessException directConflict = assertThrows(
                BusinessException.class,
                () -> service.createSchedule(new com.huynqb.laundrylocker.locker.dto.MaintenanceScheduleRequest(
                        null, 502L, "Bảo trì DRN-02", 7, TECH, "NORMAL",
                        null, "Cánh quạt", day2Dt, null, null, false, day30Dt)));
        assertEquals("STATION_ALL_DRONES_MAINTENANCE_CONFLICT", directConflict.getCode());

        // 2. Ngày bắt đầu lệch (day3) nhưng chu kỳ 6 ngày sẽ đụng ngày day2 + 7 = day9 ⇒ vẫn phát hiện và chặn
        BusinessException cycleConflict = assertThrows(
                BusinessException.class,
                () -> service.createSchedule(new com.huynqb.laundrylocker.locker.dto.MaintenanceScheduleRequest(
                        null, 502L, "Bảo trì DRN-02", 6, TECH, "NORMAL",
                        null, "Cánh quạt", day3Dt, null, null, false, day30Dt)));
        assertEquals("STATION_ALL_DRONES_MAINTENANCE_CONFLICT", cycleConflict.getCode());

        // 3. Lệch ngày (day3) cùng chu kỳ 7 ngày ⇒ không bao giờ trùng, cho phép tạo
        var safeAlloc = service.getStationDroneAllocation(502L, day3, day30, 7, null);
        assertFalse(safeAlloc.blocked());
        assertDoesNotThrow(() -> service.createSchedule(new com.huynqb.laundrylocker.locker.dto.MaintenanceScheduleRequest(
                null, 502L, "Bảo trì DRN-02", 7, TECH, "NORMAL",
                null, "Cánh quạt", day3Dt, null, null, false, day30Dt)));
    }

    @Test
    void stationWithThreeDronesAllowsTwoConcurrentButBlocksAllThreeSameDay() {
        java.time.ZoneId vnZone = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
        java.time.ZoneId sysZone = java.time.ZoneId.systemDefault();
        java.time.LocalDate todayVn = java.time.LocalDate.now(vnZone);
        java.time.LocalDate day5 = todayVn.plusDays(5);
        java.time.LocalDate day6 = todayVn.plusDays(6);
        java.time.LocalDate day25 = todayVn.plusDays(25);

        DroneUnit d1 = new DroneUnit(); d1.setId(511L); d1.setCode("DRN-A"); d1.setLockerId(LOCKER_ID); d1.setActive(true);
        DroneUnit d2 = new DroneUnit(); d2.setId(512L); d2.setCode("DRN-B"); d2.setLockerId(LOCKER_ID); d2.setActive(true);
        DroneUnit d3 = new DroneUnit(); d3.setId(513L); d3.setCode("DRN-C"); d3.setLockerId(LOCKER_ID); d3.setActive(true);

        MaintenanceSchedule s1 = new MaintenanceSchedule();
        s1.setId(611L); s1.setDroneUnitId(511L); s1.setIntervalDays(10); s1.setActive(true);
        s1.setNextDueAt(day5.atTime(8, 0).atZone(vnZone).withZoneSameInstant(sysZone).toLocalDateTime());
        s1.setEndDate(day25.atTime(23, 59).atZone(vnZone).withZoneSameInstant(sysZone).toLocalDateTime());

        MaintenanceSchedule s2 = new MaintenanceSchedule();
        s2.setId(612L); s2.setDroneUnitId(512L); s2.setIntervalDays(10); s2.setActive(true);
        s2.setNextDueAt(day5.atTime(8, 0).atZone(vnZone).withZoneSameInstant(sysZone).toLocalDateTime());
        s2.setEndDate(day25.atTime(23, 59).atZone(vnZone).withZoneSameInstant(sysZone).toLocalDateTime());

        when(droneUnitRepository.findById(513L)).thenReturn(Optional.of(d3));
        when(droneUnitRepository.findByLockerIdAndActiveTrueAndDeletedAtIsNullOrderByCodeAsc(LOCKER_ID))
                .thenReturn(List.of(d1, d2, d3));
        when(scheduleRepository.findByDroneUnitIdInAndActiveTrueAndDeletedAtIsNullOrderByNextDueAtAsc(any()))
                .thenReturn(List.of(s1, s2));

        // 2/3 đã bảo trì vào day5 ⇒ thêm DRN-C vào day5 (3/3) bị chặn
        var blockedAlloc = service.getStationDroneAllocation(513L, day5, day25, 10, null);
        assertTrue(blockedAlloc.blocked());
        assertEquals(2, blockedAlloc.maxConcurrentMaintenance());
        assertEquals(day6, blockedAlloc.suggestedStartDate());

        // Chuyển DRN-C sang day6 ⇒ luôn còn ít nhất 1 drone tại trạm → hợp lệ
        var okAlloc = service.getStationDroneAllocation(513L, day6, day25, 10, null);
        assertFalse(okAlloc.blocked());
    }

    @Test
    void stationWithSingleDroneIsNotRestrictedAndHasNoWarning() {
        java.time.ZoneId vnZone = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
        java.time.ZoneId sysZone = java.time.ZoneId.systemDefault();
        java.time.LocalDate todayVn = java.time.LocalDate.now(vnZone);
        java.time.LocalDate day2 = todayVn.plusDays(2);
        java.time.LocalDate day20 = todayVn.plusDays(20);

        DroneUnit soloDrone = new DroneUnit();
        soloDrone.setId(520L);
        soloDrone.setCode("DRN-SOLO");
        soloDrone.setLockerId(LOCKER_ID);
        soloDrone.setStatus("IDLE");
        soloDrone.setActive(true);

        when(droneUnitRepository.findById(520L)).thenReturn(Optional.of(soloDrone));
        when(droneUnitRepository.findByLockerIdAndActiveTrueAndDeletedAtIsNullOrderByCodeAsc(LOCKER_ID))
                .thenReturn(List.of(soloDrone));
        when(scheduleRepository.findByDroneUnitIdInAndActiveTrueAndDeletedAtIsNullOrderByNextDueAtAsc(any()))
                .thenReturn(List.of());
        when(userClient.getUser(TECH)).thenReturn(ApiResponse.ok(user(TECH, "DRONE_TECHNICIAN")));

        var alloc = service.getStationDroneAllocation(520L, day2, day20, 7, null);
        assertEquals(1, alloc.totalActiveDrones());
        assertFalse(alloc.blocked());
        assertNull(alloc.warningMessage());
        assertTrue(alloc.conflictDays().isEmpty());

        LocalDateTime day2Dt = day2.atTime(0, 0).atZone(vnZone).withZoneSameInstant(sysZone).toLocalDateTime();
        LocalDateTime day20Dt = day20.atTime(23, 59).atZone(vnZone).withZoneSameInstant(sysZone).toLocalDateTime();
        assertDoesNotThrow(() -> service.createSchedule(new com.huynqb.laundrylocker.locker.dto.MaintenanceScheduleRequest(
                null, 520L, "Bảo trì DRN-SOLO", 7, TECH, "NORMAL",
                null, "Cánh quạt", day2Dt, null, null, false, day20Dt)));
    }

    @Test
    void reassignedFormerTechnicianSeesOnlyOwnHistoryWhileNewTechnicianSeesAll() {
        Long oldTech = TECH;
        Long newTech = OTHER_TECH;
        Long unrelatedTech = 999L;

        MaintenanceSchedule reassignedSchedule = new MaintenanceSchedule();
        reassignedSchedule.setId(601L);
        reassignedSchedule.setLockerId(LOCKER_ID);
        reassignedSchedule.setTitle("Kiểm tra tủ định kỳ");
        reassignedSchedule.setIntervalDays(14);
        reassignedSchedule.setStartDate(LocalDateTime.now().minusDays(20));
        reassignedSchedule.setNextDueAt(LocalDateTime.now().minusDays(1));
        reassignedSchedule.setEndDate(LocalDateTime.now().plusDays(30));
        reassignedSchedule.setActive(true);
        // Admin đã chuyển phân công sang newTech và newTech đã hoàn tất một lần kiểm tra mới (FAILED)
        reassignedSchedule.setAssignedTechnicianId(newTech);
        LocalDateTime oldDoneAt = LocalDateTime.now().minusDays(15);
        LocalDateTime newDoneAt = LocalDateTime.now().minusDays(1);
        reassignedSchedule.setLastDoneAt(newDoneAt);
        reassignedSchedule.setLastResult("FAILED");
        reassignedSchedule.setPendingReportId(888L);

        MaintenanceInspectionLog oldLog = new MaintenanceInspectionLog();
        oldLog.setId(7001L);
        oldLog.setScheduleId(601L);
        oldLog.setLockerId(LOCKER_ID);
        oldLog.setTechnicianId(oldTech);
        oldLog.setStatus("PASSED");
        oldLog.setCreatedAt(oldDoneAt);
        oldLog.setAdminReviewedAt(oldDoneAt.plusHours(2));

        MaintenanceInspectionLog newLog = new MaintenanceInspectionLog();
        newLog.setId(7002L);
        newLog.setScheduleId(601L);
        newLog.setLockerId(LOCKER_ID);
        newLog.setTechnicianId(newTech);
        newLog.setStatus("FAILED");
        newLog.setCreatedReportId(888L);
        newLog.setCreatedAt(newDoneAt);

        when(scheduleRepository.findByDeletedAtIsNullOrderByNextDueAtAsc()).thenReturn(List.of(reassignedSchedule));
        when(scheduleRepository.findById(601L)).thenReturn(Optional.of(reassignedSchedule));
        when(inspectionLogRepository.findByTechnicianIdOrderByCreatedAtDesc(oldTech)).thenReturn(List.of(oldLog));
        when(inspectionLogRepository.findByTechnicianIdOrderByCreatedAtDesc(newTech)).thenReturn(List.of(newLog));
        when(inspectionLogRepository.findByTechnicianIdOrderByCreatedAtDesc(unrelatedTech)).thenReturn(List.of());
        when(inspectionLogRepository.findByScheduleIdOrderByCreatedAtDesc(601L)).thenReturn(List.of(newLog, oldLog));
        when(inspectionLogRepository.findFirstByScheduleIdOrderByCreatedAtDesc(601L)).thenReturn(Optional.of(newLog));
        when(userClient.getUser(newTech)).thenReturn(ApiResponse.ok(user(newTech, "LOCKER_TECHNICIAN")));

        // 1. KTV cũ vẫn thấy lịch trong danh sách, gắn cờ reassignedToOther=true, KHÔNG lộ kết quả/phiếu mới của KTV mới
        var oldTechList = service.listSchedules(oldTech, "LOCKER", "ALL", null, null);
        assertEquals(1, oldTechList.size());
        var oldView = oldTechList.get(0);
        assertTrue(Boolean.TRUE.equals(oldView.reassignedToOther()));
        assertFalse(Boolean.TRUE.equals(oldView.due()));
        assertEquals(newTech, oldView.assignedTechnicianId());
        assertEquals("PASSED", oldView.lastResult());
        assertEquals(oldDoneAt, oldView.lastDoneAt());
        assertNull(oldView.pendingReportId());

        // 2. Nhật ký kiểm tra cho KTV cũ CHỈ chứa biên bản của KTV cũ
        var oldViewerLogs = service.listScheduleInspectionLogsForViewer(601L, oldTech, false);
        assertEquals(1, oldViewerLogs.size());
        assertEquals(7001L, oldViewerLogs.get(0).id());

        // 3. KTV mới đang phụ trách vẫn xem được đầy đủ toàn bộ lịch sử (cả của KTV cũ lẫn mới)
        var newViewerLogs = service.listScheduleInspectionLogsForViewer(601L, newTech, false);
        assertEquals(2, newViewerLogs.size());
        var newTechList = service.listSchedules(newTech, "LOCKER", "ALL", null, null);
        assertEquals(1, newTechList.size());
        assertFalse(Boolean.TRUE.equals(newTechList.get(0).reassignedToOther()));

        // 4. KTV không liên quan không thấy lịch này
        assertTrue(service.listSchedules(unrelatedTech, "LOCKER", "ALL", null, null).isEmpty());
    }

    @Test
    void endedScheduleCannotBeDeleted() {
        MaintenanceSchedule endedSchedule = new MaintenanceSchedule();
        endedSchedule.setId(602L);
        endedSchedule.setLockerId(LOCKER_ID);
        endedSchedule.setTitle("Lịch cũ đã kết thúc");
        endedSchedule.setIntervalDays(0);
        endedSchedule.setActive(false); // Đã kết thúc tự nhiên nhưng chưa bị xoá mềm
        endedSchedule.setDeletedAt(null);
        endedSchedule.setNextDueAt(LocalDateTime.now().minusDays(10));
        endedSchedule.setEndDate(LocalDateTime.now().minusDays(5));

        when(scheduleRepository.findById(602L)).thenReturn(Optional.of(endedSchedule));
        when(inspectionLogRepository.findFirstByScheduleIdOrderByCreatedAtDesc(602L)).thenReturn(Optional.empty());

        assertEquals("SCHEDULE_ENDED_NOT_DELETABLE",
                assertThrows(BusinessException.class,
                        () -> service.deleteSchedule(602L, 1L, "Dọn dẹp lịch đã kết thúc")).getCode());
        assertNull(endedSchedule.getDeletedAt());
    }

    @Test
    void deletedScheduleShowsAsEndedWithReasonAndCannotBeDeletedTwice() {
        MaintenanceSchedule schedule = new MaintenanceSchedule();
        schedule.setId(603L);
        schedule.setLockerId(LOCKER_ID);
        schedule.setAssignedTechnicianId(TECH);
        schedule.setTitle("Lịch đang chạy");
        schedule.setIntervalDays(30);
        schedule.setActive(true);
        schedule.setStartDate(LocalDateTime.now().minusDays(5));
        schedule.setNextDueAt(LocalDateTime.now().minusDays(2));
        schedule.setEndDate(LocalDateTime.now().plusDays(60));

        when(scheduleRepository.findById(603L)).thenReturn(Optional.of(schedule));
        when(inspectionLogRepository.findFirstByScheduleIdOrderByCreatedAtDesc(603L)).thenReturn(Optional.empty());

        assertDoesNotThrow(() -> service.deleteSchedule(603L, 1L, "Thiết bị ngừng vận hành"));
        assertNotNull(schedule.getDeletedAt());
        assertEquals(1L, schedule.getDeletedBy());
        assertEquals("Thiết bị ngừng vận hành", schedule.getDeletedReason());

        // Lịch đã xoá hiện ở nhóm "Đã kết thúc" kèm lý do, không đến hạn / quá hạn nữa
        when(scheduleRepository.findByDeletedAtIsNotNullOrderByDeletedAtDesc()).thenReturn(List.of(schedule));
        var page = service.listSchedulesPaged("LOCKER", "ENDED", null, null, 0, 10);
        assertEquals(1, page.endedCount());
        assertEquals(1, page.deletedCount());
        var dto = page.content().get(0);
        assertEquals("ENDED", dto.lifecycleStatus());
        assertTrue(Boolean.TRUE.equals(dto.deleted()));
        assertEquals("Thiết bị ngừng vận hành", dto.deletedReason());
        assertFalse(Boolean.TRUE.equals(dto.due()));
        assertFalse(Boolean.TRUE.equals(dto.overdue()));
        assertEquals(0, page.dueOrOverdueCount());

        // KTV phụ trách vẫn thấy lịch trong danh sách của mình (nhóm Đã kết thúc)
        var mine = service.listSchedules(TECH, "LOCKER", "ENDED", null, null);
        assertEquals(1, mine.size());
        assertTrue(Boolean.TRUE.equals(mine.get(0).deleted()));

        // Xoá lại lần 2 bị chặn
        assertEquals("SCHEDULE_INACTIVE",
                assertThrows(BusinessException.class,
                        () -> service.deleteSchedule(603L, 1L, "Xoá lại")).getCode());
    }

    @Test
    void failedInspectionBlocksAdminReviewUntilReportResolvedThenFlipsOverallResultToPassedWithReason() {
        // 1. KTV kiểm tra KHÔNG ĐẠT -> mở phiếu RPT-200
        service.completeSchedule(SCHEDULE_ID, items("PASS", "FAIL", "PASS"), TECH, false);
        MaintenanceInspectionLog ktvLog = savedLog();
        assertEquals("FAILED", ktvLog.getStatus());
        assertEquals(200L, ktvLog.getCreatedReportId());
        assertEquals(200L, schedule.getPendingReportId());
        assertEquals("FAILED", schedule.getLastResult());

        ArgumentCaptor<LockerReport> reportCap = ArgumentCaptor.forClass(LockerReport.class);
        verify(reportRepository, atLeastOnce()).save(reportCap.capture());
        LockerReport openedReport = reportCap.getValue();
        openedReport.setStatus("IN_PROGRESS");
        openedReport.setAssignedToUserId(TECH);
        when(reportRepository.findById(200L)).thenReturn(Optional.of(openedReport));
        when(inspectionLogRepository.findFirstByScheduleIdOrderByCreatedAtDesc(SCHEDULE_ID))
                .thenReturn(Optional.of(ktvLog));
        when(scheduleRepository.findByDeletedAtIsNullOrderByNextDueAtAsc()).thenReturn(List.of(schedule));

        // 2. Khi phiếu RPT-200 còn mở: awaitingAdminReview phải là FALSE và Admin KHÔNG được ghi nhận
        var beforeResolveList = service.listSchedules(null, "LOCKER", "ALL", null, null);
        assertFalse(Boolean.TRUE.equals(beforeResolveList.get(0).awaitingAdminReview()));
        assertEquals("SCHEDULE_PENDING_REPORT",
                assertThrows(BusinessException.class,
                        () -> service.completeSchedule(SCHEDULE_ID, items("PASS", "PASS", "PASS"), 1L, true))
                        .getCode());

        // 3. KTV xử lý xong phiếu RPT-200 kèm lý do -> kết quả chung đổi về Đạt (PASSED) + lưu lý do + mở khoá cho Admin ghi nhận
        when(scheduleRepository.findByPendingReportId(200L)).thenReturn(List.of(schedule));
        when(inspectionLogRepository.findByCreatedReportId(200L)).thenReturn(List.of(ktvLog));
        when(repairLogRepository.save(any())).thenAnswer(inv -> {
            com.huynqb.laundrylocker.locker.model.RepairLog rl = inv.getArgument(0);
            rl.setId(500L);
            return rl;
        });
        when(userClient.getUser(TECH)).thenReturn(ApiResponse.ok(user(TECH, "LOCKER_TECHNICIAN")));

        service.resolveReportAndClearFault(
                200L,
                TECH,
                new com.huynqb.laundrylocker.locker.dto.ResolveReportRequest(
                        "[NGHIỆM THU THÀNH CÔNG] Đã thay cảm biến cửa mới và test đóng mở ổn định", null),
                false);

        assertNull(schedule.getPendingReportId());
        assertEquals("PASSED", schedule.getLastResult());
        assertEquals("PASSED", ktvLog.getStatus());
        assertNotNull(ktvLog.getRemediatedAt());
        assertNotNull(ktvLog.getRemediationReason());
        assertTrue(ktvLog.getRemediationReason().contains("RPT-200"));
        assertTrue(ktvLog.getRemediationReason().contains("Đã thay cảm biến cửa mới"));

        var afterResolveList = service.listSchedules(null, "LOCKER", "ALL", null, null);
        assertTrue(Boolean.TRUE.equals(afterResolveList.get(0).awaitingAdminReview()));

        // 4. Admin ghi nhận kết quả cuối cùng thành công
        when(userClient.getUser(1L)).thenReturn(ApiResponse.ok(user(1L, "ADMIN")));
        var finalReview = service.completeSchedule(SCHEDULE_ID, items("PASS", "PASS", "PASS"), 1L, true);
        assertFalse(Boolean.TRUE.equals(finalReview.awaitingAdminReview()));
        assertEquals("PASSED", ktvLog.getAdminStatus());
        assertNotNull(ktvLog.getAdminReviewedAt());
    }

    @Test
    void adminRejectionOpensNewTicketOnRound1AndEscalatesOnRound2() {
        LockerUnit locker = lockerRepository.findById(LOCKER_ID).orElseThrow();
        locker.setStatus("ACTIVE");
        locker.setAssignedTechnicianId(TECH);

        // KTV đã kiểm tra không đạt → mở RPT-200 và đã xử lý xong RPT-200
        MaintenanceInspectionLog ktvLog = new MaintenanceInspectionLog();
        ktvLog.setId(900L);
        ktvLog.setScheduleId(SCHEDULE_ID);
        ktvLog.setLockerId(LOCKER_ID);
        ktvLog.setTechnicianId(TECH);
        ktvLog.setTechnicianName("User " + TECH);
        ktvLog.setStatus("PASSED");
        ktvLog.setCreatedReportId(200L);
        ktvLog.setRemediationReason("Đã xử lý xong phiếu sự cố RPT-200: Đã dán decal");
        ktvLog.setRemediatedAt(LocalDateTime.now().minusMinutes(5));
        ktvLog.setCreatedAt(LocalDateTime.now().minusMinutes(10));

        LockerReport closedKtvReport = new LockerReport();
        closedKtvReport.setId(200L);
        closedKtvReport.setLockerId(LOCKER_ID);
        closedKtvReport.setStatus("RESOLVED");
        closedKtvReport.setScheduleId(SCHEDULE_ID);

        schedule.setPendingReportId(null);
        schedule.setLastResult("PASSED");
        schedule.setNextDueAt(LocalDateTime.now().plusDays(30));

        when(inspectionLogRepository.findFirstByScheduleIdOrderByCreatedAtDesc(SCHEDULE_ID))
                .thenReturn(Optional.of(ktvLog));
        when(reportRepository.findById(200L)).thenReturn(Optional.of(closedKtvReport));
        when(userClient.getUser(1L)).thenReturn(ApiResponse.ok(user(1L, "ADMIN")));
        when(userClient.getUser(88L)).thenReturn(ApiResponse.ok(user(88L, "LOCKER_TECHNICIAN")));

        // 1. Admin đánh giá KHÔNG ĐẠT mà không nhập lý do ⇒ bị chặn
        CompleteScheduleRequest noReasonFail = new CompleteScheduleRequest(
                null, null, null, null, null, null, null, null, null,
                List.of(
                        new InspectionItemResult("Khoá điện", "PASS", null),
                        new InspectionItemResult("Cảm biến cửa", "FAIL", null),
                        new InspectionItemResult("Màn hình", "PASS", null)),
                null);
        BusinessException reasonErr = assertThrows(
                BusinessException.class,
                () -> service.completeSchedule(SCHEDULE_ID, noReasonFail, 1L, true));
        assertEquals("ADMIN_REJECT_REASON_REQUIRED", reasonErr.getCode());

        // 2. Admin từ chối VÒNG 1 kèm lý do & đổi sang KTV #88 ⇒ mở phiếu MỚI RPT-201 (không ghi đè RPT-200)
        java.util.concurrent.atomic.AtomicLong reportSeq = new java.util.concurrent.atomic.AtomicLong(201L);
        java.util.Map<Long, LockerReport> reportStore = new java.util.HashMap<>();
        reportStore.put(200L, closedKtvReport);
        when(reportRepository.save(any(LockerReport.class))).thenAnswer(inv -> {
            LockerReport r = inv.getArgument(0);
            if (r.getId() == null) {
                r.setId(reportSeq.getAndIncrement());
            }
            reportStore.put(r.getId(), r);
            return r;
        });
        when(reportRepository.findById(anyLong())).thenAnswer(inv -> Optional.ofNullable(reportStore.get(inv.getArgument(0))));

        CompleteScheduleRequest round1Fail = new CompleteScheduleRequest(
                null, null, null, "Decal dán vẫn bị bong góc", null, null, null, null, null,
                List.of(
                        new InspectionItemResult("Khoá điện", "PASS", null),
                        new InspectionItemResult("Cảm biến cửa", "FAIL", "Vẫn còn bong tróc"),
                        new InspectionItemResult("Màn hình", "PASS", null)),
                88L);
        service.completeSchedule(SCHEDULE_ID, round1Fail, 1L, true);

        assertEquals(1, ktvLog.getAdminRejectionCount());
        assertEquals(200L, ktvLog.getCreatedReportId(), "Giữ nguyên phiếu KTV cũ RPT-200");
        assertEquals(201L, ktvLog.getAdminCreatedReportId(), "Mở phiếu mới RPT-201 cho vòng 1 QTV từ chối");
        assertFalse(Boolean.TRUE.equals(ktvLog.getEscalated()));
        assertEquals(201L, schedule.getPendingReportId());
        assertEquals("FAILED", schedule.getLastResult());
        assertEquals(88L, reportStore.get(201L).getAssignedToUserId());
        assertNotNull(ktvLog.getAdminRejectionHistory());
        assertTrue(ktvLog.getAdminRejectionHistory().contains("\"round\":1"));

        // 3. KTV #88 xử lý xong RPT-201 ⇒ adminReviewedAt mở lại (null) để Admin nghiệm thu vòng 2
        when(inspectionLogRepository.findByCreatedReportId(201L)).thenReturn(List.of());
        when(inspectionLogRepository.findByAdminCreatedReportId(201L)).thenReturn(List.of(ktvLog));
        when(scheduleRepository.findByPendingReportId(201L)).thenReturn(List.of(schedule));
        when(repairLogRepository.save(any(RepairLog.class))).thenAnswer(inv -> {
            RepairLog rl = inv.getArgument(0);
            rl.setId(501L);
            return rl;
        });
        service.resolveReportAndClearFault(
                201L,
                88L,
                new com.huynqb.laundrylocker.locker.dto.ResolveReportRequest("Đã dán lại toàn bộ bề mặt", null),
                false);

        assertNull(ktvLog.getAdminReviewedAt(), "Mở lại hàng chờ nghiệm thu vòng 2 cho QTV");
        assertEquals(1, ktvLog.getAdminRejectionCount(), "Giữ nguyên bộ đếm vòng từ chối = 1");
        assertNull(schedule.getPendingReportId());

        // 4. Admin từ chối VÒNG 2 (chạm trần 2/2) ⇒ Leo thang sự cố khẩn cấp RPT-202, khoá tủ MAINTENANCE, tách khỏi pendingReportId
        CompleteScheduleRequest round2Fail = new CompleteScheduleRequest(
                null, null, null, "Cửa tủ hư nặng, cần thay mới hoàn toàn", null, null, null, null, null,
                List.of(
                        new InspectionItemResult("Khoá điện", "PASS", null),
                        new InspectionItemResult("Cảm biến cửa", "FAIL", "Hư nặng không khắc phục tại chỗ được"),
                        new InspectionItemResult("Màn hình", "PASS", null)),
                88L);
        service.completeSchedule(SCHEDULE_ID, round2Fail, 1L, true);

        assertEquals(2, ktvLog.getAdminRejectionCount());
        assertTrue(Boolean.TRUE.equals(ktvLog.getEscalated()));
        assertEquals(202L, ktvLog.getEscalatedReportId());
        assertNotNull(ktvLog.getAdminReviewedAt(), "Đóng vòng lặp nghiệm thu định kỳ sau khi leo thang");
        assertNull(schedule.getPendingReportId(), "Tách phiếu leo thang khỏi pendingReportId của lịch định kỳ");
        assertTrue(Boolean.TRUE.equals(reportStore.get(202L).getBlocksLocker()));
        assertTrue(reportStore.get(202L).getTitle().contains("LEO THANG"));
        assertEquals("MAINTENANCE", locker.getStatus());
        assertTrue(ktvLog.getAdminRejectionHistory().contains("\"round\":2"));
        assertTrue(ktvLog.getAdminRejectionHistory().contains("\"escalated\":true"));
    }

    private MaintenanceInspectionLog savedLog() {
        ArgumentCaptor<MaintenanceInspectionLog> log = ArgumentCaptor.forClass(MaintenanceInspectionLog.class);
        verify(inspectionLogRepository, atLeastOnce()).save(log.capture());
        return log.getValue();
    }

    private static CompleteScheduleRequest items(String lock, String sensor, String screen) {
        return items(null, lock, sensor, screen);
    }

    private static CompleteScheduleRequest items(Long faultBoxId, String lock, String sensor, String screen) {
        return request(faultBoxId, List.of(
                new InspectionItemResult("Khoá điện", lock, null),
                new InspectionItemResult("Cảm biến cửa", sensor, "FAIL".equals(sensor) ? "Không nhận cửa" : null),
                new InspectionItemResult("Màn hình", screen, null)));
    }

    private static CompleteScheduleRequest request(Long faultBoxId, List<InspectionItemResult> items) {
        return new CompleteScheduleRequest(
                null, null, null, null, null, null, null, faultBoxId, null, items);
    }

    private static UserSummary user(Long id, String role) {
        return new UserSummary(id, null, null, "User " + id, "ACTIVE", Set.of(role));
    }
}
