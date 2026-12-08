# Đặc tả Dự án: NexoAI — Trợ lý AI Chat & Xử lý Tài liệu Văn phòng (Android)

## 1. Tổng quan & Mục tiêu
**NexoAI** là ứng dụng Android Chatbot AI phong cách hiện đại (lấy cảm hứng UX từ ChatGPT, kết hợp kiến trúc Agent đa-provider & giữ ngữ cảnh bền vững của `AndroidHarness`) được chuyên biệt hóa cho **xử lý tài liệu văn phòng** (`PDF`, `DOCX`, `XLSX`, `PPTX`, `DOC`, `XLS`, `PPT`, `TXT`, `MD`, `CSV`).

### Giá trị cốt lõi
1. **Giao diện tập trung kiểu ChatGPT, tối ưu cho công việc văn phòng:** Mở app vào thẳng tab **Chat**, thanh chuyển tab dạng **viên thuốc (Pill Switcher)** giữa **Chat (trái)** và **Tài liệu (phải)**.
2. **Quản lý Workspace & Import đa tệp thông minh:** Người dùng tạo/chọn nhiều **Workspace** độc lập; ở tab **Tài liệu**, có thể chọn **1 hoặc nhiều file** để import vào Workspace hiện tại và **tự động mở ngay một đoạn chat mới** gắn sẵn ngữ cảnh các file vừa chọn.
3. **Model AI miễn phí sẵn sàng dùng ngay + Đổi model không mất ngữ cảnh:**
   - Tích hợp sẵn nguồn model miễn phí không cần API key (`keyless`) từ **Kilo Gateway** (`kilo-auto/free` và các model free có hỗ trợ `tools`) và **Pollinations** (`openai-fast`), đồng thời hỗ trợ **OpenCode Zen**, **OpenRouter**, **Groq**, **Gemini**, **Anthropic**, **Custom OpenAI-Compatible Endpoint**.
   - Khi một model hết quota/rate-limit (`429`/`402`), người dùng có thể **chuyển sang model khác ngay trong đoạn chat** hoặc bật **Auto-Fallback** mà **toàn bộ lịch sử hội thoại, kết quả tool call và file Workspace vẫn giữ nguyên**.
4. **Bộ công cụ Office CLI cho Model Tool Calling (Hybrid Native JNI + Kotlin):**
   - Lõi **Rust `office_oxide`** biên dịch qua **JNI (`.so`)** trên GitHub Actions cho tốc độ đọc/trích xuất/replace siêu nhanh trên `DOCX`, `XLSX`, `PPTX`, `DOC`, `XLS`, `PPT`.
   - Tầng **Kotlin OOXML + `PdfBox-Android`** xử lý đầy đủ `PDF` (đọc, tạo, gộp, tách, xem trước), tạo/chỉnh sửa chi tiết `DOCX`/`XLSX`/`PPTX`, và làm fallback an toàn khi chạy bản preview không kèm thư viện `.so`.

---

## 2. Kiến trúc Giao diện (UI/UX)

### 2.1. Nhận diện & Hệ thống màu
* **Tên ứng dụng:** NexoAI
* **Phong cách:** Dark Mode sâu làm chủ đạo (`#0E0F15` nền chính, `#171822` card/bề mặt, `#212230` container tương tác) kết hợp điểm nhấn tím-xanh (`#7C5CFF` → `#4EA8FF`), hỗ trợ chuyển **Chế độ sáng / tối** và **Cỡ chữ (Nhỏ / Trung bình / Lớn)** trong Cài đặt.
* **Điều hướng đáy dạng viên thuốc (Floating Pill Switcher):**
  * Cụm 2 tab bo tròn nổi gọn ở cạnh dưới, tôn trọng `WindowInsets.navigationBars`:
    * **Trái:** `Chat` (màn hình mặc định khi mở app).
    * **Phải:** `Tài liệu`.

### 2.2. Màn hình 1: Tab `Chat` (Mặc định khi khởi động)
* **Top Bar:**
  * Nút mở **Drawer bên trái** (lịch sử các đoạn chat, nút `+ Đoạn chat mới`, và bộ chọn **Workspace hiện tại**).
  * Logo **NexoAI** + **Model Picker dạng viên thuốc** (hiển thị tên model đang chạy; bấm để chọn nhanh Provider/Model khác hoặc cấu hình Fallback giữa chừng mà không mất ngữ cảnh).
  * Nút **Cài đặt** (icon bánh răng góc phải).
* **Thanh ngữ cảnh Workspace & File đính kèm:** Hiển thị gọn tên Workspace đang active và các file đang gắn với phiên chat (có thể bấm để xem nhanh hoặc gắn thêm file từ Workspace).
* **Empty State (khi đoạn chat mới chưa có tin nhắn):**
  * Logo NexoAI trung tâm + lời chào: *"Chào bạn! Tôi là NexoAI, trợ lý AI đa năng cho công việc và học tập của bạn."*
  * 4 chip gợi ý thao tác nhanh: `Tóm tắt tài liệu này`, `Phân tích nội dung`, `Soạn thảo văn bản`, `Tạo slide / Excel`.
* **Khung hội thoại (Chat Transcript):**
  * Bong bóng tin nhắn người dùng & trợ lý AI hỗ trợ render **Markdown đầy đủ** (tiêu đề, danh sách, bảng biểu cuộn ngang, khối code kèm nút Copy).
  * **Thinking Block** thu gọn (hiển thị quá trình suy luận nếu model hỗ trợ).
  * **Tool Call Card** (lấy cảm hứng từ `AndroidHarness`): hiển thị trạng thái chạy/xong/lỗi của từng lệnh **Office CLI**, bấm mở để xem câu lệnh CLI (`$ office ...`) và output thực tế.
  * **Thẻ File Kết Quả (Generated File Card):** Khi AI tạo hoặc sửa xong file trong Workspace, hiển thị thẻ file có icon theo định dạng, dung lượng, nút **Xem trước**, **Mở bằng app ngoài** và **Chia sẻ**.
  * **Banner xử lý hết quota / đổi model:** Khi gặp lỗi limit hoặc đổi model giữa chừng, hiện thẻ thông báo nhẹ kèm nút **Đổi model & Tiếp tục** ngay tại chỗ.
* **Composer (Thanh nhập liệu dạng viên thuốc):**
  * Nút `+` / ghim bên trái để chọn file mới từ máy (import vào Workspace & đính kèm vào phiên chat) hoặc chọn file sẵn có trong Workspace.
  * Ô nhập nhiều dòng `"Nhập tin nhắn của bạn..."`.
  * Nút gửi tròn gradient tím-xanh (chuyển thành nút Dừng khi AI đang stream).

### 2.3. Màn hình 2: Tab `Tài liệu` (Quản lý Workspace & Files)
* **Top Bar:** Logo `NexoAI`, **Chip chọn/chuyển Workspace** (tạo Workspace mới, đổi tên, chuyển đổi nhanh), icon `Cài đặt`.
* **Thanh tìm kiếm:** `"Tìm kiếm tài liệu..."` lọc theo tên file theo thời gian thực.
* **Bộ lọc định dạng dạng chip:** `Tất cả`, `PDF`, `DOCX`, `XLSX`, `PPTX`, `Khác`.
* **Chế độ chọn 1 hoặc nhiều file để chat:**
  * Cho phép chọn **1 file** hoặc **nhiều file** (long-press hoặc nút bật chế độ chọn nhiều / checkbox), sau đó bấm thanh hành động **"Hỏi AI về X tài liệu"** -> Tự động tạo một **đoạn chat mới** trong Workspace hiện tại với các file đó được đính kèm sẵn và chuyển sang tab **Chat**.
  * **Khi Import file từ thiết bị (`FAB +`):** Dùng `ActivityResultContracts.OpenMultipleDocuments` (Storage Access Framework, không cần xin quyền lưu trữ rộng). Người dùng chọn **1 hoặc nhiều file** -> App copy vào Workspace hiện tại -> **Tự động tạo đoạn chat mới** gắn sẵn danh sách file vừa import và tự focus sang tab **Chat** để làm việc ngay!
* **Danh sách tài liệu:**
  * Icon màu phân biệt định dạng: `PDF` (đỏ), `DOCX/DOC` (xanh dương), `XLSX/XLS` (xanh lá), `PPTX/PPT` (cam), `TXT/MD/CSV` (tím/xám).
  * Thông tin: tên file, dung lượng, ngày giờ cập nhật.
  * Menu 3 chấm trên từng file: *Hỏi AI (tạo chat mới)*, *Xem trước*, *Chia sẻ*, *Đổi tên*, *Xóa*.
* **Banner "Trợ lý thông minh":** Nằm gọn phía trên thanh tab viên thuốc: *"Tóm tắt, phân tích và hỗ trợ xử lý tài liệu nhanh chóng"* — bấm vào sẽ mở ngay hộp thoại chọn nhanh tài liệu hoặc tạo chat mới.

### 2.4. Màn hình 3: `Cài đặt` (Settings)
* **Thẻ ứng dụng:** Logo NexoAI + Tên app + Phiên bản `1.0.0`.
* **Nhóm Giao diện:** `Chế độ tối` (Switch), `Kích thước chữ` (Nhỏ / Trung bình / Lớn), `Màu nhấn chủ đạo` (Tím Nexo / Xanh Ocean / Ngọc lục bảo).
* **Nhóm Trí tuệ nhân tạo:**
  * `Mô hình mặc định` (chọn Provider & Model, làm mới danh sách model từ Kilo/Gateway).
  * `Quản lý Provider & API Key` (Kilo Free Keyless, Pollinations Keyless, OpenCode Zen, OpenRouter, Groq, Gemini, Custom OpenAI-Compat).
  * `Chuỗi dự phòng (Auto-Fallback)` (bật/tắt & sắp xếp danh sách model dự phòng khi hết limit).
  * `Ngôn ngữ phản hồi` (Tiếng Việt / Tiếng Anh / Tự động).
  * `Quản lý dữ liệu & Ngữ cảnh` (ngưỡng tự động nén lịch sử, xóa bộ nhớ đệm).
* **Nhóm Khác:** `Hướng dẫn Office CLI`, `Giới thiệu`, `Xóa dữ liệu cục bộ` (đặt lại workspace/lịch sử khi cần, không yêu cầu đăng nhập tài khoản).

### 2.5. Màn hình Xem trước Tài liệu (Document Preview)
* Mở trực tiếp trong app khi bấm vào thẻ file:
  * **PDF:** Render từng trang sắc nét bằng `android.graphics.pdf.PdfRenderer` + xem text trích xuất.
  * **DOCX / XLSX / PPTX / DOC / XLS / PPT / TXT / MD:** Render nội dung đã trích xuất dạng Markdown/Bảng/Slide sạch sẽ, kèm nút **"Mở bằng ứng dụng khác"** (`FileProvider` + `ACTION_VIEW`) và **"Chia sẻ"**.

---

## 3. Tính năng & Kiến trúc Kỹ thuật

### 3.1. Lớp Dữ liệu Cục bộ (Room + DataStore + File Sandbox)
* **Room Database (`nexoai.db`):**
  * `WorkspaceEntity`: `id`, `name`, `description`, `createdAt`, `updatedAt`.
  * `DocumentEntity`: `id`, `workspaceId`, `name`, `relativePath`, `extension`, `sizeBytes`, `mimeType`, `importedAt`, `updatedAt`.
  * `ChatSessionEntity`: `id`, `workspaceId`, `title`, `attachedFilesJson`, `activeProviderId`, `activeModel`, `createdAt`, `updatedAt`.
  * `ChatMessageEntity`: `id`, `sessionId`, `role` (`USER`, `ASSISTANT`, `TOOL`, `SYSTEM`), `text`, `thinking`, `toolCallsJson`, `toolCallId`, `toolName`, `providerId`, `modelId`, `isError`, `createdAt`.
* **Workspace Storage:** Lưu tại `context.filesDir/workspaces/<workspaceId>/` (an toàn, không cần quyền `READ_EXTERNAL_STORAGE` / `MANAGE_EXTERNAL_STORAGE`). Hỗ trợ xuất/mở file an toàn qua `FileProvider`.
* **Preferences (`DataStore`):** Lưu giao diện (Dark/Light, font scale, accent), cấu hình Provider, API Keys, Fallback Policy, và model pins.

### 3.2. Lớp AI Provider & Agent Loop (Tham khảo `AndroidHarness`)
* **Multi-Provider Client (`OkHttp` SSE Streaming):**
  * `KiloFreeProvider`: Gọi `https://api.kilo.ai/api/gateway/models` lọc các model `isFree == true` có hỗ trợ `tools`, mặc định `kilo-auto/free`, tự động bỏ header `Authorization` khi chạy keyless.
  * `PollinationsProvider`: Endpoint dự phòng `https://text.pollinations.ai/openai` (`openai-fast`).
  * `OpenAiCompatProvider` & `OpenCodeZenProvider`: Hỗ trợ OpenCode Zen (`https://opencode.ai/zen/v1` với header `x-opencode-session`, `x-opencode-client`), OpenRouter, Groq, Custom URL, và Gemini/Anthropic.
* **Đổi model không mất ngữ cảnh & Auto-Fallback:**
  * Lịch sử tin nhắn lưu theo định dạng trung lập trong Room. Khi đổi model/provider giữa đoạn chat, `MessageNormalizer` tự điều chỉnh các trường đặc thù (ví dụ bỏ `reasoning_content` của hãng cũ hoặc gộp `SYSTEM` notes vào system prompt đầu tiên) để model mới tiếp tục liền mạch.
  * `FallbackProvider` phân loại lỗi `QUOTA` (`402`, `429` quota), `TRANSIENT` (`429` tạm thời, `5xx`, mất kết nối), `TERMINAL` (`401`, `403`). Tự retry hoặc chuyển sang model tiếp theo trong danh sách Fallback và cập nhật UI bằng thông báo chuyển model.
* **Tiết kiệm Token:**
  * `ContextHygiene`: Giữ nguyên 6 tool output gần nhất; các tool output cũ hơn được cắt ngắn chỉ ở bản gửi lên model (bản đầy đủ vẫn giữ trong Room cho người dùng xem).
  * `HistoryCompactor`: Khi lịch sử vượt ngưỡng an toàn (~80% context window hoặc khi chuyển sang model có context nhỏ hơn), tự động tóm tắt các lượt hội thoại cũ thành bản tóm tắt ngữ cảnh có cấu trúc (giữ mục tiêu, đường dẫn file, kết quả chính).

### 3.3. Bộ công cụ Office CLI & Tool Calling (`office_cli`)
AI giao tiếp với Workspace thông qua bộ Tool Calling chuyên biệt:
* **`office_cli`** (thực thi lệnh dạng CLI trên Workspace đang mở):
  * `office ls` — Liệt kê toàn bộ tài liệu trong Workspace kèm kích thước & định dạng.
  * `office info <file>` — Xem metadata, số trang/sheet/slide, cảnh báo cấu trúc.
  * `office text <file> [--from N] [--limit N] [--sheet NAME]` — Đọc văn bản phân đoạn/theo trang/theo sheet để tiết kiệm token.
  * `office markdown <file> [--sheet NAME]` — Trích xuất nội dung dạng Markdown/bảng biểu.
  * `office search <file> <query>` — Tìm kiếm từ khóa kèm vị trí dòng/trang/sheet.
  * `office replace <file> <find> <replace> [--out FILE]` — Tìm & thay thế text trong `.docx` / `.pptx` (giữ nguyên định dạng gốc).
  * `office xlsx read <file> [--sheet NAME] [--range A1:E30]` — Đọc dữ liệu ô bảng tính.
  * `office xlsx set-cell <file> <sheetIndexOrName> <cellRef> <value> [--out FILE]` — Ghi/sửa giá trị hoặc công thức ô trong `.xlsx`.
  * `office xlsx create <outFile> --title <title> --csv <csvData>` (hoặc JSON) — Tạo bảng tính Excel `.xlsx` mới hoàn chỉnh.
  * `office docx create <outFile> --markdown <content>` — Tạo tài liệu Word `.docx` từ Markdown (heading, paragraph, bullet, table).
  * `office docx append <file> --text <content> [--out FILE]` — Thêm đoạn văn mới vào `.docx`.
  * `office pptx create <outFile> --slides <jsonOrMarkdown>` — Tạo bài thuyết trình `.pptx` nhiều slide từ dàn ý/Markdown (`---` tách slide).
  * `office pdf read <file> [--fromPage 1] [--toPage 5]` — Đọc văn bản PDF theo khoảng trang (`PdfBox-Android`).
  * `office pdf create <outFile> --markdown <content>` — Tạo file PDF mới sạch đẹp từ văn bản/Markdown (`PdfBox-Android`, hỗ trợ Unicode/tiếng Việt).
  * `office pdf merge <outFile> <file1> <file2> ...` — Gộp nhiều file PDF.
  * `office pdf split <file> <fromPage> <toPage> <outFile>` — Tách trang PDF ra file mới.
* Đồng thời expose thêm helper tool đọc có cấu trúc (`office_inspect`, `office_read_chunk`) hoặc dùng chung chuẩn schema gọn gàng để mọi model free hỗ trợ `tools` đều gọi chính xác ngay lần đầu.

### 3.4. Tích hợp Rust `office_oxide` qua JNI & Build Pipeline GitHub Actions
* Crate **`office_oxide_jni`** (nằm trong `office_oxide/crates/office_oxide_jni/`):
  * Expose các hàm JNI cho Kotlin (`com.example.office.NativeOxideBridge`): `nativeExtractText`, `nativeToMarkdown`, `nativeToHtml`, `nativeToIrJson`, `nativeReplaceText`, `nativeSetXlsxCell`, `nativeCreateFromMarkdown`.
* **Runtime Hybrid:** Khi khởi chạy, app kiểm tra nạp `System.loadLibrary("office_oxide_jni")`. Nếu có `.so` (build từ GitHub Actions), mọi tác vụ đọc/trích xuất/replace Office (kể cả `.doc`, `.xls`, `.ppt` cũ) chạy qua Rust native siêu nhanh. Nếu chưa có `.so` (khi chạy preview nhanh không build NDK), `KotlinOfficeEngine` tự động đảm nhận đọc/ghi OOXML (`.docx`, `.xlsx`, `.pptx`) để app luôn chạy mượt không crash.
* **Workflow GitHub Actions (`.github/workflows/android-build.yml`):** Tự động cài Rust + Android NDK + `cargo-ndk`, compile `liboffice_oxide_jni.so` cho `arm64-v8a`, `armeabi-v7a`, `x86_64` vào `app/src/main/jniLibs/`, sau đó build APK Debug/Release bằng Gradle.
