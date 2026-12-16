-- F1-G30 — drone dừng bất thường giữa chuyến: hệ thống tự mở sự cố khi drone đứng yên (hoặc mất tín hiệu) quá
-- số phút admin đặt, rồi báo mọi KTV đang trực trong bán kính để ai nhận trước thì đi thu hồi.
-- Mọi thay đổi đều thêm vào: sự cố cũ giữ loại PARCEL_DROP và luồng phân công cũ.
ALTER TABLE order_schema.drone_parcel_incidents
    ADD COLUMN IF NOT EXISTS incident_kind VARCHAR(30) NOT NULL DEFAULT 'PARCEL_DROP',
    -- STATIONARY: đứng yên một chỗ; SIGNAL_LOST: mất tín hiệu, toạ độ là điểm cuối cùng nhận được.
    ADD COLUMN IF NOT EXISTS stall_reason VARCHAR(30),
    ADD COLUMN IF NOT EXISTS stalled_since TIMESTAMP,
    ADD COLUMN IF NOT EXISTS auto_detected BOOLEAN NOT NULL DEFAULT FALSE,
    -- Bán kính đã dùng khi báo KTV (5 km, không ai thì 10 km) và lúc báo.
    ADD COLUMN IF NOT EXISTS recovery_offer_radius_m INTEGER,
    ADD COLUMN IF NOT EXISTS recovery_offered_at TIMESTAMP;

CREATE INDEX IF NOT EXISTS idx_drone_drop_incident_recovery_status
    ON order_schema.drone_parcel_incidents (recovery_status);

-- Một dòng cho mỗi KTV được báo: OFFERED → CLAIMED (người nhận trước) | WITHDRAWN (người khác đã nhận,
-- admin phân công tay, hoặc sự cố đóng).
CREATE TABLE IF NOT EXISTS order_schema.drone_recovery_offers
(
    id BIGSERIAL PRIMARY KEY,
    incident_id BIGINT NOT NULL REFERENCES order_schema.drone_parcel_incidents(id),
    technician_id BIGINT NOT NULL,
    technician_type VARCHAR(30) NOT NULL,
    distance_m INTEGER NOT NULL,
    radius_m INTEGER NOT NULL,
    responsibility_locker_id BIGINT,
    status VARCHAR(20) NOT NULL,
    offered_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    responded_at TIMESTAMP,
    UNIQUE (incident_id, technician_id)
);
CREATE INDEX IF NOT EXISTS idx_drone_recovery_offer_technician
    ON order_schema.drone_recovery_offers (technician_id, status);
