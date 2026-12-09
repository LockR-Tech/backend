package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.common.dto.NotificationRequest;
import com.huynqb.laundrylocker.common.dto.UserSummary;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.order.client.LockerClient;
import com.huynqb.laundrylocker.order.client.LockerDroneClient;
import com.huynqb.laundrylocker.order.client.NotificationClient;
import com.huynqb.laundrylocker.order.client.UserClient;
import com.huynqb.laundrylocker.order.dto.DeliveryStatusNotificationRequest;
import com.huynqb.laundrylocker.order.dto.DroneStatusTransitionRequest;
import com.huynqb.laundrylocker.order.dto.GuestNotification;
import com.huynqb.laundrylocker.order.model.DroneMission;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.model.OrderStatusHistory;
import com.huynqb.laundrylocker.order.repository.DroneMissionRepository;
import com.huynqb.laundrylocker.order.repository.LockerOrderRepository;
import com.huynqb.laundrylocker.order.repository.OrderStatusHistoryRepository;
import com.huynqb.laundrylocker.order.settings.TestOrderRules;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DroneMissionProgressServiceTest {

    @Mock
    private DroneMissionRepository missionRepository;
    @Mock
    private LockerOrderRepository orderRepository;
    @Mock
    private OrderStatusHistoryRepository historyRepository;
    @Mock
    private NotificationClient notificationClient;
    @Mock
    private LockerDroneClient lockerDroneClient;
    @Mock
    private LockerClient lockerClient;
    @Mock
    private UserClient userClient;
    @Mock
    private DroneDeliveryMailer mailer;

    private DroneMissionProgressService service;

    @BeforeEach
    void setUp() {
        service = new DroneMissionProgressService(
                missionRepository, orderRepository, historyRepository, notificationClient,
                lockerDroneClient, lockerClient, userClient, TestOrderRules.defaults(), mailer);
    }

    @Test
    void depositEmailsThePickupCodeToTheReceiverAndLogsWhenItWasSent() {
        LockerOrder order = order("STANDARD", "ARRIVED");
        order.setReceiverUserId(55L);
        DroneMission mission = mission("ARRIVED", 99L);
        when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order));
        when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission));
        when(userClient.getUser(55L)).thenReturn(ApiResponse.ok(
                new UserSummary(55L, "nhan.hang@gmail.com", "0900000055", "Nguoi Nhan", "ACTIVE")));
        when(notificationClient.notifyGuest(any())).thenReturn(ApiResponse.ok(
                new GuestNotification.Result(false, true, false, true)));
        when(mailer.destinationWithBox(order)).thenReturn("Lock.R Quận 1 (12 Lê Lợi) · Ô số 3");

        service.advanceByOperator(21L, 99L);

        ArgumentCaptor<GuestNotification.Request> email = ArgumentCaptor.forClass(GuestNotification.Request.class);
        verify(notificationClient).notifyGuest(email.capture());
        assertEquals("nhan.hang@gmail.com", email.getValue().email());
        assertTrue(email.getValue().emailBody().contains(order.getPinCode()));
        // Người nhận phải biết tới tủ nào, mở ô số mấy.
        assertTrue(email.getValue().emailBody().contains("Lấy tại: Lock.R Quận 1 (12 Lê Lợi) · Ô số 3"));
        ArgumentCaptor<NotificationRequest> inApp = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(notificationClient).requestNotification(inApp.capture());
        assertTrue(inApp.getValue().message().contains("Ô số 3"));
        assertTrue(inApp.getValue().message().matches("(?s).*lưu trữ 24 giờ, vui lòng lấy trước \\d{2}:\\d{2} ngày \\d{2}/\\d{2}/\\d{4}\\..*"));
        assertTrue(email.getValue().emailBody().contains("vui lòng lấy trước"));

        // Người nhận được nhắc lấy trước hạn; người gửi (gửi cho người khác) chỉ được báo hạn của người nhận.
        ArgumentCaptor<DeliveryStatusNotificationRequest> stage =
                ArgumentCaptor.forClass(DeliveryStatusNotificationRequest.class);
        verify(notificationClient, times(2)).notifyDeliveryStatus(stage.capture());
        DeliveryStatusNotificationRequest toReceiver = stage.getAllValues().get(0);
        DeliveryStatusNotificationRequest toSender = stage.getAllValues().get(1);
        assertEquals(55L, toReceiver.receiverUserId());
        assertNull(toReceiver.audience());
        assertTrue(toReceiver.note().contains("vui lòng lấy trước"));
        assertEquals(44L, toSender.receiverUserId());
        assertEquals(DeliveryStatusNotificationRequest.SENDER, toSender.audience());
        assertTrue(toSender.note().startsWith("Người nhận cần lấy hàng trước"));

        ArgumentCaptor<OrderStatusHistory> history = ArgumentCaptor.forClass(OrderStatusHistory.class);
        verify(historyRepository, times(2)).save(history.capture());
        OrderStatusHistory codeSent = history.getAllValues().get(1);
        assertEquals("READY_FOR_PICKUP", codeSent.getOldStatus());
        assertEquals("READY_FOR_PICKUP", codeSent.getNewStatus());
        assertEquals(
                "Đã gửi mã nhận hàng cho người nhận qua thông báo trong app, email nh***@gmail.com.",
                codeSent.getNote());
    }

    @Test
    void approachingTellsOnlyTheReceiverToGetReadyAndTheSenderGetsANeutralNotice() {
        LockerOrder order = order("STANDARD", "EN_ROUTE");
        order.setReceiverUserId(55L);
        when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order));
        when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission("EN_ROUTE", 99L)));

        service.advanceByOperator(21L, 99L);

        ArgumentCaptor<DeliveryStatusNotificationRequest> stage =
                ArgumentCaptor.forClass(DeliveryStatusNotificationRequest.class);
        verify(notificationClient, times(2)).notifyDeliveryStatus(stage.capture());
        assertEquals("approaching", stage.getAllValues().get(0).status());
        assertNull(stage.getAllValues().get(0).audience());
        assertEquals(DeliveryStatusNotificationRequest.SENDER, stage.getAllValues().get(1).audience());
    }

    @Test
    void senderWhoPicksUpThemselvesIsTreatedAsTheReceiver() {
        // Không ghi người nhận có tài khoản, số người nhận trùng số người gửi (khác định dạng) ⇒ người gửi tự ra lấy.
        LockerOrder order = order("STANDARD", "EN_ROUTE");
        order.setReceiverUserId(null);
        order.setReceiverPhone("+84 912 345 678");
        order.setSenderPhone("0912345678");
        when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order));
        when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission("EN_ROUTE", 99L)));

        service.advanceByOperator(21L, 99L);

        ArgumentCaptor<DeliveryStatusNotificationRequest> stage =
                ArgumentCaptor.forClass(DeliveryStatusNotificationRequest.class);
        verify(notificationClient).notifyDeliveryStatus(stage.capture());
        assertEquals(44L, stage.getValue().receiverUserId());
        assertNull(stage.getValue().audience());
    }

    @Test
    void senderOfAGuestReceiverGetsTheSenderWording() {
        LockerOrder order = order("STANDARD", "EN_ROUTE");
        order.setReceiverUserId(null);
        order.setReceiverPhone("0911222333");
        when(userClient.getUser(44L)).thenReturn(ApiResponse.ok(
                new UserSummary(44L, "gui@gmail.com", "0900000044", "Nguoi Gui", "ACTIVE")));
        when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order));
        when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission("EN_ROUTE", 99L)));

        service.advanceByOperator(21L, 99L);

        ArgumentCaptor<DeliveryStatusNotificationRequest> stage =
                ArgumentCaptor.forClass(DeliveryStatusNotificationRequest.class);
        verify(notificationClient).notifyDeliveryStatus(stage.capture());
        assertEquals(DeliveryStatusNotificationRequest.SENDER, stage.getValue().audience());
    }

    @Test
    void phoneNumbersAreComparedWithoutFormatting() {
        assertEquals("0912345678", DroneMissionProgressService.normalizePhone("+84 912-345 678"));
        assertEquals("0912345678", DroneMissionProgressService.normalizePhone("0912 345 678"));
        assertEquals("", DroneMissionProgressService.normalizePhone(null));
    }

    @Test
    void failedDeliveryOfTheCodeIsLoggedSoTheSenderKnowsToShareIt() {
        LockerOrder order = order("STANDARD", "ARRIVED");
        order.setReceiverUserId(null);
        order.setReceiverPhone("0911222333");
        when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order));
        when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission("ARRIVED", 99L)));
        when(notificationClient.notifyGuest(any())).thenReturn(ApiResponse.ok(
                new GuestNotification.Result(false, false, false, false)));

        service.advanceByOperator(21L, 99L);

        ArgumentCaptor<OrderStatusHistory> history = ArgumentCaptor.forClass(OrderStatusHistory.class);
        verify(historyRepository, times(2)).save(history.capture());
        assertTrue(history.getAllValues().get(1).getNote().startsWith("Chưa gửi được mã"));
    }

    @Test
    void operatorAdvancesStandardMissionOneStageAndRecordsWhoDidIt() {
        LockerOrder order = order("STANDARD", "LAUNCHING");
        DroneMission mission = mission("LAUNCHING", 99L);
        when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order));
        when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission));

        String next = service.advanceByOperator(21L, 99L);

        assertEquals("DEPARTED", next);
        assertEquals("DEPARTED", mission.getStatus());
        assertEquals("DEPARTED", order.getDeliveryStage());
        ArgumentCaptor<OrderStatusHistory> history = ArgumentCaptor.forClass(OrderStatusHistory.class);
        verify(historyRepository).save(history.capture());
        assertEquals("LAUNCHING", history.getValue().getOldStatus());
        assertEquals("DEPARTED", history.getValue().getNewStatus());
        assertEquals(99L, history.getValue().getChangedByUserId());
    }

    @Test
    void operatorConfirmingDepositFinishesTheDelivery() {
        LockerOrder order = order("STANDARD", "ARRIVED");
        DroneMission mission = mission("ARRIVED", 99L);
        when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order));
        when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission));

        service.advanceByOperator(21L, 99L);

        assertEquals("DEPOSITED", mission.getStatus());
        assertEquals("STORING", order.getStatus());
        assertEquals("READY_FOR_PICKUP", order.getDeliveryStage());
        assertNotNull(order.getPinCode());
        assertNotNull(order.getPickupDeadline());
        verify(lockerClient).occupyBox(9001L);
        verify(lockerDroneClient)
                .transitionDroneStatus(9L, new DroneStatusTransitionRequest("IN_FLIGHT", "IDLE", null));
    }

    @Test
    void demoMissionCannotBeAdvancedByHand() {
        when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order("DEMO", "EN_ROUTE")));
        when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission("EN_ROUTE", 99L)));

        BusinessException error = assertThrows(BusinessException.class, () -> service.advanceByOperator(21L, 99L));

        assertEquals("DRONE_STAGE_AUTOMATED", error.getCode());
        verify(missionRepository, never()).save(any());
    }

    @Test
    void onlyTheAssignedOperatorMayAdvance() {
        when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order("STANDARD", "EN_ROUTE")));
        when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission("EN_ROUTE", 99L)));

        BusinessException error = assertThrows(BusinessException.class, () -> service.advanceByOperator(21L, 77L));

        assertEquals("DRONE_MISSION_NOT_ASSIGNED_TO_USER", error.getCode());
    }

    @Test
    void advanceIsRefusedWhenTelemetryAlreadyMovedTheStage() {
        LockerOrder order = order("STANDARD", "APPROACHING");
        DroneMission mission = mission("APPROACHING", 99L);
        when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order));
        when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.advanceByOperator(21L, 99L, "EN_ROUTE"));

        assertEquals("DRONE_STAGE_CHANGED", error.getCode());
        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        assertEquals("APPROACHING", mission.getStatus());
        verify(missionRepository, never()).save(any());
    }

    @Test
    void advanceWithMatchingExpectedStageMovesOneStage() {
        LockerOrder order = order("STANDARD", "EN_ROUTE");
        DroneMission mission = mission("EN_ROUTE", 99L);
        when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order));
        when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission));

        assertEquals("APPROACHING", service.advanceByOperator(21L, 99L, "en_route"));
        assertEquals("APPROACHING", order.getDeliveryStage());
    }

    @Test
    void missionThatHasNotLaunchedCannotBeAdvanced() {
        when(orderRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(order("STANDARD", "ACCEPTED")));
        when(missionRepository.findByOrderId(21L)).thenReturn(Optional.of(mission("READY_TO_LAUNCH", 99L)));

        BusinessException error = assertThrows(BusinessException.class, () -> service.advanceByOperator(21L, 99L));

        assertEquals("DRONE_MISSION_STATUS_INVALID", error.getCode());
    }

    private DroneMission mission(String status, Long assignedBy) {
        DroneMission mission = new DroneMission();
        mission.setId(301L);
        mission.setOrderId(21L);
        mission.setDroneUnitId(9L);
        mission.setStatus(status);
        mission.setAssignedByUserId(assignedBy);
        return mission;
    }

    private LockerOrder order(String mode, String stage) {
        LockerOrder order = new LockerOrder();
        order.setId(21L);
        order.setOrderCode("ORD-21");
        order.setUserId(44L);
        order.setReceiverUserId(44L);
        order.setType("DRONE_DELIVERY");
        order.setFulfillmentMode(mode);
        order.setStatus("AWAITING_DISPATCH");
        order.setDeliveryStage(stage);
        order.setReservedBoxId(9001L);
        order.setPaymentStatus("PAID");
        return order;
    }
}
