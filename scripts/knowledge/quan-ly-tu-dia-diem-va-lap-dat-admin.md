# Quản lý tủ, ô, địa điểm và lắp đặt cho Quản trị viên

Tài liệu nội bộ cho **Quản trị viên (ADMIN)**: thêm địa điểm, tủ, ô; in tem QR; gán bộ điều khiển; điều khiển tủ; lắp đặt và nghiệm thu; phân công KTV; bảo trì và sự cố.

## Muốn đưa một tủ mới vào phục vụ thì làm những bước nào

1. **Địa điểm** (`/admin/stores`): có địa điểm đặt tủ chưa, chưa thì **Thêm địa điểm**.
2. Vào chi tiết địa điểm › **Thêm Kiosk**: nhập mã thiết bị, tên, vị trí, toạ độ.
3. Trang chi tiết tủ (`/admin/lockers/…`) › tab **Lắp đặt** › **Lập hồ sơ lắp đặt**, chọn KTV tủ. Tủ chuyển **Chờ lắp đặt**, khách chưa thấy tủ.
4. Thêm ô: **Thêm ô tủ** đúng số, hàng, cột như tủ thật.
5. Tab **Phụ trách & vị trí**: ghim toạ độ, địa chỉ để app chỉ đường.
6. Tab **Thiết bị**: gán bộ điều khiển (Pi) cho tủ; trang **Điều khiển tủ** › **Cấu hình phần cứng**: lưu và áp cấu hình.
7. In và dán tem QR từng ô.
8. KTV làm checklist nghiệm thu trên app, gửi duyệt; admin **Duyệt nghiệm thu**. Tủ chuyển **Hoạt động** và nhận đơn.

Tủ hoạt động nhưng **chưa có KTV phụ trách** vẫn không nhận đơn mới.

## Thêm, sửa, tắt hoặc xoá địa điểm

- **Thêm địa điểm**: tên và địa chỉ bắt buộc. Ghi địa chỉ từ nhỏ tới lớn, ngăn bằng dấu phẩy (số nhà, phường, quận…) để bộ lọc **Khu vực** nhận đúng quận.
- **Toạ độ** nên nhập để app chỉ đường và xếp điểm gần.
- Công tắc **Hoạt động / Vô hiệu**: đổi ngay. Vô hiệu dùng khi địa điểm tạm đóng.
- **Xoá**: bắt buộc lý do; địa điểm còn tủ thì máy chủ từ chối — chuyển hoặc xoá hết tủ trước.
- Trang chi tiết có số Kiosk, số ô, số đơn 12 tháng và tỉ lệ sử dụng; sửa thông tin xong bấm **Lưu thay đổi**, ảnh thì lưu ngay.

## Vì sao tủ không nhận đơn mới

Một tủ chỉ nhận đơn mới (gửi, thuê, drone) khi **đang Hoạt động** và **có KTV phụ trách**. Các lý do không nhận đơn:

- **Đang lắp đặt** (Chờ lắp đặt, Đang lắp đặt, Chờ nghiệm thu): khách không thấy tủ. Duyệt hoặc huỷ hồ sơ lắp đặt để thoát.
- **Bảo trì / ngừng hoạt động**: do admin bật, do phiếu sự cố ngưng cả tủ, hoặc do phiếu bảo trì 1 lần.
- **Chưa có KTV phụ trách**: gán ở tab **Phụ trách & vị trí**.
- Tủ demo đã ẩn với khách thường (cụm «Giả lập & demo» ở Cấu hình nghiệp vụ).

Đơn đang chạy không bị ảnh hưởng: khách có hàng trong tủ bảo trì vẫn lấy được. Cột **Ô trống** ở trang **Kiosk** ghi rõ "Đang bảo trì", "Không nhận đơn" hoặc "Chưa có KTV · không nhận đơn".

## Gán, đổi hoặc bỏ KTV phụ trách tủ

- Chi tiết tủ › **Phụ trách & vị trí** › chọn KTV tủ › **Lưu**. Chỉ chọn được người có vai trò KTV tủ và chưa bị khoá.
- Phiếu chờ (`OPEN`) chưa ai nhận của tủ được chuyển sang KTV mới nếu người đó **đang trong ca**; KTV ngoài ca thì phiếu báo cho mọi KTV tủ đang trong ca. KTV được thông báo.
- Chọn **Chưa phân công**: tủ **ngừng nhận đơn mới** ngay, phiếu chờ báo cho mọi KTV tủ. Trang hỏi lại trước khi lưu.
- Mọi **lịch kiểm tra định kỳ** của tủ chuyển theo KTV mới (KTV của lịch luôn là KTV phụ trách tủ).
- Lập hồ sơ lắp đặt với KTV khác cũng đổi KTV phụ trách.
- Nghỉ phép / nghỉ việc: gán người thay trước, rồi mới khoá tài khoản cũ.

## Thêm ô, sửa công năng ô và sắp sơ đồ

- **Thêm ô tủ**: một ô hoặc hàng loạt ("3, 6, 9" hoặc "1-6"). Số ô trên admin phải trùng số khoá của bộ điều khiển: ô số N điều khiển khoá thứ N.
- Loại ô: **tiêu chuẩn** (gửi, thuê), **vali XL** (thuê giá XL; nhận cả gửi hàng với phí gửi riêng "Phí gửi hàng vào ô vali", giờ giữ vượt mức tính giá XL), **tiếp nhận drone** (chỉ nhận hàng drone). Hàng 1 cột 1 là màn hình kiosk.
- **Chỉnh sửa công năng**: đổi số, cỡ, loại, vị trí. Số ô trùng trong cùng tủ bị từ chối. Ô đang giữ hàng hoặc giữ chỗ thì không đổi trạng thái tay được; trạng thái giữ chỗ / đang dùng do đơn hàng tự quản lý.
- **Tự sắp xếp** chỉ dùng khi sơ đồ lệch với tủ thật; xem trước số ô bị đổi.
- **Xoá ô** bắt buộc lý do; không xoá được ô đang chứa hàng hoặc đã giữ chỗ. **Xóa tất cả ô** cũng vậy.

## Tạm ngưng, vệ sinh, báo hỏng và mở khẩn cấp một ô

- **Tạm ngưng dùng** (nên ghi lý do) và **Đưa vào vệ sinh**: chỉ với ô đang trống. Trả lại bằng **Khôi phục ô**.
- **Báo hỏng ô tủ**: ô ngừng cấp cho đơn mới, tạo phiếu `RPT-…` cho KTV. Ô đang có hàng của khách thì phí quá giờ của đơn dừng cho tới khi xử lý xong.
- Ô **Hỏng** hoặc **Chờ KTV kiểm tra** đang có phiếu mở thì chỉ về hoạt động bằng cách **hoàn tất phiếu**, không khôi phục tay.
- Khách báo sự cố mà quá 24 giờ chưa KTV nào kiểm tra (mặc định, chỉnh ở Cấu hình nghiệp vụ) thì ô tự trở lại hoạt động, phiếu vẫn mở.
- **Mở khẩn cấp**: gửi lệnh mở cửa thật, chỉ làm khi có người ở tủ; nhật ký ghi người bấm và kết quả. Menu ô có mục này khi ô hỏng, chờ kiểm tra, tạm ngưng hoặc vệ sinh; ô đang chứa hàng thì mở ở **Địa điểm** › thẻ Kiosk › **Xem ngăn** › **Mở ngăn khẩn cấp**. Báo "ô có thể chưa mở" thì phải kiểm tra tại chỗ.

## In tem QR dán ô và mã ArUco

- Chi tiết tủ › **Thao tác khác** › **Mã QR & In tem**, hoặc bấm biểu tượng QR trên ô. Tem cỡ 80 × 100 mm, in máy nhiệt decal hoặc A4; **In tất cả** để in cả tủ.
- Khách quét tem **trong app** để mở ô của chính đơn họ đang có ở ô đó; người không có đơn ở ô quét cũng không mở được. Tem cố định, không phải mã mở ô.
- Dán đúng tem lên đúng cánh ô. Đổi số ô hoặc đổi ô thì in lại tem.
- **Mã ArUco**: chỉ ô tiếp nhận drone, dán trên nắp trượt để drone nhận ra ô. Bấm **Gán mã ArUco tự động**, in ở tỷ lệ **100 %**, tắt tiêu đề / chân trang. **Hủy gán mã** rồi gán lại thì phải in tem mới.

## Thử mở từng ô bằng tờ QR khi lắp đặt

- **Thao tác khác** › **QR mở ô (thử tủ)** in một tờ QR đúng sơ đồ: quét mã ô nào thì ô đó bật ra.
- Hai cách quét: bằng camera điện thoại rồi đăng nhập **ADMIN** hoặc **KTV phụ trách**; hoặc bằng app Lock.R ở chế độ thử tủ.
- Chế độ thử bằng app (mở ô không cần đơn) chỉ chạy khi bật «Mở thử ô bằng QR» ở cụm **Giả lập & demo**, và chỉ cho tài khoản, tủ trong danh sách. **Thử xong tắt ngay.**
- Không để tờ QR thử tủ ở nơi khách lấy được; thử khi tủ trống và có người đứng cạnh.

## Gán bộ điều khiển (Pi) vào tủ

- Chi tiết tủ › tab **Thiết bị** › **Bộ điều khiển tủ**: chọn bộ điều khiển đã báo về › **Gán vào tủ**. Không thấy Pi nào: Pi chưa chạy hoặc chưa kết nối mạng.
- Tuỳ chọn **Mở thử lần lượt từng ô**: mọi cửa bật ra — chỉ chọn khi tủ trống và có người đứng cạnh. Tủ đang có hàng thì bỏ chọn.
- **Gửi lại sơ đồ**: khi thêm / đổi ô, hoặc Pi báo phục vụ sai tủ. **Yêu cầu báo lại**: để Pi gửi lại thông tin. **Gỡ**: app và kiosk không mở được ô của tủ cho tới khi gán lại.
- Cảnh báo "tủ có ô số … nhưng bộ điều khiển chỉ có … ô": ô vượt quá sẽ không mở được, sửa số ô hoặc cấu hình phần cứng.
- **Ô thử không đạt**: KTV kiểm tra dây khoá và cảm biến của đúng ô đó.

## Điều khiển tủ từ xa và cấu hình phần cứng

- **Điều khiển tủ** (`/admin/cabinet-control`): mở ô, chạy nắp trượt (**Mở hết**, **Đóng hết**, **Về gốc**, **Dừng**, chạy thử theo vòng). **Mọi nút chạy thiết bị thật** — chỉ thao tác khi không ai đứng ở tủ; nắp kêu hoặc kẹt thì bấm **Dừng** ngay.
- Tab **Cấu hình phần cứng**: chân relay, cảm biến cửa, nắp trượt, sơ đồ đấu dây. Sửa xong **Lưu** rồi **Áp dụng xuống tủ** (bộ điều khiển khởi động lại khoảng 10 giây). Trang báo bản đã lưu có khớp bản đang chạy trên tủ không.
- Chưa chắc tủ đang chạy gì thì bấm **Lấy cấu hình đang chạy** trước khi sửa.
- Sai chân điều khiển có thể mở nhầm ô hoặc chạy nhầm nắp: chỉ sửa khi có KTV ở tủ, làm từng thay đổi nhỏ.
- **Nhật ký điều khiển** ghi từng lệnh, nguồn và kết quả.
- Quyền của KTV trên app: KTV phụ trách tủ, hoặc KTV **đang giữ phiếu sự cố đang xử lý** của tủ, dùng được lệnh an toàn (**Nắp về gốc**, **Dừng nắp**, **Mở thử ô**) và xem nhật ký điều khiển, nhật ký IoT của tủ. Ô đang giữ hàng (kể cả ô bị báo hỏng khi còn hàng) không mở thử được. Mở / đóng nắp, gán bộ điều khiển và cấu hình phần cứng: chỉ KTV phụ trách tủ và admin. Chạy nắp nhiều vòng và chỉnh thông số nắp: **chỉ admin**.

## Lập hồ sơ lắp đặt cho tủ

- Chi tiết tủ › tab **Lắp đặt** › **Lập hồ sơ lắp đặt**: KTV lắp đặt (bắt buộc), lịch, người liên hệ, nguồn điện, mạng, model / serial.
- Không lập được khi tủ đang có ô giữ hàng hoặc giữ chỗ: xử lý xong các đơn đó trước. Mỗi tủ chỉ một hồ sơ đang mở.
- Lập hồ sơ xong tủ chuyển **Chờ lắp đặt**: khách không thấy và không đặt được cho tới khi duyệt. KTV được chọn thành KTV phụ trách và nhận thông báo.
- Trạng thái đi: Chờ lắp đặt → Đang lắp đặt → Chờ duyệt → Đã nghiệm thu. Trong lúc này không đổi tay trạng thái tủ được.
- **Huỷ hồ sơ** (có lý do): tủ quay về trạng thái trước khi lập hồ sơ.

## Duyệt nghiệm thu tủ cần đủ những gì

- Checklist 8 bước: lắp cố định & cấp điện (KTV xác nhận, có ảnh), kết nối mạng, gán bộ điều khiển & cài sơ đồ, áp cấu hình phần cứng, mở thử từng ô, thử nắp trượt / bãi đáp, màn hình kiosk (có ảnh), mở bằng Bluetooth.
- Năm bước mạng, bộ điều khiển, cấu hình, mở thử ô, nắp trượt do **hệ thống tự xác nhận** từ dữ liệu tủ; không tích tay được. Nắp trượt và Bluetooth được đánh dấu **Không áp dụng** kèm lý do.
- Nút **Duyệt nghiệm thu** bị khoá khi còn thiếu bước hoặc ảnh; trang liệt kê **Còn thiếu để duyệt**. Tủ mất kết nối lúc duyệt thì chưa duyệt được — bật tủ lên rồi thử lại.
- Duyệt xong tủ **Hoạt động**; tủ chưa có KTV thì tự gán KTV của hồ sơ.
- Chưa đạt: **Trả lại KTV** kèm lý do; KTV bổ sung rồi gửi duyệt lại.

## Chuyển tủ sang bảo trì và đưa trở lại hoạt động

- Trang **Kiosk** › menu "⋯" › **Bảo trì**, hoặc chi tiết tủ › **Thao tác khác** › **Bảo trì**. Tủ ngừng nhận đơn mới; khách có hàng bên trong vẫn lấy được.
- Nên giữ ô **Tạo phiếu bảo trì Kiosk (Kế hoạch bảo trì)**: hệ thống tạo phiếu bảo trì (1 lần hoặc định kỳ 7 / 14 / 30 ngày) cho KTV phụ trách; KTV kiểm tra **đạt** thì tủ **tự mở lại**.
- Bỏ ô đó (**Chỉ chuyển bảo trì**): không có phiếu, không báo KTV, và tủ **không tự mở lại** — admin phải bấm **Kích hoạt**.
- Đây là phiếu **bảo trì**, khác **phiếu sự cố** `RPT-…`. Thiết bị hỏng thật thì báo sự cố.
- Bấm **Kích hoạt** sẽ đóng các phiếu bảo trì 1 lần còn treo của tủ. Còn phiếu sự cố ngưng cả tủ thì tủ nên giữ bảo trì tới khi phiếu đóng.

## Xử lý phiếu sự cố tủ ở trang Bảo trì

- Menu **Bảo trì & sự cố tủ** (`/admin/kiosk-maintenance`) › **Sự cố Kiosk**. Ưu tiên **Quá hạn SLA**, rồi phiếu **Mới mở**. Drone có trang riêng **Bảo trì & sự cố Drone** (`/admin/drone-maintenance`).
- Các thẻ số ở đầu trang bấm được: bấm vào thẻ (ví dụ **Phiếu mới mở**, **Quá hạn SLA**) là mở đúng danh sách phiếu đó.
- Thẻ phiếu chia ảnh theo 4 nhóm: **Ảnh hiện trường (người báo)**, **Ảnh xác nhận của KTV**, **Ảnh trong quá trình sửa**, **Ảnh nghiệm thu**. Nhóm chưa có ảnh hiện ô viền nét đứt "Chưa có ảnh"; bấm ảnh để xem lớn.
- **Phân công KTV / Đổi KTV**: chỉ KTV đúng chuyên môn, không bị đình chỉ; KTV được báo ngay. Admin giao được cả khi KTV đang ngoài ca; còn KTV tự nhận thì phải đang **trong ca**.
- **Hoàn tất**: đóng phiếu thay KTV, ảnh nghiệm thu tuỳ chọn với admin. Ô về trạng thái trước khi hỏng, bãi đáp về OK, tủ bị phiếu này ngưng thì hoạt động lại.
- **Gia hạn SLA** (trang KTV): admin gia hạn không giới hạn số lần và không tính vào lượt tự gia hạn của KTV. KTV tự gia hạn tối đa 2 lần, mỗi lần tới 24 giờ (mặc định).
- **Thu hồi việc**: trả phiếu về Chưa phân công.
- **Xoá phiếu** (có lý do): chỉ cho phiếu nhầm / trùng. Phiếu đang mở mà xoá thì ô / tủ được trả về hoạt động như khi đóng phiếu — đừng xoá phiếu của ô đang hỏng thật.

## Lập lịch kiểm tra định kỳ và nghiệm thu biên bản của KTV

- **Bảo trì & sự cố tủ** › **Lịch bảo trì & Nhật ký** › **Thiết lập Kế hoạch Kiosk**: tủ, tên, chu kỳ ngày, ưu tiên, ngày giờ đầu tiên, checklist, SOP. KTV của lịch tự lấy theo **KTV phụ trách tủ**; sửa lịch không đổi được KTV khi tủ đã có người phụ trách.
- Thẻ số đầu trang (bấm để lọc danh sách): **Tổng Kiosk có lịch**, **Đến hạn hôm nay**, **Quá hạn kiểm định**, **Tỷ lệ đúng hạn**. Card **Đến hạn hôm nay / Quá hạn** gom lịch cần làm ngay.
- Kỳ **quá hạn** mà KTV chưa làm: trong card **Đến hạn hôm nay / Quá hạn**, bấm **Đổi KTV** để giao **riêng kỳ đó** cho KTV khác làm thay 1 lần; các kỳ sau vẫn của KTV phụ trách tủ. Lịch chưa quá hạn không đổi được.
- Dải nhắc "Có N kế hoạch bảo trì mới tạo trong 24 giờ qua chưa có lượt kiểm tra." đếm lịch mới tạo trong 24 giờ mà KTV chưa kiểm tra lần nào.
- KTV phụ trách chỉ ghi kết quả **khi đã tới hạn**; mỗi sáng 07:00 hệ thống nhắc lịch sắp tới hạn.
- Mọi mục Đạt / Không áp dụng: lịch dời sang kỳ sau; phiếu 1 lần tự đóng. Có mục **Không đạt**: tự mở phiếu sự cố `RPT-…`, lịch ghi **Chờ phiếu RPT-…**, hạn kế tiếp không dời tới khi phiếu hoàn tất.
- Admin bấm **Ghi nhận kiểm tra** trên lịch KTV vừa làm xong là **nghiệm thu lại biên bản** đó (đạt / không đạt, ghi chú, ảnh của admin lưu riêng); chấm Không đạt thì mở phiếu cho KTV phụ trách.
- Admin cũng ghi hộ được một lần kiểm tra: chọn **KTV thực hiện**; bỏ trống thì tính cho KTV phụ trách lịch.

## Theo dõi đội ngũ KTV và mức chế tài SLA

- **Đội ngũ KTV** (`/admin/technicians`): ca trực, vị trí gần nhất, số phiếu đang làm / trễ, điểm CSAT.
- Mức chế tài hệ thống tự xếp theo số phiếu trễ hạn đang giữ: cảnh báo (mặc định từ 1), hạn chế (từ 3), đề xuất đình chỉ (từ 5). Giữ từ 3 phiếu trễ thì KTV không tự nhận thêm phiếu mới. Ngưỡng chỉnh ở Cấu hình nghiệp vụ › **Tủ & bảo trì**.
- Mức "đình chỉ" chỉ là **đề xuất**: tài khoản chỉ bị khoá khi admin bấm **Đình chỉ KTV**. **Kích hoạt lại** để mở.
- **Gửi cảnh cáo SLA**: gửi thông báo nhắc KTV xử lý phiếu trễ.
- Trước khi đình chỉ: chuyển phiếu đang giữ, lịch và tủ phụ trách cho người khác.

## Xoá tủ và lưu ý khi xoá

- **Xóa tủ** chỉ dùng khi tủ đã gỡ hẳn khỏi thực tế, bắt buộc lý do. Các ô bên trong bị xoá theo.
- Không xoá được khi tủ có ô đang chứa hàng / giữ chỗ, hoặc còn drone đang thuộc tủ (chuyển drone sang trạm khác trước).
- **Xóa tất cả tủ** xoá mọi tủ trong hệ thống cùng các ô bên trong: gần như không bao giờ cần dùng khi đang vận hành.
- Dữ liệu cũ (đơn, phiếu, nhật ký) vẫn được giữ để tra cứu; ai xoá, lý do gì xem ở **Nhật ký thao tác**.
- Chỉ tạm ngưng thì dùng **Bảo trì**, đừng xoá.
