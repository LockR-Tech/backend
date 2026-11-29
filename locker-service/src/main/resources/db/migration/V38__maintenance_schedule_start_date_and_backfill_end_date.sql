-- Bổ sung ngày bắt đầu hiệu lực (start_date) cho lịch kiểm tra định kỳ
-- và gán ngày kết thúc 30/11/2026 cho toàn bộ các lịch hiện có chưa có ngày kết thúc.
ALTER TABLE maintenance_schedules
    ADD COLUMN IF NOT EXISTS start_date TIMESTAMP;

UPDATE maintenance_schedules
SET end_date = TIMESTAMP '2026-11-30 23:59:59'
WHERE end_date IS NULL;

UPDATE maintenance_schedules
SET start_date = CASE
    WHEN last_done_at IS NOT NULL THEN LEAST(COALESCE(created_at, last_done_at), last_done_at)
    WHEN next_due_at IS NOT NULL AND next_due_at <= end_date THEN next_due_at
    ELSE LEAST(COALESCE(created_at, NOW()), end_date)
END
WHERE start_date IS NULL;
