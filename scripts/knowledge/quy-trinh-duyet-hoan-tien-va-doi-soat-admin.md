# Quy trình duyệt hoàn tiền, bồi thường và đối soát cho Quản trị viên

Tài liệu nội bộ dành cho **Quản trị viên (ADMIN)**: duyệt hoàn tiền ở trang **Hoàn tiền** (`/admin/refunds`), chi bồi thường sự cố drone, đối soát giao dịch chuyển khoản ở trang **Thanh toán** (`/admin/payments`) và trao trả đồ ở trang **Đồ lưu kho** (`/admin/storage`).

## Quy trình 4 bước xét duyệt hoàn tiền

Mở **Hoàn tiền** (`/admin/refunds`) › tab **Yêu cầu chờ xử lý**, bấm **Duyệt & CK** ở phiếu cần xử lý.

- **Bước 1 – Kiểm tra thông tin STK**: so khớp ngân hàng, số tài khoản và tên chủ tài khoản với khách của đơn. Phiếu ghi **Chưa có STK** thì chưa chuyển được: chờ khách lưu tài khoản nhận hoàn tiền trong app, rồi mở lại phiếu.
- **Bước 2 – Quét mã VietQR chuyển tiền**: dùng app ngân hàng quét mã trong hộp thoại, số tài khoản, số tiền và nội dung được điền sẵn. Nội dung là `HOANTIEN` + mã đơn (phiếu bồi thường là `BOITHUONG` + mã sự cố). Hệ thống không tự chuyển tiền, admin phải chuyển khoản thật.
- **Bước 3 – Tải ảnh chụp minh chứng**: tải ảnh biên lai / UNC (bắt buộc, JPG/PNG/WebP tối đa 10 MB). Nhập **Mã giao dịch / UNC ngân hàng**; chỉ bắt buộc khi quy tắc «Bắt buộc nhập mã GD ngân hàng khi duyệt» đang bật (mặc định tắt, chỉnh ở Cấu hình nghiệp vụ).
- **Bước 4 – Xác nhận**: bấm **Xác nhận đã chuyển tiền**. Phiếu chuyển `COMPLETED`, khách nhận thông báo "Hoàn tiền thành công".

Không bấm xác nhận khi chưa chuyển tiền: phiếu đã xác nhận thì không quay lại trạng thái chờ được.

## Từ chối yêu cầu hoàn tiền thì đơn và phiếu đổi thế nào

- Bấm **Từ chối** ở phiếu đang chờ, nhập lý do (bắt buộc) rồi **Xác nhận từ chối**. Lý do này được gửi nguyên văn cho khách qua thông báo, nên viết rõ và lịch sự.
- Phiếu chuyển `REJECTED` và không mở lại được. Chỉ phiếu đang chờ (`PENDING`) mới duyệt hoặc từ chối được.
- Trạng thái thanh toán của đơn được tính lại: còn phiếu khác đang chờ thì vẫn `REFUND_PENDING`; đã hoàn đủ số tiền thực thu thì `REFUNDED`; còn lại về `PAID`.
- Sau khi bị từ chối, khách gửi được yêu cầu mới cho đơn nếu vẫn trong thời hạn hoàn tiền.
- Từ chối phiếu bồi thường sự cố drone: khoản bồi thường chuyển sang "chi thất bại"; vào chi tiết sự cố bấm **Thử lại lệnh chuyển khoản bồi thường** để tạo phiếu mới sau khi xử lý xong vướng mắc.

## Phiếu hoàn tiền được tạo ra từ đâu: hệ thống tự tạo hay khách gửi

Có ba nguồn phiếu, tất cả đều chờ admin chuyển khoản, không có tiền nào tự về tài khoản khách:

- **Hệ thống tự tạo khi đơn đã thu tiền bị huỷ**: khách huỷ đơn gửi hàng / thuê ô trước khi bỏ đồ; đơn đã trả tiền nhưng quá hạn bỏ đồ nên bị tự huỷ; đơn drone bị huỷ trước khi bay, quá hạn điều phối, quá hạn chặn bay, khách từ chối phụ phí cân lệch; tiền chuyển khoản về sau khi đơn đã huỷ. Mỗi khoản thu thành công của đơn sinh một phiếu, kèm tài khoản ngân hàng khách đã lưu (nếu có).
- **Khách gửi yêu cầu trong app**: chỉ chủ đơn; trong thời hạn tính từ lúc thanh toán (mặc định 7 ngày); số tiền từ mức tối thiểu (mặc định 1.000 đ) tới phần đã thu mà chưa hoàn; mỗi đơn chỉ một yêu cầu đang chờ hoặc đã hoàn. Các mức này chỉnh ở Cấu hình nghiệp vụ › **Thanh toán** › «Hoàn tiền & khiếu nại».
- **Sự cố rơi kiện drone**: phiếu bồi thường sinh sau khi khách đồng ý phương án.

Nếu lúc huỷ đơn hệ thống không tạo được phiếu, đơn giữ `PAID` và **Lịch sử trạng thái** của đơn ghi "Chưa tạo được yêu cầu hoàn tiền — cần admin xử lý tay".

## Admin tự huỷ đơn có tự hoàn tiền cho khách không

- **Không.** Khi admin đổi tay trạng thái đơn sang **Đã huỷ** ở trang chi tiết đơn, hệ thống huỷ mã mở ô, nhả ô, trả lại mã giảm giá và điểm đã dùng nhưng **không tạo phiếu hoàn tiền**.
- Nếu đơn đã thu tiền, báo khách vào app gửi **Yêu cầu hoàn tiền** cho đơn đó (còn trong thời hạn), rồi duyệt ở trang **Hoàn tiền**.
- Khác với khách tự huỷ hoặc hệ thống tự huỷ: hai trường hợp này hệ thống tự tạo phiếu hoàn.
- Với đơn drone đang bị chặn hoặc không giao được, dùng **Xác nhận giao không hoàn tất** ở trang **Hành trình drone** thay vì đổi tay: thao tác này tự mở hoàn tiền, nhả ô, nhả drone và báo người gửi / người nhận.

## Tình huống 1: tủ lỗi không mở được ô thì hoàn bao nhiêu

- **Mức hoàn**: tới 100 % cước phí đơn.
- **Điều kiện**: khách không mở được ô để cất hoặc lấy đồ do kẹt cửa, hỏng chốt, mất nguồn / mạng; KTV xác nhận lỗi hoặc mất điện kéo dài trên 30 phút; không có ô trống cùng cỡ để chuyển.
- **Đối chiếu**: phiếu sự cố `RPT-…` của ô trong trang **Bảo trì & sự cố tủ**, và **Nhật ký mở tủ & IoT** ở tab **Nhật ký** của tủ (lệnh mở thất bại, mất kết nối). Đúng mã đơn, đúng số ô.
- Khách báo hỏng khi đồ đang trong ô: phí quá giờ đã tự dừng từ lúc báo, xử lý xong hạn lấy đồ được cộng bù. Trường hợp này thường không cần hoàn cước nếu khách vẫn lấy được đồ.
- Nhật ký cho thấy ô mở bình thường thì từ chối và ghi rõ thời điểm mở trong lý do.

## Tình huống 2: giao drone không thành hoặc rơi kiện thì hoàn bao nhiêu

- **Đơn bị huỷ / không giao được** (thời tiết, trạm dừng, drone lỗi, không có KTV nhận, quá hạn phóng, khách từ chối phụ phí): hoàn 100 % phần đã thu. Phiếu do hệ thống tự tạo, lý do trên phiếu nêu vì sao đơn đóng.
- **Đối chiếu**: trang **Hành trình drone** của đơn — chặng cuối, lý do đóng, thời tiết và lịch sử chặn bay.
- **Rơi kiện / hư hỏng**: không xử lý như hoàn tiền thường. Bồi thường đi qua **Sự cố rơi kiện** (`/admin/drone-incidents`): xác minh thu hồi, gửi phương án, khách đồng ý rồi mới sinh phiếu có nhãn đỏ **Bồi thường sự cố**.
- Phí giao chỉ được hoàn khi phương án có chọn hoàn phí giao **và** có tiền bồi thường lớn hơn 0; khi đó phí giao là một phiếu hoàn riêng.
- Kiện đã rời tay người gửi mà đơn đóng: kiểm tra mục **Kiện chờ trả người gửi** và bấm **Xác nhận đã trả kiện** khi trả xong.

## Tình huống 3 và 4: khách huỷ trước khi dùng, hoặc bị trừ tiền hai lần

- **Khách huỷ hợp lệ trước khi sử dụng**: hoàn 100 % khoản thực thu. Kiểm tra **Lịch sử trạng thái** của đơn: chưa có lần mở ô để bỏ đồ, ô vẫn trống, còn trong thời hạn (mặc định 7 ngày kể từ lúc thanh toán).
- **Trừ tiền hai lần cho cùng đơn**: hoàn đúng khoản bị trừ thừa, giữ lại khoản thanh toán chính thức. Vào chi tiết đơn › **Các lần thanh toán** (Lần 1, Lần 2…) so **mã giao dịch ngân hàng** và số tiền; hai lần `COMPLETED` cùng số tiền là trùng.
- Phần dư do chuyển thừa một lần cũng xử lý như vậy: hoàn phần vượt tổng đơn.
- Sau khi hoàn một phần, đơn giữ **PAID** vì vẫn đã trả cho dịch vụ hợp lệ.
- Tab **Quy tắc & Hướng dẫn đối chiếu** còn một tình huống về dịch vụ giặt ủi: đó là nội dung cũ, Lock.R không có dịch vụ này nên bỏ qua.

## Hoàn toàn phần và hoàn một phần khác nhau thế nào

- **Hoàn toàn phần**: tổng các phiếu hoàn đã xong bằng (hoặc hơn) số tiền đã thu của đơn ⇒ đơn chuyển **REFUNDED** và hệ thống trả lại lượt mã giảm giá, điểm khách đã dùng cho đơn.
- **Hoàn một phần**: tổng đã hoàn nhỏ hơn số đã thu ⇒ đơn giữ **PAID**.
- Còn phiếu nào đang chờ ⇒ đơn hiện **REFUND_PENDING** dù đã có phiếu khác hoàn xong.
- Phiếu **bồi thường sự cố** không tính vào hoàn tiền của đơn: chi bồi thường xong đơn không đổi sang "Đã hoàn tiền".
- Số hoàn tối đa của đơn = tổng đã thu trừ phần đã hoàn và phần đang chờ hoàn. Một đơn đã có phiếu hoàn xong hoặc đang chờ thì khách không gửi thêm yêu cầu thứ hai cho đơn đó được.

## Hoàn tiền thì điểm thưởng và mã giảm giá của khách thay đổi thế nào

- **Điểm đã tích từ đơn**: thu hồi theo tỉ lệ tiền đã hoàn trên tiền đã thu (làm tròn). Ví dụ đơn tích 2.000 điểm, hoàn 50 % ⇒ thu hồi 1.000 điểm. Không trừ quá số dư hiện có. Giao dịch ghi loại **Thu hồi điểm đơn hoàn tiền** và làm giảm cả tổng điểm đã tích, nên khách có thể xuống hạng.
- **Điểm khách đã dùng để giảm giá đơn**: trả lại khi đơn bị huỷ hoặc đã hoàn đủ tiền. Loyalty lỗi tạm thời thì hệ thống tự thử lại mỗi 10 phút.
- **Mã giảm giá / voucher**: trả lại lượt khi đơn huỷ hoặc hoàn đủ.
- Tiền bồi thường sự cố drone không làm thu hồi điểm.

## Tiền về sau khi đơn đã huỷ thì xử lý thế nào

- Khách chuyển khoản muộn, tiền tới khi đơn đã **CANCELED**: hệ thống ghi nhận giao dịch thành công rồi vài giây sau tự tạo phiếu hoàn cho khoản đó, đơn sang **REFUND_PENDING**. Đơn không được mở lại.
- Admin chỉ cần duyệt và chuyển tiền ở trang **Hoàn tiền** như phiếu thường. Khách nhận thông báo "Đã ghi nhận yêu cầu hoàn tiền".
- Không thấy phiếu sau vài phút: mở chi tiết đơn, xem **Lịch sử trạng thái** có dòng "Chưa tạo được yêu cầu hoàn…" hay không. Nếu có, hướng dẫn khách gửi **Yêu cầu hoàn tiền** trong app.

## Khách chuyển thiếu, chuyển thừa hoặc sai nội dung chuyển khoản

- **Chuyển thiếu**: hệ thống ghi đúng số đã nhận, mô tả giao dịch có dòng "Chuyển thiếu: nhận … / cần …". Đơn vẫn **UNPAID** cho tới khi tổng các lần thu đủ. Khách mở lại màn thanh toán sẽ thấy đúng phần còn thiếu để chuyển thêm.
- **Chuyển thừa hoặc chuyển hai lần**: đơn đủ tiền thì **PAID**; khoản vượt tổng đơn cần admin hoàn cho khách.
- **Nội dung chuyển khoản bị đổi** nên hệ thống không nhận ra đơn: đơn không tự cập nhật. Đối chiếu sao kê, rồi ở **Thanh toán** mở giao dịch **Chờ thanh toán** của đúng đơn, bấm **Chọn trạng thái** › thành công › **Lưu trạng thái**. Chỉ làm khi đã thấy tiền thật trong sao kê đúng số tiền.
- Giao dịch đã thành công hoặc đã hoàn thì khoá, không đổi tay được; trả tiền cho khách phải qua **Hoàn tiền**.
- Tiền ra khỏi tài khoản nhận (ví dụ chính lần admin chuyển hoàn) không bị tính nhầm là khách trả.

## Đơn gia hạn chưa thanh toán: vì sao hạn thuê chưa đổi

- Gia hạn **thuê ô** và gia hạn **giữ hàng gửi** của đơn đã thanh toán đều ở trạng thái chờ: hạn mới **chỉ áp dụng sau khi tiền về**. Chi tiết đơn hiện "Đang chờ thanh toán gia hạn +… giờ (…)", đơn tạm **UNPAID**, số còn phải thu là phần gia hạn (cộng phí quá giờ nếu có).
- Chưa trả lần gia hạn trước thì khách không gia hạn tiếp được.
- Khoản gia hạn chưa trả tự bỏ khi đơn hoàn tất, huỷ hoặc chuyển kho.
- Đơn chưa trả đồng nào, hoặc phần gia hạn không phát sinh tiền (đã chạm giá ngày), thì giờ được cộng ngay.
- Khách phản ánh "đã gia hạn mà ô vẫn hết hạn": kiểm tra khoản gia hạn đã có giao dịch thành công chưa trước khi trả lời.

## Duyệt bồi thường sự cố rơi kiện drone và phiếu chi bồi thường

1. KTV (tủ hoặc drone) được giao tìm kiện nộp kết quả; admin bấm **Duyệt xác minh kết quả tìm hàng của KTV**. Tìm thấy kiện thì xác nhận kiện đã về trạm / hub trước khi đề xuất giao lại.
2. Admin gửi phương án: **Giao lại miễn phí**, **Giao lại kiện + Bồi thường một phần**, **Chỉ bồi thường**, hoặc **Thoả thuận phương án riêng** (bắt buộc ghi nội dung thoả thuận). Vượt mức gợi ý phải nhập lý do.
3. Chỉ **người gửi** phản hồi được: đồng ý hoặc yêu cầu xem xét lại. Yêu cầu xem xét lại ⇒ admin gửi phiên bản mới.
4. Khách đồng ý và quy tắc «Bắt buộc duyệt bồi thường» đang bật (mặc định bật) ⇒ admin bấm **Phê duyệt phiếu hoàn tiền bồi thường** ở chi tiết sự cố. Khi đó phiếu chi (mã bắt đầu `RF-CMP-`, nhãn **Bồi thường sự cố**) xuất hiện ở trang **Hoàn tiền**.
5. Chuyển khoản và xác nhận như phiếu thường. Xác nhận xong sự cố ghi đã chi; mọi phần xong thì sự cố tự **Đã giải quyết**.

Khách chưa lưu tài khoản ngân hàng thì nhận thông báo nhắc cập nhật.

## Trao trả đồ lưu kho tại quầy: khách tới nhận thì xác minh những gì?

Cách hỏi khác: "khách tới quầy nhận đồ lưu kho cần kiểm tra gì", "xác minh người nhận đồ trong kho", "trao trả đồ quá hạn tại quầy".

Đơn **EXPIRED** (đồ đã dời về kho) chỉ đóng được ở trang **Đồ lưu kho** (`/admin/storage`), không đổi tay ở trang đơn. Bấm **Trao trả** ở dòng của kiện:

- **Ai tới nhận đồ?** Chọn **Người nhận** hoặc **Khách gửi**: hỏi họ đọc **4 số cuối điện thoại**, phải khớp số trên đơn. Chọn **Người khác**: bắt buộc họ tên, số điện thoại và lý do ở ghi chú.
- **Phí quá hạn**: còn nợ thì thu đủ, chọn **Tiền mặt** hoặc **Chuyển khoản** rồi tích **Tôi đã thu đủ …**. Khách vừa trả trong app thì bấm **Khách vừa trả trong app? Kiểm tra lại**.
- **Ảnh xác minh** bắt buộc: chụp người nhận cầm kiện, thấy rõ mặt và kiện.
- Bấm **Đã trao trả**: đơn chuyển **Hoàn tất**, không hoàn tác. Biên bản (ai trao, trao cho ai, đã thu bao nhiêu, ảnh) xem lại ở chi tiết đơn.

Số tiền thu tại quầy chỉ được ghi trên biên bản, không tạo giao dịch ở trang Thanh toán nên không cộng vào báo cáo doanh thu.

## Đơn nào bị chuyển vào kho và khi nào

- Đơn **gửi hàng** và hàng **drone** đã ở ô nhận: quá hạn lấy hơn số giờ ở quy tắc «Nhả ô quá hạn sau» (mặc định 72 giờ, 0 = không tự chuyển) thì tự dời vào kho: chốt phí quá hạn, thu hồi mã, nhả ô, báo khách.
- Đơn **thuê ô**: mặc định **không** tự dời vào kho — đồ ở lại tủ và tiếp tục tính phí quá giờ. Chỉ tự dời khi bật quy tắc «Tự động dời hàng thuê tủ về kho khi quá hạn».
- Đơn có ô đang gặp sự cố chờ KTV thì không bị dời và không tính phí quá giờ.
- Admin dời tay được: chi tiết đơn › **Cập nhật trạng thái** › quá hạn. Nhớ phải có người lấy đồ ra khỏi ô thật ở tủ và mang về kho.
- Hệ thống chỉ ghi nhận việc dời; người vận hành phải thu gom đồ thật.

## Đọc doanh thu sau hoàn tiền và cấu hình liên quan

- Trang **Doanh thu** (`/admin/revenue`) tách **Doanh thu trong kỳ** (mọi khoản thu thành công), **Tiền hoàn** (phiếu đã hoàn xong, tính theo ngày xử lý) và **Thực thu sau hoàn**. Đơn bị huỷ nhưng chưa hoàn vẫn được tính là doanh thu.
- Phiếu từ chối và phiếu đang chờ không làm giảm doanh thu.
- Quy tắc liên quan ở Cấu hình nghiệp vụ › **Thanh toán** › «Hoàn tiền & khiếu nại»: bật/tắt hoàn tiền, số tiền tối thiểu, thời hạn, danh sách lý do, bắt buộc mã giao dịch.
- Nhóm «Giả lập thanh toán» phải tắt khi vận hành thật: giao dịch giả lập (mô tả bắt đầu "[Giả lập]") được tính như tiền thật trong doanh thu, điểm và hoàn tiền.
