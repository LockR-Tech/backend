package com.huynqb.laundrylocker.iot.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.iot.client.LockerClient;
import com.huynqb.laundrylocker.iot.dto.LockerView;
import com.huynqb.laundrylocker.iot.repository.BoxAccessLogRepository;
import com.huynqb.laundrylocker.iot.settings.TestIotRules;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import javax.crypto.Cipher;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.MGF1ParameterSpec;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/// Wi-Fi + màn kiosk của tủ từ admin web: phân quyền, kiểm tra đầu vào, payload MQTT (khớp
/// `iot/tests/test_wifi_kiosk_remote.py`), mật khẩu mã hoá, nhật ký không chứa mật khẩu.
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CabinetNetworkServiceTest {

    static final long LOCKER = 7L, TECH = 42L;

    @Mock LockerMqttService mqtt;
    @Mock LockerClient lockerClient;
    @Mock CabinetControlLogService logs;
    @Mock CabinetLayoutLookup layoutLookup;
    @Mock BoxAccessLogRepository accessLogs;
    final ObjectMapper objectMapper = new ObjectMapper();
    final CabinetNetworkCache cache = new CabinetNetworkCache();
    CabinetNetworkService service;
    KeyPair keys;

    @BeforeEach
    void setUp() throws Exception {
        CabinetControlService control = new CabinetControlService(mqtt, lockerClient, TestIotRules.of(Map.of()),
                logs, layoutLookup, accessLogs);
        service = new CabinetNetworkService(control, mqtt, logs, cache, objectMapper);
        when(lockerClient.holdsActiveReport(anyLong(), anyLong())).thenReturn(ApiResponse.ok(false));
        when(lockerClient.lockers(List.of(LOCKER))).thenReturn(
                ApiResponse.ok(List.of(new LockerView(LOCKER, "CAB-TU01", "Tủ thật", TECH))));
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        keys = gen.generateKeyPair();
    }

    private CompletableFuture<JsonNode> piResult(String json) {
        try {
            return CompletableFuture.completedFuture(objectMapper.readTree(json));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String statusResult() {
        String key = Base64.getEncoder().encodeToString(keys.getPublic().getEncoded());
        return """
                {"commandId": "c", "status": "SUCCESS", "action": "status",
                 "result": {"current": {"connected": true, "ssid": "TH HOUSE P1", "signal": 72},
                            "saved": [], "visible": [], "publicKey": "%s"}}""".formatted(key);
    }

    private String decrypt(String token) throws Exception {
        Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPPadding");
        cipher.init(Cipher.DECRYPT_MODE, keys.getPrivate(), new OAEPParameterSpec("SHA-256", "MGF1",
                MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT));
        return new String(cipher.doFinal(Base64.getDecoder().decode(token)), StandardCharsets.UTF_8);
    }

    @Test
    void technicianSeesLiveAndLastReportWithoutPublicKey() throws Exception {
        when(mqtt.sendWifiCommandAsync(eq(LOCKER), any())).thenReturn(piResult(statusResult()));
        cache.record(LOCKER, objectMapper.readTree("{\"ssid\": \"TH HOUSE P1\", \"signal\": 70}"));

        Map<String, Object> r = service.network(LOCKER, TECH, "LOCKER_TECHNICIAN");

        @SuppressWarnings("unchecked") Map<String, Object> live = (Map<String, Object>) r.get("live");
        assertEquals(true, live.get("accepted"));
        JsonNode result = (JsonNode) live.get("result");
        assertEquals("TH HOUSE P1", result.path("result").path("current").path("ssid").asText());
        assertFalse(result.path("result").has("publicKey"));
        @SuppressWarnings("unchecked") Map<String, Object> last = (Map<String, Object>) r.get("lastReport");
        assertEquals(70, ((JsonNode) last.get("network")).get("signal").asInt());
        ArgumentCaptor<ObjectNode> sent = ArgumentCaptor.forClass(ObjectNode.class);
        verify(mqtt).sendWifiCommandAsync(eq(LOCKER), sent.capture());
        assertEquals("status", sent.getValue().get("action").asText());
    }

    @Test
    void onlyAdminChangesWifiOrKiosk() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.wifi(LOCKER, "switch", Map.of("name", "A"), TECH, "LOCKER_TECHNICIAN"));
        assertEquals("CABINET_ADMIN_ONLY", ex.getCode());
        ex = assertThrows(BusinessException.class,
                () -> service.kiosk(LOCKER, Map.of("mode", "status"), TECH, "LOCKER_TECHNICIAN"));
        assertEquals("CABINET_ADMIN_ONLY", ex.getCode());
        verifyNoInteractions(mqtt);
    }

    @Test
    void switchSendsNameAndIsLogged() {
        when(mqtt.sendWifiCommandAsync(eq(LOCKER), any())).thenReturn(piResult(
                "{\"status\": \"SUCCESS\", \"action\": \"switch\", \"result\": {\"switching\": true}}"));
        Map<String, Object> r = service.wifi(LOCKER, "switch", Map.of("name", "FPTU_Library"), 1L, "ADMIN");
        assertEquals(true, r.get("accepted"));
        ArgumentCaptor<ObjectNode> sent = ArgumentCaptor.forClass(ObjectNode.class);
        verify(mqtt).sendWifiCommandAsync(eq(LOCKER), sent.capture());
        assertEquals("{\"action\":\"switch\",\"name\":\"FPTU_Library\"}", sent.getValue().toString());
        verify(logs).recordWeb(eq(LOCKER), eq(1L), eq("WIFI_SWITCH"), isNull(), isNull(), isNull(), eq("SUCCESS"),
                contains("FPTU_Library"));
    }

    @Test
    void addEncryptsPasswordWithCabinetKeyAndNeverLogsIt() throws Exception {
        when(mqtt.sendWifiCommandAsync(eq(LOCKER), any())).thenAnswer(inv -> {
            ObjectNode body = inv.getArgument(1);
            return "status".equals(body.get("action").asText())
                    ? piResult(statusResult())
                    : piResult("{\"status\": \"SUCCESS\", \"action\": \"add\", \"result\": {\"saved\": true}}");
        });
        service.wifi(LOCKER, "add", Map.of("ssid", "Phong lab", "password", "matkhau123", "priority", 30), 1L, "ADMIN");

        ArgumentCaptor<ObjectNode> sent = ArgumentCaptor.forClass(ObjectNode.class);
        verify(mqtt, times(2)).sendWifiCommandAsync(eq(LOCKER), sent.capture());
        ObjectNode add = sent.getAllValues().get(1);
        assertEquals("Phong lab", add.get("ssid").asText());
        assertEquals(30, add.get("priority").asInt());
        assertFalse(add.has("password"));
        assertFalse(add.toString().contains("matkhau123"));
        assertEquals("matkhau123", decrypt(add.get("passwordEnc").asText()));
        ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
        verify(logs).recordWeb(eq(LOCKER), eq(1L), eq("WIFI_ADD"), isNull(), isNull(), isNull(), any(), message.capture());
        assertFalse(message.getValue().contains("matkhau123"));
    }

    @Test
    void addRefusesWhenCabinetHasNoKey() {
        when(mqtt.sendWifiCommandAsync(eq(LOCKER), any())).thenReturn(piResult(
                "{\"status\": \"SUCCESS\", \"action\": \"status\", \"result\": {\"saved\": []}}"));
        BusinessException ex = assertThrows(BusinessException.class, () -> service.wifi(LOCKER, "add",
                Map.of("ssid", "X", "password", "matkhau123"), 1L, "ADMIN"));
        assertEquals("WIFI_KEY_MISSING", ex.getCode());
    }

    @Test
    void invalidWifiInputIsRejectedBeforeSending() {
        record Case(String action, Map<String, Object> body, String code) {
        }
        for (Case c : List.of(
                new Case("reboot", Map.of(), "WIFI_ACTION_INVALID"),
                new Case("switch", Map.of(), "WIFI_NAME_REQUIRED"),
                new Case("add", Map.of("ssid", ""), "WIFI_SSID_INVALID"),
                new Case("add", Map.of("ssid", "A", "password", "short"), "WIFI_PASSWORD_INVALID"),
                new Case("priority", Map.of("name", "A", "priority", 5000), "WIFI_PRIORITY_INVALID"),
                new Case("auto", Map.of("tatCa", true), "WIFI_AUTO_INVALID"),
                new Case("auto", Map.of(), "WIFI_AUTO_INVALID"))) {
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> service.wifi(LOCKER, c.action(), c.body(), 1L, "ADMIN"), c.toString());
            assertEquals(c.code(), ex.getCode(), c.toString());
        }
        verifyNoInteractions(mqtt);
    }

    @Test
    void autoSendsOnlyKnownSettings() {
        when(mqtt.sendWifiCommandAsync(eq(LOCKER), any())).thenReturn(piResult("{\"status\": \"SUCCESS\"}"));
        service.wifi(LOCKER, "auto", Map.of("enabled", true, "marginPercent", 25), 1L, "ADMIN");
        ArgumentCaptor<ObjectNode> sent = ArgumentCaptor.forClass(ObjectNode.class);
        verify(mqtt).sendWifiCommandAsync(eq(LOCKER), sent.capture());
        assertTrue(sent.getValue().get("auto").get("enabled").asBoolean());
        assertEquals(25, sent.getValue().get("auto").get("marginPercent").asInt());
    }

    @Test
    void kioskModeAndActionsAreValidatedSentAndLogged() {
        when(mqtt.sendKioskCommandAsync(eq(LOCKER), any())).thenReturn(piResult(
                "{\"status\": \"SUCCESS\", \"kiosk\": {\"mode\": \"maintenance\"}}"));
        service.kiosk(LOCKER, Map.of("mode", "maintenance", "message", "Bảo trì 30 phút"), 1L, "ADMIN");
        service.kiosk(LOCKER, Map.of("action", "lang", "lang", "en"), 1L, "ADMIN");
        ArgumentCaptor<ObjectNode> sent = ArgumentCaptor.forClass(ObjectNode.class);
        verify(mqtt, times(2)).sendKioskCommandAsync(eq(LOCKER), sent.capture());
        assertEquals("{\"mode\":\"maintenance\",\"message\":\"Bảo trì 30 phút\"}", sent.getAllValues().get(0).toString());
        assertEquals("{\"action\":\"lang\",\"lang\":\"en\"}", sent.getAllValues().get(1).toString());
        verify(logs).recordWeb(eq(LOCKER), eq(1L), eq("KIOSK_MAINTENANCE"), isNull(), isNull(), isNull(),
                eq("SUCCESS"), contains("Bảo trì 30 phút"));
        verify(logs).recordWeb(eq(LOCKER), eq(1L), eq("KIOSK_LANG"), isNull(), isNull(), isNull(), eq("SUCCESS"), any());

        for (Map<String, Object> bad : List.<Map<String, Object>>of(Map.of(), Map.of("mode", "x"),
                Map.of("action", "off"), Map.of("action", "lang", "lang", "fr"),
                Map.of("mode", "status", "message", "x".repeat(201)))) {
            assertThrows(BusinessException.class, () -> service.kiosk(LOCKER, bad, 1L, "ADMIN"), bad.toString());
        }
    }
}
