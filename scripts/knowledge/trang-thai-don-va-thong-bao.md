# Ý nghĩa trạng thái đơn, thông báo và email

Tài liệu giải thích từng trạng thái hiện trong ứng dụng, đơn chuyển trạng thái khi nào, bạn sẽ nhận thông báo hoặc email nào và cần làm gì tiếp theo.

## Đơn gửi hàng đi qua những trạng thái nào?

1. **Chờ bỏ đồ**: đơn đã tạo, ô được giữ. Cần thanh toán rồi tới tủ bỏ hàng.
2. **Đang trong tủ**: người gửi đã xác nhận bỏ hàng, người nhận được gửi mã lấy hàng, thời gian giữ bắt đầu tính.
3. **Hoàn tất**: người nhận đã mở ô lấy hàng.

Các ngả khác: **Đã hủy** (huỷ hoặc tự huỷ trước khi bỏ hàng), **Quá hạn** (để quá lâu, hàng đã chuyển về kho tại quầy).

## Đơn ghi "Chờ bỏ đồ" nghĩa là gì?

Cách hỏi khác: "chờ bỏ hàng là sao", "đơn đang chờ bỏ đồ", "vì sao đơn vẫn chờ bỏ đồ".

- Đơn đã tạo và ô đã được giữ cho bạn, nhưng đồ **chưa nằm trong tủ**. Đơn gửi hàng và đơn thuê ô đều bắt đầu ở trạng thái này.
- Việc cần làm: thanh toán (nếu chưa), tới tủ mở ô, đặt đồ vào, đóng cửa rồi bấm **Đã bỏ hàng xong** (trên app hoặc trên màn hình tủ). Lúc đó đơn mới sang **Đang trong tủ**.
- Đơn thuê chưa tính giờ thuê khi còn **Chờ bỏ đồ**; đơn gửi hàng chưa gửi mã lấy hàng cho người nhận.
- Để quá thời hạn bỏ đồ mà chưa cất, đơn tự huỷ và ô được trả lại; khoản đã trả được ghi nhận hoàn.

## Đơn thuê tủ đi qua những trạng thái nào?

1. **Chờ bỏ đồ**: đã đặt, ô được giữ; chưa tính giờ thuê.
2. **Đang trong tủ**: đã cất đồ, kỳ thuê đang chạy; mở ô nhiều lần tới hết hạn.
3. **Hoàn tất**: bạn đã lấy hết đồ và kết thúc thuê.

Hết giờ thuê mà chưa lấy thì đơn vẫn **Đang trong tủ** nhưng có cảnh báo đã quá hạn, mã tạm khoá và phí quá giờ tính tiếp. **Đã hủy** khi huỷ hoặc không cất đồ đúng hạn. Đơn thuê chỉ thành **Quá hạn** (dời về kho) khi Lock.R bật chế độ tự dời đồ thuê.

## Đơn giao bằng drone đi qua những trạng thái nào?

- **Chờ điều phối**: chờ thanh toán, hoặc đã trả và đang tìm kỹ thuật viên tới lấy hàng.
- **KTV đang tới lấy hàng** → **KTV đã lấy hàng**: kỹ thuật viên nhận việc, tới nhà bạn và cầm kiện (đọc **mã lấy hàng** trong đơn cho kỹ thuật viên).
- **Đã tiếp nhận** → **Đang khởi phóng** → **Drone đã rời trạm** → **Drone đang bay** → **Drone sắp đến** → **Drone đã đến tủ**: các chặng bay.
- **Chờ nhận hàng**: kiện đã vào ô ở tủ nhận, người nhận có mã mở ô.
- **Hoàn tất**: người nhận đã lấy.
- **Giao không thành công**, **Đã báo rơi kiện**, **Đã hủy**, **Quá hạn**: xem thông báo và chi tiết đơn để biết bước xử lý tiếp theo.

## Trạng thái "Chờ lấy" nghĩa là gì?

- **Chờ lấy** dùng cho kiện được trả lại để chủ đơn tự lấy tại tủ. Chủ đơn mở ô trong đơn hoặc nhập mã tại kiosk.
- Ở tab **Hàng chờ nhận**, bộ lọc **Chờ lấy** gom các kiện đang nằm trong tủ chờ bạn tới lấy.

## Trạng thái "Quá hạn" khác gì với cảnh báo đã quá hạn lấy?

- Cảnh báo **đã quá hạn**: đồ vẫn ở trong ô, có thể đang phát sinh phí. Hãy lấy, gia hạn hoặc trả phí càng sớm càng tốt.
- Trạng thái **Quá hạn**: đồ đã được chuyển về kho tại quầy, ô và mã cũ không dùng được nữa. Thanh toán phí còn lại trong ứng dụng (nếu có) rồi tới quầy nhận.
- Ở mục **Hàng chờ nhận** của người nhận, đơn này hiện màu hổ phách theo giai đoạn: **Chờ mang về quầy**, **Đang mang về quầy**, **Chờ nhận tại quầy**, kèm **Chưa nhận hàng**. Chỉ đơn đã lấy xong mới hiện **Đã nhận hàng** màu xanh lá. Người nhận tự trả phí lưu kho được trong chi tiết đơn nhận.
- Đơn đã lấy đúng hạn không bao giờ bị đánh dấu quá hạn, dù sau đó đã qua mốc hạn.

## Các trạng thái thanh toán có nghĩa gì?

- **Chưa thanh toán**: chưa nhận đủ tiền, hoặc đang có khoản phát sinh (gia hạn, phí quá giờ, phụ thu) chưa trả. Xem phần **Còn phải trả**.
- **Đã thanh toán**: đã nhận đủ, hoặc đơn được giảm về 0 đồng.
- **Chờ hoàn tiền**: yêu cầu hoàn đã ghi nhận, chờ quản trị viên chuyển khoản.
- **Đã hoàn tiền**: đã hoàn đủ số đã thu. Hoàn một phần thì đơn vẫn ghi **Đã thanh toán**.

## Vì sao đơn hiện "Chờ KTV xử lý" hoặc phí quá giờ tạm dừng?

- Ô của đơn đang được báo sự cố. Phí quá giờ dừng từ lúc báo, bạn **chưa cần thanh toán** và tạm thời không gia hạn được.
- Mới báo, chờ kiểm tra: vẫn mở ô bằng mã để lấy đồ. Kỹ thuật viên đã xác nhận ô hỏng: không mở bằng mã cho tới khi xử lý xong.
- Xong việc, bạn nhận thông báo và hạn lấy đồ mới đã cộng bù thời gian chờ. Nếu đồ được chuyển sang ô khác, chi tiết đơn có hồ sơ điều chuyển kèm ảnh, số ô và mã mới.

## Tôi nhận thông báo nào khi đặt, thanh toán và sử dụng đơn?

- **Đơn hàng mới**: đơn vừa được tạo.
- **Thanh toán thành công**: đã nhận đủ tiền.
- **Đã gửi hàng vào tủ** (người gửi): hàng đã vào ô, kèm kết quả gửi mã cho người nhận. Nếu báo chưa gửi được qua kênh nào, hãy tự chuyển mã.
- **Bắt đầu thuê ô**: kỳ thuê bắt đầu tính.
- **Đã gia hạn giữ hàng** hoặc **Đã gia hạn thuê ô**: hạn mới có hiệu lực.
- **Đơn hàng hoàn tất**, **Đơn hàng đã huỷ**.
- Thông báo hiện trong mục **Thông báo** của ứng dụng; bật quyền thông báo trên điện thoại để nhận ngay cả khi không mở ứng dụng.

## Tôi nhận thông báo nào khi sắp hoặc đã quá hạn?

- **Đã hết giờ thuê ô** (đơn thuê) hoặc **Đơn hàng quá hạn lấy** (đơn gửi): gửi sau khi đã qua hạn và nhắc lại theo chu kỳ nếu đồ vẫn còn trong tủ.
- Người nhận có tài khoản nhận **Kiện hàng đang chờ bạn quá hạn**.
- **Đồ đã chuyển vào kho**: gửi cho người gửi và người nhận khi đồ bị dời về kho.
- Hệ thống nhắc sau khi quá hạn, không gửi nhắc trước hạn; hãy xem **Hạn lấy** ngay trên thẻ đơn.

## Tôi nhận thông báo nào khi ô của đơn gặp sự cố?

- **Đã ghi nhận sự cố ô**: phí quá giờ tạm dừng, vẫn mở được bằng mã.
- **Ô của bạn đang được xử lý sự cố**: kỹ thuật viên xác nhận ô hỏng, chờ xử lý.
- **Đơn hàng được chuyển sang ô mới**: kèm số ô mới và mã mở mới. Người nhận đơn gửi xem mã mới ở **Hàng chờ nhận**; người chưa có tài khoản cần được người gửi báo lại.
- **Đơn hàng được niêm phong về Hub**: tủ hết ô trống nên đồ được niêm phong đưa về kho; nhân viên sẽ liên hệ.
- **Đã xử lý xong sự cố ô**: kèm hạn lấy đồ mới.
- Phiếu bạn đã báo: **Báo cáo đang được xử lý**, **Báo cáo đã được xử lý xong**; xem ở **Hồ sơ › Báo cáo của tôi**.

## Tôi nhận thông báo nào về hoàn tiền và điểm thưởng?

- **Đã ghi nhận yêu cầu hoàn tiền**: khi đơn đã trả tiền bị huỷ và được hoàn tự động.
- **Hoàn tiền thành công** hoặc **Yêu cầu hoàn tiền bị từ chối** (kèm lý do).
- **Cập nhật tài khoản ngân hàng nhận bồi thường**: khi có khoản bồi thường sự cố drone mà bạn chưa lưu tài khoản.
- **Điểm thưởng được điều chỉnh**: khi quản trị viên cộng hoặc trừ điểm. Điểm cộng khi đơn hoàn tất không gửi thông báo, xem ở **Hồ sơ › Điểm thưởng**.
- **Lock.R đã phản hồi đánh giá của bạn**: khi nhân viên trả lời đánh giá.

## Tôi nhận thông báo nào với đơn giao bằng drone?

- Người gửi: đang tìm kỹ thuật viên, **Kỹ thuật viên đang tới lấy hàng**, **Đã lấy hàng**, các chặng bay, hàng đã vào tủ nhận.
- **Đơn drone cần trả thêm phí**: kiện nặng hơn khai báo, cần trả phụ thu trước khi bay.
- **Đơn drone đang gặp sự cố**, **Đơn drone tiếp tục được xử lý**, **Đơn drone giao không hoàn tất**, **Đã trả lại kiện hàng**, **Đơn drone đã tự huỷ**.
- Người nhận có tài khoản: được báo có đơn gửi tới, và mã nhận hàng khi kiện đã vào ô.

## Người nhận hàng được báo bằng cách nào, nhận những email gì?

- Người nhận đơn gửi hàng nhận email: khi đơn **được thanh toán** (báo có hàng sắp tới, chưa có mã); khi **hàng vào tủ** (mã mở tủ, nơi lấy, hạn lấy); khi người gửi **đổi mã**; khi **gia hạn** hạn lấy; và khi đơn đã thanh toán bị **huỷ** trước lúc bỏ hàng.
- Có tài khoản Lock.R trùng email hoặc số điện thoại: thêm thông báo trong ứng dụng (**Bạn sắp nhận được một đơn hàng** khi đơn được tạo, **Có kiện hàng đang chờ bạn** kèm mã khi hàng vào tủ) và đơn hiện ở **Hàng chờ nhận**.
- Tin nhắn SMS kèm mã chỉ được gửi khi kênh SMS đang hoạt động; email là kênh chính.
- Đơn giao drone: người gửi và người nhận có email khi drone cất cánh; người nhận có email kèm mã khi kiện vào ô; cả hai được báo nếu giao không hoàn tất.

## Không nhận được email mã lấy hàng thì làm gì?

- Kiểm tra hộp thư rác và đúng địa chỉ email đã nhập trên đơn.
- Người gửi: mở đơn, bấm **Gửi lại thông tin cho người nhận** (sửa email nếu sai), hoặc **Chia sẻ mã cho người nhận**. Mỗi đơn gửi lại cách nhau ít nhất một phút.
- Người nhận có tài khoản: mở **Đơn hàng › Hàng chờ nhận** để xem mã, hoặc bấm **Gửi lại thông tin qua email** trong chi tiết đơn nhận. Tài khoản chưa có email thì bổ sung trong Hồ sơ.
- Nếu hàng chưa được bỏ vào ô thì chưa có mã, thư lúc này chỉ báo có đơn sắp tới.

## Người thuê tủ có nhận email không?

- Có, nếu tài khoản có email: ngay khi thanh toán xong, Lock.R gửi thư gồm tủ, số ô, **mã mở ô**, thời gian thuê và số tiền đã trả.
- Tài khoản chỉ có số điện thoại thì không có thư; xem mã trong **Đơn hàng › Đơn của tôi**.
- Email và thông báo theo ngôn ngữ của tài khoản (tiếng Việt hoặc tiếng Anh).

## Không thấy đơn trong danh sách thì tìm ở đâu?

- Đơn bạn đặt ở tab **Đơn của tôi**; hàng người khác gửi cho bạn ở tab **Hàng chờ nhận**.
- Kiểm tra bộ lọc đang chọn (**Tất cả**, **Gần đây**, **Đang dùng**, **Hoàn thành**, **Thuê tủ**, **Gửi hàng**, **Đã hủy**). **Gần đây** chỉ gồm đơn trong 7 ngày.
- Hàng chờ nhận hiện theo email hoặc số điện thoại người gửi đã nhập; nhập sai hoặc bạn đăng nhập tài khoản khác thì không thấy. Hãy nhờ người gửi kiểm tra lại hoặc gửi mã trực tiếp.
