package com.huynqb.laundrylocker.iot.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.iot.client.LockerClient;
import com.huynqb.laundrylocker.iot.dto.GatewayDeviceResponse;
import com.huynqb.laundrylocker.iot.model.DeviceStatus;
import com.huynqb.laundrylocker.iot.model.GatewayDevice;
import com.huynqb.laundrylocker.iot.repository.DeviceStatusRepository;
import com.huynqb.laundrylocker.iot.repository.GatewayDeviceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/// Giữ các tủ demo đã nghiệm thu (và tủ demo seed) luôn ở trạng thái kết nối online khi không có
/// phần cứng Raspberry Pi thật gắn vào tủ. Tủ có Pi thật (`gpio` / `rs485`) không bao giờ bị đụng tới.
@Slf4j
@Service
@RequiredArgsConstructor
public class DemoGatewaySyncService {

    private final LockerClient lockerClient;
    private final GatewayProvisioningService provisioning;
    private final GatewayDeviceRepository gatewayRepository;
    private final DeviceStatusRepository deviceStatusRepository;
    private final LockerMqttService mqtt;
    private final ObjectMapper objectMapper;

    @Scheduled(
            fixedDelayString = "${app.iot.demo-sync-ms:60000}",
            initialDelayString = "${app.iot.demo-sync-initial-ms:5000}")
    public void syncApprovedDemoLockers() {
        List<LockerClient.DemoApprovedLocker> approved;
        try {
            ApiResponse<List<LockerClient.DemoApprovedLocker>> response = lockerClient.demoApprovedLockers();
            if (response == null || !response.success() || response.data() == null) {
                return;
            }
            approved = response.data();
        } catch (Exception ex) {
            log.debug("Demo locker sync skipped (locker-service unavailable): {}", ex.getMessage());
            return;
        }

        Set<Long> approvedIds = new HashSet<>();
        for (LockerClient.DemoApprovedLocker locker : approved) {
            if (locker == null || locker.lockerId() == null) {
                continue;
            }
            approvedIds.add(locker.lockerId());
            try {
                GatewayDeviceResponse gw = provisioning.ensureDemoGateway(locker.lockerId(), locker.boxCount());
                if (gw != null && GatewayProvisioningService.isVirtualMac(gw.macAddress())) {
                    syncDeviceStatusOnline(gw.macAddress(), locker.lockerId());
                    publishHeartbeatIfQuiet(locker.lockerId(), gw.macAddress());
                }
            } catch (Exception ex) {
                log.warn("Could not sync demo gateway for locker {}: {}", locker.lockerId(), ex.getMessage());
            }
        }

        // Nếu tủ demo bị xoá hoặc đang lập hồ sơ lắp đặt mới, nhả bộ điều khiển ảo nội bộ để tủ trở về trạng thái chờ.
        for (GatewayDevice device : gatewayRepository.findAll()) {
            if (device.getLockerId() != null
                    && GatewayProvisioningService.DEMO_VIRTUAL_FIRMWARE.equals(device.getFirmwareVersion())
                    && GatewayProvisioningService.isSimulationGateway(device)
                    && !approvedIds.contains(device.getLockerId())) {
                Long oldLockerId = device.getLockerId();
                device.setLockerId(null);
                device.setSetupStatus("CLEARED");
                gatewayRepository.save(device);
                log.info("Cleared internal demo gateway {} for locker {} (no longer approved demo)",
                        device.getMacAddress(), oldLockerId);
            }
        }
    }

    private void syncDeviceStatusOnline(String mac, Long lockerId) {
        DeviceStatus status = deviceStatusRepository.findByDeviceId(mac).orElseGet(() -> {
            DeviceStatus created = new DeviceStatus();
            created.setDeviceId(mac);
            return created;
        });
        status.setLockerId(lockerId);
        status.setStatus("ONLINE");
        status.setLastSeenAt(LocalDateTime.now());
        deviceStatusRepository.save(status);
    }

    /// Chỉ gửi heartbeat giả khi bộ điều khiển đã gán im lặng quá
    /// [LockerMqttService#EXTERNAL_CONTROLLER_WINDOW_SECONDS]: Pi / trạm thử kiosk ảo gửi mỗi 60 s, cửa sổ
    /// ngắn hơn chu kỳ đó sẽ chen heartbeat giả vào giữa hai heartbeat thật.
    private void publishHeartbeatIfQuiet(Long lockerId, String mac) {
        if (!mqtt.isConnected()
                || mqtt.hasRecentExternalHeartbeat(lockerId, LockerMqttService.EXTERNAL_CONTROLLER_WINDOW_SECONDS)) {
            return;
        }
        try {
            ObjectNode payload = objectMapper.createObjectNode();
            payload.put("macAddress", mac);
            payload.put("status", "ONLINE");
            payload.put("hardware", "simulation");
            payload.put("source", "iot-demo-sync");
            mqtt.publish("cabinet/" + lockerId + "/heartbeat", payload);
        } catch (Exception ex) {
            log.debug("Demo MQTT heartbeat skipped for locker {}: {}", lockerId, ex.getMessage());
        }
    }
}
