package com.huynqb.laundrylocker.notification.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// F1-G22: thông báo chặng drone bay về (đang về / quá hạn / đã về trạm) gửi KTV đã phóng chuyến và admin. Trước đây
/// dùng loại `DRONE_DELIVERY_STATUS_CHANGED` của khách nên hộp thư KTV drone lọc mất.
class NotificationRoleScopeDroneReturnTest {

    private static final String TYPE = "DRONE_RETURN_FLIGHT";

    @Test
    void returnFlightNoticeShowsForDroneTechniciansAndAdmins() {
        assertTrue(NotificationRoleScope.matchesRole(TYPE, "ORDER", "DRONE_TECHNICIAN"));
        assertTrue(NotificationRoleScope.matchesRole(TYPE, "ORDER", "ADMIN"));
        assertFalse(NotificationRoleScope.matchesRole(TYPE, "ORDER", "CUSTOMER"));
        assertFalse(NotificationRoleScope.matchesRole(TYPE, "ORDER", "LOCKER_TECHNICIAN"));
    }

    /// F1-G23 — bản gửi KTV tủ phụ trách trạm về: hiện ở hộp thư KTV tủ, không lẫn sang KTV drone hay khách.
    @Test
    void stationReturnNoticeShowsForLockerTechniciansOnly() {
        String station = "DRONE_RETURN_STATION";
        assertTrue(NotificationRoleScope.matchesRole(station, "ORDER", "LOCKER_TECHNICIAN"));
        assertTrue(NotificationRoleScope.matchesRole(station, "ORDER", "ADMIN"));
        assertFalse(NotificationRoleScope.matchesRole(station, "ORDER", "DRONE_TECHNICIAN"));
        assertFalse(NotificationRoleScope.matchesRole(station, "ORDER", "CUSTOMER"));
    }
}
