package com.huynqb.laundrylocker.iot.service;

import com.huynqb.laundrylocker.iot.client.LockerClient;
import com.huynqb.laundrylocker.iot.model.BoxHardwareStatus;
import com.huynqb.laundrylocker.iot.repository.BoxHardwareStatusRepository;
import com.huynqb.laundrylocker.iot.settings.TestIotRules;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/// F3-G26: cửa ô mở quá thời gian cho phép ⇒ báo một lần cho mỗi lần mở.
class DoorLeftOpenAlertJobTest {

    private final BoxHardwareStatusRepository repository = mock(BoxHardwareStatusRepository.class);
    private final LockerClient lockerClient = mock(LockerClient.class);
    private final DoorLeftOpenAlertJob job = new DoorLeftOpenAlertJob(
            repository, lockerClient, TestIotRules.of(Map.of("app.iot.door-left-open-alert-seconds", 120)));

    private static BoxHardwareStatus open(long boxId, LocalDateTime since) {
        BoxHardwareStatus hw = new BoxHardwareStatus();
        hw.setBoxId(boxId);
        hw.setLockerId(7L);
        hw.setHwState("OPEN");
        hw.setLastReportedAt(since);
        hw.setOpenSince(since);
        return hw;
    }

    @Test
    void reportsDoorOpenPastThresholdOnce() {
        LocalDateTime since = LocalDateTime.now().minusMinutes(5);
        when(repository.findByHwStateAndOpenSinceBeforeAndDoorAlertSentAtIsNull(eq("OPEN"), any()))
                .thenReturn(List.of(open(42L, since)));
        when(repository.claimDoorAlert(eq(42L), eq(since), any())).thenReturn(1);

        assertEquals(1, job.alertDoorsLeftOpen());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> body = ArgumentCaptor.forClass(Map.class);
        verify(lockerClient).doorLeftOpen(eq(42L), body.capture());
        assertEquals(7L, body.getValue().get("lockerId"));
        assertTrue(((Long) body.getValue().get("openSeconds")) >= 299);
        verify(repository, never()).releaseDoorAlert(any(), any());
    }

    @Test
    void cutoffUsesAdminThreshold() {
        when(repository.findByHwStateAndOpenSinceBeforeAndDoorAlertSentAtIsNull(eq("OPEN"), any())).thenReturn(List.of());
        LocalDateTime before = LocalDateTime.now();

        job.alertDoorsLeftOpen();

        ArgumentCaptor<LocalDateTime> cutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(repository).findByHwStateAndOpenSinceBeforeAndDoorAlertSentAtIsNull(eq("OPEN"), cutoff.capture());
        long secondsBack = java.time.Duration.between(cutoff.getValue(), before).getSeconds();
        assertTrue(secondsBack >= 119 && secondsBack <= 121, "cutoff ≈ 120 s trước: " + secondsBack);
    }

    @Test
    void skipsWhenDoorClosedOrAlreadyClaimed() {
        LocalDateTime since = LocalDateTime.now().minusMinutes(3);
        when(repository.findByHwStateAndOpenSinceBeforeAndDoorAlertSentAtIsNull(eq("OPEN"), any()))
                .thenReturn(List.of(open(42L, since)));
        when(repository.claimDoorAlert(eq(42L), eq(since), any())).thenReturn(0);

        assertEquals(0, job.alertDoorsLeftOpen());

        verify(lockerClient, never()).doorLeftOpen(any(), anyMap());
    }

    @Test
    void releasesClaimWhenLockerServiceFails() {
        LocalDateTime since = LocalDateTime.now().minusMinutes(3);
        when(repository.findByHwStateAndOpenSinceBeforeAndDoorAlertSentAtIsNull(eq("OPEN"), any()))
                .thenReturn(List.of(open(42L, since)));
        when(repository.claimDoorAlert(eq(42L), eq(since), any())).thenReturn(1);
        when(lockerClient.doorLeftOpen(eq(42L), anyMap())).thenThrow(new RuntimeException("locker-service down"));

        assertEquals(0, job.alertDoorsLeftOpen());

        verify(repository).releaseDoorAlert(eq(42L), any());
    }

    @Test
    void openSinceIsSetOnlyOnTransitionAndClearedWhenDoorCloses() {
        LocalDateTime first = LocalDateTime.of(2026, 12, 9, 10, 0);
        BoxHardwareStatus hw = new BoxHardwareStatus();
        hw.setHwState("OPEN");
        hw.setLastReportedAt(first);
        IotService.trackDoorOpenSince(hw);
        assertEquals(first, hw.getOpenSince());

        // Tủ báo OPEN lặp lại ⇒ giữ mốc cũ.
        hw.setLastReportedAt(first.plusMinutes(1));
        IotService.trackDoorOpenSince(hw);
        assertEquals(first, hw.getOpenSince());

        hw.setDoorAlertSentAt(first.plusMinutes(2));
        hw.setHwState("CLOSED");
        IotService.trackDoorOpenSince(hw);
        assertNull(hw.getOpenSince());
        assertNull(hw.getDoorAlertSentAt());
    }
}
