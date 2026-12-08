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
        val normalizedMethod = method.trim().uppercase().let { if (it == "POST") "POST" else "GET" }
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
