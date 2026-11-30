package com.huynqb.laundrylocker.iot.service;

import com.huynqb.laundrylocker.iot.settings.IotRules;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/// Chống dò mã theo nơi gọi (địa chỉ máy khách do nginx đặt ở `X-Real-IP`), dùng chung cho mọi đường mở bằng
/// mã. Bộ đếm theo ô không đủ: kiosk chỉ gửi mã, chưa biết ô nào, nên mã không khớp đơn nào thì không thuộc ô
/// nào để đếm.
///
/// Mỗi nơi gọi được nhập sai `lockoutMaxAttempts` lần trong `lockoutMinutes` phút; đủ số lần thì mọi đường mở
/// bằng mã từ nơi đó bị chặn `lockoutMinutes` phút. Lần đang kiểm cũng chiếm chỗ, nên gửi nhiều mã cùng lúc
/// không thử được nhiều hơn số lần cho phép. Nhập đúng không xoá số đếm: người có sẵn một mã đúng không dùng
/// nó để dò tiếp được.
///
/// Lưu trong bộ nhớ (một instance iot-service), hết hạn tự mất.
@Component
@RequiredArgsConstructor
public class CodeGuessGuard {

    static final int MAX_TRACKED = 10_000;

    private final IotRules rules;
    private final Map<String, Caller> callers = new ConcurrentHashMap<>();
    private Clock clock = Clock.systemUTC();

    void setClock(Clock clock) {
        this.clock = clock;
    }

    /// `callerIp` trống (gọi nội bộ, không qua nginx) thì không chặn theo nơi gọi.
    public Attempt start(String callerIp) {
        if (!StringUtils.hasText(callerIp)) {
            return new Attempt(null, State.ALLOWED);
        }
        String key = callerIp.trim();
        Instant now = clock.instant();
        if (callers.size() >= MAX_TRACKED) {
            callers.values().removeIf(c -> c.inFlight == 0 && c.over(now));
        }
        State[] state = new State[1];
        callers.compute(key, (k, existing) -> {
            Caller caller = existing == null ? new Caller() : existing;
            if (caller.over(now)) {
                caller.failures = 0;
                caller.until = null;
            }
            int max = rules.lockoutMaxAttempts();
            if (caller.failures >= max) {
                state[0] = State.LOCKED;
            } else if (caller.failures + caller.inFlight >= max) {
                state[0] = State.BUSY;
            } else {
                caller.inFlight++;
                state[0] = State.ALLOWED;
            }
            return caller;
        });
        return new Attempt(key, state[0]);
    }

    /// Số phút còn bị chặn, làm tròn lên, ít nhất 1.
    public long minutesLeft(String callerIp) {
        Caller caller = StringUtils.hasText(callerIp) ? callers.get(callerIp.trim()) : null;
        Instant until = caller == null ? null : caller.until;
        long seconds = until == null ? 0 : Duration.between(clock.instant(), until).toSeconds();
        return Math.max(1, (seconds + 59) / 60);
    }

    private boolean finish(String key, boolean wrong) {
        Instant now = clock.instant();
        boolean[] locked = new boolean[1];
        callers.computeIfPresent(key, (k, caller) -> {
            caller.inFlight--;
            if (wrong) {
                if (caller.over(now)) {
                    caller.failures = 0;
                    caller.until = null;
                }
                caller.failures++;
                locked[0] = caller.failures >= rules.lockoutMaxAttempts();
                // Lần sai đầu mở cửa sổ đếm; đủ số lần thì cửa sổ thành thời gian chặn, tính lại từ bây giờ.
                if (caller.until == null || locked[0]) {
                    caller.until = now.plus(Duration.ofMinutes(rules.lockoutMinutes()));
                }
            }
            return caller.inFlight == 0 && caller.failures == 0 ? null : caller;
        });
        return locked[0];
    }

    enum State { ALLOWED, BUSY, LOCKED }

    private static final class Caller {
        private int failures;
        private int inFlight;
        private volatile Instant until;

        private boolean over(Instant now) {
            return until != null && !until.isAfter(now);
        }
    }

    /// Một lần kiểm mã; đóng ngay sau khi biết mã đúng hay sai (không giữ suốt lúc chờ tủ mở).
    public final class Attempt implements AutoCloseable {
        private final String key;
        private final State state;
        private boolean open;

        private Attempt(String key, State state) {
            this.key = key;
            this.state = state;
            this.open = key != null && state == State.ALLOWED;
        }

        public boolean locked() {
            return state == State.LOCKED;
        }

        /// Nơi gọi đang kiểm quá nhiều mã cùng lúc.
        public boolean busy() {
            return state == State.BUSY;
        }

        /// Mã sai. Trả về true khi lần này làm nơi gọi bị chặn.
        public boolean wrong() {
            return end(true);
        }

        @Override
        public void close() {
            end(false);
        }

        private boolean end(boolean wrong) {
            if (!open) {
                return false;
            }
            open = false;
            return finish(key, wrong);
        }
    }
}
