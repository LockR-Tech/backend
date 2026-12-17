-- Lưu snapshot toạ độ KTV khi báo/nhận việc thu hồi và nhật ký đường đi (GPS trail) để xem lại quá trình xử lý sự cố.
ALTER TABLE order_schema.drone_recovery_offers
    ADD COLUMN IF NOT EXISTS offered_latitude DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS offered_longitude DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS claimed_latitude DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS claimed_longitude DOUBLE PRECISION;

CREATE TABLE IF NOT EXISTS order_schema.drone_recovery_track_points
(
    id BIGSERIAL PRIMARY KEY,
    incident_id BIGINT NOT NULL REFERENCES order_schema.drone_parcel_incidents (id) ON DELETE CASCADE,
    technician_id BIGINT NOT NULL,
    recovery_status VARCHAR(40) NOT NULL,
    source VARCHAR(30) NOT NULL,
    latitude DOUBLE PRECISION NOT NULL,
    longitude DOUBLE PRECISION NOT NULL,
    accuracy_m DOUBLE PRECISION,
    recorded_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_drone_recovery_track_incident_time
    ON order_schema.drone_recovery_track_points (incident_id, recorded_at ASC, id ASC);
