-- F1-G19: drone bay về trạm nhà sau khi thả hàng, có xác nhận đã về.
--   return_status  RETURNING  đã thả hàng, đang bay về trạm (drone_units.status = RETURNING)
--                  RETURNED   đã về trạm (KTV / admin / telemetry / bộ giả lập xác nhận)
--                  OVERDUE    quá hạn chưa về: drone chuyển FAULT + phiếu sự cố, vẫn chờ xác nhận đã về
--                  CLOSED     drone rời trạng thái bay về theo đường khác (đổi tay sang FAULT…)
-- Nhiệm vụ cũ (đã giao trước bản này, drone đã IDLE) để NULL: không có gì phải xác nhận.
ALTER TABLE order_schema.drone_missions
    ADD COLUMN IF NOT EXISTS return_status             VARCHAR(20),
    ADD COLUMN IF NOT EXISTS return_station_id         BIGINT,
    ADD COLUMN IF NOT EXISTS return_started_at         TIMESTAMP,
    ADD COLUMN IF NOT EXISTS return_overdue_at         TIMESTAMP,
    ADD COLUMN IF NOT EXISTS returned_at               TIMESTAMP,
    ADD COLUMN IF NOT EXISTS returned_by_user_id       BIGINT,
    ADD COLUMN IF NOT EXISTS return_confirm_source     VARCHAR(20),
    ADD COLUMN IF NOT EXISTS return_battery_percent    INTEGER,
    ADD COLUMN IF NOT EXISTS return_note               VARCHAR(500);

CREATE INDEX IF NOT EXISTS idx_drone_missions_return_status
    ON order_schema.drone_missions (return_status);
