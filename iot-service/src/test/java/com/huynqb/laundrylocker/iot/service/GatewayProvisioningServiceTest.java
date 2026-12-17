package com.huynqb.laundrylocker.iot.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.iot.dto.AssignGatewayRequest;
import com.huynqb.laundrylocker.iot.dto.LockerLayoutView;
import com.huynqb.laundrylocker.iot.model.GatewayDevice;
import com.huynqb.laundrylocker.iot.repository.GatewayDeviceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/// Cấp phát bộ điều khiển tủ (ADR-0008). `SETUP_CMD` giống hệt payload Pi nhận trong
/// `iot/tests/test_mqtt_contract.py` — đổi một bên thì đổi cả bên kia.
class GatewayProvisioningServiceTest {

    static final String MAC = "2C:CF:67:DB:C5:C3";
    static final String SETUP_CMD = """
            {"action": "SETUP_LOCKERS", "commandId": "s-1", "macAddress": "2C:CF:67:DB:C5:C3",
             "lockerId": 5, "cabinetId": "5", "cabinetCode": "CAB-TU01", "slaveId": 1,
             "totalRows": 3, "totalColumns": 1, "testDoors": true, "testTimeout": 10,
             "lockerLayout": [
                {"boxId": 40, "slotIndex": 0, "row": 1, "column": 0, "label": "1"},
                {"boxId": 41, "slotIndex": 1, "row": 2, "column": 0, "label": "2"},
                {"boxId": 42, "slotIndex": 2, "row": 3, "column": 0, "label": "3"}]}""";
    static final LockerLayoutView LAYOUT = new LockerLayoutView(5L, "CAB-TU01", "Tu Nam Viet", List.of(
            new LockerLayoutView.Cell(42L, 3, 3, 0),
            new LockerLayoutView.Cell(40L, 1, 1, 0),
            new LockerLayoutView.Cell(41L, 2, 2, 0)));

    final ObjectMapper objectMapper = new ObjectMapper();
    GatewayDeviceRepository repository;
    LockerMqttService mqtt;
    CabinetLayoutLookup layoutLookup;
    com.huynqb.laundrylocker.iot.repository.BoxAccessLogRepository boxAccessLogRepository;
    GatewayProvisioningService service;

    @BeforeEach
    void setUp() {
        repository = mock(GatewayDeviceRepository.class);
        mqtt = mock(LockerMqttService.class);
        layoutLookup = mock(CabinetLayoutLookup.class);
        boxAccessLogRepository = mock(com.huynqb.laundrylocker.iot.repository.BoxAccessLogRepository.class);
        service = new GatewayProvisioningService(repository, mqtt, layoutLookup, objectMapper, boxAccessLogRepository);
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(mqtt.isConnected()).thenReturn(true);
    }

    GatewayDevice device(Integer availableSlots) {
        GatewayDevice device = new GatewayDevice();
        device.setId(3L);
        device.setMacAddress(MAC);
        device.setAvailableSlots(availableSlots);
        when(repository.findById(3L)).thenReturn(Optional.of(device));
        return device;
    }

    @Test
    void discoveryCreatesDeviceFromPiReport() throws Exception {
        when(repository.findByMacAddress(MAC)).thenReturn(Optional.empty());

        service.onDiscovery(MAC, objectMapper.readTree(LockerMqttServiceTest.PI_DISCOVERY));

        ArgumentCaptor<GatewayDevice> saved = ArgumentCaptor.forClass(GatewayDevice.class);
        verify(repository).save(saved.capture());
        GatewayDevice device = saved.getValue();
        assertEquals(MAC, device.getMacAddress());
        assertEquals("gpio", device.getHardware());
        assertEquals(7, device.getAvailableSlots());
        assertEquals(1, device.getSlaveId());
        assertEquals(1L, device.getReportedLockerId());
        assertNotNull(device.getLastSeenAt());
    }

    @Test
    void discoveryWithMismatchedMacIsIgnored() throws Exception {
        service.onDiscovery("AA:BB:CC:DD:EE:FF", objectMapper.readTree(LockerMqttServiceTest.PI_DISCOVERY));

        verify(repository, never()).save(any());
    }

    @Test
    void assignSendsSetupMatchingContract() throws Exception {
        GatewayDevice device = device(7);
        when(repository.findByLockerId(5L)).thenReturn(Optional.empty());
        when(layoutLookup.layout(5L)).thenReturn(Optional.of(LAYOUT));

        service.assign(3L, new AssignGatewayRequest(5L, null));

        ArgumentCaptor<JsonNode> payload = ArgumentCaptor.forClass(JsonNode.class);
        verify(mqtt).publish(eq("iot/" + MAC + "/command/setup"), payload.capture());
        ObjectNode expected = (ObjectNode) objectMapper.readTree(SETUP_CMD);
        expected.put("commandId", payload.getValue().get("commandId").asText());
        // So trên bản đã tuần tự hoá — đúng thứ Pi nhận (Long/Integer cùng thành số JSON).
        assertEquals(expected, objectMapper.readTree(payload.getValue().toString()));

        assertEquals(5L, device.getLockerId());
        assertEquals("PENDING", device.getSetupStatus());
        assertEquals(payload.getValue().get("commandId").asText(), device.getSetupCommandId());
    }

    @Test
    void assignRejectsLayoutBeyondHardware() {
        device(2);
        when(repository.findByLockerId(5L)).thenReturn(Optional.empty());
        when(layoutLookup.layout(5L)).thenReturn(Optional.of(LAYOUT));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.assign(3L, new AssignGatewayRequest(5L, true)));

        assertEquals("LAYOUT_EXCEEDS_HARDWARE", error.getCode());
        verify(repository, never()).save(any());
    }

    @Test
    void assignRejectsLockerTakenByAnotherDevice() {
        device(7);
        GatewayDevice other = new GatewayDevice();
        other.setId(9L);
        other.setMacAddress("AA:BB:CC:DD:EE:FF");
        when(repository.findByLockerId(5L)).thenReturn(Optional.of(other));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.assign(3L, new AssignGatewayRequest(5L, true)));

        assertEquals("LOCKER_ALREADY_ASSIGNED", error.getCode());
    }

    @Test
    void assignFailsFastWhenBrokerIsDown() throws Exception {
        device(7);
        when(mqtt.isConnected()).thenReturn(false);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.assign(3L, new AssignGatewayRequest(5L, true)));

        assertEquals("MQTT_UNAVAILABLE", error.getCode());
        verify(mqtt, never()).publish(anyString(), any());
    }

    @Test
    void setupResultOnlyCountsForLatestCommand() throws Exception {
        GatewayDevice device = device(7);
        device.setSetupCommandId("s-1");
        device.setSetupStatus("PENDING");
        when(repository.findByMacAddress(MAC)).thenReturn(Optional.of(device));
        String result = """
                {"commandId": "%s", "cabinetId": "5", "lockerId": 5, "status": "COMPLETED",
                 "summary": {"total": 3, "totalOk": 3, "totalFail": 0, "duration": 9}, "lockers": []}""";

        service.onSetupResult(MAC, objectMapper.readTree(result.formatted("old-command")));
        assertEquals("PENDING", device.getSetupStatus());
        assertNull(device.getSetupResult());

        service.onSetupResult(MAC, objectMapper.readTree(result.formatted("s-1")));
        assertEquals("COMPLETED", device.getSetupStatus());
        assertEquals("3/3", device.getSetupProgress());
        assertNotNull(device.getSetupFinishedAt());
    }

    @Test
    void unassignSendsClearSetup() throws Exception {
        GatewayDevice device = device(7);
        device.setLockerId(5L);

        service.unassign(3L);

        ArgumentCaptor<JsonNode> payload = ArgumentCaptor.forClass(JsonNode.class);
        verify(mqtt).publish(eq("iot/" + MAC + "/command/clear-setup"), payload.capture());
        assertEquals("CLEAR_SETUP", payload.getValue().get("action").asText());
        assertNull(device.getLockerId());
        assertEquals("CLEARED", device.getSetupStatus());
    }
    // ─── Nhật ký kết nối bộ điều khiển ───

    @Test
    void discoveryLogsControllerOnlyWithoutFabricatedDisplayRow() throws Exception {
        when(repository.findByMacAddress(MAC)).thenReturn(Optional.empty());

        service.onDiscovery(MAC, objectMapper.readTree(LockerMqttServiceTest.PI_DISCOVERY));

        ArgumentCaptor<com.huynqb.laundrylocker.iot.model.BoxAccessLog> logs =
                ArgumentCaptor.forClass(com.huynqb.laundrylocker.iot.model.BoxAccessLog.class);
        verify(boxAccessLogRepository).save(logs.capture());
        assertEquals("DISCOVERY", logs.getValue().getCredentialType());
        assertEquals("ONLINE", logs.getValue().getResult());
    }

    @Test
    void heartbeatAfterOutageLogsReconnectOnly() {
        GatewayDevice device = device(7);
        device.setLockerId(5L);
        device.setLastSeenAt(java.time.LocalDateTime.now().minusMinutes(10));
        when(repository.findByMacAddress(MAC)).thenReturn(Optional.of(device));

        service.touch(MAC);

        ArgumentCaptor<com.huynqb.laundrylocker.iot.model.BoxAccessLog> logs =
                ArgumentCaptor.forClass(com.huynqb.laundrylocker.iot.model.BoxAccessLog.class);
        verify(boxAccessLogRepository).save(logs.capture());
        assertEquals("DISCOVERY", logs.getValue().getCredentialType());
        assertEquals("ONLINE", logs.getValue().getResult());
    }

    @Test
    void offlineSweepLogsDisconnectOncePerOutage() {
        GatewayDevice stale = device(7);
        stale.setLockerId(5L);
        stale.setLastSeenAt(java.time.LocalDateTime.now().minusMinutes(10));
        when(repository.findAll()).thenReturn(List.of(stale));
        when(boxAccessLogRepository.findFirstByLockerIdAndCredentialTypeInOrderByCreatedAtDescIdDesc(
                eq(5L), any())).thenReturn(Optional.of(connectionLog("ONLINE")));

        assertEquals(1, service.logDisconnectedGateways());

        ArgumentCaptor<com.huynqb.laundrylocker.iot.model.BoxAccessLog> logs =
                ArgumentCaptor.forClass(com.huynqb.laundrylocker.iot.model.BoxAccessLog.class);
        verify(boxAccessLogRepository).save(logs.capture());
        assertEquals("DISCOVERY", logs.getValue().getCredentialType());
        assertEquals("OFFLINE", logs.getValue().getResult());
        assertEquals(5L, logs.getValue().getLockerId());

        // Dòng gần nhất đã là OFFLINE ⇒ lần quét sau không ghi trùng.
        when(boxAccessLogRepository.findFirstByLockerIdAndCredentialTypeInOrderByCreatedAtDescIdDesc(
                eq(5L), any())).thenReturn(Optional.of(connectionLog("OFFLINE")));
        assertEquals(0, service.logDisconnectedGateways());
    }

    @Test
    void offlineSweepIgnoresOnlineOrUnassignedControllers() {
        GatewayDevice online = device(7);
        online.setLockerId(5L);
        online.setLastSeenAt(java.time.LocalDateTime.now().minusSeconds(30));
        GatewayDevice unassigned = new GatewayDevice();
        unassigned.setLastSeenAt(java.time.LocalDateTime.now().minusHours(1));
        when(repository.findAll()).thenReturn(List.of(online, unassigned));

        assertEquals(0, service.logDisconnectedGateways());
        verify(boxAccessLogRepository, never()).save(any());
    }

    /// Giờ máy chủ (LocalDateTime theo múi JVM, UTC trên production) phải in ra theo giờ Việt Nam,
    /// đúng với cột thời gian của bản ghi mà app / web hiển thị — trước đây chữ chậm 7 tiếng.
    @Test
    void logTextShowsVietnamTimeWhateverTheServerZone() {
        assertEquals("15:59:06 06/12/2026", GatewayProvisioningService.displayTime(serverTime("2026-12-06T08:59:06Z")));
        assertEquals("06:30:00 07/12/2026", GatewayProvisioningService.displayTime(serverTime("2026-12-06T23:30:00Z")));
    }

    @Test
    void offlineLogTextUsesVietnamTime() {
        GatewayDevice stale = device(7);
        stale.setLockerId(5L);
        stale.setLastSeenAt(serverTime("2026-12-06T08:59:06Z"));
        when(repository.findAll()).thenReturn(List.of(stale));
        when(boxAccessLogRepository.findFirstByLockerIdAndCredentialTypeInOrderByCreatedAtDescIdDesc(
                eq(5L), any())).thenReturn(Optional.of(connectionLog("ONLINE")));

        assertEquals(1, service.logDisconnectedGateways());

        ArgumentCaptor<com.huynqb.laundrylocker.iot.model.BoxAccessLog> logs =
                ArgumentCaptor.forClass(com.huynqb.laundrylocker.iot.model.BoxAccessLog.class);
        verify(boxAccessLogRepository).save(logs.capture());
        String message = logs.getValue().getMessage();
        assertTrue(message.endsWith("thấy lần cuối lúc 15:59:06 06/12/2026"), message);
    }

    private static java.time.LocalDateTime serverTime(String instant) {
        return java.time.LocalDateTime.ofInstant(java.time.Instant.parse(instant), java.time.ZoneId.systemDefault());
    }

    private static com.huynqb.laundrylocker.iot.model.BoxAccessLog connectionLog(String result) {
        com.huynqb.laundrylocker.iot.model.BoxAccessLog entry = new com.huynqb.laundrylocker.iot.model.BoxAccessLog();
        entry.setLockerId(5L);
        entry.setCredentialType("DISCOVERY");
        entry.setResult(result);
        return entry;
    }

    @Test
    void ensureDemoGatewayCreatesOnlineSimulationControllerAndAvoidsDuplicateOnlineLogs() {
        when(repository.findByLockerId(30L)).thenReturn(Optional.empty());
        when(repository.findByMacAddress("02:4C:4B:00:00:1E")).thenReturn(Optional.empty());
        when(boxAccessLogRepository.findFirstByLockerIdAndCredentialTypeInOrderByCreatedAtDescIdDesc(eq(30L), any()))
                .thenReturn(Optional.empty());

        var created = service.ensureDemoGateway(30L, 8);

        assertNotNull(created);
        assertEquals("02:4C:4B:00:00:1E", created.macAddress());
        assertEquals("simulation", created.hardware());
        assertEquals(30L, created.lockerId());
        assertTrue(created.online());
        assertEquals("COMPLETED", created.setupStatus());
        verify(boxAccessLogRepository).save(any());
    }

    @Test
    void ensureDemoGatewayNeverOverwritesRealController() {
        GatewayDevice real = device(7);
        real.setHardware("gpio");
        real.setLockerId(7L);
        real.setLastSeenAt(java.time.LocalDateTime.now().minusMinutes(10));
        when(repository.findByLockerId(7L)).thenReturn(Optional.of(real));

        var response = service.ensureDemoGateway(7L, 7);

        assertNotNull(response);
        assertEquals(MAC, response.macAddress());
        assertEquals(false, response.online());
        verify(repository, never()).save(any());
    }

    @Test
    void discoveryAutoBindsVirtualSimulationGateway() throws Exception {
        String virtualMac = "02:4C:4B:00:00:1E";
        when(repository.findByMacAddress(virtualMac)).thenReturn(Optional.empty());
        when(repository.findByLockerId(30L)).thenReturn(Optional.empty());

        service.onDiscovery(virtualMac, objectMapper.readTree("""
                {"macAddress": "02:4C:4B:00:00:1E", "firmwareVersion": "tu-ao-kiosk-thu",
                 "hardware": "simulation", "lockerId": 30,
                 "slaves": [{"slaveId": 1, "availableSlots": 8}]}"""));

        ArgumentCaptor<GatewayDevice> saved = ArgumentCaptor.forClass(GatewayDevice.class);
        verify(repository).save(saved.capture());
        assertEquals(30L, saved.getValue().getLockerId());
        assertEquals("COMPLETED", saved.getValue().getSetupStatus());
    }

    @Test
    void assignRealGatewayReplacesVirtualSimulationGateway() throws Exception {
        GatewayDevice real = device(7);
        real.setHardware("gpio");
        GatewayDevice sim = new GatewayDevice();
        sim.setId(99L);
        sim.setMacAddress("02:4C:4B:00:00:05");
        sim.setHardware("simulation");
        sim.setLockerId(5L);
        when(repository.findByLockerId(5L)).thenReturn(Optional.of(sim));
        when(layoutLookup.layout(5L)).thenReturn(Optional.of(LAYOUT));

        service.assign(3L, new AssignGatewayRequest(5L, false));

        assertNull(sim.getLockerId());
        assertEquals("CLEARED", sim.getSetupStatus());
        assertEquals(5L, real.getLockerId());
        verify(repository).flush();
    }
}
