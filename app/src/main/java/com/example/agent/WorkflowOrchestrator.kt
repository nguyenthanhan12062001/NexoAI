package com.example.agent

import com.example.data.db.ToolEcosystemDao
import com.example.data.db.WorkflowRunEntity
import com.example.data.db.WorkflowTaskEntity
import com.example.tools.ExecutionStatus
import com.example.tools.ToolExecutionContext
import com.example.tools.ToolExecutionManager
import com.example.validation.ValidationEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID

@Serializable
data class WorkflowTaskInput(
    val taskId: String,
    val title: String,
    val toolId: String,
    val argsJson: String = "{}",
    val dependsOn: List<String> = emptyList(),
    val maxRetries: Int = 1,
)

data class WorkflowExecutionSummary(
    val runId: String,
    val goal: String,
    val status: String,
    val completedTasks: Int,
    val totalTasks: Int,
    val outputsByTaskId: Map<String, String>,
    val touchedFiles: List<String> = emptyList(),
    val errorSummary: String? = null,
    val waitingApprovalTaskId: String? = null,
    val waitingApprovalReason: String? = null,
)

/**
 * DAG workflow orchestrator supporting dependency resolution, safe parallel read waves,
 * retries, Room state checkpointing, cancellation, and approval-gate resumption.
 */
class WorkflowOrchestrator(
    private val dao: ToolEcosystemDao,
    private val executionManager: ToolExecutionManager,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun observeRuns(workspaceId: String, limit: Int = 30): Flow<List<WorkflowRunEntity>> =
        dao.observeWorkflowRuns(workspaceId, limit)

    suspend fun getRunWithTasks(runId: String): Pair<WorkflowRunEntity?, List<WorkflowTaskEntity>> =
        withContext(Dispatchers.IO) {
            dao.getWorkflowRun(runId) to dao.getWorkflowTasks(runId)
        }

    suspend fun createAndRunWorkflow(
        goal: String,
        tasks: List<WorkflowTaskInput>,
        ctx: ToolExecutionContext,
        onTaskUpdate: ((List<WorkflowTaskEntity>) -> Unit)? = null,
    ): WorkflowExecutionSummary {
        val runId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val runEntity = WorkflowRunEntity(
            runId = runId,
            workspaceId = ctx.workspaceId,
            sessionId = ctx.sessionId,
            goal = goal.trim().ifBlank { "Workflow execution" },
            status = ExecutionStatus.PENDING.name,
            createdAt = now,
            updatedAt = now,
        )
        val taskEntities = tasks.mapIndexed { idx, t ->
            WorkflowTaskEntity(
                id = "${runId}_${t.taskId}",
                runId = runId,
                taskId = t.taskId,
                orderIndex = idx,
                title = t.title.ifBlank { t.taskId },
                toolId = t.toolId,
                argsJson = t.argsJson.ifBlank { "{}" },
                dependsOnJson = json.encodeToString(t.dependsOn),
                status = ExecutionStatus.PENDING.name,
                maxRetries = t.maxRetries.coerceIn(0, 3),
            )
        }

        val dagCheck = ValidationEngine.validateWorkflowDag(taskEntities)
        if (!dagCheck.isValid) {
            val failedRun = runEntity.copy(
                status = ExecutionStatus.FAILED.name,
                errorSummary = dagCheck.summary,
                updatedAt = System.currentTimeMillis(),
            )
            dao.upsertWorkflowRun(failedRun)
            dao.upsertWorkflowTasks(taskEntities)
            return WorkflowExecutionSummary(
                runId = runId,
                goal = failedRun.goal,
                status = ExecutionStatus.FAILED.name,
                completedTasks = 0,
                totalTasks = taskEntities.size,
                outputsByTaskId = emptyMap(),
                errorSummary = dagCheck.summary,
            )
        }

        dao.upsertWorkflowRun(runEntity)
        dao.upsertWorkflowTasks(taskEntities)
        return executeLoop(runId, ctx, approvedTaskId = null, onTaskUpdate = onTaskUpdate)
    }

    suspend fun resumeWorkflow(
        runId: String,
        ctx: ToolExecutionContext,
        approveTaskId: String? = null,
        onTaskUpdate: ((List<WorkflowTaskEntity>) -> Unit)? = null,
    ): WorkflowExecutionSummary {
        val run = dao.getWorkflowRun(runId)
            ?: throw IllegalArgumentException("Workflow run '$runId' not found.")
        val tasks = dao.getWorkflowTasks(runId).toMutableList()
        if (tasks.isEmpty()) {
            return WorkflowExecutionSummary(runId, run.goal, ExecutionStatus.FAILED.name, 0, 0, emptyMap(), errorSummary = "Workflow has no tasks")
        }
        // Reset WAITING_FOR_APPROVAL / CANCELLED / FAILED tasks back to PENDING on explicit resume
        val updated = tasks.map { t ->
            if (t.status in setOf(ExecutionStatus.WAITING_FOR_APPROVAL.name, ExecutionStatus.CANCELLED.name, ExecutionStatus.FAILED.name)) {
                t.copy(status = ExecutionStatus.PENDING.name, errorMessage = null, updatedAt = System.currentTimeMillis())
            } else {
                t
            }
        }
        dao.upsertWorkflowTasks(updated)
        dao.upsertWorkflowRun(run.copy(status = ExecutionStatus.RUNNING.name, errorSummary = null, updatedAt = System.currentTimeMillis()))
        return executeLoop(runId, ctx, approvedTaskId = approveTaskId, onTaskUpdate = onTaskUpdate)
    }

    suspend fun cancelWorkflow(runId: String) {
        withContext(NonCancellable + Dispatchers.IO) {
            val run = dao.getWorkflowRun(runId) ?: return@withContext
            val tasks = dao.getWorkflowTasks(runId).map { t ->
                if (t.status == ExecutionStatus.RUNNING.name || t.status == ExecutionStatus.PENDING.name || t.status == ExecutionStatus.RETRYING.name) {
                    t.copy(status = ExecutionStatus.CANCELLED.name, updatedAt = System.currentTimeMillis())
                } else {
                    t
                }
            }
            dao.upsertWorkflowTasks(tasks)
            dao.upsertWorkflowRun(run.copy(status = ExecutionStatus.CANCELLED.name, updatedAt = System.currentTimeMillis()))
        }
    }

    private suspend fun executeLoop(
        runId: String,
        ctx: ToolExecutionContext,
        approvedTaskId: String?,
        onTaskUpdate: ((List<WorkflowTaskEntity>) -> Unit)?,
    ): WorkflowExecutionSummary {
        val run = dao.getWorkflowRun(runId)!!
        val taskList = dao.getWorkflowTasks(runId).toMutableList()
        val touchedAll = linkedSetOf<String>()
        val outputs = LinkedHashMap<String, String>()
        taskList.filter { it.status == ExecutionStatus.COMPLETED.name }.forEach {
            outputs[it.taskId] = it.outputText
        }

        dao.upsertWorkflowRun(run.copy(status = ExecutionStatus.RUNNING.name, updatedAt = System.currentTimeMillis()))
        onTaskUpdate?.invoke(taskList.toList())

        try {
            while (true) {
                val statusMap = taskList.associate { it.taskId to it.status }
                val pending = taskList.filter { it.status == ExecutionStatus.PENDING.name }
                if (pending.isEmpty()) break

                // Fail any pending task whose dependency failed/cancelled
                var markedDependencyFailure = false
                for (i in taskList.indices) {
                    val t = taskList[i]
                    if (t.status != ExecutionStatus.PENDING.name) continue
                    val deps = parseDeps(t.dependsOnJson)
                    val badDep = deps.firstOrNull { d ->
                        statusMap[d] == ExecutionStatus.FAILED.name || statusMap[d] == ExecutionStatus.CANCELLED.name
                    }
                    if (badDep != null) {
                        taskList[i] = t.copy(
                            status = ExecutionStatus.FAILED.name,
                            errorMessage = "Blocked because dependency '$badDep' failed",
                            updatedAt = System.currentTimeMillis(),
                        )
                        markedDependencyFailure = true
                    }
                }
                if (markedDependencyFailure) {
                    dao.upsertWorkflowTasks(taskList)
                    onTaskUpdate?.invoke(taskList.toList())
                    continue
                }

                val ready = taskList.filter { t ->
                    t.status == ExecutionStatus.PENDING.name &&
                        parseDeps(t.dependsOnJson).all { d -> statusMap[d] == ExecutionStatus.COMPLETED.name }
                }
                if (ready.isEmpty()) {
                    // Deadlock or waiting
                    break
                }

                val resolvedArgsByTaskId = ready.associate { t ->
                    t.taskId to substituteOutputs(t.argsJson, outputs)
                }
                val canRunParallel = ready.size > 1 && ready.all { t ->
                    executionManager.isReadOnlyCall(t.toolId, resolvedArgsByTaskId.getValue(t.taskId))
                }

                if (canRunParallel) {
                    for (t in ready) {
                        updateTaskInList(taskList, t.taskId) { it.copy(status = ExecutionStatus.RUNNING.name, updatedAt = System.currentTimeMillis()) }
                    }
                    dao.upsertWorkflowTasks(taskList)
                    onTaskUpdate?.invoke(taskList.toList())

                    val results = coroutineScope {
                        ready.map { t ->
                            async(Dispatchers.IO) {
                                val effCtx = if (approvedTaskId == t.taskId) ctx.copy(approvalGranted = true) else ctx
                                t to executionManager.execute(t.toolId, resolvedArgsByTaskId.getValue(t.taskId), effCtx)
                            }
                        }.awaitAll()
                    }
                    for ((t, res) in results) {
                        touchedAll.addAll(res.touchedFiles)
                        if (res.isSuccess) {
                            outputs[t.taskId] = res.output
                            updateTaskInList(taskList, t.taskId) {
                                it.copy(status = ExecutionStatus.COMPLETED.name, outputText = res.output, errorMessage = null, updatedAt = System.currentTimeMillis())
                            }
                        } else {
                            updateTaskInList(taskList, t.taskId) {
                                it.copy(status = ExecutionStatus.FAILED.name, outputText = res.output, errorMessage = res.error ?: res.output.take(200), updatedAt = System.currentTimeMillis())
                            }
                        }
                    }
                    dao.upsertWorkflowTasks(taskList)
                    onTaskUpdate?.invoke(taskList.toList())
                } else {
                    for (t in ready) {
                        var attempt = t.retryCount
                        var finalResultStatus = ExecutionStatus.FAILED
                        while (true) {
                            updateTaskInList(taskList, t.taskId) {
                                it.copy(
                                    status = if (attempt > t.retryCount) ExecutionStatus.RETRYING.name else ExecutionStatus.RUNNING.name,
                                    retryCount = attempt,
                                    updatedAt = System.currentTimeMillis(),
                                )
                            }
                            dao.upsertWorkflowRun(run.copy(status = ExecutionStatus.RUNNING.name, currentStepId = t.taskId, updatedAt = System.currentTimeMillis()))
                            dao.upsertWorkflowTasks(taskList)
                            onTaskUpdate?.invoke(taskList.toList())

                            val effCtx = if (approvedTaskId == t.taskId) ctx.copy(approvalGranted = true) else ctx
                            val execRes = executionManager.execute(t.toolId, resolvedArgsByTaskId.getValue(t.taskId), effCtx)
                            touchedAll.addAll(execRes.touchedFiles)

                            if (execRes.status == ExecutionStatus.WAITING_FOR_APPROVAL) {
                                updateTaskInList(taskList, t.taskId) {
                                    it.copy(
                                        status = ExecutionStatus.WAITING_FOR_APPROVAL.name,
                                        outputText = execRes.output,
                                        errorMessage = execRes.requiresApprovalReason,
                                        updatedAt = System.currentTimeMillis(),
                                    )
                                }
                                dao.upsertWorkflowTasks(taskList)
                                dao.upsertWorkflowRun(
                                    run.copy(
                                        status = ExecutionStatus.WAITING_FOR_APPROVAL.name,
                                        currentStepId = t.taskId,
                                        errorSummary = execRes.requiresApprovalReason,
                                        updatedAt = System.currentTimeMillis(),
                                    ),
                                )
                                onTaskUpdate?.invoke(taskList.toList())
                                return WorkflowExecutionSummary(
                                    runId = runId,
                                    goal = run.goal,
                                    status = ExecutionStatus.WAITING_FOR_APPROVAL.name,
                                    completedTasks = taskList.count { it.status == ExecutionStatus.COMPLETED.name },
                                    totalTasks = taskList.size,
                                    outputsByTaskId = outputs,
                                    touchedFiles = touchedAll.toList(),
                                    waitingApprovalTaskId = t.taskId,
                                    waitingApprovalReason = execRes.requiresApprovalReason,
                                )
                            }

                            if (execRes.isSuccess) {
                                finalResultStatus = ExecutionStatus.COMPLETED
                                outputs[t.taskId] = execRes.output
                                updateTaskInList(taskList, t.taskId) {
                                    it.copy(
                                        status = ExecutionStatus.COMPLETED.name,
                                        outputText = execRes.output,
                                        errorMessage = null,
                                        retryCount = attempt,
                                        updatedAt = System.currentTimeMillis(),
                                    )
                                }
                                break
                            }

                            if (attempt < t.maxRetries) {
                                attempt++
                                delay(250L)
                            } else {
                                finalResultStatus = ExecutionStatus.FAILED
                                updateTaskInList(taskList, t.taskId) {
                                    it.copy(
                                        status = ExecutionStatus.FAILED.name,
                                        outputText = execRes.output,
                                        errorMessage = execRes.error ?: execRes.output.take(240),
                                        retryCount = attempt,
                                        updatedAt = System.currentTimeMillis(),
                                    )
                                }
                                break
                            }
                        }
                        dao.upsertWorkflowTasks(taskList)
                        onTaskUpdate?.invoke(taskList.toList())
                        if (finalResultStatus == ExecutionStatus.FAILED) {
                            // Continue loop so dependents get cleanly marked FAILED; non-dependent parallel tasks still can't be skipped silently
                        }
                    }
                }
            }

            val failedTasks = taskList.filter { it.status == ExecutionStatus.FAILED.name }
            val completedCount = taskList.count { it.status == ExecutionStatus.COMPLETED.name }
            val finalStatus = if (failedTasks.isEmpty() && completedCount == taskList.size) {
                ExecutionStatus.COMPLETED.name
            } else {
                ExecutionStatus.FAILED.name
            }
            val errSummary = failedTasks.firstOrNull()?.let { "${it.taskId}: ${it.errorMessage}" }
            dao.upsertWorkflowRun(
                run.copy(
                    status = finalStatus,
                    currentStepId = null,
                    errorSummary = errSummary,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
            return WorkflowExecutionSummary(
                runId = runId,
                goal = run.goal,
                status = finalStatus,
                completedTasks = completedCount,
                totalTasks = taskList.size,
                outputsByTaskId = outputs,
                touchedFiles = touchedAll.toList(),
                errorSummary = errSummary,
            )
        } catch (ce: CancellationException) {
            cancelWorkflow(runId)
            throw ce
        }
    }

    private fun updateTaskInList(
        list: MutableList<WorkflowTaskEntity>,
        taskId: String,
        transform: (WorkflowTaskEntity) -> WorkflowTaskEntity,
    ) {
        val idx = list.indexOfFirst { it.taskId == taskId }
        if (idx >= 0) list[idx] = transform(list[idx])
    }

    private fun parseDeps(rawJson: String): List<String> = runCatching {
        json.parseToJsonElement(rawJson).jsonArray.map { it.jsonPrimitive.content }
    }.getOrDefault(emptyList())

    private fun substituteOutputs(argsJson: String, outputs: Map<String, String>): String {
        val regex = Regex("""\{\{([A-Za-z0-9_\-]+)\.output\}\}""")
        return regex.replace(argsJson) { m ->
            val key = m.groupValues[1]
            val rawVal = outputs[key].orEmpty()
            // JSON-escape content safely when injected into JSON string parameters
            rawVal
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "")
                .take(4000)
        }
    }
}
