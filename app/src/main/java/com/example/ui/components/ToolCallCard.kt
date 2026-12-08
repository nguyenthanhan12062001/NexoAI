package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.agent.TaskPlanItem
import com.example.agent.ToolStepProgress
import com.example.agent.ToolStepStatus
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalChatTypography
import com.example.ui.theme.LocalNexoColors
import com.example.ui.theme.NexoDanger
import com.example.ui.theme.NexoMonoFont
import com.example.ui.theme.NexoSuccess

private fun formatDurationCompact(ms: Long): String = when {
    ms < 1000L -> "${ms} ms"
    else -> String.format(java.util.Locale.US, "%.1f s", ms / 1000.0)
}

@Composable
fun ThinkingBlock(
    thinkingText: String,
    isLive: Boolean = false,
    modifier: Modifier = Modifier,
) {
    if (thinkingText.isBlank()) return
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .then(if (expanded) Modifier.fillMaxWidth() else Modifier.wrapContentWidth())
            .animateContentSize(tween(220))
            .clip(RoundedCornerShape(14.dp))
            .background(colors.card)
            .border(1.dp, colors.border.copy(alpha = 0.85f), RoundedCornerShape(14.dp))
            .clickable { expanded = !expanded }
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = if (expanded) Modifier.fillMaxWidth() else Modifier.wrapContentWidth(),
        ) {
            Icon(
                imageVector = Icons.Rounded.Psychology,
                contentDescription = strings.thinkingDone,
                tint = colors.accentSecondary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (isLive) strings.thinkingLive else strings.thinkingDone,
                style = MaterialTheme.typography.labelMedium,
                color = colors.textSecondary,
                fontWeight = FontWeight.Medium,
                modifier = if (expanded) Modifier.weight(1f) else Modifier,
            )
            if (isLive) {
                Spacer(Modifier.width(6.dp))
                CircularProgressIndicator(
                    strokeWidth = 1.8.dp,
                    modifier = Modifier.size(12.dp),
                    color = colors.accentSecondary,
                )
            }
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(17.dp),
            )
        }
        AnimatedVisibility(visible = expanded) {
            val chatTypo = LocalChatTypography.current
            Text(
                text = thinkingText,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = chatTypo.fontFamily,
                    fontSize = (12.5f * chatTypo.fontScale).sp,
                    lineHeight = (18f * chatTypo.fontScale).sp,
                ),
                color = colors.textSecondary,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveToolTimelineCard(
    steps: List<ToolStepProgress>,
    onOpenFileByName: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (steps.isEmpty()) return
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current
    val doneCount = steps.count { it.status == ToolStepStatus.DONE }
    val errorCount = steps.count { it.status == ToolStepStatus.ERROR }
    val allFinished = steps.none { it.status == ToolStepStatus.RUNNING }
    val progress = ((doneCount + errorCount).toFloat() / steps.size.coerceAtLeast(1)).coerceIn(0f, 1f)
    val allTouchedFiles = remember(steps) { steps.flatMap { it.touchedFiles }.distinct() }

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(tween(220))
            .clip(RoundedCornerShape(16.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(16.dp))
            .padding(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(colors.accentPrimary.copy(alpha = 0.14f)),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Build,
                    contentDescription = null,
                    tint = colors.accentSecondary,
                    modifier = Modifier.size(15.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = strings.runningStepsTitle(steps.size),
                style = MaterialTheme.typography.labelLarge,
                color = colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${doneCount + errorCount}/${steps.size}",
                style = MaterialTheme.typography.labelSmall,
                color = if (errorCount > 0) NexoDanger else if (allFinished) NexoSuccess else colors.accentSecondary,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(
                        (if (errorCount > 0) NexoDanger else if (allFinished) NexoSuccess else colors.accentPrimary)
                            .copy(alpha = 0.14f),
                    )
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }

        LinearProgressIndicator(
            progress = { progress },
            color = if (errorCount > 0) NexoDanger else if (allFinished) NexoSuccess else colors.accentSecondary,
            trackColor = colors.surfaceElevated,
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape),
        )

        steps.forEach { step ->
            var stepExpanded by remember(step.id) { mutableStateOf(false) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(tween(180))
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceElevated.copy(alpha = 0.6f))
                    .clickable(enabled = step.detail.isNotBlank()) { stepExpanded = !stepExpanded }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    when (step.status) {
                        ToolStepStatus.RUNNING -> CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp),
                            color = colors.accentSecondary,
                        )
                        ToolStepStatus.DONE -> Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Done",
                            tint = NexoSuccess,
                            modifier = Modifier.size(16.dp),
                        )
                        ToolStepStatus.ERROR -> Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = "Error",
                            tint = NexoDanger,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = step.humanTitle,
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Text(
                                text = step.toolName,
                                fontFamily = NexoMonoFont,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.accentSecondary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(colors.accentPrimary.copy(alpha = 0.14f))
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                        if (step.command.isNotBlank()) {
                            Text(
                                text = step.command,
                                fontFamily = NexoMonoFont,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    step.durationMs?.let { dur ->
                        Spacer(Modifier.width(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(colors.bg.copy(alpha = 0.55f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(11.dp),
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = formatDurationCompact(dur),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textSecondary,
                            )
                        }
                    }

                    if (step.detail.isNotBlank()) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = if (stepExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (stepExpanded) strings.collapseOutputLabel else strings.expandOutputLabel,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }

                AnimatedVisibility(visible = stepExpanded && step.detail.isNotBlank()) {
                    Text(
                        text = step.detail,
                        fontFamily = NexoMonoFont,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.bg.copy(alpha = 0.65f))
                            .padding(8.dp),
                    )
                }

                if (step.touchedFiles.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        step.touchedFiles.forEach { fileName ->
                            AssistChip(
                                onClick = { onOpenFileByName(fileName) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Description,
                                        contentDescription = null,
                                        tint = colors.accentSecondary,
                                        modifier = Modifier.size(15.dp),
                                    )
                                },
                                label = {
                                    Text(
                                        text = "${strings.openFilePrefix} $fileName",
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }

        if (allFinished && allTouchedFiles.isNotEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(NexoSuccess.copy(alpha = 0.1f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = NexoSuccess,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = strings.toolSummaryCompletedFormat(allTouchedFiles.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = NexoSuccess,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OfficeCliToolCard(
    command: String,
    humanTitle: String? = null,
    output: String?,
    isRunning: Boolean,
    onOpenFileByName: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current
    var expanded by remember { mutableStateOf(false) }
    val isError = output?.startsWith("Error:") == true || output?.contains("[stderr]") == true || output?.contains("[error]") == true

    val touchedFiles = remember(output) {
        val marker = "[files_touched] "
        val line = output?.lines()?.firstOrNull { it.startsWith(marker) } ?: return@remember emptyList()
        line.removePrefix(marker).split(",").map { it.trim() }.filter { it.isNotEmpty() }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(tween(200))
            .clip(RoundedCornerShape(14.dp))
            .background(colors.card)
            .border(1.dp, colors.border.copy(alpha = 0.85f), RoundedCornerShape(14.dp))
            .clickable { if (output != null) expanded = !expanded }
            .padding(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                imageVector = Icons.Rounded.Terminal,
                contentDescription = "Tool",
                tint = colors.accentSecondary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                if (!humanTitle.isNullOrBlank()) {
                    Text(
                        text = humanTitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = command,
                    fontFamily = NexoMonoFont,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (humanTitle.isNullOrBlank()) colors.textPrimary else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            when {
                isRunning -> CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp),
                    color = colors.accentSecondary,
                )
                isError -> Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = "Error",
                    tint = NexoDanger,
                    modifier = Modifier.size(18.dp),
                )
                else -> Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Done",
                    tint = NexoSuccess,
                    modifier = Modifier.size(18.dp),
                )
            }
            if (output != null) {
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) strings.collapseOutputLabel else strings.expandOutputLabel,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        if (touchedFiles.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                touchedFiles.forEach { fileName ->
                    AssistChip(
                        onClick = { onOpenFileByName(fileName) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Description,
                                contentDescription = null,
                                tint = colors.accentSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = {
                            Text(
                                text = "${strings.openFilePrefix} $fileName",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        },
                    )
                }
            }
        }

        AnimatedVisibility(visible = expanded && !output.isNullOrBlank()) {
            Text(
                text = output.orEmpty().take(3500),
                fontFamily = NexoMonoFont,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.bg.copy(alpha = 0.7f))
                    .padding(8.dp),
            )
        }
    }
}

@Composable
fun TaskPlanCard(
    goal: String,
    tasks: List<TaskPlanItem>,
    modifier: Modifier = Modifier,
) {
    if (tasks.isEmpty()) return
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current
    val doneCount = tasks.count { it.status.equals("done", true) }
    val progress = (doneCount.toFloat() / tasks.size.coerceAtLeast(1)).coerceIn(0f, 1f)

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(tween(200))
            .clip(RoundedCornerShape(16.dp))
            .background(colors.card)
            .border(1.dp, colors.accentPrimary.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .padding(12.dp)
            .testTag("task_plan_card"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                imageVector = Icons.Rounded.Checklist,
                contentDescription = strings.taskPlanTitle,
                tint = colors.accentSecondary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = goal.ifBlank { strings.taskPlanTitle },
                style = MaterialTheme.typography.labelLarge,
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "$doneCount/${tasks.size}",
                style = MaterialTheme.typography.labelSmall,
                color = if (doneCount == tasks.size) NexoSuccess else colors.accentSecondary,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(
                        if (doneCount == tasks.size) NexoSuccess.copy(alpha = 0.14f)
                        else colors.accentPrimary.copy(alpha = 0.14f),
                    )
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }

        LinearProgressIndicator(
            progress = { progress },
            color = if (doneCount == tasks.size) NexoSuccess else colors.accentSecondary,
            trackColor = colors.surfaceElevated,
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape),
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            tasks.forEach { item ->
                val isDone = item.status.equals("done", true)
                val isRunning = item.status.equals("in_progress", true)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isRunning) colors.accentPrimary.copy(alpha = 0.10f)
                            else colors.surfaceElevated.copy(alpha = 0.55f),
                        )
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                ) {
                    when {
                        isDone -> Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Done",
                            tint = NexoSuccess,
                            modifier = Modifier.size(16.dp),
                        )
                        isRunning -> CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = colors.accentSecondary,
                            modifier = Modifier.size(15.dp),
                        )
                        else -> Icon(
                            imageVector = Icons.Rounded.RadioButtonUnchecked,
                            contentDescription = "Pending",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isDone) colors.textSecondary else colors.textPrimary,
                        fontWeight = if (isRunning) FontWeight.SemiBold else FontWeight.Normal,
                        textDecoration = if (isDone) TextDecoration.LineThrough else null,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
