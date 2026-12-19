package com.huynqb.laundrylocker.iot.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.huynqb.laundrylocker.iot.dto.BoxStatusUpdateRequest;
import com.huynqb.laundrylocker.iot.dto.DeviceStatusRequest;
import com.huynqb.laundrylocker.iot.model.GatewayDevice;
import com.huynqb.laundrylocker.iot.repository.GatewayDeviceRepository;
import com.huynqb.laundrylocker.iot.settings.IotRules;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.paho.mqttv5.client.MqttClient;
import org.eclipse.paho.mqttv5.client.MqttConnectionOptions;
import org.eclipse.paho.mqttv5.client.persist.MemoryPersistence;
import org.eclipse.paho.mqttv5.common.MqttException;
import org.eclipse.paho.mqttv5.common.MqttMessage;
import org.eclipse.paho.mqttv5.common.packet.MqttProperties;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/// Cầu MQTT tới tủ. Hợp đồng topic/payload: docs/01-overview/mqtt-contract.md (ADR-0008).
/// Đổi payload ở đây ⇒ sửa `LockerMqttServiceTest` và `iot/tests/test_mqtt_contract.py`.
@Slf4j
@Service
@RequiredArgsConstructor
public class LockerMqttService {

    /// `cabinet/+/command/+/result` gồm cả `…/open/result` lẫn `…/restart/result`.
    static final String[] SUBSCRIPTIONS = {
            "cabinet/+/command/+/result",
            "cabinet/+/heartbeat",
            "cabinet/+/locker/+/status",
            "cabinet/+/event/control",
            "iot/+/discovery/result",
            "iot/+/setup/progress",
            "iot/+/setup/result",
    };

    @Value("${mqtt.broker-url:tcp://broker.hivemq.com:1883}")
    private String brokerUrl;

    @Value("${mqtt.client-id:laundry-iot-service}")
    private String clientId;

    /// Broker riêng (SEC-04): tài khoản `iot-service`. Để trống = broker không xác thực.
    @Value("${mqtt.username:}")
    private String username;

    @Value("${mqtt.password:}")
    private String password;

    private final ObjectMapper objectMapper;
    private final ApplicationContext applicationContext;
    /// Thời gian cửa mở (`timeout` gửi xuống tủ) và thời gian chờ phản hồi do admin cấu hình (ADR-0005).
    private final IotRules rules;
    /// `slotIndex = boxNumber − 1` tra từ sơ đồ tủ của locker-service.
    private final CabinetLayoutLookup layoutLookup;
    /// Trạng thái cửa / kết quả lệnh / heartbeat chỉ nhận từ bộ điều khiển đã gán cho tủ (khớp MAC).
    private final CabinetControllerGuard controllerGuard;
    private MqttClient client;
    private final ConcurrentHashMap<String, CompletableFuture<JsonNode>> pendingCommands = new ConcurrentHashMap<>();
    /// Mã lệnh iot-service đã gửi (kèm lúc gửi), giữ ít phút để nhận ra cả kết quả đến muộn của chính lệnh đó.
    private final ConcurrentHashMap<String, Long> ownCommands = new ConcurrentHashMap<>();
    /// Lần gần nhất nhận heartbeat từ bộ điều khiển ngoài (không phải iot-demo-sync), theo lockerId.
    private final ConcurrentHashMap<Long, Long> externalHeartbeatAt = new ConcurrentHashMap<>();
    static final long DEMO_COMMAND_FALLBACK_MS = 1500;
    static final long DEMO_DOOR_CLOSE_SECONDS = 4;
    /// Bộ điều khiển thật hay ảo (Pi `main.py`, kể cả trạm thử kiosk ảo chạy bằng MAC ảo của tủ demo) gửi
    /// heartbeat mỗi 60 s và máy chủ coi tủ còn kết nối trong 150 s
    /// ([GatewayProvisioningService#ONLINE_WINDOW_SECONDS]): có heartbeat của bộ điều khiển đã gán trong
    /// khoảng này nghĩa là đang có bộ điều khiển chạy thật, iot-service không trả lời lệnh hay gửi heartbeat
    /// giả thay nó.
    static final long EXTERNAL_CONTROLLER_WINDOW_SECONDS = GatewayProvisioningService.ONLINE_WINDOW_SECONDS;
    /// Trạng thái cửa, heartbeat, bản tin cấp phát có thể gọi Feign/DB — xử lý ngoài luồng
    /// callback của Paho để không làm chậm kết quả mở ô đang có người đứng chờ ở tủ.
    private final ExecutorService inbound = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "mqtt-inbound");
        thread.setDaemon(true);
        return thread;
    });

    /// Lần kết nối đầu hỏng (broker chưa lên) thì Paho không tự thử lại — tự lên lịch thử.
    private final ScheduledExecutorService connector = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "mqtt-connect");
        thread.setDaemon(true);
        return thread;
    });
    static final long CONNECT_RETRY_SECONDS = 15;

    @PostConstruct
    public void init() {
        try {
            client = new MqttClient(brokerUrl, clientId + "-" + System.nanoTime(), new MemoryPersistence());
            MqttConnectionOptions options = new MqttConnectionOptions();
            options.setAutomaticReconnect(true);
            options.setCleanStart(true);
            if (StringUtils.hasText(username)) {
                options.setUserName(username);
                options.setPassword(password.getBytes(StandardCharsets.UTF_8));
            }

            // Paho mqttv5 1.2.5: subscribe(...) với IMqttMessageListener bị bug đệ quy vô hạn
            // (StackOverflowError), nên phải nhận message qua setCallback toàn cục.
            client.setCallback(new org.eclipse.paho.mqttv5.client.MqttCallback() {
                @Override
                public void disconnected(org.eclipse.paho.mqttv5.client.MqttDisconnectResponse disconnectResponse) {
                    log.warn("MQTT disconnected: {}", disconnectResponse.getReasonString());
                }

                @Override
                public void mqttErrorOccurred(MqttException exception) {
                    log.warn("MQTT error: {}", exception.getMessage());
                }

                @Override
                public void deliveryComplete(org.eclipse.paho.mqttv5.client.IMqttToken token) {
                }

                @Override
                public void connectComplete(boolean reconnect, String serverURI) {
                    log.info("MQTT connected (reconnect={}) to {}", reconnect, serverURI);
                    if (reconnect) {
                        // Clean start: broker quên subscription khi mất kết nối.
                        subscribeAll();
                    }
                }

                @Override
                public void authPacketArrived(int reasonCode, MqttProperties properties) {
                }

                @Override
                public void messageArrived(String topic, MqttMessage message) {
                    handleMessage(topic, new String(message.getPayload(), StandardCharsets.UTF_8));
                }
            });

            connectOrRetry(options);
        } catch (MqttException e) {
            log.error("Failed to create MQTT client for {}", brokerUrl, e);
        }
    }

    private void connectOrRetry(MqttConnectionOptions options) {
        try {
            client.connect(options);
            log.info("Connected to MQTT Broker: {}", brokerUrl);
            subscribeAll();
        } catch (MqttException e) {
            log.error("MQTT connect to {} failed ({}) — retry in {} s", brokerUrl, e.getMessage(), CONNECT_RETRY_SECONDS);
            connector.schedule(() -> connectOrRetry(options), CONNECT_RETRY_SECONDS, TimeUnit.SECONDS);
        }
    }

    private void subscribeAll() {
        try {
            int[] qos = new int[SUBSCRIPTIONS.length];
            java.util.Arrays.fill(qos, 1);
            client.subscribe(SUBSCRIPTIONS, qos);
            log.info("Subscribed to MQTT topics: {}", String.join(", ", SUBSCRIPTIONS));
        } catch (MqttException e) {
            log.error("MQTT subscribe failed: {}", e.getMessage());
        }
    }

    @PreDestroy
    public void cleanup() {
        connector.shutdownNow();
        inbound.shutdownNow();
        if (client != null && client.isConnected()) {
            try {
                client.disconnect();
            } catch (MqttException e) {
                log.warn("Error disconnecting MQTT client", e);
            }
        }
    }

    public boolean isConnected() {
        return client != null && client.isConnected();
    }

    /// Kết quả lệnh (có người đang chờ) xử lý ngay trên luồng callback; phần còn lại
    /// đẩy sang `inbound`.
    void handleMessage(String topic, String payload) {
        try {
            log.debug("Received message on {}: {}", topic, payload);
            JsonNode data = objectMapper.readTree(payload);
            if (topic.startsWith("cabinet/") && topic.endsWith("/result")) {
                // Kết quả từ bộ điều khiển khác (VD máy giả lập trả lời thay tủ) không được hoàn tất lệnh:
                // nếu không, "mở thành công" giả có thể tới trước kết quả thật của Pi.
                if (!fromAssignedController(topic, data)) {
                    return;
                }
                boolean own = completeCommand(data);
                if (!own && !"ACCEPTED".equalsIgnoreCase(text(data, "status"))) {
                    inbound.execute(() -> onCommandResult(topic, data));
                }
            } else {
                inbound.execute(() -> route(topic, data));
            }
        } catch (Exception e) {
            log.error("Error parsing MQTT message on topic {}: {}", topic, e.getMessage());
        }
    }

    private void onCommandResult(String topic, JsonNode data) {
        try {
            String[] segments = topic.split("/");
            if (segments.length >= 5 && "cabinet".equals(segments[0]) && "command".equals(segments[2]) && "result".equals(segments[4])) {
                Long lockerId = parseLongOrNull(segments[1]);
                String action = segments[3];
                if ("open".equalsIgnoreCase(action) || "close".equalsIgnoreCase(action)) {
                    Long boxId = data.hasNonNull("boxId") ? data.get("boxId").asLong() : null;
                    if (boxId == null && data.hasNonNull("slotIndex") && lockerId != null) {
                        boxId = layoutLookup.boxIdAt(lockerId, data.get("slotIndex").asInt()).orElse(null);
                    }
                    String status = text(data, "status");
                    String hwState = text(data, "hwState");
                    String errMsg = text(data, "errorMessage");
                    boolean success = "SUCCESS".equalsIgnoreCase(status);

                    String result = success ? ("open".equalsIgnoreCase(action) ? "OPEN" : "CLOSED") : "FAILED";
                    String desc;
                    if (success) {
                        desc = "open".equalsIgnoreCase(action)
                                ? "Nắp trượt ô tủ đã mở thành công đón kiện hàng từ Drone"
                                : "Nắp trượt ô tủ đã đóng và khoá an toàn sau khi Drone giao hàng";
                    } else {
                        String verb = "open".equalsIgnoreCase(action) ? "mở" : "đóng";
                        // Pi ghi "Hardware error: <MÃ>" bằng tiếng Anh ⇒ đổi phần đầu sang tiếng Việt, giữ mã.
                        String reason = errMsg == null ? status
                                : errMsg.replaceFirst("(?i)^Hardware error:\\s*", "lỗi phần cứng ");
                        desc = "Lệnh " + verb + " nắp ô tủ thất bại: " + reason;
                    }

                    applicationContext.getBean(IotService.class).logExternalAccess(
                            boxId, lockerId, null, null, "DRONE", result, desc);

                    if (boxId != null && hwState != null) {
                        applicationContext.getBean(IotService.class).updateBoxStatus(
                                new BoxStatusUpdateRequest(boxId, hwState, lockerId));
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Error processing locker command result log: {}", e.getMessage());
        }
    }

    /// Kết quả của một lệnh iot-service tự gửi (mở/đóng ô cho người dùng, kiosk, KTV, admin) — `true` thì log truy cập đã
    /// được nơi gửi ghi, không ghi lại thành "nắp trượt drone".
    private boolean completeCommand(JsonNode data) {
        String commandId = text(data, "commandId");
        if (commandId == null) {
            return false;
        }
        boolean own = ownCommands.containsKey(commandId);
        CompletableFuture<JsonNode> future = pendingCommands.remove(commandId);
        if (future != null) {
            future.complete(data);
        }
        return own || future != null;
    }

    void route(String topic, JsonNode data) {
        try {
            String[] segments = topic.split("/");
            if (segments.length == 3 && "cabinet".equals(segments[0]) && "heartbeat".equals(segments[2])) {
                onHeartbeat(topic, segments[1], data);
            } else if (segments.length == 5 && "cabinet".equals(segments[0])
                    && "locker".equals(segments[2]) && "status".equals(segments[4])) {
                if (fromAssignedController(topic, data)) {
                    onBoxStatus(parseLongOrNull(segments[1]), data);
                }
            } else if (segments.length == 4 && "cabinet".equals(segments[0])
                    && "event".equals(segments[2]) && "control".equals(segments[3])) {
                onControlEvent(parseLongOrNull(segments[1]), data);
            } else if (segments.length == 4 && "iot".equals(segments[0])) {
                GatewayProvisioningService provisioning = applicationContext.getBean(GatewayProvisioningService.class);
                String kind = segments[2] + "/" + segments[3];
                switch (kind) {
                    case "discovery/result" -> provisioning.onDiscovery(segments[1], data);
                    case "setup/progress" -> provisioning.onSetupProgress(segments[1], data);
                    case "setup/result" -> provisioning.onSetupResult(segments[1], data);
                    default -> log.debug("Unhandled MQTT topic {}", topic);
                }
            }
        } catch (Exception e) {
            log.error("Error handling MQTT message on topic {}: {}", topic, e.getMessage());
        }
    }

    /// `cabinet/{lockerId}/event/control` — luôn ghi nhật ký điều khiển tủ; mở ô bằng mã Bluetooth theo đơn
    /// (`BOX_OPEN_BLE` kèm `nonce`) thì chuyển tiếp trạng thái đơn (F3-G11). Lỗi ghi nhật ký không chặn bước
    /// sau; sự kiện lặp bị bỏ qua ở cả hai chỗ.
    private void onControlEvent(Long lockerId, JsonNode data) {
        try {
            applicationContext.getBean(CabinetControlLogService.class).recordFromCabinet(lockerId, data);
        } catch (Exception e) {
            log.error("Could not record cabinet control event from locker {}: {}", lockerId, e.getMessage());
        }
        if (BleOrderService.ACTION_BOX_OPEN_BLE.equalsIgnoreCase(text(data, "action"))) {
            applicationContext.getBean(BleOrderService.class).onCabinetEvent(lockerId, data);
        }
    }

    /// `cabinet/{lockerId}/heartbeat` — thiết bị định danh bằng MAC trong payload; bản cũ/giả lập
    /// không có MAC thì lấy đoạn `{lockerId}` của topic. Tủ đã gán bộ điều khiển thì heartbeat của nguồn
    /// khác không giữ tủ "Hoạt động" (thiết bị có MAC vẫn được ghi nhận là còn sống).
    private void onHeartbeat(String topic, String topicLockerId, JsonNode data) {
        String mac = text(data, "macAddress");
        if (!fromAssignedController(topic, data)) {
            if (mac != null) {
                applicationContext.getBean(GatewayProvisioningService.class).touch(mac);
            }
            return;
        }
        String deviceId = mac != null ? mac : topicLockerId;
        Long parsedLockerId = parseLongOrNull(topicLockerId);
        if (parsedLockerId != null && !"iot-demo-sync".equals(text(data, "source"))) {
            externalHeartbeatAt.put(parsedLockerId, System.currentTimeMillis());
        }
        String status = data.hasNonNull("status") ? data.get("status").asText() : "ONLINE";
        applicationContext.getBean(IotService.class)
                .updateStatus(new DeviceStatusRequest(deviceId, parsedLockerId, status));
        if (mac != null) {
            applicationContext.getBean(GatewayProvisioningService.class).touch(mac);
        }
        // Wi-Fi đang dùng (Pi có NetworkManager) — admin web xem cả khi tủ vừa mất kết nối.
        if (data.hasNonNull("network")) {
            CabinetNetworkCache networks = applicationContext.getBean(CabinetNetworkCache.class);
            if (networks != null) {
                networks.record(parsedLockerId, data.get("network"));
            }
        }
    }

    boolean hasRecentExternalHeartbeat(Long lockerId, long withinSeconds) {
        Long at = lockerId == null ? null : externalHeartbeatAt.get(lockerId);
        return at != null && (System.currentTimeMillis() - at) < withinSeconds * 1000L;
    }

    /// `cabinet/{lockerId}/locker/{slotIndex}/status` — ưu tiên `boxId` trong payload; Pi không
    /// biết boxId thì tra ô có `boxNumber = slotIndex + 1` trong tủ.
    private void onBoxStatus(Long lockerId, JsonNode data) {
        Long boxId = data.hasNonNull("boxId") ? data.get("boxId").asLong() : null;
        if (boxId == null && data.hasNonNull("slotIndex")) {
            boxId = layoutLookup.boxIdAt(lockerId, data.get("slotIndex").asInt()).orElse(null);
        }
        if (boxId == null) {
            log.warn("Box status from locker {} ignored: cannot resolve box ({})", lockerId, data);
            return;
        }
        String hwState = data.hasNonNull("hwState") ? data.get("hwState").asText() : "UNKNOWN";
        applicationContext.getBean(IotService.class)
                .updateBoxStatus(new BoxStatusUpdateRequest(boxId, hwState, lockerId));
    }

    /// `cabinet/{lockerId}/…` — bản tin có MAC của bộ điều khiển admin đã gán cho tủ (hoặc tủ chưa gán ai).
    private boolean fromAssignedController(String topic, JsonNode data) {
        String[] segments = topic.split("/");
        Long lockerId = segments.length > 1 ? parseLongOrNull(segments[1]) : null;
        return controllerGuard.accepts(lockerId, text(data, "macAddress"), topic);
    }

    private static Long parseLongOrNull(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String text(JsonNode data, String field) {
        return data.hasNonNull(field) ? data.get(field).asText() : null;
    }

    /// Gửi một bản tin QoS 1. Ném lỗi nếu chưa kết nối broker — người gọi quyết định xử lý.
    public void publish(String topic, JsonNode payload) throws MqttException {
        if (!isConnected()) {
            throw new IllegalStateException("MQTT client not connected");
        }
        MqttMessage message = new MqttMessage(payload.toString().getBytes(StandardCharsets.UTF_8));
        message.setQos(1);
        client.publish(topic, message);
    }

    /// Booking → IoT sync (GAP 1): fire-and-forget notify the cabinet that a box's
    /// lifecycle state changed (RESERVED/OCCUPIED/AVAILABLE/FAULT). Unlike the open
    /// command this expects no hardware reply, so it never blocks the order flow and
    /// swallows any broker error (returns false instead of throwing).
    public boolean publishBoxStateSync(Long lockerId, Long boxId, String state, Long orderId) {
        if (client == null || !client.isConnected()) {
            log.warn("Skip box-state sync for locker {} box {}: MQTT client not connected", lockerId, boxId);
            return false;
        }
        try {
            ObjectNode payload = objectMapper.createObjectNode();
            payload.put("boxId", boxId);
            payload.put("state", state);
            if (orderId != null) {
                payload.put("orderId", orderId);
            }
            String topic = "cabinet/" + lockerId + "/command/sync";
            publish(topic, payload);
            log.info("Published box-state sync (box {} -> {}) to {}", boxId, state, topic);
            return true;
        } catch (Exception ex) {
            log.warn("MQTT box-state sync failed for locker {} box {}: {}", lockerId, boxId, ex.getMessage());
            return false;
        }
    }

    /// Lệnh mở gửi cả `boxId` lẫn `slotIndex` (ADR-0008). `box_id` giữ cho giả lập cũ.
    ObjectNode openCommandPayload(String commandId, Long lockerId, Long boxId) {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("commandId", commandId);
        payload.put("boxId", boxId);
        payload.put("box_id", boxId);
        layoutLookup.slotIndexOf(lockerId, boxId).ifPresentOrElse(
                slot -> payload.put("slotIndex", slot),
                () -> log.warn("No slotIndex for locker {} box {} — cabinet must map boxId itself", lockerId, boxId));
        payload.put("action", "OPEN");
        payload.put("timeout", rules.doorOpenTimeoutSeconds());
        return payload;
    }

    public CompletableFuture<JsonNode> sendUnlockCommandAsync(Long lockerId, Long boxId) {
        String commandId = UUID.randomUUID().toString();
        return sendCommandAsync(lockerId, "open", commandId, openCommandPayload(commandId, lockerId, boxId));
    }

    /// Lệnh khởi động lại tiến trình điều khiển của tủ (mqtt-contract.md § 2.1). Pi trả
    /// `cabinet/{lockerId}/command/restart/result` `{commandId, status: ACCEPTED|FAILED, errorMessage?}` rồi
    /// mới thoát để systemd chạy lại `lockr-controller`; không khởi động lại cả máy.
    ObjectNode restartCommandPayload(String commandId) {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("commandId", commandId);
        payload.put("action", "RESTART");
        return payload;
    }

    public CompletableFuture<JsonNode> sendRestartCommandAsync(Long lockerId) {
        String commandId = UUID.randomUUID().toString();
        return sendCommandAsync(lockerId, "restart", commandId, restartCommandPayload(commandId));
    }

    // ─── Điều khiển nắp/thanh trượt từ admin web (ADMIN + KTV tủ) — mqtt-contract.md § 2.3 ───
    // Pi trả `…/{lid|lid-jog|lid-tune|panel}/result` {commandId, status, ...}. Lệnh chạy nắp
    // trả ACCEPTED ngay (không chờ động cơ xong); trang web poll `panel` để xem trạng thái.

    /// action: open | close | home | stop (một trục nắp cụ thể).
    public CompletableFuture<JsonNode> sendLidCommandAsync(Long lockerId, int axis, String action) {
        String commandId = UUID.randomUUID().toString();
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("commandId", commandId);
        payload.put("axis", axis);
        payload.put("action", action);
        return sendCommandAsync(lockerId, "lid", commandId, payload);
    }

    /// Chạy nắp `revolutions` vòng theo `direction` (open/close) — hiệu chỉnh tay.
    public CompletableFuture<JsonNode> sendLidJogAsync(Long lockerId, int axis, double revolutions, String direction) {
        String commandId = UUID.randomUUID().toString();
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("commandId", commandId);
        payload.put("axis", axis);
        payload.put("revolutions", revolutions);
        payload.put("direction", direction);
        return sendCommandAsync(lockerId, "lid-jog", commandId, payload);
    }

    /// Chỉnh thông số nắp (rps, pulse_us, steps_per_rev…). `changes` chỉ gồm khoá hợp lệ.
    public CompletableFuture<JsonNode> sendLidTuneAsync(Long lockerId, int axis, java.util.Map<String, Object> changes) {
        String commandId = UUID.randomUUID().toString();
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("commandId", commandId);
        payload.put("axis", axis);
        payload.set("changes", objectMapper.valueToTree(changes == null ? java.util.Map.of() : changes));
        return sendCommandAsync(lockerId, "lid-tune", commandId, payload);
    }

    /// Truy vấn trạng thái các trục nắp của tủ (để trang điều khiển hiển thị).
    /// Bản đồ chân admin sửa trên web (mqtt-contract § 2.1 `hw-config`). Pi kiểm tra, lưu, báo
    /// `ACCEPTED` (kèm `warnings`) rồi tự khởi động lại; sai ⇒ `FAILED` kèm `errors`.
    public CompletableFuture<JsonNode> sendHardwareConfigAsync(Long lockerId, JsonNode config) {
        String commandId = UUID.randomUUID().toString();
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("commandId", commandId);
        payload.set("config", config);
        return sendCommandAsync(lockerId, "hw-config", commandId, payload);
    }

    /// Wi-Fi của Pi từ admin web (mqtt-contract § 2.1 `wifi`). `body` gồm `action` (status | scan | switch | add |
    /// delete | priority | auto) và tham số; thêm `commandId`. Pi trả `…/wifi/result` {commandId, status, action,
    /// result | errorCode, errorMessage}.
    public CompletableFuture<JsonNode> sendWifiCommandAsync(Long lockerId, ObjectNode body) {
        String commandId = UUID.randomUUID().toString();
        ObjectNode payload = body.deepCopy();
        payload.put("commandId", commandId);
        return sendCommandAsync(lockerId, "wifi", commandId, payload);
    }

    /// Màn kiosk trên Pi từ admin web (mqtt-contract § 2.1 `kiosk`): `body` {mode?, message?, action?, lang?};
    /// không có mode/action ⇒ chỉ hỏi trạng thái. Pi trả `…/kiosk/result` {commandId, status, kiosk}.
    public CompletableFuture<JsonNode> sendKioskCommandAsync(Long lockerId, ObjectNode body) {
        String commandId = UUID.randomUUID().toString();
        ObjectNode payload = body.deepCopy();
        payload.put("commandId", commandId);
        return sendCommandAsync(lockerId, "kiosk", commandId, payload);
    }

    public CompletableFuture<JsonNode> sendPanelQueryAsync(Long lockerId) {
        String commandId = UUID.randomUUID().toString();
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("commandId", commandId);
        return sendCommandAsync(lockerId, "panel", commandId, payload);
    }

    /// Gửi `cabinet/{lockerId}/command/{command}` và chờ `…/{command}/result` cùng `commandId`
    /// (khớp ở {@link #completeCommand}); quá `unlockWaitSeconds` thì future hỏng với TimeoutException.
    /// Với tủ demo (`simulation`) không có bộ điều khiển nào gửi heartbeat trong
    /// [#EXTERNAL_CONTROLLER_WINDOW_SECONDS] thì tự trả kết quả giả lập; có thì để bộ điều khiển đó trả lời
    /// như tủ thật.
    private CompletableFuture<JsonNode> sendCommandAsync(
            Long lockerId, String command, String commandId, ObjectNode payload) {
        CompletableFuture<JsonNode> future = new CompletableFuture<>();
        pendingCommands.put(commandId, future);
        long sentAt = System.currentTimeMillis();
        ownCommands.put(commandId, sentAt);
        ownCommands.values().removeIf(at -> sentAt - at > TimeUnit.MINUTES.toMillis(10));

        GatewayDevice simGateway = simulationGateway(lockerId);
        // Tủ demo đang có bộ điều khiển chạy thật (VD trạm thử kiosk ảo chạy `main.py` bằng MAC ảo của tủ):
        // không trả lời thay — cửa ảo mở đến khi người thử bấm đóng, không tự báo "đã đóng" sau vài giây.
        boolean simulate = simGateway != null
                && !hasRecentExternalHeartbeat(lockerId, EXTERNAL_CONTROLLER_WINDOW_SECONDS);
        if (simGateway != null && !simulate) {
            log.debug("Demo locker {} has a live controller: {} command {} left to it, no simulated reply",
                    lockerId, command.toUpperCase(java.util.Locale.ROOT), commandId);
        }
        boolean published = false;
        try {
            if (client == null || !client.isConnected()) {
                throw new IllegalStateException("MQTT client not connected");
            }
            MqttMessage message = new MqttMessage(payload.toString().getBytes(StandardCharsets.UTF_8));
            message.setQos(1);

            String topic = "cabinet/" + lockerId + "/command/" + command;
            client.publish(topic, message);
            published = true;
            log.info("Published {} command {} to {}", command.toUpperCase(java.util.Locale.ROOT), commandId, topic);

            // Auto cleanup future if not resolved in time
            future.orTimeout(rules.unlockWaitSeconds(), TimeUnit.SECONDS).whenComplete((res, ex) -> {
                if (ex != null) {
                    pendingCommands.remove(commandId);
                    log.warn("Command {} timed out", commandId);
                }
            });
        } catch (Exception ex) {
            if (simulate) {
                log.debug("MQTT publish skipped for demo locker {}: {}", lockerId, ex.getMessage());
            } else {
                log.warn("MQTT publish failed for locker {}: {}", lockerId, ex.getMessage());
                future.completeExceptionally(ex);
                pendingCommands.remove(commandId);
                return future;
            }
        }

        if (simulate) {
            long delayMs = published ? DEMO_COMMAND_FALLBACK_MS : 200L;
            connector.schedule(
                    () -> completeSimulatedCommand(lockerId, command, commandId, payload, simGateway),
                    delayMs, TimeUnit.MILLISECONDS);
        }

        return future;
    }

    private GatewayDevice simulationGateway(Long lockerId) {
        if (lockerId == null || applicationContext == null) {
            return null;
        }
        try {
            GatewayDeviceRepository repo = applicationContext.getBean(GatewayDeviceRepository.class);
            if (repo == null) {
                return null;
            }
            return repo.findByLockerId(lockerId)
                    .filter(GatewayProvisioningService::isSimulationGateway)
                    .orElse(null);
        } catch (BeansException ex) {
            return null;
        }
    }

    private void completeSimulatedCommand(
            Long lockerId, String command, String commandId, ObjectNode payload, GatewayDevice simGateway) {
        CompletableFuture<JsonNode> pending = pendingCommands.remove(commandId);
        if (pending == null || pending.isDone()) {
            return;
        }
        ObjectNode reply = objectMapper.createObjectNode();
        reply.put("commandId", commandId);
        reply.put("macAddress", simGateway.getMacAddress());
        reply.put("simulated", true);
        switch (command.toLowerCase(java.util.Locale.ROOT)) {
            case "open" -> {
                reply.put("status", "SUCCESS");
                reply.put("hwState", "OPEN");
                if (payload.hasNonNull("boxId")) {
                    reply.put("boxId", payload.get("boxId").asLong());
                }
                if (payload.hasNonNull("slotIndex")) {
                    reply.put("slotIndex", payload.get("slotIndex").asInt());
                }
                reply.put("errorMessage", "Simulated demo: door opened");
                simulateDemoDoorCycle(lockerId, payload);
            }
            case "close" -> {
                reply.put("status", "SUCCESS");
                reply.put("hwState", "CLOSED");
                reply.put("errorMessage", "Simulated demo: door closed");
            }
            case "restart", "hw-config", "lid", "lid-jog", "lid-tune" -> {
                reply.put("status", "ACCEPTED");
                reply.put("message", "Bộ điều khiển ảo đã nhận lệnh");
            }
            case "panel" -> {
                reply.put("status", "SUCCESS");
                ObjectNode result = reply.putObject("result");
                result.putArray("lids");
                ObjectNode kiosk = result.putObject("kiosk");
                kiosk.put("mode", "customer");
                kiosk.put("kioskOnline", true);
                ObjectNode hardware = result.putObject("hardware");
                hardware.put("backend", "simulation");
                hardware.put("simulation", true);
            }
            case "wifi" -> {
                reply.put("status", "SUCCESS");
                ObjectNode result = reply.putObject("result");
                ObjectNode current = result.putObject("current");
                current.put("connected", true);
                current.put("ssid", "LockR-Demo-WiFi");
                current.put("signal", 95);
                result.putArray("visible");
            }
            case "kiosk" -> {
                reply.put("status", "SUCCESS");
                ObjectNode kiosk = reply.putObject("kiosk");
                kiosk.put("mode", payload.path("mode").asText("customer"));
                kiosk.put("kioskOnline", true);
            }
            default -> reply.put("status", "SUCCESS");
        }
        pending.complete(reply);
        log.info("Simulated {} reply for demo locker {} (command {})", command.toUpperCase(java.util.Locale.ROOT), lockerId, commandId);
    }

    private void simulateDemoDoorCycle(Long lockerId, ObjectNode payload) {
        if (!payload.hasNonNull("boxId")) {
            return;
        }
        long boxId = payload.get("boxId").asLong();
        inbound.execute(() -> updateDemoBoxState(boxId, lockerId, "OPEN"));
        connector.schedule(
                () -> inbound.execute(() -> updateDemoBoxState(boxId, lockerId, "CLOSED")),
                DEMO_DOOR_CLOSE_SECONDS, TimeUnit.SECONDS);
    }

    private void updateDemoBoxState(Long boxId, Long lockerId, String hwState) {
        try {
            IotService iotService = applicationContext.getBean(IotService.class);
            if (iotService != null) {
                iotService.updateBoxStatus(new BoxStatusUpdateRequest(boxId, hwState, lockerId));
            }
        } catch (Exception ex) {
            log.debug("Could not update simulated door state for box {}: {}", boxId, ex.getMessage());
        }
    }
}
