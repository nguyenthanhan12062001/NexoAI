package com.example.data

import com.example.data.db.PluginDao
import com.example.data.db.PluginEntity
import com.example.data.db.SkillDao
import com.example.data.db.SkillEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID

sealed interface ImportedExtensionResult {
    data class SkillsImported(val items: List<SkillEntity>) : ImportedExtensionResult
    data class PluginsImported(val items: List<PluginEntity>) : ImportedExtensionResult
}

class SkillPluginRepository(
    private val skillDao: SkillDao,
    private val pluginDao: PluginDao,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun observeSkills(): Flow<List<SkillEntity>> = skillDao.observeAll()
    fun observePlugins(): Flow<List<PluginEntity>> = pluginDao.observeAll()

    suspend fun ensureBuiltInSeeds() {
        val now = System.currentTimeMillis()
        val defaultSkills = listOf(
            SkillEntity(
                id = "builtin_pdf_layout_translator",
                name = "PDF Layout-Preserving Translator",
                description = "Dịch hoặc biên tập PDF giữ nguyên bìa, ảnh minh họa, bố cục và vị trí chữ gốc.",
                promptInstructions = """
                    Khi dịch hoặc chỉnh sửa file PDF có sẵn trong workspace:
                    1. Luôn chạy `office pdf extract-blocks "<file>.pdf" --from 1 --to 10` trước để lấy ID, tọa độ và nội dung từng khối chữ.
                    2. Không dựng lại file PDF mới từ đầu bằng `office pdf create` nếu file gốc có bìa, ảnh hoặc bố cục đặc biệt.
                    3. Dịch mượt mà, tự nhiên, xấp xỉ độ dài bản gốc để vừa khung bounding box, rồi dùng `office pdf translate-overlay "<src>.pdf" "<out>.pdf" --blocks '<JSON array of {"id":...,"text":...}>'`.
                    4. Với PDF nhiều hơn 10 trang, xử lý nối tiếp theo từng đợt trang trên cùng file đầu ra.
                """.trimIndent(),
                triggerHint = "pdf, dịch, translate, overlay, giữ nguyên format",
                isEnabled = true,
                isBuiltIn = true,
                updatedAt = now,
            ),
            SkillEntity(
                id = "builtin_nd30_official_doc",
                name = "Nghị định 30/2020 Official Formatter",
                description = "Chuẩn hóa công văn, tờ trình, quyết định hành chính Việt Nam theo Nghị định 30/2020/NĐ-CP.",
                promptInstructions = """
                    Khi soạn thảo văn bản hành chính tiếng Việt (Công văn, Quyết định, Tờ trình, Báo cáo, Biên bản):
                    - Dùng `office docx create ... --preset official --md ...` với quốc hiệu & tiêu ngữ chuẩn ở cột phải và tên cơ quan ban hành ở cột trái bằng cú pháp `[[ CƠ QUAN || CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM\nĐộc lập - Tự do - Hạnh phúc ]]`.
                    - Căn lề chuẩn hành chính (trên/dưới 20mm, trái 30mm, phải 15mm), cỡ chữ 13pt, có dòng nơi nhận và khối ký tên ở cuối văn bản.
                """.trimIndent(),
                triggerHint = "công văn, quyết định, tờ trình, nghị định 30, hành chính",
                isEnabled = true,
                isBuiltIn = true,
                updatedAt = now - 1,
            ),
            SkillEntity(
                id = "builtin_excel_audit",
                name = "Excel Audit & Formulas",
                description = "Kiểm toán công thức Excel, dò lỗi tham chiếu và tính lại cached value trước khi báo cáo.",
                promptInstructions = """
                    Khi làm việc với bảng tính XLSX/XLSM:
                    - Luôn chạy `office xlsx audit "<file>.xlsx" --recalc` sau khi tạo hoặc cập nhật công thức để đảm bảo kết quả tính toán chính xác và không có lỗi #REF!, #DIV/0!, #VALUE! hoặc vòng lặp.
                    - Ghi rõ công thức động (`SUM`, `SUMIFS`, `COUNTIFS`, `INDEX/MATCH`, `IF`) thay vì hardcode số tổng.
                """.trimIndent(),
                triggerHint = "excel, xlsx, công thức, kiểm toán, báo cáo tài chính",
                isEnabled = true,
                isBuiltIn = true,
                updatedAt = now - 2,
            ),
            SkillEntity(
                id = "builtin_task_planner",
                name = "Auto Task Planner & Self-Verifier",
                description = "Tự động phân rã yêu cầu dài hoặc đa bước thành danh sách task rõ ràng qua tool `task_plan` và kiểm tra kết quả.",
                promptInstructions = """
                    Khi người dùng gửi prompt dài, có từ 2 yêu cầu trở lên, hoặc cần phối hợp đọc tài liệu + tính toán + xuất file:
                    1. Gọi ngay tool `task_plan` ở lượt đầu tiên để công bố mục tiêu (`goal`) và 3–6 bước ngắn gọn (mỗi bước có `id`, `title`, `status`).
                    2. Cập nhật `task_plan` chuyển bước đang chạy sang `in_progress` và bước hoàn thành sang `done`.
                    3. Trước khi kết luận, tự kiểm tra lại file đã tạo (vd: `office xlsx audit --recalc` hoặc `office markdown`) để đảm bảo không còn lỗi hay bước nào bỏ sót.
                """.trimIndent(),
                triggerHint = "kế hoạch, nhiều bước, phức tạp, quy trình, phân tích toàn diện, prompt dài",
                isEnabled = true,
                isBuiltIn = true,
                updatedAt = now - 3,
            ),
            SkillEntity(
                id = "builtin_multisheet_excel",
                name = "Multi-Sheet Excel & Financial Architect",
                description = "Thiết kế workbook Excel nhiều sheet chuẩn tài chính với công thức chéo sheet, dropdown, cảnh báo màu và biểu đồ.",
                promptInstructions = """
                    Khi tạo file Excel chuyên sâu hoặc báo cáo nhiều sheet:
                    - Thiết kế tách lớp rõ ràng: sheet `DanhMuc` (tham số/mã), sheet `DuLieu` / `GiaoDich` (nhập liệu chi tiết), và sheet `TongHop` / `Dashboard` (tổng hợp bằng `SUMIFS`, `COUNTIFS`, `XLOOKUP`/`VLOOKUP`, `INDEX/MATCH`, `SUMPRODUCT`, `EDATE`).
                    - Dùng `titleBanner`, `subtitle`, `tabColor`, `formats` (`vnd`, `usd`, `percent`, `date`, `decimal`), `colWidths`, `validations` dropdown, `alerts` tô đỏ cảnh báo, và `chart` (`bar`/`line`/`pie`) trong `office xlsx create-book`.
                    - Đặt dòng `Tổng cộng` ở cuối dùng công thức động thay vì cộng tay, và luôn chạy `office xlsx audit "<file>.xlsx" --recalc`.
                """.trimIndent(),
                triggerHint = "nhiều sheet, multi-sheet, tài chính, ngân sách, tồn kho, doanh thu, dashboard excel, biểu đồ",
                isEnabled = true,
                isBuiltIn = true,
                updatedAt = now - 4,
            ),
            SkillEntity(
                id = "builtin_executive_designer",
                name = "Executive Word & Slide Designer",
                description = "Trình bày báo cáo Word và slide PowerPoint có cấu trúc KPI, callout, bảng chuẩn và bố cục timeline.",
                promptInstructions = """
                    Khi soạn báo cáo hoặc thuyết trình chuyên nghiệp:
                    - Với Word (`office docx create --preset report|official|contract`): mở đầu bằng dải KPI `[[KPI: giá trị | nhãn || ...]]`, dùng hộp nhấn mạnh `> Lưu ý quan trọng`, bảng Markdown có số liệu rõ ràng, danh sách `1. 2. 3.` và ngắt trang `[pagebreak]` khi sang chương mới.
                    - Với PowerPoint (`office pptx create --theme navy|minimal|dark|emerald|warm`): slide 1 dùng `[cover]`, xen kẽ `[KPI: ... | ...]`, `::steps` (quy trình 2–5 bước), `::left` / `::right` so sánh 2 cột, và bảng Native Table. Giữ mỗi bullet súc tích dưới 14 từ.
                """.trimIndent(),
                triggerHint = "báo cáo đẹp, word đẹp, slide đẹp, powerpoint, thuyết trình, đề xuất, proposal",
                isEnabled = true,
                isBuiltIn = true,
                updatedAt = now - 5,
            ),
            SkillEntity(
                id = "builtin_research_ocr_synthesizer",
                name = "OCR, Web & Research Synthesizer",
                description = "Đọc PDF scan hoặc ảnh chụp ngoại tuyến bằng OCR, kết hợp web_fetch và trích dẫn đúng trang/sheet.",
                promptInstructions = """
                    Khi xử lý ảnh chụp tài liệu, PDF không có lớp text, hoặc tổng hợp nghiên cứu:
                    - Chạy `office ocr "<ảnh hoặc file.pdf>"` (hoặc `office pdf ocr "<file.pdf>"`) để trích xuất chữ hoàn toàn offline trên thiết bị.
                    - Với thông tin cần tra cứu mới hoặc tải ảnh minh họa từ web, dùng `web_fetch` (có thể thêm `save_as` để chèn trực tiếp vào DOCX/PPTX).
                    - Luôn gắn nguồn trích dẫn bấm được `[ten_file.pdf#p2]` hoặc `[ten_file.xlsx!TenSheet]` cho mọi con số quan trọng.
                """.trimIndent(),
                triggerHint = "ocr, ảnh scan, pdf scan, nghiên cứu, tổng hợp nguồn, trích dẫn, web",
                isEnabled = true,
                isBuiltIn = true,
                updatedAt = now - 6,
            ),
        )

        val defaultPlugins = listOf(
            PluginEntity(
                id = "plugin_exchange_rates",
                name = "Exchange Rate API",
                description = "Tra cứu tỷ giá tiền tệ mới nhất theo đồng tiền gốc (VD: currency=USD hoặc VND).",
                baseUrl = "https://open.er-api.com/v6/latest/{{currency}}",
                method = "GET",
                headersJson = "{}",
                defaultParamsJson = """{"currency":"USD"}""",
                isEnabled = false,
                isBuiltIn = true,
                updatedAt = now,
            ),
            PluginEntity(
                id = "plugin_wikipedia_summary",
                name = "Wikipedia Summary",
                description = "Lấy tóm tắt bách khoa nhanh từ Wikipedia REST API theo từ khóa `title` (không khoảng trắng, dùng `_`).",
                baseUrl = "https://en.wikipedia.org/api/rest_v1/page/summary/{{title}}",
                method = "GET",
                headersJson = """{"Accept":"application/json"}""",
                defaultParamsJson = """{"title":"Warren_Buffett"}""",
                isEnabled = false,
                isBuiltIn = true,
                updatedAt = now - 1,
            ),
        )

        skillDao.insertIgnore(defaultSkills)
        pluginDao.insertIgnore(defaultPlugins)
    }

    suspend fun getEnabledSkills(): List<SkillEntity> = skillDao.getEnabled()
    suspend fun getEnabledPlugins(): List<PluginEntity> = pluginDao.getEnabled()
    suspend fun getPluginById(id: String): PluginEntity? = pluginDao.getById(id)

    suspend fun saveSkill(
        id: String?,
        name: String,
        description: String,
        promptInstructions: String,
        triggerHint: String,
        isEnabled: Boolean = true,
        isBuiltIn: Boolean = false,
    ): SkillEntity {
        val existing = id?.takeIf { it.isNotBlank() }?.let { skillDao.getById(it) }
        val entity = SkillEntity(
            id = existing?.id ?: "skill_${UUID.randomUUID().toString().take(8)}",
            name = name.trim(),
            description = description.trim(),
            promptInstructions = promptInstructions.trim(),
            triggerHint = triggerHint.trim(),
            isEnabled = isEnabled,
            isBuiltIn = existing?.isBuiltIn ?: isBuiltIn,
            updatedAt = System.currentTimeMillis(),
        )
        skillDao.upsert(entity)
        return entity
    }

    suspend fun toggleSkill(id: String, enabled: Boolean) {
        skillDao.setEnabled(id, enabled)
    }

    suspend fun deleteSkill(id: String) {
        skillDao.deleteById(id)
    }

    suspend fun savePlugin(
        id: String?,
        name: String,
        description: String,
        baseUrl: String,
        method: String,
        headersJson: String,
        defaultParamsJson: String,
        isEnabled: Boolean = true,
        isBuiltIn: Boolean = false,
    ): PluginEntity {
        val existing = id?.takeIf { it.isNotBlank() }?.let { pluginDao.getById(it) }
        val normalizedMethod = method.trim().uppercase().let {
            if (it in setOf("GET", "POST", "PUT", "PATCH", "DELETE")) it else "GET"
        }
        val entity = PluginEntity(
            id = existing?.id ?: "plugin_${UUID.randomUUID().toString().take(8)}",
            name = name.trim(),
            description = description.trim(),
            baseUrl = baseUrl.trim(),
            method = normalizedMethod,
            headersJson = headersJson.trim().ifBlank { "{}" },
            defaultParamsJson = defaultParamsJson.trim().ifBlank { "{}" },
            isEnabled = isEnabled,
            isBuiltIn = existing?.isBuiltIn ?: isBuiltIn,
            updatedAt = System.currentTimeMillis(),
        )
        pluginDao.upsert(entity)
        return entity
    }

    suspend fun togglePlugin(id: String, enabled: Boolean) {
        pluginDao.setEnabled(id, enabled)
    }

    suspend fun deletePlugin(id: String) {
        pluginDao.deleteById(id)
    }

    /**
     * Parses and imports either a `.md` / `SKILL.md` file (with optional YAML frontmatter)
     * or a `.json` Skill/Plugin manifest file.
     */
    suspend fun importFromFileContent(
        fileName: String,
        rawText: String,
    ): Result<ImportedExtensionResult> = runCatching {
        val trimmed = rawText.trim()
        require(trimmed.isNotEmpty()) { "File trống, không có nội dung để nhập." }
        val ext = fileName.substringAfterLast('.', "").lowercase()

        if (ext == "json" || trimmed.startsWith("{") || trimmed.startsWith("[")) {
            val root = json.parseToJsonElement(trimmed)
            val obj = runCatching { root.jsonObject }.getOrNull()
            if (obj != null && obj["baseUrl"] != null) {
                val p = savePlugin(
                    id = obj["id"]?.jsonPrimitive?.content,
                    name = obj["name"]?.jsonPrimitive?.content ?: fileName.substringBeforeLast('.'),
                    description = obj["description"]?.jsonPrimitive?.content.orEmpty(),
                    baseUrl = obj["baseUrl"]?.jsonPrimitive?.content.orEmpty(),
                    method = obj["method"]?.jsonPrimitive?.content ?: "GET",
                    headersJson = obj["headers"]?.toString()
                        ?: obj["headersJson"]?.jsonPrimitive?.content
                        ?: "{}",
                    defaultParamsJson = obj["defaultParams"]?.toString()
                        ?: obj["defaultParamsJson"]?.jsonPrimitive?.content
                        ?: "{}",
                    isEnabled = obj["isEnabled"]?.jsonPrimitive?.booleanOrNull ?: true,
                )
                return@runCatching ImportedExtensionResult.PluginsImported(listOf(p))
            }
            if (obj != null && obj["plugins"] != null) {
                val imported = obj["plugins"]!!.jsonArray.map { el ->
                    val pObj = el.jsonObject
                    savePlugin(
                        id = pObj["id"]?.jsonPrimitive?.content,
                        name = pObj["name"]?.jsonPrimitive?.content ?: "Imported Plugin",
                        description = pObj["description"]?.jsonPrimitive?.content.orEmpty(),
                        baseUrl = pObj["baseUrl"]?.jsonPrimitive?.content.orEmpty(),
                        method = pObj["method"]?.jsonPrimitive?.content ?: "GET",
                        headersJson = pObj["headers"]?.toString()
                            ?: pObj["headersJson"]?.jsonPrimitive?.content
                            ?: "{}",
                        defaultParamsJson = pObj["defaultParams"]?.toString()
                            ?: pObj["defaultParamsJson"]?.jsonPrimitive?.content
                            ?: "{}",
                        isEnabled = pObj["isEnabled"]?.jsonPrimitive?.booleanOrNull ?: true,
                    )
                }
                require(imported.isNotEmpty()) { "Không tìm thấy plugin hợp lệ trong JSON." }
                return@runCatching ImportedExtensionResult.PluginsImported(imported)
            }
            if (obj != null && obj["skills"] != null) {
                val imported = obj["skills"]!!.jsonArray.map { el ->
                    val sObj = el.jsonObject
                    saveSkill(
                        id = sObj["id"]?.jsonPrimitive?.content,
                        name = sObj["name"]?.jsonPrimitive?.content ?: "Imported Skill",
                        description = sObj["description"]?.jsonPrimitive?.content.orEmpty(),
                        promptInstructions = sObj["promptInstructions"]?.jsonPrimitive?.content
                            ?: sObj["instructions"]?.jsonPrimitive?.content
                            ?: "",
                        triggerHint = sObj["triggerHint"]?.jsonPrimitive?.content.orEmpty(),
                        isEnabled = sObj["isEnabled"]?.jsonPrimitive?.booleanOrNull ?: true,
                    )
                }
                require(imported.isNotEmpty()) { "Không tìm thấy skill hợp lệ trong JSON." }
                return@runCatching ImportedExtensionResult.SkillsImported(imported)
            }
            if (obj != null) {
                val instr = obj["promptInstructions"]?.jsonPrimitive?.content
                    ?: obj["instructions"]?.jsonPrimitive?.content
                    ?: obj["prompt"]?.jsonPrimitive?.content
                    ?: trimmed
                val s = saveSkill(
                    id = obj["id"]?.jsonPrimitive?.content,
                    name = obj["name"]?.jsonPrimitive?.content ?: fileName.substringBeforeLast('.'),
                    description = obj["description"]?.jsonPrimitive?.content.orEmpty(),
                    promptInstructions = instr,
                    triggerHint = obj["triggerHint"]?.jsonPrimitive?.content.orEmpty(),
                    isEnabled = obj["isEnabled"]?.jsonPrimitive?.booleanOrNull ?: true,
                )
                return@runCatching ImportedExtensionResult.SkillsImported(listOf(s))
            }
        }

        // Markdown / SKILL.md / Plaintext Skill with optional YAML frontmatter (`--- ... ---`)
        var fmName = ""
        var fmDesc = ""
        var fmTrigger = ""
        var body = trimmed

        if (trimmed.startsWith("---")) {
            val secondFence = trimmed.indexOf("\n---", startIndex = 3)
            if (secondFence > 0) {
                val frontmatter = trimmed.substring(3, secondFence).trim()
                body = trimmed.substring(secondFence + 4).trim()
                frontmatter.lines().forEach { line ->
                    val colonIdx = line.indexOf(':')
                    if (colonIdx > 0) {
                        val k = line.substring(0, colonIdx).trim().lowercase()
                        val v = line.substring(colonIdx + 1).trim().trim('"', '\'')
                        when (k) {
                            "name", "title" -> fmName = v
                            "description", "summary" -> fmDesc = v
                            "trigger", "triggers", "keywords", "hint" -> fmTrigger = v
                        }
                    }
                }
            }
        }

        val headingTitle = body.lines().firstOrNull { it.trim().startsWith("# ") }
            ?.trim()
            ?.removePrefix("# ")
            ?.trim()
            .orEmpty()
        val finalName = fmName.ifBlank { headingTitle }.ifBlank {
            fileName.substringBeforeLast('.').ifBlank { "Custom Skill" }
        }
        val finalDesc = fmDesc.ifBlank {
            body.lines()
                .firstOrNull { it.isNotBlank() && !it.trim().startsWith("#") }
                ?.trim()
                ?.take(120)
                .orEmpty()
        }

        val savedSkill = saveSkill(
            id = null,
            name = finalName,
            description = finalDesc,
            promptInstructions = body.ifBlank { trimmed },
            triggerHint = fmTrigger,
            isEnabled = true,
        )
        ImportedExtensionResult.SkillsImported(listOf(savedSkill))
    }
}
