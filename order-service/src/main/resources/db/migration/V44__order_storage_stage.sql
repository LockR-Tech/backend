-- Đồ quá hạn về kho có giao việc (F2.09): đơn EXPIRED đi qua các giai đoạn lưu kho.
--   AWAITING_RETRIEVAL  đồ còn trong ô, đã giao phiếu cho KTV phụ trách tủ mang về kho (ô vẫn giữ, khách không mở được)
--   IN_TRANSIT          KTV đã lấy đồ ra khỏi ô (ô đã nhả), đang mang về quầy
--   IN_STORAGE          quầy đã xác nhận "Đã nhận vào kho"; chỉ lúc này mới trao trả cho khách
ALTER TABLE order_schema.orders
    ADD COLUMN IF NOT EXISTS storage_stage                VARCHAR(30),
    ADD COLUMN IF NOT EXISTS storage_retrieval_ticket_id  BIGINT,
    ADD COLUMN IF NOT EXISTS storage_retrieval_box_id     BIGINT,
    ADD COLUMN IF NOT EXISTS storage_retrieved_at         TIMESTAMP,
    ADD COLUMN IF NOT EXISTS storage_retrieved_by         BIGINT,
    ADD COLUMN IF NOT EXISTS storage_received_at          TIMESTAMP,
    ADD COLUMN IF NOT EXISTS storage_received_by          BIGINT;

-- Đơn đã ở kho từ trước (luồng cũ nhả ô ngay khi chuyển): coi như đã ở quầy.
UPDATE order_schema.orders
SET storage_stage = 'IN_STORAGE'
WHERE status = 'EXPIRED' AND storage_stage IS NULL;

CREATE INDEX IF NOT EXISTS idx_orders_status_storage_stage
    ON order_schema.orders (status, storage_stage);
