package com.huynqb.laundrylocker.assistant.chat;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ActiveRoleTest {

    @Test
    void requestedRoleIsUsedOnlyWhenTheAccountHasIt() {
        List<String> held = List.of("CUSTOMER", "LOCKER_TECHNICIAN");

        assertEquals("LOCKER_TECHNICIAN", ActiveRole.resolve("locker_technician", held));
        assertTrue(ActiveRole.chosen("LOCKER_TECHNICIAN", held));
        assertEquals("CUSTOMER", ActiveRole.resolve("ADMIN", held), "cannot claim a role the JWT lacks");
        assertFalse(ActiveRole.chosen("ADMIN", held));
    }

    @Test
    void withoutARequestCustomersComeFirst() {
        assertEquals("CUSTOMER", ActiveRole.resolve(null, List.of("LOCKER_TECHNICIAN", "CUSTOMER")));
        assertEquals("DRONE_TECHNICIAN", ActiveRole.resolve(null, List.of("DRONE_TECHNICIAN")));
        assertEquals("ADMIN", ActiveRole.resolve("", List.of("ADMIN")));
        assertEquals("CUSTOMER", ActiveRole.resolve(null, List.of("ROLE_USER")));
        assertNull(ActiveRole.resolve(null, List.of()));
        assertNull(ActiveRole.resolve("STAFF", List.of("STAFF")));
    }
}
