package com.huynqb.laundrylocker.iot.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.iot.client.LockerClient;
import com.huynqb.laundrylocker.iot.dto.GatewayDeviceResponse;
import com.huynqb.laundrylocker.iot.repository.DeviceStatusRepository;
import com.huynqb.laundrylocker.iot.repository.GatewayDeviceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/// Heartbeat giả của tủ demo chỉ gửi khi không có bộ điều khiển nào (Pi / trạm thử kiosk ảo) đang chạy.
class DemoGatewaySyncServiceTest {

    static final long LOCKER_ID = 30L;
    static final String SIM_MAC = "02:4C:4B:00:00:1E";

    LockerMqttService mqtt;
    DemoGatewaySyncService sync;

    @BeforeEach
    void setUp() {
        LockerClient lockerClient = mock(LockerClient.class);
        GatewayProvisioningService provisioning = mock(GatewayProvisioningService.class);
        mqtt = mock(LockerMqttService.class);
        when(lockerClient.demoApprovedLockers()).thenReturn(
                ApiResponse.ok(List.of(new LockerClient.DemoApprovedLocker(LOCKER_ID, "DEMO-30", 6))));
        when(provisioning.ensureDemoGateway(LOCKER_ID, 6)).thenReturn(new GatewayDeviceResponse(
                1L, SIM_MAC, "simulation", GatewayProvisioningService.DEMO_VIRTUAL_FIRMWARE, 1, 6, null, LOCKER_ID,
                true, "COMPLETED", "6/6", null, null, null, null));
        when(mqtt.isConnected()).thenReturn(true);
        sync = new DemoGatewaySyncService(lockerClient, provisioning, mock(GatewayDeviceRepository.class),
                mock(DeviceStatusRepository.class), mqtt, new ObjectMapper());
    }

    /// Bộ điều khiển gửi heartbeat mỗi 60 s: còn heartbeat trong 150 s thì không chen heartbeat giả vào giữa.
    @Test
    void noFakeHeartbeatWhileControllerHeartbeatsWithinWindow() throws Exception {
        when(mqtt.hasRecentExternalHeartbeat(LOCKER_ID, 150)).thenReturn(true);

        sync.syncApprovedDemoLockers();

        verify(mqtt).hasRecentExternalHeartbeat(LOCKER_ID, LockerMqttService.EXTERNAL_CONTROLLER_WINDOW_SECONDS);
        verify(mqtt, never()).publish(anyString(), any());
    }

    @Test
    void fakeHeartbeatWhenNoControllerIsRunning() throws Exception {
        when(mqtt.hasRecentExternalHeartbeat(LOCKER_ID, 150)).thenReturn(false);

        sync.syncApprovedDemoLockers();

        ArgumentCaptor<JsonNode> payload = ArgumentCaptor.forClass(JsonNode.class);
        verify(mqtt).publish(eq("cabinet/30/heartbeat"), payload.capture());
        assertEquals(SIM_MAC, payload.getValue().get("macAddress").asText());
        assertEquals("iot-demo-sync", payload.getValue().get("source").asText());
    }
}
