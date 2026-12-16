# Hướng dẫn dùng màn hình kiosk tại tủ

Kiosk là màn hình cảm ứng gắn trên tủ Lock.R. Tại kiosk bạn mở được ô bằng mã, thuê ô cất đồ, gửi hàng cho người khác và báo sự cố mà không cần điện thoại hay ứng dụng.

## Màn hình kiosk làm được những gì?

Ở màn hình chờ có ba việc:

- **Mở Tủ / Nhận Đồ**: nhập mã PIN hoặc mã QR để lấy hàng, bỏ hàng (đơn gửi đã tạo trên ứng dụng) hoặc mở lại ô đang thuê. Không cần đăng nhập.
- **Gửi Đồ / Thuê Tủ**: thuê một ô trống để cất đồ, hoặc gửi hàng cho người khác, ngay tại tủ. Cần đăng nhập bằng mã OTP.
- **Báo sự cố**: báo ô hoặc cả tủ bị lỗi. Cần đăng nhập để kỹ thuật viên liên hệ lại.

Màn hình cũng hiện tên, địa chỉ tủ, số ô **Trống** và nút **VI** / **EN** để đổi ngôn ngữ.

## Không cài ứng dụng có dùng được tủ Lock.R không?

Được, tại kiosk bạn có thể:

- Nhận hàng bằng mã lấy hàng (từ email hoặc người gửi nhắn).
- Thuê ô cất đồ: đăng nhập bằng mã OTP qua số điện thoại hoặc email, chưa có tài khoản thì được tạo nhanh, thanh toán chuyển khoản VietQR.
- Gửi hàng cho người khác: cũng đăng nhập như thuê ô, nhập số điện thoại và email người nhận, trả tiền rồi bỏ hàng vào ô.
- Mở lại ô đang thuê, kết thúc thuê, báo sự cố.

Những việc cần ứng dụng: giao bằng drone, **gia hạn thuê**, trả phí quá giờ, theo dõi đơn, yêu cầu hoàn tiền. Đăng nhập ứng dụng bằng đúng số điện thoại hoặc email đã dùng ở kiosk để thấy đơn.

## Gửi hàng cho người khác ngay tại kiosk được không?

Được. Tạo đơn gửi ngay tại tủ, không cần ứng dụng:

1. Chạm **Gửi Đồ / Thuê Tủ** và đăng nhập bằng mã OTP (số điện thoại hoặc email).
2. Trên sơ đồ tủ, chạm một ô **Trống** loại **ô tiêu chuẩn** hoặc **ô vali (XL)** rồi bấm **Tiếp tục đặt tủ**. Chỉ ô drone là không tạo được đơn gửi.
3. Ở đầu màn thông tin đơn, chọn **Gửi hàng cho người khác** (mặc định là **Thuê ô cất đồ**).
4. Nhập **Số điện thoại người nhận** (10 số, bắt đầu bằng 0) và **Email người nhận** — cả hai bắt buộc; **Tên người nhận** tuỳ chọn. Người nhận chưa có tài khoản Lock.R vẫn nhận được mã qua email.
5. Chọn **Thời gian giữ hàng**: phí gửi đã gồm một số giờ giữ hàng tính từ lúc bỏ hàng, mốc dài hơn tính thêm theo giá thuê của loại ô đã chọn (ô vali theo giá ô vali); giá hiện trên từng mốc. Nhập **Mã giảm giá** nếu có rồi bấm **Tạo đơn gửi hàng**.
6. Quét mã VietQR, giữ nguyên số tiền và nội dung. Tiền về, kiosk tự mở ô.
7. Đặt hàng vào ô, đóng cửa rồi bấm **Đã bỏ hàng xong**. Lock.R gửi mã lấy hàng cho người nhận qua email ngay lúc này.

Kiosk **không hiện mã nào** cho người gửi: ô tự mở sau khi trả tiền nên không cần mã bỏ hàng. Người gửi **không xem được mã lấy hàng** — màn hoàn tất chỉ hiện mã đơn và email người nhận (che một phần). Người nhận **chỉ nhận được mã khi bạn bấm Đã bỏ hàng xong**: bấm **Để sau** hoặc bỏ đi để màn tự về thì phải xác nhận bỏ hàng trên ứng dụng (mở đơn trong **Đơn của tôi**), lúc đó Lock.R mới gửi mã.

Người nhận chưa thấy thư: nhắc họ xem mục Spam / Quảng cáo. Người gửi mở đơn trong ứng dụng, bấm **Gửi lại thông tin cho người nhận** (sửa được email nếu nhập sai) để gửi lại mã.

Vẫn có thể tạo đơn **Gửi hàng** trên ứng dụng Lock.R rồi tới tủ, chạm **Mở Tủ / Nhận Đồ**, nhập mã bỏ hàng để mở ô, đặt hàng, đóng cửa và bấm **Đã bỏ hàng xong**.

## Gửi hàng cho chính mình tại kiosk được không?

Không. Số điện thoại hoặc email người nhận trùng tài khoản đang đăng nhập thì kiosk báo "là tài khoản của chính bạn" và khoá nút **Tạo đơn gửi hàng**; máy chủ cũng kiểm lại theo tài khoản (ví dụ đăng nhập bằng số điện thoại nhưng gõ email của mình). Muốn cất đồ rồi tự lấy, bấm **Chuyển sang Thuê ô**: mã mở ô dùng nhiều lần trong suốt thời gian thuê.

## Đăng nhập trên kiosk bằng số điện thoại thế nào?

1. Chạm **Gửi Đồ / Thuê Tủ** (hoặc **Báo sự cố**).
2. Chọn **Số điện thoại**, nhập số di động (ví dụ 0901234567) và bấm **Gửi mã OTP**.
3. Nhập mã 6 số trong tin nhắn SMS, bấm **Xác nhận**.
4. Chưa nhận được mã: chờ hết 60 giây đếm ngược rồi bấm **Gửi lại mã** — mã cũ hết hiệu lực.

Số chưa có tài khoản sẽ được tạo tài khoản nhanh. Nhớ dùng đúng số này đăng nhập ứng dụng để xem lại đơn và mã mở ô. Nếu SMS không tới, quay lại chọn **Email**.

## Đăng nhập trên kiosk bằng email thế nào?

1. Chạm **Gửi Đồ / Thuê Tủ** (hoặc **Báo sự cố**), chọn **Email**.
2. Nhập email (bàn phím có sẵn phím `@`, `.com`, `@gmail.com`) và bấm **Gửi mã OTP**.
3. Mở hộp thư lấy mã 6 số, nhập vào kiosk rồi bấm **Xác nhận**. Màn nhập mã nhắc: "Chưa thấy mã? Xem mục Nội dung cập nhật hoặc Spam." — Gmail hay xếp thư Lock.R vào tab **Nội dung cập nhật** (Updates) và không báo thông báo cho tab đó.

Thuê ô bằng email có lợi: mã mở ô và toàn bộ thông tin lượt thuê được gửi về email. Thuê bằng số điện thoại thì không có thư, hãy ghi lại hoặc chụp mã.

## Thuê ô cất đồ tại kiosk từng bước

1. Chạm **Gửi Đồ / Thuê Tủ** và đăng nhập bằng mã OTP.
2. Trên sơ đồ tủ, chạm một ô **Trống**, xem ô tiêu chuẩn hay ô lớn (XL) rồi bấm **Tiếp tục đặt tủ**.
3. Chọn **Theo giờ** hoặc **Theo ngày**, chọn mức có sẵn hoặc bấm − / +. Giá hiện ngay trên từng mức.
4. Nhập **Ghi chú**, **Mã giảm giá** nếu có, xem **Tổng cộng** rồi bấm **Đặt tủ ngay**.
5. Quét mã VietQR bằng ứng dụng ngân hàng, giữ nguyên số tiền và nội dung.
6. Tiền về, kiosk tự mở ô. Đặt đồ, đóng cửa rồi bấm **Đã bỏ hàng xong** — từ lúc này mới tính giờ thuê.
7. Ghi lại **Mã mở ô tủ của bạn** để mở lại ô.

Giá thuê theo mức đang áp dụng, xem tài liệu "Bảng giá và thời hạn đang áp dụng".

## Màu sắc các ô trên sơ đồ kiosk nghĩa là gì?

- **Trống**: chọn được để thuê.
- **Đang chọn**: ô bạn vừa chạm.
- **Ô của bạn**: ô bạn đang thuê — chạm để quản lý.
- **Đang dùng**, **Đã đặt**: đang có người sử dụng.
- **Drone**: ô chỉ nhận hàng drone, không cho thuê.
- **Lỗi / bảo trì**, **Chờ kiểm tra**: tạm không dùng được.
- **Cửa đang mở**: ô trống nhưng người dùng trước chưa đóng cửa; không chọn được cho tới khi cửa được đóng.

Sơ đồ ô tự cập nhật khoảng **5 giây** một lần, nên ô vừa được đặt qua ứng dụng hoặc vừa trả sẽ đổi màu ngay trên kiosk. Ô bạn đang chọn mà người khác vừa đặt (hoặc ô vừa báo lỗi) thì kiosk bỏ chọn và báo "Ô … vừa không còn trống. Vui lòng chọn ô khác."

Không có ô **Trống** nào thì chọn tủ khác hoặc quay lại sau; ứng dụng cho xem số ô trống của từng tủ.

## Thanh toán VietQR trên kiosk thế nào, chờ bao lâu?

- Mở ứng dụng ngân hàng, quét mã VietQR trên màn hình; **giữ nguyên số tiền và nội dung chuyển khoản**.
- Kiosk tự kiểm tra vài giây một lần và tự mở ô khi nhận được tiền — không cần bấm gì. Đồng hồ **Chờ thanh toán thêm** đếm tới hạn trả tiền của đơn: tối đa 10 phút, và không quá mốc **Tự huỷ đơn chưa thanh toán sau** do quản trị viên đặt (mặc định 15 phút).
- Hết giờ chưa thấy tiền: nếu **đã chuyển**, bấm **Kiểm tra lại** để kiosk chờ thêm 2 phút (kiosk vẫn tự kiểm tra thưa hơn để bắt tiền về muộn); nếu **chưa chuyển** và không muốn thuê nữa, bấm **Huỷ & Trả lại ô tủ**.
- Quá mốc tự huỷ mà chưa trả, hệ thống huỷ đơn và trả lại ô. Kiosk thấy ngay: mã QR biến mất, màn hình ghi **Đơn đã huỷ** và tự về màn hình chờ sau 30 giây. Lúc đó **đừng chuyển khoản nữa**; nếu đã lỡ chuyển, liên hệ hỗ trợ Lock.R để được hoàn tiền.
- Đã chuyển tiền rồi thì **đừng bấm Huỷ** hoặc mũi tên quay lại — cả hai đều huỷ đơn.
- Không tạo được mã VietQR: bấm **Chuyển khoản VietQR** để tạo lại, hoặc **Hủy đặt & Trả lại ô tủ**.

## Vì sao kiosk không cho thuê ô hoặc gửi hàng lúc này?

Kiosk theo dõi tủ vài giây một lần. Khi tủ chưa nhận đơn mới, thẻ **Gửi Đồ / Thuê Tủ** mờ đi kèm nhãn **Tạm ngưng nhận đơn**, dòng dưới thông tin tủ ghi lý do, và nút đặt ô bị khoá. Các lý do:

- **Tủ đang bảo trì** hoặc **đang được lắp đặt**.
- **Chưa có kỹ thuật viên phụ trách** tủ.
- **Tủ đang mất kết nối**: bộ điều khiển của tủ không gửi tín hiệu về hệ thống, nên mở ô có thể không được.
- **Kiosk đang mất kết nối máy chủ**: mạng tại tủ chập chờn.

Trong mọi trường hợp trên, **Mở Tủ / Nhận Đồ** bằng mã vẫn dùng được cho đơn đã có. Khi tủ nhận đơn lại, kiosk tự mở lại thẻ thuê mà không cần làm gì. Muốn thuê ngay, dùng ứng dụng Lock.R chọn tủ khác gần đó.

## Nhãn "Online", "Mất kết nối", "Tủ mất kết nối" ở góc trên kiosk nghĩa là gì?

- **Online** (chấm xanh): kiosk và tủ đều kết nối bình thường.
- **Mất kết nối** (chấm đỏ): kiosk không gọi được máy chủ quá 15 giây; sơ đồ ô có thể chưa mới, kiosk tạm khoá thuê / gửi mới.
- **Tủ mất kết nối** (chấm đỏ): máy chủ không nhận được tín hiệu từ bộ điều khiển của tủ; tạm khoá thuê / gửi mới.

Đang đặt dở mà ô vừa chọn bị người khác đặt qua ứng dụng, báo lỗi hoặc đang mở cửa, kiosk báo **Ô … vừa không còn trống** và đưa bạn về sơ đồ để chọn ô khác.

## Đã trả tiền ở kiosk mà ô không mở thì làm gì?

1. Không chuyển khoản thêm lần nữa. Màn hình hiện **Đã nhận thanh toán cho đơn …** nghĩa là đơn đã được trả.
2. Ghi lại hoặc chụp **Mã mở ô tủ của bạn** (thuê bằng email thì mã cũng được gửi về hộp thư).
3. Bấm **Mở ô tủ #…** để thử mở lại; lý do lỗi hiện ngay bên dưới.
4. Vẫn không mở: về màn hình chờ, chạm **Mở Tủ / Nhận Đồ** và nhập mã.
5. Ô hỏng thật: dùng **Báo sự cố** và liên hệ hỗ trợ ở **Hồ sơ** › **Liên hệ** trên ứng dụng.

Nếu kiosk báo giao dịch không hợp lệ (số tiền không khớp với đơn), hãy liên hệ hỗ trợ Lock.R, kèm ảnh biên lai chuyển khoản.

## Nhập mã lấy hàng mà kiosk báo "Đơn đã quá hạn lấy hàng" thì trả phí ở đâu?

Đơn gửi hàng quá hạn lấy còn phụ phí quá hạn thì mã đúng vẫn chưa mở được ô. Trả ngay tại kiosk, không cần đăng nhập:

1. Ở **Mở Tủ / Nhận Đồ**, nhập mã lấy hàng. Kiosk báo "Đơn đã quá hạn lấy hàng…" và giữ nguyên mã trong ô nhập.
2. Bấm **Trả phí quá hạn ngay tại đây**. Màn **Trả phí quá hạn** hiện mã VietQR, mã đơn, **Số tiền** và **Nội dung chuyển khoản**.
3. Mở app ngân hàng, quét mã và chuyển đúng số tiền, giữ nguyên nội dung chuyển khoản.
4. Kiosk tự kiểm tra vài giây một lần; nhận được tiền là ô tự mở bằng chính mã vừa nhập. Lấy hàng rồi đóng cửa ô.

- Đồng hồ **Chờ thanh toán thêm** đếm 10 phút; hết giờ mà đã chuyển khoản thì bấm **Kiểm tra lại**.
- **Quay lại nhập mã** đưa về màn nhập mã. Đã chuyển khoản rồi thì mã lấy hàng vẫn mở được ô khi tiền tới.
- Thay vì trả ở kiosk, người nhận có thể trả trên ứng dụng (**Trả phí quá hạn … & mở ô**) hoặc người gửi trả thay (**Trả phí quá hạn thay người nhận**).
- Sau khi trả có thời gian ân hạn ngắn để lấy hàng; quá thời gian đó mà chưa lấy thì phí tính tiếp.
- Giao dịch trả ở kiosk đứng tên người gửi (chủ đơn). Người nhận vẫn được báo "Phí quá hạn đã được thanh toán".

## Mở lại ô đang thuê tại kiosk thế nào?

1. Chạm **Mở Tủ / Nhận Đồ** và nhập mã của lượt thuê.
2. Ô mở, kiosk hỏi bước tiếp theo:
   - **Chỉ lấy/cất đồ — tiếp tục thuê**: lấy bớt hoặc cất thêm, đóng cửa; lượt thuê và giờ thuê vẫn chạy, mã vẫn dùng được.
   - **Lấy hết đồ & kết thúc thuê**: trả ô và hoàn tất đơn; kiosk hỏi lại **"Kết thúc thuê?"** trước khi làm.

Cách khác: đăng nhập kiosk, chạm **Ô của bạn** › **Mở tủ**. Quá giờ thuê thì phải trả phí quá giờ hoặc gia hạn trên ứng dụng trước khi mở.

## Kết thúc thuê và trả ô tại kiosk thế nào?

1. Mở ô (nhập mã ở **Mở Tủ / Nhận Đồ**, hoặc đăng nhập › **Ô của bạn**).
2. Lấy **hết** đồ ra, đóng cửa ô.
3. Bấm **Lấy hết đồ & kết thúc thuê** (hoặc **Kết thúc thuê & trả ô**), chọn **Kết thúc thuê** để xác nhận; chọn **Chưa** nếu còn đồ.
4. Màn hình báo **Đã kết thúc thuê!**.

Chỉ mở ô thì đơn **vẫn đang thuê và vẫn tính giờ**. Kết thúc rồi thì mã mở ô hết hiệu lực, không mở lại được. Nếu kiosk báo **"Vui lòng mở ô bằng mã và lấy hết đồ trước khi kết thúc thuê."**, hãy mở ô lại rồi kết thúc ngay sau đó.

Đã trả tiền nhưng chưa bấm **Đã bỏ hàng xong** (ô hiện **Đã đặt**) mà muốn trả ô luôn: vẫn bấm **Kết thúc thuê & trả ô** được; kiosk tự chốt bước cất đồ rồi kết thúc thuê.

## Báo ô tủ hư tại kiosk thế nào?

1. Ở màn chính chạm **Báo sự cố**, đăng nhập bằng số điện thoại hoặc email để kỹ thuật viên liên hệ lại.
2. Màn **Báo ô tủ hư**: chạm vào ô bị hư trên sơ đồ, hoặc **Sự cố cả tủ** khi lỗi chung (màn hình, bàn phím, cả tủ).
3. Chọn vấn đề gặp phải, thêm mô tả nếu cần rồi bấm **Gửi báo cáo**. Kiosk hiện mã phiếu RPT-…; theo dõi phiếu trong mục **Báo sự cố** của ứng dụng Lock.R.

Mỗi ô trên sơ đồ ghi trạng thái hiện tại:

- **Đã có báo lỗi**: đang chờ kỹ thuật viên kiểm tra; báo thêm sẽ gộp vào phiếu cũ.
- **Đang bảo trì**: kỹ thuật viên đã ngưng dùng ô này nên không cần báo, kiosk không cho chọn.
- **Đang dùng**: vẫn báo được, ví dụ đồ của bạn ở trong mà cửa không mở.

## Gia hạn thuê trên kiosk được không?

Chưa gia hạn trực tiếp trên kiosk được. Nút **Gia hạn thuê** ở kiosk chỉ nhắc bạn làm trên ứng dụng: mở ứng dụng Lock.R › **Đơn hàng** › **Đơn của tôi** › chọn đơn › **Gia hạn thuê**, rồi thanh toán phần gia hạn. Đăng nhập ứng dụng bằng đúng số điện thoại hoặc email đã dùng ở kiosk để thấy đơn.

## Quên mã mở ô đã thuê tại kiosk thì làm sao?

- Thuê bằng **email**: xem thư Lock.R gửi sau khi thanh toán, cả mục **Nội dung cập nhật** (Gmail) và **Spam**.
- Thuê bằng **số điện thoại**: cài ứng dụng Lock.R, đăng nhập bằng đúng số đó, vào **Đơn hàng** › **Đơn của tôi** để xem mã.
- Hoặc đăng nhập lại trên kiosk, chạm **Ô của bạn** để xem mã và bấm **Mở tủ**.

## Mã QR dán ô và máy quét ở kiosk dùng thế nào?

- Nếu tủ có máy quét, đưa **mã QR của đơn** (trong chi tiết đơn trên ứng dụng hoặc email) vào máy quét khi đang ở màn **Mở Tủ / Nhận Đồ**; mã được điền vào ô nhập và gửi đi.
- **Tem QR dán trên ô** không dùng với máy quét của kiosk: tem để quét bằng ứng dụng Lock.R (nút quét ở **Trang chủ**).
- Tủ không có máy quét thì nhập mã PIN 6 số.

## Bàn phím trên kiosk dùng thế nào?

- Chạm vào ô nhập để hiện bàn phím. Ô mã, OTP và số điện thoại hiện bàn phím số cỡ lớn; ô chữ/email hiện bàn phím chữ.
- **Xóa** xoá hết, phím lùi xoá một ký tự, mũi tên lên để viết hoa, mũi tên xuống để ẩn bàn phím.
- Ô email có phím gõ nhanh `@`, `.com`, `@gmail.com`.
- **OK** gửi nội dung đang nhập.

## Lấy hoặc bỏ đồ xong mà quên đóng cửa ô thì sao?

Sau khi mở ô, nếu cảm biến báo cửa ô vẫn mở thì màn kết quả của kiosk dừng đếm ngược, hiện **"Vui lòng đóng cửa ô #…"** và kêu bíp cho tới khi cửa đóng; đóng xong kiosk báo "Đã đóng cửa ô" rồi tự về màn hình chờ sau vài giây. Cửa mở quá thời gian quản trị viên đặt (mặc định **2 phút**) thì hệ thống tự tạo phiếu sự cố **"Cửa ô #… quên đóng"** giao cho kỹ thuật viên phụ trách tủ và báo quản trị viên; nếu ô đang có đơn (đang thuê hoặc đang giữ hàng) thì người có đơn cũng nhận thông báo **"Cửa ô chưa đóng"** để quay lại đóng cửa. Ô trống mà cửa còn mở thì không được giao cho khách mới; khi đã có phiếu, ô chuyển sang **chờ kiểm tra** và chỉ hoạt động lại sau khi kỹ thuật viên tới đóng cửa, kiểm tra và hoàn tất phiếu. Ô đang có đồ thì khách vẫn lấy đồ bình thường; lấy xong ô cũng chờ kỹ thuật viên hoàn tất phiếu.

## Kiosk có tự đăng xuất không?

Sau mỗi việc, màn kết quả tự về màn hình chờ khi đếm ngược hết (màn có mã mở ô được giữ lâu hơn để bạn kịp ghi mã) và tự đăng xuất, ngôn ngữ về tiếng Việt. Muốn kết thúc ngay thì bấm **Về trang chủ**. Ở các bước khác, bấm mũi tên góc trên bên trái để quay lại; về tới màn hình chờ là đã đăng xuất. Đừng rời tủ khi màn hình còn đang đăng nhập tài khoản của bạn.

## Vì sao kiosk hiện "Bộ điều khiển chưa gán vào tủ"?

Màn hình này dành cho kỹ thuật viên khi tủ đang lắp đặt, tủ chưa nhận đơn. Khách hàng vui lòng dùng tủ khác hoặc quay lại sau. Nếu tủ trước đó đang hoạt động bình thường mà hiện màn này và bạn có đồ trong ô, hãy báo sự cố trên ứng dụng.
