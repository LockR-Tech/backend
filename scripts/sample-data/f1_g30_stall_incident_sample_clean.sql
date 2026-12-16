-- Xoá data mẫu F1-G30 do f1_g30_stall_incident_sample.sql tạo (đơn SAMPLE-G30-1 và mọi thứ gắn với nó).
\set ON_ERROR_STOP on
BEGIN;
SET search_path TO order_schema;

CREATE TEMP TABLE sample_ids ON COMMIT DROP AS
SELECT o.id AS order_id, i.id AS incident_id
FROM orders o LEFT JOIN drone_parcel_incidents i ON i.order_id = o.id
WHERE o.order_code = 'SAMPLE-G30-1';

DELETE FROM drone_recovery_offers WHERE incident_id IN (SELECT incident_id FROM sample_ids);
DELETE FROM drone_incident_timeline WHERE incident_id IN (SELECT incident_id FROM sample_ids);
DELETE FROM drone_incident_evidence WHERE incident_id IN (SELECT incident_id FROM sample_ids);
DELETE FROM drone_incident_resolution_proposals WHERE incident_id IN (SELECT incident_id FROM sample_ids);
DELETE FROM drone_parcel_incidents WHERE id IN (SELECT incident_id FROM sample_ids);
DELETE FROM drone_flight_track_points WHERE order_id IN (SELECT order_id FROM sample_ids);
DELETE FROM order_status_history WHERE order_id IN (SELECT order_id FROM sample_ids);
DELETE FROM drone_missions WHERE order_id IN (SELECT order_id FROM sample_ids);
DELETE FROM orders WHERE id IN (SELECT order_id FROM sample_ids);

COMMIT;
SELECT 'Đã xoá data mẫu F1-G30' AS result;
