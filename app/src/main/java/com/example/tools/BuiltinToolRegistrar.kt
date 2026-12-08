package com.example.tools

import android.content.Context
import com.example.agent.SubAgentEngine
import com.example.agent.SubAgentRole
import com.example.agent.SubAgentTier
import com.example.agent.TaskPlanItem
import com.example.agent.WorkflowOrchestrator
import com.example.agent.WorkflowTaskInput
import com.example.automation.AutomationEngine
import com.example.automation.VbaInspector
import com.example.data.AggSpecInput
import com.example.data.DataProcessingEngine
import com.example.data.DataTransformationEngine
import com.example.data.FileVersionRepository
import com.example.data.MemoryRepository
import com.example.data.SkillPluginRepository
import com.example.data.SortSpecInput
import com.example.data.TransformStepSpec
import com.example.data.db.WorkflowTaskEntity
import com.example.office.DocxProEngine
import com.example.office.KotlinOoxmlEngine
import com.example.office.MlKitOcrEngine
import com.example.office.NativeOxideBridge
import com.example.office.OfficeCliExecutor
import com.example.office.OfficeCompareEngine
import com.example.office.PdfEngine
import com.example.office.PptxProEngine
import com.example.office.XlsxFormulaEngine
import com.example.office.XlsxProEngine
import com.example.validation.ValidationEngine
import com.example.web.WebFetcher
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Registers all NexoAI Local Tool Ecosystem modules into [ToolRegistry] so they can be
 * discovered dynamically, validated via schemas, executed through [ToolExecutionManager],
 * and surfaced in UI settings and DAG workflows.
 */
object BuiltinToolRegistrar {

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }

    fun registerAll(
        registry: ToolRegistry,
        appContext: Context,
        officeCli: OfficeCliExecutor,
        memoryRepository: MemoryRepository,
        webFetcher: WebFetcher,
        skillPluginRepository: SkillPluginRepository,
        httpClient: OkHttpClient,
        fileVersionRepository: FileVersionRepository,
        dataTransformationEngine: DataTransformationEngine,
        automationEngine: AutomationEngine,
        workflowOrchestratorProvider: () -> WorkflowOrchestrator,
        onTaskPlanUpdated: ((goal: String, tasks: List<TaskPlanItem>) -> Unit)? = null,
        subAgentEngineProvider: (() -> SubAgentEngine?)? = null,
    ) {
        registerCoreTools(
            registry = registry,
            officeCli = officeCli,
            memoryRepository = memoryRepository,
            webFetcher = webFetcher,
            skillPluginRepository = skillPluginRepository,
            httpClient = httpClient,
            onTaskPlanUpdated = onTaskPlanUpdated,
            subAgentEngineProvider = subAgentEngineProvider,
        )
        registerOfficeTools(registry, appContext, fileVersionRepository)
        registerDataTools(registry, fileVersionRepository, dataTransformationEngine)
        registerFileTools(registry, appContext, fileVersionRepository)
        registerAutomationTools(registry, automationEngine, workflowOrchestratorProvider)
        registerValidationTools(registry, appContext)
    }

    // -------------------------------------------------------------------------
    // Core Unified Tools (Office CLI, Memory, Web, Plugins, Task Plan)
    // -------------------------------------------------------------------------

    private fun registerCoreTools(
        registry: ToolRegistry,
        officeCli: OfficeCliExecutor,
        memoryRepository: MemoryRepository,
        webFetcher: WebFetcher,
        skillPluginRepository: SkillPluginRepository,
        httpClient: OkHttpClient,
        onTaskPlanUpdated: ((goal: String, tasks: List<TaskPlanItem>) -> Unit)?,
        subAgentEngineProvider: (() -> SubAgentEngine?)?,
    ) {
        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "office_cli",
                    displayName = "Office CLI Unified Engine",
                    category = ToolCategory.OFFICE,
                    description = "Run Office CLI commands inside workspace to inspect, search, edit, format A4, or create PDF, DOCX, XLSX, PPTX, DOC, XLS, PPT, CSV, MD, TXT files.",
                    parameterSchema = schemaObj(
                        props = mapOf(
                            "command" to propStr("CLI command starting with 'office', e.g. 'office ls' or 'office markdown report.docx'"),
                        ),
                        required = listOf("command"),
                    ),
                    requiredPermissions = setOf(ToolPermission.READ, ToolPermission.WRITE, ToolPermission.EXECUTE),
                    riskLevel = ToolRiskLevel.MEDIUM,
                    timeoutMs = 60_000L,
                )

                override fun isReadOnlyInvocation(args: JsonObject): Boolean {
                    val cmd = args.str("command") ?: return false
                    val tokens = OfficeCliExecutor.tokenize(cmd)
                    val trimmed = if (tokens.firstOrNull() in setOf("office", "office-oxide")) tokens.drop(1) else tokens
                    val sub = trimmed.getOrNull(0)?.lowercase(Locale.US).orEmpty()
                    val sub2 = trimmed.getOrNull(1)?.lowercase(Locale.US).orEmpty()
                    return when (sub) {
                        "ls", "list", "info", "text", "read", "markdown", "md", "html", "ir", "search", "grep", "help", "compare", "diff" -> true
                        "xlsx" -> sub2 in setOf("sheets", "read", "audit")
                        "pptx" -> sub2 in setOf("slides", "read")
                        "pdf" -> sub2 in setOf("info", "read", "search", "extract-blocks")
                        "batch" -> sub2 == "info"
                        else -> false
                    }
                }

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    val cmd = args.str("command")?.trim().orEmpty()
                    if (cmd.isBlank()) return fail(metadata.id, "Empty command for office_cli")
                    val cliRes = officeCli.execute(cmd, ctx.workspaceDir, ctx.workspaceId)
                    val out = buildString {
                        if (cliRes.stdout.isNotBlank()) appendLine(cliRes.stdout)
                        if (cliRes.stderr.isNotBlank()) appendLine("[stderr] ${cliRes.stderr}")
                        if (cliRes.touchedFiles.isNotEmpty()) {
                            appendLine("[files_touched] ${cliRes.touchedFiles.joinToString { it.name }}")
                        }
                    }.trim().ifBlank { "Exit code: ${cliRes.exitCode}" }
                    return ToolExecutionResult(
                        toolId = metadata.id,
                        status = if (cliRes.exitCode == 0) ExecutionStatus.COMPLETED else ExecutionStatus.FAILED,
                        output = out,
                        error = if (cliRes.exitCode == 0) null else cliRes.stderr.ifBlank { "Command exited with ${cliRes.exitCode}" },
                        touchedFiles = cliRes.touchedFiles.map { it.name },
                    )
                }
            },
        )

        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "memory_tool",
                    displayName = "Long-Term Memory",
                    category = ToolCategory.AUTOMATION,
                    description = "Save, search, list, or delete durable local AI memory notes (global preferences, communication style, or workspace KPIs/facts).",
                    parameterSchema = schemaObj(
                        props = mapOf(
                            "action" to propEnum("Action: save, search, list, delete", listOf("save", "search", "list", "delete")),
                            "scope" to propStr("For save: global | workspace | style"),
                            "topic" to propStr("Short memory topic title"),
                            "content" to propStr("Detailed memory note content"),
                            "query" to propStr("Search query or note ID for delete"),
                        ),
                        required = listOf("action"),
                    ),
                    requiredPermissions = setOf(ToolPermission.READ, ToolPermission.WRITE, ToolPermission.DELETE),
                    riskLevel = ToolRiskLevel.LOW,
                )

                override fun isReadOnlyInvocation(args: JsonObject): Boolean =
                    args.str("action")?.lowercase(Locale.US) in setOf("search", "list")

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    val action = args.str("action")?.lowercase(Locale.US).orEmpty()
                    val scope = args.str("scope") ?: "workspace"
                    val topic = args.str("topic").orEmpty()
                    val content = args.str("content").orEmpty()
                    val query = args.str("query").orEmpty()
                    return when (action) {
                        "save" -> {
                            if (content.isBlank()) fail(metadata.id, "Cannot save empty memory content.")
                            else {
                                val saved = memoryRepository.saveMemory(scope, ctx.workspaceId, topic.ifBlank { "Note" }, content)
                                ok(metadata.id, "Saved memory [${saved.scope}] '${saved.topic}' (id=${saved.id})")
                            }
                        }
                        "search" -> {
                            val hits = memoryRepository.searchMemories(ctx.workspaceId, query)
                            val txt = if (hits.isEmpty()) "No matching memories." else hits.joinToString("\n") {
                                "- [${it.scope}] (${it.id}) ${it.topic}: ${it.content}"
                            }
                            ok(metadata.id, txt)
                        }
                        "list" -> {
                            val all = memoryRepository.getPromptMemories(ctx.workspaceId, limit = 25)
                            val txt = if (all.isEmpty()) "No saved memories." else all.joinToString("\n") {
                                "- [${it.scope}] (${it.id}) ${it.topic}: ${it.content}"
                            }
                            ok(metadata.id, txt)
                        }
                        "delete" -> {
                            if (query.isBlank()) fail(metadata.id, "Missing memory note ID in 'query'.")
                            else {
                                memoryRepository.deleteMemory(query)
                                ok(metadata.id, "Deleted memory $query")
                            }
                        }
                        else -> fail(metadata.id, "Unknown memory_tool action: $action")
                    }
                }
            },
        )

        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "web_fetch",
                    displayName = "Web Fetch & Asset Downloader",
                    category = ToolCategory.AUTOMATION,
                    description = "Fetch readable text/Markdown from a public HTTP/HTTPS URL OR download an image/PDF/Office file directly into workspace.",
                    parameterSchema = schemaObj(
                        props = mapOf(
                            "url" to propStr("Full http:// or https:// URL"),
                            "max_chars" to propInt("Maximum characters for webpage extraction (default 18000)"),
                            "save_as" to propStr("Optional workspace filename to save downloaded asset or text"),
                        ),
                        required = listOf("url"),
                    ),
                    requiredPermissions = setOf(ToolPermission.EXTERNAL_ACCESS, ToolPermission.WRITE),
                    riskLevel = ToolRiskLevel.MEDIUM,
                    timeoutMs = 40_000L,
                )

                override fun isReadOnlyInvocation(args: JsonObject): Boolean =
                    args.str("save_as").isNullOrBlank()

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    val url = args.str("url")?.trim().orEmpty()
                    if (url.isBlank()) return fail(metadata.id, "Missing required 'url' argument.")
                    val maxChars = args["max_chars"]?.jsonPrimitive?.intOrNull ?: 18_000
                    val saveAs = args.str("save_as")?.trim()?.takeIf { it.isNotEmpty() }
                    val res = webFetcher.fetchUrl(url, maxChars = maxChars, workspaceDir = ctx.workspaceDir, saveAs = saveAs)
                    return res.fold(
                        onSuccess = { fetched ->
                            val touched = listOfNotNull(fetched.savedFileName)
                            val out = buildString {
                                appendLine("URL: ${fetched.finalUrl}")
                                appendLine("Title: ${fetched.title}")
                                if (!fetched.savedFileName.isNullOrBlank()) {
                                    appendLine("Saved to workspace: ${fetched.savedFileName} (${OfficeCliExecutor.formatBytes(fetched.savedBytes)}, ${fetched.mimeType})")
                                }
                                if (!fetched.warning.isNullOrBlank()) appendLine("Warning: ${fetched.warning}")
                                appendLine()
                                appendLine(fetched.content)
                                if (touched.isNotEmpty()) appendLine("\n[files_touched] ${touched.joinToString()}")
                            }.trim()
                            ok(metadata.id, out, touched)
                        },
                        onFailure = { err -> fail(metadata.id, "web_fetch error: ${err.message ?: err::class.simpleName}") },
                    )
                }
            },
        )

        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "plugin_call",
                    displayName = "HTTP Plugin Caller",
                    category = ToolCategory.AUTOMATION,
                    description = "Invoke an enabled HTTP/REST Plugin listed in [ACTIVE_PLUGINS] using its plugin_id and optional params/path_suffix.",
                    parameterSchema = schemaObj(
                        props = mapOf(
                            "plugin_id" to propStr("Exact ID of enabled plugin from [ACTIVE_PLUGINS]"),
                            "path_suffix" to propStr("Optional relative path suffix appended to plugin baseUrl"),
                            "params" to propObj("Optional key-value map for URL substitution, query params, or POST body"),
                        ),
                        required = listOf("plugin_id"),
                    ),
                    requiredPermissions = setOf(ToolPermission.EXTERNAL_ACCESS, ToolPermission.EXECUTE),
                    riskLevel = ToolRiskLevel.MEDIUM,
                    timeoutMs = 35_000L,
                )

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    val pluginId = args.str("plugin_id")?.trim().orEmpty()
                    if (pluginId.isBlank()) return fail(metadata.id, "Missing required 'plugin_id'.")
                    val plugin = skillPluginRepository.getPluginById(pluginId)
                        ?: return fail(metadata.id, "Plugin '$pluginId' not found.")
                    if (!plugin.isEnabled) return fail(metadata.id, "Plugin '${plugin.name}' ($pluginId) is disabled by user.")
                    if (plugin.baseUrl.isBlank()) return fail(metadata.id, "Plugin '${plugin.name}' has an empty baseUrl.")

                    val mergedParams = LinkedHashMap<String, String>()
                    runCatching { json.parseToJsonElement(plugin.defaultParamsJson).jsonObject }.getOrNull()?.forEach { (k, v) ->
                        mergedParams[k] = (v as? JsonPrimitive)?.content ?: v.toString()
                    }
                    runCatching { args["params"]?.jsonObject }.getOrNull()?.forEach { (k, v) ->
                        mergedParams[k] = (v as? JsonPrimitive)?.content ?: v.toString()
                    }

                    val used = HashSet<String>()
                    var targetUrl = plugin.baseUrl.trim()
                    val placeholderRegex = Regex("""\{\{([A-Za-z0-9_\-]+)\}\}""")
                    targetUrl = placeholderRegex.replace(targetUrl) { m ->
                        val key = m.groupValues[1]
                        used.add(key)
                        URLEncoder.encode(mergedParams[key].orEmpty(), "UTF-8").replace("+", "%20")
                    }
                    val suffix = args.str("path_suffix")?.trim().orEmpty()
                    if (suffix.isNotBlank()) targetUrl = targetUrl.trimEnd('/') + "/" + suffix.trimStart('/')
                    val parsed = targetUrl.toHttpUrlOrNull() ?: return fail(metadata.id, "Invalid plugin URL resolved: $targetUrl")

                    val method = plugin.method.trim().uppercase(Locale.US)
                    val urlBuilder = parsed.newBuilder()
                    if (method != "POST") {
                        for ((k, v) in mergedParams) {
                            if (k !in used && v.isNotBlank()) urlBuilder.addQueryParameter(k, v)
                        }
                    }
                    val finalUrl = urlBuilder.build()
                    val reqBuilder = Request.Builder().url(finalUrl).header("User-Agent", "NexoAI-Android-Plugin/1.3")
                    runCatching { json.parseToJsonElement(plugin.headersJson).jsonObject }.getOrNull()?.forEach { (hk, hv) ->
                        val hVal = (hv as? JsonPrimitive)?.content ?: hv.toString()
                        if (hk.isNotBlank() && hVal.isNotBlank()) reqBuilder.header(hk, hVal)
                    }
                    if (method == "POST") {
                        val bodyJson = buildJsonObject {
                            for ((k, v) in mergedParams) {
                                if (k !in used) put(k, JsonPrimitive(v))
                            }
                        }.toString()
                        reqBuilder.post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    } else {
                        reqBuilder.get()
                    }

                    return try {
                        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                            val rawBody = resp.body?.string().orEmpty()
                            val clipped = if (rawBody.length > 12_000) rawBody.take(12_000) + "\n...[truncated]" else rawBody
                            val out = "Plugin '${plugin.name}' -> HTTP ${resp.code}\nURL: $finalUrl\n\n$clipped".trim()
                            if (resp.isSuccessful) ok(metadata.id, out) else fail(metadata.id, out)
                        }
                    } catch (err: Throwable) {
                        fail(metadata.id, "Plugin '${plugin.name}' error: ${err.message ?: err::class.simpleName}")
                    }
                }
            },
        )

        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "task_plan",
                    displayName = "Execution Task Planner",
                    category = ToolCategory.AUTOMATION,
                    description = "Publish or update a visible multi-step checklist when handling complex prompts, multi-sheet workbooks, or multi-document workflows.",
                    parameterSchema = schemaObj(
                        props = mapOf(
                            "goal" to propStr("Concise objective headline"),
                            "tasks" to buildJsonObject {
                                put("type", "array")
                                put("description", "Ordered list of task steps with id, title, and status (pending|in_progress|done)")
                                putJsonObject("items") {
                                    put("type", "object")
                                    putJsonObject("properties") {
                                        putJsonObject("id") { put("type", "string") }
                                        putJsonObject("title") { put("type", "string") }
                                        putJsonObject("status") { put("type", "string"); put("description", "pending | in_progress | done") }
                                    }
                                    putJsonArray("required") {
                                        add(JsonPrimitive("id")); add(JsonPrimitive("title")); add(JsonPrimitive("status"))
                                    }
                                }
                            },
                        ),
                        required = listOf("tasks"),
                    ),
                    requiredPermissions = setOf(ToolPermission.EXECUTE),
                    riskLevel = ToolRiskLevel.LOW,
                    isReadOnlyByDefault = true,
                )

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    val goal = args.str("goal").orEmpty()
                    val items = args["tasks"]?.jsonArray.orEmpty().mapIndexed { i, el ->
                        val o = el.jsonObject
                        TaskPlanItem(
                            id = o.str("id") ?: "step_${i + 1}",
                            title = o.str("title") ?: "Step ${i + 1}",
                            status = o.str("status") ?: "pending",
                        )
                    }
                    if (items.isEmpty()) return fail(metadata.id, "Invalid task_plan: 'tasks' must be non-empty.")
                    onTaskPlanUpdated?.invoke(goal, items)
                    val doneCount = items.count { it.status.equals("done", true) }
                    val formatted = buildString {
                        appendLine("Task plan updated ($doneCount/${items.size} done): $goal")
                        items.forEach { t ->
                            val mark = when (t.status.lowercase(Locale.US)) {
                                "done" -> "[x]"
                                "in_progress" -> "[~]"
                                else -> "[ ]"
                            }
                            appendLine("$mark ${t.id}: ${t.title}")
                        }
                    }.trim()
                    return ok(metadata.id, formatted)
                }
            },
        )

        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "spawn_subagent",
                    displayName = "Context-Isolated Sub-Agent",
                    category = ToolCategory.AUTOMATION,
                    description = "Delegate a focused sub-task (reading long PDFs, analyzing spreadsheets, auditing documents, or drafting files) to an isolated worker sub-agent. Multiple read-only sub-agents (allow_write=false) execute in parallel automatically and return concise summaries to save main context tokens.",
                    parameterSchema = schemaObj(
                        props = mapOf(
                            "role" to propEnum("Specialist role", listOf("researcher", "analyst", "writer", "reviewer")),
                            "task" to propStr("Self-contained instruction specifying exact files, questions, and expected concise output format"),
                            "files" to buildJsonObject {
                                put("type", "array")
                                put("description", "Optional workspace filenames for this sub-agent to focus on")
                                putJsonObject("items") { put("type", "string") }
                            },
                            "tier" to propEnum("Model tier (defaults to fast for researcher/reviewer, balanced for analyst/writer)", listOf("fast", "balanced", "smart")),
                            "allow_write" to propBool("Set true ONLY if this sub-agent must create or edit files; false keeps it read-only & parallel-safe (default false)"),
                        ),
                        required = listOf("task"),
                    ),
                    requiredPermissions = setOf(ToolPermission.READ, ToolPermission.WRITE, ToolPermission.EXECUTE),
                    riskLevel = ToolRiskLevel.MEDIUM,
                    timeoutMs = 110_000L,
                    isReadOnlyByDefault = true,
                )

                override fun isReadOnlyInvocation(args: JsonObject): Boolean =
                    !(args["allow_write"]?.jsonPrimitive?.booleanOrNull ?: false)

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    val engine = subAgentEngineProvider?.invoke()
                        ?: return fail(metadata.id, "SubAgentEngine is not configured in this environment.")
                    val task = args.str("task")?.trim().orEmpty()
                    if (task.isBlank()) return fail(metadata.id, "Missing 'task' for spawn_subagent.")
                    val role = SubAgentRole.fromId(args.str("role"))
                    val tier = SubAgentTier.fromId(args.str("tier"), role)
                    val allowWrite = args["allow_write"]?.jsonPrimitive?.booleanOrNull ?: false
                    val files = args["files"]?.jsonArray
                        ?.mapNotNull { it.jsonPrimitive.content.takeIf { s -> s.isNotBlank() } }
                        .orEmpty()

                    val res = engine.runSubAgent(
                        role = role,
                        task = task,
                        targetFiles = files,
                        tier = tier,
                        allowWrite = allowWrite,
                        ctx = ctx,
                    )
                    val outputText = buildString {
                        appendLine("[Sub-Agent ${res.role.id} | route=${res.modelRoute} | steps=${res.stepsUsed}]")
                        appendLine(res.summary)
                    }.trim()
                    return if (res.success) {
                        ok(metadata.id, outputText, touched = res.touchedFiles)
                    } else {
                        fail(metadata.id, outputText)
                    }
                }
            },
        )

        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "activate_tools",
                    displayName = "On-Demand Tool Group Loader",
                    category = ToolCategory.AUTOMATION,
                    description = "Unlock dormant tool groups into active tool schemas for the next step when needed: excel_data, office_specialists, file_workflow, web_plugin.",
                    parameterSchema = schemaObj(
                        props = mapOf(
                            "groups" to buildJsonObject {
                                put("type", "array")
                                put("description", "Group IDs to unlock: excel_data | office_specialists | file_workflow | web_plugin")
                                putJsonObject("items") { put("type", "string") }
                            },
                        ),
                        required = listOf("groups"),
                    ),
                    requiredPermissions = setOf(ToolPermission.READ),
                    riskLevel = ToolRiskLevel.LOW,
                    isReadOnlyByDefault = true,
                )

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    val requested = args["groups"]?.jsonArray
                        ?.mapNotNull { ToolRouteGroup.fromId(it.jsonPrimitive.content) }
                        ?.distinct()
                        .orEmpty()
                    if (requested.isEmpty()) {
                        return fail(metadata.id, "No valid group specified. Valid groups: excel_data, office_specialists, file_workflow, web_plugin.")
                    }
                    val unlockedList = requested.flatMap { it.toolIds }.distinct()
                    return ToolExecutionResult(
                        toolId = metadata.id,
                        status = ExecutionStatus.COMPLETED,
                        output = "Activated tool groups [${requested.joinToString { it.id }}]: ${unlockedList.joinToString(", ")}. Their schemas are now available for your next call.",
                        dataJson = buildJsonObject {
                            putJsonArray("unlocked_groups") {
                                requested.forEach { add(JsonPrimitive(it.id)) }
                            }
                        },
                    )
                }
            },
        )
    }

    // -------------------------------------------------------------------------
    // Modular OFFICE Tools
    // -------------------------------------------------------------------------

    private fun registerOfficeTools(
        registry: ToolRegistry,
        appContext: Context,
        fileVersionRepository: FileVersionRepository,
    ) {
        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "excel_workbook_tool",
                    displayName = "Excel Workbook Engine",
                    category = ToolCategory.OFFICE,
                    description = "Structured XLSX workbook tool: create executive multi-sheet dashboards with themes, KPI cards, formulas, namedRanges, validations, dataBar/colorScale/cellIs conditional formatting, multi-series & multi-charts (bar/hbar/line/area/pie/doughnut), read sheets, set ranges, append rows, add sheets, inspect structure, audit & recalculate formulas, or evaluate single cells.",
                    parameterSchema = schemaObj(
                        props = mapOf(
                            "action" to propEnum(
                                "Operation to perform",
                                listOf("create_book", "read_sheet", "set_range", "append_rows", "add_sheet", "audit", "inspect", "list_functions", "evaluate_cell"),
                            ),
                            "file" to propStr("Target XLSX filename inside workspace (required except for list_functions)"),
                            "sheet" to propStr("Sheet name or 0-based index"),
                            "cell" to propStr("Cell reference such as B2 for evaluate_cell or start cell for set_range"),
                            "spec" to propObj("Workbook JSON spec with theme, namedRanges, sheets (kpis, charts, alerts with dataBar/colorScale, merges, landscape) for create_book"),
                            "rows" to buildJsonObject {
                                put("type", "array")
                                put("description", "2D array of cell strings/numbers/formulas for set_range, append_rows, or add_sheet")
                            },
                            "recalculate" to propBool("For audit: recalculate and write cached values (default true)"),
                        ),
                        required = listOf("action"),
                    ),
                    requiredPermissions = setOf(ToolPermission.READ, ToolPermission.WRITE),
                    riskLevel = ToolRiskLevel.LOW,
                )

                override fun isReadOnlyInvocation(args: JsonObject): Boolean {
                    val action = args.str("action")?.lowercase(Locale.US).orEmpty()
                    val recalc = args["recalculate"]?.jsonPrimitive?.booleanOrNull ?: true
                    return when (action) {
                        "read_sheet", "inspect", "list_functions", "evaluate_cell" -> true
                        "audit" -> !recalc
                        else -> false
                    }
                }

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    val action = args.str("action")?.lowercase(Locale.US).orEmpty()
                    if (action == "list_functions") {
                        val funcs = XlsxFormulaEngine.getSupportedFunctions().sorted()
                        return ok(metadata.id, "Supported Excel functions (${funcs.size}): ${funcs.joinToString(", ")}")
                    }
                    val fileName = args.str("file")?.trim().orEmpty()
                    if (fileName.isBlank()) return fail(metadata.id, "Missing 'file' parameter.")
                    val file = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, fileName)

                    return when (action) {
                        "create_book" -> {
                            val specJson = args["spec"]?.toString()
                                ?: return fail(metadata.id, "Missing 'spec' JSON object for create_book.")
                            val (report, _) = fileVersionRepository.executeSafeEdit(
                                ctx.workspaceId,
                                ctx.workspaceDir,
                                file,
                                "excel_create_book",
                            ) { working ->
                                XlsxProEngine.createWorkbookFromJsonSpec(specJson, working)
                            }
                            ok(metadata.id, "Created ${file.name} safely.\n${formatAuditSummary(report)}", listOf(file.name))
                        }
                        "read_sheet" -> {
                            val grid = XlsxProEngine.readSheetAsGrid(file, args.str("sheet"), maxRows = 250)
                            val preview = grid.take(60).joinToString("\n") { row -> row.joinToString(" | ") }
                            ok(metadata.id, "Sheet preview (${file.name}, ${grid.size} row(s)):\n$preview")
                        }
                        "inspect" -> {
                            val info = XlsxProEngine.inspectWorkbookStructure(file)
                            val txt = buildString {
                                appendLine("Workbook Inspection: ${info.fileName}")
                                appendLine("Charts: ${info.chartCount} | Named Ranges: ${info.namedRanges.size}")
                                if (info.namedRanges.isNotEmpty()) {
                                    info.namedRanges.forEach { (k, v) -> appendLine("  - Name '$k' -> $v") }
                                }
                                info.sheets.forEach { s ->
                                    appendLine("- Sheet '${s.name}': rows=${s.rowCount}, formulas=${s.formulaCount}, dataValidations=${s.dataValidationCount}, conditionalFormatting=${s.conditionalFormattingCount}, autoFilter=${s.hasAutoFilter}, freezeHeader=${s.hasFrozenHeader}")
                                }
                            }.trim()
                            ok(metadata.id, txt)
                        }
                        "set_range" -> {
                            val sheet = args.str("sheet") ?: "0"
                            val startCell = args.str("cell") ?: "A1"
                            val rows = parseRowsArray(args["rows"]?.jsonArray)
                            val (cellsWritten, _) = fileVersionRepository.executeSafeEdit(
                                ctx.workspaceId,
                                ctx.workspaceDir,
                                file,
                                "excel_set_range",
                            ) { working ->
                                XlsxProEngine.setRange(working, sheet, startCell, rows)
                            }
                            ok(metadata.id, "Updated $cellsWritten cell(s) starting at $startCell in ${file.name}.", listOf(file.name))
                        }
                        "append_rows" -> {
                            val sheet = args.str("sheet") ?: "0"
                            val rows = parseRowsArray(args["rows"]?.jsonArray)
                            val (cellsWritten, _) = fileVersionRepository.executeSafeEdit(
                                ctx.workspaceId,
                                ctx.workspaceDir,
                                file,
                                "excel_append_rows",
                            ) { working ->
                                XlsxProEngine.appendRows(working, sheet, rows)
                            }
                            ok(metadata.id, "Appended ${rows.size} row(s) ($cellsWritten cell(s)) into ${file.name}.", listOf(file.name))
                        }
                        "add_sheet" -> {
                            val sheet = args.str("sheet")?.ifBlank { "NewSheet" } ?: "NewSheet"
                            val rows = parseRowsArray(args["rows"]?.jsonArray)
                            fileVersionRepository.executeSafeEdit(ctx.workspaceId, ctx.workspaceDir, file, "excel_add_sheet") { working ->
                                XlsxProEngine.addSheet(working, sheet, rows)
                            }
                            ok(metadata.id, "Added worksheet '$sheet' to ${file.name}.", listOf(file.name))
                        }
                        "audit" -> {
                            val recalc = args["recalculate"]?.jsonPrimitive?.booleanOrNull ?: true
                            val report = if (recalc) {
                                val (r, _) = fileVersionRepository.executeSafeEdit(
                                    ctx.workspaceId,
                                    ctx.workspaceDir,
                                    file,
                                    "excel_audit_recalc",
                                ) { working ->
                                    XlsxFormulaEngine.auditWorkbook(working, recalculate = true)
                                }
                                r
                            } else {
                                XlsxFormulaEngine.auditWorkbook(file, recalculate = false)
                            }
                            ok(metadata.id, formatAuditSummary(report), if (recalc) listOf(file.name) else emptyList())
                        }
                        "evaluate_cell" -> {
                            val sheet = args.str("sheet") ?: "0"
                            val cell = args.str("cell") ?: return fail(metadata.id, "Missing 'cell' parameter.")
                            val valOut = XlsxFormulaEngine.evaluateCell(file, sheet, cell)
                            ok(metadata.id, "${file.name} [$sheet!$cell] = $valOut")
                        }
                        else -> fail(metadata.id, "Unknown excel_workbook_tool action '$action'.")
                    }
                }
            },
        )

        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "word_document_tool",
                    displayName = "Word DOCX Engine",
                    category = ToolCategory.OFFICE,
                    description = "Create executive styled DOCX documents (cover banners, KPI strips, semantic callouts, fenced code, aligned/total tables, checklists, images), read DOCX content as Markdown, append paragraphs, insert images, or apply A4 page layout in-place.",
                    parameterSchema = schemaObj(
                        props = mapOf(
                            "action" to propEnum("Action", listOf("create", "read", "append", "add_image", "format_a4")),
                            "file" to propStr("Target DOCX file inside workspace"),
                            "markdown" to propStr("Markdown body for create"),
                            "preset" to propStr("Preset: official | contract | report | modern | executive | emerald | minimal"),
                            "header" to propStr("Optional running header"),
                            "footer" to propStr("Optional running footer"),
                            "text" to propStr("Paragraph text for append"),
                            "image_file" to propStr("Workspace image filename for add_image"),
                            "caption" to propStr("Optional image caption"),
                            "landscape" to propBool("Landscape orientation for create or format_a4"),
                        ),
                        required = listOf("action", "file"),
                    ),
                    requiredPermissions = setOf(ToolPermission.READ, ToolPermission.WRITE),
                    riskLevel = ToolRiskLevel.LOW,
                )

                override fun isReadOnlyInvocation(args: JsonObject): Boolean =
                    args.str("action")?.equals("read", true) == true

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    val action = args.str("action")?.lowercase(Locale.US).orEmpty()
                    val fileName = args.str("file")?.trim().orEmpty()
                    val file = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, fileName)
                    return when (action) {
                        "create" -> {
                            val md = args.str("markdown") ?: return fail(metadata.id, "Missing 'markdown' for DOCX create.")
                            val preset = args.str("preset") ?: "report"
                            val land = args["landscape"]?.jsonPrimitive?.booleanOrNull ?: false
                            fileVersionRepository.executeSafeEdit(ctx.workspaceId, ctx.workspaceDir, file, "docx_create") { w ->
                                DocxProEngine.createProDocx(
                                    markdown = md,
                                    outFile = w,
                                    presetId = preset,
                                    headerText = args.str("header"),
                                    footerText = args.str("footer"),
                                    workspaceDir = ctx.workspaceDir,
                                    landscape = land,
                                )
                            }
                            ok(metadata.id, "Created styled DOCX '${file.name}' (preset=$preset).", listOf(file.name))
                        }
                        "read" -> ok(metadata.id, KotlinOoxmlEngine.readDocxMarkdown(file))
                        "append" -> {
                            val txt = args.str("text") ?: return fail(metadata.id, "Missing 'text' for append.")
                            fileVersionRepository.executeSafeEdit(ctx.workspaceId, ctx.workspaceDir, file, "docx_append") { w ->
                                KotlinOoxmlEngine.appendDocxParagraph(w, txt)
                            }
                            ok(metadata.id, "Appended paragraph to ${file.name}.", listOf(file.name))
                        }
                        "add_image" -> {
                            val imgName = args.str("image_file") ?: return fail(metadata.id, "Missing 'image_file'.")
                            val imgFile = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, imgName)
                            fileVersionRepository.executeSafeEdit(ctx.workspaceId, ctx.workspaceDir, file, "docx_add_image") { w ->
                                DocxProEngine.addImageToDocx(w, imgFile, caption = args.str("caption"))
                            }
                            ok(metadata.id, "Inserted '${imgFile.name}' into ${file.name}.", listOf(file.name))
                        }
                        "format_a4" -> {
                            val land = args["landscape"]?.jsonPrimitive?.booleanOrNull ?: false
                            fileVersionRepository.executeSafeEdit(ctx.workspaceId, ctx.workspaceDir, file, "docx_format_a4") { w ->
                                KotlinOoxmlEngine.formatDocxA4(w, landscape = land)
                            }
                            ok(metadata.id, "Formatted ${file.name} in-place for A4 printing.", listOf(file.name))
                        }
                        else -> fail(metadata.id, "Unknown word_document_tool action '$action'.")
                    }
                }
            },
        )

        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "pdf_document_tool",
                    displayName = "PDF Pro & Offline OCR Engine",
                    category = ToolCategory.OFFICE,
                    description = "Inspect PDF metadata, read pages, run offline ML Kit OCR on scanned PDFs/images, create PDFs from Markdown, merge/split PDFs, watermark, stamp signatures, or format A4 in-place.",
                    parameterSchema = schemaObj(
                        props = mapOf(
                            "action" to propEnum("Action", listOf("info", "read", "ocr", "create", "merge", "split", "watermark", "stamp_image", "format_a4")),
                            "file" to propStr("Target PDF or image filename inside workspace"),
                            "output_file" to propStr("Output PDF filename for merge/split/create"),
                            "input_files" to buildJsonObject { put("type", "array"); put("description", "List of PDF filenames for merge") },
                            "from_page" to propInt("Start 1-based page number"),
                            "to_page" to propInt("End 1-based page number"),
                            "markdown" to propStr("Markdown body for create"),
                            "title" to propStr("Optional PDF title for create"),
                            "text" to propStr("Watermark text"),
                            "image_file" to propStr("Workspace image filename for stamp_image"),
                            "landscape" to propBool("Landscape for format_a4"),
                        ),
                        required = listOf("action", "file"),
                    ),
                    requiredPermissions = setOf(ToolPermission.READ, ToolPermission.WRITE),
                    riskLevel = ToolRiskLevel.LOW,
                    timeoutMs = 50_000L,
                )

                override fun isReadOnlyInvocation(args: JsonObject): Boolean =
                    args.str("action")?.lowercase(Locale.US) in setOf("info", "read", "ocr")

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    val action = args.str("action")?.lowercase(Locale.US).orEmpty()
                    val file = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, args.str("file").orEmpty())
                    val fromPage = args["from_page"]?.jsonPrimitive?.intOrNull ?: 1
                    val toPage = args["to_page"]?.jsonPrimitive?.intOrNull
                    return when (action) {
                        "info" -> ok(metadata.id, PdfEngine.getInfo(appContext, file))
                        "read" -> ok(metadata.id, PdfEngine.readPages(appContext, file, fromPage, toPage))
                        "ocr" -> {
                            val ext = file.extension.lowercase(Locale.US)
                            val txt = if (ext == "pdf") PdfEngine.ocrPages(file, fromPage, toPage)
                            else MlKitOcrEngine.ocrImageFile(file)
                            ok(metadata.id, txt.ifBlank { "(No OCR text detected)" })
                        }
                        "create" -> {
                            val md = args.str("markdown") ?: return fail(metadata.id, "Missing 'markdown' for PDF create.")
                            fileVersionRepository.executeSafeEdit(ctx.workspaceId, ctx.workspaceDir, file, "pdf_create") { w ->
                                PdfEngine.createFromText(appContext, w, md, title = args.str("title").orEmpty())
                            }
                            ok(metadata.id, "Created PDF ${file.name}.", listOf(file.name))
                        }
                        "merge" -> {
                            val inputs = args["input_files"]?.jsonArray?.map {
                                ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, it.jsonPrimitive.content)
                            }.orEmpty()
                            if (inputs.size < 2) return fail(metadata.id, "Provide at least 2 PDF files in 'input_files'.")
                            val outFile = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, args.str("output_file") ?: file.name)
                            fileVersionRepository.executeSafeEdit(ctx.workspaceId, ctx.workspaceDir, outFile, "pdf_merge") { w ->
                                PdfEngine.merge(appContext, inputs, w)
                            }
                            ok(metadata.id, "Merged ${inputs.size} PDFs into ${outFile.name}.", listOf(outFile.name))
                        }
                        "split" -> {
                            val outFile = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, args.str("output_file") ?: "${file.nameWithoutExtension}_part.pdf")
                            fileVersionRepository.executeSafeEdit(ctx.workspaceId, ctx.workspaceDir, outFile, "pdf_split") { w ->
                                PdfEngine.split(appContext, file, fromPage, toPage ?: fromPage, w)
                            }
                            ok(metadata.id, "Split pages into ${outFile.name}.", listOf(outFile.name))
                        }
                        "watermark" -> {
                            val wmText = args.str("text") ?: return fail(metadata.id, "Missing 'text' for watermark.")
                            val (pages, _) = fileVersionRepository.executeSafeEdit(ctx.workspaceId, ctx.workspaceDir, file, "pdf_watermark") { w ->
                                PdfEngine.addWatermark(appContext, w, w, wmText)
                            }
                            ok(metadata.id, "Added watermark '$wmText' to $pages page(s) of ${file.name}.", listOf(file.name))
                        }
                        "stamp_image" -> {
                            val imgName = args.str("image_file") ?: return fail(metadata.id, "Missing 'image_file'.")
                            val imgFile = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, imgName)
                            val (pages, _) = fileVersionRepository.executeSafeEdit(ctx.workspaceId, ctx.workspaceDir, file, "pdf_stamp") { w ->
                                PdfEngine.stampImage(appContext, w, w, imgFile)
                            }
                            ok(metadata.id, "Stamped '${imgFile.name}' on $pages page(s) of ${file.name}.", listOf(file.name))
                        }
                        "format_a4" -> {
                            val land = args["landscape"]?.jsonPrimitive?.booleanOrNull ?: false
                            val (pages, _) = fileVersionRepository.executeSafeEdit(ctx.workspaceId, ctx.workspaceDir, file, "pdf_format_a4") { w ->
                                PdfEngine.formatPdfA4(appContext, w, landscape = land)
                            }
                            ok(metadata.id, "Formatted $pages page(s) of ${file.name} to A4.", listOf(file.name))
                        }
                        else -> fail(metadata.id, "Unknown pdf_document_tool action '$action'.")
                    }
                }
            },
        )

        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "powerpoint_deck_tool",
                    displayName = "PowerPoint PPTX Engine",
                    category = ToolCategory.OFFICE,
                    description = "Create executive themed 16:9 PPTX slide decks from Markdown (cover, [section], [quote], KPI cards, 3-4 bento grid cards, ::chart vector charts, ::steps timelines, native tables, images, ::notes presenter notes), read existing PPTX slides, or insert images onto slides.",
                    parameterSchema = schemaObj(
                        props = mapOf(
                            "action" to propEnum("Action", listOf("create", "read_slides", "add_image")),
                            "file" to propStr("Target PPTX file inside workspace"),
                            "markdown" to propStr("Markdown slide deck split by ---"),
                            "theme" to propStr("Theme: navy | minimal | dark | emerald | warm | midnight | corporate | ocean"),
                            "footer" to propStr("Optional slide footer label"),
                            "slide_number" to propInt("1-based slide number for add_image"),
                            "image_file" to propStr("Workspace image filename for add_image"),
                        ),
                        required = listOf("action", "file"),
                    ),
                    requiredPermissions = setOf(ToolPermission.READ, ToolPermission.WRITE),
                    riskLevel = ToolRiskLevel.LOW,
                )

                override fun isReadOnlyInvocation(args: JsonObject): Boolean =
                    args.str("action")?.equals("read_slides", true) == true

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    val action = args.str("action")?.lowercase(Locale.US).orEmpty()
                    val file = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, args.str("file").orEmpty())
                    return when (action) {
                        "create" -> {
                            val md = args.str("markdown") ?: return fail(metadata.id, "Missing 'markdown' for PPTX create.")
                            val theme = args.str("theme") ?: "navy"
                            val footer = args.str("footer") ?: "NexoAI"
                            val (count, _) = fileVersionRepository.executeSafeEdit(ctx.workspaceId, ctx.workspaceDir, file, "pptx_create") { w ->
                                PptxProEngine.createProPptx(md, w, themeId = theme, footerLabel = footer, workspaceDir = ctx.workspaceDir)
                            }
                            ok(metadata.id, "Created $count-slide PPTX '${file.name}' (theme=$theme).", listOf(file.name))
                        }
                        "read_slides" -> ok(metadata.id, KotlinOoxmlEngine.readPptxMarkdown(file))
                        "add_image" -> {
                            val sNum = args["slide_number"]?.jsonPrimitive?.intOrNull ?: 1
                            val imgFile = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, args.str("image_file").orEmpty())
                            fileVersionRepository.executeSafeEdit(ctx.workspaceId, ctx.workspaceDir, file, "pptx_add_image") { w ->
                                PptxProEngine.addImageToPptx(w, sNum, imgFile)
                            }
                            ok(metadata.id, "Inserted '${imgFile.name}' onto slide $sNum of ${file.name}.", listOf(file.name))
                        }
                        else -> fail(metadata.id, "Unknown powerpoint_deck_tool action '$action'.")
                    }
                }
            },
        )

        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "office_compare_tool",
                    displayName = "Document Diff Comparator",
                    category = ToolCategory.OFFICE,
                    description = "Compare two workspace documents (DOCX, XLSX, PDF, PPTX, CSV, TXT, MD) and report sheet/cell or block-level differences.",
                    parameterSchema = schemaObj(
                        props = mapOf(
                            "file_a" to propStr("First workspace document filename"),
                            "file_b" to propStr("Second workspace document filename"),
                        ),
                        required = listOf("file_a", "file_b"),
                    ),
                    requiredPermissions = setOf(ToolPermission.READ),
                    riskLevel = ToolRiskLevel.LOW,
                    isReadOnlyByDefault = true,
                )

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    val fA = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, args.str("file_a").orEmpty())
                    val fB = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, args.str("file_b").orEmpty())
                    val diff = OfficeCompareEngine.compare(appContext, fA, fB)
                    return ok(metadata.id, diff)
                }
            },
        )

        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "office_convert_tool",
                    displayName = "Office Format Converter",
                    category = ToolCategory.OFFICE,
                    description = "Convert between CSV/JSON/XLSX or export DOCX/XLSX/PPTX/PDF to Markdown/Text/PDF. Explicitly reports unsupported binary legacy conversions.",
                    parameterSchema = schemaObj(
                        props = mapOf(
                            "source_file" to propStr("Input file inside workspace"),
                            "target_file" to propStr("Output filename inside workspace (csv, json, xlsx, md, txt, pdf)"),
                            "sheet" to propStr("Optional source XLSX sheet selector"),
                        ),
                        required = listOf("source_file", "target_file"),
                    ),
                    requiredPermissions = setOf(ToolPermission.READ, ToolPermission.WRITE),
                    riskLevel = ToolRiskLevel.LOW,
                )

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    val src = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, args.str("source_file").orEmpty())
                    val dst = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, args.str("target_file").orEmpty())
                    val srcExt = src.extension.lowercase(Locale.US)
                    val dstExt = dst.extension.lowercase(Locale.US)
                    val sheet = args.str("sheet")

                    if (srcExt in setOf("doc", "xls", "ppt")) {
                        if (!NativeOxideBridge.isLoaded) {
                            return fail(
                                metadata.id,
                                "Legacy binary format '.$srcExt' conversion requires native Rust library liboffice_oxide_jni.so (not loaded in this environment). Convert to .docx/.xlsx/.pptx or export text first.",
                            )
                        }
                        if (dstExt in setOf("md", "txt")) {
                            val extracted = if (dstExt == "md") NativeOxideBridge.toMarkdown(src.absolutePath) else NativeOxideBridge.extractText(src.absolutePath)
                            return extracted.fold(
                                onSuccess = { content ->
                                    fileVersionRepository.executeSafeEdit(ctx.workspaceId, ctx.workspaceDir, dst, "convert_legacy") { w ->
                                        w.writeText(content, Charsets.UTF_8)
                                    }
                                    ok(metadata.id, "Converted ${src.name} -> ${dst.name}.", listOf(dst.name))
                                },
                                onFailure = { fail(metadata.id, "Legacy conversion failed: ${it.message}") },
                            )
                        }
                        return fail(metadata.id, "Direct '.$srcExt' -> '.$dstExt' conversion is not supported on Android without desktop Office/LibreOffice.")
                    }

                    if (srcExt in setOf("csv", "tsv", "json", "xlsx") && dstExt in setOf("csv", "tsv", "json", "xlsx")) {
                        val ds = DataProcessingEngine.loadDataset(src, sheetSelector = sheet)
                        fileVersionRepository.executeSafeEdit(ctx.workspaceId, ctx.workspaceDir, dst, "convert_tabular") { w ->
                            DataTransformationEngine.exportByExtension(ds, w, titleBanner = dst.nameWithoutExtension)
                        }
                        return ok(metadata.id, "Converted ${src.name} -> ${dst.name} (${ds.rows.size} row(s), ${ds.columns.size} col(s)).", listOf(dst.name))
                    }

                    val textContent = when (srcExt) {
                        "docx" -> KotlinOoxmlEngine.readDocxMarkdown(src)
                        "xlsx", "xlsm" -> KotlinOoxmlEngine.readXlsxMarkdown(src)
                        "pptx" -> KotlinOoxmlEngine.readPptxMarkdown(src)
                        "pdf" -> PdfEngine.readPages(appContext, src)
                        "md", "txt", "csv", "tsv", "json" -> src.readText(Charsets.UTF_8)
                        else -> return fail(metadata.id, "Unsupported source format '.$srcExt'.")
                    }

                    return when (dstExt) {
                        "md", "txt" -> {
                            fileVersionRepository.executeSafeEdit(ctx.workspaceId, ctx.workspaceDir, dst, "convert_text") { w ->
                                w.writeText(textContent, Charsets.UTF_8)
                            }
                            ok(metadata.id, "Exported ${src.name} -> ${dst.name}.", listOf(dst.name))
                        }
                        "pdf" -> {
                            fileVersionRepository.executeSafeEdit(ctx.workspaceId, ctx.workspaceDir, dst, "convert_pdf") { w ->
                                PdfEngine.createFromText(appContext, w, textContent, title = src.nameWithoutExtension)
                            }
                            ok(metadata.id, "Exported ${src.name} -> ${dst.name}.", listOf(dst.name))
                        }
                        "docx" -> {
                            fileVersionRepository.executeSafeEdit(ctx.workspaceId, ctx.workspaceDir, dst, "convert_docx") { w ->
                                DocxProEngine.createProDocx(textContent, w, presetId = "report", workspaceDir = ctx.workspaceDir)
                            }
                            ok(metadata.id, "Exported ${src.name} -> ${dst.name}.", listOf(dst.name))
                        }
                        else -> fail(metadata.id, "Unsupported conversion target '.$dstExt'.")
                    }
                }
            },
        )
    }

    // -------------------------------------------------------------------------
    // Modular DATA & PIPELINE Tools
    // -------------------------------------------------------------------------

    private fun registerDataTools(
        registry: ToolRegistry,
        fileVersionRepository: FileVersionRepository,
        dataTransformationEngine: DataTransformationEngine,
    ) {
        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "data_csv_json_tool",
                    displayName = "Tabular Data Processor",
                    category = ToolCategory.DATA,
                    description = "Inspect, profile descriptive stats, clean missing values, deduplicate, filter, sort, or convert CSV/TSV/JSON/XLSX datasets in-workspace without Python.",
                    parameterSchema = schemaObj(
                        props = mapOf(
                            "action" to propEnum("Action", listOf("inspect", "stats", "clean_missing", "deduplicate", "filter", "sort", "convert")),
                            "file" to propStr("Input dataset file (csv, tsv, json, xlsx)"),
                            "output_file" to propStr("Output file for mutating actions or convert"),
                            "sheet" to propStr("Optional XLSX sheet name/index"),
                            "mode" to propStr("For clean_missing: drop | fill | fill_mean | fill_median"),
                            "fill_value" to propStr("Fill value when mode=fill"),
                            "column" to propStr("Target column for clean_missing or filter"),
                            "operator" to propStr("Filter op: == | != | > | >= | < | <= | contains | empty | not_empty"),
                            "value" to propStr("Filter comparison value"),
                            "sort_column" to propStr("Column name to sort by"),
                            "ascending" to propBool("Sort ascending (default true)"),
                            "key_columns" to buildJsonObject { put("type", "array"); put("description", "Optional key column names for deduplicate") },
                        ),
                        required = listOf("action", "file"),
                    ),
                    requiredPermissions = setOf(ToolPermission.READ, ToolPermission.WRITE),
                    riskLevel = ToolRiskLevel.LOW,
                )

                override fun isReadOnlyInvocation(args: JsonObject): Boolean =
                    args.str("action")?.lowercase(Locale.US) in setOf("inspect", "stats") || args.str("output_file").isNullOrBlank()

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    val action = args.str("action")?.lowercase(Locale.US).orEmpty()
                    val file = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, args.str("file").orEmpty())
                    val sheet = args.str("sheet")
                    val ds = DataProcessingEngine.loadDataset(file, sheetSelector = sheet)

                    return when (action) {
                        "inspect" -> {
                            val r = DataProcessingEngine.inspectDataset(ds)
                            val txt = buildString {
                                appendLine("Dataset: ${file.name} (${r.rowCount} rows, ${r.columnCount} columns)")
                                appendLine("Duplicate rows: ${r.duplicateRowCount}")
                                r.columns.forEach { c ->
                                    appendLine("- ${c.column} [${c.inferredType}]: nonNull=${c.nonNullCount}, missing=${c.missingCount}, distinct=${c.distinctCount}")
                                }
                                appendLine("\nPreview:\n${DataProcessingEngine.toMarkdownTable(ds, maxRows = 10)}")
                            }.trim()
                            ok(metadata.id, txt)
                        }
                        "stats" -> {
                            val stats = DataProcessingEngine.descriptiveStats(ds)
                            if (stats.isEmpty()) return ok(metadata.id, "No numeric columns found in ${file.name}.")
                            val txt = stats.joinToString("\n") { s ->
                                val sumStr = s.sum?.let { "%.2f".format(it) } ?: "-"
                                val meanStr = s.mean?.let { "%.2f".format(it) } ?: "-"
                                val medStr = s.median?.let { "%.2f".format(it) } ?: "-"
                                val minStr = s.min?.let { "%.2f".format(it) } ?: "-"
                                val maxStr = s.max?.let { "%.2f".format(it) } ?: "-"
                                val stdevStr = s.stdev?.let { "%.2f".format(it) } ?: "-"
                                "- ${s.column}: n=${s.nonNullCount}, sum=$sumStr, mean=$meanStr, median=$medStr, min=$minStr, max=$maxStr, stdev=$stdevStr"
                            }
                            ok(metadata.id, "Descriptive Statistics (${file.name}):\n$txt")
                        }
                        else -> {
                            val outDs = when (action) {
                                "clean_missing" -> DataProcessingEngine.cleanMissing(
                                    ds,
                                    mode = args.str("mode") ?: "drop",
                                    fillValue = args.str("fill_value").orEmpty(),
                                    targetColumn = args.str("column"),
                                )
                                "deduplicate" -> {
                                    val keys = args["key_columns"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
                                    DataProcessingEngine.deduplicate(ds, keys)
                                }
                                "filter" -> {
                                    val col = args.str("column") ?: return fail(metadata.id, "Missing 'column' for filter.")
                                    DataProcessingEngine.filter(ds, col, args.str("operator") ?: "==", args.str("value").orEmpty())
                                }
                                "sort" -> {
                                    val col = args.str("sort_column") ?: args.str("column") ?: return fail(metadata.id, "Missing 'sort_column'.")
                                    val asc = args["ascending"]?.jsonPrimitive?.booleanOrNull ?: true
                                    DataProcessingEngine.sort(ds, listOf(SortSpecInput(col, asc)))
                                }
                                "convert" -> ds
                                else -> return fail(metadata.id, "Unknown data_csv_json_tool action '$action'.")
                            }
                            val outName = args.str("output_file")?.trim().takeIf { !it.isNullOrBlank() }
                            if (outName != null) {
                                val outFile = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, outName)
                                fileVersionRepository.executeSafeEdit(ctx.workspaceId, ctx.workspaceDir, outFile, "data_$action") { w ->
                                    DataTransformationEngine.exportByExtension(outDs, w, titleBanner = outFile.nameWithoutExtension)
                                }
                                ok(metadata.id, "Processed '${file.name}' ($action) -> ${outFile.name} (${outDs.rows.size} row(s)).", listOf(outFile.name))
                            } else {
                                ok(metadata.id, "Result ($action, ${outDs.rows.size} rows):\n${DataProcessingEngine.toMarkdownTable(outDs, maxRows = 30)}")
                            }
                        }
                    }
                }
            },
        )

        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "data_transform_tool",
                    displayName = "Power Query Pipeline Engine",
                    category = ToolCategory.DATA,
                    description = "Run reusable multi-step Power Query-style pipelines (clean_missing, deduplicate, filter, sort, group_by, computed_column, join, append, select_columns, rename_columns) and persist reusable pipelines in Room.",
                    parameterSchema = schemaObj(
                        props = mapOf(
                            "action" to propEnum("Action", listOf("run", "save_pipeline", "run_pipeline", "list_pipelines")),
                            "input_file" to propStr("Source tabular file (csv, json, xlsx)"),
                            "output_file" to propStr("Optional target file to save output (csv, json, xlsx)"),
                            "sheet" to propStr("Optional XLSX sheet"),
                            "pipeline_name" to propStr("Saved pipeline name for save_pipeline or run_pipeline"),
                            "description" to propStr("Description when saving a pipeline"),
                            "steps" to buildJsonObject { put("type", "array"); put("description", "Ordered array of TransformStepSpec objects") },
                        ),
                        required = listOf("action"),
                    ),
                    requiredPermissions = setOf(ToolPermission.READ, ToolPermission.WRITE),
                    riskLevel = ToolRiskLevel.LOW,
                )

                override fun isReadOnlyInvocation(args: JsonObject): Boolean {
                    val action = args.str("action")?.lowercase(Locale.US).orEmpty()
                    return action == "list_pipelines" || (action in setOf("run", "run_pipeline") && args.str("output_file").isNullOrBlank())
                }

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    return when (val action = args.str("action")?.lowercase(Locale.US).orEmpty()) {
                        "list_pipelines" -> {
                            val list = dataTransformationEngine.listPipelines(ctx.workspaceId)
                            val txt = if (list.isEmpty()) "No saved pipelines in workspace." else list.joinToString("\n") {
                                "- ${it.name}: ${it.description.ifBlank { it.kind }}"
                            }
                            ok(metadata.id, txt)
                        }
                        "save_pipeline" -> {
                            val name = args.str("pipeline_name") ?: return fail(metadata.id, "Missing 'pipeline_name'.")
                            val stepsEl = args["steps"] ?: return fail(metadata.id, "Missing 'steps' array.")
                            val steps = json.decodeFromString<List<TransformStepSpec>>(stepsEl.toString())
                            val saved = dataTransformationEngine.savePipeline(ctx.workspaceId, name, args.str("description").orEmpty(), steps)
                            ok(metadata.id, "Saved pipeline '${saved.name}' with ${steps.size} step(s).")
                        }
                        "run_pipeline" -> {
                            val name = args.str("pipeline_name") ?: return fail(metadata.id, "Missing 'pipeline_name'.")
                            val inFile = args.str("input_file") ?: return fail(metadata.id, "Missing 'input_file'.")
                            val outFile = args.str("output_file")
                            val res = dataTransformationEngine.runSavedPipeline(
                                workspaceId = ctx.workspaceId,
                                workspaceDir = ctx.workspaceDir,
                                pipelineName = name,
                                inputFileName = inFile,
                                outputFileName = outFile,
                                sheetSelector = args.str("sheet"),
                            )
                            val touched = listOfNotNull(res.outputFile?.name)
                            val txt = res.stepLogs.joinToString("\n") + "\n\n" + DataProcessingEngine.toMarkdownTable(res.dataset, maxRows = 25)
                            ok(metadata.id, txt, touched)
                        }
                        "run" -> {
                            val inFile = args.str("input_file") ?: return fail(metadata.id, "Missing 'input_file'.")
                            val stepsEl = args["steps"] ?: return fail(metadata.id, "Missing 'steps' array.")
                            val steps = json.decodeFromString<List<TransformStepSpec>>(stepsEl.toString())
                            val res = dataTransformationEngine.runAdhocPipeline(
                                workspaceId = ctx.workspaceId,
                                workspaceDir = ctx.workspaceDir,
                                inputFileName = inFile,
                                steps = steps,
                                outputFileName = args.str("output_file"),
                                sheetSelector = args.str("sheet"),
                            )
                            val touched = listOfNotNull(res.outputFile?.name)
                            val txt = res.stepLogs.joinToString("\n") + "\n\n" + DataProcessingEngine.toMarkdownTable(res.dataset, maxRows = 25)
                            ok(metadata.id, txt, touched)
                        }
                        else -> fail(metadata.id, "Unknown data_transform_tool action '$action'.")
                    }
                }
            },
        )

        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "local_sql_tool",
                    displayName = "Local Structured Dataset Query",
                    category = ToolCategory.DATA,
                    description = "Import CSV/JSON/XLSX datasets into persistent Room tables and run parameterized SQL-like SELECT, WHERE, GROUP BY aggregations, ORDER BY, and LIMIT queries safely.",
                    parameterSchema = schemaObj(
                        props = mapOf(
                            "action" to propEnum("Action", listOf("import_table", "list_tables", "query")),
                            "file" to propStr("Workspace file to import for import_table"),
                            "table_name" to propStr("Dataset table name"),
                            "sheet" to propStr("Optional XLSX sheet"),
                            "select_columns" to buildJsonObject { put("type", "array"); put("description", "Columns to select") },
                            "where_column" to propStr("Filter column"),
                            "where_op" to propStr("Filter op: == | != | > | >= | < | <= | contains"),
                            "where_value" to propStr("Filter value"),
                            "group_by" to buildJsonObject { put("type", "array"); put("description", "Group-by column names") },
                            "aggregations" to buildJsonObject { put("type", "array"); put("description", "Array of {column, op, alias}") },
                            "order_by" to propStr("Sort column"),
                            "ascending" to propBool("Sort ascending (default true)"),
                            "limit" to propInt("Row limit (default 100)"),
                        ),
                        required = listOf("action"),
                    ),
                    requiredPermissions = setOf(ToolPermission.READ, ToolPermission.WRITE),
                    riskLevel = ToolRiskLevel.LOW,
                )

                override fun isReadOnlyInvocation(args: JsonObject): Boolean =
                    args.str("action")?.lowercase(Locale.US) in setOf("list_tables", "query")

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    return when (val action = args.str("action")?.lowercase(Locale.US).orEmpty()) {
                        "import_table" -> {
                            val fileName = args.str("file") ?: return fail(metadata.id, "Missing 'file'.")
                            val table = args.str("table_name") ?: File(fileName).nameWithoutExtension
                            val saved = dataTransformationEngine.importFileToLocalTable(
                                workspaceId = ctx.workspaceId,
                                workspaceDir = ctx.workspaceDir,
                                fileName = fileName,
                                tableName = table,
                                sheetSelector = args.str("sheet"),
                            )
                            ok(metadata.id, "Imported '${saved.sourceFile}' into local table '${saved.tableName}' (${saved.rowCount} rows).")
                        }
                        "list_tables" -> {
                            val list = dataTransformationEngine.listLocalTables(ctx.workspaceId)
                            val txt = if (list.isEmpty()) "No local dataset tables." else list.joinToString("\n") {
                                "- ${it.tableName} (source=${it.sourceFile}, rows=${it.rowCount})"
                            }
                            ok(metadata.id, txt)
                        }
                        "query" -> {
                            val table = args.str("table_name") ?: return fail(metadata.id, "Missing 'table_name'.")
                            val selectCols = args["select_columns"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
                            val groupCols = args["group_by"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
                            val aggs = args["aggregations"]?.let { json.decodeFromString<List<AggSpecInput>>(it.toString()) }.orEmpty()
                            val ds = dataTransformationEngine.queryLocalTable(
                                workspaceId = ctx.workspaceId,
                                tableName = table,
                                selectColumns = selectCols,
                                whereColumn = args.str("where_column"),
                                whereOp = args.str("where_op"),
                                whereValue = args.str("where_value"),
                                groupBy = groupCols,
                                aggregations = aggs,
                                orderByColumn = args.str("order_by"),
                                ascending = args["ascending"]?.jsonPrimitive?.booleanOrNull ?: true,
                                limit = args["limit"]?.jsonPrimitive?.intOrNull ?: 100,
                            )
                            ok(metadata.id, "Query '$table' (${ds.rows.size} row(s)):\n${DataProcessingEngine.toMarkdownTable(ds, maxRows = 40)}")
                        }
                        else -> fail(metadata.id, "Unknown local_sql_tool action '$action'.")
                    }
                }
            },
        )
    }

    // -------------------------------------------------------------------------
    // Modular FILE Tools (Search, Metadata, Sandboxed Ops + Approval, Versioning)
    // -------------------------------------------------------------------------

    private fun registerFileTools(
        registry: ToolRegistry,
        appContext: Context,
        fileVersionRepository: FileVersionRepository,
    ) {
        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "file_search_tool",
                    displayName = "Workspace File Search",
                    category = ToolCategory.FILE,
                    description = "List workspace files or search across files by filename pattern or text keyword.",
                    parameterSchema = schemaObj(
                        props = mapOf(
                            "action" to propEnum("Action", listOf("list", "search_name", "search_content")),
                            "query" to propStr("Filename pattern or keyword"),
                            "ext" to propStr("Optional extension filter (e.g. xlsx, pdf, docx, csv)"),
                        ),
                        required = listOf("action"),
                    ),
                    requiredPermissions = setOf(ToolPermission.READ),
                    riskLevel = ToolRiskLevel.LOW,
                    isReadOnlyByDefault = true,
                )

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    val action = args.str("action")?.lowercase(Locale.US).orEmpty()
                    val query = args.str("query").orEmpty().trim()
                    val extFilter = args.str("ext")?.lowercase(Locale.US)?.trim().orEmpty()
                    val allFiles = walkWorkspaceFiles(ctx.workspaceDir).filter {
                        extFilter.isBlank() || it.extension.lowercase(Locale.US) == extFilter
                    }
                    return when (action) {
                        "list" -> {
                            val txt = if (allFiles.isEmpty()) "(Workspace has no files)" else allFiles.joinToString("\n") { f ->
                                val rel = f.relativeTo(ctx.workspaceDir).path
                                "- $rel (${OfficeCliExecutor.formatBytes(f.length())})"
                            }
                            ok(metadata.id, txt)
                        }
                        "search_name" -> {
                            if (query.isBlank()) return fail(metadata.id, "Missing 'query' for search_name.")
                            val hits = allFiles.filter { it.name.contains(query, ignoreCase = true) }
                            val txt = if (hits.isEmpty()) "No files matching '$query'." else hits.joinToString("\n") {
                                "- ${it.relativeTo(ctx.workspaceDir).path}"
                            }
                            ok(metadata.id, txt)
                        }
                        "search_content" -> {
                            if (query.isBlank()) return fail(metadata.id, "Missing 'query' for search_content.")
                            val hits = mutableListOf<String>()
                            for (f in allFiles.take(40)) {
                                val text = runCatching {
                                    when (f.extension.lowercase(Locale.US)) {
                                        "docx" -> KotlinOoxmlEngine.readDocxText(f)
                                        "xlsx", "xlsm" -> KotlinOoxmlEngine.readXlsxMarkdown(f)
                                        "pptx" -> KotlinOoxmlEngine.readPptxMarkdown(f)
                                        "pdf" -> PdfEngine.search(appContext, f, query)
                                        "txt", "md", "csv", "tsv", "json", "xml", "bas", "vba" -> f.readText(Charsets.UTF_8)
                                        else -> ""
                                    }
                                }.getOrDefault("")
                                if (text.contains(query, ignoreCase = true)) {
                                    val matchingLine = text.lines().firstOrNull { it.contains(query, ignoreCase = true) }?.take(140).orEmpty()
                                    hits.add("- ${f.relativeTo(ctx.workspaceDir).path}: $matchingLine")
                                }
                            }
                            ok(metadata.id, if (hits.isEmpty()) "No content matches for '$query'." else hits.joinToString("\n"))
                        }
                        else -> fail(metadata.id, "Unknown file_search_tool action '$action'.")
                    }
                }
            },
        )

        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "file_metadata_tool",
                    displayName = "File Metadata & Hash Inspector",
                    category = ToolCategory.FILE,
                    description = "Inspect size, SHA-256 checksum, format details (sheets/pages/slides), and version snapshot count for a workspace file.",
                    parameterSchema = schemaObj(
                        props = mapOf("file" to propStr("Target file path inside workspace")),
                        required = listOf("file"),
                    ),
                    requiredPermissions = setOf(ToolPermission.READ),
                    riskLevel = ToolRiskLevel.LOW,
                    isReadOnlyByDefault = true,
                )

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    val file = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, args.str("file").orEmpty())
                    if (!file.exists() || !file.isFile) return fail(metadata.id, "File not found: ${file.name}")
                    val sha = computeSha256(file)
                    val versions = fileVersionRepository.getFileVersions(ctx.workspaceId, file.name)
                    val extra = runCatching {
                        when (file.extension.lowercase(Locale.US)) {
                            "xlsx", "xlsm" -> "Sheets=${KotlinOoxmlEngine.listXlsxSheets(file).size}"
                            "pdf" -> "Pages=${PdfEngine.getPageCount(file)}"
                            "pptx" -> "Slides=${PptxProEngine.parsePptxForPreview(file).size}"
                            else -> ""
                        }
                    }.getOrDefault("")
                    val txt = buildString {
                        appendLine("File: ${file.relativeTo(ctx.workspaceDir).path}")
                        appendLine("Size: ${OfficeCliExecutor.formatBytes(file.length())} (${file.length()} bytes)")
                        appendLine("Extension: ${file.extension.lowercase(Locale.US).ifBlank { "none" }}")
                        appendLine("SHA-256: $sha")
                        if (extra.isNotBlank()) appendLine("Structure: $extra")
                        appendLine("Version Snapshots: ${versions.size}")
                    }.trim()
                    return ok(metadata.id, txt)
                }
            },
        )

        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "file_manage_tool",
                    displayName = "Sandboxed File Manager",
                    category = ToolCategory.FILE,
                    description = "Create folders, copy, move, zip, unzip, or delete files inside the workspace sandbox. Destructive deletes or overwrites require explicit user confirmation.",
                    parameterSchema = schemaObj(
                        props = mapOf(
                            "action" to propEnum("Action", listOf("mkdir", "copy", "move", "zip", "unzip", "delete")),
                            "source" to propStr("Source file/dir path (or archive path for zip/unzip/delete)"),
                            "target" to propStr("Destination path for copy/move/zip/unzip"),
                            "overwrite" to propBool("Whether to overwrite destination if it already exists"),
                            "files" to buildJsonObject { put("type", "array"); put("description", "List of workspace filenames to include in zip archive") },
                        ),
                        required = listOf("action", "source"),
                    ),
                    requiredPermissions = setOf(ToolPermission.READ, ToolPermission.WRITE, ToolPermission.DELETE),
                    riskLevel = ToolRiskLevel.HIGH,
                )

                override fun requiresUserApproval(args: JsonObject): String? {
                    val action = args.str("action")?.lowercase(Locale.US).orEmpty()
                    val src = args.str("source").orEmpty()
                    val overwrite = args["overwrite"]?.jsonPrimitive?.booleanOrNull == true
                    return when {
                        action == "delete" -> "Delete '$src' from workspace?"
                        (action == "move" || action == "copy") && overwrite -> "Overwrite target '${args.str("target").orEmpty()}'?"
                        else -> null
                    }
                }

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    val action = args.str("action")?.lowercase(Locale.US).orEmpty()
                    val src = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, args.str("source").orEmpty())
                    val overwrite = args["overwrite"]?.jsonPrimitive?.booleanOrNull == true
                    return when (action) {
                        "mkdir" -> {
                            src.mkdirs()
                            ok(metadata.id, "Created directory '${src.relativeTo(ctx.workspaceDir).path}'.")
                        }
                        "copy" -> {
                            val dst = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, args.str("target") ?: return fail(metadata.id, "Missing 'target'."))
                            if (dst.exists() && !overwrite) return fail(metadata.id, "Destination '${dst.name}' already exists (set overwrite=true).")
                            if (dst.exists()) fileVersionRepository.snapshotFile(ctx.workspaceId, ctx.workspaceDir, dst, "before:copy_overwrite")
                            dst.parentFile?.mkdirs()
                            src.copyTo(dst, overwrite = true)
                            ok(metadata.id, "Copied '${src.name}' -> '${dst.name}'.", listOf(dst.name))
                        }
                        "move" -> {
                            val dst = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, args.str("target") ?: return fail(metadata.id, "Missing 'target'."))
                            if (dst.exists() && !overwrite) return fail(metadata.id, "Destination '${dst.name}' already exists (set overwrite=true).")
                            if (src.isFile) fileVersionRepository.snapshotFile(ctx.workspaceId, ctx.workspaceDir, src, "before:move")
                            if (dst.exists()) fileVersionRepository.snapshotFile(ctx.workspaceId, ctx.workspaceDir, dst, "before:move_overwrite")
                            dst.parentFile?.mkdirs()
                            if (dst.exists()) dst.delete()
                            if (!src.renameTo(dst)) {
                                src.copyTo(dst, overwrite = true)
                                src.delete()
                            }
                            ok(metadata.id, "Moved '${src.name}' -> '${dst.name}'.", listOf(dst.name))
                        }
                        "zip" -> {
                            val inputs = args["files"]?.jsonArray?.map {
                                ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, it.jsonPrimitive.content)
                            }?.takeIf { it.isNotEmpty() } ?: listOf(src)
                            val archiveName = args.str("target") ?: "${src.nameWithoutExtension}.zip"
                            val outZip = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, archiveName)
                            outZip.parentFile?.mkdirs()
                            ZipOutputStream(outZip.outputStream().buffered()).use { zos ->
                                for (item in inputs) {
                                    if (!item.exists() || !item.isFile) continue
                                    zos.putNextEntry(ZipEntry(item.name))
                                    item.inputStream().buffered().use { it.copyTo(zos) }
                                    zos.closeEntry()
                                }
                            }
                            ok(metadata.id, "Created ZIP archive '${outZip.name}' with ${inputs.size} item(s).", listOf(outZip.name))
                        }
                        "unzip" -> {
                            val destDir = args.str("target")?.let { ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, it) } ?: ctx.workspaceDir
                            destDir.mkdirs()
                            val extracted = mutableListOf<String>()
                            ZipInputStream(src.inputStream().buffered()).use { zis ->
                                var entry = zis.nextEntry
                                while (entry != null) {
                                    if (!entry.isDirectory) {
                                        val outFile = ValidationEngine.resolveSandboxedPath(destDir, File(entry.name).name)
                                        outFile.outputStream().buffered().use { zis.copyTo(it) }
                                        extracted.add(outFile.name)
                                    }
                                    zis.closeEntry()
                                    entry = zis.nextEntry
                                }
                            }
                            ok(metadata.id, "Extracted ${extracted.size} file(s) from '${src.name}': ${extracted.joinToString()}", extracted)
                        }
                        "delete" -> {
                            if (!src.exists()) return fail(metadata.id, "Target '${src.name}' does not exist.")
                            if (src.isFile) {
                                fileVersionRepository.snapshotFile(ctx.workspaceId, ctx.workspaceDir, src, "before:delete")
                                src.delete()
                            } else {
                                src.deleteRecursively()
                            }
                            ok(metadata.id, "Deleted '${src.name}' (backup snapshot retained in version history).", listOf(src.name))
                        }
                        else -> fail(metadata.id, "Unknown file_manage_tool action '$action'.")
                    }
                }
            },
        )

        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "file_version_tool",
                    displayName = "File Version History & Rollback",
                    category = ToolCategory.FILE,
                    description = "List version snapshots of a workspace file, create a manual backup snapshot, or roll back a file to a previous safe version.",
                    parameterSchema = schemaObj(
                        props = mapOf(
                            "action" to propEnum("Action", listOf("list", "snapshot", "rollback")),
                            "file" to propStr("Target filename inside workspace"),
                            "version" to propInt("Optional version number to roll back to (e.g. 1, 2)"),
                        ),
                        required = listOf("action", "file"),
                    ),
                    requiredPermissions = setOf(ToolPermission.READ, ToolPermission.WRITE),
                    riskLevel = ToolRiskLevel.MEDIUM,
                )

                override fun isReadOnlyInvocation(args: JsonObject): Boolean =
                    args.str("action")?.equals("list", true) == true

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    val action = args.str("action")?.lowercase(Locale.US).orEmpty()
                    val file = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, args.str("file").orEmpty())
                    return when (action) {
                        "list" -> {
                            val list = fileVersionRepository.getFileVersions(ctx.workspaceId, file.name)
                            val txt = if (list.isEmpty()) "No version history for '${file.name}'." else list.joinToString("\n") {
                                "- v${it.versionNumber} (${it.operation}, ${OfficeCliExecutor.formatBytes(it.sizeBytes)}) sha=${it.sha256.take(10)}"
                            }
                            ok(metadata.id, txt)
                        }
                        "snapshot" -> {
                            val snap = fileVersionRepository.snapshotFile(ctx.workspaceId, ctx.workspaceDir, file, "manual_snapshot")
                                ?: return fail(metadata.id, "File '${file.name}' does not exist to snapshot.")
                            ok(metadata.id, "Saved snapshot v${snap.versionNumber} for ${file.name}.")
                        }
                        "rollback" -> {
                            val ver = args["version"]?.jsonPrimitive?.intOrNull
                            val res = fileVersionRepository.rollbackFile(ctx.workspaceId, ctx.workspaceDir, file.name, ver)
                            res.fold(
                                onSuccess = { chosen ->
                                    ok(metadata.id, "Rolled back '${file.name}' to version v${chosen.versionNumber} (${chosen.operation}).", listOf(file.name))
                                },
                                onFailure = { fail(metadata.id, "Rollback failed: ${it.message}") },
                            )
                        }
                        else -> fail(metadata.id, "Unknown file_version_tool action '$action'.")
                    }
                }
            },
        )
    }

    // -------------------------------------------------------------------------
    // Modular AUTOMATION & WORKFLOW Tools
    // -------------------------------------------------------------------------

    private fun registerAutomationTools(
        registry: ToolRegistry,
        automationEngine: AutomationEngine,
        workflowOrchestratorProvider: () -> WorkflowOrchestrator,
    ) {
        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "automation_pipeline_tool",
                    displayName = "Batch Automation & VBA Inspector",
                    category = ToolCategory.AUTOMATION,
                    description = "Run workspace-wide batch recipes (audit_xlsx, clean_csv_to_xlsx, normalize_a4, run_pipeline_batch) OR inspect VBA macro modules (.bas) and report Android incompatibilities + equivalent NexoAI steps.",
                    parameterSchema = schemaObj(
                        props = mapOf(
                            "action" to propEnum("Action", listOf("run_batch_recipe", "inspect_vba")),
                            "recipe" to propStr("Batch recipe: audit_xlsx | clean_csv_to_xlsx | normalize_a4 | run_pipeline_batch"),
                            "ext" to propStr("Extension filter for batch recipe (default 'all')"),
                            "pipeline_name" to propStr("Saved pipeline name when recipe=run_pipeline_batch"),
                            "file" to propStr("Workspace .bas/.vba file path for inspect_vba"),
                            "code" to propStr("Inline VBA code text for inspect_vba"),
                        ),
                        required = listOf("action"),
                    ),
                    requiredPermissions = setOf(ToolPermission.READ, ToolPermission.WRITE, ToolPermission.EXECUTE),
                    riskLevel = ToolRiskLevel.MEDIUM,
                    timeoutMs = 60_000L,
                )

                override fun isReadOnlyInvocation(args: JsonObject): Boolean {
                    val action = args.str("action")?.lowercase(Locale.US).orEmpty()
                    val recipe = args.str("recipe")?.lowercase(Locale.US).orEmpty()
                    return action == "inspect_vba" || recipe == "audit_xlsx"
                }

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    return when (val action = args.str("action")?.lowercase(Locale.US).orEmpty()) {
                        "inspect_vba" -> {
                            val rawCode = args.str("code")?.takeIf { it.isNotBlank() }
                                ?: args.str("file")?.let { fName ->
                                    val f = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, fName)
                                    if (!f.exists()) return fail(metadata.id, "VBA file not found: $fName")
                                    f.readText(Charsets.UTF_8)
                                }
                                ?: return fail(metadata.id, "Provide either 'file' or 'code' for inspect_vba.")
                            val report = VbaInspector.inspect(rawCode)
                            ok(metadata.id, VbaInspector.formatReport(report))
                        }
                        "run_batch_recipe" -> {
                            val recipe = args.str("recipe") ?: return fail(metadata.id, "Missing 'recipe'.")
                            val out = automationEngine.runBatchRecipe(
                                workspaceId = ctx.workspaceId,
                                workspaceDir = ctx.workspaceDir,
                                recipe = recipe,
                                extFilter = args.str("ext") ?: "all",
                                pipelineName = args.str("pipeline_name"),
                            )
                            ok(metadata.id, out)
                        }
                        else -> fail(metadata.id, "Unknown automation_pipeline_tool action '$action'.")
                    }
                }
            },
        )

        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "workflow_run_tool",
                    displayName = "DAG Workflow Orchestrator",
                    category = ToolCategory.AUTOMATION,
                    description = "Execute a multi-step DAG workflow across multiple local tools with dependency resolution, {{taskId.output}} substitution, parallel read steps, retry recovery, and Room checkpointing.",
                    parameterSchema = schemaObj(
                        props = mapOf(
                            "goal" to propStr("Workflow objective description"),
                            "tasks" to buildJsonObject {
                                put("type", "array")
                                put("description", "Array of {taskId, title, toolId, argsJson, dependsOn, maxRetries}")
                            },
                        ),
                        required = listOf("goal", "tasks"),
                    ),
                    requiredPermissions = setOf(ToolPermission.EXECUTE, ToolPermission.READ, ToolPermission.WRITE),
                    riskLevel = ToolRiskLevel.MEDIUM,
                    timeoutMs = 120_000L,
                )

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    val goal = args.str("goal") ?: "Multi-step Workflow"
                    val tasksArr = args["tasks"]?.jsonArray ?: return fail(metadata.id, "Missing 'tasks' array.")
                    val inputs = tasksArr.map { el ->
                        val o = el.jsonObject
                        val deps = o["dependsOn"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
                        val rawArgs = when (val a = o["argsJson"]) {
                            is JsonPrimitive -> a.content
                            is JsonObject -> a.toString()
                            else -> (o["args"] as? JsonObject)?.toString() ?: "{}"
                        }
                        WorkflowTaskInput(
                            taskId = o.str("taskId") ?: return fail(metadata.id, "Each workflow task needs 'taskId'."),
                            title = o.str("title") ?: "Step",
                            toolId = o.str("toolId") ?: return fail(metadata.id, "Each workflow task needs 'toolId'."),
                            argsJson = rawArgs,
                            dependsOn = deps,
                            maxRetries = o["maxRetries"]?.jsonPrimitive?.intOrNull ?: 1,
                        )
                    }
                    val orchestrator = workflowOrchestratorProvider()
                    val summary = orchestrator.createAndRunWorkflow(goal, inputs, ctx)
                    val out = buildString {
                        appendLine("Workflow '${summary.goal}' [${summary.status}] (${summary.completedTasks}/${summary.totalTasks} tasks)")
                        appendLine("Run ID: ${summary.runId}")
                        if (!summary.errorSummary.isNullOrBlank()) appendLine("Error: ${summary.errorSummary}")
                        if (!summary.waitingApprovalTaskId.isNullOrBlank()) {
                            appendLine("Paused waiting approval for task '${summary.waitingApprovalTaskId}': ${summary.waitingApprovalReason}")
                        }
                        summary.outputsByTaskId.forEach { (id, text) ->
                            appendLine("\n--- Output [$id] ---")
                            appendLine(text.take(1200))
                        }
                    }.trim()
                    val status = when (summary.status) {
                        ExecutionStatus.COMPLETED.name -> ExecutionStatus.COMPLETED
                        ExecutionStatus.WAITING_FOR_APPROVAL.name -> ExecutionStatus.WAITING_FOR_APPROVAL
                        else -> ExecutionStatus.FAILED
                    }
                    return ToolExecutionResult(
                        toolId = metadata.id,
                        status = status,
                        output = out,
                        error = summary.errorSummary,
                        touchedFiles = summary.touchedFiles,
                        requiresApprovalReason = summary.waitingApprovalReason,
                    )
                }
            },
        )
    }

    // -------------------------------------------------------------------------
    // Modular VALIDATION Tools
    // -------------------------------------------------------------------------

    private fun registerValidationTools(
        registry: ToolRegistry,
        appContext: Context,
    ) {
        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "validation_tool",
                    displayName = "Document & Workflow Validator",
                    category = ToolCategory.VALIDATION,
                    description = "Verify generated or edited DOCX/XLSX/PPTX/PDF/CSV/JSON/XML integrity, audit spreadsheet formulas, or validate a workflow DAG before execution.",
                    parameterSchema = schemaObj(
                        props = mapOf(
                            "action" to propEnum("Action", listOf("validate_file", "audit_spreadsheet", "validate_workflow_dag")),
                            "file" to propStr("Workspace file path for validate_file or audit_spreadsheet"),
                            "tasks" to buildJsonObject { put("type", "array"); put("description", "Workflow task list with taskId & dependsOn for validate_workflow_dag") },
                        ),
                        required = listOf("action"),
                    ),
                    requiredPermissions = setOf(ToolPermission.READ),
                    riskLevel = ToolRiskLevel.LOW,
                    isReadOnlyByDefault = true,
                )

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    return when (val action = args.str("action")?.lowercase(Locale.US).orEmpty()) {
                        "validate_file" -> {
                            val file = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, args.str("file").orEmpty())
                            val res = ValidationEngine.validateFileReadableAndValid(appContext, file, strictSpreadsheetFormulaErrors = false)
                            val msg = buildString {
                                appendLine(res.summary)
                                if (res.details.isNotEmpty()) appendLine("Details: ${res.details.entries.joinToString { "${it.key}=${it.value}" }}")
                                if (res.warnings.isNotEmpty()) appendLine("Warnings: ${res.warnings.joinToString("; ")}")
                                if (res.errors.isNotEmpty()) appendLine("Errors: ${res.errors.joinToString("; ")}")
                            }.trim()
                            if (res.isValid) ok(metadata.id, msg) else fail(metadata.id, msg)
                        }
                        "audit_spreadsheet" -> {
                            val file = ValidationEngine.resolveSandboxedPath(ctx.workspaceDir, args.str("file").orEmpty())
                            val report = XlsxFormulaEngine.auditWorkbook(file, recalculate = false)
                            ok(metadata.id, formatAuditSummary(report))
                        }
                        "validate_workflow_dag" -> {
                            val tasksArr = args["tasks"]?.jsonArray ?: return fail(metadata.id, "Missing 'tasks' array.")
                            val entities = tasksArr.mapIndexed { idx, el ->
                                val o = el.jsonObject
                                val deps = o["dependsOn"]?.let { json.encodeToString(it) } ?: "[]"
                                WorkflowTaskEntity(
                                    id = "chk_$idx",
                                    runId = "chk",
                                    taskId = o.str("taskId") ?: "t$idx",
                                    orderIndex = idx,
                                    title = o.str("title") ?: "Task $idx",
                                    toolId = o.str("toolId") ?: "office_cli",
                                    argsJson = "{}",
                                    dependsOnJson = deps,
                                    status = "PENDING",
                                )
                            }
                            val res = ValidationEngine.validateWorkflowDag(entities)
                            if (res.isValid) ok(metadata.id, res.summary) else fail(metadata.id, res.summary)
                        }
                        else -> fail(metadata.id, "Unknown validation_tool action '$action'.")
                    }
                }
            },
        )
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun ok(toolId: String, output: String, touched: List<String> = emptyList()) =
        ToolExecutionResult(toolId = toolId, status = ExecutionStatus.COMPLETED, output = output, touchedFiles = touched)

    private fun fail(toolId: String, errorMsg: String) =
        ToolExecutionResult(toolId = toolId, status = ExecutionStatus.FAILED, output = errorMsg, error = errorMsg)

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content

    private fun schemaObj(props: Map<String, JsonObject>, required: List<String>): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            props.forEach { (k, v) -> put(k, v) }
        }
        putJsonArray("required") { required.forEach { add(JsonPrimitive(it)) } }
    }

    private fun propStr(desc: String): JsonObject = buildJsonObject {
        put("type", "string")
        put("description", desc)
    }

    private fun propInt(desc: String): JsonObject = buildJsonObject {
        put("type", "integer")
        put("description", desc)
    }

    private fun propBool(desc: String): JsonObject = buildJsonObject {
        put("type", "boolean")
        put("description", desc)
    }

    private fun propObj(desc: String): JsonObject = buildJsonObject {
        put("type", "object")
        put("description", desc)
    }

    private fun propEnum(desc: String, values: List<String>): JsonObject = buildJsonObject {
        put("type", "string")
        put("description", desc)
        putJsonArray("enum") { values.forEach { add(JsonPrimitive(it)) } }
    }

    private fun parseRowsArray(arr: JsonArray?): List<List<String>> {
        if (arr == null) return emptyList()
        return arr.map { rowEl ->
            (rowEl as? JsonArray)?.map { cellEl ->
                if (cellEl is JsonPrimitive) cellEl.content else cellEl.toString()
            }.orEmpty()
        }
    }

    private fun formatAuditSummary(report: com.example.office.XlsxAuditReport): String = buildString {
        appendLine("XLSX Audit Summary:")
        appendLine("- Total formulas: ${report.totalFormulas}, Recalculated: ${report.recalculatedCount}")
        appendLine("- Issues: ${report.issues.size}")
        if (report.issues.isNotEmpty()) {
            report.issues.take(15).forEach { appendLine("  * $it") }
        }
        if (report.unsupportedFunctions.isNotEmpty()) {
            appendLine("- Unsupported functions: ${report.unsupportedFunctions.sorted().joinToString()}")
        }
    }.trim()

    private fun walkWorkspaceFiles(dir: File): List<File> {
        if (!dir.exists()) return emptyList()
        val out = mutableListOf<File>()
        fun visit(current: File) {
            current.listFiles()?.forEach { f ->
                if (f.name == ".nexo_versions" || f.name.startsWith(".tmp_")) return@forEach
                if (f.isDirectory) visit(f) else if (f.isFile) out.add(f)
            }
        }
        visit(dir)
        return out.sortedBy { it.name.lowercase(Locale.US) }
    }

    private fun computeSha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
