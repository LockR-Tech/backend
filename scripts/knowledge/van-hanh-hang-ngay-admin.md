# Vận hành hằng ngày cho Quản trị viên

Tài liệu nội bộ cho **Quản trị viên (ADMIN)**: đăng nhập trang quản trị, việc cần xem mỗi ngày, xử lý đơn, tài khoản, phản hồi, thông báo, các tác vụ tự động và cách trả lời khách theo từng tình huống.

## Đăng nhập trang quản trị hai bước như thế nào

- Trang quản trị chỉ nhận tài khoản có vai trò **Quản trị viên**. Nhập **Email** và **Mật khẩu**, bấm **Tiếp tục**; hệ thống gửi mã xác thực tới email của tài khoản.
- Nhập mã (mặc định 6 chữ số, hiệu lực 5 phút) rồi **Xác nhận**. Nhập sai thì trang báo số lần còn lại; sai đủ 5 lần hoặc quá hạn phiên tạm (mặc định 10 phút) thì phải đăng nhập lại từ đầu để nhận mã mới. Các mức này chỉnh ở Cấu hình nghiệp vụ › **Xác thực**.
- Sai email / mật khẩu và tài khoản bị khoá cùng báo một câu "Email/số điện thoại hoặc mật khẩu không đúng".
- Không nhận được mã: kiểm tra thư rác, đúng hộp thư của tài khoản, đợi một phút rồi **Quay lại** đăng nhập lại.
- Không đọc mã xác thực cho bất kỳ ai; nhân viên Lock.R không bao giờ hỏi mã này.

## Tài khoản admin có dùng được app và kiosk không

- Tài khoản **chỉ có** vai trò Quản trị viên không đăng nhập được app hay kiosk: app báo tài khoản quản trị dùng trang web.
- Tài khoản admin **kiêm vai trò khác** (khách hàng, KTV tủ, KTV drone) đăng nhập app / kiosk được, nhưng phiên đó chỉ mang các vai trò còn lại, không có quyền quản trị.
- Muốn có quyền quản trị luôn phải đăng nhập trang web kèm mã xác thực hai bước.
- **Đăng xuất** ở menu tài khoản cuối menu trái. Nên đăng xuất khi dùng máy chung; phiên hết hạn thì trang tự đưa về màn đăng nhập.

## Mỗi ngày admin cần kiểm tra những gì

- **Chuông thông báo**: yêu cầu hoàn tiền, phiếu mới, sự cố drone, kết quả thu hồi kiện. Bấm tin để mở đúng trang.
- **Tổng quan**: đơn hôm nay, doanh thu, tỷ lệ lấp đầy, **Đơn chờ xử lý**.
- **Hoàn tiền**: tab **Yêu cầu chờ xử lý** còn phiếu nào.
- **Bảo trì & sự cố tủ** và **Bảo trì & sự cố Drone**: phiếu **Mới mở** chưa ai nhận, phiếu **Quá hạn SLA**, lịch kiểm tra trong card **Đến hạn hôm nay / Quá hạn** (kỳ quá hạn có thể **Đổi KTV** làm thay 1 lần), dải nhắc kế hoạch mới tạo chưa kiểm tra, bộ điều khiển **Mất kết nối**. Thẻ số ở đầu các trang quản trị bấm được để mở đúng danh sách.
- **Kiosk**: lọc KTV phụ trách **Chưa phân công** — tủ chưa có KTV **không nhận đơn mới**.
- **Đồ lưu kho**: kiện chờ khách tới nhận, kiện còn nợ phí.
- **Hành trình drone** và **Thời tiết & bay**: đơn bị chặn, trạm đang dừng; **Sự cố rơi kiện**: sự cố chờ xác minh hoặc chờ gửi phương án.
- **Phản hồi**: báo cáo và đánh giá **Chưa xử lý**.
- Cuối ngày: **Thanh toán** › đối chiếu số thành công với sao kê ngân hàng.

## Tìm đơn và lọc đơn cần can thiệp

- **Đơn hàng** (`/admin/orders`): tìm theo mã đơn, số điện thoại hoặc tên người nhận. Gõ đủ số điện thoại cũng ra đơn của tài khoản có số đó.
- Lọc nhiều giá trị cùng lúc ở **Trạng thái**, **Loại đơn**, **Thanh toán**; khoảng ngày tính theo giờ tạo đơn, giờ Việt Nam.
- Đơn còn thiếu tiền: lọc Thanh toán `UNPAID`, cột tổng tiền ghi **Còn thiếu …**.
- Đơn sắp vào kho: lọc Trạng thái `STORING`, sắp theo cũ tạo trước, mở từng đơn xem hạn lấy.
- Băng cảnh báo ở chi tiết đơn cho biết: chờ thanh toán gia hạn, ô đang gặp sự cố (phí quá giờ tạm dừng), sự cố rơi kiện, đơn đang bị tính phí quá hạn.
- Bấm mã đơn ở trang Thanh toán, Hoàn tiền, Doanh thu, hồ sơ người dùng cũng mở tới chi tiết đơn.

## Khi nào được đổi tay trạng thái đơn và hậu quả

Chi tiết đơn › **Cập nhật trạng thái** chỉ hiện các bước hợp lệ, mỗi lần đổi được ghi vào lịch sử kèm tên người bấm:

- **Khởi tạo / Chờ điều phối → Đã huỷ**: huỷ mã mở ô, nhả ô, trả lại mã giảm giá và điểm. Đơn drone chỉ huỷ được khi KTV chưa lấy kiện. **Không tự hoàn tiền.**
- **Đang giữ hàng → Hoàn thành**: chốt đơn đã trao hàng, nhả ô, huỷ mã. Chỉ dùng khi chắc chắn đồ đã lấy ra khỏi ô.
- **Đang giữ hàng → Quá hạn**: chuyển sang lưu kho — chốt phí quá hạn, huỷ mã (khách không lấy tại tủ được nữa), giữ ô và giao phiếu **mang đồ quá hạn về kho** kèm mã OTP mở ô cho KTV phụ trách tủ (hạn mặc định 12 giờ, trễ hạn tính chế tài). KTV "Đã lấy hàng" (ô mới được nhả) rồi "Đã cho vào kho", admin **Xác nhận đã lưu kho**, rồi mới trao trả.
- Đơn đã **hoàn thành, đã huỷ** không mở lại được. Đơn **đang lưu kho** chỉ đóng qua **Đồ lưu kho** › **Trao trả**.

Đừng đổi tay để "chữa" lỗi mở ô: hãy xử lý phiếu sự cố của ô trước.

## Khách chưa thanh toán, đơn tự huỷ khi nào

- Đơn gửi hàng / thuê ô **chưa thanh toán** tự huỷ sau số phút ở quy tắc «Tự huỷ đơn chưa thanh toán sau» (mặc định 15 phút). Đơn drone chưa thanh toán có quy tắc riêng (mặc định 30 phút).
- Đơn **đã thanh toán** mà chưa bỏ đồ tự huỷ sau số giờ ở quy tắc «Tự huỷ đơn chưa bỏ hàng sau» (mặc định 24 giờ) và hệ thống tự tạo phiếu hoàn tiền.
- Khách nói "đơn biến mất": mở đơn, **Lịch sử trạng thái** ghi rõ "Tự hủy: …". Khách đặt đơn mới là được; nếu đã chuyển tiền sau lúc huỷ thì phiếu hoàn đã được tạo tự động.
- Các mốc trên chỉnh ở Cấu hình nghiệp vụ › **Đơn hàng & giá** › «Thời hạn & tự động hoá».

## Khoá, mở hoặc xoá tài khoản

- **Khoá**: trang **Tài khoản** (`/admin/users`), gạt công tắc sang **Vô hiệu**. Người đó không đăng nhập được app, kiosk, web; các phiên đang giữ bị thu hồi; dữ liệu và đơn vẫn còn. Gạt lại để mở.
- **Xoá**: menu "…" › **Xóa**, bắt buộc lý do. Tài khoản không đăng nhập lại được. Xoá nhiều: tích các dòng › **Xoá đã chọn**. Không tự xoá được tài khoản đang đăng nhập.
- Chỉ muốn chặn đăng nhập thì **khoá**, đừng xoá.
- Trước khi xoá hoặc khoá nên kiểm tra người đó còn đơn đang giữ hàng, phiếu hoàn đang chờ, hoặc (với KTV) còn tủ phụ trách và phiếu đang xử lý không.
- Ai khoá / mở / xoá, lúc nào, lý do gì đều xem ở **Nhật ký thao tác**.

## Tạo tài khoản cho nhân sự và vai trò

- **Tài khoản** › **Thêm người dùng**: **Tên**, **Email**, **Mật khẩu** (từ 6 ký tự), **Số điện thoại** bắt buộc; email và số điện thoại không được trùng tài khoản khác.
- **Vai trò** chọn được nhiều: Khách hàng, Quản trị viên, Kỹ thuật viên tủ, Kỹ thuật viên drone. Người vừa là KTV vừa là khách thì chọn cả hai để đổi vai trò trong app.
- Tắt **Kích hoạt tài khoản** để tạo trước, mở sau.
- Chọn đúng vai trò ngay lúc tạo: trang hồ sơ người dùng chỉ hiển thị vai trò, chưa có nút đổi vai trò trên web.
- KTV mới còn cần: được gán tủ phụ trách (chi tiết tủ › **Phụ trách & vị trí**) hoặc drone, và tự bấm **vào ca** trên app thì mới nhận được việc.

## Xem hồ sơ và lịch sử của một khách

- Bấm một dòng ở trang **Tài khoản** để mở hồ sơ: thông tin, cách đăng nhập, đã đồng ý điều khoản chưa, số đơn và chi tiêu 12 tháng, điểm hiện có.
- Các tab: **Đơn đã đặt**, **Đơn nhận**, **Thanh toán**, **Hoàn tiền**, **Điểm thưởng**, **Đánh giá**, **Báo cáo sự cố**, **Thông báo**, **Trợ lý AI**, **Nhật ký thao tác**.
- Sửa họ tên, email, số điện thoại rồi **Lưu thay đổi**; email hoặc số trùng tài khoản khác thì bị từ chối và báo rõ trường nào trùng.
- Cần cộng / trừ điểm: tab **Điểm thưởng** › **Điều chỉnh điểm**.
- Chỉ xem dữ liệu khách khi có lý do công việc; không gửi ảnh chụp hồ sơ khách ra ngoài.

## Xử lý phản hồi và đánh giá của khách

- **Phản hồi** (`/admin/feedback`) có ba tab: **Báo cáo sự cố** (khách báo lỗi tủ), **Đánh giá dịch vụ** (số sao sau đơn), **Chỉ số & Thống kê**.
- Báo cáo sự cố: bấm **Giải quyết** để ghi cách xử lý và ảnh nghiệm thu. Đây là cùng phiếu `RPT-…` ở trang Bảo trì: đóng phiếu sẽ trả ô / tủ về hoạt động, nên chỉ giải quyết khi đã sửa xong hoặc là phiếu nhầm.
- Đánh giá: mở chi tiết, viết câu trả lời, **Gửi phản hồi** — khách nhận thông báo trên app. Xử lý xong bấm **Đánh dấu đã xử lý**.
- Ưu tiên 1–2 sao: mở đơn liên quan, xem nhật ký mở ô và phiếu sự cố trước khi trả lời.
- Điểm hài lòng và NPS ở tab thống kê tính trên thang 5 sao; khiếu nại phổ biến tính 90 ngày qua.

## Gửi thông báo cho một người hoặc gửi hàng loạt

- **Thông báo** › **Tạo thông báo**: gửi một người theo **ID Người nhận** (trang hiện tên để kiểm tra), có thể gắn **ID Đơn hàng liên quan**.
- **Gửi hàng loạt**: chọn **Tất cả người dùng** hoặc **Cụ thể** (nhập các ID cách nhau bởi dấu phẩy). Gửi ngay, không hẹn giờ; báo số người đã nhận.
- "Tất cả người dùng" nghĩa là mọi người đã từng đăng nhập app và có thiết bị nhận thông báo đẩy; người chưa từng mở app không nằm trong số này. Danh sách **Cụ thể** thì ai cũng có tin trong hộp thư kể cả khi không có thông báo đẩy.
- Loại **Hệ thống**: bấm vào mở chi tiết thông báo. Loại **Khuyến mãi**: bấm vào mở trang ưu đãi.
- Không thu hồi được tin đã đẩy tới điện thoại; xoá chỉ gỡ khỏi hộp thư. Đọc lại chính tả trước khi gửi.

## Các tác vụ tự động làm gì và khi nào nên chạy tay

Trang **Lập lịch** (`/admin/scheduler`), lịch theo giờ máy chủ UTC (cộng 7 giờ là giờ Việt Nam):

- **Tự huỷ đơn chưa xác nhận** — mỗi 2 phút: huỷ đơn quá hạn thanh toán / bỏ đồ, nhả ô, tạo phiếu hoàn nếu đã trả tiền.
- **Nhắc lấy đồ quá hạn** — mỗi 10 phút, mỗi đơn cách nhau theo quy tắc «Khoảng cách nhắc quá hạn» (mặc định 60 phút).
- **Chuyển kho đơn quá hạn lâu** — mỗi giờ, phút 05.
- **Đối soát trạng thái ô** — mỗi giờ, phút 35: nhả ô không còn đơn nào giữ, giữ lại ô của đơn đang hoạt động.
- **Nhả ô của đơn đã hoàn tất** — hằng ngày 10:15 giờ Việt Nam.

**Chạy ngay** khi: khách phàn nàn ô vẫn "đang dùng" dù đơn xong (đối soát ô), vừa rút ngắn thời hạn và muốn áp dụng ngay (tự huỷ, chuyển kho). Kết quả giống chạy tự động, không hoàn tác; các tác vụ huỷ đơn, chuyển kho, đối soát ô hỏi xác nhận. Lịch sử chỉ giữ 10 lần chạy tay trong phiên trình duyệt.

## Xem ai đã làm gì trong hệ thống

- **Nhật ký thao tác** (`/admin/audit-logs`): mọi thao tác như bật bảo trì, gán KTV, báo hỏng ô, mở ô khẩn cấp, đổi trạng thái drone, nhận / trả / hoàn tất phiếu, vào ca / hết ca, khoá hoặc xoá tài khoản.
- Lọc theo nhóm hành động, đối tượng, "Chỉ người bấm" hay "Chỉ hệ thống tự làm", khoảng ngày; tìm theo tên người, mã tủ, drone, lý do.
- Nhật ký riêng của một tủ, drone, người dùng nằm ngay trong trang chi tiết (tab **Nhật ký thao tác** / **Thao tác**).
- Thay đổi giá và quy tắc xem ở Cấu hình nghiệp vụ › **Lịch sử thay đổi**.
- Nhật ký chỉ đọc, không sửa hay xoá được từ web.

## Khách báo đã chuyển tiền mà đơn chưa thanh toán thì làm gì

1. Mở đơn › **Các lần thanh toán**: có lần nào thành công chưa, ghi "Chuyển thiếu" không.
2. Nếu đang **Chờ thanh toán**: hỏi khách ảnh biên lai (giờ, số tiền, nội dung, mã giao dịch) và so sao kê.
3. Tiền đúng số, nội dung đúng nhưng chưa ghi nhận: đợi vài phút rồi **Tải lại**. Vẫn chưa thì ở **Thanh toán** mở giao dịch và đổi tay sang thành công (chỉ khi đã thấy tiền trong sao kê).
4. Chuyển thiếu: báo khách mở lại màn thanh toán trong app để trả nốt phần thiếu.
5. Chuyển hai lần / thừa: hoàn phần dư.
6. Đơn đã tự huỷ rồi tiền mới về: hệ thống đã tạo phiếu hoàn, duyệt ở **Hoàn tiền**; khách cần dùng dịch vụ thì đặt đơn mới.

Không bao giờ bảo khách chuyển lại lần nữa khi chưa đối chiếu sao kê.

## Khách không mở được ô thì kiểm tra theo thứ tự nào

1. Mở đơn: còn **Còn phải thu** không (đơn chưa trả, gia hạn chờ trả, phí quá giờ) — nợ thì mã bị chặn cho tới khi trả.
2. Khối **Mã lấy hàng** cho biết ai đang giữ mã và mã còn dùng được không. Đơn gửi đã bỏ hàng thì chỉ người nhận mở được, người gửi chỉ xem / gia hạn / gửi lại email.
3. Nhập sai liên tiếp nhiều lần (mặc định 5 lần) thì kiosk / ô đó tạm khoá chống dò mã 15 phút (mặc định, mỗi lần sai thêm tính lại từ đầu). Trong lúc khoá mã vẫn được kiểm nhưng chậm lại: nhập sai thì 20 giây sau mới nhập lại được, **mã đúng vẫn mở**. Khách có mã đúng chỉ cần đợi ít giây rồi nhập lại.
4. Chi tiết tủ › tab **Nhật ký**: tủ mất kết nối hay lệnh mở bị từ chối, lý do gì.
5. Tủ mất kết nối hoặc ô kẹt: tạo / kiểm tra phiếu sự cố, giao KTV phụ trách. Có nhân viên tại chỗ mới mở khẩn cấp, thao tác này được ghi nhật ký: ô hỏng / chờ kiểm tra / tạm ngưng / vệ sinh mở ở menu ô trong **Sơ đồ ô tủ**; ô đang chứa hàng mở ở **Địa điểm** › thẻ Kiosk › **Xem ngăn** › **Mở ngăn khẩn cấp**.
6. Không đọc mã mở ô cho người gọi điện; hướng dẫn họ xem mã trong app hoặc bấm gửi lại email cho người nhận.

## Khách khiếu nại mất đồ, hỏng đồ hoặc bị tính phí quá giờ

- **Mất / thiếu đồ**: xem **Lịch sử trạng thái** đơn và **Nhật ký mở tủ & IoT** của ô (ai mở, lúc nào, bằng cách nào), phiếu sự cố và biên bản trao trả nếu đồ đã vào kho. Ghi nhận bằng báo cáo sự cố, đừng hứa bồi thường trước khi xác minh.
- **Phí quá giờ sai**: kiểm tra đơn có khoảng bị báo sự cố ô không (phí phải dừng trong khoảng đó), khách trả phí xong có khoảng ân hạn (mặc định 15 phút) để ra lấy đồ. Tính sai thì hoàn phần chênh lệch qua **Hoàn tiền** (lý do "Phí quá hạn tính sai").
- **Phí quá hạn đơn gửi hàng** có trần theo % và theo số tiền; đơn thuê ô thì không áp trần này.
- **Ô báo hỏng mà phí vẫn chạy**: xác nhận phiếu sự cố gắn đúng ô và đơn; báo ô hỏng phải từ đơn hoặc từ KTV thì phí mới dừng.
- Trả lời khách kèm mốc thời gian cụ thể, và ghi lại ở **Phản hồi**.
