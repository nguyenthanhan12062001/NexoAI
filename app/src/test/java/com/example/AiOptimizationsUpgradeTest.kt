package com.example

import com.example.agent.SubAgentEngine
import com.example.agent.SubAgentRole
import com.example.agent.SubAgentTier
import com.example.data.AppSettings
import com.example.data.DocumentRagRepository
import com.example.data.DocumentRagRepository.Companion.PromptRagIntent
import com.example.data.FallbackRule
import com.example.data.SettingsRepository
import com.example.llm.ContextManager
import com.example.llm.LlmMessage
import com.example.llm.ProviderType
import com.example.office.DocxProEngine
import com.example.office.PptxProEngine
import com.example.office.XlsxProEngine
import com.example.tools.ToolRegistry
import com.example.tools.ToolRouter
import com.example.ui.i18n.AppLanguageOption
import com.example.validation.OfficeAutoVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Locale

class AiOptimizationsUpgradeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `system default language maps vi id legacy in and falls back to en`() {
        assertEquals(AppLanguageOption.VI, SettingsRepository.resolveSystemDefaultLanguage(Locale("vi", "VN")))
        assertEquals(AppLanguageOption.ID, SettingsRepository.resolveSystemDefaultLanguage(Locale("id", "ID")))
        @Suppress("DEPRECATION")
        assertEquals(AppLanguageOption.ID, SettingsRepository.resolveSystemDefaultLanguage(Locale("in", "ID")))
        assertEquals(AppLanguageOption.EN, SettingsRepository.resolveSystemDefaultLanguage(Locale("en", "US")))
        assertEquals(AppLanguageOption.EN, SettingsRepository.resolveSystemDefaultLanguage(Locale("ja", "JP")))
        assertEquals(AppLanguageOption.ID, AppLanguageOption.fromCode("in"))
    }

    @Test
    fun `dynamic tool router keeps casual prompts minimal and unlocks on intent or activation`() {
        val casual = ToolRouter.route(
            userQuery = "Chào bạn, hôm nay thế nào?",
            attachedExtensions = emptySet(),
            hasActivePlugins = false,
        )
        assertEquals(ToolRouter.CORE_TOOL_IDS, casual.routedToolIds)
        assertTrue(casual.dormantGroupsSummary.contains("excel_data"))

        val excelTurn = ToolRouter.route(
            userQuery = "Tạo dashboard doanh thu và KPI bằng Excel",
            attachedExtensions = setOf("xlsx"),
            hasActivePlugins = false,
        )
        assertTrue("excel_workbook_tool" in excelTurn.routedToolIds)
        assertTrue("local_sql_tool" in excelTurn.routedToolIds)
        assertFalse("powerpoint_deck_tool" in excelTurn.routedToolIds)

        val pdfOcrTurn = ToolRouter.route(
            userQuery = "OCR trang 1 giúp mình",
            attachedExtensions = setOf("pdf"),
            hasActivePlugins = false,
        )
        assertTrue("pdf_document_tool" in pdfOcrTurn.routedToolIds)

        val unlockedTurn = ToolRouter.route(
            userQuery = "Kiểm tra giúp tôi",
            attachedExtensions = emptySet(),
            hasActivePlugins = false,
            unlockedGroups = setOf("web_plugin"),
        )
        assertTrue("web_fetch" in unlockedTurn.routedToolIds)
        assertTrue("plugin_call" in unlockedTurn.routedToolIds)

        val catalog = ToolRegistry().buildCompactDiscoveryCatalogText(
            routedToolIds = casual.routedToolIds,
            dormantGroupsSummary = casual.dormantGroupsSummary,
        )
        assertTrue(catalog.contains("[ACTIVE_ROUTED_TOOLS]"))
        assertTrue(catalog.contains("activate_tools"))
    }

    @Test
    fun `subagent engine tiers models intelligently between fast balanced and smart`() {
        val dummySettings = AppSettings(
            activeProviderId = ProviderType.GEMINI.id,
            activeModelId = "gemini-2.5-pro",
            geminiApiKey = "test-key",
            fastModeEnabled = true,
            fallbackChain = listOf(
                FallbackRule(ProviderType.KILO_FREE.id, "kilo-auto/free"),
            ),
        )

        val fastRoute = SubAgentEngine.selectRouteForTier(SubAgentTier.FAST, dummySettings)
        assertEquals(ProviderType.GEMINI.id to "gemini-2.5-flash-lite", fastRoute)

        val smartRoute = SubAgentEngine.selectRouteForTier(SubAgentTier.SMART, dummySettings)
        assertEquals(ProviderType.GEMINI.id to "gemini-2.5-pro", smartRoute)

        assertEquals(SubAgentTier.FAST, SubAgentTier.fromId(null, SubAgentRole.RESEARCHER))
        assertEquals(SubAgentTier.BALANCED, SubAgentTier.fromId(null, SubAgentRole.ANALYST))
    }

    @Test
    fun `context manager compresses huge markdown tables csvs and emits evicted messages for semantic compaction`() {
        val mdTable = buildString {
            appendLine("| ID | San pham | Doanh thu |")
            appendLine("|---|---|---|")
            for (i in 1..60) {
                appendLine("| $i | Mat hang so $i với mô tả rất dài để vượt ngưỡng ký tự nén tự động | ${i * 100000} |")
            }
            appendLine("| Tong | Tat ca | 183000000 |")
        }
        val compressedMd = ContextManager.compressToolObservation(mdTable, maxChars = 1_800)
        assertTrue(compressedMd.length < mdTable.length)
        assertTrue(compressedMd.contains("| ID | San pham | Doanh thu |"))
        assertTrue(compressedMd.contains("| Tong | Tat ca | 183000000 |"))
        assertTrue(compressedMd.contains("Đã nén"))

        val history = mutableListOf(LlmMessage(role = "system", content = "SYSTEM_PREFIX"))
        for (i in 1..14) {
            history.add(LlmMessage(role = "user", content = "Yeu cau thu $i: " + "chi tiet ".repeat(140)))
            history.add(LlmMessage(role = "assistant", content = "Ket qua thu $i: " + "phan tich ".repeat(140)))
        }
        val outcome = ContextManager.compactForBudget(
            messages = history,
            compactedSummary = null,
            contextWindowTokens = 8_000,
            thresholdRatio = 0.60f,
        )
        assertTrue(outcome.didCompact)
        assertTrue(outcome.evictedMessages.isNotEmpty())
        assertEquals("SYSTEM_PREFIX", outcome.messages.first().content)

        val semanticPrompt = ContextManager.buildSemanticSummaryPrompt(
            previousSummary = "Muc tieu cu: Bao cao quy 1",
            evictedMessages = outcome.evictedMessages,
            responseLanguage = "Vietnamese",
        )
        assertEquals(2, semanticPrompt.size)
        assertTrue(semanticPrompt[1].content.contains("[PREVIOUS_SUMMARY]"))
        assertTrue(semanticPrompt[1].content.contains("[EVICTED_TURNS]"))
    }

    @Test
    fun `office auto verifier passes valid office deliverables and flags xlsx formula errors`() {
        val wsDir = tempFolder.root

        val validXlsx = File(wsDir, "valid_report.xlsx")
        XlsxProEngine.createWorkbookFromJsonSpec(
            specJson = """{"theme":"navy","sheets":[{"name":"Summary","columns":["Item","Qty","Total"],"formats":["text","integer","integer"],"rows":[["Pen",5,"=B2*2"],["Tong","=SUM(B2:B2)","=SUM(C2:C2)"]]}]}""",
            outFile = validXlsx,
        )

        val validDocx = File(wsDir, "valid_doc.docx")
        DocxProEngine.createProDocx(
            markdown = "# Bao cao\n\nNoi dung kiem tra XML hop le.",
            outFile = validDocx,
            presetId = "executive",
        )

        val validPptx = File(wsDir, "valid_deck.pptx")
        PptxProEngine.createProPptx(
            markdown = "# Slide 1\nSubtitle\n---\n## Slide 2\n- Diem 1",
            outFile = validPptx,
            themeId = "ocean",
        )

        val okReport = OfficeAutoVerifier.verifyTouchedOfficeFiles(
            appContext = null,
            workspaceDir = wsDir,
            touchedFileNames = listOf(validXlsx.name, validDocx.name, validPptx.name),
            existingOutput = "",
        )
        assertTrue(okReport.allPassed)
        assertTrue(okReport.summaryText.contains("Auto-Verify OK"))
        assertFalse(okReport.summaryText.contains("AUTO_VERIFY_WARNING"))

        val brokenXlsx = File(wsDir, "broken_formula.xlsx")
        XlsxProEngine.createWorkbookFromJsonSpec(
            specJson = """{"sheets":[{"name":"Err","columns":["A","B"],"rows":[["X","=UNKNOWNFUNC(1,2)"]]}]}""",
            outFile = brokenXlsx,
        )
        val failReport = OfficeAutoVerifier.verifyTouchedOfficeFiles(
            appContext = null,
            workspaceDir = wsDir,
            touchedFileNames = listOf(brokenXlsx.name),
            existingOutput = "",
        )
        assertFalse(failReport.allPassed)
        assertTrue(failReport.summaryText.contains("AUTO_VERIFY_WARNING"))
    }

    @Test
    fun `intent aware rag classifier distinguishes formatting summary qa and casual chat`() {
        assertEquals(
            PromptRagIntent.FORMATTING_OR_TRANSFORM,
            DocumentRagRepository.classifyRagIntent("Hãy format A4 in ngang giúp mình file này"),
        )
        assertEquals(
            PromptRagIntent.FULL_ANALYSIS_OR_SUMMARY,
            DocumentRagRepository.classifyRagIntent("Đọc toàn bộ và tóm tắt chi tiết hợp đồng này"),
        )
        assertEquals(
            PromptRagIntent.TARGETED_QA,
            DocumentRagRepository.classifyRagIntent("Điều khoản phạt vi phạm nằm ở mục nào?"),
        )
        assertFalse(DocumentRagRepository.isLikelyDocumentQuery("Chào bạn"))
        assertTrue(DocumentRagRepository.isLikelyDocumentQuery("Tìm doanh thu quý 3 trong file report.xlsx"))
    }
}
