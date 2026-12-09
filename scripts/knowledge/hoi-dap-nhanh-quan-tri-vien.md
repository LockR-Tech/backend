# Hỏi đáp nhanh cho quản trị viên

Các câu quản trị viên hay hỏi khi dùng trang quản trị web, trả lời ngắn. Chi tiết xem các tài liệu dành cho Quản trị viên (vận hành hằng ngày, quản lý tủ, drone, hoàn tiền, cấu hình).

## Đăng nhập và tài khoản

### Đăng nhập trang quản trị không nhận được mã xác thực?

- Mã gửi tới email của tài khoản quản trị, mặc định 6 số, hiệu lực 5 phút. Kiểm tra thư rác, đúng hộp thư, đợi một phút rồi **Quay lại** đăng nhập lại để nhận mã mới.
- Sai đủ 5 lần hoặc quá hạn phiên tạm (mặc định 10 phút) thì đăng nhập lại từ đầu.

### Tài khoản admin có dùng app hay kiosk được không?

- Tài khoản chỉ có vai trò Quản trị viên thì không. Tài khoản kiêm vai trò khác đăng nhập app được nhưng phiên đó không có quyền quản trị.

### Tạo tài khoản cho kỹ thuật viên mới thế nào?

- **Tài khoản** › **Thêm người dùng**: tên, email, mật khẩu (từ 6 ký tự), số điện thoại; chọn vai trò **Kỹ thuật viên tủ** hoặc **Kỹ thuật viên drone** (chọn được nhiều vai trò). Chọn đúng ngay lúc tạo vì web chưa có nút đổi vai trò.
- Sau đó gán tủ hoặc drone phụ trách; KTV phải **Vào ca** trên app mới nhận việc.

### Khoá hay xoá tài khoản khác nhau gì?

- **Khoá**: gạt công tắc sang **Vô hiệu** ở trang **Tài khoản**; không đăng nhập được, dữ liệu và đơn vẫn còn, mở lại được.
- **Xoá**: menu "…" › **Xóa**, bắt buộc lý do; không đăng nhập lại được. Chỉ muốn chặn đăng nhập thì khoá.

## Kỹ thuật viên và lịch kiểm tra

### Đổi KTV phụ trách tủ thì phiếu và lịch kiểm tra đi đâu?

- Chi tiết tủ › **Phụ trách & vị trí** › chọn KTV › **Lưu**.
- Phiếu chờ chưa ai nhận chuyển sang KTV mới (nếu đang trong ca). Phiếu đã có người nhận giữ nguyên.
- **Mọi lịch kiểm tra định kỳ của tủ chuyển theo KTV mới.** Với drone cũng vậy: đổi KTV phụ trách drone thì lịch của drone chuyển theo.

### Sao tôi không đổi được KTV của một lịch kiểm tra?

Cách hỏi khác: "sửa lịch không chọn được KTV", "đổi người làm lịch định kỳ".

- KTV của lịch luôn là KTV phụ trách thiết bị; sửa lịch không đổi được KTV khi thiết bị đã có KTV. Muốn đổi hẳn người làm thì đổi **KTV phụ trách** của tủ / drone.
- Chỉ kỳ **quá hạn** mới giao được cho người khác làm thay 1 lần (câu dưới).

### KTV không đi kiểm tra định kỳ, quá hạn rồi thì giao người khác thế nào?

- Trang lịch bảo trì › card **Đến hạn hôm nay / Quá hạn** › lịch quá hạn có nút **Đổi KTV** kèm cảnh báo › chọn KTV thực hiện kỳ quá hạn, lý do tuỳ chọn.
- Người mới chỉ làm **kỳ đó**; các kỳ sau vẫn của KTV phụ trách thiết bị. Lịch chỉ mới đến hạn hôm nay thì chưa đổi được.
- Chọn lại KTV thiết bị để huỷ giao thay; dời hạn hoặc xoá lịch cũng huỷ giao thay.

### Dải "Có N kế hoạch bảo trì mới tạo trong 24 giờ qua chưa có lượt kiểm tra" là gì?

- Đếm các lịch mới tạo trong 24 giờ mà KTV chưa kiểm tra lần nào; dùng để nhắc KTV làm lượt đầu.

### Nghiệm thu biên bản kiểm tra của KTV ở đâu?

- Trên lịch KTV vừa làm xong bấm **Ghi nhận kiểm tra**: chấm lại từng mục, ghi chú, ảnh của admin. Chấm Không đạt mà KTV chưa mở phiếu thì hệ thống mở phiếu sự cố cho KTV phụ trách.

### KTV giữ nhiều phiếu trễ thì hệ thống có tự đình chỉ không?

- Không. Mức chế tài tự xếp theo số phiếu trễ (mặc định cảnh báo từ 1, hạn chế từ 3, đề xuất đình chỉ từ 5). Tài khoản chỉ bị khoá khi admin bấm **Đình chỉ KTV** ở **Đội ngũ KTV**.

## Bảo trì và sự cố

### Trang bảo trì tủ và drone ở đâu?

- Menu **Bảo trì & sự cố tủ** (`/admin/kiosk-maintenance`) và **Bảo trì & sự cố Drone** (`/admin/drone-maintenance`); mỗi trang có phiếu sự cố, đội ngũ KTV và lịch bảo trì của loại thiết bị đó.
- Thẻ số ở đầu trang bấm được để mở đúng danh sách (phiếu mới mở, quá hạn SLA, đến hạn hôm nay…).

### Thẻ phiếu ghi "Chưa có ảnh" là sao?

- Thẻ phiếu chia ảnh theo 4 nhóm: ảnh hiện trường (người báo), ảnh xác nhận của KTV, ảnh trong quá trình sửa, ảnh nghiệm thu. Nhóm nào chưa có ảnh thì hiện ô viền nét đứt "Chưa có ảnh".

### Giao phiếu sự cố cho một KTV thế nào?

- Trong trang bảo trì, **Phân công KTV / Đổi KTV**: chỉ KTV đúng chuyên môn, không bị đình chỉ. Admin giao được cả khi KTV ngoài ca; KTV được báo ngay.

### Phiếu "Cửa ô quên đóng" là gì, admin cần làm gì?

- Cửa ô mở liên tục quá mốc **Báo cửa ô quên đóng sau** (Cấu hình nghiệp vụ › **Thiết bị IoT**, mặc định 120 giây) thì hệ thống tự tạo phiếu **"Cửa ô #… quên đóng"**, giao cho KTV phụ trách tủ (tủ chưa có người phụ trách thì phiếu chờ KTV tủ nhận) và gửi admin thông báo **"Cửa ô chưa đóng"**.
- Phiếu nằm ở **Bảo trì & sự cố tủ** như mọi phiếu khác: xem tiến độ, đổi KTV, gia hạn SLA. Ô trống chờ kiểm tra tới khi KTV hoàn tất phiếu; ảnh nghiệm thu không bắt buộc với loại phiếu này. Admin hoàn tất phiếu từ web được cả khi cảm biến còn báo cửa mở.

### KTV hết lượt gia hạn SLA thì admin gia hạn được không?

- Được, admin gia hạn không giới hạn số lần và không tính vào lượt tự gia hạn của KTV.

### Đưa tủ vào bảo trì rồi có tự mở lại không?

- Giữ ô **Tạo phiếu bảo trì Kiosk (Kế hoạch bảo trì)** thì KTV kiểm tra đạt là tủ tự mở lại. Chọn **Chỉ chuyển bảo trì** thì không có phiếu và admin phải bấm **Kích hoạt**.

### Vì sao tủ đang hoạt động mà không nhận đơn mới?

- Tủ chưa có KTV phụ trách thì không nhận đơn mới. Lọc trang **Kiosk** theo KTV **Chưa phân công** để tìm và gán người.

### KTV có điều khiển nắp và mở thử ô từ app được không?

- KTV phụ trách tủ hoặc KTV đang giữ phiếu sự cố đang xử lý của tủ dùng được **Nắp về gốc**, **Dừng nắp**, **Mở thử ô** và xem nhật ký điều khiển, nhật ký IoT. Ô đang giữ hàng không mở thử được.
- Chạy nắp nhiều vòng và chỉnh thông số nắp chỉ admin làm ở **Điều khiển tủ** trên web.

## Drone và bay

### KTV drone tự dừng bay một trạm, tôi cần làm gì?

- Mọi admin nhận thông báo; bấm vào mở **Thời tiết & bay** (`/admin/flight-control`). Thẻ trạm ghi **Người dừng:** tên KTV và lý do.
- Kiểm tra tình hình với KTV; khi an toàn thì **Mở lại trạm**. Chỉ admin mở lại được.

### Dừng bay toàn hệ thống khác dừng một trạm thế nào?

- **Tạm dừng bay toàn hệ thống**: mọi trạm ngừng nhận đơn drone, không phóng được. **Tạm dừng trạm**: chỉ trạm đó, có thể đặt giờ tự mở lại. Dừng trạm không ảnh hưởng gửi hàng và thuê ô ở tủ.

### Xem thông điệp giữa drone và tủ ở đâu?

- Menu **Nhật ký giao tiếp IoT**, bốn tab: **Giao hàng theo đơn**, **Thử nắp trượt**, **Thử servo**, **Khác**. Lọc theo mã đơn, drone, sự kiện, trạng thái xử lý.

### Drone rơi kiện thì admin làm gì đầu tiên?

- Mở **Sự cố rơi kiện**, giao người tìm kiện (KTV tủ hoặc KTV drone gần nhất đang trong ca), chờ kết quả tìm kiếm rồi xác minh, sau đó chọn phương án cho khách. Chi tiết xem tài liệu quản lý drone cho Quản trị viên.

## Đơn, thanh toán, hoàn tiền

### Khách nói đã chuyển tiền mà đơn vẫn chưa thanh toán?

- Tìm đơn ở **Đơn hàng**, xem trang **Thanh toán** có giao dịch không, đối chiếu sao kê ngân hàng (số tiền và nội dung chuyển khoản). Chi tiết thứ tự kiểm tra xem tài liệu vận hành hằng ngày.

### Duyệt hoàn tiền cho khách thế nào?

- **Hoàn tiền** › **Yêu cầu chờ xử lý** › **Duyệt & CK**: (1) kiểm tra số tài khoản, (2) quét VietQR chuyển tiền thật, nội dung `HOANTIEN` + mã đơn, (3) tải ảnh biên lai, (4) **Xác nhận đã chuyển tiền**.
- Hệ thống không tự chuyển tiền. Phiếu ghi **Chưa có STK** thì chờ khách lưu tài khoản nhận hoàn tiền.

### Admin huỷ đơn thì khách có được hoàn tiền tự động không?

- Không. Đổi tay đơn sang **Đã huỷ** chỉ huỷ mã, nhả ô, trả mã giảm giá và điểm; không tự tạo hoàn tiền.

### Khách tới quầy nhận đồ lưu kho thì làm gì?

- Đồ phải **đã lưu kho**: KTV lấy hàng ra khỏi ô bằng mã OTP, mang về kho và bấm "Đã cho vào kho"; admin bấm **Xác nhận đã lưu kho** (ảnh tuỳ chọn). Sau đó **Đồ lưu kho** › **Trao trả**: xác minh 4 số cuối điện thoại (hoặc thông tin người khác), thu số tiền còn thiếu, chụp ảnh người nhận cầm kiện, **Đã trao trả**.
- Phiếu mang đồ về kho quá hạn (mặc định 12 giờ) bị tính trễ hạn cho KTV. KTV **xin chuyển giao** thì dòng đơn ở **Đồ lưu kho** hiện yêu cầu; bấm **Chuyển giao** chọn KTV khác (cấp hạn và mã OTP mới).

## Cấu hình và trợ lý

### Đổi giá thì đơn đã tạo có bị đổi giá không?

- Không. Giá và phí áp cho đơn tạo sau khi lưu. Có hiệu lực ngay, chậm nhất khoảng 30 giây.

### Trước khi bán thật phải tắt những gì?

- Cấu hình nghiệp vụ › thẻ **Giả lập & demo** › **Tắt toàn bộ (vận hành chính thức)**. Đúng khi thẻ ghi **Đã tắt hết — vận hành chính thức**. Không bao giờ để nút giả lập thanh toán bật khi có khách thật.

### Trợ lý trả lời "chưa đề cập" dù tài liệu có nội dung thì làm gì?

Cách hỏi khác: "AI không trả lời được", "trợ lý từ chối câu hỏi".

- Xem hội thoại ở **Kho tri thức** (hoặc tab **Trợ lý AI** trong hồ sơ người dùng): câu bị từ chối có điểm khớp cao nhất thấp hơn **Ngưỡng liên quan tối thiểu**.
- Cách sửa: thêm mục trong tài liệu với tiêu đề viết đúng cách người dùng hỏi; kiểm tra tài liệu đã chọn đúng vai trò được đọc; hoặc chỉnh **Ngưỡng liên quan tối thiểu** / **Số đoạn gửi kèm** ở Cấu hình nghiệp vụ › **Trợ lý hỏi đáp** theo kết quả chạy đánh giá.
- Cập nhật tài liệu: tải bản mới cùng tiêu đề, đợi **Sẵn sàng**, rồi xoá bản cũ để trợ lý không trả lời lẫn lộn.

## Hỏi trợ lý trên web

### Hỏi trợ lý trên trang quản trị ở đâu, tra được dữ liệu gì?

Cách hỏi khác: "admin hỏi trợ lý", "trợ lý tra số liệu hệ thống", "chatbot trên web quản trị".

- **Kho tri thức** › tab **Hỏi trợ lý**. Câu hỏi gửi với vai trò Quản trị viên: trợ lý đọc mọi tài liệu và tra được dữ liệu toàn hệ thống lúc hỏi: tổng quan, đơn (tìm theo mã, trạng thái, ngày), chi tiết đơn, doanh thu, người dùng, tủ và thống kê ô, phiếu sự cố, lịch bảo trì, KTV trong ca, drone, đơn drone, sự cố rơi kiện, trạng thái bay các trạm, thanh toán, hoàn tiền, đánh giá của khách, nhật ký thao tác, thiết bị IoT, điểm thưởng, địa điểm; báo cáo doanh thu theo ngày / tủ / dịch vụ / địa điểm / khách / phương thức, thống kê đơn, giờ cao điểm, tăng trưởng người dùng, chi tiết tủ / drone / thanh toán / đánh giá / khuyến mãi, lịch sử xử lý phiếu, hồ sơ lắp đặt, hiệu suất từng KTV, nhật ký drone ↔ tủ, lịch sử chặn bay và tạm dừng trạm, giao dịch điểm, thông báo đã gửi, tác vụ tự động.
- Ví dụ: "Hôm nay có bao nhiêu đơn?", "Có phiếu nào quá hạn SLA không?", "Trạm nào đang dừng bay, ai dừng?", "Có bao nhiêu yêu cầu hoàn tiền đang chờ?", "Doanh thu tuần này theo từng tủ?", "Tuần qua hệ thống chặn bay mấy lần, vì sao?".
- Trợ lý chỉ đọc, không đổi gì. Không bao giờ gửi mã PIN/QR, mã lấy hàng, OTP, mật khẩu, số tài khoản; số điện thoại và email bị che. Câu hỏi được lưu ở tab **Hội thoại**.

### Bật tắt việc trợ lý tra dữ liệu hệ thống ở đâu?

- **Cấu hình nghiệp vụ** › **Trợ lý hỏi đáp**: **Trả lời từ dữ liệu hệ thống theo vai trò** (tắt thì trợ lý chỉ dựa vào tài liệu và dữ liệu đơn của khách) và **Số lượt tra dữ liệu tối đa mỗi câu hỏi** (mặc định 3).
- Mỗi vai trò chỉ tra được đúng phạm vi họ tự xem trong app: khách chỉ thấy dữ liệu của chính họ, KTV thấy phiếu, lịch, tủ, drone theo vai trò của mình.
