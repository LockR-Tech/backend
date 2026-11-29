-- Revamp lịch kiểm tra định kỳ: ngày kết thúc lịch & kết quả quản trị viên nghiệm thu biên bản KTV.
ALTER TABLE maintenance_schedules
    ADD COLUMN IF NOT EXISTS end_date TIMESTAMP;

ALTER TABLE maintenance_inspection_logs
    ADD COLUMN IF NOT EXISTS admin_reviewer_id BIGINT,
    ADD COLUMN IF NOT EXISTS admin_reviewer_name VARCHAR(255),
    ADD COLUMN IF NOT EXISTS admin_status VARCHAR(50),
    ADD COLUMN IF NOT EXISTS admin_note VARCHAR(2000),
    ADD COLUMN IF NOT EXISTS admin_photo_urls TEXT,
    ADD COLUMN IF NOT EXISTS admin_checklist_results TEXT,
    ADD COLUMN IF NOT EXISTS admin_reviewed_at TIMESTAMP;
