package com.huynqb.laundrylocker.order.settings;

import com.huynqb.laundrylocker.common.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DroneFlightRulesTest {

    @Test
    void flightsAreUnrestrictedByDefault() {
        OrderRules rules = TestOrderRules.defaults();

        assertTrue(rules.droneFlightAllowedAt(0));
        assertTrue(rules.droneFlightAllowedAt(23));
        assertFalse(rules.droneFlightsSuspended());
    }

    @Test
    void configuredWindowIsStartInclusiveEndExclusive() {
        OrderRules rules = TestOrderRules.of(Map.of(
                OrderSettingsCatalog.DRONE_FLIGHT_START_HOUR, 6,
                OrderSettingsCatalog.DRONE_FLIGHT_END_HOUR, 18));

        assertFalse(rules.droneFlightAllowedAt(5));
        assertTrue(rules.droneFlightAllowedAt(6));
        assertTrue(rules.droneFlightAllowedAt(17));
        assertFalse(rules.droneFlightAllowedAt(18));
    }

    @Test
    void anInvertedWindowIsTreatedAsUnrestrictedInsteadOfGroundingTheFleet() {
        OrderRules rules = TestOrderRules.of(Map.of(
                OrderSettingsCatalog.DRONE_FLIGHT_START_HOUR, 20,
                OrderSettingsCatalog.DRONE_FLIGHT_END_HOUR, 6));

        assertTrue(rules.droneFlightAllowedAt(12));
    }

    /// F1-G24 — bán kính "đáp đúng tủ" là số thập phân 0,3–3 m, mặc định 3 m (trước 2–500 m, mặc định 30 m).
    @Test
    void arrivalRadiusIsDecimalBetweenThirtyCentimetresAndThreeMetres() {
        assertEquals(3.0, TestOrderRules.defaults().telemetryArrivalRadiusM());
        assertEquals(0.3, TestOrderRules.of(Map.of(OrderSettingsCatalog.TELEMETRY_ARRIVAL_RADIUS, "0.3"))
                .telemetryArrivalRadiusM());
        assertEquals(1.5, TestOrderRules.of(Map.of(OrderSettingsCatalog.TELEMETRY_ARRIVAL_RADIUS, "1.5"))
                .telemetryArrivalRadiusM());

        for (String outOfRange : new String[] {"0.2", "3.1", "30"}) {
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> TestOrderRules.of(Map.of(OrderSettingsCatalog.TELEMETRY_ARRIVAL_RADIUS, outOfRange)));
            assertEquals("SETTING_INVALID", ex.getCode());
        }
    }
}
