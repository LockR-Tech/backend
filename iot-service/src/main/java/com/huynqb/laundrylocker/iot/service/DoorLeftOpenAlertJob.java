package com.huynqb.laundrylocker.iot.service;

import com.huynqb.laundrylocker.iot.client.LockerClient;
import com.huynqb.laundrylocker.iot.model.BoxHardwareStatus;
import com.huynqb.laundrylocker.iot.repository.BoxHardwareStatusRepository;
import com.huynqb.laundrylocker.iot.settings.IotRules;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;

/// F3-G26 — cửa ô quên đóng. Cảm biến cửa báo OPEN liên tục quá "Báo cửa ô quên đóng sau" (admin chỉnh,
/// mặc định 2 phút) ⇒ nhờ locker-service báo KTV phụ trách tủ và người có đơn đang giữ ô. Mỗi lần mở cửa chỉ
/// báo một lần: nhận việc bằng một câu UPDATE có điều kiện trước khi gọi, gọi lỗi thì trả lại cho lượt sau.
@Component
@RequiredArgsConstructor
@Slf4j
public class DoorLeftOpenAlertJob {

    private final BoxHardwareStatusRepository repository;
    private final LockerClient lockerClient;
    private final IotRules rules;

    @Scheduled(
            fixedDelayString = "${app.iot.door-left-open-check-ms:30000}",
            initialDelayString = "${app.iot.door-left-open-check-ms:30000}")
    public int alertDoorsLeftOpen() {
        // Mốc thời gian cắt về mili-giây: giá trị ghi xuống phải khớp đúng khi so lại ở releaseDoorAlert.
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime cutoff = now.minusSeconds(rules.doorLeftOpenAlertSeconds());
        int sent = 0;
        for (BoxHardwareStatus hw : repository.findByHwStateAndOpenSinceBeforeAndDoorAlertSentAtIsNull("OPEN", cutoff)) {
            if (hw.getBoxId() == null || hw.getOpenSince() == null) {
                continue;
            }
            if (repository.claimDoorAlert(hw.getBoxId(), hw.getOpenSince(), now) == 0) {
                continue; // cửa vừa đóng, hoặc máy khác đã nhận báo lần mở này
            }
            Map<String, Object> body = new HashMap<>();
            body.put("lockerId", hw.getLockerId());
            body.put("openSince", hw.getOpenSince().toString());
            body.put("openSeconds", Math.max(0, Duration.between(hw.getOpenSince(), now).getSeconds()));
            try {
                lockerClient.doorLeftOpen(hw.getBoxId(), body);
                sent++;
            } catch (Exception ex) {
                repository.releaseDoorAlert(hw.getBoxId(), now);
                log.warn("Could not report box {} left open: {}", hw.getBoxId(), ex.getMessage());
            }
        }
        if (sent > 0) {
            log.info("Reported {} box door(s) left open", sent);
        }
        return sent;
    }
}
