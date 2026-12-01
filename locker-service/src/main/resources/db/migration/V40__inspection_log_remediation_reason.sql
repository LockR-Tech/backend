-- Lưu lý do và thời điểm chuyển kết quả kiểm tra từ Không đạt về Đạt sau khi KTV xử lý xong phiếu sự cố liên quan.
ALTER TABLE maintenance_inspection_logs
    ADD COLUMN IF NOT EXISTS remediation_reason VARCHAR(2000),
    ADD COLUMN IF NOT EXISTS remediated_at TIMESTAMP;
