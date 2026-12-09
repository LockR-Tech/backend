-- F3-G26: cửa ô quên đóng. `open_since` = lúc cảm biến báo cửa chuyển sang OPEN (giữ nguyên qua các
-- lần báo OPEN lặp lại, xoá khi cửa đóng); `door_alert_sent_at` = lúc đã báo KTV/người thuê cho lần mở
-- này, để mỗi lần cửa mở quá hạn chỉ báo một lần.
ALTER TABLE iot_schema.box_hardware_status ADD COLUMN IF NOT EXISTS open_since TIMESTAMP;
ALTER TABLE iot_schema.box_hardware_status ADD COLUMN IF NOT EXISTS door_alert_sent_at TIMESTAMP;

-- Ô đang báo OPEN lúc nâng cấp: lấy lần báo gần nhất làm mốc mở và coi như đã báo, để lúc triển khai
-- không dồn một loạt thông báo cho các ô mở từ trước (vẫn hiện trong danh sách cảnh báo của KTV).
UPDATE iot_schema.box_hardware_status
SET open_since = last_reported_at,
    door_alert_sent_at = CURRENT_TIMESTAMP
WHERE hw_state = 'OPEN'
  AND open_since IS NULL;

CREATE INDEX IF NOT EXISTS idx_box_hardware_status_open_since
    ON iot_schema.box_hardware_status (open_since)
    WHERE open_since IS NOT NULL;
