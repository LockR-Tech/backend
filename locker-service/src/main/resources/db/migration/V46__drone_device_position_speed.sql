-- F1-G25 — Pi trên drone báo vị trí GPS, tốc độ và nguồn % pin cả khi drone đứng yên ở trạm.
-- Lưu vị trí cuối cùng (không lưu độ cao) để admin thấy drone đang ở đâu khi không bay.
ALTER TABLE drone_devices ADD COLUMN IF NOT EXISTS battery_percent_source VARCHAR(30);
ALTER TABLE drone_devices ADD COLUMN IF NOT EXISTS last_latitude DOUBLE PRECISION;
ALTER TABLE drone_devices ADD COLUMN IF NOT EXISTS last_longitude DOUBLE PRECISION;
ALTER TABLE drone_devices ADD COLUMN IF NOT EXISTS position_updated_at TIMESTAMP;
ALTER TABLE drone_devices ADD COLUMN IF NOT EXISTS ground_speed_ms NUMERIC(6, 2);
