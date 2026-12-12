package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.dto.PageResponse;
import com.huynqb.laundrylocker.common.dto.UserSummary;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.common.util.BusinessTime;
import com.huynqb.laundrylocker.order.dto.admin.AdminOrderResponse;
import com.huynqb.laundrylocker.order.dto.admin.BoxInfo;
import com.huynqb.laundrylocker.order.dto.admin.LockerInfo;
import com.huynqb.laundrylocker.order.dto.admin.OrderPaymentSummary;
import com.huynqb.laundrylocker.order.dto.admin.StoreInfo;
import com.huynqb.laundrylocker.order.model.DroneMission;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.model.OrderComplaint;
import com.huynqb.laundrylocker.order.model.OrderRating;
import com.huynqb.laundrylocker.order.model.OrderStatusHistory;
import com.huynqb.laundrylocker.order.model.DroneParcelIncident;
import com.huynqb.laundrylocker.order.repository.DroneMissionRepository;
import com.huynqb.laundrylocker.order.repository.DroneParcelIncidentRepository;
import com.huynqb.laundrylocker.order.repository.LockerOrderRepository;
import com.huynqb.laundrylocker.order.repository.OrderComplaintRepository;
import com.huynqb.laundrylocker.order.repository.OrderDetailRepository;
import com.huynqb.laundrylocker.order.repository.OrderRatingRepository;
import com.huynqb.laundrylocker.order.repository.OrderStatusHistoryRepository;
import com.huynqb.laundrylocker.order.repository.StorageHandoverRepository;
import com.huynqb.laundrylocker.order.service.AdminReferenceResolver.Lookup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminOrderQueryServiceTest {

    @Mock private LockerOrderRepository orderRepository;
    @Mock private OrderDetailRepository detailRepository;
    @Mock private OrderStatusHistoryRepository historyRepository;
    @Mock private DroneMissionRepository missionRepository;
    @Mock private AdminReferenceResolver resolver;
    @Mock private QrTokenService qrTokenService;
    @Mock private StorageHandoverRepository handoverRepository;
    @Mock private OrderRatingRepository ratingRepository;
    @Mock private OrderComplaintRepository complaintRepository;
    @Mock private DroneParcelIncidentRepository incidentRepository;

    private AdminOrderQueryService service;

    @BeforeEach
    void setUp() {
        service = new AdminOrderQueryService(
                orderRepository, detailRepository, historyRepository, missionRepository,
                resolver, qrTokenService, handoverRepository, ratingRepository, complaintRepository,
                incidentRepository);
        service.setTime(new BusinessTime(ZoneOffset.UTC, BusinessTime.DEFAULT_BUSINESS_ZONE,
                Clock.fixed(Instant.parse("2026-09-15T05:00:00Z"), ZoneOffset.UTC)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void searchEnrichesWholePageWithOneBatchCallPerSource() {
        LockerOrder send = order(1L, "SEND", 44L);
        send.setReceiverUserId(45L);
        send.setReceiverName("Trần Bình");
        send.setReceiverPhone("0907654321");
        send.setSendBoxId(701L);
        send.setExtraFee(BigDecimal.valueOf(2000));
        send.setTotalPrice(BigDecimal.valueOf(17000));
        send.setPendingExtensionHours(3);
        send.setPendingExtensionFee(BigDecimal.valueOf(6000));
        send.setRentalCellType("STANDARD");
        send.setPickupDeadline(LocalDateTime.of(2026, 9, 15, 4, 0));
        LockerOrder rental = order(2L, "RENTAL", 46L);
        rental.setSendBoxId(702L);

        when(orderRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(send, rental), PageRequest.of(0, 20), 2));
        when(detailRepository.findByOrderIdIn(List.of(1L, 2L))).thenReturn(List.of());
        when(resolver.users(anyCollection())).thenReturn(lookup(Map.of(
                44L, user(44L, "Nguyễn An"), 45L, user(45L, "Trần Bình"), 46L, user(46L, "Lê Chi"))));
        when(resolver.lockers(anyCollection())).thenReturn(lookup(Map.of(7L, locker(7L, 3L))));
        when(resolver.boxes(anyCollection())).thenReturn(lookup(Map.of(
                701L, new BoxInfo(701L, 7L, 12, "M", "STANDARD", "OCCUPIED", true))));
        when(resolver.stores(anyCollection())).thenReturn(lookup(Map.of(
                3L, new StoreInfo(3L, "Chi nhánh Q1", "028", "1 Lê Lợi", null, null, true, "ACTIVE"))));
        when(resolver.paymentSummaries(anyCollection())).thenReturn(lookup(Map.of(1L, new OrderPaymentSummary(
                1L, 1, 90L, "WALLET", "COMPLETED", BigDecimal.valueOf(15000), LocalDateTime.of(2026, 9, 14, 1, 0),
                BigDecimal.valueOf(15000), "WALLET", LocalDateTime.of(2026, 9, 14, 1, 0), BigDecimal.ZERO,
                null, null))));

        PageResponse<AdminOrderResponse> page = service.search(criteria(0, 20, null));

        assertEquals(2, page.totalElements());
        AdminOrderResponse first = page.content().get(0);
        assertEquals("Nguyễn An", first.customer().fullName());
        assertEquals("Trần Bình", first.receiver().name());
        assertEquals("Trần Bình", first.receiver().accountFullName());
        assertEquals("LK-7", first.locker().code());
        assertEquals("Chi nhánh Q1", first.store().name());
        assertEquals(12, first.sendBoxNumber());
        assertEquals(0, BigDecimal.valueOf(2000).compareTo(first.fees().overtimeFee()));
        assertEquals(0, BigDecimal.valueOf(15000).compareTo(first.fees().basePrice()));
        assertEquals("WALLET", first.payment().lastPaidMethod());
        assertEquals(0, BigDecimal.valueOf(2000).compareTo(first.payment().outstandingAmount()));
        assertTrue(first.overtime());
        assertEquals(3, first.pendingExtensionHours());
        assertEquals(0, BigDecimal.valueOf(6000).compareTo(first.pendingExtensionFee()));
        assertEquals("STANDARD", first.rentalCellType());
        assertNull(first.timeline());
        assertNull(first.drone());

        AdminOrderResponse second = page.content().get(1);
        assertEquals(0, second.payment().paymentCount());
        assertNull(second.sendBoxNumber());

        verify(resolver, times(1)).users(anyCollection());
        verify(resolver, times(1)).paymentSummaries(anyCollection());
        verify(missionRepository, never()).findByOrderIdIn(anyCollection());
        verify(historyRepository, never()).findByOrderIdOrderByCreatedAtAsc(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void searchStillReturnsOrdersWhenLookupsAreUnavailable() {
        when(orderRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(order(1L, "SEND", 44L)), PageRequest.of(0, 20), 1));
        when(resolver.users(anyCollection())).thenReturn(unavailable());
        when(resolver.lockers(anyCollection())).thenReturn(unavailable());
        when(resolver.boxes(anyCollection())).thenReturn(unavailable());
        when(resolver.stores(anyCollection())).thenReturn(unavailable());
        when(resolver.paymentSummaries(anyCollection())).thenReturn(unavailable());

        AdminOrderResponse result = service.search(criteria(0, 20, null)).content().get(0);

        assertEquals("ORD-1", result.orderCode());
        assertNull(result.customer());
        assertNull(result.locker());
        assertNull(result.payment());
    }

    @Test
    @SuppressWarnings("unchecked")
    void searchUsesCreatedAtDescendingByDefaultAndValidatesPaging() {
        when(orderRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(1, 50), 0));

        service.search(criteria(1, 50, null));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(orderRepository).findAll(any(Specification.class), pageable.capture());
        assertEquals(Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")),
                pageable.getValue().getSort());
        assertEquals(50, pageable.getValue().getPageSize());

        assertEquals("INVALID_PAGE_SIZE",
                assertThrows(BusinessException.class, () -> service.search(criteria(0, 101, null))).getCode());
        assertEquals("INVALID_SORT",
                assertThrows(BusinessException.class, () -> service.search(criteria(0, 10, "pinCode,asc"))).getCode());
        assertEquals(Sort.by(Sort.Direction.ASC, "totalPrice").and(Sort.by(Sort.Direction.DESC, "id")),
                service.sort("totalPrice,asc"));
    }

    @Test
    void detailIncludesTimelineWithActorNamesAndDroneMission() {
        LockerOrder drone = order(5L, "DRONE_DELIVERY", 44L);
        drone.setDestinationLockerId(8L);
        drone.setDeliveryStage("EN_ROUTE");
        DroneMission mission = new DroneMission();
        mission.setId(31L);
        mission.setOrderId(5L);
        mission.setDroneCode("DR-01");
        mission.setSourceLockerId(1L);
        mission.setDestinationLockerId(8L);
        mission.setStatus("LAUNCHING");
        OrderStatusHistory created = new OrderStatusHistory();
        created.setOrderId(5L);
        created.setNewStatus("AWAITING_DISPATCH");
        created.setChangedByUserId(99L);
        created.setNote("Order created");

        when(orderRepository.findById(5L)).thenReturn(Optional.of(drone));
        when(missionRepository.findByOrderIdIn(List.of(5L))).thenReturn(List.of(mission));
        when(historyRepository.findByOrderIdOrderByCreatedAtAsc(5L)).thenReturn(List.of(created));
        when(resolver.users(anyCollection())).thenReturn(lookup(Map.of(99L, user(99L, "Admin Kho"))));
        when(resolver.lockers(anyCollection())).thenReturn(lookup(Map.of(1L, locker(1L, null), 8L, locker(8L, null))));
        when(resolver.boxes(anyCollection())).thenReturn(lookup(Map.of()));
        when(resolver.stores(anyCollection())).thenReturn(lookup(Map.of()));
        when(resolver.paymentSummaries(anyCollection())).thenReturn(lookup(Map.of()));

        AdminOrderResponse result = service.detail(5L);

        assertNotNull(result.drone());
        assertEquals("DR-01", result.drone().droneCode());
        assertEquals("LK-1", result.drone().sourceLocker().code());
        assertEquals("LK-8", result.destinationLocker().code());
        assertEquals(1, result.timeline().size());
        assertEquals("Admin Kho", result.timeline().get(0).changedByName());
    }

    @Test
    @SuppressWarnings("unchecked")
    void searchAddsStorageInfoForExpiredOrdersWithOneHistoryQuery() {
        LockerOrder byJob = order(1L, "SEND", 44L);
        byJob.setStatus("EXPIRED");
        LockerOrder byAdmin = order(2L, "RENTAL", 46L);
        byAdmin.setStatus("EXPIRED");
        LockerOrder legacy = order(3L, "SEND", 44L);
        legacy.setStatus("EXPIRED");
        legacy.setUpdatedAt(LocalDateTime.of(2026, 9, 10, 8, 0));
        LockerOrder active = order(4L, "SEND", 44L);

        OrderStatusHistory oldExpiry = history(1L, "STORING", "EXPIRED", null, LocalDateTime.of(2026, 9, 11, 1, 5));
        OrderStatusHistory reopened = history(1L, "EXPIRED", "STORING", 99L, LocalDateTime.of(2026, 9, 11, 2, 0));
        OrderStatusHistory jobExpiry = history(1L, "STORING", "EXPIRED", null, LocalDateTime.of(2026, 9, 13, 1, 5));
        OrderStatusHistory adminExpiry = history(2L, "STORING", "EXPIRED", 99L, LocalDateTime.of(2026, 9, 12, 9, 30));
        adminExpiry.setNote("Admin chuyển đồ vào kho lưu trữ, ô đã giải phóng");

        when(orderRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(byJob, byAdmin, legacy, active), PageRequest.of(0, 20), 4));
        when(historyRepository.findByOrderIdInOrderByCreatedAtAscIdAsc(List.of(1L, 2L, 3L)))
                .thenReturn(List.of(oldExpiry, reopened, adminExpiry, jobExpiry));
        when(resolver.users(anyCollection())).thenReturn(lookup(Map.of(99L, user(99L, "Admin Kho"))));
        when(resolver.lockers(anyCollection())).thenReturn(lookup(Map.of()));
        when(resolver.boxes(anyCollection())).thenReturn(lookup(Map.of()));
        when(resolver.stores(anyCollection())).thenReturn(lookup(Map.of()));
        when(resolver.paymentSummaries(anyCollection())).thenReturn(lookup(Map.of()));

        List<AdminOrderResponse> content = service.search(criteria(0, 20, "pickupDeadline,asc")).content();

        AdminOrderResponse.Storage job = content.get(0).storage();
        assertEquals(LocalDateTime.of(2026, 9, 13, 1, 5), job.storedAt());
        assertNull(job.movedByUserId());
        AdminOrderResponse.Storage admin = content.get(1).storage();
        assertEquals(99L, admin.movedByUserId());
        assertEquals("Admin Kho", admin.movedByName());
        assertEquals(LocalDateTime.of(2026, 9, 10, 8, 0), content.get(2).storage().storedAt());
        assertNull(content.get(3).storage());
        verify(historyRepository, times(1)).findByOrderIdInOrderByCreatedAtAscIdAsc(anyCollection());
    }

    @Test
    void detailEnrichesStaffSourceBoxDelegatePolicyRatingComplaintsAndParcelReturn() {
        LockerOrder drone = order(8L, "DRONE_DELIVERY", 44L);
        drone.setStaffId(91L);
        drone.setSourceLockerId(1L);
        drone.setSourceBoxId(501L);
        drone.setDestinationLockerId(8L);
        drone.setDescription("Hộp linh kiện");
        drone.setParcelCategory("ELECTRONICS");
        drone.setParcelLengthCm(25);
        drone.setParcelWidthCm(15);
        drone.setParcelHeightCm(10);
        drone.setParcelDeclaredValue(BigDecimal.valueOf(500000));
        drone.setParcelFragile(true);
        drone.setDelegateName("Phạm D");
        drone.setDelegatePhone("0911222333");
        drone.setDelegateNote("Nhận giúp tầng 1");
        drone.setDelegatedAt(LocalDateTime.of(2026, 9, 14, 6, 0));
        drone.setIncidentPolicyVersion("v2026.10");
        drone.setIncidentCompensationEnabled(true);
        drone.setIncidentCompensationRate(BigDecimal.valueOf(0.8));
        drone.setIncidentCompensationCap(BigDecimal.valueOf(1000000));
        drone.setIncidentFreeRedelivery(true);
        drone.setIncidentRefundShippingFee(true);
        drone.setIncidentRecoverySlaHours(12);
        drone.setIncidentApprovalRequired(false);
        drone.setIncidentDisputeAllowed(true);
        drone.setParcelReturnedAt(LocalDateTime.of(2026, 9, 15, 2, 0));
        drone.setParcelReturnedByUserId(92L);
        drone.setParcelReturnNote("Đã trao lại tại quầy");

        OrderRating rating = new OrderRating();
        rating.setId(11L);
        rating.setOrderId(8L);
        rating.setUserId(44L);
        rating.setRating(4);
        rating.setComment("Giao ổn");
        rating.setAdminReply("Cảm ơn bạn");
        rating.setResolved(true);

        OrderComplaint complaint = new OrderComplaint();
        complaint.setId(21L);
        complaint.setOrderId(8L);
        complaint.setUserId(44L);
        complaint.setType("DAMAGED");
        complaint.setDescription("Móp góc hộp");
        complaint.setStatus("OPEN");

        when(orderRepository.findById(8L)).thenReturn(Optional.of(drone));
        when(historyRepository.findByOrderIdOrderByCreatedAtAsc(8L)).thenReturn(List.of());
        when(ratingRepository.findByOrderId(8L)).thenReturn(Optional.of(rating));
        when(complaintRepository.findByOrderIdOrderByCreatedAtDesc(8L)).thenReturn(List.of(complaint));
        when(resolver.users(anyCollection())).thenReturn(lookup(Map.of(
                44L, user(44L, "Khách A"),
                91L, user(91L, "Nhân viên K"),
                92L, user(92L, "Quản lý M"))));
        when(resolver.lockers(anyCollection())).thenReturn(lookup(Map.of(1L, locker(1L, null), 8L, locker(8L, null))));
        when(resolver.boxes(anyCollection())).thenReturn(lookup(Map.of(
                501L, new BoxInfo(501L, 1L, 4, "L", "DRONE", "AVAILABLE", false))));
        when(resolver.stores(anyCollection())).thenReturn(lookup(Map.of()));
        when(resolver.paymentSummaries(anyCollection())).thenReturn(lookup(Map.of()));

        AdminOrderResponse result = service.detail(8L);

        assertEquals("Nhân viên K", result.staff().fullName());
        assertEquals(1L, result.sourceLockerId());
        assertEquals("LK-1", result.sourceLocker().code());
        assertEquals(4, result.sourceBoxNumber());
        assertEquals("ELECTRONICS", result.parcel().category());
        assertEquals(Boolean.TRUE, result.parcel().fragile());
        assertEquals("Phạm D", result.delegate().name());
        assertEquals("v2026.10", result.incidentPolicy().version());
        assertEquals(12, result.incidentPolicy().recoverySlaHours());
        assertEquals(4, result.rating().rating());
        assertEquals(1, result.complaints().size());
        assertEquals("DAMAGED", result.complaints().get(0).type());
        assertEquals("Quản lý M", result.parcelReturnedBy().fullName());
        assertEquals("Đã trao lại tại quầy", result.parcelReturnNote());
    }

    private OrderStatusHistory history(Long orderId, String from, String to, Long actorId, LocalDateTime at) {
        OrderStatusHistory row = new OrderStatusHistory();
        row.setOrderId(orderId);
        row.setOldStatus(from);
        row.setNewStatus(to);
        row.setChangedByUserId(actorId);
        row.setCreatedAt(at);
        return row;
    }

    @Test
    @SuppressWarnings("unchecked")
    void dropParcelAtHubCarriesIncidentLinkForStoragePage() {
        LockerOrder drone = order(143L, "DRONE_DELIVERY", 44L);
        drone.setStatus("CANCELED");
        drone.setDeliveryStage("DROP_REPORTED");
        DroneParcelIncident incident = new DroneParcelIncident();
        incident.setId(10L);
        incident.setOrderId(143L);
        incident.setIncidentCode("DPI-143-1793288403320");
        incident.setStatus("RESOLUTION_IN_PROGRESS");
        incident.setParcelStatus("RETURNED_TO_HUB");
        incident.setRedeliveryStatus("PREPARING");
        incident.setCompensationStatus("PAID");
        incident.setReturnedToHubAt(LocalDateTime.of(2026, 10, 29, 9, 30));
        incident.setReturnedToHubByUserId(61L);
        incident.setRecoveryLockerId(8L);

        when(orderRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(drone), PageRequest.of(0, 20), 1));
        when(incidentRepository.findByOrderIdIn(List.of(143L))).thenReturn(List.of(incident));
        when(resolver.users(anyCollection())).thenReturn(lookup(Map.of(61L, user(61L, "KTV Thu Hồi"))));
        when(resolver.lockers(anyCollection())).thenReturn(lookup(Map.of(8L, locker(8L, 3L))));
        when(resolver.boxes(anyCollection())).thenReturn(lookup(Map.of()));
        when(resolver.stores(anyCollection())).thenReturn(lookup(Map.of()));
        when(resolver.paymentSummaries(anyCollection())).thenReturn(lookup(Map.of()));

        AdminOrderResponse.DropIncident drop = service.search(new AdminOrderQueryService.SearchCriteria(
                0, 20, null, null, null, null, null, null, null, null, null, "6SB", null, null,
                List.of("OVERDUE", "DRONE_DROP"))).content().get(0).dropIncident();

        assertEquals(10L, drop.id());
        assertEquals("DPI-143-1793288403320", drop.incidentCode());
        assertTrue(drop.atHub());
        assertEquals("KTV Thu Hồi", drop.returnedToHubByName());
        assertEquals("Tủ 8", drop.hubName());
        assertEquals(LocalDateTime.of(2026, 10, 29, 9, 30), drop.returnedToHubAt());

        // Sự cố đã xong ⇒ vẫn trả thông tin sự cố nhưng không còn "đang ở hub".
        incident.setStatus("RESOLVED");
        assertTrue(!service.search(criteria(0, 20, null)).content().get(0).dropIncident().atHub());
    }

    @Test
    void unknownStorageReasonIsRejected() {
        BusinessException error = assertThrows(BusinessException.class, () -> service.search(
                new AdminOrderQueryService.SearchCriteria(0, 20, null, null, null, null, null, null, null, null, null,
                        null, null, null, List.of("LOST"))));
        assertEquals("INVALID_STORAGE_REASON", error.getCode());
    }

    private AdminOrderQueryService.SearchCriteria criteria(int page, int size, String sort) {
        return new AdminOrderQueryService.SearchCriteria(
                page, size, null, null, null, null, null, null, null, null, null, null, sort);
    }

    private LockerOrder order(Long id, String type, Long userId) {
        LockerOrder order = new LockerOrder();
        order.setId(id);
        order.setOrderCode("ORD-" + id);
        order.setUserId(userId);
        order.setType(type);
        order.setStatus("STORING");
        order.setLockerId(7L);
        order.setTotalPrice(BigDecimal.valueOf(15000));
        order.setOriginalPrice(BigDecimal.valueOf(15000));
        order.setCreatedAt(LocalDateTime.of(2026, 9, 14, 0, 0));
        return order;
    }

    private UserSummary user(Long id, String name) {
        return new UserSummary(id, "u" + id + "@example.com", "09000000" + id, name, "ACTIVE");
    }

    private LockerInfo locker(Long id, Long storeId) {
        return new LockerInfo(id, storeId, "LK-" + id, "Tủ " + id, "ACTIVE", "Địa chỉ " + id, null, null, false, null, 10, 4);
    }

    private static <T> Lookup<T> lookup(Map<Long, T> values) {
        return new Lookup<>(values, true);
    }

    private static <T> Lookup<T> unavailable() {
        return new Lookup<>(Map.of(), false);
    }
}
