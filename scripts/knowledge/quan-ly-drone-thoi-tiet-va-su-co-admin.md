# Quản lý drone, thời tiết, điều khiển bay và sự cố rơi kiện cho Quản trị viên

Tài liệu nội bộ cho **Quản trị viên (ADMIN)**: đội drone, theo dõi đơn giao bằng drone, dừng / mở bay theo thời tiết và xử lý sự cố rơi kiện.

## Thêm drone, chuyển trạm, đổi mã và gán KTV drone

- **Đội bay** (`/admin/drones`) › **Thêm drone**: mã drone duy nhất và **Tủ gốc** có bãi đáp. Chưa có tủ nào có bãi đáp thì chưa thêm được drone.
- Hồ sơ drone › **KTV phụ trách**: chọn KTV Drone rồi **Lưu**; phiếu sự cố mới của drone gửi riêng người này (khi đang trong ca). **Chưa phân công**: báo cho mọi KTV Drone. Mọi lịch bảo trì định kỳ của drone chuyển theo KTV phụ trách mới.
- **Trạm / Kiosk của drone**: chuyển drone sang tủ khác có bãi đáp; bị khoá khi drone đang giữ chỗ hoặc đang bay.
- **Đổi mã**: app KTV và thiết bị bay phải dùng mã mới ngay.
- **Cập nhật pin** tay 0–100 %; ghi 100 % sẽ lưu luôn lần sạc gần nhất. Pin do drone tự báo không tính là lần sạc.
- **Xoá drone** (có lý do): gỡ KTV, nhả bộ điều khiển, giữ nhật ký; không xoá được khi đang có nhiệm vụ bay.

## Các trạng thái của drone nghĩa là gì

- **Sẵn sàng**: rảnh ở trạm, nhận được đơn nếu pin trên ngưỡng.
- **Đã giữ cho nhiệm vụ**: đã gán cho một đơn, chưa bay.
- **Đang bay**: đang thực hiện chuyến.
- **Đang bay về trạm**: đã thả hàng vào ô, đang bay về trạm nhà; chưa nhận đơn mới, chỉ đổi tay sang **Lỗi** được. Về **Sẵn sàng** hoặc **Đang sạc** khi được xác nhận đã về.
- **Đang sạc**: chưa nhận đơn.
- **Bảo trì**: admin hoặc KTV đưa vào kiểm tra; không nhận chuyến mới.
- **Lỗi (Đang sửa lỗi)**: đang có phiếu sự cố; hoàn tất phiếu thì mới trở lại hoạt động.
- Drone có pin bằng hoặc dưới ngưỡng (mặc định 20 %, chỉnh ở Cấu hình nghiệp vụ) không được nhận đơn và không được cất cánh.
- **Bảo trì & sự cố Drone** (`/admin/drone-maintenance`) › **Sự cố Drone** › phần sức khỏe đội bay: chip **Cần can thiệp** gom drone lỗi, bảo dưỡng hoặc pin yếu.

## Chuyển drone sang bảo trì hoặc báo sự cố drone

- **Bảo trì** (thẻ drone hoặc hồ sơ): nên giữ **Tạo phiếu bảo trì Drone (Kế hoạch bảo trì)** — tạo phiếu 1 lần hoặc định kỳ cho KTV phụ trách; kiểm tra **đạt** thì drone tự về **Sẵn sàng**. Bỏ chọn thì chỉ đổi trạng thái, không phiếu, không báo KTV, phải tự **Kích hoạt** lại.
- Drone **đang giữ chỗ hoặc đang bay** không chuyển bảo trì được: xong chuyến đã.
- **Báo hỏng**: **Bảo trì & sự cố Drone** › **Sự cố Drone** › **Tạo báo cáo sự cố Drone** (drone, tiêu đề, mô tả, tối đa 10 ảnh). Drone chuyển **Lỗi** ngay và mở phiếu `RPT-…` cho KTV Drone.
- Tạo lịch bảo dưỡng định kỳ mới cho drone cũng đưa drone vào **Bảo trì** cho tới khi lần kiểm tra đầu tiên **Đạt**.
- Kiểm tra **Không đạt** tự mở phiếu sự cố; hạn kế tiếp chỉ dời khi phiếu hoàn tất.

## Bộ điều khiển và camera của drone

- Hồ sơ drone › khối phần cứng: **Raspberry Pi** (địa chỉ, lần cập nhật), **Pixhawk** (chế độ bay, GPS, vệ tinh), **nguồn** (pin, điện áp).
- Drone chưa có bộ điều khiển: chọn Pi phát hiện được hoặc nhập IP; hệ thống kiểm tra kết nối và chặn gán trùng. **Gỡ bộ điều khiển** trước khi lắp sang drone khác.
- **Camera trực tiếp** chỉ hiện khi drone đang phát luồng thật; không có luồng thì trang ghi lý do, không có hình giả.
- **Nhật ký IoT** trong hồ sơ drone và trang **Nhật ký giao tiếp IoT** cho biết thông điệp giữa drone, tủ và máy chủ trong mỗi lần thả hàng; lọc theo mã đơn để tìm chỗ lỗi.

## Trang Nhật ký giao tiếp IoT đọc thế nào

- Menu **Nhật ký giao tiếp IoT**: thông điệp MQTT giữa hệ thống, drone và tủ, gom thành nhóm. Bốn tab:
  - **Giao hàng theo đơn**: mỗi đơn drone một nhóm (Đơn / Người gửi), từ lúc drone hỏi ô đích tới lúc kiện sẵn sàng cho khách.
  - **Thử nắp trượt**: các lượt thử nắp theo mã ArUco (chế độ thử nắp do admin bật / tắt ngay trên trang).
  - **Thử servo**: các lượt **Xoay servo** thử trên drone. Servo quay thật — không để kiện hay tay gần chốt.
  - **Khác**: thông điệp không thuộc đơn hay lượt thử nào.
- Mỗi nhóm ghi số thông điệp, số lỗi và thông điệp mới nhất; **Mở rộng tất cả** / **Thu gọn tất cả** để xem chi tiết.
- Lọc theo **Mã đơn**, drone, sự kiện và **Trạng thái xử lý** (lỗi, từ chối, bỏ qua). Các sự kiện hay gặp: Drone hỏi ô đích, Thấy mã ArUco, Mã ArUco hợp lệ / bị từ chối, Yêu cầu mở nắp, Nắp đã mở, Bắt đầu thả hàng, Thả hàng xong, Nhả kiện thất bại, Yêu cầu đóng nắp, Nắp đã đóng, Sẵn sàng nhận hàng, Huỷ vì an toàn.
- KTV drone xem được phần tương tự trong app (**Nhật ký drone – tủ** ở chi tiết đơn của mình).

## Theo dõi một đơn giao bằng drone

- **Hành trình drone** (`/admin/drone-orders`) tự cập nhật: thẻ **Đang thực hiện**, **Chờ điều phối**, **Đang bay**, **Đã kết thúc**.
- Chi tiết hành trình: lấy hàng tận nhà (KTV, khoảng cách, ảnh kiện), thời tiết tuyến, bản đồ, đường bay đã lưu (tải CSV), camera.
- Các chặng: chờ điều phối → KTV nhận lấy hàng → đã lấy kiện → nạp hàng → cất cánh → đang bay → tiếp cận → tới nơi → thả vào ô, chờ người nhận lấy.
- KTV có 3 phút trả lời lời mời lấy hàng (mặc định), quá thì hệ thống mời người gần kế tiếp; nhận rồi mà quá 60 phút chưa lấy thì chuyển người khác. Còn đang tìm KTV, admin chọn KTV rồi **Gán KTV**.
- Khách hỏi "đơn tới đâu": đọc chặng hiện tại và giờ cập nhật gần nhất trên trang này, đừng đoán giờ tới.

## Drone bay về trạm sau khi giao và xác nhận thay KTV

- Hàng vào ô xong, drone chuyển **Đang bay về trạm**. Đơn vẫn nằm ở nhóm **Đang thực hiện** với khối **Drone bay về trạm**: giờ thả hàng, trạm nhà, hạn về.
- KTV đã phóng chuyến, hoặc **KTV tủ phụ trách trạm nhà** (tab **Kiểm tra tủ** trên app KTV tủ), bấm **Drone đã về trạm** kèm % pin; drone gửi tín hiệu đáp trong bãi trạm nhà thì hệ thống tự xác nhận. Dòng đã về ghi rõ nguồn: "KTV xác nhận", "KTV tủ ở trạm xác nhận", "admin xác nhận"…
- Không liên lạc được ai: nhập % pin, ghi chú rồi bấm **Xác nhận drone đã về trạm** ngay trong khối đó. Pin bằng hoặc dưới ngưỡng nhận đơn thì drone chuyển **Đang sạc**, còn lại **Sẵn sàng**.
- Quá hạn về (**Flight control** › `app.order.drone-return-timeout-minutes`, mặc định 30 phút, 0 = tắt) thì drone chuyển **Lỗi** kèm phiếu sự cố, admin và KTV được báo. Xác nhận đã về sau đó chỉ để ghi nhận; drone giữ **Lỗi** tới khi phiếu hoàn tất.

## Đơn drone bị chặn hoặc không giao được thì xử lý thế nào

- Đơn **đã trả tiền** nhưng không phục vụ được (thời tiết, trạm dừng, phiếu drone / tủ / bãi đáp) hiện trạng thái bị chặn. Quá 30 phút (mặc định) mà chưa hết nguyên nhân và chưa ai xử lý thì đơn tự đóng **giao không hoàn tất** và tự mở hoàn tiền.
- Không KTV nào nhận lấy hàng sau 120 phút (mặc định): tự đóng và hoàn tiền. Nợ phụ phí cân lệch quá 60 phút: huỷ, hoàn phần đã trả, trả kiện.
- Muốn đóng ngay: chi tiết hành trình › **Xác nhận giao không hoàn tất**, chọn lý do (chọn **Lý do khác** thì phải ghi chú). Khách và người nhận được báo, ô nhận và drone được nhả, phiếu hoàn tự tạo.
- Lý do hiện với khách, ví dụ "Thời tiết tuyến bay không an toàn", "Không có kỹ thuật viên nhận lấy hàng".
- Chỉ đóng được khi kiện **chưa vào ô nhận**.
- Kiện đã rời tay người gửi: theo dõi mục **Kiện chờ trả người gửi**, bấm **Xác nhận đã trả kiện** sau khi trả thật. Ô gửi đang chứa kiện được giữ tới lúc đó.

## Vì sao khách không đặt được đơn drone

- Đang **tạm dừng bay toàn hệ thống**, hoặc trạm gửi / trạm nhận đang dừng, hoặc thời tiết vượt ngưỡng / không có dữ liệu dự báo.
- Tủ nhận hoặc tủ bay **chưa có KTV phụ trách**, không hoạt động, bãi đáp không **OK**, hoặc chưa có toạ độ.
- Điểm lấy hàng quá xa tủ có bãi đáp (mặc định 5.000 m), quãng bay quá dài (mặc định 5.000 m) hoặc quá ngắn (mặc định dưới 200 m thì nên gửi thẳng vào tủ).
- Kiện vượt kích thước, khối lượng hoặc giá trị khai báo tối đa; khách đang có quá số đơn drone mở (mặc định 3).
- Không tủ nào gần điểm lấy hàng có bãi đáp sẵn sàng và drone dùng được.
- Ngoài khung giờ bay thì không phóng được. Các mức trên chỉnh ở Cấu hình nghiệp vụ › **Đơn hàng & giá**, hoặc tab **Ngưỡng & điều kiện bay**.

## Dừng bay toàn hệ thống hay dừng một trạm

- **Tạm dừng bay toàn hệ thống** (`/admin/flight-control`): dùng khi có lệnh cấm bay hoặc thời tiết xấu diện rộng. Mọi trạm ngừng nhận đơn drone, đội bay không phóng được; khách và đội bay đang có đơn được báo ngay. Đơn đã trả tiền bị chặn, quá hạn chặn thì tự đóng và hoàn tiền.
- **Tạm dừng trạm**: chỉ một khu vực. Chọn lý do (thời tiết tại trạm, bảo trì bãi đáp, lệnh cấm bay khu vực, lý do vận hành, lý do khác), ghi chú và **Tự mở lại lúc** (để trống = tới khi bạn mở). Đơn mới chọn trạm khác nếu có.
- Dừng trạm chỉ ảnh hưởng đơn drone; gửi hàng và thuê ô tại tủ đó vẫn bình thường.
- **Mở lại trạm**: đơn đang bị chặn được soát lại ngay; thời tiết vẫn xấu thì đơn vẫn bị chặn theo thời tiết.
- Lệnh dừng không tự gọi drone đang bay quay về; theo dõi chuyến đang bay tới khi hạ cánh.

## KTV drone tự tạm dừng bay ở trạm thì admin làm gì

- KTV drone **đang trong ca** được bấm **Tạm dừng bay ở trạm này** trên app cho trạm của drone mình phụ trách hoặc hai đầu chuyến mình đang chạy. Bắt buộc lý do và ghi chú; KTV không đặt giờ mở lại và không ghi đè lệnh dừng đang có.
- Mọi admin nhận thông báo ngay; bấm thông báo mở trang **Thời tiết & bay** (`/admin/flight-control`). Thẻ trạm ghi **Người dừng:** tên KTV.
- **Chỉ admin mở lại trạm** khi đã an toàn. Nhật ký dừng trạm ghi KTV là người dừng.

## Hệ thống tự dừng trạm theo thời tiết như thế nào

- Mỗi 5 phút hệ thống xét dự báo tại từng trạm. Vượt ngưỡng thì trạm tự dừng với lý do thời tiết, trời đủ điều kiện thì tự mở. Lệnh dừng do **admin** tạo thì hệ thống không tự mở.
- Ngưỡng mặc định: gió 30 km/h, gió giật 40 km/h, tầm nhìn tối thiểu 1.500 m, có mưa là không bay, chặn dự báo mưa / dông, xét dự báo 30 phút tới. Chỉnh ở tab **Ngưỡng & điều kiện bay**, lưu là có hiệu lực.
- Dự báo được xét lúc khách đặt, lúc đội bay nhận đơn, lúc phóng và với đơn đang chờ. Cả hai nguồn dự báo không trả lời thì mặc định chặn bay.
- **Kiểm tra thời tiết trước khi bay** chỉ tắt khi **thử nghiệm**: drone vẫn bay dù mưa bão, các trạm hệ thống đã dừng vì thời tiết được mở lại. **Bật lại ngay sau khi thử.**
- **Lịch sử chặn bay** cho biết mỗi lần chặn: nguyên nhân, bước, đơn, tuyến, chi tiết gió / mưa. **Nhật ký dừng trạm** cho biết ai dừng, ai mở.

## Cài đặt thử nghiệm drone phải tắt khi vận hành thật

- **Drone DEMO (bay giả lập)**: đơn drone mới chạy chặng bay giả lập thay vì drone thật.
- **Thử nắp trượt theo mã ArUco**: camera thấy mã thử thì nắp tủ thật mở rồi đóng, không cần đơn; trong lúc bật camera không xử lý giao hàng. Luôn có người cạnh tủ, thử xong tắt.
- **Mô phỏng ArUco trong phòng**, **demo drone cầm tay** (bỏ qua bước KTV): chỉ dùng khi trình diễn trong nhà.
- Kiểm tra cụm **Giả lập & demo** ở Cấu hình nghiệp vụ phải là "Đã tắt hết — vận hành chính thức" trước khi phục vụ khách.

## Khi drone rơi kiện thì các bước xử lý của admin là gì

1. Báo rơi: KTV đang phụ trách chuyến hoặc admin bấm **Báo rơi kiện** (kèm ảnh) ở chi tiết hành trình. Chuyến dừng ngay, drone chuyển **Lỗi**, đơn không đi tiếp được; mỗi chuyến chỉ một sự cố.
2. **Sự cố rơi kiện** (`/admin/drone-incidents`): hệ thống tự mở phiếu kiểm tra drone và chọn KTV tìm kiện gần nhất đang trong ca. Chưa có ai thì admin bấm KTV trên bản đồ để phân công; người được giao chưa bấm nhận thì phân công lại được.
3. KTV nhận việc, tìm, nộp kết quả kèm ảnh và vị trí GPS.
4. Admin **Duyệt xác minh kết quả tìm hàng của KTV** (xem ảnh, đối chiếu toạ độ, tình trạng kiện).
5. Tìm thấy kiện: hệ thống điều phối về trạm bay gần nhất; kiện về tới trạm thì bấm **Xác nhận kiện đã về …**.
6. Gửi phương án cho khách, khách đồng ý, giao lại hoặc chi bồi thường.
7. Drone không tự về được: đội bay đưa về rồi bấm **Xác nhận drone đã về trạm**.

Mục tiêu từ lúc báo rơi tới khi có kết quả tìm: 4 giờ (mặc định, chỉnh ở Cấu hình nghiệp vụ).

## Giao người tìm kiện: KTV tủ hay KTV drone

- Cả **KTV tủ** và **KTV drone** đang hoạt động đều nhận được. KTV drone đang bận đơn hoặc chuyến bay thì không giao được.
- Hệ thống tự chọn KTV trong ca, vị trí còn mới (mặc định trong 60 phút), gần điểm rơi. Vị trí rơi có thể là GPS drone, GPS máy người báo hoặc ước theo đường bay — trang ghi rõ nguồn và có phải dữ liệu cũ không.
- Kết quả KTV nộp: **Tìm thấy**, **Không tìm thấy**, **Không an toàn để thu hồi**; tình trạng: nguyên vẹn, hư nhẹ, hư nặng, không dùng được, chưa rõ. Bắt buộc có ảnh.
- Độ lệch toạ độ lớn hoặc ảnh không rõ: gọi KTV làm rõ trước khi duyệt; duyệt rồi không quay lại được.

## Chọn phương án cho khách sau sự cố rơi kiện

- **Giao lại miễn phí toàn bộ cước phí**: tiền bồi thường = 0; chỉ khi kiện đã về trạm / hub và không hư nặng.
- **Giao lại kiện + Bồi thường một phần**: kiện đã về, tiền > 0.
- **Chỉ bồi thường (không giao lại)**: kiện mất hoặc hư nặng, tiền > 0; đơn cũ đóng, nhả ô nhận.
- **Thoả thuận phương án riêng**: bắt buộc ghi nội dung thoả thuận, khách đọc được nội dung này.
- Mức gợi ý = giá trị khai báo × tỷ lệ (mặc định 60 %), có trần nếu đặt. Vượt mức gợi ý phải nhập lý do. Chính sách lấy theo lúc khách đặt đơn.
- **Hoàn phí giao hàng khi bồi thường** tạo thêm một phiếu hoàn phí giao riêng, chỉ khi phương án **có tiền bồi thường**. Thoả thuận riêng với số tiền 0 thì phải hoàn phí giao bằng cách khác (khách gửi yêu cầu hoàn tiền).
- Đang chờ khách phản hồi thì không gửi thêm; khách **yêu cầu xem xét lại** thì gửi phiên bản mới, bản cũ giữ trong **Lịch sử đề xuất phương án**.

## Giao lại và chi bồi thường xong khi nào

- **Giao lại**: hệ thống tự tạo đơn drone mới 0 đ, không lấy hàng tận nhà, dùng lại ô nhận cũ. Đơn giao lại không bị tự đóng vì chờ. Người nhận lấy hàng xong thì phần giao lại tự đóng; nút đóng tay chỉ dùng khi đơn giao lại đã hoàn tất mà sự cố chưa cập nhật.
- Trạm hết drone: admin được báo, cần đưa drone về trạm nhận kiện.
- **Bồi thường**: mặc định admin phải **Phê duyệt phiếu hoàn tiền bồi thường** rồi chuyển khoản ở trang **Hoàn tiền**. Lỗi tạo phiếu thì bấm **Thử lại lệnh chuyển khoản bồi thường**.
- Khi không còn phần nào dở, sự cố tự **Đã giải quyết**.
- Khách hỏi tiến độ: đọc dòng thời gian của sự cố; chỉ **người gửi** được phản hồi phương án, người nhận chỉ xem.
