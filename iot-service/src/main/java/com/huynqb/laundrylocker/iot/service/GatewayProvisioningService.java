package com.huynqb.laundrylocker.iot.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.common.util.BusinessTime;
import com.huynqb.laundrylocker.common.exception.NotFoundException;
import com.huynqb.laundrylocker.iot.dto.AssignGatewayRequest;
import com.huynqb.laundrylocker.iot.dto.GatewayDeviceResponse;
import com.huynqb.laundrylocker.iot.dto.LockerLayoutView;
import com.huynqb.laundrylocker.iot.model.BoxAccessLog;
import com.huynqb.laundrylocker.iot.model.GatewayDevice;
import com.huynqb.laundrylocker.iot.repository.BoxAccessLogRepository;
import com.huynqb.laundrylocker.iot.repository.GatewayDeviceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/// Admin gán bộ điều khiển tủ (Pi) vào một tủ — ADR-0008, docs/01-overview/mqtt-contract.md § 3.
///
/// Pi tự báo qua `iot/{mac}/discovery/result` ⇒ lưu `gateway_devices`. Admin gán ⇒ gửi
/// `iot/{mac}/command/setup` kèm sơ đồ `[{boxId, slotIndex, row, column, label}]`; Pi mở thử
/// từng ô (tuỳ chọn) rồi báo `iot/{mac}/setup/progress` và `/setup/result`.
@Slf4j
@Service
@RequiredArgsConstructor
public class GatewayProvisioningService {

    private static final Pattern MAC = Pattern.compile("^([0-9A-F]{2}:){5}[0-9A-F]{2}$");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss dd/MM/yyyy");

    /// Giờ in vào nội dung nhật ký luôn theo giờ Việt Nam. {@code LocalDateTime.now()} và {@code lastSeenAt} là giờ
    /// của JVM (UTC trên production); cột thời gian của bản ghi được app / web đổi sang giờ VN, còn chữ trong nội
    /// dung trước đây in thẳng giờ máy chủ nên chậm 7 tiếng.
    static String displayTime(LocalDateTime serverTime) {
        return serverTime.atZone(ZoneId.systemDefault())
                .withZoneSameInstant(BusinessTime.DEFAULT_BUSINESS_ZONE)
                .format(TIME_FMT);
    }
    /// Pi gửi heartbeat mỗi 60 s; quá 150 s không thấy thì coi là mất kết nối.
    static final long ONLINE_WINDOW_SECONDS = 150;
    static final int SETUP_TEST_TIMEOUT_SECONDS = 10;
    /// Loại dòng nhật ký mang trạng thái kết nối của bộ điều khiển (GATEWAY là tên cũ).
    static final List<String> CONNECTION_LOG_TYPES = List.of("DISCOVERY", "GATEWAY");

    private final GatewayDeviceRepository repository;
    private final LockerMqttService mqtt;
    private final CabinetLayoutLookup layoutLookup;
    private final ObjectMapper objectMapper;
    private final BoxAccessLogRepository boxAccessLogRepository;

    @Autowired(required = false)
    private CabinetControllerGuard controllerGuard;

    static final String DEMO_VIRTUAL_FIRMWARE = "demo-virtual";

    static String virtualMac(Long lockerId) {
        long id = lockerId;
        if (id >= 800_001L && id <= 800_013L) {
            return String.format("D8:3A:DD:%02X:%02X:%02X",
                    (id * 7) % 256, (id * 7 + 13) % 256, (id * 7 + 26) % 256);
        }
        return String.format("02:4C:4B:%02X:%02X:%02X",
                (id >> 16) & 0xFF, (id >> 8) & 0xFF, id & 0xFF);
    }

    static boolean isVirtualMac(String mac) {
        if (mac == null) {
            return false;
        }
        String upper = mac.trim().toUpperCase(Locale.ROOT);
        return upper.startsWith("02:4C:4B:") || upper.startsWith("D8:3A:DD:");
    }

    static boolean isSimulationGateway(GatewayDevice device) {
        return device != null && ("simulation".equalsIgnoreCase(device.getHardware()) || isVirtualMac(device.getMacAddress()));
    }

    static boolean isRealGateway(GatewayDevice device) {
        return device != null && !isSimulationGateway(device);
    }

    private void evictGuard(Long lockerId) {
        if (controllerGuard != null && lockerId != null) {
            controllerGuard.evict(lockerId);
        }
    }

    static String normalizeMac(String raw) {
        if (raw == null) {
            return null;
        }
        String mac = raw.trim().toUpperCase(Locale.ROOT).replace('-', ':');
        return MAC.matcher(mac).matches() ? mac : null;
    }

    // ─── Bản tin từ Pi ───

    @Transactional
    public void onDiscovery(String topicMac, JsonNode data) {
        String mac = normalizeMac(topicMac);
        if (mac == null || !mac.equals(normalizeMac(text(data, "macAddress")))) {
            log.warn("Discovery ignored: topic MAC {} vs payload {}", topicMac, text(data, "macAddress"));
            return;
        }
        GatewayDevice device = repository.findByMacAddress(mac).orElseGet(() -> {
            GatewayDevice created = new GatewayDevice();
            created.setMacAddress(mac);
            log.info("New cabinet controller discovered: {}", mac);
            return created;
        });
        device.setHardware(text(data, "hardware"));
        device.setFirmwareVersion(text(data, "firmwareVersion"));
        if (data.hasNonNull("ipAddress")) {
            device.setIpAddress(data.get("ipAddress").asText());
        }
        device.setReportedLockerId(data.hasNonNull("lockerId") ? data.get("lockerId").asLong() : null);
        JsonNode slaves = data.path("slaves");
        if (slaves.isArray() && !slaves.isEmpty()) {
            JsonNode first = slaves.get(0);
            if (first.hasNonNull("slaveId")) {
                device.setSlaveId(first.get("slaveId").asInt());
            }
            device.setAvailableSlots(first.hasNonNull("availableSlots") ? first.get("availableSlots").asInt() : null);
        } else if (slaves.isArray()) {
            device.setAvailableSlots(0);   // Pi báo không thấy phần cứng
        }
        device.setLastSeenAt(LocalDateTime.now());
        if (device.getLockerId() == null && isSimulationGateway(device)
                && isVirtualMac(mac) && device.getReportedLockerId() != null
                && repository.findByLockerId(device.getReportedLockerId()).isEmpty()) {
            device.setLockerId(device.getReportedLockerId());
            if ("NONE".equalsIgnoreCase(device.getSetupStatus()) || "CLEARED".equalsIgnoreCase(device.getSetupStatus())) {
                device.setSetupStatus("COMPLETED");
                device.setSetupFinishedAt(LocalDateTime.now());
            }
            evictGuard(device.getLockerId());
        }
        repository.save(device);

        // Ghi nhận nhật ký phát hiện bộ điều khiển tủ
        Long targetLockerId = device.getLockerId() != null ? device.getLockerId() : device.getReportedLockerId();
        if (targetLockerId != null && boxAccessLogRepository != null) {
            String hwStr = device.getHardware() != null ? device.getHardware().toUpperCase() : "GPIO";
            int slots = device.getAvailableSlots() != null ? device.getAvailableSlots() : 7;
            String fw = device.getFirmwareVersion() != null ? device.getFirmwareVersion() : "v1.0.0";
            String seenTime = displayTime(LocalDateTime.now());

            BoxAccessLog logEntry = new BoxAccessLog();
            logEntry.setLockerId(targetLockerId);
            logEntry.setBoxId(0L);
            logEntry.setCredentialType("DISCOVERY");
            logEntry.setResult("ONLINE");
            logEntry.setMessage(String.format("Bộ điều khiển kết nối thành công (Cấp nguồn điện / Khởi động) · %s · %d ô phần cứng · firmware %s · lúc %s",
                    hwStr, slots, fw, seenTime));
            boxAccessLogRepository.save(logEntry);
            // Không ghi dòng "màn hình kết nối": Pi chưa gửi telemetry màn hình nên không có căn cứ để báo màn hình OK.
        }
    }

    /// Heartbeat có MAC ⇒ cập nhật "lần cuối thấy". Không tạo thiết bị mới (chờ discovery).
    @Transactional
    public void touch(String rawMac) {
        String mac = normalizeMac(rawMac);
        if (mac == null) {
            return;
        }
        repository.findByMacAddress(mac).ifPresent(device -> {
            LocalDateTime prevSeen = device.getLastSeenAt();
            boolean wasOffline = (prevSeen == null || prevSeen.isBefore(LocalDateTime.now().minusSeconds(ONLINE_WINDOW_SECONDS)));
            device.setLastSeenAt(LocalDateTime.now());
            repository.save(device);

            // Nếu thiết bị trước đó đã mất kết nối (rút điện) mà nay có heartbeat trở lại (cắm điện lại)
            if (wasOffline) {
                Long targetLockerId = device.getLockerId() != null ? device.getLockerId() : device.getReportedLockerId();
                if (targetLockerId != null && boxAccessLogRepository != null) {
                    String hwStr = device.getHardware() != null ? device.getHardware().toUpperCase() : "GPIO";
                    int slots = device.getAvailableSlots() != null ? device.getAvailableSlots() : 7;
                    String fw = device.getFirmwareVersion() != null ? device.getFirmwareVersion() : "v1.0.0";
                    String seenTime = displayTime(LocalDateTime.now());

                    BoxAccessLog logEntry = new BoxAccessLog();
                    logEntry.setLockerId(targetLockerId);
                    logEntry.setBoxId(0L);
                    logEntry.setCredentialType("DISCOVERY");
                    logEntry.setResult("ONLINE");
                    logEntry.setMessage(String.format("Bộ điều khiển kết nối lại thành công (Cấp điện / Bắt được tín hiệu) · %s · %d ô phần cứng · firmware %s · lúc %s",
                            hwStr, slots, fw, seenTime));
                    boxAccessLogRepository.save(logEntry);
                }
            }
        });
    }

    /// Quét bộ điều khiển quá {@link #ONLINE_WINDOW_SECONDS} giây không heartbeat ⇒ ghi một dòng
    /// DISCOVERY/OFFLINE cho tủ, chỉ khi sự kiện kết nối gần nhất của tủ còn là ONLINE (mỗi lần mất
    /// kết nối ghi đúng một dòng; có heartbeat lại thì {@link #touch} ghi dòng kết nối lại). Trước đây
    /// dòng mất kết nối chỉ được ghi khi có người mở trang nhật ký (GET), nay ghi đúng lúc phát hiện.
    @Scheduled(
            fixedDelayString = "${app.iot.gateway-offline-check-ms:60000}",
            initialDelayString = "${app.iot.gateway-offline-check-ms:60000}")
    @Transactional
    public int logDisconnectedGateways() {
        if (boxAccessLogRepository == null) {
            return 0;
        }
        LocalDateTime cutoff = LocalDateTime.now().minusSeconds(ONLINE_WINDOW_SECONDS);
        int logged = 0;
        for (GatewayDevice device : repository.findAll()) {
            Long targetLockerId = device.getLockerId() != null ? device.getLockerId() : device.getReportedLockerId();
            LocalDateTime lastSeen = device.getLastSeenAt();
            if (targetLockerId == null || lastSeen == null || lastSeen.isAfter(cutoff)) {
                continue;
            }
            boolean lastKnownOnline = boxAccessLogRepository
                    .findFirstByLockerIdAndCredentialTypeInOrderByCreatedAtDescIdDesc(targetLockerId, CONNECTION_LOG_TYPES)
                    .map(entry -> "ONLINE".equalsIgnoreCase(entry.getResult()))
                    .orElse(false);
            if (!lastKnownOnline) {
                continue;
            }
            String hwStr = device.getHardware() != null ? device.getHardware().toUpperCase() : "GPIO";
            BoxAccessLog entry = new BoxAccessLog();
            entry.setLockerId(targetLockerId);
            entry.setBoxId(0L);
            entry.setCredentialType("DISCOVERY");
            entry.setResult("OFFLINE");
            entry.setMessage(String.format("Bộ điều khiển mất kết nối (Rút nguồn điện / Ngoại tuyến) · %s · thấy lần cuối lúc %s",
                    hwStr, displayTime(lastSeen)));
            boxAccessLogRepository.save(entry);
            logged++;
        }
        return logged;
    }

    @Transactional
    public void onSetupProgress(String topicMac, JsonNode data) {
        findForCommand(topicMac, data).ifPresent(device -> {
            JsonNode progress = data.path("progress");
            device.setSetupStatus("RUNNING");
            device.setSetupProgress(progress.path("tested").asInt() + "/" + progress.path("total").asInt());
            device.setLastSeenAt(LocalDateTime.now());
            repository.save(device);
        });
    }

    @Transactional
    public void onSetupResult(String topicMac, JsonNode data) {
        findForCommand(topicMac, data).ifPresent(device -> {
            String status = text(data, "status");
            device.setSetupStatus(Set.of("COMPLETED", "PARTIAL", "FAILED").contains(status) ? status : "FAILED");
            JsonNode summary = data.path("summary");
            device.setSetupProgress(summary.path("totalOk").asInt() + "/" + summary.path("total").asInt());
            device.setSetupResult(data.toString());
            device.setSetupFinishedAt(LocalDateTime.now());
            device.setLastSeenAt(LocalDateTime.now());
            repository.save(device);
            log.info("Setup {} of {} for locker {}: {}", text(data, "commandId"), device.getMacAddress(),
                    device.getLockerId(), status);

            // Ghi nhận nhật ký kiểm tra sơ đồ phần cứng hoặc cảnh báo lỗi
            if (device.getLockerId() != null && boxAccessLogRepository != null) {
                BoxAccessLog audit = new BoxAccessLog();
                audit.setLockerId(device.getLockerId());
                audit.setBoxId(0L);
                audit.setCredentialType("HARDWARE");
                if ("COMPLETED".equals(status)) {
                    audit.setResult("SUCCESS");
                    audit.setMessage("Kiểm tra sơ đồ phần cứng thành công: " + device.getSetupProgress() + " ô hoạt động tốt");
                } else {
                    audit.setResult("FAILED");
                    String err = data.hasNonNull("errorMessage") ? data.get("errorMessage").asText() :
                            "Phần cứng có ô kẹt chốt hoặc cảm biến không phản hồi (" + device.getSetupProgress() + ")";
                    audit.setMessage("Cảnh báo lỗi phần cứng: Kiểm tra sơ đồ " + status + " - " + err);
                }
                boxAccessLogRepository.save(audit);
            }
        });
    }

    /// Chỉ nhận kết quả của lệnh setup gần nhất — bản tin cũ (lệnh trước đó) bị bỏ qua.
    private java.util.Optional<GatewayDevice> findForCommand(String topicMac, JsonNode data) {
        String mac = normalizeMac(topicMac);
        String commandId = text(data, "commandId");
        return repository.findByMacAddress(mac == null ? "" : mac)
                .filter(device -> commandId != null && commandId.equals(device.getSetupCommandId()));
    }

    // ─── Thao tác của admin ───

    @Transactional(readOnly = true)
    public List<GatewayDeviceResponse> list() {
        return repository.findAllByOrderByIdAsc().stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public GatewayDeviceResponse getByLockerId(Long lockerId) {
        if (lockerId == null) return null;
        return repository.findByLockerId(lockerId).map(this::toResponse).orElse(null);
    }

    /// Tự động gắn và làm mới bộ điều khiển ảo (`simulation`) cho tủ demo đã nghiệm thu khi tủ chưa có
    /// bộ điều khiển vật lý thật. Không đụng tới tủ đã gắn Pi thật (`gpio` / `rs485`).
    @Transactional
    public GatewayDeviceResponse ensureDemoGateway(Long lockerId, Integer boxCount) {
        if (lockerId == null || lockerId <= 0) {
            return null;
        }
        LocalDateTime now = LocalDateTime.now();
        GatewayDevice existingByLocker = repository.findByLockerId(lockerId).orElse(null);
        if (existingByLocker != null) {
            if (isRealGateway(existingByLocker)) {
                return toResponse(existingByLocker);
            }
            int slots = (boxCount != null && boxCount > 0)
                    ? boxCount
                    : (existingByLocker.getAvailableSlots() != null && existingByLocker.getAvailableSlots() > 0
                            ? existingByLocker.getAvailableSlots() : 8);
            if (existingByLocker.getHardware() == null) {
                existingByLocker.setHardware("simulation");
            }
            if (existingByLocker.getFirmwareVersion() == null) {
                existingByLocker.setFirmwareVersion(DEMO_VIRTUAL_FIRMWARE);
            }
            existingByLocker.setAvailableSlots(slots);
            if (!"COMPLETED".equalsIgnoreCase(existingByLocker.getSetupStatus())) {
                existingByLocker.setSetupStatus("COMPLETED");
                existingByLocker.setSetupProgress(slots + "/" + slots);
                existingByLocker.setSetupFinishedAt(now);
            }
            existingByLocker.setLastSeenAt(now);
            GatewayDevice saved = repository.save(existingByLocker);
            evictGuard(lockerId);
            ensureOnlineDiscoveryLog(saved);
            return toResponse(saved);
        }

        String mac = virtualMac(lockerId);
        GatewayDevice device = repository.findByMacAddress(mac).orElseGet(GatewayDevice::new);
        if (device.getLockerId() != null && !device.getLockerId().equals(lockerId)) {
            log.warn("Virtual MAC {} already assigned to locker {}, skipping demo bind for {}", mac, device.getLockerId(), lockerId);
            return null;
        }
        int slots = (boxCount != null && boxCount > 0)
                ? boxCount
                : (device.getAvailableSlots() != null && device.getAvailableSlots() > 0 ? device.getAvailableSlots() : 8);
        device.setMacAddress(mac);
        if (device.getHardware() == null) {
            device.setHardware("simulation");
        }
        if (device.getFirmwareVersion() == null) {
            device.setFirmwareVersion(DEMO_VIRTUAL_FIRMWARE);
        }
        if (device.getSlaveId() == null) {
            device.setSlaveId(1);
        }
        device.setAvailableSlots(slots);
        device.setReportedLockerId(lockerId);
        device.setLockerId(lockerId);
        device.setSetupStatus("COMPLETED");
        device.setSetupProgress(slots + "/" + slots);
        if (device.getSetupRequestedAt() == null) {
            device.setSetupRequestedAt(now);
        }
        if (device.getSetupFinishedAt() == null) {
            device.setSetupFinishedAt(now);
        }
        device.setLastSeenAt(now);
        GatewayDevice saved = repository.save(device);
        evictGuard(lockerId);
        ensureOnlineDiscoveryLog(saved);
        log.info("Auto-connected virtual demo gateway {} for approved locker {}", mac, lockerId);
        return toResponse(saved);
    }

    private void ensureOnlineDiscoveryLog(GatewayDevice device) {
        Long targetLockerId = device.getLockerId();
        if (targetLockerId == null || boxAccessLogRepository == null) {
            return;
        }
        boolean alreadyOnline = boxAccessLogRepository
                .findFirstByLockerIdAndCredentialTypeInOrderByCreatedAtDescIdDesc(targetLockerId, CONNECTION_LOG_TYPES)
                .map(entry -> "ONLINE".equalsIgnoreCase(entry.getResult()))
                .orElse(false);
        if (alreadyOnline) {
            return;
        }
        String hwStr = device.getHardware() != null ? device.getHardware().toUpperCase(Locale.ROOT) : "SIMULATION";
        int slots = device.getAvailableSlots() != null ? device.getAvailableSlots() : 8;
        String fw = device.getFirmwareVersion() != null ? device.getFirmwareVersion() : DEMO_VIRTUAL_FIRMWARE;
        BoxAccessLog logEntry = new BoxAccessLog();
        logEntry.setLockerId(targetLockerId);
        logEntry.setBoxId(0L);
        logEntry.setCredentialType("DISCOVERY");
        logEntry.setResult("ONLINE");
        logEntry.setMessage(String.format(
                "Bộ điều khiển kết nối thành công (Tủ demo đã nghiệm thu) · %s · %d ô phần cứng · firmware %s · lúc %s",
                hwStr, slots, fw, displayTime(LocalDateTime.now())));
        boxAccessLogRepository.save(logEntry);
    }

    @Transactional
    public GatewayDeviceResponse assign(Long id, AssignGatewayRequest request) {
        GatewayDevice device = repository.findById(id).orElseThrow(() -> new NotFoundException("Gateway", id));
        Long lockerId = request.lockerId();
        requireBroker();

        repository.findByLockerId(lockerId)
                .filter(other -> !other.getId().equals(device.getId()))
                .ifPresent(other -> {
                    if (isRealGateway(device) && isSimulationGateway(other)) {
                        // Gắn Pi thật vào tủ từng dùng bộ điều khiển ảo ⇒ nhả bộ điều khiển ảo để Pi thật tiếp quản.
                        other.setLockerId(null);
                        other.setSetupStatus("CLEARED");
                        repository.save(other);
                        repository.flush();
                    } else {
                        throw new BusinessException("LOCKER_ALREADY_ASSIGNED",
                                "Tủ " + lockerId + " đang gắn thiết bị " + other.getMacAddress() + " — gỡ thiết bị đó trước",
                                HttpStatus.CONFLICT);
                    }
                });

        LockerLayoutView layout = layoutLookup.layout(lockerId).orElseThrow(() -> new BusinessException(
                "LOCKER_LAYOUT_UNAVAILABLE",
                "Không tải được sơ đồ tủ " + lockerId + " (tủ không tồn tại hoặc locker-service lỗi)",
                HttpStatus.BAD_GATEWAY));
        List<LockerLayoutView.Cell> cells = validCells(layout, device);

        String commandId = UUID.randomUUID().toString();
        ObjectNode payload = setupPayload(device, layout, cells, commandId, !Boolean.FALSE.equals(request.testDoors()));

        device.setLockerId(lockerId);
        device.setSetupStatus("PENDING");
        device.setSetupCommandId(commandId);
        device.setSetupProgress(null);
        device.setSetupResult(null);
        device.setSetupRequestedAt(LocalDateTime.now());
        device.setSetupFinishedAt(null);
        GatewayDevice saved = repository.save(device);
        evictGuard(lockerId);

        // Gửi sau commit: Pi trả lời nhanh (không mở thử ô) có thể tới trước khi commit xong,
        // lúc đó setupCommandId chưa có trong DB và kết quả bị bỏ qua.
        publishAfterCommit(saved, "iot/" + device.getMacAddress() + "/command/setup", payload);
        return toResponse(saved);
    }

    @Transactional
    public GatewayDeviceResponse unassign(Long id) {
        GatewayDevice device = repository.findById(id).orElseThrow(() -> new NotFoundException("Gateway", id));
        requireBroker();
        Long prevLocker = device.getLockerId();
        String commandId = UUID.randomUUID().toString();
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("action", "CLEAR_SETUP");
        payload.put("commandId", commandId);

        device.setLockerId(null);
        device.setSetupStatus("CLEARED");
        device.setSetupCommandId(commandId);
        device.setSetupProgress(null);
        device.setSetupRequestedAt(LocalDateTime.now());
        device.setSetupFinishedAt(null);
        GatewayDevice saved = repository.save(device);
        evictGuard(prevLocker);
        publishAfterCommit(saved, "iot/" + device.getMacAddress() + "/command/clear-setup", payload);
        return toResponse(saved);
    }

    /// Yêu cầu Pi báo lại discovery (số ô, tủ đang phục vụ).
    public void rediscover(Long id) {
        GatewayDevice device = repository.findById(id).orElseThrow(() -> new NotFoundException("Gateway", id));
        requireBroker();
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("maxCabinets", 1);
        try {
            mqtt.publish("iot/" + device.getMacAddress() + "/discovery/start", payload);
        } catch (Exception ex) {
            throw new BusinessException("MQTT_UNAVAILABLE", "Không gửi được lệnh tới thiết bị: " + ex.getMessage(),
                    HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    /// Xoá thiết bị khỏi danh sách (Pi thử nghiệm, Pi đã thay). Đang gắn tủ thì phải gỡ trước.
    @Transactional
    public void forget(Long id) {
        GatewayDevice device = repository.findById(id).orElseThrow(() -> new NotFoundException("Gateway", id));
        if (device.getLockerId() != null) {
            throw new BusinessException("GATEWAY_ASSIGNED", "Thiết bị đang gắn tủ " + device.getLockerId() + " — gỡ trước",
                    HttpStatus.CONFLICT);
        }
        repository.delete(device);
    }

    // ─── nội bộ ───

    private void requireBroker() {
        if (!mqtt.isConnected()) {
            throw new BusinessException("MQTT_UNAVAILABLE", "iot-service chưa kết nối được broker MQTT",
                    HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    private List<LockerLayoutView.Cell> validCells(LockerLayoutView layout, GatewayDevice device) {
        List<LockerLayoutView.Cell> cells = layout.cells() == null ? List.of() : layout.cells().stream()
                .filter(cell -> cell.id() != null && cell.boxNumber() != null)
                .sorted(Comparator.comparing(LockerLayoutView.Cell::boxNumber))
                .toList();
        if (cells.isEmpty()) {
            throw new BusinessException("LOCKER_HAS_NO_BOXES", "Tủ " + layout.lockerId() + " chưa có ô nào");
        }
        Set<Integer> seen = new HashSet<>();
        for (LockerLayoutView.Cell cell : cells) {
            if (cell.boxNumber() < 1) {
                throw new BusinessException("INVALID_BOX_NUMBER", "Số ô phải từ 1 trở lên (ô id " + cell.id() + ")");
            }
            if (!seen.add(cell.boxNumber())) {
                throw new BusinessException("DUPLICATE_BOX_NUMBER", "Tủ có hai ô cùng số " + cell.boxNumber());
            }
        }
        Integer hardwareSlots = device.getAvailableSlots();
        int highest = cells.get(cells.size() - 1).boxNumber();
        if (hardwareSlots != null && highest > hardwareSlots) {
            throw new BusinessException("LAYOUT_EXCEEDS_HARDWARE",
                    "Tủ có ô số " + highest + " nhưng thiết bị chỉ điều khiển được " + hardwareSlots + " ô");
        }
        return cells;
    }

    ObjectNode setupPayload(GatewayDevice device, LockerLayoutView layout, List<LockerLayoutView.Cell> cells,
                            String commandId, boolean testDoors) {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("action", "SETUP_LOCKERS");
        payload.put("commandId", commandId);
        payload.put("macAddress", device.getMacAddress());
        payload.put("lockerId", layout.lockerId());
        payload.put("cabinetId", String.valueOf(layout.lockerId()));
        payload.put("cabinetCode", layout.code());
        payload.put("slaveId", device.getSlaveId() == null ? 1 : device.getSlaveId());
        payload.put("totalRows", (int) cells.stream().map(LockerLayoutView.Cell::rowIndex).filter(Objects::nonNull).distinct().count());
        payload.put("totalColumns", (int) cells.stream().map(LockerLayoutView.Cell::colIndex).filter(Objects::nonNull).distinct().count());
        payload.put("testDoors", testDoors);
        payload.put("testTimeout", SETUP_TEST_TIMEOUT_SECONDS);
        ArrayNode lockerLayout = payload.putArray("lockerLayout");
        for (LockerLayoutView.Cell cell : cells) {
            ObjectNode slot = lockerLayout.addObject();
            slot.put("boxId", cell.id());
            slot.put("slotIndex", cell.slotIndex());
            slot.put("row", cell.rowIndex() == null ? 0 : cell.rowIndex());
            slot.put("column", cell.colIndex() == null ? 0 : cell.colIndex());
            slot.put("label", String.valueOf(cell.boxNumber()));
        }
        return payload;
    }

    private void publishAfterCommit(GatewayDevice device, String topic, ObjectNode payload) {
        Runnable send = () -> {
            try {
                mqtt.publish(topic, payload);
                log.info("Published {} to {}", payload.path("action").asText(), topic);
            } catch (Exception ex) {
                log.warn("Publish to {} failed: {}", topic, ex.getMessage());
                repository.findById(device.getId()).ifPresent(latest -> {
                    if (Objects.equals(latest.getSetupCommandId(), payload.path("commandId").asText())) {
                        latest.setSetupStatus("FAILED");
                        latest.setSetupResult("{\"errorMessage\":\"Không gửi được lệnh qua MQTT\"}");
                        latest.setSetupFinishedAt(LocalDateTime.now());
                        repository.save(latest);
                    }
                });
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }

    /// "Đang kết nối" = có tín hiệu (heartbeat/discovery) trong {@link #ONLINE_WINDOW_SECONDS} giây gần nhất.
    /// Dùng chung cho bộ điều khiển tủ, danh sách thiết bị của KTV và cờ `online` của tủ.
    static boolean isOnline(LocalDateTime lastSeen) {
        return lastSeen != null && lastSeen.isAfter(LocalDateTime.now().minusSeconds(ONLINE_WINDOW_SECONDS));
    }

    GatewayDeviceResponse toResponse(GatewayDevice device) {
        LocalDateTime lastSeen = device.getLastSeenAt();
        boolean online = isOnline(lastSeen);
        JsonNode result = null;
        if (device.getSetupResult() != null) {
            try {
                result = objectMapper.readTree(device.getSetupResult());
            } catch (Exception ex) {
                log.debug("Unparsable setup result for {}: {}", device.getMacAddress(), ex.getMessage());
            }
        }
        return new GatewayDeviceResponse(
                device.getId(), device.getMacAddress(), device.getHardware(), device.getFirmwareVersion(),
                device.getSlaveId(), device.getAvailableSlots(), device.getReportedLockerId(), device.getLockerId(),
                online, device.getSetupStatus(), device.getSetupProgress(), result,
                device.getSetupRequestedAt(), device.getSetupFinishedAt(), lastSeen, device.getIpAddress());
    }

    private static String text(JsonNode data, String field) {
        return data != null && data.hasNonNull(field) ? data.get(field).asText() : null;
    }
}
