-- Cấp ô tủ & mã PIN lưu giữ kiện rơi tại trạm bay gần nhất + bước xác nhận tiếp nhận ở Đồ lưu kho + thời hạn giữ ô tại trạm.
ALTER TABLE order_schema.drone_parcel_incidents
    ADD COLUMN IF NOT EXISTS recovery_box_id BIGINT,
    ADD COLUMN IF NOT EXISTS recovery_box_number INTEGER,
    ADD COLUMN IF NOT EXISTS recovery_box_pin VARCHAR(20),
    ADD COLUMN IF NOT EXISTS recovery_box_deposited_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS recovery_storage_confirmed_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS recovery_storage_confirmed_by BIGINT,
    ADD COLUMN IF NOT EXISTS recovery_station_hold_until TIMESTAMP;

CREATE INDEX IF NOT EXISTS idx_drone_parcel_incidents_recovery_pin
    ON order_schema.drone_parcel_incidents (recovery_box_pin)
    WHERE recovery_box_pin IS NOT NULL;
