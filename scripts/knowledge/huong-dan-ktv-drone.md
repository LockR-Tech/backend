# Hướng dẫn nghiệp vụ cho kỹ thuật viên drone

## KTV drone làm những việc gì trên ứng dụng?

Trang KTV drone có sáu tab: **Điều phối**, **Đội bay**, **Sự cố**, **Việc của tôi**, **Định kỳ** và **Công cụ bay**.

- **Điều phối**: thời tiết các trạm (và nút tạm dừng bay ở trạm), lời mời lấy hàng, đơn đang lấy, gán drone, nạp, phóng, theo dõi chuyến bay, trả kiện, nút **Đơn đã xong**.
- **Đội bay**: drone bạn phụ trách và drone chưa có KTV; lịch sử chuyến bay của drone.
- **Sự cố**: phiếu sự cố drone và sự cố rơi kiện.
- **Việc của tôi**: phiếu và lịch bảo trì được giao.
- **Định kỳ**: lịch bảo trì drone.
- **Công cụ bay**: lập kế hoạch bay, telemetry.

Một đơn đi qua: lấy hàng tận nhà → mang kiện tới tủ bay → gán drone → cân, nạp, niêm phong → phóng → các chặng bay → kiện vào ô nhận.

## Vào ca, hết ca của KTV drone hoạt động ra sao?

- Bấm **Vào ca** cần có vị trí. Trong ca là nhận việc lấy hàng luôn, không có công tắc riêng.
- Vị trí quá 10 phút không cập nhật (mặc định, admin chỉnh được) thì ưu tiên sau: hệ thống chỉ mời người vị trí cũ khi không còn ai có vị trí mới. Bấm nút định vị để cập nhật GPS.
- **Hết ca** khi đang có lời mời thì coi như từ chối. Đã nhận việc lấy hàng mà chưa xong thì chưa hết ca được: hoàn tất hoặc báo không lấy được trước.
- Ngoài ca không nhận được phiếu sự cố và không nhận lời mời.
- Giờ vào ca, hết ca và toạ độ được ghi nhật ký.

## Lời mời lấy hàng tới ai và trả lời thế nào?

- Hệ thống mời KTV đang trong ca, **rảnh** và gần điểm lấy nhất, trong bán kính lấy hàng (mặc định 5 km, admin chỉnh được).
- Có **180 giây** để trả lời (mặc định, admin chỉnh được). Bấm **Nhận lấy hàng** hoặc **Từ chối**. Hết giờ thì mời người kế tiếp.
- Từ chối hoặc để hết hạn thì không được mời lại đơn đó trong 10 phút (mặc định, admin chỉnh được).
- **Không rảnh** khi: đang có lời mời hoặc việc lấy hàng dở, đang cầm kiện chưa gán drone, hoặc có nhiệm vụ chưa kết thúc (chờ nạp, sẵn sàng phóng, đang bay).
- Đơn đang bị chặn vì sự cố thì chưa mời ai và chưa nhận được.
- Admin có thể gán tay một KTV đang trong ca và rảnh.

## Vì sao tôi không được mời lấy hàng?

- Chưa **Vào ca**, hoặc GPS chưa cập nhật.
- Đang bận một việc khác: xem dòng "đang bận một việc nên chưa được mời thêm".
- Ở xa hơn bán kính lấy hàng so với điểm lấy.
- Vừa từ chối hoặc bỏ lỡ lời mời của chính đơn đó.
- Đơn đang bị chặn: tạm dừng bay, trạm dừng, thời tiết, bãi đáp hoặc tủ lỗi.
- Đơn chưa thanh toán.

## Nhận việc rồi phải tới lấy hàng trong bao lâu?

- Mặc định **60 phút** kể từ lúc nhận (admin chỉnh được). Quá hạn chưa xác nhận đã lấy thì việc bị thu hồi và mời KTV khác; bạn nhận thông báo.
- Sau khi nhận, bấm **Chỉ đường** tới điểm lấy. Khách thấy tên và số điện thoại của bạn.

## Xác nhận đã lấy hàng cần những gì?

1. Đứng ở điểm lấy hàng: GPS ca trực phải còn mới và cách điểm lấy không quá **300 m** (mặc định, admin chỉnh được).
2. Bấm **Đã lấy hàng**, nhập **Mã lấy hàng (6 số)** người gửi đọc từ đơn của họ.
3. Kiểm kiện rồi đánh dấu kiện đúng khai báo (loại hàng, kích thước, khối lượng) và không có hàng cấm bay.
4. **Chụp ảnh kiện** (bắt buộc trên app).
5. Xác nhận. Đơn chuyển sang đã lấy hàng.

Sau đó mang kiện tới tủ bay và **nạp trực tiếp lên drone; không bỏ vào ô nào ở tủ bay**. App báo chưa có GPS mới thì bấm cập nhật GPS tại chỗ; báo quá xa thì tới đúng điểm lấy rồi xác nhận lại.

## Không lấy được hàng thì báo thế nào?

- Bấm **Không lấy được** và chọn lý do: **Không gặp được người gửi**, **Kiện không đúng khai báo**, **Không tìm thấy địa chỉ**, hoặc lý do khác (bắt buộc ghi chú).
- Đơn kết thúc "giao không hoàn tất", người gửi được ghi yêu cầu hoàn tiền. Không hoàn tác được.
- Đã lấy kiện rồi mà không giao được thì dùng **Giao không hoàn tất**.

## Gán drone cho đơn như thế nào?

- Tới tủ bay, bấm **Gán drone** (đơn lấy hàng tận nhà) hoặc **Tiếp nhận** (đơn kiện đã ở trạm, ví dụ đơn giao lại).
- Chỉ KTV **đã lấy kiện** mới gán được drone cho đơn đó.
- Drone phải đỗ tại tủ gửi của đơn, đang **Sẵn sàng**, và pin **trên 20 %** (mặc định, admin chỉnh được). Chưa biết mức pin thì phải cập nhật pin trước.
- Tủ gửi và tủ nhận phải đang hoạt động, bãi đáp hai đầu tốt, không trạm nào đang dừng.
- Gán xong drone chuyển sang **Đã giữ cho nhiệm vụ**. Từ đây chỉ bạn thao tác được nhiệm vụ này.
- Không có drone đủ điều kiện thì app liệt kê lý do từng drone.

## Cân kiện, nạp hàng và niêm phong

1. Bấm **Xác nhận nạp**, nhập **khối lượng cân thực tế**.
2. Đánh dấu đủ ba mục: **Đúng kiện hàng và đúng đơn**, **Kiện hàng đã được cố định**, **Khoang hàng đã khóa**. Thiếu một mục thì không phóng được.
3. Hệ thống cấp **mã niêm phong** sau khi xác nhận; ghi mã đó lên niêm phong của kiện.
4. Kiện vượt tải tối đa của drone thì không nạp được (mặc định 5.000 g, admin chỉnh được).

## Kiện nặng hơn khai báo thì phụ phí xử lý ra sao?

- Nặng hơn mức khai quá sai số (mặc định 50 g, admin chỉnh được) thì hệ thống tính phần chênh phí và đơn chờ khách trả thêm. Chưa trả đủ thì **chưa phóng được**.
- Nhẹ hơn khai báo thì không đổi phí.
- Khách từ chối, hoặc quá 60 phút kể từ lúc nạp (mặc định, admin chỉnh được) mà chưa trả: đơn huỷ, drone được nhả. Bạn dỡ kiện và trả lại người gửi, rồi bấm **Xác nhận đã trả kiện**.

## Phóng drone: hệ thống kiểm tra những gì?

Bấm **Phóng**. Lệnh chỉ được chấp nhận khi:

- Đã xác nhận nạp đủ và khách đã trả đủ tiền, gồm cả phụ phí.
- Không tạm dừng bay toàn hệ thống; trạm cất cánh và tủ nhận không bị dừng.
- Trong khung giờ bay (mặc định cả ngày, admin chỉnh được).
- Drone còn được giữ cho nhiệm vụ và đủ pin.
- Tủ nhận đang hoạt động, bãi đáp tốt.
- **Thời tiết tuyến an toàn**; không có dữ liệu thời tiết thì mặc định cũng chặn.

Phóng xong, người gửi và người nhận nhận email báo đơn đã phóng.

Quá 120 phút sau khi lấy hàng mà chưa phóng (mặc định, admin chỉnh được), đơn bị đánh dấu đang gặp sự cố. Lệnh **Phóng** ghi nhận trên hệ thống; việc điều khiển bay thực hiện ở trạm điều khiển của đội bay.

## Xem thời tiết trước khi bay ở đâu?

- Đầu tab **Điều phối** có thời tiết tại các tủ drone: tủ mưa, gió mạnh, chưa có dự báo hoặc bị tạm dừng được đưa lên đầu.
- Chi tiết đơn có **Thời tiết tuyến bay**: gió, gió giật, mưa tại tủ gửi và tủ nhận.
- Ngưỡng mặc định (admin chỉnh được): gió ≤ 30 km/h, giật ≤ 40 km/h, tầm nhìn ≥ 1.500 m, không mưa; xét dự báo 30 phút tới.
- Trời chuyển xấu **khi drone đang bay**: đơn không tự đóng, nhưng bạn, admin và khách được báo. Đội bay theo dõi, cho hạ cánh an toàn hoặc quay về trạm nếu cần.

## Các chặng bay chuyển như thế nào?

- Thứ tự: đang khởi phóng → đã rời trạm → đang trên đường → sắp tới tủ nhận → đã tới tủ nhận → hàng đã vào ô.
- Drone **đang gửi tín hiệu** thì chặng tự cập nhật theo vị trí. Không có tín hiệu thì bạn bấm **Xác nhận** từng chặng; khách thấy chặng mới ngay và không hoàn tác được.
- Chặng chỉ đi tới, không lùi. "Hàng đã vào ô" chỉ xác nhận được từ "đã tới tủ nhận".
- App báo chặng vừa đổi thì tải lại trước khi xác nhận, vì tín hiệu bay có thể đã đẩy sang chặng sau.
- Đơn **thử nghiệm (DEMO)** tự chuyển chặng theo bộ giả lập, không xác nhận tay được.

## Thả hàng vào ô và nắp trượt hoạt động ra sao?

1. Drone tới tủ nhận, camera nhận đúng mã ArUco của ô trong đơn.
2. Hệ thống gửi lệnh mở nắp. Chỉ khi tủ báo nắp **đã mở xong** drone mới nhả hàng.
3. Drone báo đã nhả xong, hệ thống gửi lệnh đóng nắp. Tủ báo đóng xong thì đơn chuyển sang sẵn sàng lấy hàng và cấp mã cho người nhận.

Tủ chưa xác nhận lệnh thì hệ thống gửi lại (mặc định tối đa 5 lần). Hết số lần mà nắp không mở hoặc không đóng được, đơn báo đang gặp sự cố: cho drone **quét lại mã** để mở phiên mới, hoặc báo chuyến bay thất bại. Nắp không đóng sau khi thả thì phải kiểm tra tại tủ.

Hai chế độ thử — mô phỏng nhận diện trong phòng và chế độ thử nắp — do admin bật riêng, mặc định tắt. Khi bật chế độ thử nắp, camera không xử lý giao hàng của đơn.

## Giao xong drone bay về trạm, xác nhận đã về thế nào?

- Hàng vào ô xong, drone chuyển **Đang bay về trạm** (trạm nhà của drone). Lúc này drone chưa nhận đơn mới, chưa đổi trạng thái tay được (chỉ báo **Lỗi** được), cũng chưa xoá hay chuyển bảo trì được.
- Thẻ đơn trong tab **Điều phối** vẫn hiện đơn đó (kể cả khi người nhận đã lấy hàng), kèm dòng "đang bay về" và hạn về. Thông báo chặng về nằm trong mục **Thông báo**, bấm vào sẽ mở tab Điều phối. KTV **đã phóng chuyến** thấy nút **Drone đã về trạm**: bấm khi drone đã đáp. Drone có Pi gửi pin (đọc từ Pixhawk trong 60 giây gần nhất) thì hộp hiện sẵn **Pin hiện tại**, chỉ cần bấm xác nhận; số trên drone khác thì bấm **Sửa số pin** và nhập. Drone không gửi pin thì đọc % pin trên drone, nhập vào ô (ô để trống, không điền sẵn pin lúc phóng) rồi xác nhận.
- Drone đang gửi tín hiệu mà đáp trong bãi đáp của trạm nhà thì hệ thống **tự xác nhận**, không cần bấm. Đơn thử nghiệm (DEMO) cũng tự xác nhận, trừ khi drone thật đang gửi tín hiệu (khi đó chờ drone đáp hoặc bạn bấm xác nhận).
- Pin bằng hoặc dưới ngưỡng nhận đơn (mặc định 20 %) thì drone chuyển **Đang sạc**, còn lại về **Sẵn sàng**.
- Quá hạn (mặc định 30 phút từ lúc thả hàng, admin chỉnh ở Flight control) mà chưa ai xác nhận: drone chuyển **Lỗi** kèm phiếu sự cố, bạn và admin được báo. Drone về rồi vẫn bấm **Drone đã về trạm** để ghi nhận; drone giữ **Lỗi** tới khi phiếu sự cố hoàn tất.
- **KTV tủ phụ trách trạm nhà** của drone cũng được báo và có nút **Drone đã về trạm** trên app KTV tủ (tab **Kiểm tra tủ**): ai đứng ở trạm thấy drone đáp trước thì bấm, pin hiện sẵn hoặc nhập tay như bạn. Ai bấm trước thì chuyến được ghi nhận; KTV tủ bấm thì bạn nhận thông báo "Drone đã về trạm".
- Bạn hết ca hoặc không liên lạc được thì admin xác nhận thay ở chi tiết hành trình trên web.
- Đơn của khách không bị ảnh hưởng: kiện đã nằm trong ô và người nhận lấy hàng như bình thường.

## Huỷ nhiệm vụ trước khi bay

- Dùng được khi nhiệm vụ **chờ nạp** hoặc **sẵn sàng phóng**: bấm **Hủy trước khi bay**, chọn **Thời tiết xấu**, **Drone lỗi**, **Bãi đáp không sẵn sàng**, **Lý do vận hành** hoặc **Khác** (bắt buộc ghi chú).
- Đơn huỷ, người gửi được ghi yêu cầu hoàn tiền, bạn mang kiện trả lại.
- Chọn **Drone lỗi** thì drone chuyển **Lỗi** và mở phiếu; lý do khác thì drone về **Sẵn sàng**.
- Đã phóng thì không huỷ được, dùng **Báo chuyến bay thất bại**.

## Drone lỗi trước khi phóng có đổi drone khác được không?

- Được: bấm **Đổi drone**, chọn drone khác đang sẵn sàng **tại tủ gửi**. Kiện phải được nạp và kiểm lại trên drone mới.
- Drone cũ về Sẵn sàng, trừ khi nó đã sang Lỗi hoặc Bảo trì.
- Phụ phí đã tính ở lần nạp trước không bị tính lại.
- Không còn drone nào thì bấm **Giao không hoàn tất**.

## Báo chuyến bay thất bại hoặc giao không hoàn tất

- Trước khi phóng: **Giao không hoàn tất** kèm lý do. Khách được ghi yêu cầu hoàn tiền, drone đang giữ về Sẵn sàng.
- Đã phóng: **Báo chuyến bay thất bại**. Đơn đóng, drone chuyển **Lỗi** để kiểm tra trước khi bay lại.
- Không hoàn tác được. Người gửi và người nhận nhận email; chỉ KTV đang giữ việc của đơn hoặc admin làm được.
- Kiện rơi khỏi drone thì **không** dùng hai nút này, dùng **Báo rơi kiện**.

## Trả kiện cho người gửi khi đơn không giao được

- Nhóm **Chờ trả kiện cho người gửi** luôn hiện trong tab Điều phối, không theo bộ lọc.
- Trả tận tay người gửi rồi bấm **Xác nhận đã trả kiện**, có thể ghi chú. Chỉ xác nhận khi kiện đã về tay người gửi.
- Chỉ KTV đang giữ kiện hoặc admin xác nhận được. Người gửi nhận thông báo đã trả kiện.

## Đơn báo "đang gặp sự cố" thì KTV làm gì?

- Đọc nhãn lý do trên thẻ đơn: thời tiết, trạm dừng, drone lỗi, hết drone, tủ gửi hoặc tủ nhận lỗi, bãi đáp, quá hạn phóng.
- Khắc phục: đổi drone, hoàn tất phiếu của drone hoặc bãi đáp, chờ thời tiết. Hết nguyên nhân thì đơn tự hết chặn và chạy tiếp.
- Bị chặn quá 30 phút (mặc định, admin chỉnh được) mà chưa xử lý thì đơn **tự đóng** và hoàn tiền khách. Đơn đang bay không tự đóng.
- Không khắc phục được thì chủ động bấm **Giao không hoàn tất**.

## Báo rơi kiện từ app như thế nào?

- Mở chi tiết đơn đang bay của bạn › **Giám sát camera trực tiếp** › **Báo rơi kiện**. Nhập **Mô tả quan sát**; ảnh chụp là tuỳ chọn khi camera mất kết nối, không dùng ảnh giả.
- Luồng giao dừng ngay. Vị trí, pin, độ cao tự ghi vào phiếu; không có số đo bay mới thì lưu vị trí ước theo tuyến.
- Drone chuyển **Lỗi** và có phiếu kiểm tra an toàn, giao cho KTV phụ trách drone nếu người đó trong ca, không thì cả đội cùng thấy.
- Theo dõi tiếp ở mục **Sự cố rơi kiện**: trạng thái drone quay về, vị trí rơi, việc thu hồi kiện.
- Băng cảnh báo hiện khi phải đưa drone về bằng tay. Drone đã về trạm thì báo admin xác nhận.

## KTV drone có phải đi thu hồi kiện không?

- Có thể. Người thu hồi là KTV đang trong ca gần điểm rơi nhất, gồm cả KTV drone **không có đơn hay chuyến bay** đang chạy và không ở mức Hạn chế SLA. Admin cũng phân công tay được.
- Mở nhiệm vụ từ **Sự cố rơi kiện**: **Nhận nhiệm vụ** › **Bắt đầu tìm kiếm** › **Ghi nhận kết quả tìm kiếm** (GPS, kết quả, tình trạng kiện, ghi chú, ít nhất 1 ảnh) › chờ admin xác minh › mang kiện tới trạm nhận kiện và xác nhận bàn giao.
- Đơn giao lại sau sự cố là đơn mới, kiện nằm sẵn tại trạm: KTV drone bấm **Tiếp nhận**, gán drone, nạp và phóng như bình thường, không có bước lấy hàng tận nhà.

## Đội bay: nhận, nhả phụ trách và đổi trạng thái drone

- **Nhận xử lý** để phụ trách drone chưa có KTV; **Nhả phụ trách** để bàn giao ca. Drone đã có người khác phụ trách thì không nhận được.
- **Đổi trạng thái**: Sẵn sàng, Đang sạc, Đang bảo trì (tạo phiếu bảo trì 1 lần cho bạn), Lỗi (phải ghi lý do, mở phiếu sự cố giao cho bạn). Phải đang phụ trách drone.
- Drone còn phiếu chưa xong thì chưa về Sẵn sàng hoặc Đang sạc. Drone đang bay thì dùng **Báo chuyến bay thất bại**.
- **Cập nhật pin %**: nhập tay 0–100 khi drone chưa gửi telemetry; telemetry tự cập nhật pin.
- **Nhật ký bảo trì**: xem và thêm ghi chú cho drone bạn phụ trách.
- **Lịch sử chuyến bay**: trong thao tác của drone bạn phụ trách; xem ở mục sau.
- Đổi KTV phụ trách drone (admin gán, hoặc bạn **Nhận xử lý** / **Nhả phụ trách**) thì **mọi lịch bảo trì định kỳ của drone chuyển theo người mới**. Phiếu sự cố cũ không chuyển theo.

## Xem lịch sử chuyến bay của drone ở đâu?

- Tab **Đội bay** › chọn drone bạn phụ trách › **Lịch sử chuyến bay**: "Các chuyến của <drone>, mới nhất trước", bấm **Xem thêm** để tải tiếp.
- Mỗi chuyến ghi giờ **Cất cánh**, giờ **Kết thúc**, **Pin lúc cất cánh** và KTV phụ trách chuyến (**Bạn phụ trách** hoặc tên KTV khác). Chuyến của chính bạn mở được chi tiết.
- Không có thông tin khách hàng trong lịch sử chuyến bay.
- Chỉ KTV phụ trách drone xem được; drone của người khác thì app báo "Chỉ KTV phụ trách drone này xem được lịch sử chuyến bay."
- Drone chưa bay lần nào thì ghi "Drone này chưa bay chuyến nào".

## Xem lại các đơn đã giao xong ở đâu?

- Tab **Điều phối** › nút **Đơn đã xong**: các đơn **hoàn tất, huỷ hoặc quá hạn** mà bạn đã phụ trách, mới nhất trước. Hàng đợi chính chỉ có đơn đang chạy nên đơn xong không còn ở đó.
- Chưa có đơn nào thì ghi "Bạn chưa có đơn nào đã xong".

## Nhật ký drone – tủ là gì?

- Trong chi tiết đơn bạn đang hoặc đã làm có mục **Nhật ký drone – tủ**: các thông điệp giữa drone và tủ của đơn (mở nắp, đóng nắp, nhả hàng, xác nhận…), mới nhất trước; bấm để xem từng bước.
- Dùng để xem chuyến bị kẹt ở bước nào: tủ chưa xác nhận mở nắp, drone chưa báo nhả hàng, nắp không đóng…
- Bước lỗi tô đỏ; bước thành công có ghi chú không bị tô đỏ. Chưa có thông điệp thì ghi "Chưa có thông điệp nào giữa drone và tủ".

## KTV drone tạm dừng bay ở một trạm thế nào?

- Trong khung thời tiết của trạm (đầu tab **Điều phối**) có nút **Tạm dừng bay ở trạm này**. Nút nằm trong khung của chính trạm đó để không nhầm trạm.
- Điều kiện:
  - Phải **đang trong ca** (ngoài ca nút ghi "Vào ca để tạm dừng bay ở trạm").
  - Chỉ trạm của drone bạn phụ trách hoặc hai đầu chuyến bạn đang chạy.
  - Chọn lý do (**Thời tiết xấu**, **Bãi đáp không an toàn**, **Lệnh cấm bay khu vực**, **Lý do vận hành**, **Lý do khác**) và **bắt buộc ghi chú** tình hình.
  - Không đặt giờ mở lại; không ghi đè lệnh dừng đang có.
- Dừng xong, drone không cất cánh hay hạ cánh ở trạm đó nữa. App báo "Đã tạm dừng bay ở trạm. Quản trị viên sẽ mở lại khi an toàn." Khung trạm hiện dòng "Trạm đang tạm dừng bay: <lý do>".
- **Chỉ quản trị viên mở lại** được. Mọi admin nhận thông báo ngay; trang **Điều khiển bay** trên web ghi tên **Người dừng**.
- Lỗi thường gặp:
  - "Vào ca trước khi tạm dừng bay ở trạm."
  - "Bạn chỉ tạm dừng được trạm của drone mình phụ trách hoặc trạm của chuyến mình đang chạy."
  - "Trạm này đang tạm dừng bay rồi."
  - "Ghi rõ vì sao cần dừng bay ở trạm."

## Phiếu sự cố drone: nhận, gia hạn, trả, hoàn tất

- Tab **Sự cố**: tìm theo mã phiếu, tiêu đề, drone, người báo, mã đơn; lọc **Giao cho tôi**, **Chưa phân công**, theo drone, theo thời gian. Phiếu gửi trực tiếp cho bạn hiện ở đầu.
- **Nhận xử lý** cần đang trong ca và chưa giữ từ 3 phiếu trễ hạn (mặc định, admin chỉnh được).
- Hồ sơ phiếu: thêm bước và ảnh tiến độ, **Nghiệm thu & hoàn tất sự cố**, **Gia hạn SLA**, **Trả lại phiếu** (bắt buộc lý do).
- Gia hạn mặc định tối đa 2 lần, mỗi lần ≤ 24 giờ, bắt buộc lý do; hết lượt thì liên hệ admin.
- Chỉ người được giao hoặc admin hoàn tất được. Phiếu cuối cùng của drone đóng thì drone tự về hoạt động.

## Bảo trì định kỳ drone

- Tab **Định kỳ**: lịch do admin tạo cho các drone bạn phụ trách, gom theo drone. Lọc theo drone và theo trạng thái: **Tất cả**, **Đang hiệu lực**, **Chưa bắt đầu**, **Đã kết thúc**, **Đã chuyển KTV**, **Kiểm tra thay**.
- Bấm **Kiểm tra** để chấm checklist; nút khoá khi lịch của KTV khác, kỳ đã giao người khác làm thay, hoặc còn phiếu chưa hoàn tất. Chưa tới hạn thì chưa ghi được.
- Chấm đủ mọi mục. Đạt hết: dời hạn và drone về hoạt động nếu không còn gì chặn. Có mục không đạt: drone chuyển **Lỗi**, hệ thống mở phiếu giao cho bạn; hoàn tất phiếu lịch mới dời hạn.
- Nhắc lịch lúc 07:00 sáng cho lịch tới hạn hoặc còn trong 24 giờ (mặc định, admin chỉnh được).

## Ai làm lịch bảo trì định kỳ của drone? Kiểm tra thay là gì?

- Từ 04/12/2026 **KTV của lịch luôn là KTV phụ trách drone**. Bạn nhận phụ trách drone thì mọi lịch của drone chuyển sang bạn; nhả phụ trách thì lịch rời khỏi bạn (hiện ở **Đã chuyển KTV**, chỉ xem).
- Kỳ kiểm tra **quá hạn** mà KTV phụ trách drone chưa làm: admin có thể giao **riêng kỳ đó** cho KTV khác làm thay 1 lần. Kỳ chưa quá hạn thì không giao thay được.
- KTV làm thay thấy kỳ đó ở phần **Kỳ được giao kiểm tra thay** (nhãn **Kiểm tra thay 1 lần**); làm xong đổi thành **Đã kiểm tra thay**. Các kỳ sau quay về KTV phụ trách drone.
- Trong kỳ giao thay chỉ người làm thay ghi kết quả được. KTV phụ trách drone được báo kỳ đó giao cho ai; các kỳ sau vẫn do họ làm.
- Lịch sử: người làm thay chỉ thấy lượt gần nhất trước khi được giao và lượt của mình; KTV phụ trách và admin thấy mọi lượt, lượt làm thay có nhãn **KTV thay thế**.
- App KTV drone không có lịch sử bảo trì riêng của drone và không có nút xin dời lịch; cần thì liên hệ admin.

## Công cụ bay: lập kế hoạch và telemetry dùng thế nào?

- **Lập kế hoạch bay**: vẽ điểm bay trên bản đồ, sửa độ cao và lệnh từng điểm, đặt HOME, lưu thư viện, nhập file, xuất file .waypoints hoặc JSON cho trạm điều khiển.
- **Telemetry & điều khiển**: kết nối flight controller qua MAVLink (UDP hoặc TCP) để xem vị trí và HUD. **Chỉ dùng với SITL hoặc kênh điều khiển riêng của đội bay** — hệ thống Lock.R không điều khiển drone giao hàng.
- Lệnh ARM / DISARM, RTL, LOITER, GUIDED, AUTO, TAKEOFF lệnh nào cũng hỏi xác nhận. Cất cánh từ app giới hạn 1–30 m.
- Drone bạn phụ trách đang giao hàng thì lệnh tay bị **khoá**. Chỉ mở khoá khi chắc chắn kết nối hiện tại không phải drone đó.

## Giám sát camera và telemetry khi drone đang bay

- Chi tiết đơn đang bay hiện pin, chế độ bay, độ cao, tốc độ, hướng, số vệ tinh và giờ đo. "Cũ / mất kết nối" nghĩa là số liệu không còn mới.
- "Camera gateway chưa khả dụng" nghĩa là chưa có hình trực tiếp; vẫn báo sự cố thủ công và chụp ảnh thật được.
- Vị trí ghi "Ước theo tuyến bay" không phải GPS; nhãn "Mô phỏng" là dữ liệu thử nghiệm.

## Drone không nhận mã ArUco hoặc không nhả hàng

- Kiểm tra camera trên drone có hình, ống kính sạch, đủ sáng, mã trên nóc tủ không bong, không bị che và đúng mã của ô trong đơn.
- Drone chỉ xử lý đúng ô trong nhiệm vụ của nó; mã của ô khác bị bỏ qua.
- Bộ điều khiển trên drone phải có mạng và **đúng giờ**: giờ lệch quá nhiều thì hệ thống bỏ qua tín hiệu của drone.
- Drone báo nhả hàng thất bại: không tự đóng đơn; giữ an toàn khu vực, kiểm tra cơ cấu nhả, báo admin.
- Không thử cơ cấu nhả khi có người đứng dưới. Thử trên bàn phải tháo cánh quạt.

## Hồ sơ, SLA và thông báo của KTV drone

- Hồ sơ: ảnh, họ tên, số điện thoại, ngôn ngữ, **Đổi vai trò** nếu có nhiều vai trò. Chạm ảnh đại diện để xem hiệu suất, đánh giá và bậc SLA.
- Bậc SLA theo số phiếu trễ (mặc định, admin chỉnh được): **Cảnh báo SLA** từ 1, **Hạn chế nhận việc** từ 3, **Đình chỉ** từ 5.
- Thông báo: lời mời hoặc việc được gán lấy hàng, việc bị thu hồi hoặc chuyển người, đơn bị huỷ hay đóng, phiếu sự cố mới, phiếu được giao, lịch tới hạn, kỳ kiểm tra được giao làm thay hoặc bị giao cho người khác, nhiệm vụ thu hồi kiện.
- Nhận việc, từ chối, đã lấy hàng, không lấy được, gán drone, nạp, phóng, xác nhận chặng, huỷ, thất bại, đổi drone, trả kiện, báo rơi kiện đều được ghi nhật ký thao tác.
