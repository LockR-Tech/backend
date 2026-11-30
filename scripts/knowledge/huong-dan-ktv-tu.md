# Quy trình vận hành và bảo trì tủ cho kỹ thuật viên

## KTV tủ làm những việc gì trên ứng dụng?

Tài liệu dành cho kỹ thuật viên tủ (KTV tủ) và quản trị viên. Trang KTV tủ trên app có sáu tab: **Kiểm tra tủ**, **Sự cố**, **Việc của tôi**, **Định kỳ**, **Thiết bị IoT** và **Thu hồi kiện**; nút **Lắp đặt tủ** ở đầu trang.

- **Kiểm tra tủ**: xem sơ đồ ô, cảm biến cửa, bãi đáp drone; báo hỏng, ngưng dùng, vệ sinh, mở khẩn cấp.
- **Sự cố**: mọi phiếu sự cố Kiosk, cảnh báo cửa mở, ô đang lỗi; bấm **Nhận việc** để nhận phiếu.
- **Việc của tôi**: phiếu bạn đang xử lý, mức SLA và đánh giá của khách.
- **Định kỳ**: lịch kiểm tra và phiếu bảo trì 1 lần của trạm.
- **Thiết bị IoT**: bộ điều khiển của các tủ bạn phụ trách.
- **Thu hồi kiện**: nhiệm vụ tìm kiện khi drone rơi hàng.

## Vào ca, hết ca và vị trí GPS hoạt động ra sao?

- Bấm **Vào ca** trên thẻ ca làm khi bắt đầu làm; app xin quyền vị trí để điều phối việc gần bạn. Bấm **Hết ca** khi nghỉ: ngừng nhận sự cố mới và tắt định vị.
- **Ngoài ca thì không nhận được phiếu**: app báo "Kỹ thuật viên đang ngoài ca trực. Vui lòng bật Vào ca trước khi nhận việc."
- Phiếu mới và thông báo phiếu chờ nhận chỉ gửi cho KTV **đang trong ca**.
- Nút cập nhật GPS gửi lại vị trí hiện tại. Vị trí dùng để chọn người gần nhất khi có kiện drone rơi; vị trí cũ quá 60 phút (mặc định, admin chỉnh được) không được xét.
- Hệ thống chỉ đọc vị trí khi bạn trong ca. Giờ vào ca, hết ca và toạ độ lúc đó được ghi nhật ký.
- Đăng xuất cũng kết thúc ca.

## Phiếu sự cố được chuyển tới KTV nào?

- Admin phân công một KTV phụ trách cho từng tủ (chi tiết tủ, tab **Phụ trách & vị trí**).
- Phiếu mới của tủ được định tuyến riêng cho KTV phụ trách **nếu người đó đang trong ca**. Phiếu đã định tuyến riêng thì KTV khác không nhận được.
- Tủ chưa có KTV phụ trách, hoặc người phụ trách đang ngoài ca: phiếu báo cho mọi KTV tủ đang trong ca, ai nhận trước thì làm.
- Phiếu do chính KTV tạo được giao luôn cho người tạo, ở trạng thái đang xử lý. Admin cũng có thể giao thẳng phiếu cho một KTV.
- Đổi KTV phụ trách: phiếu đang chờ chưa ai nhận chuyển sang người mới (nếu người mới đang trong ca). Phiếu đã có người nhận giữ nguyên.

## Vì sao tủ không nhận đơn mới dù không hỏng?

Tủ chỉ nhận đơn mới khi đang hoạt động **và** có KTV phụ trách. Ba lý do tủ tạm ngưng nhận đơn:

- Tủ **đang lắp đặt**.
- Tủ **đang bảo trì** hoặc ngưng hoạt động.
- Tủ **chưa có KTV phụ trách**: admin cần phân công thì tủ mới mở lại cho khách đặt.

Việc tạm ngưng chỉ chặn đơn mới (gửi hàng, thuê ô, nhận hàng drone). Đơn đang có hàng trong tủ vẫn lấy bình thường.

## Phiếu sự cố khác phiếu bảo trì thế nào?

- **Phiếu sự cố** (mã `RPT-…`): có lỗi thật cần sửa. Sinh ra khi khách báo ô hỏng, KTV hoặc admin báo sự cố, tủ tự báo mở ô thất bại do kẹt hoặc lỗi khoá, hoặc một lần kiểm tra có mục **Không đạt**. Có hạn SLA.
- **Phiếu / lịch bảo trì**: kiểm tra phòng ngừa theo checklist. Gồm **định kỳ** (lặp theo chu kỳ từ 1 ngày) và **bảo trì 1 lần** (đột xuất).
- Bấm **Bảo trì tủ** tạo phiếu bảo trì 1 lần, **không** tạo phiếu sự cố. Bấm **Báo sự cố cả tủ** tạo phiếu sự cố.

## Ô "Chờ KTV kiểm tra" khác ô "Hỏng" thế nào?

- **Chờ KTV kiểm tra** (`PENDING_CHECK`): khách báo, chưa ai xác nhận. Ô không cấp cho đơn mới, nhưng **chủ đồ vẫn mở ô được**. Người báo là chủ đơn hoặc người nhận thì phí quá giờ tạm dừng từ lúc báo; người khác báo thì chờ KTV xác nhận.
- **Hỏng** (`FAULT`): KTV, admin hoặc chính tủ đã xác nhận lỗi. Ô khoá, đơn có đồ bên trong **không mở được bằng mã** cho tới khi KTV xử lý; phí quá giờ cũng tạm dừng.
- Quá 24 giờ (mặc định, admin chỉnh được) chưa ai kiểm tra thì ô chờ kiểm tra **tự trở lại hoạt động**, phiếu vẫn mở để KTV xử lý.
- Trên sơ đồ ô, chọn ô rồi bấm **Xác nhận ô hỏng (khoá ô)** để chuyển sang Hỏng.
- Báo thêm về ô đang có phiếu mở thì được **gộp** vào phiếu đó (thêm ghi chú và ảnh), không tạo phiếu trùng.

## Nhận phiếu sự cố như thế nào?

- Vào tab **Sự cố**, phiếu chờ nhận có mã RPT, nhãn "MỚI", đồng hồ SLA, tủ / ô và số ảnh. Bấm **Nhận việc** (hoặc **Nhận việc ngay** trong hồ sơ phiếu): phiếu từ `OPEN` sang `IN_PROGRESS`.
- Lọc **Tủ tôi phụ trách** để chỉ xem phiếu định tuyến cho bạn và ô lỗi ở tủ của bạn.
- Người báo được thông báo phiếu đang được xử lý.
- Phiếu do KTV khác giữ thì bạn chỉ xem được, không hoàn tất thay.

## Vì sao tôi không nhận thêm được phiếu mới?

- **Đang ngoài ca**: bấm **Vào ca** trước.
- **Đang giữ từ 3 phiếu trễ hạn SLA** trở lên (mặc định, admin chỉnh được): xử lý dứt điểm các phiếu trễ rồi nhận tiếp. Chỉ phiếu đang xử lý và đã quá hạn mới tính.
- **Phiếu đã định tuyến riêng** cho KTV phụ trách thiết bị.
- **Phiếu không còn chờ nhận**: người khác vừa nhận hoặc phiếu đã đóng.

## Các bước xử lý một phiếu sự cố tại tủ

1. Nhận phiếu, bấm **Chỉ đường tới tủ**.
2. Tới nơi, chụp hiện trạng: nút **Nghiệm thu** trên thẻ phiếu mở bảng **Xác nhận hiện trường** (cần ít nhất 1 ảnh).
3. Mở hồ sơ phiếu, bấm **Kiểm tra ô & Khóa sự cố tại Kiosk**: chọn ô, xem ô có đồ của khách không, chọn phương án và khoá ô hay không.
4. Ghi từng bước bằng **Thêm bước xử lý / ghi chú nhanh...**, kèm ảnh.
5. Sửa xong, bấm **Nghiệm thu & Hoàn tất xử lý**: thêm ảnh sau khi sửa, ghi chú kỹ thuật, có thể bật mở thử ô.
6. Bấm xác nhận để đóng phiếu. Ô, bãi đáp hoặc tủ trở lại hoạt động; người báo được thông báo và có thể đánh giá bạn.

## Ô hỏng đang có đồ của khách thì xử lý thế nào?

Trong bảng kiểm tra ô, app tự tra đơn và báo ô có đồ hay không. Có đồ thì chọn một phương án:

- **Điều chuyển sang ô trống mới (Khuyến nghị)**: dọn đồ sang ô trống khác cùng Kiosk.
- **Khách hàng có mặt - Bàn giao trực tiếp**: trao đồ tận tay khách tại tủ.
- **Kiosk hết ô trống - Niêm phong đưa về Hub**: bắt buộc nhập mã Seal in trên túi niêm phong; mã mở ô của khách hết hiệu lực và khách được báo.
- **Kiểm tra & Xử lý tại chỗ**: sửa được ngay, giữ nguyên đồ trong ô.
- **Xác nhận lỗi phần cứng & Khóa ô bảo trì (FAULT)**: cần linh kiện hoặc sửa sâu.

Cần xem bên trong thì dùng **Mở khẩn cấp** ngay trong bảng này. Mọi phương án đều ghi vào nhật ký phiếu kèm ảnh.

## Điều chuyển đồ của khách sang ô khác làm sao?

- Chọn **Điều chuyển sang ô trống mới**, chọn ô đích đang trống cùng tủ. Ô đích không được là ô drone nếu ô cũ không phải ô drone.
- Hệ thống đổi đơn sang ô mới, cấp **mã PIN mới** và báo cho khách. Sự cố trên đơn đóng lại; thời gian chờ KTV được bù vào hạn lấy đồ.
- Ô cũ: chọn khoá để bảo trì, hoặc không khoá thì về trống.
- Phiếu vẫn mở để sửa ô cũ; sửa xong mới hoàn tất phiếu.

## Bàn giao trực tiếp đồ cho khách cần những gì?

- Chọn **Khách hàng có mặt - Bàn giao trực tiếp** và nhập **Mã PIN 6 số hoặc mã QR của đơn (bắt buộc)** do khách đọc hoặc đưa.
- Mã sai, hoặc đơn không còn mã hiệu lực, thì không bàn giao được. Không bàn giao khi chưa xác minh được người nhận.
- Đúng mã thì đơn hoàn tất; phí quá giờ chốt ở mức lúc báo sự cố.

## Khoá ô hay giữ ô hoạt động sau khi kiểm tra?

- Công tắc **Khóa ô tủ để bảo trì (Trạng thái: FAULT)** quyết định ô có ngưng nhận đơn không. Phương án khoá bảo trì luôn khoá ô; xử lý tại chỗ mặc định không khoá.
- Không khoá mà ô có đồ: đồ vẫn giữ trong ô, ô trở lại trạng thái đang giữ hàng và khách mở được ngay.
- Không khoá mà ô trống: ô về **Trống**, nhận đơn lại.
- Khoá khi đồ còn trong ô: khách không mở được bằng mã, phí quá giờ tạm dừng tới khi bạn xử lý xong.

## Nghiệm thu và hoàn tất phiếu sự cố

- Chỉ KTV **đang được giao phiếu** hoặc admin hoàn tất được; phiếu phải đang xử lý.
- Ảnh trước khi sửa và trong khi sửa là tuỳ chọn. Ảnh sau khi sửa bắt buộc ít nhất 1 tấm **nếu admin bật "Bắt buộc ảnh nghiệm thu"** (mặc định tắt; admin hoàn tất không bị chặn).
- Mở thử ô sau sửa chỉ hiện khi ô không giữ đơn và mặc định tắt.
- Mặc định mỗi lần KTV gửi tối đa 10 ảnh, một phiếu tối đa 30 ảnh (admin chỉnh được).

## Hoàn tất phiếu sự cố xong thì ô tủ trở về trạng thái nào?

Tài sản chỉ được khôi phục khi không còn phiếu mở nào khác giữ nó:

- **Ô tủ**: về trạng thái trước khi hỏng — ô đang giữ hàng về **Có đồ** (`OCCUPIED`) để khách lấy tiếp, ô trống về **Trống** (`AVAILABLE`).
- **Đơn có đồ trong ô**: mở lại được; hạn lấy đồ cộng bù thời gian chờ KTV và còn ít nhất 2 giờ kể từ lúc xử lý xong (mặc định, admin chỉnh được).
- **Bãi đáp drone**: về **Hoạt động tốt**.
- **Cả tủ**: phiếu chặn tủ cuối cùng đóng thì tủ hoạt động lại. Tủ do admin chủ động bật bảo trì thì giữ nguyên bảo trì.
- **Lịch kiểm tra đang chờ phiếu này**: lịch định kỳ dời hạn thêm một chu kỳ, phiếu bảo trì 1 lần đóng.

## Nút "Đã sửa" hoạt động ra sao khi ô đang có phiếu?

- Ô hỏng **đang có phiếu**: bấm **Đã sửa** mở luồng nghiệm thu phiếu đó. Phiếu chưa giao cho bạn thì hệ thống báo phải nhận phiếu rồi hoàn tất phiếu để khôi phục ô.
- Ô hỏng **không có phiếu**: ô về trạng thái trước khi hỏng ngay.
- Ô đang hỏng không được đi đường vòng qua **Ngưng dùng** hay **Vệ sinh** rồi khôi phục.

## Kiểm tra thấy ô bình thường, không đúng như khách báo thì làm gì?

- Bấm **Không đúng mô tả** trong hồ sơ phiếu và ghi phản hồi cho người báo (bắt buộc).
- Phiếu đóng ở trạng thái từ chối, ô trở lại trạng thái trước đó, khách lấy đồ được và được bù thời gian chờ. Người báo nhận được phản hồi của bạn.
- Chỉ KTV đang giữ phiếu hoặc admin dùng được nút này.

## Không xử lý tiếp được thì trả phiếu thế nào?

- Bấm **Trả lại phiếu về hàng chờ**, nhập lý do (bắt buộc, ví dụ cần linh kiện không có sẵn, đổi ca). Lý do ghi vào nhật ký phiếu.
- Phiếu về `OPEN`, định tuyến lại như lúc mới tạo nhưng không quay về chính bạn; các KTV có thể nhận được thông báo.

## Gia hạn SLA cho phiếu được mấy lần?

- Chỉ KTV đang được giao phiếu thấy nút **Gia hạn**. Bắt buộc chọn số giờ và nhập lý do.
- Mặc định tối đa **2 lần** mỗi phiếu, mỗi lần tối đa **24 giờ** (admin chỉnh được). Hết lượt thì liên hệ admin; admin gia hạn trên web không tính vào lượt của bạn.
- Phiếu còn hạn thì cộng thêm vào hạn cũ; phiếu đã quá hạn thì tính từ lúc gia hạn. Mỗi lần gia hạn ghi vào nhật ký phiếu.

## SLA và chế tài KTV tính thế nào?

- Hạn xử lý mặc định **4 giờ** kể từ khi tạo phiếu (admin chỉnh được). Quá hạn mà chưa hoàn tất là trễ hạn SLA.
- Mức chế tài theo số phiếu đang trễ hạn (mặc định, admin chỉnh được): **Cảnh báo** từ 1 phiếu, **Hạn chế nhận việc** từ 3 phiếu, **Đình chỉ** từ 5 phiếu. Không có phiếu trễ là **Bình thường**.
- Mức Hạn chế trở lên không được tự động phân công thu hồi kiện drone. Từ 3 phiếu trễ đang xử lý (mặc định) thì không nhận thêm phiếu.
- Mức Đình chỉ là đề xuất để admin xem xét; hệ thống không tự khoá tài khoản.
- Hoàn tất hoặc được gia hạn thì phiếu hết trễ và mức chế tài tự giảm. Xem ở tab **Việc của tôi** hoặc chạm ảnh đại diện.

## Báo sự cố cả tủ và chặn tủ làm sao?

- Tab **Kiểm tra tủ** › **Báo sự cố cả tủ**: nhập tiêu đề, mô tả, ảnh tuỳ chọn.
- Bật **Chặn cả tủ (ngưng nhận đơn)** thì tủ chuyển sang bảo trì tới khi phiếu hoàn tất.
- Tủ đã giao cho KTV khác thì bạn **không chặn cả tủ được**, chỉ báo lỗi từng ô. KTV phụ trách tủ hoặc admin mới ngưng được cả tủ.
- Khách báo sự cố cả tủ thì chỉ tạo phiếu, không làm tủ ngưng nhận đơn.

## Đưa tủ vào bảo trì 1 lần như thế nào?

- Tab **Kiểm tra tủ** › **Bảo trì tủ**: nhập tiêu đề và nội dung. App tạo **phiếu bảo trì 1 lần** giao cho bạn ở tab **Định kỳ**; bật chặn cả tủ thì tủ ngưng nhận đơn tới khi kiểm tra đạt.
- Chỉ KTV phụ trách tủ (hoặc tủ chưa có người phụ trách) và admin làm được.
- Kiểm tra **đạt**: phiếu đóng và tủ tự hoạt động lại nếu không còn phiếu chặn hay phiếu bảo trì 1 lần nào khác.
- Kiểm tra **không đạt**: hệ thống mở phiếu sự cố, tủ giữ bảo trì tới khi phiếu đó hoàn tất.

## Kiểm tra định kỳ thực hiện thế nào?

- Tab **Định kỳ**, lọc **Của tôi** hoặc **Tất cả**, **Đến hạn** hoặc **Sắp tới**. Bấm **Kiểm tra** trên thẻ lịch (hoặc **Kiểm tra ngay** trong hồ sơ).
- **Chưa tới hạn thì chưa ghi được kết quả**; lịch đã qua ngày kết thúc cũng không ghi được.
- Lịch đã giao cho KTV khác thì bạn chỉ xem; lịch chưa giao ai thì KTV tủ nào cũng làm được.
- Chấm **đủ mọi mục**: Đạt / Không đạt / Không áp dụng, kèm ghi chú và ảnh. Thiếu một mục thì chưa gửi được.
- Một mục Không đạt là cả lần kiểm tra không đạt.
- Đạt hết: lịch định kỳ dời sang chu kỳ sau; chu kỳ sau vượt ngày kết thúc thì lịch tự dừng.

## Kiểm tra định kỳ có mục không đạt thì xử lý thế nào?

- Hệ thống tự mở **phiếu sự cố** gắn với lịch và giao cho người kiểm tra. Chọn ô hỏng trong biên bản thì ô đó chuyển **Hỏng** và phiếu gắn vào ô; không chọn thì là phiếu cấp tủ.
- Lịch báo đang chờ phiếu `RPT-…`: không ghi lần kiểm tra mới và không dời hạn cho tới khi phiếu đó hoàn tất.
- Hoàn tất phiếu xong, lịch định kỳ tự dời hạn thêm một chu kỳ tính từ lúc đó.

## Admin nghiệm thu biên bản kiểm tra của KTV ra sao?

- Sau khi KTV ghi kết quả, admin có thể nghiệm thu lại biên bản trên web: chấm từng mục, ghi chú, thêm ảnh.
- Admin chấm không đạt mà biên bản của KTV chưa mở phiếu thì hệ thống mở phiếu sự cố giao cho KTV phụ trách lịch.
- Lịch đang chờ nghiệm thu hoặc còn phiếu sự cố mở thì không xoá và không đổi KTV được.

## Cập nhật trạng thái bãi đáp drone như thế nào?

- Trong tab **Kiểm tra tủ**, tủ có bãi đáp hiện mục **Bãi đáp drone**: **Hoạt động tốt**, **Hỏng** hoặc **Đang bảo trì**.
- Chọn Hỏng hoặc Đang bảo trì phải ghi lý do và mở **một phiếu bãi đáp** giao cho bạn (mỗi bãi đáp chỉ một phiếu mở).
- Chuyển lại **Hoạt động tốt** khi còn phiếu nghĩa là nghiệm thu phiếu đó.
- Bãi đáp không tốt thì tủ không nhận đơn drone mới, drone không được phóng tới, và đơn drone liên quan bị báo đang gặp sự cố.

## Ngưng dùng, vệ sinh và khôi phục ô

- Chạm ô trên sơ đồ: **Ngưng dùng ô** (nhập lý do) hoặc **Đánh dấu đang vệ sinh**. Ô bị loại khỏi phân phối cho khách.
- Ô đang có đơn giữ chỗ hoặc có đồ thì không ngưng dùng và không vệ sinh được. Ô đang hỏng phải xử lý qua phiếu.
- **Khôi phục ô** hoặc **Hoàn tất vệ sinh** đưa ô về **Trống**.

## Mở ô khẩn cấp khi nào và ghi lại những gì?

- Chạm ô, chọn **Mở tủ khẩn cấp**, nhập **Lý do can thiệp (bắt buộc)** và ghi chú rồi **Xác nhận mở**. Dùng khi khách quên mã, cửa kẹt, kiểm tra theo phiếu hoặc trường hợp khẩn cấp.
- Lệnh mở được ghi nhật ký truy cập kèm lý do và người thực hiện. Ô có phiếu giao cho bạn thì lý do, ghi chú và ảnh lưu thêm vào phiếu; ảnh chỉ lưu được khi có phiếu.
- Kết quả có ba loại: tủ xác nhận đã mở; tủ không phản hồi (ô có thể chưa mở, kiểm tra tại tủ); tủ báo lỗi phần cứng (ô bị đánh dấu hỏng và mở phiếu).
- Mở khẩn cấp không đổi trạng thái đơn của khách.

## Cảnh báo cửa mở và tình trạng phần cứng ô đọc ở đâu?

- Tab **Sự cố** có mục cảnh báo cửa mở: ô có cửa **đang mở** mà không có đồ trên mọi tủ, kèm nút chỉ đường.
- Tab **Kiểm tra tủ** đặt trạng thái cửa từ cảm biến (đóng, đang mở, chưa có tín hiệu) cạnh trạng thái theo đơn; cửa mở mà ô không có đồ được báo "cần chú ý".
- Cảnh báo dựa trên lần báo gần nhất của tủ. Tủ đang mất kết nối thì số liệu là cũ.

## Quản lý thiết bị IoT của tủ trên app

- Tab **Thiết bị IoT** chỉ hiện bộ điều khiển của các tủ bạn phụ trách, kèm tín hiệu cuối và trạng thái.
- **Khởi động lại bộ điều khiển**: khởi động lại tiến trình điều khiển tủ, không khởi động lại cả máy; trong lúc đó tủ tạm không mở ô. Kết quả: đã nhận lệnh, tủ không phản hồi, hoặc không gửi được lệnh.
- **Đánh dấu mất kết nối** hoặc **Đánh dấu lỗi** chỉ là ghi chú tay tới khi thiết bị gửi tín hiệu lại. Không đặt tay được trạng thái trực tuyến.
- Nhật ký hoạt động hiện 30 sự kiện gần nhất của tủ.

## Quy trình lắp đặt và nghiệm thu tủ mới gồm những bước nào?

1. Admin lập hồ sơ lắp đặt, chọn KTV và lịch hẹn. Tủ chuyển sang chờ lắp đặt, khách chưa thấy; KTV lắp đặt thành KTV phụ trách tủ.
2. KTV mở **Lắp đặt tủ**, tới nơi bấm **Bắt đầu lắp đặt**.
3. Làm 8 bước nghiệm thu:
   - Lắp đặt cố định & cấp điện (KTV xác nhận, bắt buộc ảnh)
   - Kết nối mạng (hệ thống tự kiểm: bộ điều khiển online)
   - Gán bộ điều khiển & cài sơ đồ ô (hệ thống tự kiểm)
   - Áp cấu hình phần cứng (hệ thống tự kiểm, admin áp từ web)
   - Mở thử từng ô (hệ thống tự kiểm)
   - Thử nắp trượt / bãi đáp (hệ thống tự kiểm, được chọn Không áp dụng)
   - Màn hình kiosk hoạt động (KTV xác nhận, bắt buộc ảnh)
   - Mở ô bằng Bluetooth (KTV xác nhận, được chọn Không áp dụng)
4. Thêm ít nhất **2 ảnh hiện trường chung**, đủ mục rồi bấm **Gửi duyệt nghiệm thu**.
5. Admin duyệt thì tủ hoạt động; trả lại thì hồ sơ quay về đang lắp kèm lý do; huỷ thì tủ về trạng thái trước đó.

Báo lỗi hoặc chọn Không áp dụng phải ghi lý do. Xoá hết ảnh của bước bắt buộc ảnh thì bước đó mất trạng thái đạt. Một hồ sơ tối đa 60 ảnh.

## Vì sao chưa gửi duyệt được hồ sơ lắp đặt?

- Nút gửi ghi số mục còn thiếu; phần **Còn thiếu để gửi duyệt** liệt kê cụ thể.
- Các bước tự động chỉ đạt khi tủ thật sự báo về: bộ điều khiển online, cài sơ đồ ô xong, cấu hình phần cứng đã được tủ nhận, mọi ô mở thử thành công, nắp mở rồi đóng thành công.
- App báo chưa đọc được dữ liệu tủ: các bước tự động đang hiện kết quả cũ, kéo xuống để thử lại; khi đó chưa gửi duyệt được.

## Nhiệm vụ thu hồi kiện khi drone rơi hàng làm thế nào?

1. Hệ thống giao cho KTV đang trong ca gần điểm rơi nhất; KTV tủ hoặc KTV drone đang rảnh. Không có ai phù hợp thì giao KTV phụ trách tủ gần điểm rơi, hoặc chờ admin phân công.
2. Tab **Thu hồi kiện** › mở nhiệm vụ › **Nhận nhiệm vụ** › **Bắt đầu tìm kiếm**.
3. Bấm **Ghi nhận kết quả tìm kiếm**: xác nhận GPS tại hiện trường, chọn **Đã tìm thấy kiện hàng**, **Không tìm thấy kiện hàng** hoặc **Khu vực không an toàn để tìm**; tìm thấy thì chọn tình trạng kiện; ghi chú và ít nhất 1 ảnh chụp trực tiếp là bắt buộc.
4. Chờ admin xác minh. Kiện còn giao được thì hệ thống chỉ định **trạm nhận kiện** gần nơi tìm thấy; bạn được báo tên và địa chỉ trạm.
5. Mang kiện tới nơi, bấm xác nhận đã giao kiện tại trạm (hoặc **Xác nhận bàn giao kiện về Hub / kho**). Chỉ xác nhận khi đã có người nhận bàn giao.

Khu vực nguy hiểm thì không mạo hiểm, chọn kết quả không an toàn.

## KTV tủ nhận những thông báo nào?

- Phiếu sự cố mới đang chờ nhận (chỉ khi bạn trong ca).
- Admin giao thẳng phiếu, giao phụ trách tủ, hoặc giao lịch kiểm tra.
- Nhắc lịch kiểm tra lúc **07:00** mỗi sáng cho lịch đã tới hạn hoặc còn trong 24 giờ (mặc định, admin chỉnh được); mỗi kỳ hạn nhắc một lần. Lịch chưa giao ai thì nhắc mọi KTV tủ.
- Hồ sơ lắp đặt mới, được duyệt, bị trả lại hoặc bị huỷ.
- Nhiệm vụ thu hồi kiện và trạm nhận kiện.

## Thao tác nào của KTV được ghi nhật ký?

Admin xem ở **Nhật ký thao tác**: vào ca, hết ca; tạo, gộp, nhận, trả, gia hạn, hoàn tất và từ chối phiếu; xử lý sự cố ô; mở ô khẩn cấp kèm lý do; tạo và hoàn tất lịch kiểm tra; các bước lắp đặt và ảnh; đổi trạng thái và khởi động lại thiết bị; các bước thu hồi kiện. Mỗi dòng ghi người làm, thời điểm, giá trị cũ → mới và ghi chú.

## KTV sửa hồ sơ và đổi vai trò ở đâu?

- Trang hồ sơ KTV: đổi ảnh đại diện, họ tên, số điện thoại, ngôn ngữ (Tiếng Việt hoặc English); email và vai trò cố định.
- **Đổi vai trò** chỉ hiện khi tài khoản có nhiều vai trò, ví dụ vừa là khách vừa là kỹ thuật viên. Lần đăng nhập sau app hỏi lại vào với vai trò nào.
