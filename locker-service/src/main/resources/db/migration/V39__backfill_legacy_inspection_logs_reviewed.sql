-- Đánh dấu các biên bản kiểm tra cũ (từ trước ngày 29/11/2026, trước khi có luồng 2 bước KTV -> QTV)
-- là đã được nghiệm thu để không khoá nhầm nút Xoá / Đổi KTV và không hiện nhầm nút Ghi nhận kiểm tra.
UPDATE maintenance_inspection_logs
SET admin_status = status,
    admin_reviewer_name = 'Hệ thống (dữ liệu trước cập nhật)',
    admin_reviewed_at = created_at
WHERE admin_reviewed_at IS NULL
  AND created_at < TIMESTAMP '2026-11-29 00:00:00';
