-- Đồ quá hạn về kho có giao việc (F2.09): đơn EXPIRED đi qua các giai đoạn lưu kho.
--   AWAITING_RETRIEVAL  đồ còn trong ô; KTV phụ trách tủ có phiếu + mã OTP mở ô (mã mở ô của đơn, chỉ KTV thấy)
--   IN_TRANSIT          KTV đã lấy hàng ra khỏi ô (ô đã nhả), đang mang về kho
--   DELIVERED           KTV báo đã cho vào kho, chờ admin xác nhận
--   IN_STORAGE          admin đã xác nhận đã lưu kho; chỉ lúc này mới báo khách tới nhận và trao trả
ALTER TABLE order_schema.orders
    ADD COLUMN IF NOT EXISTS storage_stage                VARCHAR(30),
    ADD COLUMN IF NOT EXISTS storage_retrieval_ticket_id  BIGINT,
    ADD COLUMN IF NOT EXISTS storage_retrieval_box_id     BIGINT,
    ADD COLUMN IF NOT EXISTS storage_retrieved_at         TIMESTAMP,
    ADD COLUMN IF NOT EXISTS storage_retrieved_by         BIGINT,
    ADD COLUMN IF NOT EXISTS storage_received_at          TIMESTAMP,
    ADD COLUMN IF NOT EXISTS storage_received_by          BIGINT,
    ADD COLUMN IF NOT EXISTS storage_code_expires_at      TIMESTAMP,
    ADD COLUMN IF NOT EXISTS storage_delivered_at         TIMESTAMP,
    ADD COLUMN IF NOT EXISTS storage_delivered_by         BIGINT,
    ADD COLUMN IF NOT EXISTS storage_received_photo_url   VARCHAR(1000),
    ADD COLUMN IF NOT EXISTS storage_received_note        VARCHAR(500);

-- Đơn đã ở kho từ trước (luồng cũ nhả ô ngay khi chuyển): coi như đã ở quầy.
UPDATE order_schema.orders
SET storage_stage = 'IN_STORAGE'
WHERE status = 'EXPIRED' AND storage_stage IS NULL;

CREATE INDEX IF NOT EXISTS idx_orders_status_storage_stage
    ON order_schema.orders (status, storage_stage);
