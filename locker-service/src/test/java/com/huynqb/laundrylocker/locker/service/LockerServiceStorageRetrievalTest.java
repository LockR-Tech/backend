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

/// Phiếu "mang đồ quá hạn về kho": giao KTV phụ trách tủ với hạn riêng (tính chế tài), hoàn tất bằng ảnh,
/// nhả ô và báo order-service; không lẫn vào phiếu báo hỏng của ô.
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LockerServiceStorageRetrievalTest {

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
    void retrievalTaskIsAssignedToTheLockerTechnicianWithItsOwnDeadline() {
        locker.setAssignedTechnicianId(TECH);
        box.setStatus("OCCUPIED");
        when(reportRepository.findFirstByOrderIdAndTicketTypeAndStatusInOrderByCreatedAtDesc(eq(88L), eq("STORAGE_RETRIEVAL"), anyList()))
                .thenReturn(Optional.empty());

        var response = service.createStorageRetrievalTask(new com.huynqb.laundrylocker.locker.dto.StorageRetrievalTaskRequest(
                88L, "ORD-88", LOCKER_ID, BOX_ID, null, "Cửa hàng A", "1 Đường B", null, "246810"));

        ArgumentCaptor<LockerReport> saved = ArgumentCaptor.forClass(LockerReport.class);
        verify(reportRepository, atLeastOnce()).save(saved.capture());
        LockerReport task = saved.getValue();
        assertEquals("STORAGE_RETRIEVAL", task.getTicketType());
        assertEquals("IN_PROGRESS", task.getStatus());
        assertEquals(TECH, task.getAssignedToUserId());
        assertEquals(88L, task.getOrderId());
        assertNotNull(task.getSlaDueAt());
        long hours = java.time.Duration.between(java.time.LocalDateTime.now(), task.getSlaDueAt()).toHours();
        assertTrue(hours >= 11 && hours <= 12, "hạn mặc định 12 giờ, có " + hours);
        assertEquals("OCCUPIED", box.getStatus(), "đồ còn trong ô: không đụng tới ô");
        assertEquals("246810", task.getRetrievalCode());
        assertEquals(task.getSlaDueAt(), task.getRetrievalCodeExpiresAt());
        assertEquals("246810", response.retrievalCode());
    }

    @Test
    void retrievalThenDeliveryEachNeedAPhoto() {
        box.setStatus("OCCUPIED");
        LockerReport task = storageTask();
        when(attachmentService.hasStage(500L, AttachmentStage.PROGRESS)).thenReturn(false);
        when(boxRepository.save(any(LockerBox.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BusinessException noPhoto = assertThrows(BusinessException.class,
                () -> service.completeStorageRetrieval(500L, TECH, null, false));
        assertEquals("STORAGE_RETRIEVAL_PHOTO_REQUIRED", noPhoto.getCode());
        verify(orderClient, never()).storageRetrieved(anyLong(), any());

        BusinessException early = assertThrows(BusinessException.class,
                () -> service.completeStorageDelivery(500L, TECH, null, false));
        assertEquals("STORAGE_NOT_RETRIEVED", early.getCode());

        BusinessException generic = assertThrows(BusinessException.class,
                () -> service.resolveReportAndClearFault(500L, TECH, null, false));
        assertEquals("STORAGE_RETRIEVAL_USE_DEDICATED_ACTION", generic.getCode());

        when(attachmentService.hasStage(500L, AttachmentStage.PROGRESS)).thenReturn(true);
        service.completeStorageRetrieval(500L, TECH, null, false);
        assertEquals("IN_PROGRESS", task.getStatus(), "phiếu còn mở tới khi cho vào kho");
        assertNotNull(task.getRetrievedAt());
        assertNull(task.getRetrievalCode());
        assertEquals("AVAILABLE", box.getStatus());
        verify(orderClient).storageRetrieved(eq(88L), any());

        when(attachmentService.hasStage(500L, AttachmentStage.RESOLUTION)).thenReturn(false);
        assertEquals("STORAGE_DELIVERY_PHOTO_REQUIRED", assertThrows(BusinessException.class,
                () -> service.completeStorageDelivery(500L, TECH, null, false)).getCode());
        when(attachmentService.hasStage(500L, AttachmentStage.RESOLUTION)).thenReturn(true);
        service.completeStorageDelivery(500L, TECH, null, false);
        assertEquals("RESOLVED", task.getStatus());
        verify(orderClient).storageDelivered(eq(88L), any());
    }

    @Test
    void transferRequestThenAdminGivesItToAnotherTechnicianWithANewCode() {
        LockerReport task = storageTask();
        task.setRetrievalCode("111111");
        when(userClient.listByRole("ADMIN")).thenReturn(ApiResponse.ok(List.of()));
        when(orderClient.renewStorageRetrievalCode(eq(88L), any()))
                .thenReturn(ApiResponse.ok(Map.of("code", "222222")));

        service.requestStorageRetrievalTransfer(500L, TECH, "Nghỉ ốm");
        assertNotNull(task.getTransferRequestedAt());
        assertEquals("Nghỉ ốm", task.getTransferReason());

        service.assignStorageRetrieval(500L, OTHER_TECH, 1L);
        assertEquals(OTHER_TECH, task.getAssignedToUserId());
        assertEquals("222222", task.getRetrievalCode());
        assertNull(task.getTransferRequestedAt());
        assertTrue(task.getSlaDueAt().isAfter(java.time.LocalDateTime.now().plusHours(11)));
    }

    private LockerReport storageTask() {
        LockerReport task = new LockerReport();
        task.setId(500L);
        task.setLockerId(LOCKER_ID);
        task.setBoxId(BOX_ID);
        task.setOrderId(88L);
        task.setOrderCode("ORD-88");
        task.setTicketType("STORAGE_RETRIEVAL");
        task.setStatus("IN_PROGRESS");
        task.setAssignedToUserId(TECH);
        task.setTitle("Mang đồ quá hạn về kho");
        when(reportRepository.findById(500L)).thenReturn(Optional.of(task));
        return task;
    }

    private static UserSummary user(Long id, String role) {
        return new UserSummary(id, null, null, "User " + id, "ACTIVE", Set.of(role));
    }

    private static TechnicianPresence presence(Long userId, boolean onDuty) {
        TechnicianPresence presence = new TechnicianPresence();
        presence.setUserId(userId);
        presence.setTechnicianType("LOCKER_TECHNICIAN");
        presence.setOnDuty(onDuty);
        return presence;
    }
}
