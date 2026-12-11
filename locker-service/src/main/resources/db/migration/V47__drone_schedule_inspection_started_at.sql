-- Drone chỉ chuyển MAINTENANCE khi KTV bấm "Bắt đầu kiểm tra" (hoặc khi người dùng chủ động
-- "Chuyển sang Bảo trì"), không còn khoá ngay lúc tạo lịch định kỳ.
ALTER TABLE maintenance_schedules ADD COLUMN IF NOT EXISTS inspection_started_at TIMESTAMP;

-- Lịch bảo trì đột xuất của drone đang mở (tạo từ nút "Chuyển sang Bảo trì") vẫn giữ drone ở MAINTENANCE.
UPDATE maintenance_schedules
SET inspection_started_at = COALESCE(start_date, created_at)
WHERE drone_unit_id IS NOT NULL
  AND active = TRUE
  AND last_done_at IS NULL
  AND interval_days = 0
  AND inspection_started_at IS NULL;

-- Drone đang bị khoá MAINTENANCE chỉ vì có lịch định kỳ chưa kiểm tra lần nào ⇒ trả về IDLE.
UPDATE drone_units d
SET status = 'IDLE', updated_at = NOW()
WHERE d.active = TRUE
  AND d.status = 'MAINTENANCE'
  AND EXISTS (
      SELECT 1 FROM maintenance_schedules s
      WHERE s.drone_unit_id = d.id
        AND s.active = TRUE
        AND s.last_done_at IS NULL
        AND s.interval_days > 0)
  AND NOT EXISTS (
      SELECT 1 FROM maintenance_schedules s
      WHERE s.drone_unit_id = d.id
        AND s.active = TRUE
        AND s.inspection_started_at IS NOT NULL)
  AND NOT EXISTS (
      SELECT 1 FROM locker_reports r
      WHERE r.drone_unit_id = d.id
        AND r.status IN ('OPEN', 'IN_PROGRESS'));
