-- F1-G24: "Drone đáp đúng tủ trong bán kính" (app.drone.telemetry.arrival-radius-m) đổi từ số nguyên 2–500 m
-- (mặc định 30) sang số thập phân 0,3–3 m (mặc định 3). Giá trị admin đã lưu nằm ngoài khoảng mới thì bị bỏ qua và
-- ghi cảnh báo mỗi lần đọc (telemetry đọc liên tục), nên xoá để quay về mặc định; ghi dòng lịch sử như khi admin bấm
-- "Về mặc định" (actor NULL = hệ thống). Giá trị nguyên cũ còn hợp lệ ở khoảng mới chỉ có 2 và 3 — giữ nguyên.
INSERT INTO order_schema.system_setting_audits (setting_key, old_value, new_value, actor_user_id)
SELECT setting_key, setting_value, NULL, NULL
FROM order_schema.system_settings
WHERE setting_key = 'app.drone.telemetry.arrival-radius-m'
  AND setting_value NOT IN ('2', '3');

DELETE FROM order_schema.system_settings
WHERE setting_key = 'app.drone.telemetry.arrival-radius-m'
  AND setting_value NOT IN ('2', '3');
