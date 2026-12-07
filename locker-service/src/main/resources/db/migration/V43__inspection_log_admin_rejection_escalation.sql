-- V43: Gioi han so lan QTV tu choi nghiem thu (toi da 2 lan) & co che leo thang su co khan cap.
ALTER TABLE maintenance_inspection_logs
    ADD COLUMN IF NOT EXISTS admin_rejection_count INT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS admin_created_report_id BIGINT,
    ADD COLUMN IF NOT EXISTS escalated BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS escalated_report_id BIGINT,
    ADD COLUMN IF NOT EXISTS admin_rejection_history TEXT;

CREATE INDEX IF NOT EXISTS idx_insp_logs_admin_created_report_id
    ON maintenance_inspection_logs (admin_created_report_id);

CREATE INDEX IF NOT EXISTS idx_insp_logs_escalated_report_id
    ON maintenance_inspection_logs (escalated_report_id);
