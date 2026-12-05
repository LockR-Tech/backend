# Hỏi đáp nhanh cho kỹ thuật viên drone

Các câu KTV drone hay hỏi khi dùng app, trả lời ngắn. Chi tiết xem tài liệu "Hướng dẫn nghiệp vụ cho kỹ thuật viên drone".

## Ca làm và lời mời lấy hàng

### Vì sao tôi không được mời lấy hàng?

Cách hỏi khác: "không có đơn nào", "không nhận được lời mời", "sao không có việc".

- Chưa **Vào ca**, hoặc GPS quá cũ (quá 10 phút không cập nhật thì bị ưu tiên sau): bấm nút định vị.
- Đang bận: có lời mời hoặc việc lấy hàng dở, đang cầm kiện chưa gán drone, hoặc nhiệm vụ chưa kết thúc.
- Ở xa hơn bán kính lấy hàng (mặc định 5 km), hoặc vừa từ chối / bỏ lỡ lời mời của chính đơn đó (chờ 10 phút).
- Đơn đang bị chặn (tạm dừng bay, trạm dừng, thời tiết, bãi đáp, tủ lỗi) hoặc chưa thanh toán.

### Lời mời lấy hàng có bao lâu để trả lời?

- **180 giây** (mặc định). Bấm **Nhận lấy hàng** hoặc **Từ chối**; hết giờ thì hệ thống mời người khác.

### Nhận việc rồi phải tới lấy hàng trong bao lâu?

- Mặc định **60 phút**. Quá hạn chưa xác nhận đã lấy thì việc bị thu hồi và mời KTV khác.

### Vì sao tôi không hết ca được?

- Đang giữ việc lấy hàng chưa xong: hoàn tất hoặc báo **Không lấy được** trước. Hết ca khi đang có lời mời thì coi như từ chối.

## Lấy hàng và nạp kiện

### Bấm Đã lấy hàng mà app báo quá xa hoặc chưa có GPS?

- Phải đứng cách điểm lấy không quá **300 m** (mặc định) và GPS ca trực phải còn mới. Bấm cập nhật GPS tại chỗ rồi xác nhận lại.
- Cần **Mã lấy hàng (6 số)** người gửi đọc, kiểm kiện đúng khai báo và **chụp ảnh kiện**.

### Người gửi không có nhà hoặc kiện sai khai báo thì làm gì?

- Bấm **Không lấy được**, chọn lý do (**Không gặp được người gửi**, **Kiện không đúng khai báo**, **Không tìm thấy địa chỉ**, hoặc khác kèm ghi chú). Đơn kết thúc "giao không hoàn tất", người gửi được ghi hoàn tiền.

### Lấy kiện xong có bỏ vào ô ở tủ bay không?

- Không. Mang kiện tới tủ bay và **nạp trực tiếp lên drone**; không bỏ vào ô nào.

### Vì sao không gán được drone cho đơn?

- Chỉ KTV đã lấy kiện mới gán được. Drone phải đỗ tại tủ gửi, đang **Sẵn sàng**, pin trên **20 %**; chưa biết pin thì cập nhật pin trước.
- Tủ gửi, tủ nhận phải hoạt động, bãi đáp hai đầu tốt, không trạm nào đang dừng. App liệt kê lý do từng drone không đủ điều kiện.

### Kiện nặng hơn khai báo thì sao?

- Vượt mức khai quá sai số (mặc định 50 g) thì đơn chờ khách trả thêm phần chênh; chưa trả đủ thì **chưa phóng được**. Khách từ chối hoặc quá 60 phút chưa trả thì đơn huỷ, bạn trả kiện cho người gửi và bấm **Xác nhận đã trả kiện**.

## Phóng và bay

### Vì sao bấm Phóng bị từ chối?

Cách hỏi khác: "không phóng được drone", "khi nào không bay được".

- Chưa xác nhận nạp đủ ba mục, hoặc khách chưa trả đủ tiền (gồm phụ phí).
- Đang tạm dừng bay toàn hệ thống, trạm cất cánh hoặc tủ nhận bị dừng; ngoài khung giờ bay.
- Drone hết được giữ cho nhiệm vụ hoặc pin không đủ; tủ nhận hoặc bãi đáp lỗi.
- Thời tiết tuyến không an toàn, hoặc không có dữ liệu thời tiết.

### Xem thời tiết trước khi bay ở đâu?

- Đầu tab **Điều phối** có khung thời tiết từng trạm; trạm mưa, gió mạnh, chưa có dự báo hoặc đang dừng được đưa lên đầu. Chi tiết đơn có **Thời tiết tuyến bay**.
- Ngưỡng mặc định: gió ≤ 30 km/h, giật ≤ 40 km/h, tầm nhìn ≥ 1.500 m, không mưa.

### Thấy trạm không an toàn thì tôi tự dừng bay ở trạm được không?

Cách hỏi khác: "tạm dừng trạm", "dừng bay ở trạm", "khoá trạm".

- Được, nếu bạn **đang trong ca** và đó là trạm của drone bạn phụ trách hoặc hai đầu chuyến bạn đang chạy. Bấm **Tạm dừng bay ở trạm này** trong khung thời tiết của trạm, chọn lý do, **bắt buộc ghi chú**.
- Không đặt giờ mở lại, không ghi đè lệnh dừng đang có. **Chỉ quản trị viên mở lại**; mọi admin được báo ngay.

### Trạm tôi dừng rồi, mở lại thế nào?

- KTV không mở lại được. Báo admin; admin mở lại ở trang **Thời tiết & bay** trên web khi đã an toàn.

### Chặng bay không tự chuyển thì làm sao?

- Drone không gửi tín hiệu thì bấm **Xác nhận** từng chặng; chặng chỉ đi tới, không lùi. App báo chặng vừa đổi thì tải lại trước khi xác nhận. Đơn DEMO tự chuyển chặng, không xác nhận tay được.

### Drone đã tới tủ mà không nhả hàng?

- Kiểm tra camera nhận đúng mã ArUco của ô trong đơn, ống kính sạch, đủ sáng; bộ điều khiển drone có mạng và đúng giờ.
- Drone chỉ nhả khi tủ báo nắp đã mở xong. Nắp không mở / đóng sau 5 lần gửi lại thì đơn báo sự cố: cho drone quét lại mã hoặc báo chuyến bay thất bại.
- Xem từng bước ở **Nhật ký drone – tủ** trong chi tiết đơn.

### Kiện rơi khi drone đang bay thì báo thế nào?

- Chi tiết đơn đang bay › **Giám sát camera trực tiếp** › **Báo rơi kiện**, nhập mô tả quan sát. Không dùng **Báo chuyến bay thất bại** hay **Giao không hoàn tất** cho trường hợp rơi kiện.

### Huỷ chuyến trước khi bay thế nào?

- Nhiệm vụ đang chờ nạp hoặc sẵn sàng phóng: **Hủy trước khi bay**, chọn lý do. Đã phóng thì không huỷ được, dùng **Báo chuyến bay thất bại**.

### Drone lỗi trước khi phóng thì đổi drone khác được không?

- Được: **Đổi drone**, chọn drone khác đang sẵn sàng tại tủ gửi; nạp và kiểm lại kiện trên drone mới. Phụ phí đã tính không bị tính lại.

## Xem lại lịch sử

### Xem lại các đơn tôi đã giao xong ở đâu?

Cách hỏi khác: "lịch sử đơn", "đơn cũ biến mất", "đơn đã hoàn tất".

- Tab **Điều phối** › nút **Đơn đã xong**: đơn hoàn tất, huỷ hoặc quá hạn bạn từng phụ trách, mới nhất trước.

### Xem lịch sử chuyến bay của drone ở đâu?

- Tab **Đội bay** › chọn drone bạn phụ trách › **Lịch sử chuyến bay**: giờ cất cánh, kết thúc, pin lúc cất cánh, KTV của chuyến. Không có thông tin khách. Drone của người khác thì không xem được.

### Nhật ký drone – tủ để làm gì?

- Trong chi tiết đơn bạn đang hoặc đã làm: các thông điệp giữa drone và tủ (mở nắp, nhả hàng, đóng nắp…), mới nhất trước. Dùng để biết chuyến kẹt ở bước nào; bước lỗi tô đỏ.

### Có xem được lịch sử bảo trì của drone trên app không?

- App không có lịch sử bảo trì riêng theo drone. Có **Nhật ký bảo trì** (ghi chú) cho drone bạn phụ trách; lịch sử đầy đủ admin xem trên web.

## Đội bay và bảo trì

### Nhận phụ trách hoặc bàn giao drone thế nào?

- Tab **Đội bay**: **Nhận xử lý** drone chưa có KTV; **Nhả phụ trách** khi bàn giao ca. Drone đã có người khác phụ trách thì không nhận được.
- Nhận hoặc nhả phụ trách thì mọi lịch bảo trì định kỳ của drone chuyển theo KTV phụ trách mới. Phiếu sự cố cũ không chuyển.

### Vì sao không chuyển drone về Sẵn sàng được?

- Drone còn phiếu chưa xong thì chưa về Sẵn sàng hoặc Đang sạc; hoàn tất phiếu trước. Drone đang bay thì dùng **Báo chuyến bay thất bại**.

### Lịch bảo trì định kỳ drone làm thế nào?

- Tab **Định kỳ** › **Kiểm tra** trên thẻ lịch, chấm đủ mọi mục. Chưa tới hạn thì chưa ghi được. Có mục không đạt thì drone chuyển **Lỗi** và hệ thống mở phiếu giao cho bạn.

### "Kiểm tra thay 1 lần" trên lịch drone là gì?

- Kỳ của drone khác đã quá hạn mà KTV phụ trách chưa làm, admin giao riêng kỳ đó cho bạn. Bạn chỉ làm 1 lần; các kỳ sau vẫn của KTV phụ trách drone. Xem ở phần **Kỳ được giao kiểm tra thay**.

### Bị khoá lệnh tay trong Công cụ bay?

- Drone bạn phụ trách đang giao hàng thì lệnh tay bị khoá. Chỉ mở khoá khi chắc chắn kết nối hiện tại không phải drone đó. Công cụ bay chỉ dùng với SITL hoặc kênh điều khiển riêng của đội bay.

## Trợ lý hỏi đáp

### Trợ lý xem được đơn drone và drone của tôi không?

Cách hỏi khác: "hỏi trợ lý đơn drone đang làm", "trợ lý tra thời tiết trạm", "trợ lý xem lịch sử bay".

- Được, khi bạn đang dùng app với vai trò **Kỹ thuật viên drone**. Lúc hỏi, trợ lý tra được: đơn drone bạn đang được mời hoặc đang làm và chi tiết từng đơn, đơn đã xong, ca trực, thời tiết và trạng thái bay các trạm, trạm của drone bạn phụ trách, danh sách drone, lịch sử bay của drone bạn phụ trách, sự cố rơi kiện, phiếu sự cố drone, lịch bảo trì của bạn, hiệu suất; hàng chờ phóng, chi tiết và lịch sử xử lý từng phiếu / sự cố, nhật ký drone ↔ tủ và thời tiết chặng bay của một đơn, nhật ký từng drone, lịch sử kiểm tra định kỳ, việc thu hồi kiện được giao, điểm đánh giá của bạn, KTV đang trong ca.
- Ví dụ: "Đơn drone tôi đang làm tới chặng nào?", "Trạm nào đang mưa hoặc đang dừng bay?", "Drone tôi phụ trách còn bao nhiêu pin?", "Đơn này thả hàng lỗi ở bước nào?".
- Trợ lý chỉ xem, không nhận đơn, không phóng, không dừng hay mở lại trạm.
