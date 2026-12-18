package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.order.model.DroneParcelIncident;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.repository.DroneParcelIncidentRepository;
import com.huynqb.laundrylocker.order.repository.LockerOrderRepository;
import com.huynqb.laundrylocker.order.repository.OrderStatusHistoryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderIncidentRedeliveryGatewayTest {
    @Mock LockerOrderRepository orderRepository;
    @Mock OrderStatusHistoryRepository historyRepository;
    @Mock DroneParcelIncidentRepository incidentRepository;
    @InjectMocks OrderIncidentRedeliveryGateway gateway;

    @Test
    void repeatedAttemptReturnsTheExistingRedeliveryOrder() {
        when(orderRepository.findById(21L)).thenReturn(Optional.of(oldOrder()));
        DroneParcelIncident incident = new DroneParcelIncident();
        incident.setId(7L);
        incident.setIncidentCode("DPI-21-1");
        incident.setRedeliveryOrderId(55L);
        when(incidentRepository.findById(7L)).thenReturn(Optional.of(incident));

        IncidentRedeliveryGateway.Submission result = gateway.createAttempt(7L, 21L, 3L, "key");

        assertTrue(result.accepted());
        assertEquals(55L, result.deliveryOrderId());
        verify(orderRepository, never()).save(any());
    }

    @Test
    void failureHalfwayIsNotSwallowedSoTheAcceptanceRollsBack() {
        when(orderRepository.findById(21L)).thenReturn(Optional.of(oldOrder()));
        when(incidentRepository.findById(7L)).thenReturn(Optional.empty());
        when(orderRepository.save(any())).thenThrow(new IllegalStateException("db down"));

        assertThrows(IllegalStateException.class, () -> gateway.createAttempt(7L, 21L, 3L, "key"));
    }

    @Test
    void redeliveryFromKioskSpecifiesExactKioskBoxAndOriginalOrderCode() {
        DroneSourceLockerSelector selector = mock(DroneSourceLockerSelector.class);
        org.springframework.test.util.ReflectionTestUtils.setField(gateway, "sourceLockerSelector", selector);
        when(selector.isDroneStation(32L)).thenReturn(true);

        LockerOrder old = oldOrder();
        old.setSourceLockerId(32L);
        when(orderRepository.findById(21L)).thenReturn(Optional.of(old));
        when(orderRepository.save(any())).thenAnswer(invocation -> {
            LockerOrder saved = invocation.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(88L);
            }
            return saved;
        });

        DroneParcelIncident incident = new DroneParcelIncident();
        incident.setId(7L);
        incident.setIncidentCode("DPI-21-1");
        incident.setRecoveryLockerId(32L);
        incident.setRecoveryStationName("Căn 32");
        incident.setRecoveryBoxId(905L);
        incident.setRecoveryBoxNumber(5);
        incident.setRecoveryBoxPin("456789");
        when(incidentRepository.findById(7L)).thenReturn(Optional.of(incident));

        IncidentRedeliveryGateway.Submission result = gateway.createAttempt(7L, 21L, 3L, "key");

        assertTrue(result.accepted());
        assertTrue(result.detail().contains("Kiosk Căn 32"));
        var captor = org.mockito.ArgumentCaptor.forClass(LockerOrder.class);
        verify(orderRepository, times(2)).save(captor.capture());
        LockerOrder created = captor.getAllValues().get(0);
        LockerOrder closed = captor.getAllValues().get(1);
        assertEquals(905L, created.getSourceBoxId());
        assertEquals("456789", created.getPinCode());
        assertTrue(created.getDescription().contains("từ Kiosk Căn 32 (Ô #5)"));
        assertTrue(created.getDescription().contains("(đơn cũ: ORD-21)"));
        assertTrue(created.getCustomerNote().contains("Kiosk Căn 32"));
        assertTrue(created.getCustomerNote().contains("ORD-21"));
        assertTrue(created.getStaffNote().contains("Kiosk Căn 32 · Ô #5 (Mã mở ô: 456789)"));
        assertEquals("CANCELED", closed.getStatus());
        assertEquals("DROP_REPORTED", closed.getDeliveryStage());
    }

    @Test
    void redeliveryFromWarehouseSpecifiesWarehouseAndTargetKiosk() {
        LockerOrder old = oldOrder();
        when(orderRepository.findById(21L)).thenReturn(Optional.of(old));
        when(orderRepository.save(any())).thenAnswer(invocation -> {
            LockerOrder saved = invocation.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(89L);
            }
            return saved;
        });

        DroneParcelIncident incident = new DroneParcelIncident();
        incident.setId(7L);
        incident.setIncidentCode("DPI-21-2");
        when(incidentRepository.findById(7L)).thenReturn(Optional.of(incident));

        IncidentRedeliveryGateway.Submission result = gateway.createAttempt(7L, 21L, 3L, "key");

        assertTrue(result.accepted());
        assertTrue(result.detail().contains("Kho lưu trữ"));
        var captor = org.mockito.ArgumentCaptor.forClass(LockerOrder.class);
        verify(orderRepository, times(2)).save(captor.capture());
        LockerOrder created = captor.getAllValues().get(0);
        assertTrue(created.getDescription().contains("từ Kho lưu trữ"));
        assertTrue(created.getDescription().contains("(đơn cũ: ORD-21)"));
        assertTrue(created.getStaffNote().contains("Kho lưu trữ"));
        assertTrue(created.getStaffNote().contains("Kiosk #1"));
        assertNull(created.getStaffId());
    }

    @Test
    void assignsRedeliveryDirectlyAndNotifiesWhenRecoveryTechnicianIsDroneTechnician() {
        com.huynqb.laundrylocker.order.client.UserClient userClient =
                mock(com.huynqb.laundrylocker.order.client.UserClient.class);
        com.huynqb.laundrylocker.order.client.NotificationClient notificationClient =
                mock(com.huynqb.laundrylocker.order.client.NotificationClient.class);
        DroneSourceLockerSelector selector = mock(DroneSourceLockerSelector.class);
        org.springframework.test.util.ReflectionTestUtils.setField(gateway, "userClient", userClient);
        org.springframework.test.util.ReflectionTestUtils.setField(gateway, "notificationClient", notificationClient);
        org.springframework.test.util.ReflectionTestUtils.setField(gateway, "sourceLockerSelector", selector);
        when(selector.isDroneStation(32L)).thenReturn(true);
        when(userClient.getUser(77L)).thenReturn(com.huynqb.laundrylocker.common.dto.ApiResponse.ok(
                new com.huynqb.laundrylocker.common.dto.UserSummary(
                        77L, "dt@lockr.vn", "0900000077", "KTV Drone", "ACTIVE", java.util.Set.of("DRONE_TECHNICIAN"))));

        LockerOrder old = oldOrder();
        old.setSourceLockerId(32L);
        when(orderRepository.findById(21L)).thenReturn(Optional.of(old));
        when(orderRepository.save(any())).thenAnswer(invocation -> {
            LockerOrder saved = invocation.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(91L);
            }
            return saved;
        });

        DroneParcelIncident incident = new DroneParcelIncident();
        incident.setId(7L);
        incident.setIncidentCode("DPI-21-3");
        incident.setRecoveryAssignedToUserId(77L);
        incident.setRecoveryLockerId(32L);
        incident.setRecoveryStationName("Căn 32");
        incident.setRecoveryBoxId(905L);
        incident.setRecoveryBoxNumber(5);
        incident.setRecoveryBoxPin("456789");
        when(incidentRepository.findById(7L)).thenReturn(Optional.of(incident));

        IncidentRedeliveryGateway.Submission result = gateway.createAttempt(7L, 21L, 3L, "key");

        assertTrue(result.accepted());
        var captor = org.mockito.ArgumentCaptor.forClass(LockerOrder.class);
        verify(orderRepository, times(2)).save(captor.capture());
        LockerOrder created = captor.getAllValues().get(0);
        assertEquals(77L, created.getStaffId());
        assertTrue(created.getStaffNote().contains("KTV drone đã thu hồi kiện"));
        verify(notificationClient).requestNotification(argThat(n ->
                Long.valueOf(77L).equals(n.userId())
                        && "DRONE_ORDER_CREATED".equals(n.type())
                        && "DELIVERY".equals(n.referenceType())
                        && Long.valueOf(91L).equals(n.referenceId())));
    }

    @Test
    void leavesRedeliveryInSharedQueueWhenRecoveryTechnicianIsLockerTechnician() {
        com.huynqb.laundrylocker.order.client.UserClient userClient =
                mock(com.huynqb.laundrylocker.order.client.UserClient.class);
        org.springframework.test.util.ReflectionTestUtils.setField(gateway, "userClient", userClient);
        when(userClient.getUser(44L)).thenReturn(com.huynqb.laundrylocker.common.dto.ApiResponse.ok(
                new com.huynqb.laundrylocker.common.dto.UserSummary(
                        44L, "lt@lockr.vn", "0900000044", "KTV Tu", "ACTIVE", java.util.Set.of("LOCKER_TECHNICIAN"))));

        LockerOrder old = oldOrder();
        when(orderRepository.findById(21L)).thenReturn(Optional.of(old));
        when(orderRepository.save(any())).thenAnswer(invocation -> {
            LockerOrder saved = invocation.getArgument(0);
            if (saved.getId() == null) {
                saved.setId(92L);
            }
            return saved;
        });

        DroneParcelIncident incident = new DroneParcelIncident();
        incident.setId(7L);
        incident.setIncidentCode("DPI-21-4");
        incident.setRecoveryAssignedToUserId(44L);
        when(incidentRepository.findById(7L)).thenReturn(Optional.of(incident));

        gateway.createAttempt(7L, 21L, 3L, "key");

        var captor = org.mockito.ArgumentCaptor.forClass(LockerOrder.class);
        verify(orderRepository, times(2)).save(captor.capture());
        assertNull(captor.getAllValues().get(0).getStaffId());
    }

    private static LockerOrder oldOrder() {
        LockerOrder order = new LockerOrder();
        order.setId(21L);
        order.setOrderCode("ORD-21");
        order.setUserId(3L);
        order.setSourceLockerId(1L);
        order.setDestinationLockerId(2L);
        return order;
    }
}
