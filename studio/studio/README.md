# studio/ — AndroidHarness: chỉ giữ file cốt lõi (model free + UI tool card + token/memory/prompt + Shizuku & quyền)

Thư mục này copy giữ nguyên tên file & cấu trúc thư mục từ `app/src/main/java/com/androidharness/app/...` để dễ đối chiếu. Lược bớt bỏ mọi thứ không trực tiếp liên quan đến 6 nhóm nghiên cứu:

1. Cấu hình & gọi model miễn phí (provider, API client, endpoint, catalog `isFree`, fallback, rotation khóa, tool calling).
2. Compose UI hiển thị tool call & thinking block (tool card, chat bubble).
3. Tiết kiệm token & Context Compaction / Cache (cắt gọn output tool, nén lịch sử chat, cache prompt tĩnh).
4. Cơ chế Memory (tóm tắt ngữ cảnh / ghi nhớ giữa các lượt & phiên chat).
5. System Prompt (ép model tuân thủ quy trình gọi tool, kiểm tra trước khi sửa, không bịa nội dung).
6. Xin quyền & sử dụng quyền Shizuku / shell / root (kết nối Shizuku, routing tier shell, truy cập thiết bị, UI cài đặt root access).
7. Hỏi người dùng / clarification / confirmation (ask_user tool, side question thread, auto-continue nếu không trả lời).

Tổng: **79 file** (78 file Kotlin + 1 README).

---

## 1. Model free & provider & API client & endpoint & fallback

### `llm/`
| File | Vai trò |
|---|---|
| `HarnessProvider.kt` | Nhà cung cấp miễn phí chính: endpoints Kilo (`kilo-auto/free`) + Pollinations, lọc catalog theo `isFree` + hỗ trợ tools, probe wire (chat/completions ↔ Anthropic ↔ Responses), session header Zen, client ẩn danh. |
| `Llm.kt` | `ProviderType`, `ProviderConfig`, giao diện `LlmProvider`, loại sự kiện `StreamEvent` (bao gồm `ToolCallReady`/`ToolCallBatch`). |
| `OpenAiCompatProvider.kt` | API client OpenAI-compat chính, build body kèm `tools`, phân tích tool-call delta/batch. |
| `ModelCatalog.kt` | Fetch `/models`, parse `supported_parameters` (tools), reasoning, context window. |
| `FallbackProvider.kt` | Fallback giữa model/provider khi lỗi, phân loại QUOTA/TRANSIENT/TERMINAL. |
| `FallbackPolicy.kt` | Chính sách fallback (targets, retries, sameProviderOnly). |
| `HarnessFreeLimit.kt` | Chuẩn hóa thông báo quota/rate limit của model free. |
| `RotatingKeyProvider.kt` | Rotate nhiều API key khi 401/403/429/quota. |
| `ProviderNetwork.kt` | Proxy cho traffic provider (không fallback lặng vào direct). |
| `ProviderModelSearch.kt` | Tìm model trong catalog, dùng khi resolve target fallback. |
| `PromptCachePolicy.kt` | Quyết định base URL nào hỗ trợ prompt cache key (OpenAI `prompt_cache_key`, Anthropic `metadata.user_id`). |

### `data/` — lưu kết nối
| File | Vai trò |
|---|---|
| `ProviderRepository.kt` | Lưu/danh sách provider, khóa Harness (keyless sentinel hoặc key của provider OpenCode khác), pin wire đã học. |

### `app/` — dây kết nối
| File | Vai trò |
|---|---|
| `HarnessApp.kt` | Khởi tạo `FallbackProvider` (factory, resolve catalog, `keyFor` Harness, `destination` pool Kilo/Pollinations). |

### `tools/` — định nghĩa tool
| File | Vai trò |
|---|---|
| `Tool.kt` | `Tool`, `ToolSchema`, `ToolRegistry` (schemas gửi đến model). |

### `agent/` — biểu diễn tool
| File | Vai trò |
|---|---|
| `ToolPresentation.kt` | `toolPresentation(call, result)`: tiêu đề/chú thích hiển thị trên card tool. |

---

## 2. Compose UI: tool card & thinking block

### `ui/chat/components/`
| File | Vai trò |
|---|---|
| `ToolCallCard.kt` | Card một tool call: badge trạng thái (xoay chạy → tròn done / tile failed), tap mở input/output, hỗ trợ patch diff, lệnh shell, hình ảnh. |
| `ThinkingBlock.kt` | Khung suy luận co giấu: nhãn + chevron, hàng keel bên cạnh; khi live giữ collapsed + metrics compact. |
| `CodingCardKit.kt` | `WorkState` enum, `CodeCard`, `CodePanel`, `StatusPill`, `OutcomeStrip`, `MorphingStatusBadge`, `ExpandChevron`, `CodeCardHeader`. |
| `Shared.kt` | `toolIcon()` (bản đồ icon theo tên tool), `prettyArgs()`, `ClickableOutput()`, `MonoBlock`. |
| `InlineActivity.kt` | `InlineActivityRow`: hàng trạng thái tool (idle/running/waiting/done/failed). |
| `ChatActivity.kt` | Khung phát hiện một lượt chat (dùng bởi `ThinkingBlock`). |
| `ChatThinkingMetrics.kt` | Thời gian + tổng token suy luận (tick 200 ms khi live). |
| `ToolActivityState.kt` | Helper tính tool id còn active. |

### `ui/common/` — thành phần chung dùng bởi tool card
| File | Vai trò |
|---|---|
| `VisualDiffViewer.kt` | Xem diff patch trong tool card. |
| `Loaders.kt` | `ToolCallProgress`, `IconButton`, `TextButton`, `DotLoading`. |

---

## 3. Tiết kiệm token & Context Compaction / Cache

### `agent/`
| File | Vai trò |
|---|---|
| `AutoCompaction.kt` | Kích hoạt tự động nén/lịch sử khi sắp đầy token. |
| `ChatContextPolicy.kt` | Chính sách ngữ cảnh chat: giới hạn token, chế độ compact. |
| `ContextHygiene.kt` | Vệ sinh ngữ cảnh: loại bỏ message/tool gọi không cần thiết. |
| `ContextOverflow.kt` | Xử lý khi vượt quá giới hạn token (truncate, chuyển sang compact). |
| `HistoryCompactor.kt` | Nén lịch sử chat cũ thành tóm tắt ngắn gọn để giải phóng token. |

### `llm/`
| File | Vai trò |
|---|---|
| `PromptCachePolicy.kt` | Xác định base URL nào hỗ trợ prompt cache key, giữ phần prompt tĩnh không cần gửi lại mỗi lượt. |

### `ui/chat/`
| File | Vai trò |
|---|---|
| `CacheUsage.kt` | Hiển thị thống kê sử dụng cache / token trong UI chat. |

### `ui/chat/components/`
| File | Vai trò |
|---|---|
| `ContextWindowButton.kt` | Nút bật/tắt cửa sổ ngữ cảnh, xem mức sử dụng token. |

### `ui/files/`
| File | Vai trò |
|---|---|
| `CodeTokenizer.kt` | Mã hóa/dém token cho mã nguồn, dùng để ước lượng kích thước ngữ cảnh. |

---

## 4. Cơ chế Memory (tóm tắt ngữ cảnh / ghi nhớ giữa lượt & phiên)

### `agent/`
| File | Vai trò |
|---|---|
| `MemoryNotes.kt` | Ghi chú nhớ ngắn gọn giữa các lượt chat. |
| `MemoryTopics.kt` | Quản lý chủ đề memory (topic) để phân loại những gì cần nhớ. |

### `data/`
| File | Vai trò |
|---|---|
| `MemoryRepository.kt` | Lưu/truy vấn memory持久 (tóm tắt ngữ cảnh, ghi nhớ) giữa các phiên chat. |
| `MemoryPolicy.kt` | Chính sách memory: khi nào ghi, khi nào xóa, giới hạn kích thước. |
| `MemoryGraph.kt` | Đồ thị liên kết các mẩu memory với nhau. |
| `MemoryOrganization.kt` | Tổ chức memory thành các nhóm/chủ đề. |

### `tools/`
| File | Vai trò |
|---|---|
| `MemoryTools.kt` | Tool đọc/ghi memory từ bên trong agent. |
| `UniversalMemoryTools.kt` | Tool memory dùng chung cho mọi mô hình/provider. |
| `ChatRecallTools.kt` | Tool nhớ lại / truy xuất lịch sử chat cũ. |

### `ui/chat/components/`
| File | Vai trò |
|---|---|
| `ChatMemoryReceipt.kt` | Hiển thị biên nhận memory (tóm tắt đã lưu) trong chat. |

### `ui/settings/`
| File | Vai trò |
|---|---|
| `MemorySection.kt` | Màn hình cài đặt & quản lý memory trong UI. |

### `workspace/`
| File | Vai trò |
|---|---|
| `ProjectMemory.kt` | Memory gắn với dự án (theo workspace/project). |

---

## 5. System Prompt (ép model tuân thủ quy trình gọi tool)

### `agent/`
| File | Vai trò |
|---|---|
| `HarnessEnvironmentPrompt.kt` | System prompt chính của Harness: quy trình gọi tool, kiểm tra trước khi sửa, cấm bịa nội dung. |
| `Steering.kt` | Hướng dẫn điều khiển hành vi model (steering instructions). |
| `TodoPrompt.kt` | Prompt quản lý todo list trong tool calling. |
| `RemotePromptIdentity.kt` | Xác định identity/prompt khi gọi từ xa (remote). |

### `data/`
| File | Vai trò |
|---|---|
| `SteeringMode.kt` | Chế độ steering (mức độ nghiêm ngặt của system prompt). |

---

## 6. Xin quyền & sử dụng quyền Shizuku / shell / root

### `data/env/`
| File | Vai trò |
|---|---|
| `ShizukuManager.kt` | Jbrücke đến Shizuku: quản lý trạng thái (NOT_INSTALLED/NOT_RUNNING/RUNNING_NO_PERMISSION/GRANTED), bind in-server user service (`HarnessUserService`) để chạy lệnh shell với uid shell/root, triển khai toolchain vào `/data/local/tmp/androidharness`. |
| `ShizukuCompatClient.kt` | Client tương thích gọi các API Shizuku khi phiên bản Shizuku khác nhau. |
| `ShizukuServiceBinding.kt` | Binding/service connection đến Shizuku service. |
| `ShizukuCompatProtocol.kt` | Giao thức tương thích Shizuku. |
| `ShizukuCompatMain.kt` | Entry point khởi tạo compat Shizuku. |
| `ShellAccessProvider.kt` | Cung cấp quyền truy cập shell (sentinel/keyless cho Shizuku). |
| `ShellTierRouter.kt` | Router chia tier thực thi shell: TERMUX_SSH, ROOT, PRIVILEGED (trong Shizuku), APP_LINUX, TOYBOX; phân loại đường dẫn thành APP_DATA/SHARED_STORAGE/SYSTEM để chọn engine phù hợp. |
| `RootManager.kt` | Quản lý trạng thái root, kết nối root, và các thao tác cần quyền root. |
| `DeviceAccessManager.kt` | Quản lý truy cập thiết bị chung (root, Shizuku, UID shell, lưu trữ). |
| `DeviceAccessPolicy.kt` | Chính sách truy cập thiết bị: khi nào được phép vào đường dẫn hệ thống, bộ nhớ chung, dữ liệu ứng dụng. |

### `agent/`
| File | Vai trò |
|---|---|
| `ShizukuAgentStatus.kt` | Trạng thái agent khi chạy qua Shizuku (đã kết nối, lỗi, v.v.). |

### `ui/common/`
| File | Vai trò |
|---|---|
| `ShizukuWorkspaceWarning.kt` | Cảnh báo khi workspace cần quyền Shizuku nhưng chưa được cấp. |
| `SystemGrants.kt` | Hiển thị danh sách quyền hệ thống cần xin (storage, shizuku, root…). |
| `StorageAccessPrompt.kt` | Prompt xin quyền truy cập lưu trữ (All files access). |

### `ui/settings/`
| File | Vai trò |
|---|---|
| `ShizukuFailureDetails.kt` | Màn hình chi tiết lỗi khi kết nối Shizuku thất bại. |
| `RootAccessSection.kt` | Section cài đặt quyền root access: bật/tắt root, xem trạng thái kết nối, uid Shizuku, lần thực thi cuối. |
| `DhizukuCard.kt` | Card hiển thị trạng thái Dhizuku (phiên bản Shizuku tùy chỉnh). |

---

## 7. Hỏi người dùng / clarification / confirmation

### `agent/`
| File | Vai trò |
|---|---|
| `AskUserOptions.kt` | Parse các tùy chọn (`options`) và lựa chọn khuyến nghị (`recommended`) từ model — hỗ trợ nhiều định dạng (JSON array, string-coded JSON, map, bare string tách bởi `\|`, `\n`, `, `). Không ném ngoại lệ; đầu vào lạ được cứu hoặc bỏ qua. Giới hạn 12 tùy chọn. |
| `SideQuestions.kt` | Luồng câu hỏi bên (/btw side question). Ghi lại toàn bộ ngữ cảnh luồng chính (system prompt, tool schemas, messages, cache key) vào `SideContext` để câu hỏi phụ được phục vụ từ prompt cache đã nóng, không tính lại toàn bộ ngữ cảnh. Giới hạn 6 lượt trao đổi mỗi câu hỏi, 8 lượt trong một thread. |
| `QuestionAutoContinue.kt` | Tự động tiếp tục sau 5 phút nếu người dùng không trả lời. Áp dụng lựa chọn mà model đã khuyến nghị (`recommended`). Trả về thông báo cho model biết đây không phải lựa chọn của chính người dùng. |
| `GrantPersistence.kt` | Lưu trữ quyền (grant) đã cấp cho tool, dùng để nhớ lại giữa các phiên. |
| `RememberedGrants.kt` | Danh sách quyền đã nhớ, không hỏi lại mỗi lần. |
| `TaskControl.kt` | Kiểm soát luồng tác vụ khi có câu hỏi đang mở. |

### `core/`
| File | Vai trò |
|---|---|
| `ChangeQuestion.kt` | Mô hình dữ liệu cho câu hỏi thay đổi (change review). |

### `tools/`
| File | Vai trò |
|---|---|
| `InteractiveTools.kt` | Định nghĩa `AskUserTool` (`name = "ask_user"`). Placeholder tool — engine chặn trước khi thực thi và chuyển thành câu hỏi trên UI; `execute()` chưa bao giờ được gọi trực tiếp. |

### `ui/chat/components/`
| File | Vai trò |
|---|---|
| `QuestionCard.kt` | Thẻ hiển thị câu hỏi + các nút lựa chọn trên UI chat. |
| `SideQuestionSheet.kt` | Bảng câu hỏi bên (/btw thread). |

### `ui/chat/`
| File | Vai trò |
|---|---|
| `SideQuestionState.kt` | Quản lý trạng thái câu hỏi đang mở. |

---

## Lưu ý khi chuyển sang dự án khác

- Các file giữ nguyên `package com.androidharness.app.…` từ repo gốc. Nếu đưa sang module khác, cần đổi package và sửa các import intra-app (core data class, theme, env…).
- `ToolCallCard.kt` là file lớn nhất (516 dòng) và phụ thuộc nhiều thành phần trong `ui/common/` + `agent/ToolPresentation.kt` — giữ lại tất cả file trên để nhóm UI tool card hoạt động đầy đủ nhất có thể.
- `MemoryRepository.kt` (549 dòng) và `MemorySection.kt` (980 dòng) là file lớn nhất trong nhóm memory — cần kèm theo `MemoryPolicy.kt`, `MemoryGraph.kt`, `MemoryOrganization.kt` để hiểu đầy đủ cơ chế lưu/tóm tắt ngữ cảnh.
