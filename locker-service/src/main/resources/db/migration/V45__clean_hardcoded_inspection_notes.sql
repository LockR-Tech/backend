-- Xoá các ghi chú hardcode/dữ liệu mẫu cũ trong biên bản kiểm tra định kỳ (KTV & QTV)
-- có chứa tên KTV mẫu khác người thực hiện hoặc chuỗi trống; không ghi chú thì để trống (NULL).
UPDATE maintenance_inspection_logs
SET note = NULL
WHERE note IS NOT NULL
  AND (
      BTRIM(note) = ''
      OR note ILIKE '%Hoàng Long%'
      OR note ~ '^KTV .+ đã thực hiện (bảo dưỡng|kiểm tra)'
  );

UPDATE maintenance_inspection_logs
SET admin_note = NULL
WHERE admin_note IS NOT NULL
  AND (
      BTRIM(admin_note) = ''
      OR admin_note ILIKE '%Hoàng Long%'
      OR admin_note LIKE 'Xác nhận nghiệm thu biên bản kiểm tra của KTV %'
  );
