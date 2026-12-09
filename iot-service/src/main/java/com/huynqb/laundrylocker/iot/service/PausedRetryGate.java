package com.huynqb.laundrylocker.iot.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/// Lúc đang khoá chống dò mã (theo nơi gọi hoặc theo ô), vẫn kiểm mã nhưng chậm lại thay vì từ chối hẳn (F2-G15):
/// người có đơn thật tới sau một người nhập bừa vẫn mở được bằng mã đúng, còn người dò mã chỉ thử được vài mã mỗi
/// phút. Mỗi lúc chỉ một lần kiểm; một lần nhập sai bắt lần kiểm sau đợi [#RETRY_SECONDS] giây. Mã đúng không bắt
/// ai đợi, nên bước tiếp theo của chính người đó (xác nhận đã bỏ hàng, kết thúc thuê…) không bị chậm.
///
/// Lưu trong bộ nhớ (một instance iot-service), như [CodeGuessGuard].
final class PausedRetryGate {

    static final int RETRY_SECONDS = 20;
    static final int MAX_TRACKED = 10_000;

    private final Map<String, Slot> slots = new ConcurrentHashMap<>();
    private Clock clock = Clock.systemUTC();

    void setClock(Clock clock) {
        this.clock = clock;
    }

    /// Một lượt kiểm mã; null khi đang có lần kiểm khác hoặc chưa hết thời gian đợi sau lần sai trước.
    Pass enter(String key) {
        Instant now = clock.instant();
        if (slots.size() >= MAX_TRACKED) {
            slots.values().removeIf(slot -> !slot.checking && slot.ready(now));
        }
        boolean[] entered = new boolean[1];
        slots.compute(key, (k, existing) -> {
            Slot slot = existing == null ? new Slot() : existing;
            if (!slot.checking && slot.ready(now)) {
                slot.checking = true;
                entered[0] = true;
            }
            return slot;
        });
        return entered[0] ? new Pass(key) : null;
    }

    /// Bắt lần kiểm sau đợi [#RETRY_SECONDS] giây (lần nhập sai vừa làm khoá bắt đầu).
    void holdOff(String key) {
        Instant next = clock.instant().plusSeconds(RETRY_SECONDS);
        slots.compute(key, (k, existing) -> {
            Slot slot = existing == null ? new Slot() : existing;
            slot.nextTryAt = next;
            return slot;
        });
    }

    /// Số giây còn phải đợi, làm tròn lên, ít nhất 1.
    long secondsLeft(String key) {
        Slot slot = slots.get(key);
        Instant next = slot == null ? null : slot.nextTryAt;
        long millis = next == null ? 0 : Duration.between(clock.instant(), next).toMillis();
        return Math.max(1, (millis + 999) / 1000);
    }

    private void leave(String key, boolean wrong) {
        Instant now = clock.instant();
        slots.computeIfPresent(key, (k, slot) -> {
            slot.checking = false;
            if (wrong) {
                slot.nextTryAt = now.plusSeconds(RETRY_SECONDS);
            }
            return slot.ready(now) ? null : slot;
        });
    }

    private static final class Slot {
        private volatile boolean checking;
        private volatile Instant nextTryAt;

        private boolean ready(Instant now) {
            return nextTryAt == null || !nextTryAt.isAfter(now);
        }
    }

    /// Lượt kiểm đang giữ; đóng ngay khi biết mã đúng hay sai.
    final class Pass implements AutoCloseable {
        private final String key;
        private boolean open = true;

        private Pass(String key) {
            this.key = key;
        }

        /// Mã sai: lần kiểm sau phải đợi.
        void wrong() {
            end(true);
        }

        @Override
        public void close() {
            end(false);
        }

        private void end(boolean wrong) {
            if (open) {
                open = false;
                leave(key, wrong);
            }
        }
    }
}
