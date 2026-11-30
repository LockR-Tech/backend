package com.huynqb.laundrylocker.payment.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Khoá theo mã giao dịch ngân hàng chạy trên PostgreSQL thật (H2 không có pg_advisory_xact_lock).
@Testcontainers(disabledWithoutDocker = true)
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class BankTransactionLockContainerTest {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    @Autowired
    PaymentRepository repository;

    @Autowired
    PlatformTransactionManager transactionManager;

    /// Bản thứ hai của cùng mã giao dịch phải chờ tới khi bản thứ nhất commit; mã khác không phải chờ.
    @Test
    void sameBankTransactionWaitsForTheFirstCommitOtherTransactionsDoNot() throws Exception {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        CountDownLatch firstHoldsLock = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            Future<?> first = pool.submit(() -> tx.executeWithoutResult(status -> {
                repository.lockBankTransaction("FT26113000001");
                firstHoldsLock.countDown();
                await(releaseFirst);
            }));
            assertTrue(firstHoldsLock.await(30, TimeUnit.SECONDS));

            Future<?> same = pool.submit(() -> tx.executeWithoutResult(status -> repository.lockBankTransaction("FT26113000001")));
            Future<?> other = pool.submit(() -> tx.executeWithoutResult(status -> repository.lockBankTransaction("FT26113000002")));

            other.get(10, TimeUnit.SECONDS);
            Thread.sleep(500);
            assertFalse(same.isDone(), "the copy of the same bank transaction must wait for the first commit");

            releaseFirst.countDown();
            first.get(10, TimeUnit.SECONDS);
            same.get(10, TimeUnit.SECONDS);
        } finally {
            releaseFirst.countDown();
            pool.shutdownNow();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
