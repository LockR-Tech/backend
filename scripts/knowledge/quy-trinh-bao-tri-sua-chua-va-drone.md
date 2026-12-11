# Quy trình bảo trì, sửa chữa Kiosk/Drone và xử lý sự cố vận hành

## Bấm Bảo trì cho Kiosk hoặc Drone thì hệ thống tạo phiếu bảo trì hay phiếu sự cố?

Tài liệu nội bộ cho KTV tủ, KTV drone và admin.

- Bấm **Bảo trì** tạo **phiếu bảo trì 1 lần** (đột xuất), **không** tạo phiếu sự cố. Áp dụng cho Kiosk và Drone, trên web admin và app KTV.
- Trên web admin, hộp bảo trì có tuỳ chọn tạo phiếu bảo trì (khuyến nghị bật). Tắt tuỳ chọn thì thiết bị chỉ đổi trạng thái: không có phiếu, không báo KTV và **không tự mở lại** — admin phải tự kích hoạt lại.
- Trên app, KTV tủ bấm **Bảo trì tủ**; KTV drone chọn **Đang bảo trì** cho drone mình phụ trách. Phiếu giao luôn cho người bấm.
- Bấm **Báo sự cố**, **Báo hỏng**, hoặc chuyển drone sang **Lỗi** thì tạo **phiếu sự cố** (`RPT-…`) có hạn SLA.

## Bảo trì và sửa chữa khác nhau ở điểm nào?

- **Bảo trì**: kiểm tra phòng ngừa theo checklist. Định kỳ (chu kỳ từ 1 ngày) hoặc 1 lần. Kết quả là biên bản kiểm tra.
- **Sửa chữa / sự cố**: thiết bị lỗi thật. Phiếu `RPT-…` thuộc một loại: ô tủ, cả tủ, bãi đáp hoặc drone. Có SLA, nhật ký xử lý và ảnh nghiệm thu.
- Hai loại nối với nhau: bảo trì có mục **Không đạt** thì tự mở phiếu sự cố; lịch chờ phiếu đó hoàn tất.
- Xem lịch sử gộp cả hai ở tab **Sửa chữa & Bảo trì** trong chi tiết tủ hoặc chi tiết drone; hai trang **Bảo trì & sự cố tủ** và **Bảo trì & sự cố Drone** tách riêng Kiosk và Drone.

## Tủ bảo trì 1 lần tự hoạt động lại khi nào?

- Phiếu bảo trì 1 lần được kiểm tra **đạt**, không còn phiếu sự cố nào đang chặn tủ và không còn phiếu bảo trì 1 lần nào chưa làm: tủ tự về **Hoạt động**.
- Không đạt: phiếu sự cố được mở và **giữ tủ ở bảo trì**; hoàn tất phiếu cuối cùng thì tủ hoạt động lại.
- Xoá phiếu bảo trì cũng trả tủ về hoạt động nếu không còn gì chặn.
- Admin tự kích hoạt tủ thì các phiếu bảo trì 1 lần chưa làm của tủ tự đóng.
- Tủ do admin bật bảo trì **không kèm phiếu** thì không tự mở.

## Lập lịch kiểm tra định kỳ cần lưu ý gì?

- Mỗi lịch nhắm **đúng một** thiết bị: một tủ hoặc một drone.
- Checklist không được có hai tiêu chí trùng hoặc chứa nhau (so cả khi bỏ dấu).
- Có ngày bắt đầu và ngày kết thúc thì chu kỳ không được dài hơn khoảng đó; ngày kết thúc không trước ngày bắt đầu.
- Tạo lịch kiểm tra định kỳ cho drone **không** khoá drone. Khi tới hạn, KTV drone bấm **Bắt đầu kiểm tra** thì drone chuyển **Đang bảo trì** (không nhận chuyến bay). KTV nộp biên bản đạt thì drone vẫn Đang bảo trì, chỉ về **Sẵn sàng khi quản trị viên ghi nhận đạt**; KTV không tự đổi drone về Sẵn sàng / Đang sạc được trong lúc chờ. Biên bản không đạt ⇒ Lỗi kèm phiếu sự cố; xử lý xong phiếu thì drone quay lại Đang bảo trì chờ quản trị viên ghi nhận. Drone đang giữ cho nhiệm vụ hoặc đang bay thì chưa bắt đầu kiểm tra được. Riêng thao tác **Chuyển sang Bảo trì** (tạo phiếu bảo trì đột xuất) đưa drone vào Đang bảo trì ngay.
- **KTV của lịch = KTV phụ trách thiết bị** (từ 04/12/2026): tạo lịch thì lịch tự giao cho KTV phụ trách tủ / drone; đổi KTV thiết bị (admin gán, hoặc KTV drone nhận / nhả phụ trách) thì mọi lịch của thiết bị chuyển theo. Sửa lịch không đổi được KTV khi thiết bị đã có KTV. Thiết bị chưa có KTV thì lịch chưa giao ai.
- KTV được giao nhận thông báo. Lịch đang chờ nghiệm thu hoặc còn phiếu sự cố mở thì không xoá được.

## Kỳ kiểm tra quá hạn mà KTV chưa làm thì xử lý thế nào?

- Admin mở card **Đến hạn hôm nay / Quá hạn** ở trang lịch bảo trì. Chỉ lịch **đã quá hạn** trong card này có nút **Đổi KTV**, kèm cảnh báo "Quá hạn N ngày mà KTV phụ trách chưa thực hiện". Lịch mới **đến hạn hôm nay** thì ghi "Chỉ đổi được KTV khi kỳ này đã quá hạn."
- **Đổi KTV** ở đây chỉ giao **riêng kỳ quá hạn đó** cho KTV khác (KTV thay thế), có thể ghi lý do. Các kỳ sau vẫn do KTV phụ trách thiết bị làm. Chọn lại KTV thiết bị trong danh sách ("trả lại KTV thiết bị") là huỷ giao thay.
- Trong kỳ giao thay, chỉ KTV thay thế ghi kết quả được. Giao thay bị huỷ khi trả về KTV thiết bị, dời hạn lịch hoặc xoá lịch.
- Thông báo gửi cho KTV thay thế, KTV phụ trách thiết bị và KTV bị thu hồi kỳ (nếu đổi từ người thay thế này sang người khác).
- Lịch sử kiểm tra: KTV thay thế chỉ xem lượt gần nhất trước khi được giao và lượt của mình; KTV thiết bị và admin thấy mọi lượt, lượt làm thay có nhãn **KTV thay thế**.
- Muốn đổi hẳn người làm các kỳ sau thì đổi **KTV phụ trách** của tủ / drone.

## Drone có những trạng thái nào và ai đổi được?

- **Sẵn sàng** (`IDLE`): nhận nhiệm vụ được.
- **Đã giữ cho nhiệm vụ** (`RESERVED`) và **Đang bay** (`IN_FLIGHT`): do luồng điều phối đặt, không đổi tay.
- **Đang sạc** (`CHARGING`), **Đang bảo trì** (`MAINTENANCE`), **Lỗi** (`FAULT`): KTV phụ trách hoặc admin đổi. Lỗi bắt buộc ghi lý do.
- Drone còn phiếu sự cố mở thì không về **Sẵn sàng** hay **Đang sạc** được — hoàn tất phiếu, drone tự về hoạt động.
- Drone đã giữ cho nhiệm vụ chỉ được báo Lỗi; drone đang bay phải dùng **Báo chuyến bay thất bại** trên nhiệm vụ.
- Pin từ 20 % trở xuống (mặc định, admin chỉnh được) thì drone không được cất cánh.

## Quy trình bảo trì drone cho KTV drone

1. Tab **Đội bay**, chạm drone, chọn **Đang bảo trì**: app tạo phiếu bảo trì 1 lần giao cho bạn. Lịch định kỳ do admin tạo nằm ở tab **Định kỳ**.
2. Bấm **Kiểm tra**, chấm đủ từng mục Đạt / Không đạt / Không áp dụng, kèm ghi chú và ảnh. Chưa tới hạn thì chưa ghi được.
3. **Đạt hết**: lịch định kỳ dời hạn, phiếu 1 lần đóng. Drone về **Sẵn sàng** nếu không còn phiếu sự cố mở và không còn lịch nào chưa kiểm tra lần nào.
4. **Có mục không đạt**: drone chuyển **Lỗi** và hệ thống mở phiếu sự cố giao cho bạn. Hoàn tất phiếu thì lịch mới dời hạn và drone mới về hoạt động.

Đổi tay drone về Sẵn sàng hoặc Đang sạc sẽ đóng các phiếu bảo trì 1 lần chưa làm.

## Sửa chữa drone qua phiếu sự cố

- Phiếu sự cố drone mở khi: KTV hoặc admin báo lỗi, bảo trì không đạt, chuyến bay thất bại, huỷ nhiệm vụ vì drone lỗi, hoặc kiểm tra an toàn sau sự cố rơi kiện.
- Đổi trạng thái sang Lỗi khi drone đã có phiếu mở thì dùng lại phiếu đó; admin tạo báo cáo trên web thì luôn là phiếu mới.
- Nhận phiếu cần đang **trong ca** và chưa bị chặn vì trễ SLA. Phiếu định tuyến riêng cho KTV phụ trách drone (nếu người đó trong ca), không thì cả đội drone cùng thấy.
- Ghi bước xử lý và ảnh, rồi **Nghiệm thu & hoàn tất sự cố**. Hoàn tất phiếu cuối cùng: drone về **Sẵn sàng**, hoặc **Đang bảo trì** nếu còn lịch chưa kiểm tra lần nào.

## Báo rơi kiện khi drone đang bay như thế nào?

- Người báo: KTV drone đang phụ trách chuyến bay hoặc admin. Chỉ báo được khi chuyến đang ở các chặng từ khởi phóng tới đã đến tủ.
- App: mở chi tiết đơn đang bay, mục **Giám sát camera trực tiếp**, bấm **Báo rơi kiện**, nhập mô tả quan sát (bắt buộc), ảnh là tuỳ chọn khi camera mất kết nối. Không dùng ảnh giả.
- Hệ thống dừng luồng giao, ghi vị trí và số đo bay; không có dữ liệu bay thì lưu vị trí ước theo tuyến.
- Drone chuyển **Lỗi**, phiếu kiểm tra an toàn drone được mở, nhiệm vụ thu hồi kiện được phân công.
- Lệnh quay về tủ gửi chỉ được yêu cầu khi số đo bay còn mới và pin từ 15 % trở lên (mặc định, admin chỉnh được). Không gửi được thì bước quay về cần xử lý tay: đội bay đưa drone về, admin xác nhận drone đã về trạm.

## Sự cố rơi kiện: KTV thu hồi và bàn giao như thế nào?

1. Người thu hồi là KTV **đang trong ca** gần điểm rơi nhất: KTV tủ, hoặc KTV drone không có đơn hay chuyến bay đang chạy. KTV ở mức Hạn chế SLA trở lên không được chọn. Không có ai thì giao KTV phụ trách tủ gần nhất, hoặc chờ admin phân công tay.
2. **Nhận nhiệm vụ** › **Bắt đầu tìm kiếm** › **Ghi nhận kết quả tìm kiếm** kèm GPS, tình trạng kiện, ghi chú và ít nhất 1 ảnh.
3. Admin xác minh kết quả. Kiện tìm thấy và còn giao được thì hệ thống chọn trạm bay gần nơi tìm thấy, ưu tiên trạm còn drone. Kiện hư nặng hoặc không dùng được thì không giao lại.
4. KTV mang kiện tới trạm (hoặc Hub / kho) và xác nhận bàn giao. Chỉ kiện **đã tìm thấy** mới bàn giao được.
5. Sau bàn giao, kiện chờ phương án xử lý với khách; KTV không phải làm gì thêm.

## Sau khi thu hồi kiện, phương án với khách diễn ra thế nào?

- Admin lập phương án sau khi kết quả thu hồi đã xác minh: giao lại miễn phí, giao lại kèm bồi thường một phần, chỉ bồi thường, hoặc thoả thuận riêng (phải ghi nội dung).
- Giao lại chỉ đề xuất được khi kiện **đã về Hub / trạm** và không hư nặng.
- Bồi thường vượt mức gợi ý phải ghi lý do điều chỉnh. Mức gợi ý tính theo tỷ lệ trên giá trị khai báo, mặc định 60 % (admin chỉnh được), chụp lại theo chính sách lúc khách đặt đơn.
- Chỉ **người gửi** đồng ý hoặc yêu cầu xem xét lại. Yêu cầu xem xét thì admin gửi phiên bản mới.
- Khách đồng ý giao lại: hệ thống tạo đơn drone 0 đồng, không có bước lấy hàng tận nhà; KTV drone tiếp nhận tại trạm giữ kiện. Đơn này không tự đóng vì quá hạn.
- Khách đồng ý bồi thường: mặc định cần admin duyệt chi, sau đó chuyển khoản tay ở trang Hoàn tiền.
- Sự cố tự đóng khi không còn phần giao lại hay chi trả nào dở.

## Đơn drone bị chặn vì sự cố thiết bị: quan hệ giữa phiếu và đơn

- Hệ thống tự rà các đơn drone đã thanh toán. Đơn bị chặn khi: admin tạm dừng bay, trạm dừng, thời tiết tuyến không an toàn, tủ nhận hoặc ô nhận hỏng, bãi đáp không tốt, tủ gửi hỏng hoặc hết drone, drone của nhiệm vụ lỗi, hoặc quá 120 phút sau khi lấy hàng mà chưa phóng (mặc định, admin chỉnh được).
- Chưa gán drone mà tủ gửi có vấn đề thì hệ thống thử đổi sang tủ gửi khác.
- Phiếu đóng, thiết bị hoạt động lại thì đơn **tự hết chặn**.
- Bị chặn quá 30 phút (mặc định, admin chỉnh được) mà chưa khắc phục thì đơn tự đóng "giao không hoàn tất" và hoàn tiền. Ngoại lệ: drone đang bay và đơn giao lại sau sự cố rơi kiện không tự đóng.
- Vì vậy khi sửa bãi đáp, ô drone hay drone, hãy hoàn tất phiếu ngay khi xong để đơn chạy tiếp.

## Thời tiết: ngưỡng bay và tự dừng trạm hoạt động thế nào?

- Ngưỡng mặc định (admin chỉnh được): gió ≤ 30 km/h, gió giật ≤ 40 km/h, tầm nhìn ≥ 1.500 m, không mưa, không có mã mưa dông; xét dự báo 30 phút tới trên tuyến.
- Kiểm tra khi khách đặt đơn và khi phóng. Không có dữ liệu thời tiết thì mặc định chặn.
- Mỗi 5 phút hệ thống rà các trạm có bãi đáp: vượt ngưỡng thì tự dừng trạm, đạt lại thì tự mở. Trạm do **admin** dừng thì hệ thống không tự mở.
- Admin tắt "Kiểm tra thời tiết trước khi bay" chỉ để thử nghiệm: vẫn hiện dự báo nhưng không chặn; nhớ bật lại.
