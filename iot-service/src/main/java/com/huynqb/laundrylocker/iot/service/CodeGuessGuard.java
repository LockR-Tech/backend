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
/// Mỗi nơi gọi được nhập sai `lockoutMaxAttempts` lần trong `lockoutMinutes` phút; đủ số lần thì nơi đó bị khoá
/// `lockoutMinutes` phút (mỗi lần sai trong lúc khoá tính lại từ đầu). Lúc khoá mã vẫn được kiểm nhưng chậm lại
/// ([PausedRetryGate], F2-G15): một người nhập bừa không chặn được người có đơn thật tới sau. Lần đang kiểm cũng
/// chiếm chỗ, nên gửi nhiều mã cùng lúc không thử được nhiều hơn số lần cho phép. Nhập đúng không xoá số đếm:
/// người có sẵn một mã đúng không dùng nó để dò tiếp được.
///
/// Cũng giữ lượt kiểm chậm cho ô đang khoá (bộ đếm theo ô nằm trong bảng `access_attempts`).
///
/// Lưu trong bộ nhớ (một instance iot-service), hết hạn tự mất.
@Component
@RequiredArgsConstructor
public class CodeGuessGuard {

    static final int MAX_TRACKED = 10_000;

    private final IotRules rules;
    private final Map<String, Caller> callers = new ConcurrentHashMap<>();
    private final PausedRetryGate pausedCallers = new PausedRetryGate();
    private final PausedRetryGate pausedBoxes = new PausedRetryGate();
    private Clock clock = Clock.systemUTC();

    void setClock(Clock clock) {
        this.clock = clock;
        pausedCallers.setClock(clock);
        pausedBoxes.setClock(clock);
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
        PausedRetryGate.Pass[] pass = new PausedRetryGate.Pass[1];
        callers.compute(key, (k, existing) -> {
            Caller caller = existing == null ? new Caller() : existing;
            if (caller.over(now)) {
                caller.failures = 0;
                caller.until = null;
            }
            int max = rules.lockoutMaxAttempts();
            if (caller.failures >= max) {
                // Đang khoá: vẫn kiểm mã nhưng chậm lại, để mã đúng của người tới sau vẫn mở được.
                pass[0] = pausedCallers.enter(k);
                if (pass[0] == null) {
                    state[0] = State.LOCKED;
                } else {
                    caller.inFlight++;
                    state[0] = State.PAUSED;
                }
            } else if (caller.failures + caller.inFlight >= max) {
                state[0] = State.BUSY;
            } else {
                caller.inFlight++;
                state[0] = State.ALLOWED;
            }
            return caller;
        });
        return new Attempt(key, state[0], pass[0]);
    }

    /// Số giây nơi gọi đang bị khoá còn phải đợi trước lần nhập tiếp, làm tròn lên, ít nhất 1.
    public long secondsLeft(String callerIp) {
        return pausedCallers.secondsLeft(StringUtils.hasText(callerIp) ? callerIp.trim() : "");
    }

    /// Ô đang khoá chống dò mã: một lượt kiểm mã chậm lại; null khi phải đợi.
    PausedRetryGate.Pass enterLockedBox(Long boxId) {
        return pausedBoxes.enter(String.valueOf(boxId));
    }

    /// Ô vừa bị khoá: lần kiểm sau phải đợi.
    void holdOffBox(Long boxId) {
        pausedBoxes.holdOff(String.valueOf(boxId));
    }

    /// Số giây ô đang khoá còn phải đợi trước lần nhập tiếp, làm tròn lên, ít nhất 1.
    long lockedBoxSecondsLeft(Long boxId) {
        return pausedBoxes.secondsLeft(String.valueOf(boxId));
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

    /// PAUSED = nơi gọi đang khoá nhưng được kiểm một mã (chậm lại); LOCKED = phải đợi.
    enum State { ALLOWED, BUSY, LOCKED, PAUSED }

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
        private final PausedRetryGate.Pass pass;
        private boolean open;

        private Attempt(String key, State state) {
            this(key, state, null);
        }

        private Attempt(String key, State state, PausedRetryGate.Pass pass) {
            this.key = key;
            this.state = state;
            this.pass = pass;
            this.open = key != null && (state == State.ALLOWED || state == State.PAUSED);
        }

        /// Nơi gọi đang khoá và chưa tới lượt kiểm mã tiếp: không tra mã.
        public boolean locked() {
            return state == State.LOCKED;
        }

        /// Nơi gọi đang kiểm quá nhiều mã cùng lúc.
        public boolean busy() {
            return state == State.BUSY;
        }

        /// Mã sai. Trả về true khi nơi gọi đang (hoặc vừa bị) khoá.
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
            boolean locked = finish(key, wrong);
            if (pass != null) {
                if (wrong) {
                    pass.wrong();
                } else {
                    pass.close();
                }
            } else if (locked) {
                pausedCallers.holdOff(key);
            }
            return locked;
        }
    }
}
