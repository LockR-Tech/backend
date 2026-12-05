# Hỏi đáp nhanh cho kỹ thuật viên tủ

Các câu KTV tủ hay hỏi khi dùng app, trả lời ngắn. Chi tiết từng quy trình xem tài liệu "Quy trình vận hành và bảo trì tủ cho kỹ thuật viên".

## Ca làm và nhận việc

### Vì sao tôi bấm nhận việc mà app báo đang ngoài ca?

Cách hỏi khác: "không nhận được phiếu", "báo lỗi ngoài ca", "app bắt vào ca".

- Phải bấm **Vào ca** trên thẻ ca làm trước khi nhận phiếu. Ngoài ca app báo "Kỹ thuật viên đang ngoài ca trực. Vui lòng bật Vào ca trước khi nhận việc."
- Vào ca app xin quyền vị trí; cho phép để hệ thống điều phối việc gần bạn.
- Đăng xuất hoặc bấm **Hết ca** là ra khỏi ca, ngừng nhận phiếu mới.

### Vì sao tôi không thấy phiếu sự cố mới nào?

Cách hỏi khác: "không có thông báo phiếu", "phiếu không về máy tôi".

- Bạn đang ngoài ca: phiếu mới và thông báo chỉ gửi cho KTV **đang trong ca**.
- Phiếu của tủ có KTV phụ trách được gửi riêng cho người đó khi họ trong ca; KTV khác không nhận được.
- Bạn đang bật lọc **Tủ tôi phụ trách**: bỏ lọc để xem mọi phiếu.
- Phiếu đã có người khác nhận thì không còn ở hàng chờ.

### Vì sao tôi không nhận thêm được phiếu?

- Đang giữ từ **3 phiếu trễ hạn SLA** trở lên (mặc định, admin chỉnh được): xử lý xong phiếu trễ rồi nhận tiếp.
- Đang ngoài ca, phiếu đã định tuyến riêng cho KTV khác, hoặc phiếu vừa có người nhận.

### Tôi có phải bật GPS suốt không?

- Hệ thống chỉ đọc vị trí khi bạn trong ca. Vị trí dùng để chọn người gần nhất khi có kiện drone rơi; vị trí cũ quá 60 phút (mặc định) không được xét.
- Bấm nút cập nhật GPS để gửi lại vị trí hiện tại.

## Phiếu sự cố

### Nhận phiếu sự cố ở đâu, bấm nút nào?

- Tab **Sự cố** › phiếu có nhãn "MỚI" › **Nhận việc** (hoặc **Nhận việc ngay** trong hồ sơ phiếu). Phiếu chuyển sang đang xử lý và hiện ở tab **Việc của tôi**.

### Sửa xong rồi đóng phiếu thế nào?

Cách hỏi khác: "hoàn tất phiếu", "nghiệm thu phiếu", "kết thúc sự cố".

- Mở hồ sơ phiếu › **Nghiệm thu & Hoàn tất xử lý**: thêm ảnh sau khi sửa, ghi chú kỹ thuật, có thể bật **Mở thử ô sau sửa** (chỉ khi ô không giữ đơn) › xác nhận.
- Ảnh sau sửa chỉ bắt buộc khi admin bật "Bắt buộc ảnh nghiệm thu". Mỗi lần gửi tối đa 10 ảnh, mỗi phiếu tối đa 30 ảnh (mặc định).
- Chỉ KTV đang giữ phiếu hoặc admin đóng được.

### Khách báo lỗi mà tôi kiểm tra thấy ô vẫn bình thường thì làm gì?

- Bấm **Không đúng mô tả** trong hồ sơ phiếu và ghi phản hồi cho người báo (bắt buộc). Phiếu đóng ở trạng thái từ chối, ô trở lại như cũ.

### Tôi không làm tiếp phiếu được thì trả lại thế nào?

- **Trả lại phiếu về hàng chờ**, nhập lý do (bắt buộc). Phiếu về chờ nhận và không quay lại chính bạn.

### Phiếu sắp trễ SLA thì xin thêm giờ được không?

- Được, bấm **Gia hạn** trong phiếu bạn đang giữ: chọn số giờ, nhập lý do. Mặc định tối đa **2 lần**, mỗi lần tối đa **24 giờ**. Hết lượt thì nhờ admin gia hạn trên web.
- Hạn SLA mặc định là **4 giờ** kể từ lúc tạo phiếu.

### Bị cảnh báo SLA, hạn chế nhận việc hay đình chỉ là sao?

- Tính theo số phiếu đang trễ hạn bạn giữ (mặc định): **Cảnh báo** từ 1, **Hạn chế nhận việc** từ 3, **Đình chỉ** từ 5.
- Đình chỉ chỉ là đề xuất cho admin; hệ thống không tự khoá tài khoản. Hoàn tất hoặc gia hạn phiếu trễ thì mức tự giảm.

### Ô hỏng mà trong ô còn đồ của khách thì làm sao?

- Trong hồ sơ phiếu bấm **Kiểm tra ô & Khóa sự cố tại Kiosk**; app tự báo ô có đồ hay không. Chọn một phương án: **Điều chuyển sang ô trống mới**, **Khách hàng có mặt - Bàn giao trực tiếp** (nhập mã PIN 6 số hoặc QR của đơn), **Kiosk hết ô trống - Niêm phong đưa về Hub** (bắt buộc mã Seal), **Kiểm tra & Xử lý tại chỗ**, hoặc **Xác nhận lỗi phần cứng & Khóa ô bảo trì (FAULT)**.
- Chuyển đồ sang ô khác thì khách được cấp mã PIN mới và được báo.

### Mở ô khẩn cấp có bị ghi lại không?

- Có. Chạm ô › **Mở tủ khẩn cấp**, bắt buộc nhập lý do. Lệnh ghi vào nhật ký truy cập kèm lý do và người mở; ô có phiếu của bạn thì lưu thêm vào phiếu. Mở khẩn cấp không đổi trạng thái đơn của khách.

### Ô "Chờ KTV kiểm tra" và ô "Hỏng" khác nhau gì?

- **Chờ KTV kiểm tra**: khách vừa báo, chưa ai xác nhận; ô không nhận đơn mới nhưng chủ đồ vẫn mở được. Quá 24 giờ chưa ai kiểm tra thì ô tự hoạt động lại (phiếu vẫn mở).
- **Hỏng**: đã xác nhận lỗi; ô khoá, khách không mở bằng mã được tới khi KTV xử lý. Bấm **Xác nhận ô hỏng (khoá ô)** để chuyển sang Hỏng.

## Tủ và thiết bị

### Bấm "Bảo trì tủ" khác gì "Báo sự cố cả tủ"?

- **Bảo trì tủ**: tạo phiếu bảo trì 1 lần (kiểm tra theo checklist) ở tab **Định kỳ**; kiểm tra đạt thì tủ tự hoạt động lại.
- **Báo sự cố cả tủ**: tạo phiếu sự cố `RPT-…` có SLA; bật **Chặn cả tủ (ngưng nhận đơn)** thì tủ ngưng tới khi phiếu hoàn tất.

### Vì sao tôi không chặn cả tủ được?

- Tủ đang do KTV khác phụ trách thì bạn chỉ báo lỗi từng ô. Chỉ KTV phụ trách tủ hoặc admin ngưng được cả tủ.

### Tủ không hỏng mà sao không nhận đơn mới?

- Tủ chỉ nhận đơn khi đang hoạt động **và** có KTV phụ trách. Tủ đang lắp đặt, đang bảo trì, ngưng hoạt động hoặc chưa có KTV phụ trách thì ngưng nhận đơn mới. Đơn đang có hàng trong tủ vẫn lấy bình thường.

### Tôi muốn cho nắp trượt về gốc hoặc mở thử một ô thì làm ở đâu?

Cách hỏi khác: "điều khiển tủ trên app", "xem nhật ký tủ", "test ô".

- Khi bạn đang giữ một phiếu sự cố đang xử lý của tủ: mở hồ sơ phiếu › **Điều khiển & nhật ký tủ**. Có **Nắp về gốc**, **Dừng nắp**, **Mở thử ô** và hai tab **Nhật ký điều khiển**, **Nhật ký IoT**.
- Ô đang giữ hàng không mở thử được: "Ô đang giữ hàng của đơn nên không mở thử. Cần lấy hàng ra thì dùng Mở khẩn cấp."
- Mở / đóng nắp, cấu hình phần cứng: KTV phụ trách tủ và admin. Chạy nắp nhiều vòng, chỉnh thông số nắp: chỉ admin trên web.

### Khởi động lại bộ điều khiển tủ ở đâu, có sao không?

- Tab **Thiết bị IoT** › **Khởi động lại bộ điều khiển**: chỉ khởi động lại tiến trình điều khiển tủ, không khởi động lại cả máy; trong lúc đó tủ tạm không mở ô.
- Tab này chỉ hiện bộ điều khiển của các tủ bạn phụ trách.

### Có xem được lịch sử sửa chữa của tủ trên app không?

- Không. App KTV không có lịch sử sửa chữa theo tủ. Admin xem ở tab **Sửa chữa & Bảo trì** trong chi tiết tủ trên web.

### Bãi đáp drone trên nóc tủ hỏng thì báo thế nào?

- Tab **Kiểm tra tủ** › mục **Bãi đáp drone** › chọn **Hỏng** hoặc **Đang bảo trì**, ghi lý do; hệ thống mở một phiếu bãi đáp giao cho bạn. Sửa xong chuyển lại **Hoạt động tốt** để nghiệm thu phiếu.

## Kiểm tra định kỳ

### Sao tôi không bấm được nút Kiểm tra của lịch định kỳ?

Cách hỏi khác: "nút kiểm tra bị mờ", "không ghi được kết quả kiểm tra".

- Kỳ đó **chưa tới hạn**, hoặc lịch **Chưa bắt đầu** / **Đã kết thúc**.
- Lịch đang chờ phiếu sự cố `RPT-…` của lần kiểm tra trước: hoàn tất phiếu đó trước.
- Lịch đang chờ admin nghiệm thu biên bản.
- Lịch thuộc tủ KTV khác phụ trách, hoặc kỳ quá hạn đã được admin giao cho KTV khác làm thay.

### Vì sao lịch kiểm tra của tôi chuyển sang người khác?

Cách hỏi khác: "lịch bị mất", "lịch ghi Đã chuyển KTV".

- KTV của lịch luôn là **KTV phụ trách tủ**. Admin đổi KTV phụ trách tủ thì mọi lịch của tủ chuyển theo người mới; lịch đó hiện ở nút lọc **Đã chuyển KTV** trong app của bạn, chỉ xem.

### "Kiểm tra thay 1 lần" nghĩa là gì?

- Kỳ kiểm tra của tủ khác đã **quá hạn** mà KTV phụ trách chưa làm, admin giao riêng kỳ đó cho bạn. Bạn chỉ làm 1 lần; các kỳ sau vẫn do KTV phụ trách tủ làm.
- Xem ở phần **Kỳ được giao kiểm tra thay** (nút lọc **Kiểm tra thay**). Làm xong thẻ đổi thành **Đã kiểm tra thay**.
- Bạn chỉ thấy lượt kiểm tra gần nhất trước khi được giao và lượt của mình.

### Kỳ kiểm tra của tôi bị giao cho người khác làm thay thì sao?

- Kỳ đó đã quá hạn nên admin giao cho KTV khác; trong kỳ đó chỉ họ ghi kết quả được. Các kỳ sau bạn vẫn phụ trách. Bạn xem được lượt làm thay, có nhãn **KTV thay thế**.

### Kiểm tra có một mục không đạt thì sao?

- Cả lần kiểm tra tính là không đạt. Hệ thống tự mở phiếu sự cố gắn với lịch và giao cho người kiểm tra; lịch chờ phiếu đó hoàn tất rồi mới dời hạn.

### Mấy giờ app nhắc lịch kiểm tra?

- 07:00 mỗi sáng, cho lịch đã tới hạn hoặc còn trong 24 giờ (mặc định); mỗi kỳ nhắc một lần.

### Tôi xin dời lịch kiểm tra được không?

- App không có nút xin dời lịch. Cần dời thì liên hệ admin.

## Lắp đặt tủ mới

### Vì sao chưa gửi duyệt được hồ sơ lắp đặt?

- Nút gửi ghi số mục còn thiếu; xem phần **Còn thiếu để gửi duyệt**. Cần ít nhất **2 ảnh hiện trường chung**, đủ 8 bước.
- Các bước tự động chỉ đạt khi tủ thật sự báo về: bộ điều khiển online, cài sơ đồ ô xong, cấu hình phần cứng đã nhận, mọi ô mở thử thành công, nắp mở rồi đóng thành công.

### Hồ sơ lắp đặt bị huỷ thì xem lý do ở đâu?

- Thẻ hồ sơ và trang chi tiết ghi "Admin đã huỷ hồ sơ: <lý do>". Hồ sơ bị trả lại thì quay về đang lắp kèm lý do để bạn làm tiếp.

## Thu hồi kiện drone rơi

### Tôi là KTV tủ có phải đi tìm kiện drone rơi không?

- Có thể. Hệ thống giao cho KTV đang trong ca gần điểm rơi nhất (KTV tủ hoặc KTV drone đang rảnh). Mở tab **Thu hồi kiện** › **Nhận nhiệm vụ** › **Bắt đầu tìm kiếm** › **Ghi nhận kết quả tìm kiếm** (GPS, kết quả, ghi chú, ít nhất 1 ảnh).
- Khu vực nguy hiểm thì chọn **Khu vực không an toàn để tìm**, không mạo hiểm.

## Tài khoản

### Đổi vai trò giữa khách và kỹ thuật viên ở đâu?

- Trang hồ sơ KTV › **Đổi vai trò** (chỉ hiện khi tài khoản có nhiều vai trò). Lần đăng nhập sau app hỏi lại vào với vai trò nào.

## Trợ lý hỏi đáp

### Trợ lý xem được phiếu và lịch của tôi không?

Cách hỏi khác: "hỏi trợ lý phiếu đang giữ", "trợ lý tra lịch kiểm tra", "trợ lý có biết tủ tôi phụ trách không".

- Được, khi bạn đang dùng app với vai trò **Kỹ thuật viên tủ**. Lúc hỏi, trợ lý tra được: phiếu sự cố bạn đang giữ hoặc đang chuyển tới bạn và chi tiết từng phiếu, tủ bạn phụ trách, ô đang lỗi và ô bất thường, tình trạng ô của một tủ, lịch kiểm tra định kỳ của bạn (gồm kỳ được giao kiểm tra thay), ca trực, hiệu suất và mức chế tài, đợt lắp đặt, việc tìm kiện drone rơi, trạng thái kết nối bộ điều khiển tủ; lịch sử xử lý từng phiếu, lịch sử từng lịch kiểm tra, nhật ký điều khiển / mở ô và bảng điều khiển của tủ bạn đang giữ phiếu, chi tiết và nhật ký thiết bị, hồ sơ lắp đặt, đơn đang chiếm một ô, điểm đánh giá của bạn, KTV đang trong ca.
- Ví dụ: "Tôi đang giữ mấy phiếu, phiếu nào sắp trễ SLA?", "Hôm nay tôi có lịch kiểm tra nào?", "Tủ nào của tôi đang có ô lỗi?", "Phiếu này ai đã làm gì rồi?", "Ô 5 tủ này có đang giữ hàng không?".
- Trợ lý chỉ xem, không nhận phiếu, không hoàn tất kiểm tra hay mở ô thay bạn.
