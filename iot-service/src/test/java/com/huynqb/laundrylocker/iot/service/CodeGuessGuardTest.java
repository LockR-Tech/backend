package com.huynqb.laundrylocker.iot.service;

import com.huynqb.laundrylocker.iot.settings.TestIotRules;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CodeGuessGuardTest {

    private static final String IP = "203.0.113.5";
    private Instant now = Instant.parse("2026-11-30T08:00:00Z");
    private CodeGuessGuard guard;

    @BeforeEach
    void setUp() {
        guard = new CodeGuessGuard(TestIotRules.of(
                Map.of("app.iot.lockout.max-attempts", 5, "app.iot.lockout.minutes", 15)));
        guard.setClock(new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneId.of("UTC");
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now;
            }
        });
    }

    private boolean wrong() {
        try (CodeGuessGuard.Attempt attempt = guard.start(IP)) {
            return attempt.wrong();
        }
    }

    private boolean right() {
        try (CodeGuessGuard.Attempt attempt = guard.start(IP)) {
            return !attempt.locked() && !attempt.busy();
        }
    }

    @Test
    void locksAtTheConfiguredCountAndOpensAfterTheConfiguredTime() {
        for (int i = 0; i < 4; i++) {
            assertFalse(wrong());
        }
        assertTrue(wrong());
        assertTrue(guard.start(IP).locked());
        assertEquals(PausedRetryGate.RETRY_SECONDS, guard.secondsLeft(IP));

        // Hết thời gian khoá (không ai nhập sai thêm) thì đếm lại từ đầu.
        now = now.plus(Duration.ofMinutes(15));
        assertTrue(right());
        assertFalse(wrong());
    }

    /// F2-G15: một người nhập bừa làm nơi gọi bị khoá, người có mã đúng tới sau vẫn mở được.
    @Test
    void rightCodeStillOpensWhileLockedAfterAShortWait() {
        for (int i = 0; i < 5; i++) {
            wrong();
        }
        now = now.plusSeconds(10);
        assertTrue(guard.start(IP).locked());
        assertEquals(10, guard.secondsLeft(IP));

        now = now.plusSeconds(10);
        assertTrue(right());
        // Mã đúng không bắt người sau đợi: bước tiếp theo (xác nhận bỏ hàng…) chạy ngay.
        assertTrue(right());
        // Vẫn đang khoá: nhập sai tiếp lại phải đợi.
        assertTrue(wrong());
        assertTrue(guard.start(IP).locked());
    }

    @Test
    void whileLockedGuessingIsSlowedToOneCodePerWait() {
        for (int i = 0; i < 5; i++) {
            wrong();
        }
        int checked = 0;
        for (int second = 0; second < 300; second++) {
            try (CodeGuessGuard.Attempt attempt = guard.start(IP)) {
                if (!attempt.locked() && !attempt.busy()) {
                    checked++;
                    assertTrue(attempt.wrong());
                }
            }
            now = now.plusSeconds(1);
        }
        // 5 phút dò liên tục chỉ kiểm được một mã mỗi 20 giây (lần đầu cũng phải đợi sau lần sai thứ 5).
        assertEquals(300 / PausedRetryGate.RETRY_SECONDS - 1, checked);
    }

    @Test
    void whileLockedOnlyOneCodeIsCheckedAtATime() {
        for (int i = 0; i < 5; i++) {
            wrong();
        }
        now = now.plusSeconds(PausedRetryGate.RETRY_SECONDS);
        try (CodeGuessGuard.Attempt first = guard.start(IP)) {
            assertFalse(first.locked());
            assertTrue(guard.start(IP).locked());
        }
        assertTrue(right());
    }

    /// Lần sai trong lúc khoá tính lại thời gian khoá: dò mãi thì khoá mãi.
    @Test
    void wrongCodeWhileLockedExtendsTheLock() {
        for (int i = 0; i < 5; i++) {
            wrong();
        }
        now = now.plus(Duration.ofMinutes(14));
        assertTrue(wrong());
        now = now.plus(Duration.ofMinutes(14));
        assertTrue(wrong());
    }

    @Test
    void occasionalMistakesOutsideTheWindowDoNotLock() {
        for (int i = 0; i < 12; i++) {
            assertFalse(wrong());
            now = now.plus(Duration.ofMinutes(4));
        }
    }

    @Test
    void rightCodeDoesNotResetTheCount() {
        for (int i = 0; i < 4; i++) {
            assertFalse(wrong());
            assertTrue(right());
        }
        assertTrue(wrong());
    }

    @Test
    void callWithoutAddressIsNotLimited() {
        for (int i = 0; i < 20; i++) {
            try (CodeGuessGuard.Attempt attempt = guard.start(" ")) {
                assertFalse(attempt.locked());
                assertFalse(attempt.wrong());
            }
        }
    }

    /// 20 mã sai gửi cùng lúc: chỉ được kiểm đúng số lần cho phép, phần còn lại không tra mã.
    @Test
    void parallelAttemptsCannotExceedTheAllowedCount() throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        CountDownLatch allStarted = new CountDownLatch(20);
        ExecutorService pool = Executors.newFixedThreadPool(20);
        List<Future<Boolean>> results = new ArrayList<>();
        Callable<Boolean> guess = () -> {
            go.await();
            try (CodeGuessGuard.Attempt attempt = guard.start(IP)) {
                boolean checked = !attempt.locked() && !attempt.busy();
                allStarted.countDown();
                allStarted.await();
                attempt.wrong();
                return checked;
            }
        };
        for (int i = 0; i < 20; i++) {
            results.add(pool.submit(guess));
        }
        go.countDown();
        int checked = 0;
        for (Future<Boolean> result : results) {
            checked += result.get() ? 1 : 0;
        }
        pool.shutdown();

        assertEquals(5, checked);
        assertTrue(guard.start(IP).locked());
    }
}
