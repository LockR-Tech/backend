-- F1-G15: kiểm hàng tại nhà người gửi và đối chiếu ở trạm.
-- Tại nhà: KTV cân kiện (ảnh kiện trên cân), nặng hơn khai báo ⇒ phụ phí khách trả bằng QR trước khi KTV nhận kiện;
-- người giao kiện ký xác nhận; KTV ghi điểm bất thường (hộp móp, rách, ướt, khách không cho kiểm…).
ALTER TABLE order_schema.drone_pickups
    ADD COLUMN IF NOT EXISTS weighed_grams         INTEGER,
    ADD COLUMN IF NOT EXISTS weighed_at            TIMESTAMP,
    ADD COLUMN IF NOT EXISTS weigh_count           INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS scale_photo_public_id VARCHAR(255),
    ADD COLUMN IF NOT EXISTS scale_photo_url       VARCHAR(1000),
    ADD COLUMN IF NOT EXISTS weight_surcharge      NUMERIC(12, 2),
    ADD COLUMN IF NOT EXISTS signer_name           VARCHAR(120),
    ADD COLUMN IF NOT EXISTS signature_public_id   VARCHAR(255),
    ADD COLUMN IF NOT EXISTS signature_url         VARCHAR(1000),
    ADD COLUMN IF NOT EXISTS anomalies             VARCHAR(300);

-- Ở trạm: ảnh lúc gắn kiện lên drone, lưu ý cho người vận hành; cân lại lệch quá sai số so với lúc lấy ⇒ chặn phóng
-- tới khi admin duyệt (weight_mismatch_approved_*).
ALTER TABLE order_schema.drone_missions
    ADD COLUMN IF NOT EXISTS loading_photo_public_id     VARCHAR(255),
    ADD COLUMN IF NOT EXISTS loading_photo_url           VARCHAR(1000),
    ADD COLUMN IF NOT EXISTS loading_photo_captured_at   TIMESTAMP,
    ADD COLUMN IF NOT EXISTS operator_note               VARCHAR(500),
    ADD COLUMN IF NOT EXISTS weight_mismatch_grams       INTEGER,
    ADD COLUMN IF NOT EXISTS weight_mismatch_approved_by BIGINT,
    ADD COLUMN IF NOT EXISTS weight_mismatch_approved_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS weight_mismatch_note        VARCHAR(500);
