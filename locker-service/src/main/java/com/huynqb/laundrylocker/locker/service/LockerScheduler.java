package com.huynqb.laundrylocker.locker.service;

import com.huynqb.laundrylocker.locker.settings.LockerRules;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;

@Slf4j
@Component
@RequiredArgsConstructor
public class LockerScheduler {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final LockerService lockerService;
    private final LockerRules rules;

    /// Ngày (giờ VN) đã chạy nhắc lịch kiểm tra định kỳ thành công trên instance này.
    private volatile LocalDate lastReminderDay;

    // Backstop only: order-service's own sweep (every 15 min) already releases
    // a box when it auto-cancels the unconfirmed order holding it. This just
    // catches boxes left RESERVED if that sweep is ever down.
    @Scheduled(cron = "${app.locker.reserved-sweep-cron:0 0 * * * *}")
    public void sweepExpiredReservations() {
        try {
            int released = lockerService.sweepExpiredReservations();
            if (released > 0) {
                log.warn("Reserved-TTL backstop sweep released {} box(es)", released);
            }
        } catch (Exception ex) {
            log.warn("Reserved-TTL backstop sweep failed: {}", ex.getMessage());
        }
    }

    // Đơn có hàng nằm trong ô đang có phiếu sự cố mở phải được order-service dừng phí. Lần báo lúc tạo
    // phiếu có thể hỏng (order-service tạm ngừng) hoặc phiếu có từ trước bản này — quét lại định kỳ.
    @Scheduled(fixedDelayString = "${app.locker.box-incident-sync-ms:600000}", initialDelay = 90000)
    public void syncOpenBoxIncidents() {
        try {
            int synced = lockerService.syncOpenBoxIncidentsToOrders();
            if (synced > 0) {
                log.info("Synced {} open box incident(s) to their orders", synced);
            }
        } catch (Exception ex) {
            log.warn("Box incident sync failed: {}", ex.getMessage());
        }
    }

    // Ô chờ KTV kiểm tra quá hạn giữ (cấu hình admin) thì trả về hoạt động, phiếu vẫn mở.
    @Scheduled(fixedDelayString = "${app.locker.pending-check-release-ms:900000}", initialDelay = 120000)
    public void releaseStalePendingChecks() {
        try {
            int released = lockerService.releaseStalePendingChecks();
            if (released > 0) {
                log.info("Released {} box(es) left waiting for a technician check", released);
            }
        } catch (Exception ex) {
            log.warn("Pending-check release failed: {}", ex.getMessage());
        }
    }

    // Giờ VN (JVM chạy UTC). Mỗi phút xem đã tới "Giờ gửi nhắc lịch kiểm tra định kỳ" (admin cấu hình, mặc định
    // 07:00) chưa; tới giờ thì chạy nhắc 1 lần trong ngày: nhắc KTV trước hạn / trong ngày hạn / mỗi ngày quá hạn
    // và cảnh báo Admin khi lịch quá hạn nhiều ngày. Khởi động lại sau giờ nhắc thì chạy bù ngay; nhiều instance
    // cùng chạy không nhắc trùng vì mỗi lịch chỉ được đánh dấu đã nhắc 1 lần mỗi ngày trong DB.
    @Scheduled(cron = "${app.maintenance.schedule-reminder-tick-cron:0 * * * * *}", zone = "Asia/Ho_Chi_Minh")
    public void remindDueSchedules() {
        remindDueSchedulesAt(ZonedDateTime.now(VN_ZONE));
    }

    /// Chạy nhắc nếu đã tới giờ gửi nhắc và hôm nay (giờ VN) chưa chạy thành công. Lỗi ⇒ phút sau thử lại.
    boolean remindDueSchedulesAt(ZonedDateTime nowVn) {
        LocalDate today = nowVn.toLocalDate();
        if (today.equals(lastReminderDay) || nowVn.toLocalTime().isBefore(rules.scheduleReminderTime())) {
            return false;
        }
        try {
            int reminded = lockerService.remindDueSchedules();
            lastReminderDay = today;
            if (reminded > 0) {
                log.info("Reminded technicians about {} due maintenance schedule(s)", reminded);
            }
            return true;
        } catch (Exception ex) {
            log.warn("Maintenance schedule reminder failed: {}", ex.getMessage());
            return false;
        }
    }
}
