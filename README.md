# NexoAI v1.1.0 — Trợ lý AI & Không gian làm việc Văn phòng Thông minh

**NexoAI** là ứng dụng trợ lý trí tuệ nhân tạo (AI) toàn diện dành cho Android, được thiết kế chuyên biệt cho công việc văn phòng, xử lý tài liệu chuyên sâu, tự động hóa bảng tính, thiết trình, biên tập văn bản hành chính và quản lý tri thức cá nhân.

---

## 🚀 Các Tính Năng Nổi Bật (v1.1.0)

### 1. 📊 Pro Office Document Engines (Hệ sinh thái Văn phòng Chuyên nghiệp)
- **Word / DOCX Pro (`DocxProEngine`)**: Hỗ trợ chuẩn soạn thảo hành chính (Nghị định 30/2020), định dạng hợp đồng, báo cáo, khối nội dung song song 2 cột `[[ trái || phải ]]`, đánh số trang tự động (`PAGE / NUMPAGES`) và tính năng trộn thư (Mail Merge).
- **PowerPoint / PPTX Pro (`PptxProEngine`)**: Tạo slide thuyết trình khổ rộng 16:9 với 5 chủ đề màu sắc cao cấp, bố cục linh hoạt (Cover, TwoCol, KPI Cards, Bảng biểu chuẩn), kèm trình xem trước (Slide Preview) trực quan ngay trong ứng dụng.
- **Excel / XLSX Pro & Formula (`XlsxProEngine` & `XlsxFormulaEngine`)**: Xây dựng workbook đa sheet, cố định khung (Freeze Panes), bộ lọc (AutoFilter), định dạng có điều kiện, biểu đồ gốc và bộ đánh giá công thức hơn 40 hàm Excel (tự động phát hiện lỗi vòng lặp `#CIRCULAR!` và tính toán lại giá trị). Hỗ trợ xuất file VBA `.bas`.
- **PDF Engine & Tables**: Tạo và định dạng bảng biểu Markdown viền chuẩn, đầu trang/chân trang chuyên nghiệp.

### 2. 🔍 Office Comparison Engine (Công cụ So sánh Tài liệu)
- Tự động so sánh sự khác biệt giữa hai phiên bản tài liệu (XLSX cell diff, DOCX/PPTX/PDF block & slide diff), giúp kiểm tra chéo hợp đồng, báo cáo và số liệu tài chính nhanh chóng.

### 3. 🧠 Thói quen & Tính cách AI Thích ứng (Adaptive Persona & Habit Learning)
- Tự động ghi nhớ thói quen, phong cách giao tiếp và các hướng dẫn tùy chỉnh của người dùng để phản hồi linh hoạt, tự nhiên như ChatGPT.
- Cho phép thiết lập nhanh các phong cách AI (Professional, Concise, Creative, Academic, Technical).

### 4. 👁️ Multimodal AI & Vision Integration
- Hỗ trợ đính kèm hình ảnh, tài liệu quét (Scanned PDF) và trích xuất nội dung trực tiếp vào prompt để AI phân tích, tóm tắt và xử lý số liệu.

### 5. 📁 Workspace & Local Knowledge Management
- Quản lý hội thoại và tài liệu theo từng Workspace chuyên biệt.
- Lưu trữ cục bộ an toàn, hỗ trợ tìm kiếm ngữ nghĩa (Local RAG) và đồng bộ hóa thông minh.

---

## 🛠️ Công Nghệ Sử Dụng
- **Ngôn ngữ**: 100% Kotlin hiện đại.
- **Giao diện**: Jetpack Compose với Material Design 3 (M3) và hệ thống màu sắc động (Dynamic Color).
- **Kiến trúc**: MVVM, Coroutines & Flow, Room Database, Type-safe Navigation.
- **AI Integration**: Firebase AI Logic (`Firebase.ai` / Gemini API) cho năng lực phân tích ngôn ngữ tự nhiên đỉnh cao.

---

## 📦 Phát Hành & Cài Đặt
Phiên bản chính thức **v1.1.0** đã sẵn sàng trên nền tảng Android. Tải APK trực tiếp hoặc biên dịch từ mã nguồn thông qua Gradle build system.
