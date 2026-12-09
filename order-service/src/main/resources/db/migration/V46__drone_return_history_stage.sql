-- F1-G21: dòng nhật ký chặng drone bay về trạm (F1-G19) được ghi cùng cặp chặng READY_FOR_PICKUP → READY_FOR_PICKUP
-- với dòng "đã gửi mã nhận hàng", nên web admin / app gắn nhầm nhãn "Gửi mã nhận hàng cho người nhận" và lấy nhầm
-- giờ gửi mã. Từ bản này DroneReturnFlightService ghi chặng đích riêng DRONE_RETURN; đổi các dòng cũ cho khớp.
-- Chỉ đụng các dòng do DroneReturnFlightService soạn (mẫu câu cố định), dòng gửi mã giữ nguyên.
UPDATE order_schema.order_status_history
SET new_status = 'DRONE_RETURN'
WHERE old_status = 'READY_FOR_PICKUP'
  AND new_status = 'READY_FOR_PICKUP'
  AND (note LIKE 'Drone % đã thả hàng, đang bay về trạm %'
    OR note LIKE 'Drone % đã về trạm %'
    OR note LIKE 'Drone % chưa về trạm %'
    OR note LIKE 'Drone chuyển % khi đang bay về — chặng bay về kết thúc%');
