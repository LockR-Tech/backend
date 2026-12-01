-- Ảnh chụp từ app mobile: `captured_at` từng lưu nguyên giờ máy VN (UTC+7) trong khi
-- `created_at` và mọi màn hình đọc cột thời gian theo UTC ⇒ "Chụp lúc" hiện trễ 7 tiếng
-- (VD RPT-73: chụp 12:57 nhưng hiện 19:57).
--
-- Chỉ sửa dòng bị lệch: ảnh không thể chụp SAU lúc tải lên vài tiếng, nên
-- captured_at nằm trong (created_at + 5h, created_at + 7h10m) chắc chắn là giờ VN.
-- Dòng đúng (captured_at <= created_at) và dữ liệu mẫu giữ nguyên.

UPDATE locker_schema.report_attachments
SET captured_at = captured_at - INTERVAL '7 hours'
WHERE captured_at IS NOT NULL
  AND captured_at > created_at + INTERVAL '5 hours'
  AND captured_at < created_at + INTERVAL '7 hours 10 minutes';

UPDATE locker_schema.locker_installation_photos
SET captured_at = captured_at - INTERVAL '7 hours'
WHERE captured_at IS NOT NULL
  AND captured_at > created_at + INTERVAL '5 hours'
  AND captured_at < created_at + INTERVAL '7 hours 10 minutes';
