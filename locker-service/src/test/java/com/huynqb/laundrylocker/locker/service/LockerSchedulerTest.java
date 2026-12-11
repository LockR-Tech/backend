package com.huynqb.laundrylocker.locker.service;

import com.huynqb.laundrylocker.locker.settings.LockerSettingsCatalog;
import com.huynqb.laundrylocker.locker.settings.TestLockerRules;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/// Giờ gửi nhắc lịch kiểm tra định kỳ do admin cấu hình: chạy 1 lần mỗi ngày từ giờ đó.
class LockerSchedulerTest {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    private static ZonedDateTime at(int day, int hour, int minute) {
        return ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, VN);
    }

    @Test
    void defaultReminderTimeIsSevenAm() {
        assertEquals(LocalTime.of(7, 0), TestLockerRules.defaults().scheduleReminderTime());
        assertEquals(1, TestLockerRules.defaults().scheduleReminderLeadDays());
    }

    @Test
    void remindsOnceADayFromTheConfiguredTime() {
        LockerService service = mock(LockerService.class);
        LockerScheduler scheduler = new LockerScheduler(service,
                TestLockerRules.of(Map.of(LockerSettingsCatalog.SCHEDULE_REMINDER_TIME, "08:30")));

        assertFalse(scheduler.remindDueSchedulesAt(at(11, 8, 29)));
        assertTrue(scheduler.remindDueSchedulesAt(at(11, 8, 30)));
        assertFalse(scheduler.remindDueSchedulesAt(at(11, 9, 0)));
        assertFalse(scheduler.remindDueSchedulesAt(at(12, 7, 0)));
        assertTrue(scheduler.remindDueSchedulesAt(at(12, 23, 59)));

        verify(service, times(2)).remindDueSchedules();
    }

    @Test
    void failedRunIsRetriedTheSameDay() {
        LockerService service = mock(LockerService.class);
        when(service.remindDueSchedules()).thenThrow(new RuntimeException("db down")).thenReturn(0);
        LockerScheduler scheduler = new LockerScheduler(service, TestLockerRules.defaults());

        assertFalse(scheduler.remindDueSchedulesAt(at(11, 7, 0)));
        assertTrue(scheduler.remindDueSchedulesAt(at(11, 7, 1)));
        assertFalse(scheduler.remindDueSchedulesAt(at(11, 7, 2)));
    }

    @Test
    void leadHoursRoundUpToWholeDays() {
        assertEquals(0, TestLockerRules.of(Map.of(LockerSettingsCatalog.SCHEDULE_REMINDER_LEAD_HOURS, 0))
                .scheduleReminderLeadDays());
        assertEquals(1, TestLockerRules.of(Map.of(LockerSettingsCatalog.SCHEDULE_REMINDER_LEAD_HOURS, 6))
                .scheduleReminderLeadDays());
        assertEquals(2, TestLockerRules.of(Map.of(LockerSettingsCatalog.SCHEDULE_REMINDER_LEAD_HOURS, 25))
                .scheduleReminderLeadDays());
        assertEquals(3, TestLockerRules.of(Map.of(LockerSettingsCatalog.SCHEDULE_REMINDER_LEAD_HOURS, 72))
                .scheduleReminderLeadDays());
    }
}
