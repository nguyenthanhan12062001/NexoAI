package com.example.tools

import java.util.Locale

enum class ToolRouteGroup(val id: String, val label: String, val toolIds: Set<String>) {
    EXCEL_DATA(
        id = "excel_data",
        label = "Excel, CSV/JSON & SQL",
        toolIds = setOf("excel_workbook_tool", "data_csv_json_tool", "data_transform_tool", "local_sql_tool"),
    ),
    OFFICE_SPECIALISTS(
        id = "office_specialists",
        label = "Word, PDF, PowerPoint, Compare & Convert",
        toolIds = setOf("word_document_tool", "pdf_document_tool", "powerpoint_deck_tool", "office_compare_tool", "office_convert_tool"),
    ),
    FILE_WORKFLOW(
        id = "file_workflow",
        label = "File management, Versions, Automation & DAG Workflows",
        toolIds = setOf("file_search_tool", "file_metadata_tool", "file_manage_tool", "file_version_tool", "automation_pipeline_tool", "workflow_run_tool"),
    ),
    WEB_PLUGIN(
        id = "web_plugin",
        label = "Web Fetch & REST Plugins",
        toolIds = setOf("web_fetch", "plugin_call"),
    ),
    ;

    companion object {
        fun fromId(raw: String): ToolRouteGroup? =
            entries.firstOrNull { it.id.equals(raw.trim(), ignoreCase = true) }
    }
}

data class RoutedToolsResult(
    val routedToolIds: Set<String>,
    val activeGroupIds: Set<String>,
    val dormantGroupsSummary: String,
)

/**
 * Dynamically selects only the tool schemas relevant to the user's request and attached files,
 * dramatically reducing per-turn input token overhead while keeping `activate_tools` ready for on-demand expansion.
 */
object ToolRouter {

    val CORE_TOOL_IDS = setOf(
        "office_cli",
        "memory_tool",
        "task_plan",
        "spawn_subagent",
        "activate_tools",
        "validation_tool",
    )

    fun route(
        userQuery: String,
        attachedExtensions: Set<String>,
        hasActivePlugins: Boolean,
        unlockedGroups: Set<String> = emptySet(),
        alreadyUsedToolIds: Set<String> = emptySet(),
    ): RoutedToolsResult {
        val q = userQuery.lowercase(Locale.ROOT)
        val exts = attachedExtensions.map { it.lowercase(Locale.ROOT) }.toSet()

        val selected = LinkedHashSet(CORE_TOOL_IDS)
        selected.addAll(alreadyUsedToolIds)

        val activeGroups = LinkedHashSet<String>()

        fun unlockGroup(group: ToolRouteGroup) {
            selected.addAll(group.toolIds)
            activeGroups.add(group.id)
        }

        // Apply explicitly unlocked groups (via `activate_tools`)
        for (gId in unlockedGroups) {
            ToolRouteGroup.fromId(gId)?.let { unlockGroup(it) }
        }

        // Excel / CSV / Data Analytics
        val wantsExcelOrData = exts.any { it in setOf("xlsx", "xlsm", "xls", "csv", "tsv", "json", "bas") } ||
            containsAny(
                q,
                "excel", "xlsx", "bảng tính", "trang tính", "sheet", "csv", "json", "sql",
                "công thức", "formula", "dashboard", "kpi", "biểu đồ", "chart", "pivot", "crosstab",
                "doanh thu", "lợi nhuận", "bảng dữ liệu", "vba",
            )
        if (wantsExcelOrData) {
            unlockGroup(ToolRouteGroup.EXCEL_DATA)
        }

        // Selective Office specialist tools (instead of always blasting all 5 schemas)
        var addedOfficeSpecialist = false
        if ("docx" in exts || "doc" in exts || containsAny(q, "word", "docx", "văn bản", "hợp đồng", "công văn", "biên bản", "mail merge", "điền mẫu", "fill template", "thay thế chữ")) {
            selected.add("word_document_tool")
            addedOfficeSpecialist = true
        }
        if ("pdf" in exts || exts.any { it in setOf("png", "jpg", "jpeg", "webp") } ||
            containsAny(q, "pdf", "scan", "ocr", "watermark", "đóng dấu", "ký tên", "chữ ký", "dịch pdf", "trích xuất trang", "xoay trang", "xóa trang", "đánh số trang", "rotate", "reorder", "page number")
        ) {
            selected.add("pdf_document_tool")
            addedOfficeSpecialist = true
        }
        if ("pptx" in exts || "ppt" in exts || containsAny(q, "pptx", "powerpoint", "slide", "thuyết trình", "deck", "bento", "swot", "thêm slide", "xóa slide", "xuất ảnh slide")) {
            selected.add("powerpoint_deck_tool")
            addedOfficeSpecialist = true
        }
        if (containsAny(q, "so sánh", "compare", "diff", "khác biệt", "đối chiếu")) {
            selected.add("office_compare_tool")
            addedOfficeSpecialist = true
        }
        if (containsAny(q, "chuyển đổi", "convert", "sang pdf", "sang docx", "sang xlsx", "sang csv", "export")) {
            selected.add("office_convert_tool")
            addedOfficeSpecialist = true
        }
        if (addedOfficeSpecialist) {
            activeGroups.add(ToolRouteGroup.OFFICE_SPECIALISTS.id)
        }

        // File Management, Search, Versions, Workflows
        val wantsFilesOrWorkflow = containsAny(
            q,
            "tìm file", "tìm kiếm file", "smart search", "tìm thông minh", "tìm ngữ nghĩa",
            "workspace", "metadata", "phiên bản", "version",
            "khôi phục", "restore", "backup", "đổi tên", "xóa file", "workflow", "pipeline",
            "hàng loạt", "batch", "tự động", "automation",
        )
        if (wantsFilesOrWorkflow) {
            unlockGroup(ToolRouteGroup.FILE_WORKFLOW)
        }

        // Web & REST Plugins
        val wantsWeb = containsAny(q, "http://", "https://", "www.", "trang web", "website", "url", "tải về", "download", "fetch", "tra cứu")
        if (wantsWeb) {
            selected.add("web_fetch")
            activeGroups.add(ToolRouteGroup.WEB_PLUGIN.id)
        }
        if (hasActivePlugins) {
            selected.add("plugin_call")
            activeGroups.add(ToolRouteGroup.WEB_PLUGIN.id)
        }

        val dormant = ToolRouteGroup.entries
            .filter { g -> !g.toolIds.all { it in selected } }
            .joinToString(", ") { "${it.id} (${it.label})" }

        return RoutedToolsResult(
            routedToolIds = selected,
            activeGroupIds = activeGroups,
            dormantGroupsSummary = dormant,
        )
    }

    private fun containsAny(haystack: String, vararg needles: String): Boolean =
        needles.any { haystack.contains(it) }
}
