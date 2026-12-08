package com.example.data

import com.example.data.db.ChatMessageEntity
import com.example.data.db.MemoryDao
import com.example.data.db.MemoryNoteEntity
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class MemoryRepository(private val memoryDao: MemoryDao) {

    fun observeAllMemories(): Flow<List<MemoryNoteEntity>> = memoryDao.observeAll()

    suspend fun getPromptMemories(workspaceId: String, limit: Int = 10): List<MemoryNoteEntity> {
        return memoryDao.getRelevantForWorkspace(workspaceId).take(limit)
    }

    suspend fun getStyleMemories(limit: Int = 12): List<MemoryNoteEntity> {
        return memoryDao.getStyleNotes(limit)
    }

    suspend fun saveMemory(
        scope: String,
        workspaceId: String,
        topic: String,
        content: String,
        importance: Int = 3,
    ): MemoryNoteEntity {
        val cleanScope = when (scope.lowercase()) {
            "global" -> "global"
            "style" -> "style"
            else -> "workspace"
        }
        val cleanWs = if (cleanScope == "workspace") workspaceId else ""
        val cleanTopic = topic.trim().ifBlank { "Ghi chú" }
        val existing = if (cleanScope == "style") {
            memoryDao.getStyleByTopic(cleanTopic)
        } else {
            memoryDao.getRelevantForWorkspace(cleanWs)
                .firstOrNull { it.scope == cleanScope && it.topic.equals(cleanTopic, ignoreCase = true) }
        }

        val note = MemoryNoteEntity(
            id = existing?.id ?: UUID.randomUUID().toString(),
            scope = cleanScope,
            workspaceId = cleanWs,
            topic = cleanTopic,
            content = content.trim(),
            importance = importance.coerceIn(1, 5),
            updatedAt = System.currentTimeMillis(),
        )
        memoryDao.upsert(note)
        return note
    }

    suspend fun searchMemories(workspaceId: String, query: String): List<MemoryNoteEntity> {
        val all = memoryDao.getRelevantForWorkspace(workspaceId) + memoryDao.getStyleNotes(20)
        if (query.isBlank()) return all
        val tokens = query.lowercase().split(Regex("""\s+""")).filter { it.length > 1 }
        return all.filter { note ->
            val hay = "${note.topic} ${note.content}".lowercase()
            tokens.any { hay.contains(it) }
        }
    }

    suspend fun deleteMemory(id: String) = memoryDao.deleteById(id)

    suspend fun clearAll() = memoryDao.clearAll()

    /**
     * Zero-latency local heuristic extraction for durable user rules/preferences stated explicitly in chat.
     */
    suspend fun autoExtractFromTurn(workspaceId: String, userText: String) {
        val clean = userText.trim()
        if (clean.length < 12 || clean.length > 600) return

        val lower = clean.lowercase()
        val isGlobalPref = listOf(
            "luôn trả lời", "mặc định in", "hãy nhớ rằng", "từ giờ trở đi", "phong cách viết của tôi",
            "tôi thích định dạng", "always reply", "always format", "remember that i",
            "selalu jawab", "ingat bahwa saya",
        ).any { lower.contains(it) }

        val isWorkspaceRule = listOf(
            "dự án này", "công ty tôi là", "tên công ty:", "mã dự án:", "kpi của",
            "quy chuẩn báo cáo", "project name:", "our company",
        ).any { lower.contains(it) }

        if (!isGlobalPref && !isWorkspaceRule) return

        val scope = if (isGlobalPref) "global" else "workspace"
        val topic = when {
            lower.contains("a4") || lower.contains("lề") || lower.contains("margin") -> "Quy chuẩn in A4"
            lower.contains("công ty") || lower.contains("company") -> "Thông tin công ty"
            lower.contains("phong cách") || lower.contains("trả lời") || lower.contains("style") -> "Phong cách phản hồi"
            else -> "Quy tắc người dùng"
        }

        val existing = memoryDao.getRelevantForWorkspace(workspaceId)
        val duplicate = existing.any {
            it.content.equals(clean, ignoreCase = true) ||
                (it.topic == topic && it.content.contains(clean.take(40), ignoreCase = true))
        }
        if (!duplicate) {
            saveMemory(
                scope = scope,
                workspaceId = workspaceId,
                topic = topic,
                content = clean.take(260),
                importance = 4,
            )
        }
    }

    /**
     * Adaptive conversational habit & persona learning (ChatGPT-like Memory + Implicit Signals).
     * Runs silently in IO after a turn finishes without blocking responses or costing extra LLM tokens.
     */
    suspend fun learnFromConversationAndSignals(
        workspaceId: String,
        recentMessages: List<ChatMessageEntity>,
        isRetryOrEdit: Boolean,
        adaptiveEnabled: Boolean,
    ) {
        if (!adaptiveEnabled) return
        val userMessages = recentMessages.filter { it.role == "user" && it.content.isNotBlank() }
        val latestText = userMessages.lastOrNull()?.content?.trim() ?: return
        val lower = latestText.lowercase()

        // Always keep explicit global/workspace rule extraction active too
        autoExtractFromTurn(workspaceId, latestText)

        // --- Tier 1: Explicit conversational style cues ---
        if (listOf("gọi mình", "xưng mình", "xưng bạn", "nói chuyện kiểu bạn bè").any { lower.contains(it) }) {
            saveMemory("style", "", "Cách xưng hô", "Dùng xưng hô gần gũi (mình / bạn), tự nhiên như đồng nghiệp thân thiện.", importance = 5)
        } else if (listOf("gọi em", "xưng anh", "xưng chị", "gọi tôi là").any { lower.contains(it) }) {
            saveMemory("style", "", "Cách xưng hô", "Lịch sự theo ngữ cảnh xưng hô người dùng yêu cầu ($latestText).".take(180), importance = 5)
        }

        if (listOf("ngắn gọn", "nói ngắn", "tóm tắt nhanh", "đi thẳng vào", "quá dài", "dài dòng", "too long", "be brief", "ringkas").any { lower.contains(it) }) {
            val imp = if (isRetryOrEdit) 5 else 4
            saveMemory("style", "", "Độ dài câu trả lời", "Ưu tiên câu trả lời ngắn gọn, súc tích, đi thẳng vào trọng tâm; tránh rào đón.", importance = imp)
        } else if (listOf("chi tiết hơn", "giải thích kỹ", "từng bước", "step by step", "explain in detail", "lebih detail").any { lower.contains(it) }) {
            val imp = if (isRetryOrEdit) 5 else 4
            saveMemory("style", "", "Độ dài câu trả lời", "Giải thích chi tiết từng bước, nêu rõ lý do và ví dụ minh họa khi cần.", importance = imp)
        }

        if (listOf("đừng dùng emoji", "không emoji", "không icon", "no emoji", "bỏ emoji", "nghiêm túc").any { lower.contains(it) }) {
            saveMemory("style", "", "Biểu tượng & Giọng điệu", "Không sử dụng emoji; giữ văn phong chuyên nghiệp, mạch lạc.", importance = 5)
        } else if (listOf("tự nhiên như chatgpt", "nói tự nhiên", "thoải mái", "trò chuyện tự nhiên", "conversational").any { lower.contains(it) }) {
            saveMemory("style", "", "Biểu tượng & Giọng điệu", "Trò chuyện tự nhiên, linh hoạt, phản hồi mượt như con người; tránh gò bó cứng nhắc.", importance = 5)
        }

        // Work role / industry detection
        val roleMatched = when {
            listOf("kế toán", "báo cáo tài chính", "thuế", "hóa đơn").any { lower.contains(it) } ->
                "Người dùng làm mảng Kế toán / Tài chính — ưu tiên số liệu chính xác, công thức Excel chuẩn & bảng đối chiếu."
            listOf("quản lý kho", "tồn kho", "nhập xuất tồn", "kho vận").any { lower.contains(it) } ->
                "Người dùng quản lý Kho / Vận hành — ưu tiên Excel nhiều sheet (Nhập/Xuất/Tồn), cảnh báo hết hàng & SUMIFS."
            listOf("nhân sự", "hợp đồng lao động", "chấm công", "tuyển dụng").any { lower.contains(it) } ->
                "Người dùng làm Nhân sự / Hành chính — ưu tiên Word mẫu chuẩn Nghị định 30, hợp đồng & bảng chấm công/lương."
            listOf("giáo viên", "bài giảng", "sinh viên", "nghiên cứu").any { lower.contains(it) } ->
                "Người dùng làm Giáo dục / Nghiên cứu — ưu tiên bố cục slide rõ ràng và giải thích sư phạm dễ hiểu."
            else -> null
        }
        if (roleMatched != null) {
            saveMemory("style", "", "Lĩnh vực công việc", roleMatched, importance = 4)
        }

        if (listOf("nghị định 30", "thể thức hành chính", "công văn", "quyết định").any { lower.contains(it) }) {
            saveMemory("style", "", "Mẫu văn bản ưu tiên", "Khi soạn văn bản hành chính Việt Nam, luôn dùng preset `official` chuẩn Nghị định 30/2020.", importance = 5)
        }

        // --- Tier 2: Background pattern consolidation across >= 4 recent user turns ---
        if (userMessages.size >= 4) {
            val recentSlice = userMessages.takeLast(8)
            val wordCounts = recentSlice.map { it.content.trim().split(Regex("""\s+""")).size }
            val avgWords = wordCounts.average()
            val explicitLengthExists = memoryDao.getStyleByTopic("Độ dài câu trả lời") != null

            if (!explicitLengthExists) {
                if (avgWords < 12.0) {
                    saveMemory(
                        "style", "", "Nhịp độ giao tiếp",
                        "Người dùng thường nhắn ngắn, nhanh — hãy trả lời gọn gàng, ý chính rõ ràng trước khi mở rộng.",
                        importance = 2,
                    )
                } else if (avgWords >= 35.0) {
                    saveMemory(
                        "style", "", "Nhịp độ giao tiếp",
                        "Người dùng thường cung cấp bối cảnh dài, chi tiết — hãy phản hồi sâu sắc, bao quát đủ các ý đã nêu.",
                        importance = 2,
                    )
                }
            }

            // Detect natural pronoun pattern if user didn't set an explicit override
            val explicitPronoun = memoryDao.getStyleByTopic("Cách xưng hô")
            if (explicitPronoun == null) {
                val joined = recentSlice.joinToString(" ") { it.content.lowercase() }
                val minhCount = Regex("""\bmình\b""").findAll(joined).count()
                val emCount = Regex("""\bem\b""").findAll(joined).count()
                val toiCount = Regex("""\btôi\b""").findAll(joined).count()
                when {
                    minhCount >= 3 && minhCount > toiCount -> saveMemory(
                        "style", "", "Xưng hô tự nhiên",
                        "Người dùng thường xưng 'mình' — hãy phản hồi thân thiện, tự nhiên (có thể xưng 'mình'/'NexoAI' và gọi 'bạn').",
                        importance = 2,
                    )
                    emCount >= 3 -> saveMemory(
                        "style", "", "Xưng hô tự nhiên",
                        "Người dùng thường xưng 'em' — giữ thái độ tôn trọng, hỗ trợ nhiệt tình.",
                        importance = 2,
                    )
                    toiCount >= 3 -> saveMemory(
                        "style", "", "Xưng hô tự nhiên",
                        "Người dùng thường xưng 'tôi' — dùng văn phong lịch sự, chuyên nghiệp ('tôi' / 'bạn' hoặc 'anh/chị').",
                        importance = 2,
                    )
                }
            }
        }
    }
}
