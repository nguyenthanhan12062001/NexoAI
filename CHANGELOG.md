# Lịch sử phát hành NexoAI (`CHANGELOG.md`)

> Tài liệu này được sinh tự động từ `version.json` và lịch sử Git hợp lệ. Kênh **Stable** và **Beta** được tách biệt hoàn toàn.

## Kênh Chính Thức (Stable)

### v1.7.0 (versionCode: 18) — 2026-12-08
- NexoAI v1.7.0: Khắc phục triệt để lỗi thời gian chờ timeout công cụ Office, tối ưu tạo báo cáo Word dài qua chế độ incremental append, tăng cường độ ổn định luồng AI stream và bảo mật xử lý JSON.

### v1.6.0 (versionCode: 16) — 2026-12-08
- NexoAI v1.6.0: Nâng cấp toàn diện hệ sinh thái công cụ — PDF nâng cao (tìm kiếm, trích xuất khối, dịch overlay, xoay/xóa/sắp xếp/đánh số trang, tạo từ ảnh scan, xuất PNG), Word (điền biểu mẫu, trộn thư từ Excel, thay thế chữ qua XML run), PowerPoint (thêm/thay/xóa từng slide, xuất ảnh 16:9 PNG), Excel & Dữ liệu (bảng chéo Pivot + workbook Pivot công thức động SUMIFS/COUNTIFS tự kiểm toán), Tìm kiếm thông minh không dấu, Trí nhớ chỉ đọc cho Sub-Agent và Plugin HTTP CRUD đầy đủ (GET/POST/PUT/PATCH/DELETE) kèm nút Kiểm tra API trực tiếp.

### v1.5.1 (versionCode: 15) — 2026-12-08
- NexoAI v1.5.1: Chuẩn hóa hệ thống File I/O & Sandbox toàn diện cho Office Engine (khắc phục phân giải đường dẫn, bảo mật sandbox tuyệt đối, thống nhất giữa Office CLI và Workbook Tool) cùng tính năng chọn thư mục/thư mục gốc Workspace tùy chỉnh qua Storage Access Framework.

### v1.4.0 (versionCode: 11) — 2026-12-08
- NexoAI v1.4.0: Nâng cấp toàn diện bộ 3 công cụ tạo tài liệu nâng cao — Excel Dashboard (5 bộ theme, thẻ KPI đầu trang, đa biểu đồ & đa chuỗi bar/hbar/line/area/pie/doughnut, dataBar, colorScale, top10, trang ngang), Word Pro (preset executive/emerald/minimal, trang bìa [[COVER:]], hộp callout ngữ nghĩa, code block, checklist, bảng lặp tiêu đề & căn lề), PowerPoint Pro (theme midnight/corporate/ocean, biểu đồ vector OOXML nhúng trong slide, lưới Bento/SWOT, slide section & trích dẫn, Speaker Notes) cùng trình xem trước nâng cấp.

### v1.3.1 (versionCode: 9) — 2026-12-08
- NexoAI v1.3.1: Khắc phục triệt để lỗi crash ngay khi mở ứng dụng (chia nhỏ cấu trúc AppStrings dưới giới hạn 255 tham số JVM/ART), bổ sung cơ chế phục hồi lỗi DataStore và xử lý an toàn luồng khởi tạo trong MainViewModel.

### v1.3.0 (versionCode: 7) — 2026-12-08
- NexoAI v1.3.0: Nâng cấp toàn diện giao diện Material 3 & Trải nghiệm Agent Activity Center, thiết kế lại màn hình Quản lý tài liệu (List/Grid view, phân nhóm thời gian), nâng cấp Office Preview (Zoom bảng Excel, điều hướng slide PowerPoint, điều hướng trang PDF), cài đặt 9 danh mục & tổng quan Bảo mật/Quyền.

### v1.2.0 (versionCode: 5) — 2026-12-08
- NexoAI v1.2.0: Sửa lỗi font tiếng Việt PDF & dịch PDF giữ nguyên layout gốc (overlay), Scan ảnh sang PDF A4 (Camera/Thư viện, lọc rõ tài liệu, xoay, sắp xếp), hệ thống Skills & API Plugins tùy biến, trình xem trước đa định dạng (Zoom ảnh, bảng XLSX/CSV nhiều sheet, PDF jump/zoom, Code line-numbers).

### v1.1.0 (versionCode: 3) — 2026-12-08
- NexoAI v1.1.0: Slide 16:9 đa theme & bố cục, Word chuẩn mẫu hành chính + Mail Merge, Excel đa sheet + kiểm tra công thức + biểu đồ + VBA .bas, PDF bảng biểu, so sánh tài liệu, đọc ảnh hóa đơn/scan, tự học phong cách & thói quen người dùng, sửa lỗi GitHub Release workflow.

### v1.0.0 (versionCode: 1) — 2026-12-08
- Phát hành chính thức NexoAI v1.0.0: Trợ lý AI xử lý tài liệu văn phòng theo Workspace, Office CLI, Prompt Cache, Local RAG & Long-Term Memory, đa ngôn ngữ Việt/Anh/Indonesia và Auto Update.

## Kênh Thử Nghiệm (Beta)

_Chưa có bản Beta độc lập ngoài nhánh Stable hiện tại._
