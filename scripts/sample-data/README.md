# Data mẫu để xem giao diện

Các script ở đây tạo dữ liệu **mẫu** trên server thật để xem giao diện mà không cần bay drone. Mọi dữ liệu mẫu có dấu
`SAMPLE` và đều có lệnh dọn đi kèm. Không script nào gửi thông báo cho khách, đổi trạng thái drone hay động vào tủ.

Chạy trên VM, trong thư mục ứng dụng (`/opt/laundry-locker-microservices`). Trên VM, gateway ở cổng `8080` và
container Postgres tên `ll-ms-postgres`.

## 1. Hộp đen chuyến bay — `/admin/flight-logs` (F1-G29)

Script tạo 3 chuyến bay mẫu của drone `SAMPLE-S550` và gửi qua đúng API mà Pi dùng (ký HMAC bằng khoá suy từ
`DRONE_TELEMETRY_SECRET`):

| Chuyến | Nội dung |
|---|---|
| 1 | Giao hàng bình thường, hạ cánh và tắt động cơ |
| 2 | Đứng yên khoảng 12 phút giữa đường, pin xuống mức thấp, mất GPS rồi có lại, mất lái tự động |
| 3 | Thử trên bàn, góc nghiêng quá giới hạn |

```bash
python3 scripts/sample-data/flight_logs_sample.py
# Khoá được đọc từ container order-service. Hoặc đưa khoá trực tiếp:
python3 scripts/sample-data/flight_logs_sample.py --secret '<DRONE_TELEMETRY_SECRET>'
```

Sau đó mở `https://admin.locker-drone.tech/admin/flight-logs` và lọc drone `SAMPLE-S550`. File `.tlog` mẫu là byte
ngẫu nhiên, nên Mission Planner không mở được. Đường bay và sự kiện trên trang vẫn phát lại bình thường.

Dọn:

```bash
docker exec -i ll-ms-postgres psql -U postgres -d postgres \
  -c "DELETE FROM order_schema.drone_flight_logs WHERE drone_code = 'SAMPLE-S550';"
docker exec ll-ms-order-service rm -rf /data/drone-flight-logs/SAMPLE-S550
```

Sự kiện của chuyến bay bị xoá theo, nhờ `ON DELETE CASCADE`.

## 2. Sự cố "Drone dừng bất thường" (F1-G30)

> Chỉ chạy được **sau khi bản F1-G30 đã deploy**, vì cần migration V49 của order-service.

Script tạo:

- đơn mẫu `SAMPLE-G30-1`, sao từ đơn drone gần nhất và thay toàn bộ thông tin khách bằng dữ liệu mẫu;
- nhiệm vụ đã dừng;
- 12 phút đường bay đứng yên;
- sự cố `DPI-SAMPLE-G30-1` do hệ thống tự mở;
- lời báo việc "Nhận việc" cho các KTV mà anh chọn.

Script không gửi thông báo và không tạo phiếu kiểm tra drone.

**Bước 1: lấy id các tài khoản KTV test.** KTV phải bật ca trực trong app thì admin mới thấy avatar trên bản đồ:

```bash
docker exec -i ll-ms-postgres psql -U postgres -d postgres -c \
  "SELECT user_id, technician_type, on_duty, latitude, longitude FROM locker_schema.technician_presences ORDER BY user_id;"
```

**Bước 2: tạo sự cố mẫu.** `techs` là id các KTV sẽ thấy lời mời. `lat`/`lng` là chỗ drone dừng; nên chọn gần vị trí
KTV test, trong vòng 5 km:

```bash
docker exec -i ll-ms-postgres psql -U postgres -d postgres \
  -v techs='{12,15}' -v lat=10.8475 -v lng=106.8010 \
  < scripts/sample-data/f1_g30_stall_incident_sample.sql
```

**Bước 3: xem.**

- Admin: mở *Sự cố rơi kiện*, rồi mở `DPI-SAMPLE-G30-1`. Trang hiện banner "Hệ thống tự mở sự cố" và bản đồ quét: vòng
  radar, số KTV trong bán kính, avatar kèm tên. KTV đã được báo việc có nhãn "Đã báo".
- App KTV (tài khoản có trong `techs`): sự cố hiện ở đầu danh sách thu hồi. Bấm vào để xem khoảng cách, nút **Nhận việc**
  và nút chỉ đường. Sau khi nhận việc, KTV làm tiếp theo luồng thu hồi như hiện tại.

**Dọn:**

```bash
docker exec -i ll-ms-postgres psql -U postgres -d postgres < scripts/sample-data/f1_g30_stall_incident_sample_clean.sql
```

Lệnh dọn xoá đơn `SAMPLE-G30-1` và mọi thứ gắn với nó: nhiệm vụ, đường bay, sự cố, lời báo việc, dòng thời gian và
lịch sử đơn.

Cả hai script được kiểm tra trên Postgres thật trong test
`order-service/src/test/java/.../it/StallIncidentSampleDataPostgresTest.java`. Test tạo dữ liệu, đọc lại qua service,
cho KTV nhận việc, rồi dọn và kiểm không còn sót gì.
