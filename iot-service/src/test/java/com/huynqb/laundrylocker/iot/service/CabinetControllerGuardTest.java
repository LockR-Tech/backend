package com.huynqb.laundrylocker.iot.service;

import com.huynqb.laundrylocker.iot.model.GatewayDevice;
import com.huynqb.laundrylocker.iot.repository.GatewayDeviceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CabinetControllerGuardTest {

    static final String MAC = "2C:CF:67:DB:C5:C3";
    static final String TOPIC = "cabinet/5/locker/0/status";

    GatewayDeviceRepository repository;
    CabinetControllerGuard guard;
    final AtomicLong now = new AtomicLong(1_000_000);

    @BeforeEach
    void setUp() {
        repository = mock(GatewayDeviceRepository.class);
        guard = new CabinetControllerGuard(repository);
        guard.clock = now::get;
    }

    static Optional<GatewayDevice> device(String mac) {
        GatewayDevice device = new GatewayDevice();
        device.setMacAddress(mac);
        device.setLockerId(5L);
        return Optional.of(device);
    }

    @Test
    void cabinetWithoutControllerAcceptsAnySource() {
        when(repository.findByLockerId(5L)).thenReturn(Optional.empty());

        assertTrue(guard.accepts(5L, null, TOPIC));
        assertTrue(guard.accepts(5L, "02:00:00:00:00:01", TOPIC));
        assertTrue(guard.accepts(null, null, TOPIC), "topic without a cabinet id is not filtered");
    }

    @Test
    void assignedCabinetAcceptsOnlyItsController() {
        when(repository.findByLockerId(5L)).thenReturn(device(MAC));

        assertTrue(guard.accepts(5L, MAC, TOPIC));
        assertTrue(guard.accepts(5L, " " + MAC.toLowerCase() + " ", TOPIC));
        assertFalse(guard.accepts(5L, null, TOPIC));
        assertFalse(guard.accepts(5L, "", TOPIC));
        assertFalse(guard.accepts(5L, "02:00:00:00:00:01", TOPIC));
    }

    @Test
    void assignmentIsCachedThenRefreshed() {
        when(repository.findByLockerId(5L)).thenReturn(Optional.empty());
        assertTrue(guard.accepts(5L, null, TOPIC));

        when(repository.findByLockerId(5L)).thenReturn(device(MAC));
        assertTrue(guard.accepts(5L, null, TOPIC), "still cached");
        verify(repository, times(1)).findByLockerId(5L);

        now.addAndGet(CabinetControllerGuard.CACHE_MS);
        assertFalse(guard.accepts(5L, null, TOPIC), "new assignment applies after the cache expires");
        verify(repository, times(2)).findByLockerId(5L);
    }

    @Test
    void lookupFailureKeepsLastKnownController() {
        when(repository.findByLockerId(5L)).thenReturn(device(MAC));
        assertFalse(guard.accepts(5L, null, TOPIC));

        now.addAndGet(CabinetControllerGuard.CACHE_MS);
        when(repository.findByLockerId(5L)).thenThrow(new IllegalStateException("db down"));
        assertFalse(guard.accepts(5L, null, TOPIC));
        assertTrue(guard.accepts(5L, MAC, TOPIC));
    }

    @Test
    void lookupFailureWithNothingKnownAccepts() {
        when(repository.findByLockerId(5L)).thenThrow(new IllegalStateException("db down"));

        assertTrue(guard.accepts(5L, null, TOPIC), "a cabinet keeps working while the database is unreachable");
    }
}
