package com.huynqb.laundrylocker.iot.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.huynqb.laundrylocker.iot.dto.BoxStatusUpdateRequest;
import com.huynqb.laundrylocker.iot.dto.DeviceStatusRequest;
import com.huynqb.laundrylocker.iot.model.GatewayDevice;
import com.huynqb.laundrylocker.iot.repository.GatewayDeviceRepository;
import com.huynqb.laundrylocker.iot.settings.TestIotRules;
import org.eclipse.paho.mqttv5.client.MqttClient;
import org.eclipse.paho.mqttv5.common.MqttMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/// Contract test phía backend cho hợp đồng MQTT (ADR-0008, docs/01-overview/mqtt-contract.md).
/// Payload của tủ dưới đây giống hệt payload Pi sinh ra trong `iot/tests/test_mqtt_contract.py`.
class LockerMqttServiceTest {

    static final String MAC = "2C:CF:67:DB:C5:C3";
    // ─── Payload Pi gửi lên (mqtt-contract.md § 2.2) ───
    static final String PI_OPEN_RESULT = """
            {"commandId": "%s", "boxId": 12, "slotIndex": 3, "status": "SUCCESS", "hwState": "OPEN",
             "errorCode": null, "errorMessage": "Door opened", "timestamp": "2026-09-27T10:00:03+00:00",
             "macAddress": "2C:CF:67:DB:C5:C3"}""";
    static final String PI_RESTART_RESULT = """
            {"commandId": "%s", "status": "ACCEPTED", "timestamp": "2026-10-11T10:00:01+00:00",
             "macAddress": "2C:CF:67:DB:C5:C3"}""";
    static final String PI_STATUS = """
            {"slotIndex": 3, "boxId": 12, "hwState": "OPEN", "doorOpen": true, "timestamp": "2026-09-27T10:00:04+00:00",
             "macAddress": "2C:CF:67:DB:C5:C3"}""";
    static final String PI_STATUS_NO_BOX = """
            {"slotIndex": 3, "hwState": "CLOSED", "doorOpen": false, "timestamp": "2026-09-27T10:00:09+00:00",
             "macAddress": "2C:CF:67:DB:C5:C3"}""";
    /// Nguồn khác trên cùng topic (VD máy giả lập cũ): không có MAC của bộ điều khiển.
    static final String OTHER_STATUS_CLOSED = """
            {"slotIndex": 3, "boxId": 12, "hwState": "CLOSED", "doorOpen": false}""";
    static final String OTHER_OPEN_RESULT = """
            {"commandId": "%s", "boxId": 12, "slotIndex": 3, "status": "SUCCESS", "hwState": "OPEN"}""";
    static final String PI_HEARTBEAT = """
            {"cabinetId": "1", "timestamp": "2026-09-27T10:01:00+00:00", "status": "online",
             "lockers": [{"slotIndex": 3, "hwState": "OPEN", "boxId": 12}],
             "macAddress": "2C:CF:67:DB:C5:C3", "firmwareVersion": "v1.0.0", "uptime": 60}""";
    static final String PI_DISCOVERY = """
            {"macAddress": "2C:CF:67:DB:C5:C3", "firmwareVersion": "v1.0.0", "hardware": "gpio", "lockerId": 1,
             "slaves": [{"slaveId": 1, "availableSlots": 7}], "timestamp": "2026-09-27T10:00:00+00:00"}""";

    final ObjectMapper objectMapper = new ObjectMapper();
    ApplicationContext context;
    IotService iotService;
    GatewayProvisioningService provisioning;
    CabinetLayoutLookup layoutLookup;
    GatewayDeviceRepository gateways;
    MqttClient client;
    LockerMqttService service;

    @BeforeEach
    void setUp() {
        context = mock(ApplicationContext.class);
        iotService = mock(IotService.class);
        provisioning = mock(GatewayProvisioningService.class);
        layoutLookup = mock(CabinetLayoutLookup.class);
        when(context.getBean(IotService.class)).thenReturn(iotService);
        when(context.getBean(GatewayProvisioningService.class)).thenReturn(provisioning);
        gateways = mock(GatewayDeviceRepository.class);
        when(gateways.findByLockerId(anyLong())).thenReturn(Optional.empty());
        service = new LockerMqttService(objectMapper, context,
                TestIotRules.of(Map.of("app.iot.door-open-timeout-seconds", 45)), layoutLookup,
                new CabinetControllerGuard(gateways));
        client = mock(MqttClient.class);
        when(client.isConnected()).thenReturn(true);
        ReflectionTestUtils.setField(service, "client", client);
    }

    /// Admin đã gán bộ điều khiển `mac` cho tủ `lockerId`.
    void assignController(long lockerId, String mac) {
        GatewayDevice device = new GatewayDevice();
        device.setMacAddress(mac);
        device.setLockerId(lockerId);
        when(gateways.findByLockerId(lockerId)).thenReturn(Optional.of(device));
    }

    JsonNode published(String topic) throws Exception {
        ArgumentCaptor<MqttMessage> message = ArgumentCaptor.forClass(MqttMessage.class);
        verify(client).publish(eq(topic), message.capture());
        return objectMapper.readTree(new String(message.getValue().getPayload(), StandardCharsets.UTF_8));
    }

    // ─── Backend → tủ ───

    @Test
    void openCommandMatchesContract() throws Exception {
        when(layoutLookup.slotIndexOf(1L, 12L)).thenReturn(Optional.of(3));

        service.sendUnlockCommandAsync(1L, 12L);

        JsonNode payload = published("cabinet/1/command/open");
        assertEquals(Set.of("commandId", "boxId", "box_id", "slotIndex", "action", "timeout"),
                Set.copyOf(iterableToList(payload.fieldNames())));
        assertEquals(12, payload.get("boxId").asLong());
        assertEquals(12, payload.get("box_id").asLong());
        assertEquals(3, payload.get("slotIndex").asInt());
        assertEquals("OPEN", payload.get("action").asText());
        assertEquals(45, payload.get("timeout").asInt(), "door timeout comes from admin settings");
        assertFalse(payload.get("commandId").asText().isBlank());
    }

    @Test
    void openCommandWithoutLayoutStillCarriesBoxId() throws Exception {
        when(layoutLookup.slotIndexOf(anyLong(), anyLong())).thenReturn(Optional.empty());

        service.sendUnlockCommandAsync(7L, 3L);

        JsonNode payload = published("cabinet/7/command/open");
        assertFalse(payload.has("slotIndex"), "cabinet maps boxId through its setup layout");
        assertEquals(3, payload.get("boxId").asLong());
    }

    @Test
    void restartCommandMatchesContract() throws Exception {
        service.sendRestartCommandAsync(7L);

        JsonNode payload = published("cabinet/7/command/restart");
        assertEquals(Set.of("commandId", "action"), Set.copyOf(iterableToList(payload.fieldNames())));
        assertEquals("RESTART", payload.get("action").asText());
        assertFalse(payload.get("commandId").asText().isBlank());
        verify(client, never()).publish(eq("cabinet/7/command/open"), any(MqttMessage.class));
    }

    @Test
    void boxStateSyncMatchesContract() throws Exception {
        assertTrue(service.publishBoxStateSync(1L, 12L, "OCCUPIED", 99L));

        JsonNode payload = published("cabinet/1/command/sync");
        assertEquals(objectMapper.readTree("{\"boxId\":12,\"state\":\"OCCUPIED\",\"orderId\":99}"), payload);
    }

    // ─── Tủ → backend ───

    @Test
    void cabinetResultCompletesPendingCommand() throws Exception {
        when(layoutLookup.slotIndexOf(1L, 12L)).thenReturn(Optional.of(3));
        CompletableFuture<JsonNode> future = service.sendUnlockCommandAsync(1L, 12L);
        String commandId = published("cabinet/1/command/open").get("commandId").asText();

        service.handleMessage("cabinet/1/command/open/result", PI_OPEN_RESULT.formatted(commandId));

        JsonNode result = future.get(1, TimeUnit.SECONDS);
        assertEquals("SUCCESS", result.get("status").asText());
    }

    @Test
    void restartResultCompletesPendingCommand() throws Exception {
        CompletableFuture<JsonNode> future = service.sendRestartCommandAsync(7L);
        String commandId = published("cabinet/7/command/restart").get("commandId").asText();

        service.handleMessage("cabinet/7/command/restart/result", PI_RESTART_RESULT.formatted(commandId));

        JsonNode result = future.get(1, TimeUnit.SECONDS);
        assertEquals("ACCEPTED", result.get("status").asText());
    }

    @Test
    void doorStatusWithBoxIdUpdatesThatBox() throws Exception {
        service.route("cabinet/1/locker/3/status", objectMapper.readTree(PI_STATUS));

        verify(iotService).updateBoxStatus(new BoxStatusUpdateRequest(12L, "OPEN", 1L));
        verify(layoutLookup, never()).boxIdAt(anyLong(), anyInt());
    }

    @Test
    void doorStatusWithoutBoxIdIsResolvedBySlot() throws Exception {
        when(layoutLookup.boxIdAt(1L, 3)).thenReturn(Optional.of(12L));

        service.route("cabinet/1/locker/3/status", objectMapper.readTree(PI_STATUS_NO_BOX));

        verify(iotService).updateBoxStatus(new BoxStatusUpdateRequest(12L, "CLOSED", 1L));
    }

    @Test
    void doorStatusForUnknownSlotIsDropped() throws Exception {
        when(layoutLookup.boxIdAt(anyLong(), anyInt())).thenReturn(Optional.empty());

        service.route("cabinet/1/locker/3/status", objectMapper.readTree(PI_STATUS_NO_BOX));

        verify(iotService, never()).updateBoxStatus(any());
    }

    @Test
    void heartbeatIdentifiesDeviceByMac() throws Exception {
        service.route("cabinet/1/heartbeat", objectMapper.readTree(PI_HEARTBEAT));

        verify(iotService).updateStatus(new DeviceStatusRequest(MAC, 1L, "online"));
        verify(provisioning).touch(MAC);
    }

    @Test
    void heartbeatWithoutMacFallsBackToTopic() throws Exception {
        service.route("cabinet/2/heartbeat", objectMapper.readTree("{\"status\":\"ONLINE\"}"));

        verify(iotService).updateStatus(new DeviceStatusRequest("2", 2L, "ONLINE"));
        verify(provisioning, never()).touch(any());
    }

    // ─── Chỉ nhận từ bộ điều khiển đã gán (mqtt-contract § 4) ───

    @Test
    void doorStatusFromAssignedControllerIsApplied() throws Exception {
        assignController(1L, MAC.toLowerCase());

        service.route("cabinet/1/locker/3/status", objectMapper.readTree(PI_STATUS));

        verify(iotService).updateBoxStatus(new BoxStatusUpdateRequest(12L, "OPEN", 1L));
    }

    @Test
    void doorStatusFromAnotherSourceIsIgnored() throws Exception {
        assignController(1L, MAC);

        service.route("cabinet/1/locker/3/status", objectMapper.readTree(OTHER_STATUS_CLOSED));
        service.route("cabinet/1/locker/3/status", objectMapper.readTree(
                PI_STATUS_NO_BOX.replace(MAC, "02:00:00:00:00:01")));

        verify(iotService, never()).updateBoxStatus(any());
    }

    @Test
    void resultFromAnotherSourceDoesNotCompleteCommand() throws Exception {
        assignController(1L, MAC);
        when(layoutLookup.slotIndexOf(1L, 12L)).thenReturn(Optional.of(3));
        CompletableFuture<JsonNode> future = service.sendUnlockCommandAsync(1L, 12L);
        String commandId = published("cabinet/1/command/open").get("commandId").asText();

        service.handleMessage("cabinet/1/command/open/result", OTHER_OPEN_RESULT.formatted(commandId));
        assertFalse(future.isDone(), "only the assigned controller can report the door opened");

        service.handleMessage("cabinet/1/command/open/result", PI_OPEN_RESULT.formatted(commandId));
        assertEquals("SUCCESS", future.get(1, TimeUnit.SECONDS).get("status").asText());
    }

    @Test
    void heartbeatFromAnotherSourceDoesNotKeepCabinetOnline() throws Exception {
        assignController(2L, MAC);

        service.route("cabinet/2/heartbeat", objectMapper.readTree("{\"status\":\"ONLINE\"}"));
        service.route("cabinet/2/heartbeat", objectMapper.readTree(PI_HEARTBEAT.replace(MAC, "02:00:00:00:00:01")));

        verify(iotService, never()).updateStatus(any());
        verify(provisioning).touch("02:00:00:00:00:01");
    }

    @Test
    void heartbeatFromAssignedControllerKeepsCabinetOnline() throws Exception {
        assignController(1L, MAC);

        service.route("cabinet/1/heartbeat", objectMapper.readTree(PI_HEARTBEAT));

        verify(iotService).updateStatus(new DeviceStatusRequest(MAC, 1L, "online"));
    }

    @Test
    void heartbeatNetworkIsKeptForAdminWeb() throws Exception {
        CabinetNetworkCache networks = new CabinetNetworkCache();
        when(context.getBean(CabinetNetworkCache.class)).thenReturn(networks);
        assignController(1L, MAC);

        service.route("cabinet/1/heartbeat", objectMapper.readTree(PI_HEARTBEAT.replace("\"uptime\": 60",
                "\"uptime\": 60, \"network\": {\"connected\": true, \"connection\": \"TH HOUSE P1\", "
                        + "\"ssid\": \"TH HOUSE P1\", \"signal\": 72, \"band\": \"2.4 GHz\", \"channel\": 11, "
                        + "\"ip\": \"192.168.0.102\", \"autoSwitch\": false}")));

        JsonNode network = (JsonNode) networks.latest(1L).get("network");
        assertEquals("TH HOUSE P1", network.get("ssid").asText());
        assertEquals(72, network.get("signal").asInt());
        verify(iotService).updateStatus(new DeviceStatusRequest(MAC, 1L, "online"));
    }

    @Test
    void wifiAndKioskCommandsFollowContract() throws Exception {
        CompletableFuture<JsonNode> wifi = service.sendWifiCommandAsync(1L,
                objectMapper.createObjectNode().put("action", "switch").put("name", "FPTU_Library"));
        JsonNode sent = published("cabinet/1/command/wifi");
        assertEquals("switch", sent.get("action").asText());
        assertEquals("FPTU_Library", sent.get("name").asText());
        service.handleMessage("cabinet/1/command/wifi/result", """
                {"commandId": "%s", "status": "SUCCESS", "action": "switch",
                 "result": {"switching": true, "from": "TH HOUSE P1", "to": "FPTU_Library", "trigger": "admin"},
                 "timestamp": "2026-12-11T10:00:00+00:00"}""".formatted(sent.get("commandId").asText()));
        assertEquals("admin", wifi.get(1, TimeUnit.SECONDS).path("result").path("trigger").asText());

        CompletableFuture<JsonNode> kiosk = service.sendKioskCommandAsync(1L,
                objectMapper.createObjectNode().put("mode", "maintenance").put("message", "Bảo trì"));
        sent = published("cabinet/1/command/kiosk");
        assertEquals("maintenance", sent.get("mode").asText());
        service.handleMessage("cabinet/1/command/kiosk/result", """
                {"commandId": "%s", "status": "SUCCESS", "kiosk": {"mode": "maintenance", "message": "Bảo trì",
                 "reloadSeq": 0, "homeSeq": 0, "langSeq": 0, "kioskOnline": true, "showing": "maintenance"}}"""
                .formatted(sent.get("commandId").asText()));
        assertEquals("maintenance", kiosk.get(1, TimeUnit.SECONDS).path("kiosk").path("showing").asText());
    }

    @Test
    void provisioningMessagesAreRouted() throws Exception {
        JsonNode discovery = objectMapper.readTree(PI_DISCOVERY);
        service.route("iot/" + MAC + "/discovery/result", discovery);
        verify(provisioning).onDiscovery(MAC, discovery);

        JsonNode result = objectMapper.readTree("{\"commandId\":\"s-1\",\"status\":\"COMPLETED\"}");
        service.route("iot/" + MAC + "/setup/result", result);
        verify(provisioning).onSetupResult(MAC, result);
    }

    @Test
    void controlEventsGoToCabinetLog() throws Exception {
        CabinetControlLogService logs = mock(CabinetControlLogService.class);
        when(context.getBean(CabinetControlLogService.class)).thenReturn(logs);
        JsonNode event = objectMapper.readTree(
                "{\"eventId\":\"e-1\",\"action\":\"LID_CLOSE\",\"axis\":1,\"revolutions\":12.5,\"status\":\"OK\"}");
        service.route("cabinet/7/event/control", event);
        verify(logs).recordFromCabinet(7L, event);
        verify(context, never()).getBean(BleOrderService.class);
        assertTrue(java.util.Arrays.asList(LockerMqttService.SUBSCRIPTIONS).contains("cabinet/+/event/control"));
    }

    /// Mở ô bằng mã Bluetooth theo đơn (F3-G11): ghi nhật ký điều khiển tủ rồi chuyển cho BleOrderService —
    /// kể cả khi ghi nhật ký lỗi.
    @Test
    void bluetoothOpenEventsAlsoReachTheOrderFlow() throws Exception {
        CabinetControlLogService logs = mock(CabinetControlLogService.class);
        BleOrderService bleOrders = mock(BleOrderService.class);
        when(context.getBean(CabinetControlLogService.class)).thenReturn(logs);
        when(context.getBean(BleOrderService.class)).thenReturn(bleOrders);
        when(logs.recordFromCabinet(any(), any())).thenThrow(new IllegalStateException("db down"));
        JsonNode event = objectMapper.readTree("""
                {"eventId":"e-2","lockerId":"7","action":"BOX_OPEN_BLE","status":"OK","slotIndex":2,
                 "nonce":"0011223344556677","userId":10,"boxNumber":3}""");

        service.route("cabinet/7/event/control", event);

        verify(logs).recordFromCabinet(7L, event);
        verify(bleOrders).onCabinetEvent(7L, event);
    }

    // ─── Tủ demo dùng bộ điều khiển ảo (simulation) ───

    static final String SIM_MAC = "02:4C:4B:00:00:1E";

    /// Tủ demo `lockerId` đã được gán bộ điều khiển ảo [#SIM_MAC].
    void assignSimulationGateway(long lockerId) {
        GatewayDevice sim = new GatewayDevice();
        sim.setMacAddress(SIM_MAC);
        sim.setHardware("simulation");
        sim.setLockerId(lockerId);
        when(gateways.findByLockerId(lockerId)).thenReturn(Optional.of(sim));
        when(context.getBean(GatewayDeviceRepository.class)).thenReturn(gateways);
    }

    @Test
    void simulationGatewayAutoCompletesOpenCommandWhenBrokerOrExternalSilent() throws Exception {
        assignSimulationGateway(30L);
        when(client.isConnected()).thenReturn(false);

        JsonNode result = service.sendUnlockCommandAsync(30L, 99L).get(2, TimeUnit.SECONDS);

        assertEquals("SUCCESS", result.path("status").asText());
        assertEquals("OPEN", result.path("hwState").asText());
        assertTrue(result.path("simulated").asBoolean());
        assertEquals(99L, result.path("boxId").asLong());
    }

    /// Trạm thử kiosk ảo chạy `main.py` bằng MAC ảo của tủ demo (F3-G27): bộ điều khiển đã gửi heartbeat thì
    /// iot-service không trả lời thay, không tự báo cửa mở rồi đóng — chỉ kết quả của bộ điều khiển hoàn tất lệnh.
    @Test
    void simulationGatewayLeavesCommandToControllerThatHeartbeats() throws Exception {
        assignSimulationGateway(30L);
        service.route("cabinet/30/heartbeat", objectMapper.readTree(PI_HEARTBEAT.replace(MAC, SIM_MAC)));

        CompletableFuture<JsonNode> future = service.sendUnlockCommandAsync(30L, 99L);
        String commandId = published("cabinet/30/command/open").get("commandId").asText();
        Thread.sleep(LockerMqttService.DEMO_COMMAND_FALLBACK_MS + 700);

        assertFalse(future.isDone(), "the running controller answers, not iot-service");
        verify(iotService, never()).updateBoxStatus(any());

        service.handleMessage("cabinet/30/command/open/result",
                PI_OPEN_RESULT.formatted(commandId).replace(MAC, SIM_MAC));
        JsonNode result = future.get(1, TimeUnit.SECONDS);
        assertEquals("SUCCESS", result.path("status").asText());
        assertFalse(result.has("simulated"));
        verify(iotService, never()).updateBoxStatus(any());
    }

    /// Chỉ có heartbeat giả của chính iot-service (`iot-demo-sync`), không bộ điều khiển nào chạy: vẫn trả lời
    /// giả lập và mô phỏng cửa mở như trước.
    @Test
    void simulationGatewayStillAnswersWhenOnlyDemoSyncHeartbeats() throws Exception {
        assignSimulationGateway(30L);
        service.route("cabinet/30/heartbeat", objectMapper.readTree("""
                {"macAddress": "%s", "status": "ONLINE", "hardware": "simulation", "source": "iot-demo-sync"}"""
                .formatted(SIM_MAC)));

        CompletableFuture<JsonNode> future = service.sendUnlockCommandAsync(30L, 99L);
        published("cabinet/30/command/open");

        JsonNode result = future.get(3, TimeUnit.SECONDS);
        assertTrue(result.path("simulated").asBoolean());
        assertEquals("OPEN", result.path("hwState").asText());
        verify(iotService, timeout(1000)).updateBoxStatus(new BoxStatusUpdateRequest(99L, "OPEN", 30L));
    }

    /// Bộ điều khiển gửi heartbeat mỗi 60 s: heartbeat cách đây 100 s vẫn tính là đang chạy, quá 150 s thì không.
    @Test
    void liveControllerWindowCoversSixtySecondHeartbeat() {
        @SuppressWarnings("unchecked")
        Map<Long, Long> seen = (Map<Long, Long>) ReflectionTestUtils.getField(service, "externalHeartbeatAt");
        long window = LockerMqttService.EXTERNAL_CONTROLLER_WINDOW_SECONDS;
        assertEquals(150, window);

        seen.put(30L, System.currentTimeMillis() - 100_000);
        assertTrue(service.hasRecentExternalHeartbeat(30L, window));

        seen.put(30L, System.currentTimeMillis() - 151_000);
        assertFalse(service.hasRecentExternalHeartbeat(30L, window));
    }

    private static <T> java.util.List<T> iterableToList(java.util.Iterator<T> iterator) {
        java.util.List<T> list = new java.util.ArrayList<>();
        iterator.forEachRemaining(list::add);
        return list;
    }
}
