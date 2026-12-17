# Chi tiết chức năng thuê tủ và gửi hàng Lock.R

Tài liệu giải thích chi tiết cách tính giá, thời hạn, gia hạn, phí quá hạn, đổi mã và đồ về kho của hai dịch vụ **Thuê tủ** và **Gửi hàng**. Các con số cụ thể xem tài liệu "Bảng giá và thời hạn đang áp dụng" hoặc màn hình xác nhận trước khi đặt.

## Thuê tủ theo giờ và theo ngày tính giá thế nào?

- Giá thuê phụ thuộc loại ô: **Ô thường** hoặc **Ô vali (XL)**, và số giờ thuê.
- Mỗi 24 giờ trọn tính một **giá ngày**; phần giờ lẻ còn lại tính theo giờ nhưng **không vượt giá ngày**. Vì vậy thuê gần trọn ngày thường chỉ bằng giá một ngày. Nếu loại ô không có giá ngày thì tính thuần theo giờ.
- Chế độ **Theo ngày** chỉ là cách chọn nhanh: mỗi ngày là 24 giờ tính từ lúc bạn cất đồ.
- Số giờ thuê phải nằm trong mức tối thiểu và tối đa đang áp dụng. Chọn một ô cụ thể trên sơ đồ thì giá tính theo loại của ô đó.
- Mã giảm giá và điểm thưởng được trừ ngay trong phần tạm tính trước khi bấm **Thuê ngay**.

## Thuê tủ trực tiếp tại màn hình kiosk có cần cài ứng dụng không?

- Không. Tại kiosk, bạn xác thực bằng mã OTP gửi tới **số điện thoại** hoặc **email**; chưa có tài khoản thì hệ thống tạo nhanh.
- Chọn ô trống, chọn số giờ hoặc số ngày, nhập mã giảm giá nếu có, rồi quét mã VietQR trên màn hình. Nhận được tiền, kiosk tự mở ô để bạn cất đồ.
- Nếu tài khoản có email, Lock.R gửi thư ghi rõ tủ, số ô, mã mở ô, thời gian thuê và số tiền đã trả để bạn không mất mã khi rời màn hình. Tài khoản chỉ có số điện thoại thì xem mã trong ứng dụng.
- Màn hình kiosk chờ chuyển khoản tối đa 10 phút; hết thời gian có thể bấm kiểm tra lại hoặc huỷ đặt và trả lại ô.

## Giờ thuê bắt đầu và kết thúc khi nào?

- Kỳ thuê bắt đầu khi **xác nhận đã cất đồ**: bấm **Tôi đã bỏ đồ vào ô** trong đơn, mở ô bỏ đồ ngay ở màn kết quả thuê của ứng dụng, hoặc xác nhận trên kiosk. Đặt trước từ nhà không bị tính giờ.
- Đã trả tiền mà quá thời hạn bỏ đồ vẫn chưa cất, đơn tự huỷ, ô được trả lại và khoản đã trả được ghi nhận hoàn.
- Trong kỳ thuê, cùng một PIN/QR mở ô nhiều lần. Chỉ mở ô thì đơn vẫn đang thuê.
- Kỳ thuê kết thúc khi bạn chọn **Lấy hết đồ & kết thúc thuê** (kiosk) hoặc **Kết thúc thuê & lấy đồ** (ứng dụng) và không còn phí chưa trả.

## Gia hạn thuê tủ như thế nào?

1. Mở đơn thuê đang chạy, bấm **Gia hạn thuê**, chọn số giờ thêm (có giới hạn mỗi lần).
2. Ứng dụng hiện phí gia hạn. Phí tính trên **tổng số giờ của cả kỳ thuê**, nên gia hạn nối sang ngày mới vẫn được hưởng giá ngày.
3. Thanh toán VietQR phần gia hạn. **Trả xong hạn thuê mới được dời**; chưa trả thì kỳ thuê vẫn theo hạn cũ và mã vẫn dùng tới hạn cũ.

Lưu ý khi gia hạn:

- Khi còn một lần gia hạn chưa trả, nút gia hạn được thay bằng **Thanh toán gia hạn …**; trả xong mới gia hạn tiếp được.
- Khoản gia hạn bỏ dở sẽ tự bỏ khi bạn kết thúc thuê hoặc chuyển sang trả phí quá giờ.
- Không gia hạn được khi ô đang chờ kỹ thuật viên xử lý sự cố, vì lúc đó phí quá giờ đang tạm dừng.

## Gia hạn lúc đã quá giờ thuê thì tính tiền ra sao?

- Hệ thống chốt phí các giờ đã quá trước, rồi mới cộng số giờ gia hạn tiếp theo sau các giờ đó. Gia hạn muộn **không xoá** phần quá giờ đã phát sinh.
- Số tiền phải trả trên màn thanh toán gồm phí quá giờ đã phát sinh và phí của số giờ gia hạn.
- Quá giờ càng lâu càng tốn; nên gia hạn trước khi hết giờ vì phí quá giờ không bao giờ thấp hơn giá thuê mỗi giờ.

## Phí quá giờ thuê tủ tính thế nào?

- Mỗi giờ **đã bắt đầu** tính trọn một giờ: quá vài phút cũng tính một giờ.
- Mỗi giờ quá tính theo giá thuê của loại ô nhân với tỉ lệ phí quá giờ đang áp dụng; không áp mức trần của đơn gửi hàng.
- Khi quá giờ, mã mở ô tạm khoá. Trả phí bằng **Thanh toán (…) & Lấy đồ hoàn tất** (trả rồi đóng đơn) hoặc **Thanh toán phí quá giờ (…) & Mở ô** (trả để mở lấy đồ).
- Sau khi trả có một khoảng **ân hạn** để bạn tới mở ô mà phí không nhảy thêm; hết ân hạn mà vẫn chưa lấy đồ thì phí tính tiếp.
- Đồ thuê không tự bị dời về kho, trừ khi Lock.R bật chế độ tự dời đồ thuê quá hạn.

## Gửi hàng qua tủ: chọn thời gian giữ hàng và tính phí thế nào?

- Phí gửi mỗi đơn đã gồm một số giờ giữ hàng. **Ô vali (XL) có phí gửi riêng, đắt hơn ô thường.** Chọn giữ lâu hơn thì trả thêm phần giờ vượt, tính theo giá thuê của loại ô đã chọn: ô thường theo giá ô thường, **ô vali (XL) theo giá ô vali** (cũng được hưởng giá ngày). Gia hạn giữ hàng cũng tính theo loại ô của đơn.
- Thời gian giữ bắt đầu tính từ lúc bạn **xác nhận đã bỏ hàng vào ô**, không phải lúc đặt đơn. Tổng thời gian giữ, kể cả gia hạn, có mức tối đa.
- Gửi hàng dùng ô thường cỡ nhỏ, vừa, lớn hoặc **ô vali (XL)** cho kiện to như vali. Trong ứng dụng, thẻ **Ô vali (XL)** hiện dưới ba cỡ ô thường khi tủ có ô vali; trên sơ đồ tủ, chạm ô vali cũng có nút **Gửi hàng**. Ô drone không nhận đơn gửi.
- Email người nhận là **bắt buộc** để mã lấy hàng luôn tới được người nhận, kể cả khi họ chưa dùng Lock.R.

## Vì sao đơn gửi hàng có hai mã PIN?

- **PIN bỏ hàng** (bước 1): người gửi dùng để mở ô và đặt hàng vào. Mã chỉ mở được sau khi đơn đã thanh toán.
- **Mã lấy hàng** (bước 2): hệ thống tạo mới ngay khi người gửi xác nhận đã bỏ hàng, dành cho người nhận. Lúc này PIN bỏ hàng hết hiệu lực.
- Nhờ vậy người gửi không tự mở lại ô sau khi bỏ hàng và **không xem được mã lấy hàng**: mã chỉ gửi cho người nhận (email, thông báo trong ứng dụng của họ). Trong đơn, người gửi chỉ xem chi tiết, gửi lại thông tin cho người nhận, đổi mã, gia hạn giữ hàng và báo ô lỗi.
- Người gửi cũng không bấm "đã lấy hàng" thay người nhận.

## Gửi hàng cho chính mình được không?

- Không. Gửi hàng là gửi cho người khác: email hoặc số điện thoại người nhận là tài khoản của chính bạn thì ứng dụng hoặc kiosk báo lỗi khi tạo đơn.
- Đổi email người nhận sang email tài khoản của bạn cũng bị từ chối.
- Muốn cất đồ rồi tự lấy, hãy dùng **Thuê ô**: mã mở ô dùng nhiều lần trong suốt thời gian thuê.

## Đổi mã PIN và gửi lại mã cho người nhận

- **Đổi mã PIN** dùng khi nghi lộ mã: mã cũ hết hiệu lực ngay. Hàng đã ở trong tủ thì hệ thống gửi mã mới tới email người nhận; người gửi không xem được mã mới, hãy nhắn người nhận kiểm tra email.
- **Gửi lại thông tin cho người nhận**: hàng đã vào tủ thì thư kèm mã mở tủ và hạn lấy; hàng chưa bỏ vào thì thư chỉ báo có đơn sắp tới; đơn chưa thanh toán thì chỉ lưu email. Mỗi đơn gửi lại cách nhau ít nhất một phút.
- **Thêm / Đổi email người nhận** ngay trong cùng hộp đó nếu nhập sai (không đổi được sang email tài khoản của chính bạn).
- Người nhận có tài khoản cũng tự bấm **Gửi lại thông tin qua email** trong chi tiết đơn nhận.
- Đơn giao drone không có nút đổi mã PIN.

## Có uỷ quyền cho người khác lấy hộ đồ trong tủ được không?

- Chức năng uỷ quyền lấy hộ trong ứng dụng **đã được gỡ bỏ**, không còn mục riêng cho người lấy hộ.
- Muốn nhờ người khác lấy thay, người nhận chuyển mã lấy hàng cho người mình tin tưởng; họ nhập mã tại kiosk là mở được ô.
- Ai có mã đều mở được ô, nên chỉ đưa mã cho đúng người. Nếu lỡ lộ mã, người gửi bấm **Đổi mã PIN** để vô hiệu mã cũ; mã mới được gửi tới email người nhận.

## Gia hạn giữ hàng cho đơn gửi như thế nào?

- Người gửi mở đơn, bấm **Gia hạn giữ hàng**, chọn số giờ thêm (trước hoặc sau khi bỏ hàng).
- Đơn **chưa trả đồng nào**: giờ và phí được cộng thẳng vào đơn.
- Đơn **đã thanh toán**: bạn trả phần gia hạn ngay sau đó; trả xong hạn lấy hàng mới được dời. Chưa trả thì người nhận vẫn lấy hàng theo hạn cũ.
- Hàng đã quá hạn lấy mà gia hạn thì hạn mới tính từ lúc gia hạn có hiệu lực.
- Gia hạn thành công, hệ thống báo cho người gửi, người nhận trong ứng dụng và gửi email hạn mới cho người nhận; **mã mở tủ không đổi**.
- Đơn đã giữ tới mức tối đa thì không gia hạn thêm được. Mỗi lúc chỉ có một lần gia hạn chờ thanh toán.

## Người nhận lấy hàng trễ thì phí quá hạn gửi hàng tính thế nào?

- Phí tính theo **số giờ trọn vẹn** sau hạn lấy hàng (chưa đủ một giờ thì chưa tính), và không vượt cả hai mức trần: trần theo số tiền và trần theo tỉ lệ giá đơn (tính trên giá chưa giảm).
- Khi đã phát sinh phí, mã lấy hàng tạm không mở được ô (kiosk báo "Đơn đã quá hạn lấy hàng…") cho tới khi phí được trả.
- **Trả ngay tại kiosk** (không cần đăng nhập): nhập mã lấy hàng ở **Mở Tủ / Nhận Đồ**, kiosk báo "Đơn đã quá hạn lấy hàng…" và hiện nút **Trả phí quá hạn ngay tại đây**. Bấm nút, quét mã VietQR bằng app ngân hàng và chuyển đúng số tiền; nhận được tiền là kiosk tự mở ô bằng chính mã vừa nhập.
- **Người nhận** trả ngay trên ứng dụng: **Đơn hàng › Hàng chờ nhận**, mở đơn, bấm **Trả phí quá hạn … & mở ô**, chuyển khoản VietQR; trả xong app mở ô hoặc nhập lại mã ở kiosk.
- **Người gửi** trả thay: mở đơn gửi hàng, bấm **Trả phí quá hạn thay người nhận**. Người gửi chỉ trả tiền, không mở ô; người nhận được báo (ứng dụng và email nếu có) để lấy hàng bằng mã cũ. Người nhận chưa có tài khoản thì nhờ người gửi trả thay.
- Phí tính tới lúc trả; sau khi trả có thời gian ân hạn ngắn để lấy hàng, quá thời gian đó mà chưa lấy thì phí tính tiếp (vẫn không vượt mức trần) và phải trả phần thêm.
- Trước khi quá hạn, người gửi có thể mở đơn chọn **Gia hạn giữ hàng** để dời hạn lấy.
- Hệ thống gửi thông báo nhắc quá hạn cho cả người gửi và người nhận có tài khoản.

## Báo ô hỏng khi đồ đang nằm trong tủ thì phí quá giờ có tăng tiếp không?

- Không. Bấm **Báo ô lỗi** trong đơn, phí quá giờ **dừng ngay từ lúc báo**; phần phí lỡ tính sau mốc đó được trả lại.
- Ô mới ở bước chờ kiểm tra thì bạn vẫn mở bằng mã để lấy đồ. Khi kỹ thuật viên xác nhận ô hỏng, việc mở bằng mã tạm khoá, đồ vẫn được giữ trong ô và bạn chưa cần thanh toán.
- Trong lúc sự cố còn mở, nút gia hạn bị ẩn.
- Xử lý xong, hạn lấy đồ được cộng bù đúng thời gian bị kẹt và thêm một khoảng để bạn kịp tới lấy. Nếu đồ được chuyển sang ô khác, mã cũ hết hiệu lực và đơn hiện **số ô và mã mới**; với đơn gửi, hãy gửi lại mã mới cho người nhận.
- Nếu tủ hết ô trống, kỹ thuật viên có thể niêm phong đồ đưa về kho hoặc trao tận tay sau khi bạn đọc mã mở tủ để xác minh.

## Đồ quá hạn bị đưa về kho thì nhận lại thế nào?

- Đơn **gửi hàng** và đơn giao drone để quá hạn lấy lâu hơn mức cho phép (mặc định 72 giờ) chuyển sang **Quá hạn**: mã hết hiệu lực, **không lấy tại tủ được nữa**, phí quá hạn được chốt. Đơn thuê chỉ bị chuyển khi Lock.R bật chế độ này.
- Kỹ thuật viên phụ trách tủ được giao việc lấy đồ ra khỏi ô và mang về quầy cửa hàng của tủ. Bạn nhận thông báo trong ứng dụng và email ở từng bước: đồ sẽ chuyển về quầy, đồ đang được mang về, đồ **đã ở quầy** — chỉ từ lúc này mới tới nhận được.
- Trong đơn có trang **Nhận đồ tại quầy** với bản đồ, địa chỉ, số điện thoại quầy và nút chỉ đường. Còn nợ thì **Thanh toán phí lưu kho** trước hoặc trả tại quầy. Đơn có đồ ở kho không tự đóng được trong ứng dụng.
- Tới quầy, đọc **4 số cuối số điện thoại** của người gửi hoặc người nhận để nhân viên đối chiếu. Còn nợ thì trả tại quầy bằng tiền mặt hoặc chuyển khoản. Nhân viên chụp ảnh trao trả rồi đóng đơn.
- Người tới nhận không có tên trên đơn cần cho biết họ tên, số điện thoại và lý do.

## Người nhận phải làm gì khi hàng gửi cho mình đã bị chuyển về quầy?

- Trong **Đơn hàng › Hàng chờ nhận**, thẻ đơn có màu **hổ phách** với nhãn **Chờ mang về quầy**, **Đang mang về quầy** hoặc **Chờ nhận tại quầy** và dòng **Chưa nhận hàng** — khác thẻ xanh lá **Đã nhận hàng** của đơn đã lấy xong. Đơn này vẫn nằm trong bộ lọc **Chờ lấy**.
- Mở đơn: mục **Nhận đồ tại quầy** cho biết hàng đang ở đâu, quầy nào, phí lưu kho còn thiếu và 4 số cuối số điện thoại người nhận cần đọc tại quầy. Bấm **Xem quầy & chỉ đường** để xem bản đồ quầy.
- **Người gửi chưa trả phí lưu kho kịp?** Người nhận **không cần chờ**: bấm **Trả phí lưu kho …** trong chi tiết đơn nhận và chuyển khoản VietQR. Người gửi được báo là phí đã trả nên không ai trả hai lần. Không muốn trả trên app thì trả tại quầy (tiền mặt hoặc chuyển khoản) khi nhận hàng.
- Người gửi cũng có thể trả thay trong đơn gửi hàng; khi đó người nhận được báo phí đã trả và chỉ cần tới quầy nhận.
- Chỉ tới quầy khi có thông báo **hàng đã ở quầy**; tại quầy đọc **4 số cuối số điện thoại người nhận trên đơn** để nhân viên đối chiếu và trao hàng.
