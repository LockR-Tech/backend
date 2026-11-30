# Quy trình và điều kiện hoàn tiền Lock.R

Tài liệu nói rõ khi nào được huỷ đơn, khi nào được hoàn tiền, khi nào không, và từng bước để nhận tiền hoàn về tài khoản ngân hàng. Mức tối thiểu và số ngày được yêu cầu hoàn xem tài liệu "Bảng giá và thời hạn đang áp dụng".

## Khi nào tôi tự huỷ được đơn?

- **Gửi hàng / Thuê tủ**: huỷ được khi đơn ở trạng thái **Chờ bỏ đồ**, dù đã thanh toán hay chưa. Đã xác nhận bỏ đồ vào ô thì không huỷ được nữa; với đơn thuê hãy kết thúc thuê.
- **Giao bằng drone**: huỷ được khi đơn còn **Chờ điều phối** hoặc **KTV đang tới lấy hàng**. Kỹ thuật viên đã cầm kiện thì chỉ đội bay hoặc quản trị viên đóng được đơn.
- Mở đơn, bấm **Hủy đơn** và xác nhận. Huỷ xong mã mở ô hết hiệu lực và ô được trả lại.
- Đơn chưa thanh toán huỷ không mất phí. Thoát màn hình thanh toán rồi chọn **Hủy đơn & Thoát** cũng là huỷ đơn.

## Đơn bị hệ thống tự huỷ trong trường hợp nào?

- Đơn gửi hàng hoặc thuê tủ **chưa thanh toán** quá thời gian chờ thanh toán (màn hình thanh toán có ghi số phút).
- Đơn gửi hàng hoặc thuê tủ **đã thanh toán nhưng không bỏ đồ** vào ô trong thời hạn. Khoản đã trả được ghi nhận hoàn.
- Đơn drone chưa thanh toán quá hạn; đơn drone đã trả tiền mà không có kỹ thuật viên nhận lấy hàng, hoặc gặp sự cố không phục vụ được quá thời hạn; đơn drone nợ phụ thu cân lệch quá hạn.
- Báo ô lỗi khi đơn **chưa thanh toán và chưa bỏ đồ**. Đơn đã thanh toán thì không tự huỷ, bạn bấm **Hủy đơn** để được ghi nhận hoàn.
- Đơn quá hạn thanh toán sẽ bị huỷ, nên muốn dùng tiếp phải đặt đơn mới.

## Trường hợp nào được hoàn tiền tự động, không cần gửi yêu cầu?

Hệ thống tự ghi yêu cầu hoàn toàn bộ khoản đã thu của đơn, đơn chuyển sang **Chờ hoàn tiền** và bạn nhận thông báo "Đã ghi nhận yêu cầu hoàn tiền":

- Bạn huỷ đơn gửi hàng, thuê tủ hoặc drone đã thanh toán khi còn được phép huỷ.
- Đơn đã thanh toán bị hệ thống tự huỷ vì không bỏ đồ đúng hạn.
- Đơn drone đã thanh toán nhưng giao không hoàn tất: không có kỹ thuật viên nhận, dừng bay vì thời tiết hoặc sự cố quá thời hạn, đội bay huỷ, bạn từ chối hoặc không trả phụ thu cân lệch, hay chuyến bay thất bại.
- Tiền chuyển khoản **về muộn sau khi đơn đã huỷ**: khoản tới muộn được ghi nhận hoàn.

Nếu đơn đã trả tiền mà huỷ xong không thấy **Chờ hoàn tiền**, hãy liên hệ hỗ trợ ở **Hồ sơ › Liên hệ**.

## Trường hợp nào tôi cần tự gửi yêu cầu hoàn tiền?

Dùng khi đơn đã thanh toán gặp vấn đề nhưng không thuộc diện hoàn tự động, ví dụ:

- Ô kẹt, không mở được nên không dùng được dịch vụ.
- Bị trừ tiền trùng, chuyển thừa, hoặc chuyển hai lần cho cùng một đơn hay một lần gia hạn.
- Phí quá hạn bị tính sai.
- Giao drone không thành công mà chưa được ghi nhận hoàn.

Quản trị viên đối chiếu nhật ký mở ô, phiếu sự cố và giao dịch ngân hàng trước khi duyệt; gửi yêu cầu không có nghĩa là chắc chắn được hoàn.

## Trường hợp nào không được hoàn tiền?

- Đơn thực thu **0 đồng** (mã giảm giá hoặc điểm thưởng trừ hết): không có khoản tiền nào để hoàn; điểm và mã được trả lại nếu đơn bị huỷ.
- Đơn chưa có khoản thanh toán nào thành công.
- Gửi yêu cầu **quá số ngày** cho phép kể từ lúc thanh toán, hoặc số tiền thấp hơn mức hoàn tối thiểu.
- Đơn **đang có yêu cầu chờ xử lý hoặc đã hoàn**: mỗi đơn chỉ có một yêu cầu cùng lúc, hãy chờ kết quả.
- Đã dùng dịch vụ bình thường, không có lỗi thiết bị hay sai sót thanh toán được xác nhận: quản trị viên có thể từ chối.
- Quản trị viên tạm tắt chức năng hoàn tiền thì chưa gửi được yêu cầu mới.

## Được hoàn tối đa bao nhiêu tiền?

- Tối đa bằng **tổng tiền đơn đã thu thành công** trừ phần đã hoàn hoặc đang chờ hoàn của chính đơn đó. Không nhập số tiền thì yêu cầu tính cho toàn bộ phần còn lại.
- Chuyển thừa hoặc chuyển trùng: khoản thừa vẫn được ghi nhận vào đơn nên yêu cầu hoàn được.
- Khoản bồi thường sự cố drone được tính riêng, không trừ vào số này.
- Đơn mới chuyển thiếu mà bạn tự bấm **Hủy đơn**: phần đã chuyển được ghi nhận hoàn. Nếu đơn chuyển thiếu bị tự huỷ vì hết thời gian chờ và không thấy **Chờ hoàn tiền**, hãy gửi yêu cầu ở **Hồ sơ › Hoàn tiền** hoặc liên hệ hỗ trợ.

## Lưu tài khoản nhận hoàn tiền ở đâu?

- Vào **Hồ sơ › Tài khoản nhận hoàn tiền**, chọn ngân hàng, nhập số tài khoản và tên chủ tài khoản (tự viết hoa), bấm **Lưu tài khoản hoàn tiền**. Chỉ cần khai một lần, có thể cập nhật bất kỳ lúc nào.
- Tiền hoàn chỉ chuyển về **tài khoản ngân hàng Việt Nam**; không hoàn về ví trong ứng dụng hay tiền mặt.
- Nên lưu **trước khi huỷ đơn**: yêu cầu hoàn tự động lấy tài khoản đang lưu lúc đó. Nếu lúc huỷ chưa có tài khoản, hãy lưu tài khoản rồi liên hệ hỗ trợ để quản trị viên có thông tin chuyển khoản.

## Gửi yêu cầu hoàn tiền từng bước thế nào?

1. Mở đơn đã thanh toán, bấm **Yêu cầu hoàn tiền**; hoặc vào **Hồ sơ › Hoàn tiền**, tab **Tạo yêu cầu mới**.
2. Chọn đơn đã thanh toán cần hoàn (bấm **Đổi** để chọn đơn khác).
3. Chọn ngân hàng, nhập số tài khoản và tên chủ tài khoản. Tích **Lưu làm tài khoản nhận hoàn tiền mặc định** để lần sau tự điền.
4. Nhập lý do (bắt buộc): bấm lý do có sẵn rồi mô tả thêm.
5. Đính kèm một ảnh minh chứng nếu có: **Chụp ảnh** hoặc **Chọn thư viện**. Nên kèm ảnh biên lai khi bị trừ tiền trùng, ảnh ô tủ khi bị kẹt.
6. Kiểm tra **Số tiền hoàn dự kiến** rồi bấm **Gửi yêu cầu hoàn tiền**. Yêu cầu hiện ở tab **Yêu cầu của tôi** với trạng thái **Chờ xử lý**.

## Yêu cầu hoàn tiền được xử lý ra sao và mất bao lâu?

- Trạng thái yêu cầu: **Chờ xử lý** → **Đã chuyển tiền** hoặc **Bị từ chối**. Xem ở **Hồ sơ › Hoàn tiền**.
- Quản trị viên đối soát rồi **chuyển khoản thủ công** về tài khoản của bạn, kèm mã giao dịch và ảnh biên lai (UNC). Theo quy tắc hiển thị trong ứng dụng, thời gian xử lý là trong vòng 24 giờ làm việc.
- Khi xong, bạn nhận thông báo "Hoàn tiền thành công"; mở yêu cầu để xem ảnh biên lai và mã giao dịch.
- Hoàn đủ số đã thu thì đơn thành **Đã hoàn tiền**. Hoàn một phần (ví dụ chỉ khoản trừ trùng) thì đơn vẫn **Đã thanh toán**.

## Yêu cầu hoàn tiền bị từ chối thì làm gì?

- Bạn nhận thông báo kèm **lý do từ chối**, xem lại trong chi tiết yêu cầu. Đơn trở về **Đã thanh toán**.
- Nếu có thêm bằng chứng, gửi yêu cầu mới (còn trong thời hạn) hoặc liên hệ hỗ trợ ở **Hồ sơ › Liên hệ**.

## Drone làm rơi hoặc hỏng kiện thì được giải quyết thế nào?

- Đây là quy trình riêng: kỹ thuật viên tìm và thu hồi kiện, quản trị viên xác minh rồi gửi **phương án** cho người gửi.
- Phương án có thể là giao lại miễn phí, giao lại kèm bồi thường một phần, chỉ bồi thường, hoặc thoả thuận riêng; có thể kèm hoàn phí giao.
- Người gửi xem phương án trong đơn drone và chọn đồng ý hoặc yêu cầu xem xét lại (nếu chính sách đang cho phép).
- Đồng ý phương án có bồi thường thì khoản tiền được chuyển khoản về tài khoản ngân hàng đã lưu; khoản này có thể cần quản trị viên duyệt trước. Chưa có tài khoản, bạn nhận thông báo nhắc cập nhật.
- Mức bồi thường theo chính sách và điều khoản đang áp dụng, dựa trên giá trị đã khai báo.

## Huỷ đơn hoặc hoàn tiền thì điểm thưởng và mã giảm giá có được trả lại không?

- **Điểm đã dùng để giảm giá**: được trả lại đủ khi đơn bị huỷ hoặc khi đơn được hoàn toàn bộ tiền.
- **Mã giảm giá đã áp**: lượt dùng được trả lại; mã đã lưu trong **Ưu đãi của tôi** quay về dùng được (nếu còn hạn).
- **Điểm đã tích từ đơn hoàn tất** mà sau đó được hoàn tiền: bị thu hồi theo tỉ lệ số tiền hoàn, không trừ quá số điểm bạn đang có. Việc thu hồi này có thể làm giảm tổng điểm xếp hạng.
- Hoàn **một phần** tiền thì điểm và mã đã dùng cho đơn không được trả lại.
