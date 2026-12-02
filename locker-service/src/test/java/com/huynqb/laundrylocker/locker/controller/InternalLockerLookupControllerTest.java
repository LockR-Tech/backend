package com.huynqb.laundrylocker.locker.controller;

import com.huynqb.laundrylocker.locker.repository.LockerReportRepository;
import com.huynqb.laundrylocker.locker.service.LockerLookupService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/// iot-service hỏi "KTV này có đang giữ phiếu của tủ không" trước khi cho dùng lệnh an toàn (F3-G19).
class InternalLockerLookupControllerTest {

    private final LockerReportRepository reports = mock(LockerReportRepository.class);
    private final InternalLockerLookupController controller =
            new InternalLockerLookupController(mock(LockerLookupService.class), reports);

    @Test
    void onlyAnInProgressReportAssignedToTheUserCounts() {
        when(reports.existsByLockerIdAndAssignedToUserIdAndStatus(7L, 42L, "IN_PROGRESS")).thenReturn(true);
        assertEquals(true, controller.holdsActiveReport(7L, 42L).data());
        assertEquals(false, controller.holdsActiveReport(7L, 43L).data());
        assertEquals(false, controller.holdsActiveReport(7L, null).data());
    }
}
