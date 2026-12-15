-- F1-G29 — Hộp đen chuyến bay: Pi trên drone ghi mỗi lần arm → disarm (file .tlog MAVLink, sự kiện, đường bay rút gọn)
-- rồi tải lên sau khi đáp. File gốc nằm trên ổ đĩa máy chủ (app.drone.flight-log.storage-dir); DB chỉ giữ tóm tắt để
-- tra cứu và các sự kiện để xem dòng thời gian. Chuyến bay không gắn đơn (bay thử, bay tay) cũng được lưu.
CREATE TABLE IF NOT EXISTS order_schema.drone_flight_logs
(
    id                    BIGSERIAL PRIMARY KEY,
    drone_code            VARCHAR(50)      NOT NULL,
    session_id            VARCHAR(80)      NOT NULL,
    -- Nhiệm vụ / đơn của chuyến bay. mission_link: REPORTED = Pi báo theo nhiệm vụ nó nhận · MATCHED = máy chủ khớp
    -- theo drone + thời gian cất cánh · NONE = chuyến không gắn đơn.
    mission_id            BIGINT,
    order_id              BIGINT,
    mission_link          VARCHAR(20)      NOT NULL DEFAULT 'NONE',
    started_at            TIMESTAMP        NOT NULL,
    armed_at              TIMESTAMP,
    disarmed_at           TIMESTAMP,
    ended_at              TIMESTAMP        NOT NULL,
    end_reason            VARCHAR(30)      NOT NULL,
    duration_s            DOUBLE PRECISION,
    airborne_s            DOUBLE PRECISION,
    distance_m            DOUBLE PRECISION,
    max_relative_alt_m    DOUBLE PRECISION,
    max_ground_speed_ms   DOUBLE PRECISION,
    max_climb_ms          DOUBLE PRECISION,
    max_tilt_deg          DOUBLE PRECISION,
    battery_start_percent INTEGER,
    battery_end_percent   INTEGER,
    battery_min_percent   INTEGER,
    voltage_min_v         DOUBLE PRECISION,
    current_max_a         DOUBLE PRECISION,
    min_satellites        INTEGER,
    start_latitude        DOUBLE PRECISION,
    start_longitude       DOUBLE PRECISION,
    end_latitude          DOUBLE PRECISION,
    end_longitude         DOUBLE PRECISION,
    modes                 VARCHAR(500),
    message_count         INTEGER,
    track_points          INTEGER,
    event_count           INTEGER          NOT NULL DEFAULT 0,
    warning_count         INTEGER          NOT NULL DEFAULT 0,
    critical_count        INTEGER          NOT NULL DEFAULT 0,
    -- Thư mục chứa file (tương đối với storage-dir) và băm SHA-256 của từng file nén đúng như Pi gửi.
    storage_key           VARCHAR(200)     NOT NULL,
    tlog_bytes            BIGINT           NOT NULL,
    tlog_raw_bytes        BIGINT,
    tlog_sha256           VARCHAR(64)      NOT NULL,
    events_sha256         VARCHAR(64)      NOT NULL,
    track_sha256          VARCHAR(64)      NOT NULL,
    recorder_version      INTEGER,
    manifest              TEXT             NOT NULL,
    uploaded_at           TIMESTAMP        NOT NULL,
    CONSTRAINT uq_drone_flight_logs_session UNIQUE (drone_code, session_id)
);

CREATE INDEX IF NOT EXISTS idx_drone_flight_logs_started
    ON order_schema.drone_flight_logs (started_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS idx_drone_flight_logs_drone_started
    ON order_schema.drone_flight_logs (drone_code, started_at DESC);
CREATE INDEX IF NOT EXISTS idx_drone_flight_logs_order
    ON order_schema.drone_flight_logs (order_id);

CREATE TABLE IF NOT EXISTS order_schema.drone_flight_log_events
(
    id            BIGSERIAL PRIMARY KEY,
    flight_log_id BIGINT       NOT NULL REFERENCES order_schema.drone_flight_logs (id) ON DELETE CASCADE,
    occurred_at   TIMESTAMP    NOT NULL,
    event_type    VARCHAR(40)  NOT NULL,
    severity      VARCHAR(10)  NOT NULL,
    message       VARCHAR(500),
    data          TEXT
);

CREATE INDEX IF NOT EXISTS idx_drone_flight_log_events_log_time
    ON order_schema.drone_flight_log_events (flight_log_id, occurred_at, id);
