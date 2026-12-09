package com.example.tools

import com.example.data.db.ToolEcosystemDao
import com.example.data.db.ToolExecutionLogEntity
import com.example.llm.ContextManager
import com.example.validation.OfficeAutoVerifier
import com.example.validation.ValidationEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.util.UUID

class ToolExecutionManager(
    private val registry: ToolRegistry,
    private val ecosystemDao: ToolEcosystemDao? = null,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun isReadOnlyCall(toolId: String, rawArgumentsJson: String): Boolean {
        val handler = registry.getHandler(toolId) ?: return false
        val args = parseArgs(rawArgumentsJson) ?: return handler.metadata.isReadOnlyByDefault
        return handler.isReadOnlyInvocation(args)
    }

    suspend fun execute(
        toolId: String,
        rawArgumentsJson: String,
        ctx: ToolExecutionContext,
    ): ToolExecutionResult {
        val executionId = UUID.randomUUID().toString()
        val startedAt = System.currentTimeMillis()
        val handler = registry.getHandler(toolId)
            ?: return finalizeResult(
                ctx = ctx,
                category = "UNKNOWN",
                inputSummary = rawArgumentsJson.take(160),
                result = ToolExecutionResult(
                    executionId = executionId,
                    toolId = toolId,
                    status = ExecutionStatus.FAILED,
                    output = "Tool '$toolId' is not registered in ToolRegistry.",
                    error = "Tool not found: $toolId",
                    durationMs = System.currentTimeMillis() - startedAt,
                ),
            )

        if (!registry.isToolEnabled(toolId)) {
            return finalizeResult(
                ctx = ctx,
                category = handler.metadata.category.name,
                inputSummary = rawArgumentsJson.take(160),
                result = ToolExecutionResult(
                    executionId = executionId,
                    toolId = toolId,
                    status = ExecutionStatus.FAILED,
                    output = "Tool '${handler.metadata.displayName}' ($toolId) is currently disabled by user.",
                    error = "Tool disabled",
                    durationMs = System.currentTimeMillis() - startedAt,
                ),
            )
        }

        val availability = runCatching { handler.checkAvailability(ctx) }
            .getOrElse { ToolAvailability(false, it.message ?: "Availability error") }
        if (!availability.isAvailable) {
            return finalizeResult(
                ctx = ctx,
                category = handler.metadata.category.name,
                inputSummary = rawArgumentsJson.take(160),
                result = ToolExecutionResult(
                    executionId = executionId,
                    toolId = toolId,
                    status = ExecutionStatus.FAILED,
                    output = "Tool '${handler.metadata.displayName}' is unavailable: ${availability.reason}",
                    error = availability.reason,
                    durationMs = System.currentTimeMillis() - startedAt,
                ),
            )
        }

        val args = parseArgs(rawArgumentsJson)
            ?: return finalizeResult(
                ctx = ctx,
                category = handler.metadata.category.name,
                inputSummary = rawArgumentsJson.take(160),
                result = ToolExecutionResult(
                    executionId = executionId,
                    toolId = toolId,
                    status = ExecutionStatus.FAILED,
                    output = "Invalid JSON arguments for tool '$toolId'.",
                    error = "Invalid JSON arguments",
                    durationMs = System.currentTimeMillis() - startedAt,
                ),
            )

        val schemaCheck = ValidationEngine.validateJsonAgainstSchema(args, handler.metadata.parameterSchema)
        if (!schemaCheck.isValid) {
            return finalizeResult(
                ctx = ctx,
                category = handler.metadata.category.name,
                inputSummary = args.toString().take(160),
                result = ToolExecutionResult(
                    executionId = executionId,
                    toolId = toolId,
                    status = ExecutionStatus.FAILED,
                    output = "Parameter validation failed for '$toolId': ${schemaCheck.errors.joinToString("; ")}",
                    error = schemaCheck.summary,
                    durationMs = System.currentTimeMillis() - startedAt,
                ),
            )
        }

        val approvalReason = handler.requiresUserApproval(args)
        if (approvalReason != null && !ctx.approvalGranted) {
            return finalizeResult(
                ctx = ctx,
                category = handler.metadata.category.name,
                inputSummary = args.toString().take(160),
                result = ToolExecutionResult(
                    executionId = executionId,
                    toolId = toolId,
                    status = ExecutionStatus.WAITING_FOR_APPROVAL,
                    output = "Approval required before running '$toolId': $approvalReason",
                    error = "WAITING_FOR_APPROVAL",
                    requiresApprovalReason = approvalReason,
                    durationMs = System.currentTimeMillis() - startedAt,
                ),
            )
        }

        val rawResult = try {
            withTimeout(handler.metadata.timeoutMs) {
                withContext(Dispatchers.IO) {
                    handler.execute(args, ctx)
                }
            }
        } catch (te: TimeoutCancellationException) {
            ToolExecutionResult(
                executionId = executionId,
                toolId = toolId,
                status = ExecutionStatus.FAILED,
                output = "Tool '$toolId' timed out after ${handler.metadata.timeoutMs / 1000}s. Split large documents or batch operations into smaller steps (e.g., create initial sections then append).",
                error = "Timed out after ${handler.metadata.timeoutMs}ms",
                durationMs = System.currentTimeMillis() - startedAt,
            )
        } catch (ce: CancellationException) {
            val cancelRes = ToolExecutionResult(
                executionId = executionId,
                toolId = toolId,
                status = ExecutionStatus.CANCELLED,
                output = "Tool execution '$toolId' was cancelled.",
                error = "Cancelled",
                durationMs = System.currentTimeMillis() - startedAt,
            )
            withContext(NonCancellable) {
                finalizeResult(ctx, handler.metadata.category.name, args.toString().take(160), cancelRes)
            }
            throw ce
        } catch (t: Throwable) {
            ToolExecutionResult(
                executionId = executionId,
                toolId = toolId,
                status = ExecutionStatus.FAILED,
                output = "Error executing '$toolId': ${t.message ?: t::class.simpleName}",
                error = t.message ?: t::class.simpleName,
                durationMs = System.currentTimeMillis() - startedAt,
            )
        }

        val verifiedOutput = if (
            rawResult.isSuccess &&
            rawResult.touchedFiles.isNotEmpty() &&
            !handler.isReadOnlyInvocation(args) &&
            toolId in OFFICE_VERIFY_TOOL_IDS
        ) {
            val report = runCatching {
                OfficeAutoVerifier.verifyTouchedOfficeFiles(
                    appContext = ctx.context,
                    workspaceDir = ctx.workspaceDir,
                    touchedFileNames = rawResult.touchedFiles,
                    existingOutput = rawResult.output,
                )
            }.getOrNull()
            if (report != null && report.summaryText.isNotBlank()) {
                "${rawResult.output.trimEnd()}\n${report.summaryText}"
            } else {
                rawResult.output
            }
        } else {
            rawResult.output
        }

        val compressedOutput = ContextManager.compressToolObservation(verifiedOutput, maxChars = 14_000)

        val redactedResult = rawResult.copy(
            executionId = executionId,
            output = SecretRedactor.redact(compressedOutput),
            error = rawResult.error?.let { SecretRedactor.redact(it) },
            durationMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L),
        )
        return finalizeResult(
            ctx = ctx,
            category = handler.metadata.category.name,
            inputSummary = SecretRedactor.redact(args.toString().take(200)),
            result = redactedResult,
        )
    }

    companion object {
        private val OFFICE_VERIFY_TOOL_IDS = setOf(
            "office_cli",
            "excel_workbook_tool",
            "word_document_tool",
            "pdf_document_tool",
            "powerpoint_deck_tool",
            "office_convert_tool",
        )
    }

    private fun parseArgs(rawArgumentsJson: String): JsonObject? {
        val trimmed = rawArgumentsJson.trim()
        if (trimmed.isEmpty()) return JsonObject(emptyMap())
        return runCatching { json.parseToJsonElement(trimmed).jsonObject }.getOrNull()
    }

    private suspend fun finalizeResult(
        ctx: ToolExecutionContext,
        category: String,
        inputSummary: String,
        result: ToolExecutionResult,
    ): ToolExecutionResult {
        registry.recordExecutionOutcome(result.toolId, result)
        runCatching {
            ecosystemDao?.insertExecutionLog(
                ToolExecutionLogEntity(
                    executionId = result.executionId,
                    sessionId = ctx.sessionId,
                    workspaceId = ctx.workspaceId,
                    toolId = result.toolId,
                    category = category,
                    status = result.status.name,
                    durationMs = result.durationMs,
                    inputSummary = inputSummary,
                    outputSummary = result.output.take(300),
                    errorMessage = result.error?.take(300),
                ),
            )
        }
        return result
    }
}
