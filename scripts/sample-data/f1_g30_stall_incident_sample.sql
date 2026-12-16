-- Data mẫu F1-G30 — sự cố "Drone dừng bất thường giữa chuyến" (chỉ chạy SAU KHI bản F1-G30 đã deploy, cần Flyway V49).
--
-- Tạo một đơn drone mẫu SAMPLE-G30-1 (sao từ đơn drone gần nhất, thay hết thông tin khách bằng dữ liệu mẫu), nhiệm vụ
-- đã dừng, 12 phút đường bay đứng yên, sự cố DRONE_STALLED do hệ thống tự mở và lời mời "Nhận việc" cho các KTV bạn
-- chọn. Không gửi thông báo, không đổi drone hay phiếu bên locker-service.
--
-- Chạy trong database của order-service (xem README.md cùng thư mục):
--   psql ... -v techs='{12,15}' -v lat=10.8475 -v lng=106.8010 -f f1_g30_stall_incident_sample.sql
-- techs: id tài khoản KTV (tủ hoặc drone) sẽ thấy lời mời trong app — dùng tài khoản test.
-- Xoá: f1_g30_stall_incident_sample_clean.sql

\set ON_ERROR_STOP on
\if :{?techs}
\else
  \set techs '{}'
\endif
\if :{?lat}
\else
  \set lat 10.8475
\endif
\if :{?lng}
\else
  \set lng 106.8010
\endif

BEGIN;

SET search_path TO order_schema;

-- Đơn mẫu: sao cột từ đơn drone gần nhất để khỏi phụ thuộc danh sách cột, rồi thay mọi dữ liệu cá nhân.
CREATE TEMP TABLE sample_order ON COMMIT DROP AS
SELECT * FROM orders WHERE type = 'DRONE_DELIVERY' ORDER BY id DESC LIMIT 1;

DO $$ BEGIN
    IF NOT EXISTS (SELECT 1 FROM sample_order) THEN
        RAISE EXCEPTION 'Chưa có đơn drone nào để làm mẫu — tạo một đơn drone trước';
    END IF;
    IF EXISTS (SELECT 1 FROM orders WHERE order_code = 'SAMPLE-G30-1') THEN
        RAISE EXCEPTION 'Data mẫu đã có — chạy f1_g30_stall_incident_sample_clean.sql trước';
    END IF;
END $$;

UPDATE sample_order SET
    id = nextval(pg_get_serial_sequence('order_schema.orders', 'id')),
    order_code = 'SAMPLE-G30-1',
    -- Khoá chống gửi trùng của đơn gốc là duy nhất theo khách — đơn mẫu không mang theo.
    idempotency_key = NULL,
    -- Đơn drone đang bay vẫn ở trạng thái lúc chờ điều phối; đơn gốc đã kết thúc thì đưa về trạng thái đó.
    status = CASE WHEN status IN ('COMPLETED', 'CANCELED', 'EXPIRED', 'STORING', 'FAILED') THEN 'AWAITING_DISPATCH'
                  ELSE status END,
    payment_status = 'PAID',
    delivery_stage = 'DROP_REPORTED',
    fulfillment_mode = 'STANDARD',
    sender_name = 'Khách mẫu (SAMPLE)',
    sender_phone = '0900000000',
    sender_email = NULL,
    receiver_name = 'Người nhận mẫu (SAMPLE)',
    receiver_phone = '0900000001',
    receiver_email = NULL,
    receiver_user_id = NULL,
    delegate_phone = NULL,
    delegate_name = NULL,
    delegate_note = NULL,
    pickup_address = 'Địa chỉ mẫu — không có thật',
    pickup_note = NULL,
    delivery_address = NULL,
    customer_note = 'Đơn mẫu F1-G30, không giao thật',
    staff_note = 'SAMPLE — data mẫu xem giao diện sự cố drone dừng bất thường',
    pin_code = NULL,
    pin_code_issued_at = NULL,
    reserved_box_id = NULL,
    created_at = now() - interval '40 minutes',
    updated_at = now() - interval '12 minutes';

INSERT INTO orders SELECT * FROM sample_order;

-- Nhiệm vụ: sao nhiệm vụ của đơn gốc, đã dừng vì sự cố.
CREATE TEMP TABLE sample_mission ON COMMIT DROP AS
SELECT m.* FROM drone_missions m
WHERE m.order_id = (SELECT o.id FROM orders o WHERE o.type = 'DRONE_DELIVERY' AND o.order_code <> 'SAMPLE-G30-1'
                    AND EXISTS (SELECT 1 FROM drone_missions x WHERE x.order_id = o.id)
                    ORDER BY o.id DESC LIMIT 1);

DO $$ BEGIN
    IF NOT EXISTS (SELECT 1 FROM sample_mission) THEN
        RAISE EXCEPTION 'Chưa có nhiệm vụ drone nào để làm mẫu — cần một đơn drone đã được KTV tiếp nhận';
    END IF;
END $$;

UPDATE sample_mission SET
    id = nextval(pg_get_serial_sequence('order_schema.drone_missions', 'id')),
    order_id = (SELECT id FROM orders WHERE order_code = 'SAMPLE-G30-1'),
    status = 'DROP_REPORTED',
    failed_stage = 'EN_ROUTE',
    last_accept_idempotency_key = NULL,
    last_loading_idempotency_key = NULL,
    last_launch_idempotency_key = NULL,
    launching_at = now() - interval '30 minutes',
    ended_at = now() - interval '1 minute',
    ended_by_user_id = NULL,
    end_note = 'Drone dừng bất thường (data mẫu)',
    return_status = NULL,
    return_station_id = NULL,
    return_started_at = NULL,
    return_overdue_at = NULL,
    returned_at = NULL,
    created_at = now() - interval '35 minutes',
    updated_at = now() - interval '1 minute';

INSERT INTO drone_missions SELECT * FROM sample_mission;

-- 12 phút đứng yên (1 điểm / 10 giây, lệch GPS vài mét) sau một đoạn đang bay tới.
INSERT INTO drone_flight_track_points (order_id, mission_id, drone_code, stage, latitude, longitude, altitude_m,
                                       heading_deg, speed_mps, battery_percent, source, recorded_at)
SELECT m.order_id, m.id, m.drone_code, 'EN_ROUTE',
       :lat - (20 - g) * 0.00045, :lng - (20 - g) * 0.0003, 35, 34, 8.5, 82 - g / 4, 'DRONE',
       now() - interval '13 minutes' - (20 - g) * interval '10 seconds'
FROM sample_mission m, generate_series(0, 19) g;
INSERT INTO drone_flight_track_points (order_id, mission_id, drone_code, stage, latitude, longitude, altitude_m,
                                       heading_deg, speed_mps, battery_percent, source, recorded_at)
SELECT m.order_id, m.id, m.drone_code, 'EN_ROUTE',
       :lat + sin(g) * 0.00002, :lng + cos(g) * 0.00002, 34.5, 34, 0.2, 77 - g / 6, 'DRONE',
       now() - interval '12 minutes' + g * interval '10 seconds'
FROM sample_mission m, generate_series(0, 72) g;

-- Sự cố do hệ thống tự mở.
INSERT INTO drone_parcel_incidents (
    incident_code, order_id, mission_id, drone_unit_id, drone_code, reported_by_user_id, idempotency_key, reason,
    status, parcel_status, recovery_status, inspection_status, redelivery_status, compensation_status,
    return_flight_status, drop_latitude, drop_longitude, gps_source, telemetry_stale, camera_status,
    incident_kind, stall_reason, stalled_since, auto_detected, recovery_offer_radius_m, recovery_offered_at,
    created_at, updated_at)
SELECT 'DPI-SAMPLE-G30-1', m.order_id, m.id, m.drone_unit_id, m.drone_code, 0, 'sample-g30-stall-1',
       'Drone ' || m.drone_code || ' đứng yên một chỗ 12 phút giữa chuyến (drone đang trên đường) tại '
           || to_char(:lat::numeric, 'FM990.000000') || ', ' || to_char(:lng::numeric, 'FM990.000000')
           || ' — hệ thống tự mở sự cố (data mẫu)',
       'INVESTIGATING', 'RECOVERY_PENDING',
       CASE WHEN cardinality(:'techs'::bigint[]) > 0 THEN 'OFFERED' ELSE 'AWAITING_ASSIGNMENT' END,
       'AWAITING_ASSIGNMENT', 'NOT_REQUIRED', 'NOT_REQUIRED', 'RETURN_REQUESTED',
       :lat, :lng, 'TELEMETRY', FALSE, 'UNAVAILABLE',
       'DRONE_STALLED', 'STATIONARY', now() - interval '12 minutes', TRUE, 5000, now() - interval '1 minute',
       now() - interval '1 minute', now() - interval '1 minute'
FROM sample_mission m;

-- Lời mời "Nhận việc" cho các KTV đã chọn (khoảng cách mẫu tăng dần).
INSERT INTO drone_recovery_offers (incident_id, technician_id, technician_type, distance_m, radius_m, status, offered_at)
SELECT i.id, t.technician_id, 'LOCKER_TECHNICIAN', 900 + (t.ord - 1) * 1300, 5000, 'OFFERED', now() - interval '1 minute'
FROM drone_parcel_incidents i,
     unnest(:'techs'::bigint[]) WITH ORDINALITY AS t(technician_id, ord)
WHERE i.incident_code = 'DPI-SAMPLE-G30-1';

INSERT INTO drone_incident_timeline (incident_id, event_type, from_status, to_status, actor_user_id, note, created_at)
SELECT i.id, e.event_type, NULL, e.to_status, NULL, e.note, now() - interval '1 minute' + e.ord * interval '1 second'
FROM drone_parcel_incidents i,
     (VALUES (1, 'DRONE_STALL_DETECTED', 'INVESTIGATING', NULL::text),
             (2, 'RETURN_REQUEST', 'RETURN_REQUESTED', 'Đã gửi lệnh quay về cho drone (data mẫu)'),
             (3, 'RECOVERY_OFFERED', 'OFFERED', 'Đã báo KTV đang trực trong bán kính 5 km — ai nhận trước sẽ đi thu hồi'))
         AS e(ord, event_type, to_status, note)
WHERE i.incident_code = 'DPI-SAMPLE-G30-1'
  AND (e.event_type <> 'RECOVERY_OFFERED' OR i.recovery_status = 'OFFERED');

UPDATE drone_incident_timeline t SET note = i.reason
FROM drone_parcel_incidents i
WHERE t.incident_id = i.id AND i.incident_code = 'DPI-SAMPLE-G30-1' AND t.event_type = 'DRONE_STALL_DETECTED';

INSERT INTO order_status_history (order_id, old_status, new_status, note, created_at)
SELECT m.order_id, 'EN_ROUTE', 'DROP_REPORTED',
       'Hệ thống tự mở sự cố drone dừng bất thường DPI-SAMPLE-G30-1 (data mẫu)', now() - interval '1 minute'
FROM sample_mission m;

COMMIT;

SELECT i.id AS incident_id, i.incident_code, i.recovery_status, o.order_code,
       (SELECT count(*) FROM order_schema.drone_recovery_offers r WHERE r.incident_id = i.id) AS offers
FROM order_schema.drone_parcel_incidents i JOIN order_schema.orders o ON o.id = i.order_id
WHERE i.incident_code = 'DPI-SAMPLE-G30-1';
