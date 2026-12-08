package com.huynqb.laundrylocker.locker.service;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.common.dto.UserSummary;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.locker.client.IotClient;
import com.huynqb.laundrylocker.locker.client.OrderClient;
import com.huynqb.laundrylocker.locker.client.UserClient;
import com.huynqb.laundrylocker.locker.dto.CompleteScheduleRequest;
import com.huynqb.laundrylocker.locker.dto.InspectionItemResult;
import com.huynqb.laundrylocker.locker.dto.MaintenanceInspectionLogResponse;
import com.huynqb.laundrylocker.locker.dto.MaintenanceScheduleResponse;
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
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/// Kỳ kiểm tra quá hạn: Admin giao KTV thay thế MỘT kỳ; KTV phụ trách thiết bị giữ các kỳ sau.
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LockerServiceSubstitutionTest {

    private static final long LOCKER_ID = 10L;
    private static final long SCHEDULE_ID = 3L;
    private static final long PRIMARY = 42L;
    private static final long SUBSTITUTE = 43L;
    private static final long ADMIN = 1L;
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
    @Mock private MaintenanceScheduleSubstitutionRepository substitutionRepository;

    private LockerService service;
    private MaintenanceSchedule schedule;
    private final List<MaintenanceScheduleSubstitution> substitutions = new ArrayList<>();
    private final AtomicLong ids = new AtomicLong(500);

    @BeforeEach
    void setUp() {
        service = new LockerService(
                lockerRepository, boxRepository, reportRepository, repairLogRepository, scheduleRepository,
                inspectionLogRepository, ratingRepository, droneUnitRepository, droneDeviceRepository,
                droneMaintenanceLogRepository, droneIotLogRepository,
                iotClient, userClient, orderClient, attachmentService, rabbitTemplate, TestLockerRules.defaults(),
                presenceRepository);
        service.setSubstitutionRepository(substitutionRepository);

        LockerUnit locker = new LockerUnit();
        locker.setId(LOCKER_ID);
        locker.setName("Tủ A");
        locker.setStatus("ACTIVE");
        locker.setAssignedTechnicianId(PRIMARY);
        when(lockerRepository.findById(LOCKER_ID)).thenReturn(Optional.of(locker));

        schedule = new MaintenanceSchedule();
        schedule.setId(SCHEDULE_ID);
        schedule.setLockerId(LOCKER_ID);
        schedule.setTitle("Kiểm tra tuần");
        schedule.setIntervalDays(7);
        schedule.setStartDate(LocalDateTime.now().minusDays(20));
        schedule.setNextDueAt(LocalDateTime.now().minusDays(3));
        schedule.setChecklist(CHECKLIST);
        schedule.setAssignedTechnicianId(PRIMARY);
        schedule.setActive(true);
        when(scheduleRepository.findById(SCHEDULE_ID)).thenReturn(Optional.of(schedule));
        when(scheduleRepository.save(any(MaintenanceSchedule.class))).thenAnswer(inv -> inv.getArgument(0));
        when(scheduleRepository.findByDeletedAtIsNullOrderByNextDueAtAsc()).thenReturn(List.of(schedule));

        when(userClient.getUser(PRIMARY)).thenReturn(ApiResponse.ok(user(PRIMARY, "Phụ Trách", "LOCKER_TECHNICIAN")));
        when(userClient.getUser(SUBSTITUTE)).thenReturn(ApiResponse.ok(user(SUBSTITUTE, "Thay Thế", "LOCKER_TECHNICIAN")));
        when(userClient.getUser(ADMIN)).thenReturn(ApiResponse.ok(user(ADMIN, "Admin", "ADMIN")));

        // Kho lượt giao thay trong bộ nhớ.
        when(substitutionRepository.save(any(MaintenanceScheduleSubstitution.class))).thenAnswer(inv -> {
            MaintenanceScheduleSubstitution sub = inv.getArgument(0);
            if (sub.getId() == null) {
                sub.setId(ids.incrementAndGet());
                substitutions.add(sub);
            }
            return sub;
        });
        when(substitutionRepository.findByScheduleIdAndStatusOrderByCreatedAtDesc(anyLong(), anyString()))
                .thenAnswer(inv -> filter(inv.getArgument(0), null, List.of((String) inv.getArgument(1))));
        when(substitutionRepository.findBySubstituteTechnicianIdAndStatusInOrderByCreatedAtDesc(anyLong(), any()))
                .thenAnswer(inv -> filter(null, inv.getArgument(0), inv.getArgument(1)));
        when(substitutionRepository.findByScheduleIdAndSubstituteTechnicianIdAndStatusInOrderByCreatedAtDesc(
                anyLong(), anyLong(), any()))
                .thenAnswer(inv -> filter(inv.getArgument(0), inv.getArgument(1), inv.getArgument(2)));
    }

    @Test
    void adminCannotChangeTechnicianBeforeCycleIsOverdue() {
        schedule.setNextDueAt(LocalDateTime.now().plusDays(2));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.assignSubstituteTechnician(SCHEDULE_ID, SUBSTITUTE, null, ADMIN));

        assertEquals("SCHEDULE_NOT_OVERDUE", error.getCode());
        assertTrue(substitutions.isEmpty());
    }

    @Test
    void overdueCycleIsFlaggedForAdmin() {
        MaintenanceScheduleResponse dto = service.listSchedules(null, "LOCKER", "DUE_OVERDUE").get(0);

        assertTrue(dto.overdue());
        assertFalse(dto.dueToday());
        assertTrue(dto.overdueDays() >= 2);
        assertEquals("ADMIN", dto.viewerRole());
    }

    @Test
    void substituteHandlesOnlyTheOverdueCycleAndPrimaryKeepsLaterCycles() {
        MaintenanceScheduleResponse assigned =
                service.assignSubstituteTechnician(SCHEDULE_ID, SUBSTITUTE, "KTV phụ trách nghỉ phép", ADMIN);

        assertEquals(PRIMARY, assigned.assignedTechnicianId(), "KTV phụ trách lịch vẫn là KTV thiết bị");
        assertEquals(SUBSTITUTE, assigned.substituteTechnicianId());
        assertEquals("Thay Thế", assigned.substituteTechnicianName());
        // Báo cả KTV thay thế lẫn KTV phụ trách thiết bị.
        verify(rabbitTemplate, atLeast(2)).convertAndSend(anyString(), anyString(), any(Object.class));

        // KTV phụ trách thiết bị thấy kỳ đã giao cho người khác và không được làm kỳ này.
        MaintenanceScheduleResponse primaryView = service.listSchedules(PRIMARY, "LOCKER").get(0);
        assertEquals("PRIMARY", primaryView.viewerRole());
        assertEquals("Thay Thế", primaryView.substituteTechnicianName());
        assertFalse(primaryView.due());
        BusinessException primaryError = assertThrows(BusinessException.class,
                () -> service.completeSchedule(SCHEDULE_ID, passAll(), PRIMARY, false));
        assertEquals("SCHEDULE_SUBSTITUTED", primaryError.getCode());
        assertTrue(primaryError.getMessage().contains("Thay Thế"));

        // KTV thay thế thấy kỳ đang được giao.
        MaintenanceScheduleResponse substituteView = service.listSchedules(SUBSTITUTE, "LOCKER").get(0);
        assertEquals("SUBSTITUTE", substituteView.viewerRole());
        assertEquals("ACTIVE", substituteView.substitutionStatus());
        assertTrue(substituteView.due());

        service.completeSchedule(SCHEDULE_ID, passAll(), SUBSTITUTE, false);

        ArgumentCaptor<MaintenanceInspectionLog> logCaptor = ArgumentCaptor.forClass(MaintenanceInspectionLog.class);
        verify(inspectionLogRepository).save(logCaptor.capture());
        MaintenanceInspectionLog substituteLog = logCaptor.getValue();
        assertEquals(SUBSTITUTE, substituteLog.getTechnicianId());
        assertNotNull(substituteLog.getSubstitutionId());
        assertEquals(MaintenanceScheduleSubstitution.COMPLETED, substitutions.get(0).getStatus());
        assertTrue(schedule.getNextDueAt().isAfter(LocalDateTime.now()), "Kỳ sau đã dời hạn");

        // Kỳ sau thuộc lại KTV phụ trách thiết bị.
        MaintenanceScheduleResponse afterPrimary = service.listSchedules(PRIMARY, "LOCKER").get(0);
        assertNull(afterPrimary.substituteTechnicianId());

        // KTV thay thế chỉ còn thấy kết quả của chính mình, không còn kỳ hiện tại.
        substituteLog.setId(900L);
        substituteLog.setCreatedAt(LocalDateTime.now());
        when(inspectionLogRepository.findByTechnicianIdOrderByCreatedAtDesc(SUBSTITUTE)).thenReturn(List.of(substituteLog));
        MaintenanceScheduleResponse doneView = service.listSchedules(SUBSTITUTE, "LOCKER").get(0);
        assertEquals("SUBSTITUTE", doneView.viewerRole());
        assertEquals("COMPLETED", doneView.substitutionStatus());
        assertFalse(doneView.due());
        assertFalse(doneView.reassignedToOther());

        // Kỳ sau quá hạn tiếp: vẫn là việc của KTV thiết bị, KTV thay thế không thấy "đến hạn".
        schedule.setNextDueAt(LocalDateTime.now().minusDays(1));
        assertFalse(service.listSchedules(SUBSTITUTE, "LOCKER").get(0).due());
        assertTrue(service.listSchedules(PRIMARY, "LOCKER").get(0).due());
    }

    @Test
    void substituteSeesOnlyLatestPriorLogAndOwnLogs() {
        MaintenanceInspectionLog older = log(1L, PRIMARY, LocalDateTime.now().minusDays(20), null);
        MaintenanceInspectionLog latestBefore = log(2L, PRIMARY, LocalDateTime.now().minusDays(10), null);
        service.assignSubstituteTechnician(SCHEDULE_ID, SUBSTITUTE, null, ADMIN);
        MaintenanceScheduleSubstitution sub = substitutions.get(0);
        sub.setCreatedAt(LocalDateTime.now().minusDays(1));
        MaintenanceInspectionLog own = log(3L, SUBSTITUTE, LocalDateTime.now().minusHours(20), sub.getId());
        MaintenanceInspectionLog later = log(4L, PRIMARY, LocalDateTime.now().minusHours(1), null);
        sub.setStatus(MaintenanceScheduleSubstitution.COMPLETED);
        when(inspectionLogRepository.findByScheduleIdOrderByCreatedAtDesc(SCHEDULE_ID))
                .thenReturn(List.of(later, own, latestBefore, older));

        List<Long> substituteSees = service.listScheduleInspectionLogsForViewer(SCHEDULE_ID, SUBSTITUTE, false)
                .stream().map(MaintenanceInspectionLogResponse::id).toList();
        List<MaintenanceInspectionLogResponse> primarySees =
                service.listScheduleInspectionLogsForViewer(SCHEDULE_ID, PRIMARY, false);

        assertEquals(List.of(3L, 2L), substituteSees);
        assertEquals(4, primarySees.size(), "KTV phụ trách thiết bị xem cả lượt do người khác kiểm thay");
        assertTrue(primarySees.stream().anyMatch(l -> l.id() == 3L && Boolean.TRUE.equals(l.bySubstitute())));
    }

    @Test
    void choosingPrimaryAgainReturnsTheCycleAndCancelsSubstitution() {
        service.assignSubstituteTechnician(SCHEDULE_ID, SUBSTITUTE, null, ADMIN);

        MaintenanceScheduleResponse back = service.assignSubstituteTechnician(SCHEDULE_ID, PRIMARY, null, ADMIN);

        assertNull(back.substituteTechnicianId());
        assertEquals(MaintenanceScheduleSubstitution.CANCELLED, substitutions.get(0).getStatus());
    }

    @Test
    void editingScheduleCannotOverrideDeviceTechnician() {
        var request = new com.huynqb.laundrylocker.locker.dto.MaintenanceScheduleRequest(
                LOCKER_ID, null, "Kiểm tra tuần", 7, SUBSTITUTE, null, null, null, null);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.updateSchedule(SCHEDULE_ID, request));

        assertEquals("SCHEDULE_TECHNICIAN_FOLLOWS_DEVICE", error.getCode());
    }

    @Test
    void overdueScheduleWaitingForPendingReportStillAppearsInOverdueCard() {
        LockerReport openReport = new LockerReport();
        openReport.setId(95L);
        openReport.setLockerId(LOCKER_ID);
        openReport.setStatus("IN_PROGRESS");
        schedule.setPendingReportId(95L);
        when(reportRepository.findById(95L)).thenReturn(Optional.of(openReport));

        var paged = service.listSchedulesPaged("LOCKER", "DUE_OVERDUE", null, null, 0, 10);

        assertEquals(1, paged.dueOrOverdueCount());
        assertEquals(1, paged.overdueCount());
        assertEquals(1, paged.content().size());
        MaintenanceScheduleResponse dto = paged.content().get(0);
        assertTrue(dto.overdue());
        assertTrue(dto.overdueDays() >= 2);
        assertTrue(dto.inspectionInProgress());
        // Vẫn chặn đổi KTV khi đang chờ xử lý phiếu sự cố.
        BusinessException err = assertThrows(BusinessException.class,
                () -> service.assignSubstituteTechnician(SCHEDULE_ID, SUBSTITUTE, null, ADMIN));
        assertEquals("SCHEDULE_INSPECTION_IN_PROGRESS", err.getCode());
    }

    @Test
    void inspectionLogResolvesLiveUserNamesAndOmitsBlankNotes() {
        MaintenanceInspectionLog entry = log(10L, PRIMARY, LocalDateTime.now().minusHours(2), null);
        entry.setTechnicianName("Tên Cũ Bị Đảo Ngược");
        entry.setAdminReviewerId(ADMIN);
        entry.setAdminReviewerName("Admin Cũ");
        entry.setNote("   ");
        entry.setAdminNote("");
        when(inspectionLogRepository.findByScheduleIdOrderByCreatedAtDesc(SCHEDULE_ID))
                .thenReturn(List.of(entry));

        List<MaintenanceInspectionLogResponse> logs =
                service.listScheduleInspectionLogsForViewer(SCHEDULE_ID, ADMIN, true);

        assertEquals(1, logs.size());
        assertEquals("Phụ Trách", logs.get(0).technicianName());
        assertEquals("Admin", logs.get(0).adminReviewerName());
        assertNull(logs.get(0).note());
        assertNull(logs.get(0).adminNote());
    }

    @Test
    void searchMatchesScheduleCodeFormat() {
        var byCode = service.listSchedulesPaged("LOCKER", "ALL", null, "SCH-" + SCHEDULE_ID, 0, 10);
        assertEquals(1, byCode.content().size());
        assertEquals(SCHEDULE_ID, byCode.content().get(0).id());
    }

    private List<MaintenanceScheduleSubstitution> filter(Long scheduleId, Long substituteId, Collection<String> statuses) {
        return substitutions.stream()
                .filter(s -> scheduleId == null || scheduleId.equals(s.getScheduleId()))
                .filter(s -> substituteId == null || substituteId.equals(s.getSubstituteTechnicianId()))
                .filter(s -> statuses == null || statuses.contains(s.getStatus()))
                .sorted(Comparator.comparing(MaintenanceScheduleSubstitution::getCreatedAt).reversed())
                .toList();
    }

    private static MaintenanceInspectionLog log(Long id, Long technicianId, LocalDateTime at, Long substitutionId) {
        MaintenanceInspectionLog log = new MaintenanceInspectionLog();
        log.setId(id);
        log.setScheduleId(SCHEDULE_ID);
        log.setLockerId(LOCKER_ID);
        log.setTechnicianId(technicianId);
        log.setCreatedAt(at);
        log.setSubstitutionId(substitutionId);
        return log;
    }

    private static CompleteScheduleRequest passAll() {
        return new CompleteScheduleRequest(
                null, null, null, null, null, null, null, null, null,
                List.of(
                        new InspectionItemResult("Khoá điện", "PASS", null),
                        new InspectionItemResult("Cảm biến cửa", "PASS", null),
                        new InspectionItemResult("Màn hình", "PASS", null)));
    }

    private static UserSummary user(Long id, String name, String role) {
        return new UserSummary(id, null, null, name, "ACTIVE", Set.of(role));
    }
}
