package com.huynqb.laundrylocker.locker.service;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.common.dto.UserSummary;
import com.huynqb.laundrylocker.common.event.DomainEvent;
import com.huynqb.laundrylocker.common.event.DomainEventNames;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.locker.client.IotClient;
import com.huynqb.laundrylocker.locker.client.OrderClient;
import com.huynqb.laundrylocker.locker.client.UserClient;
import com.huynqb.laundrylocker.locker.dto.ActiveBoxOrderDto;
import com.huynqb.laundrylocker.locker.dto.BoxIncidentNotice;
import com.huynqb.laundrylocker.locker.dto.LockerReportRequest;
import com.huynqb.laundrylocker.locker.dto.ReportAttachmentRequest;
import com.huynqb.laundrylocker.locker.model.AttachmentStage;
import com.huynqb.laundrylocker.locker.model.CellType;
import com.huynqb.laundrylocker.locker.model.LockerBox;
import com.huynqb.laundrylocker.locker.model.LockerReport;
import com.huynqb.laundrylocker.locker.model.LockerUnit;
import com.huynqb.laundrylocker.locker.model.RepairLog;
import com.huynqb.laundrylocker.locker.model.ReportCategory;
import com.huynqb.laundrylocker.locker.model.TechnicianPresence;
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
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/// Luồng 4 (KTV tủ): định tuyến phiếu, gộp báo trùng, chặn tủ, khôi phục tài sản khi đóng phiếu.
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LockerServiceTicketRoutingTest {

    private static final long LOCKER_ID = 10L;
    private static final long BOX_ID = 5L;
    private static final long CUSTOMER = 7L;
    private static final long TECH = 42L;
    private static final long OTHER_TECH = 43L;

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
    private LockerUnit locker;
    private LockerBox box;
    private final AtomicLong reportIds = new AtomicLong(100);

    @BeforeEach
    void setUp() {
        service = new LockerService(
                lockerRepository, boxRepository, reportRepository, repairLogRepository, scheduleRepository,
                inspectionLogRepository, ratingRepository, droneUnitRepository, droneDeviceRepository, droneMaintenanceLogRepository,
                droneIotLogRepository,
                iotClient, userClient, orderClient, attachmentService, rabbitTemplate, TestLockerRules.defaults(),
                presenceRepository);
        locker = new LockerUnit();
        locker.setId(LOCKER_ID);
        locker.setName("Tủ A");
        locker.setCode("CAB-A");
        locker.setStatus("ACTIVE");
        box = new LockerBox();
        box.setId(BOX_ID);
        box.setLockerId(LOCKER_ID);
        box.setBoxNumber(3);
        box.setStatus("AVAILABLE");
        when(lockerRepository.findById(LOCKER_ID)).thenReturn(Optional.of(locker));
        when(boxRepository.findById(BOX_ID)).thenReturn(Optional.of(box));
        when(boxRepository.findByIdForUpdate(BOX_ID)).thenReturn(Optional.of(box));
        when(reportRepository.save(any(LockerReport.class))).thenAnswer(invocation -> {
            LockerReport report = invocation.getArgument(0);
            if (report.getId() == null) {
                report.setId(reportIds.incrementAndGet());
            }
            return report;
        });
        when(repairLogRepository.save(any(RepairLog.class))).thenAnswer(invocation -> {
            RepairLog log = invocation.getArgument(0);
            log.setId(9L);
            return log;
        });
        when(userClient.getUser(TECH)).thenReturn(ApiResponse.ok(user(TECH, "LOCKER_TECHNICIAN")));
        when(userClient.getUser(OTHER_TECH)).thenReturn(ApiResponse.ok(user(OTHER_TECH, "LOCKER_TECHNICIAN")));
        when(userClient.getUser(CUSTOMER)).thenReturn(ApiResponse.ok(user(CUSTOMER, "CUSTOMER")));
        when(presenceRepository.findByUserId(TECH)).thenReturn(Optional.of(presence(TECH, true)));
        when(presenceRepository.findByUserId(OTHER_TECH)).thenReturn(Optional.of(presence(OTHER_TECH, true)));
    }

    @Test
    void customerFaultIsRoutedToTheLockersTechnicianAndRemembersTheOrderHoldingTheBox() {
        locker.setAssignedTechnicianId(TECH);
        box.setStatus("OCCUPIED");

        service.markFault(BOX_ID, "Cửa kẹt", CUSTOMER, List.of(), "CUSTOMER");

        LockerReport report = savedReport();
        assertEquals("OPEN", report.getStatus());
        assertNull(report.getAssignedToUserId());
        assertEquals(TECH, report.getRoutedToUserId());
        assertEquals(ReportCategory.BOX, report.getCategory());
        // Khách báo ⇒ ô chờ KTV kiểm tra, chưa xác nhận hỏng.
        assertEquals("PENDING_CHECK", box.getStatus());
        assertEquals("OCCUPIED", box.getPreFaultStatus());
        List<DomainEvent> routed = published(DomainEventNames.LOCKER_REPORT_ROUTED);
        assertEquals(1, routed.size());
        assertEquals(TECH, routed.get(0).payload().get("userId"));
        assertEquals(report.getId(), routed.get(0).payload().get("referenceId"));
    }

    @Test
    void lockerWithoutTechnicianNotifiesEveryLockerTechnician() {
        when(userClient.listByRole("LOCKER_TECHNICIAN"))
                .thenReturn(ApiResponse.ok(List.of(user(TECH, "LOCKER_TECHNICIAN"), user(OTHER_TECH, "LOCKER_TECHNICIAN"))));

        service.markFault(BOX_ID, "Cửa kẹt", CUSTOMER, List.of(), "CUSTOMER");

        assertNull(savedReport().getRoutedToUserId());
        assertEquals(
                Set.of(TECH, OTHER_TECH),
                Set.copyOf(published(DomainEventNames.LOCKER_REPORT_ROUTED).stream()
                        .map(event -> event.payload().get("userId")).toList()));
    }

    // Trước đây KTV được nhận ra bằng tên chứa "ktv"/"technician" — giờ chỉ theo vai trò.
    @Test
    void technicianReportIsSelfClaimedByRoleNotByName() {
        service.markFault(BOX_ID, "Hỏng khoá", TECH, List.of(), "LOCKER_TECHNICIAN");

        LockerReport report = savedReport();
        assertEquals("IN_PROGRESS", report.getStatus());
        assertEquals(TECH, report.getAssignedToUserId());
        assertTrue(published(DomainEventNames.LOCKER_REPORT_ROUTED).isEmpty());

        when(userClient.getUser(CUSTOMER))
                .thenReturn(ApiResponse.ok(new UserSummary(CUSTOMER, null, null, "KTV giả danh", "ACTIVE", Set.of("CUSTOMER"))));
        box.setStatus("AVAILABLE");
        reset(reportRepository);
        when(reportRepository.save(any(LockerReport.class))).thenAnswer(invocation -> invocation.getArgument(0));
        // Gọi nội bộ (order-service) không có header ⇒ tra vai trò ở user-service.
        service.markFault(BOX_ID, "Hỏng", CUSTOMER, List.of(), null);
        assertEquals("OPEN", savedReport().getStatus());
    }

    @Test
    void repeatedFaultOnABoxWithAnOpenTicketIsMergedIntoThatTicket() {
        box.setStatus("FAULT");
        LockerReport open = report(55L, "OPEN", null);
        when(reportRepository.findFirstByBoxIdAndStatusInOrderByCreatedAtDesc(eq(BOX_ID), anyList()))
                .thenReturn(Optional.of(open));
        List<ReportAttachmentRequest> photos = List.of(photo());

        service.markFault(BOX_ID, "Vẫn kẹt", CUSTOMER, photos, "CUSTOMER");

        verify(reportRepository, never()).save(any(LockerReport.class));
        ArgumentCaptor<RepairLog> log = ArgumentCaptor.forClass(RepairLog.class);
        verify(repairLogRepository).save(log.capture());
        assertEquals(55L, log.getValue().getReportId());
        assertTrue(log.getValue().getNote().contains("Vẫn kẹt"));
        verify(attachmentService).attach(open, AttachmentStage.REPORT, photos, CUSTOMER, 9L, 5);
        assertTrue(published(DomainEventNames.LOCKER_REPORT_ROUTED).isEmpty());
        assertTrue(published(DomainEventNames.LOCKER_BOX_FAULT).isEmpty());
    }

    @Test
    void onlyTheAssigneeResolvesAndATicketCannotBeResolvedTwice() {
        when(reportRepository.findById(55L)).thenReturn(Optional.of(report(55L, "IN_PROGRESS", TECH)));

        BusinessException notAssigned = assertThrows(
                BusinessException.class, () -> service.resolveReportAndClearFault(55L, OTHER_TECH, null, false));
        assertEquals("REPORT_NOT_ASSIGNED", notAssigned.getCode());
        assertEquals(HttpStatus.FORBIDDEN, notAssigned.getStatus());

        when(reportRepository.findById(56L)).thenReturn(Optional.of(report(56L, "RESOLVED", TECH)));
        BusinessException resolved = assertThrows(
                BusinessException.class, () -> service.resolveReport(56L, 1L, null));
        assertEquals("REPORT_ALREADY_RESOLVED", resolved.getCode());
    }

    @Test
    void resolvingReturnsTheBoxToWhatItWasBeforeTheFault() {
        box.setStatus("FAULT");
        box.setPreFaultStatus("OCCUPIED");
        box.setFaultReason("Kẹt");
        when(reportRepository.findById(55L)).thenReturn(Optional.of(report(55L, "IN_PROGRESS", TECH)));

        service.resolveReportAndClearFault(55L, TECH, null, false);

        assertEquals("OCCUPIED", box.getStatus());
        assertNull(box.getPreFaultStatus());
        assertNull(box.getFaultReason());
        assertEquals(1, published(DomainEventNames.LOCKER_REPORT_RESOLVED).size());
    }

    // Admin đóng phiếu từ web trước đây không trả ô về hoạt động.
    @Test
    void adminResolveAlsoRestoresTheBoxUnlessAnotherTicketStillHoldsIt() {
        box.setStatus("FAULT");
        when(reportRepository.findById(55L)).thenReturn(Optional.of(report(55L, "OPEN", null)));
        when(reportRepository.existsByBoxIdAndStatusInAndIdNot(eq(BOX_ID), anyList(), eq(55L))).thenReturn(true);

        service.resolveReport(55L, 1L, null);
        assertEquals("FAULT", box.getStatus());

        when(reportRepository.findById(57L)).thenReturn(Optional.of(report(57L, "OPEN", null)));
        service.resolveReport(57L, 1L, null);
        assertEquals("AVAILABLE", box.getStatus());
    }

    @Test
    void clearFaultGoesThroughTheOpenTicket() {
        BusinessException notFault = assertThrows(BusinessException.class, () -> service.clearFault(BOX_ID, TECH, false));
        assertEquals("BOX_NOT_FAULT", notFault.getCode());
        assertEquals(HttpStatus.CONFLICT, notFault.getStatus());

        box.setStatus("FAULT");
        LockerReport open = report(55L, "IN_PROGRESS", OTHER_TECH);
        when(reportRepository.findFirstByBoxIdAndStatusInOrderByCreatedAtDesc(eq(BOX_ID), anyList()))
                .thenReturn(Optional.of(open));
        when(reportRepository.findById(55L)).thenReturn(Optional.of(open));
        BusinessException ticketOpen = assertThrows(BusinessException.class, () -> service.clearFault(BOX_ID, TECH, false));
        assertEquals("REPORT_OPEN", ticketOpen.getCode());
        assertEquals("FAULT", box.getStatus());

        service.clearFault(BOX_ID, OTHER_TECH, false);
        assertEquals("RESOLVED", open.getStatus());
        assertEquals("AVAILABLE", box.getStatus());
    }

    @Test
    void clearFaultStillAppliesTheResolutionPhotoRule() {
        service = new LockerService(
                lockerRepository, boxRepository, reportRepository, repairLogRepository, scheduleRepository,
                inspectionLogRepository, ratingRepository, droneUnitRepository, droneDeviceRepository, droneMaintenanceLogRepository,
                droneIotLogRepository,
                iotClient, userClient, orderClient, attachmentService, rabbitTemplate,
                TestLockerRules.of(Map.of("app.maintenance.require-resolution-photo", true)),
                presenceRepository);
        box.setStatus("FAULT");
        LockerReport open = report(55L, "IN_PROGRESS", TECH);
        when(reportRepository.findFirstByBoxIdAndStatusInOrderByCreatedAtDesc(eq(BOX_ID), anyList()))
                .thenReturn(Optional.of(open));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.clearFault(BOX_ID, TECH, false));
        assertEquals("RESOLUTION_PHOTO_REQUIRED", ex.getCode());
        assertEquals("FAULT", box.getStatus());
    }

    // Hỏng → vệ sinh → khôi phục từng là đường lách phiếu sự cố.
    @Test
    void faultyBoxCannotBeParkedInCleaningOrOutOfService() {
        box.setStatus("FAULT");

        assertEquals("BOX_IN_FAULT", assertThrows(BusinessException.class, () -> service.setCleaning(BOX_ID)).getCode());
        assertEquals("BOX_IN_FAULT",
                assertThrows(BusinessException.class, () -> service.setOutOfService(BOX_ID, "x")).getCode());
        assertEquals("FAULT", box.getStatus());
    }

    @Test
    void faultWithoutTicketClearsStraightBackToPreviousState() {
        box.setStatus("FAULT");
        box.setPreFaultStatus("RESERVED");

        service.clearFault(BOX_ID, TECH, false);

        assertEquals("RESERVED", box.getStatus());
    }

    // Đơn đã trả ô trong lúc ô hỏng ⇒ sửa xong ô về AVAILABLE, không về OCCUPIED mồ côi.
    @Test
    void releasingAFaultyBoxForgetsTheOrderState() {
        box.setStatus("FAULT");
        box.setPreFaultStatus("OCCUPIED");

        service.releaseBox(BOX_ID);

        assertEquals("FAULT", box.getStatus());
        assertNull(box.getPreFaultStatus());
    }

    /// Màn "Báo sự cố" của tủ có chọn ô: trước đây chỉ tạo phiếu, ô drone/ô trống vẫn AVAILABLE ⇒ vẫn hiện
    /// "Sẵn sàng nhận Drone" và vẫn được cấp cho đơn mới. Khách báo ⇒ ô tạm ngưng (chờ KTV kiểm tra).
    @Test
    void reportingAnEmptyBoxFromTheLockerScreenTakesItOutOfService() {
        service.report(LOCKER_ID,
                new LockerReportRequest(null, "Ô #3 lỗi", "Không thể kết nối", List.of(), false, BOX_ID, null, null),
                CUSTOMER, "CUSTOMER");

        assertEquals("PENDING_CHECK", box.getStatus());
        assertNull(box.getPreFaultStatus());
        assertEquals("Không thể kết nối", box.getFaultReason());
        verify(orderClient, never()).boxIncidentOpened(any(), any());
    }

    /// Ô đang có hàng: nhớ trạng thái để đóng phiếu là trả lại đúng, báo order-service dừng phí của đơn — chưa
    /// xác nhận hỏng nên không khoá mở ô.
    @Test
    void reportingABoxWithItemsKeepsItsStateAndPausesTheOrder() {
        box.setStatus("OCCUPIED");

        service.report(LOCKER_ID,
                new LockerReportRequest(null, "Ô #3 lỗi", "Kẹt cửa", List.of(), false, BOX_ID, 96L, "ORD-96"),
                CUSTOMER, "CUSTOMER");

        assertEquals("PENDING_CHECK", box.getStatus());
        assertEquals("OCCUPIED", box.getPreFaultStatus());
        ArgumentCaptor<BoxIncidentNotice> notice = ArgumentCaptor.forClass(BoxIncidentNotice.class);
        verify(orderClient).boxIncidentOpened(eq(96L), notice.capture());
        assertEquals(Boolean.FALSE, notice.getValue().confirmed());
        assertEquals(CUSTOMER, notice.getValue().reporterUserId());
    }

    /// F3-G25: ô KTV/admin đã ngưng dùng hoặc đang vệ sinh không chứa đồ của khách ⇒ khách không báo được (trước
    /// đây ô chuyển "Chờ kiểm tra" rồi khi KTV không xác nhận lại quay về ngưng dùng).
    @Test
    void customerCannotReportABoxThatIsAlreadyOutOfService() {
        for (String status : List.of("OUT_OF_SERVICE", "CLEANING")) {
            box.setStatus(status);

            BusinessException blocked = assertThrows(BusinessException.class, () -> service.report(LOCKER_ID,
                    new LockerReportRequest(null, "Ô #3 lỗi", "Ô bẩn / có mùi lạ", List.of(), false, BOX_ID, null, null),
                    CUSTOMER, "CUSTOMER"));

            assertEquals("BOX_UNDER_MAINTENANCE", blocked.getCode());
            assertEquals(HttpStatus.CONFLICT, blocked.getStatus());
            assertEquals(status, box.getStatus());
            assertNull(box.getPreFaultStatus());
        }
        // Ô trống nhưng đã tắt cờ hoạt động cũng hiện "ngưng dùng" ⇒ chặn như nhau.
        box.setStatus("AVAILABLE");
        box.setActive(false);
        assertThrows(BusinessException.class, () -> service.report(LOCKER_ID,
                new LockerReportRequest(null, "Ô #3 lỗi", "Cửa ô không mở", List.of(), false, BOX_ID, null, null),
                CUSTOMER, "CUSTOMER"));
        verify(reportRepository, never()).save(any(LockerReport.class));
    }

    /// KTV vẫn mở phiếu được cho ô đang ngưng dùng (để sửa ô).
    @Test
    void technicianCanStillReportABoxThatIsOutOfService() {
        box.setStatus("OUT_OF_SERVICE");

        service.report(LOCKER_ID,
                new LockerReportRequest(null, "Ô #3 lỗi", "Hỏng khoá", List.of(), false, BOX_ID, null, null),
                TECH, "LOCKER_TECHNICIAN");

        assertEquals("FAULT", box.getStatus());
        assertEquals("OUT_OF_SERVICE", box.getPreFaultStatus());
    }

    /// KTV báo ô (hoặc kiểm tra định kỳ) ⇒ xác nhận hỏng ngay.
    @Test
    void technicianReportFaultsTheBoxStraightAway() {
        box.setStatus("OCCUPIED");

        service.report(LOCKER_ID,
                new LockerReportRequest(null, "Ô #3 lỗi", "Kẹt cửa", List.of(), false, BOX_ID, 96L, "ORD-96"),
                TECH, "LOCKER_TECHNICIAN");

        assertEquals("FAULT", box.getStatus());
        ArgumentCaptor<BoxIncidentNotice> notice = ArgumentCaptor.forClass(BoxIncidentNotice.class);
        verify(orderClient).boxIncidentOpened(eq(96L), notice.capture());
        assertEquals(Boolean.TRUE, notice.getValue().confirmed());
    }

    /// KTV tới kiểm tra thấy không đúng như mô tả: phiếu REJECTED + phản hồi, ô về trạng thái cũ, đơn lấy đồ được.
    @Test
    void rejectingATicketReturnsTheBoxAndResumesTheOrder() {
        box.setStatus("PENDING_CHECK");
        box.setPreFaultStatus("OCCUPIED");
        LockerReport open = report(55L, "IN_PROGRESS", TECH);
        open.setOrderId(96L);
        when(reportRepository.findById(55L)).thenReturn(Optional.of(open));
        when(reportRepository.findByOrderIdOrderByCreatedAtDesc(96L)).thenReturn(List.of(open));

        var response = service.rejectReport(55L, "  Cửa ô đóng mở bình thường  ", List.of(), TECH, "LOCKER_TECHNICIAN");

        assertEquals("REJECTED", response.status());
        assertEquals("OCCUPIED", box.getStatus());
        assertNull(box.getPreFaultStatus());
        verify(orderClient).boxIncidentResolved(eq(96L), any());
        ArgumentCaptor<RepairLog> log = ArgumentCaptor.forClass(RepairLog.class);
        verify(repairLogRepository).save(log.capture());
        assertEquals("[KHÔNG XÁC NHẬN SỰ CỐ] Cửa ô đóng mở bình thường", log.getValue().getNote());
        List<DomainEvent> told = published(DomainEventNames.LOCKER_REPORT_RESOLVED);
        assertEquals(1, told.size());
        assertTrue(String.valueOf(told.get(0).payload().get("message")).contains("Cửa ô đóng mở bình thường"));
    }

    @Test
    void onlyTheAssigneeRejectsAndFeedbackIsRequired() {
        LockerReport open = report(55L, "IN_PROGRESS", TECH);
        when(reportRepository.findById(55L)).thenReturn(Optional.of(open));

        BusinessException notAssigned = assertThrows(BusinessException.class,
                () -> service.rejectReport(55L, "Không lỗi", List.of(), OTHER_TECH, "LOCKER_TECHNICIAN"));
        assertEquals("REPORT_NOT_ASSIGNED", notAssigned.getCode());
        BusinessException noFeedback = assertThrows(BusinessException.class,
                () -> service.rejectReport(55L, "  ", List.of(), TECH, "LOCKER_TECHNICIAN"));
        assertEquals("REJECT_FEEDBACK_REQUIRED", noFeedback.getCode());
        assertEquals("IN_PROGRESS", open.getStatus());
    }

    /// Ô chờ kiểm tra quá hạn giữ (mặc định 24 giờ) ⇒ trả ô về hoạt động, phiếu vẫn mở.
    @Test
    void stalePendingCheckIsReleasedButTheTicketStaysOpen() {
        box.setStatus("PENDING_CHECK");
        box.setPreFaultStatus(null);
        LockerReport open = report(55L, "OPEN", null);
        open.setCreatedAt(java.time.LocalDateTime.now().minusHours(25));
        when(boxRepository.findByStatusAndActiveTrueOrderByLockerIdAscBoxNumberAsc("PENDING_CHECK")).thenReturn(List.of(box));
        when(reportRepository.findFirstByBoxIdAndStatusInOrderByCreatedAtDesc(eq(BOX_ID), anyList()))
                .thenReturn(Optional.of(open));
        when(orderClient.getActiveOrderByBox(BOX_ID)).thenReturn(ApiResponse.ok(null));

        assertEquals(1, service.releaseStalePendingChecks());
        assertEquals("AVAILABLE", box.getStatus());
        assertEquals("OPEN", open.getStatus());
    }

    @Test
    void freshPendingCheckIsKept() {
        box.setStatus("PENDING_CHECK");
        LockerReport open = report(55L, "OPEN", null);
        open.setCreatedAt(java.time.LocalDateTime.now().minusHours(2));
        when(boxRepository.findByStatusAndActiveTrueOrderByLockerIdAscBoxNumberAsc("PENDING_CHECK")).thenReturn(List.of(box));
        when(reportRepository.findFirstByBoxIdAndStatusInOrderByCreatedAtDesc(eq(BOX_ID), anyList()))
                .thenReturn(Optional.of(open));

        assertEquals(0, service.releaseStalePendingChecks());
        assertEquals("PENDING_CHECK", box.getStatus());
    }

    /// Khách đã báo ô qua đơn (phiếu mở) rồi báo tiếp ở màn tủ: gộp vào phiếu cũ, không mở phiếu thứ hai.
    @Test
    void reportingFromTheLockerScreenMergesIntoTheBoxsOpenTicket() {
        box.setStatus("FAULT");
        LockerReport open = report(55L, "IN_PROGRESS", TECH);
        when(reportRepository.findFirstByBoxIdAndStatusInOrderByCreatedAtDesc(eq(BOX_ID), anyList()))
                .thenReturn(Optional.of(open));

        var response = service.report(LOCKER_ID,
                new LockerReportRequest(null, "Ô #3 kẹt", "Cửa ô 3 kẹt", List.of(), false, BOX_ID, 96L, "ORD-96"),
                CUSTOMER, "CUSTOMER");

        assertEquals(55L, response.id());
        // Không mở phiếu mới; chỉ gắn đơn vào phiếu cũ (phiếu cũ chưa có đơn).
        verify(reportRepository, times(1)).save(any(LockerReport.class));
        assertEquals(96L, open.getOrderId());
        ArgumentCaptor<RepairLog> log = ArgumentCaptor.forClass(RepairLog.class);
        verify(repairLogRepository).save(log.capture());
        assertEquals(55L, log.getValue().getReportId());
        assertTrue(log.getValue().getNote().contains("Cửa ô 3 kẹt"));
        assertTrue(published(DomainEventNames.LOCKER_REPORT_ROUTED).isEmpty());
    }

    /// KTV đã chuyển hàng sang ô khác, phiếu vẫn mở để sửa ô cũ: lần quét không được dừng phí / khoá mở ô
    /// của đơn nữa (đơn đã rời ô).
    @Test
    void incidentSyncSkipsAnOrderThatWasRelocatedOutOfTheBox() {
        box.setStatus("FAULT");
        LockerReport open = report(55L, "IN_PROGRESS", TECH);
        open.setOrderId(96L);
        when(reportRepository.findByStatusInOrderByCreatedAtDesc(anyList())).thenReturn(List.of(open));
        when(orderClient.getActiveOrderByBox(BOX_ID)).thenReturn(ApiResponse.ok(null));

        assertEquals(0, service.syncOpenBoxIncidentsToOrders());
        verify(orderClient, never()).boxIncidentOpened(any(), any());
    }

    /// KTV sửa tại chỗ (ô về hoạt động) nhưng phiếu còn chờ nghiệm thu: không khoá đơn lại.
    @Test
    void incidentSyncSkipsABoxBackInService() {
        box.setStatus("OCCUPIED");
        LockerReport open = report(55L, "IN_PROGRESS", TECH);
        open.setOrderId(96L);
        when(reportRepository.findByStatusInOrderByCreatedAtDesc(anyList())).thenReturn(List.of(open));
        when(orderClient.getActiveOrderByBox(BOX_ID)).thenReturn(ApiResponse.ok(
                new ActiveBoxOrderDto(96L, "ORD-96", CUSTOMER, null, null, "RENTAL", "STORING", null, BOX_ID)));

        assertEquals(0, service.syncOpenBoxIncidentsToOrders());
        verify(orderClient, never()).boxIncidentOpened(any(), any());
    }

    /// Đơn còn trong ô hỏng: báo lại với mốc là lúc tạo phiếu (đơn bị bỏ sót được trả phần phí tính lố).
    @Test
    void incidentSyncPausesTheOrderStillInTheBox() {
        box.setStatus("FAULT");
        LockerReport open = report(55L, "OPEN", null);
        open.setOrderId(96L);
        java.time.LocalDateTime reportedAt = java.time.LocalDateTime.of(2026, 10, 16, 15, 46);
        open.setCreatedAt(reportedAt);
        when(reportRepository.findByStatusInOrderByCreatedAtDesc(anyList())).thenReturn(List.of(open));
        when(orderClient.getActiveOrderByBox(BOX_ID)).thenReturn(ApiResponse.ok(
                new ActiveBoxOrderDto(96L, "ORD-96", CUSTOMER, null, null, "RENTAL", "STORING", null, BOX_ID)));

        assertEquals(1, service.syncOpenBoxIncidentsToOrders());
        verify(orderClient).boxIncidentOpened(96L, new BoxIncidentNotice(reportedAt, true, CUSTOMER));
    }

    @Test
    void onlyTechniciansOrAdminsCanTakeAWholeLockerOutOfService() {
        LockerReportRequest blocking = new LockerReportRequest(null, "Mất điện", "Cả tủ tắt", List.of(), true);

        BusinessException ex = assertThrows(
                BusinessException.class, () -> service.report(LOCKER_ID, blocking, CUSTOMER, "CUSTOMER"));
        assertEquals("BLOCKING_REPORT_FORBIDDEN", ex.getCode());
        assertEquals("ACTIVE", locker.getStatus());

        service.report(LOCKER_ID, blocking, TECH, "LOCKER_TECHNICIAN");
        assertEquals("MAINTENANCE", locker.getStatus());
        assertEquals("TICKET", locker.getMaintenanceSource());
        LockerReport report = savedReport();
        assertTrue(report.getBlocksLocker());
        assertEquals(TECH, report.getAssignedToUserId());
    }

    @Test
    void closingTheLastBlockingTicketReopensTheLockerButNotAnAdminMaintenance() {
        locker.setStatus("MAINTENANCE");
        locker.setMaintenanceSource("TICKET");
        LockerReport blocking = report(60L, "IN_PROGRESS", TECH);
        blocking.setBoxId(null);
        blocking.setCategory(ReportCategory.LOCKER);
        blocking.setBlocksLocker(true);
        when(reportRepository.findById(60L)).thenReturn(Optional.of(blocking));

        service.resolveReportAndClearFault(60L, TECH, null, false);
        assertEquals("ACTIVE", locker.getStatus());
        assertNull(locker.getMaintenanceSource());

        locker.setStatus("MAINTENANCE");
        locker.setMaintenanceSource("ADMIN");
        LockerReport second = report(61L, "IN_PROGRESS", TECH);
        second.setBoxId(null);
        second.setBlocksLocker(true);
        when(reportRepository.findById(61L)).thenReturn(Optional.of(second));
        service.resolveReportAndClearFault(61L, TECH, null, false);
        assertEquals("MAINTENANCE", locker.getStatus());
    }

    @Test
    void lockerUnderMaintenanceTakesNoBookings() {
        locker.setStatus("MAINTENANCE");

        BusinessException reserve = assertThrows(BusinessException.class, () -> service.reserveBox(BOX_ID, "CUSTOMER"));
        assertEquals("LOCKER_NOT_ACTIVE", reserve.getCode());
        BusinessException find = assertThrows(
                BusinessException.class, () -> service.findAvailableBox(LOCKER_ID, null, "STANDARD"));
        assertEquals("LOCKER_NOT_ACTIVE", find.getCode());
        assertTrue(service.listAvailableBoxes(LOCKER_ID).isEmpty());
        verify(boxRepository, never()).findByLockerIdAndStatusAndActiveTrue(anyLong(), anyString());
        assertEquals("AVAILABLE", box.getStatus());
    }

    @Test
    void adminAssignmentChecksRoleAndNotifiesTheTechnician() {
        when(reportRepository.findById(55L)).thenReturn(Optional.of(report(55L, "RESOLVED", null)));
        assertEquals(
                "REPORT_ALREADY_RESOLVED",
                assertThrows(BusinessException.class, () -> service.assignReport(55L, TECH)).getCode());

        when(reportRepository.findById(56L)).thenReturn(Optional.of(report(56L, "OPEN", null)));
        assertEquals(
                "TECHNICIAN_ROLE_REQUIRED",
                assertThrows(BusinessException.class, () -> service.assignReport(56L, CUSTOMER)).getCode());

        service.assignReport(56L, TECH);
        List<DomainEvent> assigned = published(DomainEventNames.LOCKER_REPORT_ASSIGNED);
        assertEquals(1, assigned.size());
        assertEquals(TECH, assigned.get(0).payload().get("userId"));
    }

    @Test
    void assigningALockerTechnicianReroutesWaitingTickets() {
        LockerReport waiting = report(55L, "OPEN", null);
        LockerReport drone = report(56L, "OPEN", null);
        drone.setCategory(ReportCategory.DRONE);
        when(reportRepository.findByLockerIdAndStatusAndAssignedToUserIdIsNull(LOCKER_ID, "OPEN"))
                .thenReturn(List.of(waiting, drone));
        when(lockerRepository.save(any(LockerUnit.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var response = service.assignLockerTechnician(LOCKER_ID, TECH);

        assertEquals(TECH, locker.getAssignedTechnicianId());
        assertEquals(TECH, waiting.getRoutedToUserId());
        assertNull(drone.getRoutedToUserId());
        assertEquals(TECH, response.assignedTechnicianId());
        assertEquals(1, published(DomainEventNames.LOCKER_REPORT_ASSIGNED).size());

        assertEquals(
                "TECHNICIAN_ROLE_REQUIRED",
                assertThrows(BusinessException.class, () -> service.assignLockerTechnician(LOCKER_ID, CUSTOMER))
                        .getCode());
    }

    // Bỏ người phụ trách: phiếu đang chờ được báo lại cho mọi KTV tủ.
    @Test
    void unassigningTheLockerTechnicianRenotifiesEveryLockerTechnician() {
        locker.setAssignedTechnicianId(TECH);
        LockerReport waiting = report(55L, "OPEN", null);
        waiting.setRoutedToUserId(TECH);
        when(reportRepository.findByLockerIdAndStatusAndAssignedToUserIdIsNull(LOCKER_ID, "OPEN"))
                .thenReturn(List.of(waiting));
        when(lockerRepository.save(any(LockerUnit.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(userClient.listByRole("LOCKER_TECHNICIAN"))
                .thenReturn(ApiResponse.ok(List.of(user(TECH, "LOCKER_TECHNICIAN"), user(OTHER_TECH, "LOCKER_TECHNICIAN"))));

        service.assignLockerTechnician(LOCKER_ID, null);

        assertNull(locker.getAssignedTechnicianId());
        assertNull(waiting.getRoutedToUserId());
        assertEquals(
                Set.of(TECH, OTHER_TECH),
                Set.copyOf(published(DomainEventNames.LOCKER_REPORT_ROUTED).stream()
                        .map(event -> event.payload().get("userId")).toList()));
        assertTrue(published(DomainEventNames.LOCKER_REPORT_ASSIGNED).isEmpty());
    }

    @Test
    void landingPadTicketOpensOnceAndClosingItRestoresThePad() {
        locker.setLandingPad(true);

        service.updateLandingPadStatus(LOCKER_ID, "FAULT", "Nứt mặt đáp", TECH, "LOCKER_TECHNICIAN");
        LockerReport pad = savedReport();
        assertEquals(ReportCategory.LANDING_PAD, pad.getCategory());
        assertEquals(TECH, pad.getAssignedToUserId());
        assertEquals("FAULT", locker.getLandingPadStatus());

        when(reportRepository.findFirstByLockerIdAndCategoryAndStatusInOrderByCreatedAtDesc(
                eq(LOCKER_ID), eq(ReportCategory.LANDING_PAD), anyList())).thenReturn(Optional.of(pad));
        clearInvocations(reportRepository);
        service.updateLandingPadStatus(LOCKER_ID, "MAINTENANCE", null, TECH, "LOCKER_TECHNICIAN");
        verify(reportRepository, never()).save(any(LockerReport.class));

        service.updateLandingPadStatus(LOCKER_ID, "OK", null, TECH, "LOCKER_TECHNICIAN");
        assertEquals("RESOLVED", pad.getStatus());
        assertEquals("OK", locker.getLandingPadStatus());
    }

    @Test
    void reserveBoxLocksRowAndRejectsInactiveCell() {
        box.setActive(false);

        BusinessException err = assertThrows(BusinessException.class, () -> service.reserveBox(BOX_ID, "DRONE"));

        assertEquals("BOX_NOT_AVAILABLE", err.getCode());
        verify(boxRepository).findByIdForUpdate(BOX_ID);
    }

    @Test
    void inactiveAvailableCellShowsOutOfServiceAndCanBeReturnedToService() {
        box.setActive(false);
        when(boxRepository.save(any(LockerBox.class))).thenAnswer(invocation -> invocation.getArgument(0));

        assertEquals("OUT_OF_SERVICE", LockerService.displayStatus(box));
        var cell = service.returnToService(BOX_ID);

        assertEquals("AVAILABLE", cell.status());
        assertEquals(Boolean.TRUE, box.getActive());
        assertEquals("AVAILABLE", LockerService.displayStatus(box));
    }

    @Test
    void sweepExpiredReservationsSkipsDroneCells() {
        when(boxRepository.findByStatusAndReservedUntilBeforeAndCellTypeNot(
                eq("RESERVED"), any(), eq(CellType.DRONE)))
                .thenReturn(List.of());

        int released = service.sweepExpiredReservations();

        assertEquals(0, released);
        verify(boxRepository).findByStatusAndReservedUntilBeforeAndCellTypeNot(
                eq("RESERVED"), any(), eq(CellType.DRONE));
        verify(boxRepository, never()).findByStatusAndReservedUntilBefore(anyString(), any());
    }

    @Test
    void customerCanOnlyReadTheirOwnReportAndLogs() {
        LockerReport own = report(55L, "OPEN", null);
        own.setUserId(CUSTOMER);
        when(reportRepository.findById(55L)).thenReturn(Optional.of(own));

        assertEquals(55L, service.getReportForUser(55L, CUSTOMER).id());
        assertNotNull(service.repairLogsForUser(55L, CUSTOMER));

        BusinessException viewOther = assertThrows(
                BusinessException.class, () -> service.getReportForUser(55L, 999L));
        assertEquals("REPORT_NOT_OWNED", viewOther.getCode());
        assertEquals(HttpStatus.FORBIDDEN, viewOther.getStatus());

        BusinessException logsOther = assertThrows(
                BusinessException.class, () -> service.repairLogsForUser(55L, 999L));
        assertEquals("REPORT_NOT_OWNED", logsOther.getCode());
        assertEquals(HttpStatus.FORBIDDEN, logsOther.getStatus());
    }

    @Test
    void offDutyTechnicianKeepsLockerRoutingAndBlocksOthersUntilTheyClockIn() {
        locker.setAssignedTechnicianId(TECH);
        when(presenceRepository.findByUserId(TECH)).thenReturn(Optional.of(presence(TECH, false)));

        service.markFault(BOX_ID, "Cửa kẹt", CUSTOMER, List.of(), "CUSTOMER");

        LockerReport created = savedReport();
        assertEquals(TECH, created.getRoutedToUserId());
        // Ngoài ca vẫn gửi push cho KTV phụ trách tủ để mở app vào ca & nhận việc, và phiếu vẫn khóa riêng cho họ.
        List<DomainEvent> routed = published(DomainEventNames.LOCKER_REPORT_ROUTED);
        assertEquals(1, routed.size());
        assertEquals(TECH, routed.get(0).payload().get("userId"));

        // KTV khác không thấy phiếu trong danh sách và bị chặn nhận.
        when(reportRepository.findAllByOrderByCreatedAtDesc()).thenReturn(List.of(created));
        assertTrue(service.visibleKioskReportsForTechnician(OTHER_TECH).isEmpty());
        when(reportRepository.findById(created.getId())).thenReturn(Optional.of(created));
        BusinessException otherEx = assertThrows(
                BusinessException.class, () -> service.claimReport(created.getId(), OTHER_TECH));
        assertEquals("REPORT_ROUTED_TO_OTHER", otherEx.getCode());

        // Chính KTV phụ trách thấy phiếu ở danh sách chung, nhưng chưa vào ca thì chưa nhận được.
        assertEquals(1, service.visibleKioskReportsForTechnician(TECH).size());
        assertTrue(service.routedReports(TECH).isEmpty());
        BusinessException claimEx = assertThrows(
                BusinessException.class, () -> service.claimReport(created.getId(), TECH));
        assertEquals("TECHNICIAN_OFF_DUTY", claimEx.getCode());
        assertEquals("OPEN", created.getStatus());
        assertNull(created.getAssignedToUserId());

        // Khi KTV vào ca lại thì nhận việc bình thường.
        when(presenceRepository.findByUserId(TECH)).thenReturn(Optional.of(presence(TECH, true)));
        assertEquals("IN_PROGRESS", service.claimReport(created.getId(), TECH).status());
    }

    @Test
    void assigningOffDutyTechnicianRoutesWaitingTicketsToThem() {
        when(presenceRepository.findByUserId(TECH)).thenReturn(Optional.of(presence(TECH, false)));
        LockerReport waiting = report(55L, "OPEN", null);
        when(reportRepository.findByLockerIdAndStatusAndAssignedToUserIdIsNull(LOCKER_ID, "OPEN"))
                .thenReturn(List.of(waiting));
        when(lockerRepository.save(any(LockerUnit.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.assignLockerTechnician(LOCKER_ID, TECH);

        assertEquals(TECH, waiting.getRoutedToUserId());
        List<DomainEvent> assigned = published(DomainEventNames.LOCKER_REPORT_ASSIGNED);
        assertEquals(1, assigned.size());
        assertEquals(TECH, assigned.get(0).payload().get("userId"));
    }

    @Test
    void openAndClosedReportsCannotSkipLifecycleStages() {
        LockerReport open = report(55L, "OPEN", null);
        when(reportRepository.findById(55L)).thenReturn(Optional.of(open));

        assertEquals("REPORT_NOT_IN_PROGRESS", assertThrows(
                BusinessException.class, () -> service.addRepairLog(55L, "Đang kiểm tra", TECH)).getCode());
        assertEquals("REPORT_NOT_CLAIMED", assertThrows(
                BusinessException.class, () -> service.unassignReport(55L)).getCode());
        assertEquals("REPORT_NOT_IN_PROGRESS", assertThrows(
                BusinessException.class, () -> service.extendSlaAsTechnician(55L, 2, "Chờ linh kiện", TECH)).getCode());
        assertEquals("REPORT_NOT_IN_PROGRESS", assertThrows(
                BusinessException.class, () -> service.resolveReportAndClearFault(55L, TECH, null, false)).getCode());
        assertEquals("REPORT_NOT_IN_PROGRESS", assertThrows(
                BusinessException.class,
                () -> service.rejectReport(55L, "Không lỗi", List.of(), TECH, "LOCKER_TECHNICIAN")).getCode());
        assertEquals("REPORT_NOT_IN_PROGRESS", assertThrows(
                BusinessException.class,
                () -> service.resolveBoxIncident(
                        55L,
                        new com.huynqb.laundrylocker.locker.dto.BoxIncidentResolutionRequest(
                                BOX_ID, "QUICK_FIX", null, "Ok", null, null, null),
                        1L, "ADMIN")).getCode());
        assertEquals("REPORT_NOT_IN_PROGRESS", assertThrows(
                BusinessException.class,
                () -> service.forceOpen(
                        BOX_ID, TECH,
                        new com.huynqb.laundrylocker.locker.dto.ForceOpenRequest("Kẹt đồ", null, null, 55L),
                        false)).getCode());

        LockerReport closed = report(56L, "REJECTED", TECH);
        when(reportRepository.findById(56L)).thenReturn(Optional.of(closed));
        assertEquals("REPORT_ALREADY_RESOLVED", assertThrows(
                BusinessException.class, () -> service.addRepairLog(56L, "Sửa xong", TECH)).getCode());
    }

    @Test
    void kioskVisibleReportsIsolatesAssignedAndRoutedTicketsLikeDrone() {
        LockerReport mine = report(101L, "IN_PROGRESS", TECH);
        LockerReport othersInProgress = report(102L, "IN_PROGRESS", OTHER_TECH);
        LockerReport routedToMe = report(103L, "OPEN", null);
        routedToMe.setRoutedToUserId(TECH);
        LockerReport routedToOther = report(104L, "OPEN", null);
        routedToOther.setRoutedToUserId(OTHER_TECH);
        LockerReport sharedUnassigned = report(105L, "OPEN", null);
        LockerReport droneReport = report(106L, "OPEN", null);
        droneReport.setCategory(ReportCategory.DRONE);
        droneReport.setDroneUnitId(88L);
        when(reportRepository.findAllByOrderByCreatedAtDesc())
                .thenReturn(List.of(mine, othersInProgress, routedToMe, routedToOther, sharedUnassigned, droneReport));

        List<Long> visibleToTech = service.visibleKioskReportsForTechnician(TECH).stream()
                .map(r -> r.id())
                .toList();

        assertEquals(List.of(101L, 103L, 105L), visibleToTech);
    }

    @Test
    void claimReportRejectsTicketRoutedToAnotherTechnician() {
        LockerReport routedToTech = report(103L, "OPEN", null);
        routedToTech.setRoutedToUserId(TECH);
        when(reportRepository.findById(103L)).thenReturn(Optional.of(routedToTech));

        BusinessException ex = assertThrows(
                BusinessException.class, () -> service.claimReport(103L, OTHER_TECH));

        assertEquals("REPORT_ROUTED_TO_OTHER", ex.getCode());
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
        assertNull(routedToTech.getAssignedToUserId());
    }

    @Test
    void onlyAssignedTechnicianOrAdminCanTakeAssignedLockerOutOfService() {
        locker.setAssignedTechnicianId(TECH);
        LockerReportRequest blocking = new LockerReportRequest(
                null, "Bảo trì tủ", "Kiểm tra nguồn", List.of(), true);

        BusinessException ex = assertThrows(
                BusinessException.class,
                () -> service.report(LOCKER_ID, blocking, OTHER_TECH, "LOCKER_TECHNICIAN"));

        assertEquals("WHOLE_LOCKER_TECHNICIAN_MISMATCH", ex.getCode());
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatus());
        assertEquals("ACTIVE", locker.getStatus());

        assertEquals("IN_PROGRESS",
                service.report(LOCKER_ID, blocking, TECH, "LOCKER_TECHNICIAN").status());
        assertEquals("MAINTENANCE", locker.getStatus());
    }

    private static TechnicianPresence presence(Long userId, boolean onDuty) {
        TechnicianPresence presence = new TechnicianPresence();
        presence.setUserId(userId);
        presence.setTechnicianType("LOCKER_TECHNICIAN");
        presence.setOnDuty(onDuty);
        return presence;
    }

    private LockerReport savedReport() {
        ArgumentCaptor<LockerReport> saved = ArgumentCaptor.forClass(LockerReport.class);
        verify(reportRepository, atLeastOnce()).save(saved.capture());
        return saved.getValue();
    }

    private List<DomainEvent> published(String type) {
        ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
        verify(rabbitTemplate, atLeast(0)).convertAndSend(eq(DomainEventNames.EXCHANGE), anyString(), events.capture());
        return events.getAllValues().stream()
                .map(DomainEvent.class::cast)
                .filter(event -> type.equals(event.type()))
                .toList();
    }

    private static LockerReport report(Long id, String status, Long assignee) {
        LockerReport report = new LockerReport();
        report.setId(id);
        report.setLockerId(LOCKER_ID);
        report.setBoxId(BOX_ID);
        report.setCategory(ReportCategory.BOX);
        report.setUserId(CUSTOMER);
        report.setTitle("Box 3 fault");
        report.setDescription("Kẹt");
        report.setStatus(status);
        report.setAssignedToUserId(assignee);
        return report;
    }

    private static UserSummary user(Long id, String role) {
        return new UserSummary(id, null, null, "User " + id, "ACTIVE", Set.of(role));
    }

    private static ReportAttachmentRequest photo() {
        return new ReportAttachmentRequest(
                "lockr/reports/u7/a", 1L, "sig", "jpg", 1L, 1, 1, null, null, null, null);
    }
}
