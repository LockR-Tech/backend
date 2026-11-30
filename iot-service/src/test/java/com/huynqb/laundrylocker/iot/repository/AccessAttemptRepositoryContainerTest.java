package com.huynqb.laundrylocker.iot.repository;

import com.huynqb.laundrylocker.iot.model.AccessAttempt;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Bộ đếm nhập sai theo ô chạy trên PostgreSQL thật, với schema do Flyway của iot-service tạo.
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AccessAttemptRepositoryContainerTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = AccessAttempt.class)
    @EnableJpaRepositories(basePackageClasses = AccessAttemptRepository.class)
    static class Config {
    }

    @Autowired
    AccessAttemptRepository repository;

    @BeforeEach
    void clean() {
        repository.deleteAll();
    }

    private int fail(long boxId) {
        LocalDateTime now = LocalDateTime.now();
        return repository.countFailure(boxId, 5, now.plusMinutes(15), now);
    }

    @Test
    void countsAndLocksAtTheLimit() {
        for (int i = 1; i <= 4; i++) {
            assertEquals(i, fail(9002L));
            assertNull(repository.findById(9002L).orElseThrow().getLockedUntil());
        }
        assertEquals(5, fail(9002L));
        assertNotNull(repository.findById(9002L).orElseThrow().getLockedUntil());
        assertEquals(1, fail(9003L));
    }

    @Test
    void parallelFailuresAreAllCounted() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(20);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            results.add(pool.submit(() -> fail(9002L)));
        }
        for (Future<Integer> result : results) {
            result.get();
        }
        pool.shutdown();

        AccessAttempt attempt = repository.findById(9002L).orElseThrow();
        assertEquals(20, attempt.getFailedCount());
        assertTrue(attempt.getLockedUntil().isAfter(LocalDateTime.now().plusMinutes(10)));
    }

    @Test
    void rightCodeClearsTheCounterButNotARunningLock() {
        fail(9002L);
        assertEquals(1, repository.clearUnlessLocked(9002L, LocalDateTime.now()));
        assertTrue(repository.findById(9002L).isEmpty());

        for (int i = 0; i < 5; i++) {
            fail(9002L);
        }
        assertEquals(0, repository.clearUnlessLocked(9002L, LocalDateTime.now()));
        assertEquals(1, repository.clearUnlessLocked(9002L, LocalDateTime.now().plusMinutes(16)));
    }
}
