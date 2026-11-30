# Báo cáo doanh thu, thanh toán, khuyến mãi và điểm thưởng cho Quản trị viên

Tài liệu nội bộ cho **Quản trị viên (ADMIN)**: ý nghĩa từng con số trên trang **Doanh thu**, **Thanh toán**, **Tổng quan**; cách tạo khuyến mãi, voucher đổi điểm và điều chỉnh điểm thưởng.

## Doanh thu của Lock.R được tính như thế nào

- **Doanh thu trong kỳ** = tổng các khoản thu **thành công** của đơn thật trong kỳ, tính theo **ngày thu tiền** (giờ Việt Nam), không theo ngày tạo đơn.
- Tính mọi khoản đã thu, kể cả đơn sau đó bị huỷ mà chưa hoàn tiền.
- **Tiền hoàn** = phiếu hoàn đã xong, tính theo **ngày xử lý** phiếu.
- **Thực thu sau hoàn** = doanh thu trừ tiền hoàn; có thể âm trong một ngày.
- Đơn 0 đ (voucher, điểm, đơn giao lại) không tạo doanh thu. Tiền thu phí quá hạn **tại quầy** khi trao trả đồ lưu kho không tạo giao dịch nên không nằm trong báo cáo.
- Giao dịch **giả lập** khi đang bật giả lập thanh toán được tính như tiền thật: khi đối soát hãy loại các giao dịch có mô tả "[Giả lập]".
- Trang báo lỗi thay vì hiện số 0 khi dịch vụ thanh toán không phản hồi: bấm tải lại, đừng ghi nhận là doanh thu bằng 0.

## Ý nghĩa từng thẻ ở trang Doanh thu

- **Doanh thu trong kỳ**, **Thực thu sau hoàn**, **Tiền hoàn**: như định nghĩa doanh thu.
- **Giá trị đơn trung bình** = doanh thu chia số đơn có thu tiền.
- **Đơn tạo mới** = đơn tạo trong kỳ, mọi trạng thái (kèm số hoàn thành và huỷ).
- **Đơn có thu tiền** = số đơn khác nhau có ít nhất một lần thu trong kỳ. Đơn tạo tháng trước nhưng trả tiền tháng này vẫn tính ở đây.
- % thay đổi so với kỳ liền trước cùng số ngày; không có số liệu kỳ trước thì không hiện %.
- **Hôm nay / Tuần này / Tháng này** không phụ thuộc khoảng ngày đang chọn.
- Khoảng ngày tối đa 366 ngày. Bấm thẻ để xem đúng từng khoản tạo nên con số (**Doanh thu – từng khoản**).

## Đọc doanh thu theo dịch vụ, phương thức, tủ, cửa hàng và khách hàng

- **Theo dịch vụ**: gửi hàng, thuê ô, giao bằng drone; **phí quá hạn** tách dòng riêng để không tính hai lần. Cộng các dòng bằng tổng doanh thu. Tiền hoàn luôn quy về loại đơn, không quy về dòng phí quá hạn.
- **Theo phương thức**: hoàn tiền quy về phương thức của giao dịch bị hoàn. Phương thức cũ (ví, MoMo, VNPay) chỉ còn ở dữ liệu trước đây.
- **Theo tủ**: gồm cả tủ chưa có doanh thu; **Doanh thu / ô** chia cho mọi ô, kể cả ô ngừng hoạt động.
- **Theo cửa hàng**: có dòng **Chưa gán cửa hàng** nếu đơn không thuộc địa điểm nào.
- **Theo khách hàng**: tính cho người **tạo đơn**. Khách có mặt nếu tạo đơn hoặc có lần trả tiền trong kỳ, nên số đơn mới có thể bằng 0 mà vẫn có tiền.
- **Xem đơn** mở danh sách đơn phía sau; **Mở trang Đơn hàng / Thanh toán** để lọc tiếp.

## Vì sao số ở trang Thanh toán khác trang Doanh thu

- **Thanh toán** (`/admin/payments`) lọc theo **giờ tạo giao dịch**; **Doanh thu** theo **giờ thu tiền**. Giao dịch tạo 23:59 mà tiền về sau nửa đêm nằm ở hai ngày khác nhau.
- **Tổng giao dịch** gồm cả chờ thanh toán và thất bại; **Tỉ lệ thành công** = số giao dịch thành công chia tổng số.
- **Thực thu theo đơn** = thu theo đơn trừ hoàn tiền trong kỳ.
- Hoàn tiền ở bảng phiếu hoàn lọc theo **giờ yêu cầu**, còn thẻ Doanh thu tính theo **giờ xử lý**.
- Muốn khớp tuyệt đối với thẻ Doanh thu, bấm vào thẻ để xem danh sách khoản, đừng cộng tay từ bảng giao dịch.
- Cuối ngày đối soát: so số thành công của SePay với sao kê; lệch thì tìm giao dịch **Chờ thanh toán** có tiền trong sao kê.

## Số liệu ở trang Tổng quan

- Doanh thu ở **Tổng quan** là tiền thực thu tháng này và hôm nay; **Xu hướng theo tháng** vẽ số đơn tạo (cột) và thực thu (đường) theo năm chọn (năm nay và 2 năm trước).
- **Khung giờ cao điểm**: đơn tạo theo giờ, 30 ngày gần nhất. **Tăng trưởng khách hàng mới**: 12 tháng.
- **Tỷ lệ lấp đầy Kiosk**: ô khả dụng / đang dùng / tổng. Ô hỏng và tạm ngưng không phải ô khả dụng.
- **Đơn chờ xử lý** mở danh sách đơn cần theo dõi; bấm mọi con số để xem danh sách đứng sau.
- Muốn báo cáo cho ban quản lý, dùng trang **Doanh thu** (định nghĩa rõ, xem được từng khoản) thay vì chụp Tổng quan.

## Trạng thái giao dịch và khi nào được đổi tay

- **Chờ thanh toán**: đã tạo mã VietQR, chưa nhận tiền. **Thành công**: đã nhận tiền. **Thất bại**: lỗi hoặc bị đánh dấu thất bại.
- Đổi tay chỉ với giao dịch còn mở: **Chọn trạng thái** › **Lưu trạng thái**. Đổi sang thành công thì đơn được ghi nhận thanh toán như khi ngân hàng báo: chỉ làm khi đã thấy tiền trong sao kê.
- Giao dịch đã thành công, thất bại hoặc hoàn tiền thì khoá; trả tiền cho khách xử lý ở **Hoàn tiền**.
- Số tiền ghi nhận là số **thực nhận**: chuyển thiếu có ghi chú "Chuyển thiếu", đơn chỉ thành **PAID** khi tổng các lần thu đủ.
- Phương thức mặc định chỉ có chuyển khoản VietQR (SePay). Bật tiền mặt tại quầy ở Cấu hình nghiệp vụ › **Thanh toán** nếu cần.

## Tạo một mã khuyến mãi

- **Khuyến mãi** (`/admin/promotions`) › **Tạo khuyến mãi**. Mã 3–20 ký tự, chỉ A-Z, 0-9, _; tên, ngày bắt đầu và kết thúc bắt buộc.
- **Áp dụng tại**: **Toàn hệ thống** hoặc một tủ. Mã theo tủ chỉ dùng cho đơn tại tủ đó (đơn drone tính theo tủ gửi).
- **Phần trăm** (tối đa 100 %, nên đặt **Giảm tối đa**) hoặc **Số tiền cố định**. Tiền giảm không vượt giá trị đơn.
- **Đơn tối thiểu**, **Tổng lượt dùng**, **Mỗi người dùng**: để trống là không giới hạn.
- **Kích hoạt ngay** tắt thì tạo trước, bật sau. Sửa mã đã tạo mới có ô **Ảnh khuyến mãi** (lưu ngay).
- Một đơn mặc định dùng 1 mã (quy tắc «Số mã giảm giá tối đa mỗi đơn»; 0 = tạm ngưng mọi mã). Cho dùng nhiều mã thì mọi mã trên đơn phải bật **Cho phép kết hợp với KM khác**.

## Vì sao khách báo mã giảm giá không dùng được

- Mã **sắp diễn ra**, **hết hạn**, **vô hiệu** hoặc **hết lượt** (đạt tổng lượt dùng).
- Khách đã dùng hết số lần **Mỗi người dùng**.
- Đơn chưa đạt **Đơn tối thiểu** (tính trên giá gốc của đơn).
- Mã gắn với tủ khác: thông báo nêu tên tủ áp dụng.
- Voucher đổi điểm mà khách chưa đổi, hoặc đã dùng rồi: thông báo "chỉ dùng được sau khi đổi … điểm".
- Đơn đã có một mã khác và hệ thống chỉ cho 1 mã, hoặc một trong các mã không cho dùng kèm.
- Hệ thống đang tạm ngưng mã (quy tắc số mã mỗi đơn = 0).
- Đơn huỷ hoặc hoàn đủ tiền thì lượt dùng và voucher được trả lại, khách dùng lại được nếu mã còn hạn.

## Ngưng, sửa hoặc xoá mã khuyến mãi

- **Ngưng áp dụng**: khách không dùng được nữa; đơn đã áp mã giữ nguyên mức giảm. **Áp dụng lại** để mở.
- Sửa mã có hiệu lực cho đơn tạo **sau khi lưu**; đơn cũ không đổi.
- **Xoá** chỉ khi mã chưa có lượt dùng và chưa khách nào lưu (bắt buộc lý do). Đã có lịch sử thì hệ thống từ chối và gợi ý ngưng áp dụng, để giữ lịch sử giảm giá.
- Đổi mã từ toàn hệ thống sang một tủ: khách đã lưu mã vẫn thấy nhưng chỉ dùng được ở tủ đó.
- Trước chiến dịch: kiểm tra ngày giờ, đơn tối thiểu, mức giảm tối đa và tự áp thử bằng một đơn nhỏ.

## Tạo voucher đổi bằng điểm

- Ở biểu mẫu khuyến mãi nhập **Đổi bằng điểm** (số điểm > 0). Mã trở thành voucher: **không hiện ở trang Ưu đãi**, khách đổi trong **Ưu đãi của tôi** › tab đổi điểm, chỉ người đã đổi mới dùng được.
- 1 điểm = 1 đ khi quy đổi: đặt số điểm tương xứng với giá trị giảm.
- Mỗi khách giữ tối đa một voucher mỗi loại chưa dùng; dùng xong mới đổi tiếp. Muốn cho đổi nhiều lần thì để trống **Mỗi người dùng**.
- Không đủ điểm thì không đổi được; lỗi giữa chừng thì hệ thống tự hoàn điểm.
- Đơn dùng voucher bị huỷ: voucher trở lại ví khách.

## Khách tích và dùng điểm thưởng ra sao

- **Tích**: đơn **hoàn tất** và đã thu tiền được cộng 1 điểm cho mỗi 10 đ đã trả (mặc định, làm tròn xuống). Đơn 0 đ, đơn huỷ không cộng. Mỗi đơn cộng một lần.
- **Dùng**: 1 điểm giảm 1 đ, tối đa 50 % số tiền đơn sau mã giảm giá, mỗi lần từ 1.000 điểm (mặc định, chỉnh ở Cấu hình nghiệp vụ › **Khách hàng thân thiết**). Huỷ đơn hợp lệ thì trả lại điểm đã dùng.
- **Hạng** xét theo **tổng điểm đã tích** (Bạc 50.000, Vàng 200.000, Bạch kim 500.000 mặc định): dùng điểm không tụt hạng, nhưng **thu hồi điểm do hoàn tiền** hoặc **điều chỉnh trừ tay** làm giảm tổng điểm đã tích nên có thể tụt.
- Đổi quy tắc tích điểm chỉ áp dụng cho đơn hoàn tất sau khi lưu.

## Điều chỉnh điểm cho một khách

- Hồ sơ người dùng › tab **Điểm thưởng** › nhập **Số điểm**, chọn **Cộng điểm** hoặc **Trừ điểm** › **Xác nhận điều chỉnh**.
- Không trừ quá số điểm đang có. Giao dịch ghi loại **Điều chỉnh**, **tính vào tổng điểm đã tích** nên hạng tự xếp lại; khách nhận thông báo số điểm và số dư mới.
- Khách chưa có tài khoản điểm thì tài khoản được tạo ở lần điều chỉnh đầu.
- Các loại tích từ đơn, dùng cho đơn, đổi voucher chỉ hệ thống ghi được.
- Nên ghi lý do ở nơi theo dõi nội bộ: hộp thoại không có ô lý do.

## Đọc trang Tích điểm

- **Điểm đang lưu hành** = tổng điểm khách đang giữ; là khoản giảm giá có thể phải trả trong tương lai.
- **Điểm cộng / trừ trong kỳ** lấy theo khoảng ngày; bấm thẻ để xem **Nguồn gốc số điểm**.
- Nguồn giao dịch: Tích từ đơn, Dùng cho đơn, Hoàn điểm đơn huỷ, Thu hồi điểm đơn hoàn tiền, Đổi điểm lấy voucher, Hoàn điểm đổi voucher, Điều chỉnh.
- **Điểm TB** và **trung vị** mỗi thành viên lệch nhau nhiều nghĩa là một số ít khách giữ phần lớn điểm.
- Dòng **Tổng điểm đã dùng** tăng bất thường: xem bảng "Theo thành viên" (tối đa 20 người nhiều nhất).
