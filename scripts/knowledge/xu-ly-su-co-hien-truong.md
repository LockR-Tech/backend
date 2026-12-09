# Xử lý sự cố phần cứng và kết nối tủ tại hiện trường

## Trước khi động vào tủ cần an toàn những gì?

Tài liệu dành cho kỹ thuật viên và quản trị viên.

- Ngắt đúng nguồn của phần định sửa: nguồn khoá và nguồn motor nắp tách riêng với nguồn bộ điều khiển.
- **Không rút nguồn ngang bộ điều khiển** khi đang chạy: dễ hỏng dữ liệu và kiosk trắng trang. Cần tắt máy thì nhờ quản trị kỹ thuật tắt đúng cách.
- Chạy nắp trượt phải có người đứng nhìn, không để tay trên ray. Có tiếng motor gằn hoặc nắp kẹt thì bấm **Dừng** ngay.
- Không mở ô đang có đồ của khách nếu chưa có phiếu và lý do. Mở khẩn cấp luôn được ghi nhật ký.
- Sửa lớn thì đưa tủ vào **Bảo trì** hoặc chặn cả tủ trước, tránh khách đặt đơn giữa chừng.

## Kiểm tra nhanh tình trạng tủ ở đâu?

- App KTV › **Kiểm tra tủ**: tủ trực tuyến hay mất kết nối, trạng thái từng ô, cảm biến cửa, bãi đáp.
- App KTV › **Thiết bị IoT**: tín hiệu cuối của bộ điều khiển, nhật ký 30 sự kiện gần nhất.
- Web admin › chi tiết tủ: tab **Thiết bị**, tab **Nhật ký** (kết nối, mở khoá, lỗi phần cứng).
- Web admin › **Điều khiển tủ**: mở từng ô, chạy nắp, xem nhật ký lệnh gửi tới bộ điều khiển.

## Tủ báo mất kết nối: kiểm tra theo thứ tự nào?

Bộ điều khiển gửi tín hiệu mỗi 60 giây; quá khoảng 150 giây không có tín hiệu thì tủ bị coi là mất kết nối.

1. Đèn nguồn và màn hình: có điện không, adapter và dây nguồn chắc không.
2. Mạng: router hoặc Wi-Fi tại chỗ còn vào Internet không; dây mạng hoặc tín hiệu Wi-Fi. Mạng công cộng có trang đăng nhập hoặc chặn thiết bị lạ thường làm tủ không vào được.
3. Kiosk: màn hình khách còn chạy nhưng báo "Không kết nối được máy chủ" thì lỗi ở mạng, không phải ở ô.
4. Có mạng mà vẫn mất kết nối: dùng **Khởi động lại bộ điều khiển** trong app. Kết quả "Tủ không phản hồi" nghĩa là lệnh cũng không tới được tủ, cần xử lý nguồn hoặc mạng tại chỗ.
5. Vẫn không được: chặn cả tủ bằng phiếu sự cố và báo quản trị kỹ thuật.

Tủ mất kết nối thì khách không mở ô từ xa được; mở bằng Bluetooth có thể vẫn dùng được khi đứng sát tủ.

## Khởi động lại bộ điều khiển từ app thì điều gì xảy ra?

- Chỉ khởi động lại **tiến trình điều khiển tủ**, không khởi động lại cả máy. Trong lúc đó tủ tạm không mở ô; kiosk vẫn hiện.
- "Bộ điều khiển tủ đã nhận lệnh và đang khởi động lại": chờ tủ gửi tín hiệu lại rồi mở thử một ô trống.
- "Tủ không phản hồi lệnh khởi động lại": kiểm tra nguồn và mạng.
- "Không gửi được lệnh": thử lại sau ít phút, vẫn lỗi thì báo quản trị kỹ thuật.
- Chỉ khởi động lại được thiết bị đã gắn với tủ và thuộc tủ bạn phụ trách.

## Màn hình kiosk đen, xám hoặc trắng trang

- **Đen hẳn**: kiểm nguồn màn hình, dây hình, đầu chuyển có lỏng không. Cắm lại chắc rồi chờ vài giây.
- **Màu xám sau khi bật máy**: máy đang khởi động; chờ vài phút. Không tự hết thì khởi động lại máy đúng cách.
- **Trắng trang sau khi mất điện**: bản kiosk có thể hỏng do mất điện đột ngột; báo quản trị kỹ thuật cài lại bản kiosk.
- **Hiện ô đăng nhập thay vì kiosk**: chế độ tự đăng nhập bị mất; báo quản trị kỹ thuật.
- **Hình lệch, kiosk chỉ chiếm một phần màn hình**: thường do bật nguội màn chưa lên kịp; khởi động lại khi màn đã có nguồn.
- Trong lúc chờ, khách vẫn mở ô được bằng ứng dụng nếu tủ còn mạng.

## Kiosk chạm không ăn hoặc không gõ được số

- Kiểm dây cảm ứng của màn hình.
- Chạm được nút nhưng không gõ được mã, số điện thoại: bàn phím ảo phải tự hiện khi chạm vào ô nhập. Không hiện thì tải lại kiosk.
- Vuốt không cuộn được: màn đang nhận chạm như chuột; báo quản trị kỹ thuật chỉnh lại.

## Kiosk báo "Hệ thống đang bận" hoặc "Không kết nối được máy chủ"

- **"Hệ thống đang bận, chưa kiểm tra được mã. Vui lòng thử lại."**: mã chưa được kiểm tra, **không bị tính là nhập sai**. Khách bấm thử lại.
- **"Không kết nối được máy chủ"**: mất mạng hoặc máy chủ gián đoạn. Kiểm mạng của tủ; các tủ khác cũng báo thì lỗi ở máy chủ, báo admin.
- **Mã sai hoặc hết hạn**: khác hai trường hợp trên. Nhập sai liên tiếp 5 lần thì kiosk / ô đó tạm khoá 15 phút (mặc định, admin chỉnh được) và mã được kiểm chậm lại: sau mỗi lần sai phải đợi 20 giây, **mã đúng vẫn mở**. Khách có mã đúng đợi ít giây rồi nhập lại; quên mã thì chủ đơn đổi mã PIN trong app.

## Kiosk hiện màn "Bộ điều khiển chưa gán vào tủ"

- Nghĩa là bộ điều khiển này chưa thuộc tủ nào nên tủ chưa nhận đơn.
- Màn hiện mã QR gán và địa chỉ MAC. Trong app: **Lắp đặt tủ** › hồ sơ › **Gán bộ điều khiển** › **Quét QR** hoặc **Chọn trong danh sách**.
- Bộ điều khiển phải có mạng trước. Gán xong tủ tự cài sơ đồ ô, mở thử từng ô rồi chuyển sang màn khách.

## Gán bộ điều khiển báo lỗi thì xử lý thế nào?

- **Mã QR / MAC không hợp lệ**: quét đúng mã trên màn kiosk của tủ.
- **Hệ thống chưa thấy bộ điều khiển**: bật nguồn, nối mạng, chờ khoảng 1 phút.
- **Bộ điều khiển đang gắn với tủ khác**: gỡ ở tủ kia trước, trên web admin.
- **Bộ điều khiển đang mất kết nối**: kiểm nguồn và mạng.
- **Tủ chưa có ô nào**: admin tạo ô trên web trước.
- **Tủ có ô số vượt số ô thiết bị điều khiển được**: sửa sơ đồ ô cho khớp phần cứng.
- Cài sơ đồ ô báo PARTIAL hoặc FAILED: xem kết quả từng ô rồi **Gán lại**.

## Một ô không mở được: chẩn đoán từng bước

1. App báo kết quả gì?
   - **Tủ không phản hồi lệnh mở**: lỗi kết nối, xem mục tủ mất kết nối. Ô có thể chưa mở.
   - **Không gửi được lệnh mở tới tủ**: lỗi đường truyền; ô chưa mở, thử lại.
   - **Lỗi phần cứng** (kẹt, khoá không phản hồi): ô bị đánh dấu **Hỏng** và tự mở phiếu.
2. Nghe tiếng ở ô: có tiếng khoá giật mà cửa không bật là kẹt cơ khí, cửa bị đè hoặc đồ chèn. Không có tiếng là chưa có điện tới khoá.
3. Mở thử các ô khác: cả hàng hay cả tủ không mở là nguồn khoá; chỉ một ô là dây, khoá hoặc relay của ô đó.
4. Sửa xong, mở thử 2–3 lần, đóng kín cửa, rồi nghiệm thu phiếu.

Ô có đồ thì chọn phương án chuyển ô, bàn giao hoặc niêm phong trước khi sửa lâu.

## Khoá hoặc relay của ô: dấu hiệu và cách xử lý

- **Relay có tiếng tách, khoá không giật**: kiểm dây khoá, đầu nối, cầu chì.
- **Khoá nóng hoặc có điện liên tục**: ngắt nguồn khoá ngay, báo quản trị kỹ thuật; thường do mức kích relay sai hoặc relay dính.
- **Cả loạt khoá giật khi vừa cấp điện**: mức kích relay sai cấu hình; dừng sử dụng tủ, báo quản trị kỹ thuật.
- **Bộ điều khiển khởi động lại mỗi khi khoá nhả**: nguồn yếu hoặc thiếu linh kiện chống xung ở khoá.
- **Mở nhầm ô**: thứ tự dây hoặc cấu hình chân không khớp số ô. Chặn cả tủ, nhờ admin kiểm **Cấu hình phần cứng**.
- Cấu hình chân, thời gian kích và nắp chỉ **admin** sửa và áp dụng được.

## Cảm biến cửa báo sai

- **Cửa đóng mà báo đang mở**: cửa chưa sập hết, lệch cữ, dây tín hiệu lỏng hoặc đứt.
- **Cửa mở mà báo đóng**: cảm biến hoặc khoá kẹt, hoặc chiều tín hiệu cấu hình ngược.
- **Chưa có tín hiệu**: tủ chưa báo lần nào, hoặc ô chưa nối cảm biến.
- **Mở xong vẫn báo lỗi dù cửa bật**: tủ yêu cầu cảm biến xác nhận cửa mở; cảm biến hỏng thì lệnh mở bị coi là thất bại và ô có thể bị đánh dấu hỏng.
- Sửa xong mở, đóng tay vài lần và xem trạng thái cửa trong **Kiểm tra tủ** đổi theo.

## Nắp trượt trên nóc không chạy hoặc chạy sai

- **Lệnh mở ô không bao giờ chạy nắp.** Nắp chỉ chạy bằng lệnh nắp: luồng drone, trang **Điều khiển tủ**, hoặc bước thử nắp trong hồ sơ lắp đặt.
- **Không chạy, không có tiếng**: nguồn motor, dây từ bộ điều khiển tới driver, trục chưa bật trong cấu hình. Đọc lý do tủ báo trong nhật ký lệnh.
- **Rung hoặc kêu mà không quay, khựng giữa ray**: motor thiếu lực ở tốc độ đó, ray kẹt hoặc bẩn. Vệ sinh ray; nhờ admin giảm tốc độ ở **Điều khiển tủ** › **Chỉnh thông số**.
- **Chạy ngược chiều**: chiều mở cấu hình sai, nhờ admin chỉnh cấu hình; không tự đảo dây.
- **Dừng không đúng chỗ** (không có công tắc hành trình): tủ đếm bước để biết vị trí; đẩy tay nắp, mất điện giữa chừng hay trượt bước làm sai vị trí. Chạy **Về gốc** để lấy lại mốc rồi thử mở, đóng.
- Một lượt mở hoặc đóng hết ray có thể mất vài chục giây; chờ tủ báo xong trước khi gửi lệnh khác.

## Nắp hoặc bãi đáp lỗi khi drone đang giao

- Drone chỉ nhả hàng khi tủ báo nắp đã mở xong. Nắp không mở: đơn báo sự cố, đội bay cho drone quét lại mã hoặc báo chuyến bay thất bại.
- Nắp không đóng sau khi thả: kiểm tra tại tủ, có thể đóng tay bằng lệnh ở **Điều khiển tủ** khi chắc chắn không có vật cản.
- Bãi đáp bẩn, mã ArUco bong hoặc mặt đáp hỏng: chuyển bãi đáp sang **Hỏng** hoặc **Đang bảo trì** để hệ thống ngừng nhận và ngừng phóng drone tới tủ. Xong thì chuyển lại **Hoạt động tốt**.
- Dán lại mã phải đúng mã đã gán cho ô đó; admin xem mã ở chi tiết tủ.

## Bluetooth không thấy tủ hoặc mở ô bằng Bluetooth lỗi

- **Không thấy tủ qua Bluetooth**: đứng sát tủ (dưới 2 m), bật Bluetooth; điện thoại Android 11 trở xuống cần bật Vị trí (GPS).
- **App chưa được cấp quyền Bluetooth** hoặc điện thoại không hỗ trợ: cấp quyền, dùng app Android hoặc iOS (bản web không dùng được).
- **Tủ chưa bật chức năng mở ô qua Bluetooth**: phần mềm bộ điều khiển cần cập nhật.
- **Mã hết hạn hoặc đã dùng**: bấm mở lại để lấy mã mới; mã chỉ dùng một lần và sống ngắn. Điện thoại cần có mạng để xin mã.
- **Tủ chưa tải được khoá kiểm mã**: tủ cần có mạng ít nhất một lần.
- **Bạn đang kết nối nhầm tủ** hoặc **Tủ chưa được gán trên hệ thống**: kiểm đúng tủ, đúng gán.
- **Ô không có khoá điện nối vào bộ điều khiển** hoặc **khoá điện không phản hồi**: xử lý như ô không mở được.
- Mục thử Bluetooth chỉ hiện với tài khoản admin cấp quyền khi chế độ thử đang bật.

## Phần mềm tủ cập nhật thế nào?

- Tủ đã cài tự cập nhật sẽ tự lấy bản mới trong khoảng **5 phút** sau khi phát hành. Chỉ giao diện kiosk đổi thì kiosk tải lại; phần điều khiển đổi thì tiến trình điều khiển khởi động lại ngắn.
- Bản kiosk lỗi khi dựng thì tủ **giữ bản đang chạy**.
- Tủ có chỉnh sửa tay chưa lưu thì bỏ qua cập nhật để không mất cấu hình.
- Tủ chưa cài tự cập nhật phải nhờ quản trị kỹ thuật cập nhật tay.
- Vừa cập nhật mà kiosk báo lỗi: chờ vài phút, tải lại kiosk; chưa hết thì báo kèm phiên bản hiện trên màn gán hoặc ở tab **Thiết bị**.

## Mã QR hoặc PIN đúng mà kiosk vẫn từ chối

- **Đơn chưa thanh toán**, **hết giờ thuê / quá hạn**: khách thanh toán hoặc gia hạn trong app rồi thử lại.
- **Mã đã đổi**: sau khi đổi PIN, điều chuyển ô hoặc xác nhận bỏ hàng, mã cũ hết hiệu lực; dùng mã mới nhất trong đơn.
- **Ô đang bị tạm khoá** do nhập sai nhiều lần: chờ hết thời gian hoặc cấp lại PIN.
- **Ô được xác nhận hỏng**: khách không mở bằng mã được cho tới khi phiếu xử lý xong.
- **Sai tủ**: mã chỉ dùng cho đúng ô của đơn.

## Khi nào phải gọi quản trị kỹ thuật?

- Khoá có điện liên tục, có mùi khét hoặc khói: ngắt nguồn ngay, chặn cả tủ.
- Cần sửa cấu hình chân, nắp, hoặc cài lại máy.
- Kiosk trắng trang, hiện ô đăng nhập, hoặc máy không khởi động.
- Nhiều tủ cùng mất kết nối: khả năng lỗi máy chủ hoặc đường truyền chung.
- Nghi lộ mã, mở ô trái phép hoặc tủ bị phá.
- Báo kèm: tên tủ, số ô, giờ xảy ra, câu lỗi nguyên văn, ảnh và mã phiếu `RPT-…`.
