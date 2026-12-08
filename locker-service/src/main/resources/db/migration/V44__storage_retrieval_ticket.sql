-- Phiếu "mang đồ quá hạn về kho" (STORAGE_RETRIEVAL): mã OTP mở ô cấp cho KTV (hết hạn cùng hạn phiếu),
-- mốc KTV đã lấy đồ ra khỏi ô, và yêu cầu chuyển giao của KTV chờ admin duyệt.
ALTER TABLE locker_reports
    ADD COLUMN IF NOT EXISTS retrieval_code             VARCHAR(12),
    ADD COLUMN IF NOT EXISTS retrieval_code_expires_at  TIMESTAMP,
    ADD COLUMN IF NOT EXISTS retrieved_at               TIMESTAMP,
    ADD COLUMN IF NOT EXISTS transfer_requested_at      TIMESTAMP,
    ADD COLUMN IF NOT EXISTS transfer_requested_by      BIGINT,
    ADD COLUMN IF NOT EXISTS transfer_reason            VARCHAR(500);
