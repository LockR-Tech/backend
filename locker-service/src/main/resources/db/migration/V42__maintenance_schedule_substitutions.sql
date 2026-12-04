-- KTV thay thế MỘT kỳ kiểm tra định kỳ đã quá hạn.
-- KTV phụ trách lịch luôn là KTV phụ trách thiết bị; khi kỳ hiện tại quá hạn mà KTV đó chưa làm,
-- Admin giao riêng kỳ đó cho KTV khác. Các kỳ sau vẫn thuộc KTV phụ trách thiết bị.
CREATE TABLE IF NOT EXISTS maintenance_schedule_substitutions (
    id                          BIGSERIAL PRIMARY KEY,
    schedule_id                 BIGINT       NOT NULL,
    -- Hạn (next_due_at) của kỳ được giao thay
    cycle_due_at                TIMESTAMP    NOT NULL,
    original_technician_id      BIGINT,
    original_technician_name    VARCHAR(255),
    substitute_technician_id    BIGINT       NOT NULL,
    substitute_technician_name  VARCHAR(255),
    assigned_by                 BIGINT,
    assigned_by_name            VARCHAR(255),
    reason                      VARCHAR(1000),
    -- ACTIVE: đang chờ KTV thay thế kiểm tra · COMPLETED: đã nộp biên bản · CANCELLED: Admin đổi người khác / huỷ
    status                      VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE',
    inspection_log_id           BIGINT,
    created_at                  TIMESTAMP    NOT NULL DEFAULT now(),
    completed_at                TIMESTAMP,
    cancelled_at                TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_schedule_substitutions_schedule
    ON maintenance_schedule_substitutions (schedule_id, status);
CREATE INDEX IF NOT EXISTS idx_schedule_substitutions_substitute
    ON maintenance_schedule_substitutions (substitute_technician_id, status);

-- Đánh dấu biên bản do KTV thay thế thực hiện (null = KTV phụ trách thiết bị tự làm).
ALTER TABLE maintenance_inspection_logs
    ADD COLUMN IF NOT EXISTS substitution_id BIGINT;
