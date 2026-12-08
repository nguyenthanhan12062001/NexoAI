package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.db.ToolExecutionLogEntity
import com.example.data.db.WorkflowRunEntity
import com.example.data.db.WorkflowTaskEntity
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalNexoColors
import com.example.ui.theme.NexoDanger
import com.example.ui.theme.NexoMonoFont
import com.example.ui.theme.NexoSuccess
import com.example.ui.theme.NexoWarning
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class ActivityStatusFilter {
    ALL,
    RUNNING,
    COMPLETED,
    FAILED,
}

@Composable
fun AgentActivityCenterDialog(
    workflowRuns: List<WorkflowRunEntity>,
    toolLogs: List<ToolExecutionLogEntity>,
    onLoadWorkflowTasks: suspend (String) -> List<WorkflowTaskEntity>,
    onCancelWorkflow: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var statusFilter by remember { mutableStateOf(ActivityStatusFilter.ALL) }
    val dateFmt = remember { SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()) }

    val filteredRuns = remember(workflowRuns, statusFilter) {
        workflowRuns.filter { run ->
            when (statusFilter) {
                ActivityStatusFilter.ALL -> true
                ActivityStatusFilter.RUNNING -> run.status in setOf("RUNNING", "PENDING", "RETRYING", "WAITING_FOR_APPROVAL")
                ActivityStatusFilter.COMPLETED -> run.status == "COMPLETED"
                ActivityStatusFilter.FAILED -> run.status == "FAILED" || run.status == "CANCELLED"
            }
        }
    }

    val filteredLogs = remember(toolLogs, statusFilter) {
        toolLogs.filter { log ->
            when (statusFilter) {
                ActivityStatusFilter.ALL -> true
                ActivityStatusFilter.RUNNING -> log.status == "WAITING_FOR_APPROVAL"
                ActivityStatusFilter.COMPLETED -> log.status == "COMPLETED"
                ActivityStatusFilter.FAILED -> log.status == "FAILED" || log.status == "CANCELLED"
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BackHandler(onBack = onDismiss)
        Surface(
            color = colors.bg,
            modifier = Modifier
                .fillMaxSize()
                .testTag("agent_activity_center_dialog"),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AccountTree,
                        contentDescription = null,
                        tint = colors.accentSecondary,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = strings.agentActivityTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("agent_activity_close_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = strings.closeLabel,
                            tint = colors.textSecondary,
                        )
                    }
                }

                // Tabs
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) {
                    val tabs = listOf(
                        "${strings.agentActivityTabRuns} (${workflowRuns.size})",
                        "${strings.agentActivityTabLogs} (${toolLogs.size})",
                    )
                    tabs.forEachIndexed { idx, label ->
                        val active = selectedTab == idx
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .then(
                                    if (active) Modifier.background(colors.accentBrush)
                                    else Modifier
                                        .background(colors.surfaceElevated)
                                        .border(1.dp, colors.border, RoundedCornerShape(12.dp)),
                                )
                                .clickable { selectedTab = idx }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (active) Color.White else colors.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Status filter chips
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                ) {
                    ActivityStatusFilter.entries.forEach { f ->
                        val active = statusFilter == f
                        val label = when (f) {
                            ActivityStatusFilter.ALL -> strings.agentActivityAll
                            ActivityStatusFilter.RUNNING -> strings.agentActivityRunning
                            ActivityStatusFilter.COMPLETED -> strings.agentActivityCompleted
                            ActivityStatusFilter.FAILED -> strings.agentActivityFailed
                        }
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (active) colors.accentPrimary.copy(alpha = 0.2f)
                                    else colors.surfaceElevated,
                                )
                                .border(
                                    1.dp,
                                    if (active) colors.accentPrimary else colors.border,
                                    CircleShape,
                                )
                                .clickable { statusFilter = f }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (active) colors.accentSecondary else colors.textSecondary,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    if (selectedTab == 0) {
                        if (filteredRuns.isEmpty()) {
                            item {
                                Text(
                                    text = strings.agentActivityEmptyRuns,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.textSecondary,
                                    modifier = Modifier.padding(vertical = 24.dp),
                                )
                            }
                        } else {
                            items(filteredRuns, key = { it.runId }) { run ->
                                WorkflowRunActivityCard(
                                    run = run,
                                    dateFmt = dateFmt,
                                    onLoadWorkflowTasks = onLoadWorkflowTasks,
                                    onCancel = { onCancelWorkflow(run.runId) },
                                )
                            }
                        }
                    } else {
                        if (filteredLogs.isEmpty()) {
                            item {
                                Text(
                                    text = strings.agentActivityEmptyLogs,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.textSecondary,
                                    modifier = Modifier.padding(vertical = 24.dp),
                                )
                            }
                        } else {
                            items(filteredLogs, key = { it.executionId }) { log ->
                                ToolExecutionLogActivityCard(log = log, dateFmt = dateFmt)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkflowRunActivityCard(
    run: WorkflowRunEntity,
    dateFmt: SimpleDateFormat,
    onLoadWorkflowTasks: suspend (String) -> List<WorkflowTaskEntity>,
    onCancel: () -> Unit,
) {
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current
    var expanded by remember(run.runId) { mutableStateOf(false) }
    var tasks by remember(run.runId) { mutableStateOf<List<WorkflowTaskEntity>>(emptyList()) }
    var loadingTasks by remember(run.runId) { mutableStateOf(false) }

    LaunchedEffect(expanded, run.updatedAt) {
        if (expanded) {
            loadingTasks = true
            tasks = onLoadWorkflowTasks(run.runId)
            loadingTasks = false
        }
    }

    val statusColor = when (run.status) {
        "COMPLETED" -> NexoSuccess
        "FAILED", "CANCELLED" -> NexoDanger
        "WAITING_FOR_APPROVAL", "RETRYING" -> NexoWarning
        else -> colors.accentSecondary
    }
    val canCancel = run.status in setOf("PENDING", "RUNNING", "RETRYING", "WAITING_FOR_APPROVAL")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(tween(200))
            .clip(RoundedCornerShape(16.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(16.dp))
            .clickable { expanded = !expanded }
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = run.goal,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = dateFmt.format(Date(run.updatedAt)),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = run.status,
                style = MaterialTheme.typography.labelSmall,
                color = statusColor,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(statusColor.copy(alpha = 0.14f))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(18.dp),
            )
        }

        if (!run.errorSummary.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = run.errorSummary,
                style = MaterialTheme.typography.bodySmall,
                color = NexoDanger,
                maxLines = if (expanded) 8 else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (canCancel) {
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onCancel) {
                Text(strings.toolCancelWorkflowLabel, color = NexoDanger)
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 10.dp),
            ) {
                if (loadingTasks && tasks.isEmpty()) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                        color = colors.accentSecondary,
                    )
                } else {
                    tasks.forEach { task ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.surfaceElevated)
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                        ) {
                            when (task.status) {
                                "COMPLETED" -> Icon(Icons.Rounded.CheckCircle, null, tint = NexoSuccess, modifier = Modifier.size(15.dp))
                                "FAILED" -> Icon(Icons.Rounded.ErrorOutline, null, tint = NexoDanger, modifier = Modifier.size(15.dp))
                                "CANCELLED" -> Icon(Icons.Rounded.Cancel, null, tint = NexoDanger, modifier = Modifier.size(15.dp))
                                "RUNNING", "RETRYING" -> Icon(Icons.Rounded.HourglassTop, null, tint = colors.accentSecondary, modifier = Modifier.size(15.dp))
                                else -> Icon(Icons.Rounded.RadioButtonUnchecked, null, tint = colors.textSecondary, modifier = Modifier.size(15.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${task.orderIndex + 1}. ${task.title}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.textPrimary,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = task.toolId + if (task.retryCount > 0) " • retry ${task.retryCount}" else "",
                                    fontFamily = NexoMonoFont,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textSecondary,
                                )
                                if (!task.errorMessage.isNullOrBlank()) {
                                    Text(
                                        text = task.errorMessage,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NexoDanger,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolExecutionLogActivityCard(
    log: ToolExecutionLogEntity,
    dateFmt: SimpleDateFormat,
) {
    val colors = LocalNexoColors.current
    var expanded by remember(log.executionId) { mutableStateOf(false) }
    val statusColor = when (log.status) {
        "COMPLETED" -> NexoSuccess
        "FAILED", "CANCELLED" -> NexoDanger
        else -> NexoWarning
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(tween(180))
            .clip(RoundedCornerShape(14.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(14.dp))
            .clickable { expanded = !expanded }
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Terminal,
                contentDescription = null,
                tint = colors.accentSecondary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = log.toolId,
                    fontFamily = NexoMonoFont,
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${log.category} • ${dateFmt.format(Date(log.createdAt))}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.surfaceElevated)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Icon(Icons.Rounded.Schedule, null, tint = colors.textSecondary, modifier = Modifier.size(11.dp))
                Spacer(Modifier.width(3.dp))
                Text(
                    text = "${log.durationMs} ms",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = log.status,
                style = MaterialTheme.typography.labelSmall,
                color = statusColor,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(statusColor.copy(alpha = 0.14f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }

        if (log.inputSummary.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = log.inputSummary,
                fontFamily = NexoMonoFont,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                maxLines = if (expanded) 8 else 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 6.dp),
            ) {
                if (log.outputSummary.isNotBlank()) {
                    Text(
                        text = log.outputSummary,
                        fontFamily = NexoMonoFont,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textPrimary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.bg.copy(alpha = 0.65f))
                            .padding(8.dp),
                    )
                }
                if (!log.errorMessage.isNullOrBlank()) {
                    Text(
                        text = log.errorMessage,
                        fontFamily = NexoMonoFont,
                        style = MaterialTheme.typography.bodySmall,
                        color = NexoDanger,
                    )
                }
            }
        }
    }
}
