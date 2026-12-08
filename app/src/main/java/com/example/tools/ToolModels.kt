package com.example.tools

import android.content.Context
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.util.UUID

enum class ToolCategory(val label: String) {
    OFFICE("Office"),
    DATA("Data"),
    FILE("File"),
    AUTOMATION("Automation"),
    VALIDATION("Validation"),
}

enum class ToolPermission {
    READ,
    WRITE,
    DELETE,
    EXECUTE,
    EXTERNAL_ACCESS,
}

enum class ToolRiskLevel {
    LOW,
    MEDIUM,
    HIGH,
    CRITICAL,
}

enum class ExecutionStatus {
    PENDING,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED,
    RETRYING,
    WAITING_FOR_APPROVAL,
}

data class ToolAvailability(
    val isAvailable: Boolean,
    val reason: String = "",
)

data class ToolMetadata(
    val id: String,
    val displayName: String,
    val category: ToolCategory,
    val description: String,
    val version: String = "1.0.0",
    val parameterSchema: JsonObject,
    val requiredPermissions: Set<ToolPermission>,
    val riskLevel: ToolRiskLevel = ToolRiskLevel.LOW,
    val timeoutMs: Long = 35_000L,
    val isReadOnlyByDefault: Boolean = false,
    val capabilityNotes: String = "",
)

data class RegisteredTool(
    val metadata: ToolMetadata,
    val isEnabled: Boolean = true,
    val availability: ToolAvailability = ToolAvailability(true),
    val lastStatus: String = "READY",
    val lastError: String? = null,
    val lastRunAt: Long = 0L,
    val runCount: Int = 0,
)

data class ToolExecutionContext(
    val workspaceId: String,
    val workspaceDir: File,
    val sessionId: String = "",
    val approvalGranted: Boolean = false,
    val context: Context? = null,
)

data class ToolExecutionResult(
    val executionId: String = UUID.randomUUID().toString(),
    val toolId: String,
    val status: ExecutionStatus,
    val output: String,
    val dataJson: JsonObject? = null,
    val error: String? = null,
    val touchedFiles: List<String> = emptyList(),
    val durationMs: Long = 0L,
    val requiresApprovalReason: String? = null,
) {
    val isSuccess: Boolean
        get() = status == ExecutionStatus.COMPLETED
}

interface LocalToolHandler {
    val metadata: ToolMetadata

    fun checkAvailability(ctx: ToolExecutionContext? = null): ToolAvailability = ToolAvailability(true)

    fun isReadOnlyInvocation(args: JsonObject): Boolean = metadata.isReadOnlyByDefault

    /**
     * Return a human-readable confirmation prompt if executing [args] is destructive or high-risk
     * and requires explicit user approval before running.
     */
    fun requiresUserApproval(args: JsonObject): String? = null

    suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult
}

object SecretRedactor {
    private val patterns = listOf(
        Regex("""Bearer\s+[A-Za-z0-9\-._~+/]+=*""", RegexOption.IGNORE_CASE),
        Regex("""AIza[0-9A-Za-z\-_]{20,}"""),
        Regex("""sk-[A-Za-z0-9\-_]{16,}"""),
        Regex("""key=[A-Za-z0-9\-_]{12,}""", RegexOption.IGNORE_CASE),
    )

    fun redact(text: String): String {
        var out = text
        for (p in patterns) {
            out = p.replace(out, "[REDACTED_SECRET]")
        }
        return out
    }
}
