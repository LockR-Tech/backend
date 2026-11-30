# Cấu hình nghiệp vụ, chế độ demo và kho tri thức cho Quản trị viên

Tài liệu nội bộ cho **Quản trị viên (ADMIN)**: sửa giá và quy tắc, tắt / bật chế độ demo, quản lý kho tri thức của trợ lý hỏi đáp.

## Đổi giá, phí, thời hạn ở đâu và các bước lưu

1. **Hệ thống** › **Cấu hình nghiệp vụ** (`/admin/settings`), chọn một trong 8 nhóm: **Đơn hàng & giá**, **Tủ & bảo trì**, **Thanh toán**, **Thiết bị IoT**, **Xác thực**, **Khách hàng thân thiết**, **Cửa hàng**, **Trợ lý hỏi đáp**.
2. Tìm quy tắc bằng ô tìm (tên, mã, mô tả) hoặc **Lọc nhanh** theo mục.
3. Sửa giá trị; dòng đổi màu vàng **Chưa lưu**. Giá trị ngoài giới hạn báo đỏ và không lưu được.
4. Bấm **Lưu thay đổi**, đọc hộp xác nhận cũ → mới, **Xác nhận lưu**.

Các giá trị trong một lần lưu được áp cùng lúc: một giá trị bị từ chối thì cả lô không áp dụng. Giá và phí của ba dịch vụ còn sửa được ở trang **Dịch vụ** (`/admin/services`).

## Đổi quy tắc thì có hiệu lực khi nào, đơn cũ có bị ảnh hưởng không

- Có hiệu lực ngay, chậm nhất khoảng 30 giây; không cần khởi động lại.
- **Giá và phí**: áp cho đơn tạo **sau khi lưu**; đơn đã tạo giữ giá cũ. Phí quá giờ, hạn tự huỷ, hạn chuyển kho thì tác vụ tự động dùng giá trị mới cho cả đơn đang có.
- Chính sách bồi thường sự cố lấy theo lúc khách đặt đơn.
- App và kiosk đọc các quy tắc có nhãn **Công khai** rồi nhớ tạm: khách đang mở app có thể thấy giá cũ một lúc, nhưng máy chủ luôn tự tính tiền theo giá mới.
- Đổi giá nên làm lúc ít khách, báo đội hỗ trợ trước, và kiểm lại bằng một đơn thử.

## Lọc nhanh theo mục và tìm quy tắc

- Thanh **Lọc nhanh** ngay trên danh sách: bấm một mục (ví dụ **Giá & phí**, **Thời hạn & tự động hoá**) để chỉ xem quy tắc của mục đó; bấm lại hoặc **Bỏ lọc** để xem tất cả. Thanh bám theo khi cuộn.
- Số bên cạnh tên mục là số quy tắc (đang tìm thì là số quy tắc khớp); số màu cam là thay đổi chưa lưu trong mục.
- Đang lọc một mục mà từ khoá chỉ khớp ở mục khác: bấm **Xem … quy tắc khớp ở mục khác**.
- "… thay đổi đang bị ẩn bởi bộ lọc hoặc ô tìm kiếm": vẫn được lưu cùng, nên bỏ lọc để xem lại trước khi lưu.
- Mục đang lọc nằm trên địa chỉ trang nên tải lại hoặc gửi link vẫn giữ; đổi tab nhóm thì bỏ lọc.

## Khôi phục mặc định và xem ai đã đổi quy tắc

- Quy tắc khác mặc định có nhãn **Đã tuỳ chỉnh** và nút **Khôi phục mặc định** (có hỏi lại; thay đổi chưa lưu của dòng đó bị bỏ). **Hoàn tác** chỉ bỏ phần chưa lưu.
- **Lịch sử thay đổi** của nhóm, hoặc **Xem lịch sử** của từng quy tắc: cũ → mới, ai đổi, lúc nào, kể cả lần khôi phục mặc định.
- Rời trang khi còn thay đổi chưa lưu thì trang hỏi lại.
- Sự cố sau khi đổi quy tắc: mở lịch sử, tìm lần đổi gần thời điểm sự cố, đặt lại giá trị cũ rồi lưu.
- Nhóm báo **Dịch vụ chưa hỗ trợ cấu hình**: dịch vụ đó đang không phản hồi hoặc chưa có quy tắc; thử **Kiểm tra lại** sau.

## Quy tắc nào nên cẩn thận khi đổi

- **Đơn hàng & giá**: giá thuê theo ngày là trần của phần giờ lẻ; đặt 0 là bỏ giá ngày. «Nhả ô quá hạn sau» = 0 thì đồ không bao giờ tự vào kho. «Tự động dời hàng thuê tủ về kho» đổi hẳn cách xử lý đồ của khách thuê.
- **Tủ & bảo trì**: hạ SLA làm nhiều KTV trễ hạn và bị chặn nhận việc ngay. «Thời gian giữ chỗ ô» nên lớn hơn hoặc bằng «Tự huỷ đơn chưa bỏ hàng sau».
- **Thanh toán**: tắt phương thức cuối cùng thì khách không trả tiền được.
- **Thiết bị IoT**: thời gian chờ tủ phản hồi quá ngắn làm lệnh mở bị coi là thất bại.
- **Xác thực**: rút ngắn hạn mã quá mức khiến khách không kịp nhập.
- **Drone**: ngưỡng thời tiết theo khung drone và giấy phép bay, không nới để "cho bay được".

## Cụm Giả lập & demo: vận hành thật phải tắt những gì

- Thẻ **Giả lập & demo** ở đầu trang Cấu hình nghiệp vụ gom các công tắc: nút giả lập thanh toán, drone DEMO, tủ demo, điểm gửi demo, thử mở ô qua Bluetooth, mở thử ô bằng QR, thử nắp trượt ArUco.
- Trạng thái đúng khi phục vụ khách thật: **Đã tắt hết — vận hành chính thức**. Bấm **Tắt toàn bộ (vận hành chính thức)**, hộp xác nhận liệt kê đúng các mục sẽ tắt.
- **Bật chế độ demo** bật lại 5 mục demo. Hai công cụ **mở thử ô bằng QR** và **thử nắp trượt** điều khiển tủ thật nên phải bật riêng từng công tắc và tắt ngay sau khi thử.
- Bật **nút giả lập thanh toán** nghĩa là người dùng "trả tiền" mà không có tiền thật, vẫn tính doanh thu và tích điểm. Không bao giờ để bật khi có khách thật.
- Tủ / điểm gửi demo tắt thì chỉ admin và tài khoản demo thấy; đơn mới của khách thường vào tủ demo bị từ chối.
- Kiểm tra cụm này trước mỗi lần mở bán và sau mỗi buổi demo.

## Cho phép thử mở ô bằng QR và Bluetooth

- **Mở thử ô bằng QR** (mở ô không cần đơn): bật công tắc, điền **Tài khoản được mở thử** và **Tủ được mở thử** ở Cấu hình nghiệp vụ › **Thiết bị IoT** › «Thử tủ». Danh sách là 0 nghĩa là chưa cho ai / chưa cho tủ nào. Thử xong tắt.
- **Thử mở ô qua Bluetooth**: cấp từng tài khoản ở chi tiết tủ › tab **Thiết bị** › **Cho tài khoản thử**; người đó thấy nút Bluetooth ở trang Hồ sơ của app và mở được ô của tủ đó khi đứng cạnh. **Thu quyền** khi xong; mã đã cấp hết hạn sau tối đa 2 phút.
- Công tắc Bluetooth tắt thì mục thử ẩn với mọi người nhưng quyền đã cấp vẫn giữ để bật lại.
- Thử mở ô thật: tủ trống, có người đứng cạnh, mọi lần mở đều ghi nhật ký.

## Kho tri thức là gì và trợ lý trả lời thế nào

- Trợ lý hỏi đáp trong app chỉ trả lời dựa trên **tài liệu trong Kho tri thức** (`/admin/knowledge`) và, khi được hỏi về đơn của chính người hỏi, dữ liệu đơn của họ (không bao giờ kèm mã mở ô).
- Mỗi câu hỏi: hệ thống tìm vài đoạn tài liệu gần nghĩa nhất (mặc định 5 đoạn) trong các tài liệu **vai trò người hỏi được đọc**. Không đoạn nào đạt ngưỡng (mặc định 35 %) thì trả lời "tài liệu hiện có chưa đề cập" mà không gọi mô hình.
- Người hỏi là **ADMIN** được tìm trong mọi tài liệu.
- Trợ lý trích nguồn bằng **tiêu đề** tài liệu. Câu trả lời sai thường do tài liệu thiếu, cũ, hoặc hai tài liệu mâu thuẫn nhau — sửa tài liệu, đừng sửa câu hỏi.

## Thêm hoặc cập nhật một tài liệu

- **Tải tài liệu lên**: Markdown, TXT, HTML, PDF, DOCX, tối đa 20 MB. Điền **Tiêu đề** rõ ràng và chọn **Ai được dùng tài liệu**.
- Viết tốt nhất là Markdown có tiêu đề mục: tài liệu được chia theo mục, mỗi đoạn tối đa khoảng 2.000 ký tự, đoạn sau lặp khoảng 200 ký tự cuối đoạn trước. Mỗi mục nên tự đủ nghĩa, tiêu đề mục viết như câu người ta hỏi. Bảng và ảnh chụp chữ cho kết quả kém.
- **Cập nhật nội dung**: tải bản mới cùng tiêu đề, đợi **Sẵn sàng**, mở xem các đoạn, rồi **xoá bản cũ** (có lý do). Nội dung giống hệt bản đang có thì bị từ chối "Tài liệu này đã có trong kho tri thức".
- **Sửa tiêu đề / vai trò** không cần tải lại. Đổi tiêu đề thì các câu đánh giá trỏ tới tiêu đề cũ phải sửa theo.
- Cùng lúc giữ hai bản cùng chủ đề sẽ làm trợ lý trả lời lẫn lộn: luôn xoá bản cũ.

## Chọn vai trò được đọc tài liệu cho đúng

- **Tất cả người dùng** = mọi tài khoản đã đăng nhập, gồm cả khách. Chỉ để tài liệu dành cho khách: hướng dẫn sử dụng, chính sách, điều khoản, bảng giá.
- Quy trình KTV: **Kỹ thuật viên tủ** / **Kỹ thuật viên drone** và **Quản trị viên**. Quy trình nội bộ (hoàn tiền, cấu hình, phát hành): chỉ **Quản trị viên**.
- Đổi vai trò có hiệu lực ngay, không cần đánh chỉ mục lại.
- Người có nhiều vai trò được đọc tài liệu của mọi vai trò mình có.
- Trước khi mở cho tất cả: đọc lại tìm mật khẩu, khoá, số điện thoại cá nhân, địa chỉ nội bộ, cách mở ô khẩn cấp. Trợ lý sẽ đọc nguyên văn cho người hỏi.

## Trạng thái đánh chỉ mục của tài liệu

- **Chờ đánh chỉ mục** → **Đang đánh chỉ mục** → **Sẵn sàng**, hoặc **Lỗi**. Danh sách tự làm mới khi còn tài liệu đang xử lý.
- Đứng lâu ở **Chờ**: máy chủ thiếu khoá nhúng (trang có băng cảnh báo), có khoá là tự chạy tiếp, không cần tải lại. Tài liệu dài xử lý chậm do giới hạn của nhà cung cấp nhúng; nạp nhiều tài liệu nên làm lúc ít người hỏi vì câu hỏi của người dùng dùng chung giới hạn đó.
- **Lỗi**: xem chi tiết lỗi, sửa file nếu hỏng, hoặc **Đánh chỉ mục lại** (tốn phí nhúng) khi lỗi tạm thời. Tài liệu không có chữ (PDF quét ảnh) không đánh chỉ mục được.
- Đang đánh chỉ mục lại, trợ lý vẫn trả lời bằng các đoạn cũ.
- **Xem nội dung** cho thấy đúng các đoạn trợ lý đọc; tìm từ khoá trong đó để chắc nội dung đã vào.
- **Xoá**: gỡ mọi đoạn ngay, bản gốc vẫn lưu cùng lý do.

## Nạp lại cả bộ tài liệu chuẩn bằng công cụ

- Bộ tài liệu chuẩn nằm ở repo backend: danh sách trong `scripts/knowledge/manifest.json`. Một phần được **sinh tự động**: hướng dẫn từng màn hình (từ bộ hướng dẫn trên màn hình), bảng giá (từ quy tắc công khai đang chạy), danh mục quy tắc nghiệp vụ.
- `python scripts/sync_knowledge.py sync` so với kho trên máy chủ và liệt kê việc sẽ làm; thêm `--apply` để nạp thật. Công cụ hỏi email, mật khẩu và mã 2FA của admin ngay trên màn hình, không lưu lại.
- Tài liệu không đổi thì giữ nguyên; tài liệu đổi thì nạp bản mới, đợi **Sẵn sàng** rồi mới gỡ bản cũ. Tài liệu admin tự tải lên ngoài danh sách không bị đụng tới.
- Đổi giá hoặc đổi màn hình xong: chạy lại công cụ để tài liệu theo kịp.
- `python scripts/sync_knowledge.py eval --replace` thay bộ câu đánh giá và chạy chấm điểm.

## Khi nào phải nạp lại tài liệu

- Đổi giá, phí, thời hạn, SLA: cập nhật tài liệu bảng giá / quy trình có nêu con số.
- Đổi hoặc thêm chức năng trên app, kiosk, web; đổi tên nút, màn hình.
- Sửa Điều khoản dịch vụ hoặc Chính sách quyền riêng tư.
- Thấy trong **Hội thoại** nhiều câu bị từ chối hoặc trả lời sai cùng một chủ đề.
- Sau mỗi đợt nạp: chạy **Đánh giá** và đọc lại vài câu trượt.
- Không cần nạp lại khi chỉ đổi vai trò được đọc hoặc chỉnh ngưỡng trợ lý.

## Đọc hội thoại để tìm chỗ tài liệu còn thiếu

- Tab **Hội thoại**: danh sách mới cập nhật trước; lọc theo mã người dùng. Web chỉ xem, không hỏi được.
- Mở một hội thoại: mỗi câu trả lời ghi **điểm liên quan** cao nhất, nguồn trích dẫn, hoặc nhãn từ chối.
- Điểm thấp sát ngưỡng và bị từ chối nhưng câu hỏi hợp lệ ⇒ **thiếu tài liệu** hoặc tài liệu dùng từ khác cách người ta hỏi: bổ sung mục với tiêu đề đúng cách hỏi.
- Điểm cao nhưng trả lời sai ⇒ tài liệu cũ hoặc mâu thuẫn: sửa nguồn được trích.
- Hội thoại chứa dữ liệu cá nhân của người dùng: chỉ xem khi cần kiểm chất lượng, không chép ra ngoài.

## Chạy đánh giá trợ lý và đọc kết quả

- Tab **Đánh giá**: bộ câu mẫu gồm câu **phải trúng tài liệu** và câu **phải từ chối** (ngoài phạm vi, hoặc hỏi tài liệu vai trò đó không được đọc).
- **Chạy đánh giá truy xuất** (rẻ): câu trúng là tài liệu mong đợi nằm trong các đoạn đạt ngưỡng; câu từ chối đạt khi không đoạn nào vượt ngưỡng. Bật **Chỉ hiện câu trượt** để sửa.
- **Chạy kèm sinh câu trả lời** tốn phí mô hình thật, chỉ dùng khi cần xem câu trả lời.
- Câu có cảnh báo "Kho tri thức không có tài liệu nào mang tiêu đề này" luôn trượt: tiêu đề đã đổi hoặc tài liệu chưa nạp.
- **Thêm câu** khi phát hiện câu hỏi hay bị trả lời sai; **Nhập JSON** để thêm cả bộ.
- Chạy lại sau mỗi lần thêm / sửa tài liệu hoặc đổi ngưỡng.

## Chỉnh ngưỡng, số đoạn và giới hạn của trợ lý

Ở Cấu hình nghiệp vụ › **Trợ lý hỏi đáp**:

- **Ngưỡng liên quan tối thiểu** (mặc định 35 %): tăng thì ít trả lời bừa nhưng dễ từ chối câu hợp lệ; giảm thì ngược lại. Đặt theo kết quả đánh giá: cao hơn điểm cao nhất của câu phải từ chối, thấp hơn điểm thấp nhất của câu phải trúng.
- **Số đoạn gửi kèm** (mặc định 5, tối đa 10): kho nhiều tài liệu thì tăng để trả lời đủ ý, tốn chi phí hơn.
- **Số câu hỏi tối đa mỗi giờ** của một người (mặc định 30), **số lượt hội thoại nhớ** (mặc định 3).
- **Trả lời về đơn hàng của chính người hỏi** và **Thêm dấu cho câu hỏi gõ không dấu**: mặc định bật.
- **Bật trợ lý hỏi đáp** tắt thì app ẩn màn trợ lý; vẫn quản lý tài liệu và chạy đánh giá được.
- Trợ lý báo bận / chưa cấu hình: kiểm tra băng cảnh báo ở Kho tri thức và báo người phụ trách máy chủ kiểm tra khoá API của nhà cung cấp.

## Hướng dẫn trên màn hình và hướng dẫn sử dụng

- Nút hướng dẫn ở đầu trang (hoặc **Cài đặt** › **Hướng dẫn trên màn hình**) mở lại từng phần, bật / tắt tự mở.
- Trang **Hướng dẫn sử dụng** (`/admin/huong-dan`) có ảnh chụp thật và giải thích từng nút, quản trị viên xem được của mọi vai trò (web, app, kiosk).
- Nhãn **Mới** / **Có cập nhật** nghĩa là chức năng vừa thêm hoặc đổi từ lần bạn xem trước.
- Dùng trang này để đào tạo nhân sự mới trước khi giao tài khoản.
