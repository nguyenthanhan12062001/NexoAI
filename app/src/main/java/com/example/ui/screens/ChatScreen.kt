package com.example.ui.screens

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Workspaces
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.agent.AgentEngine
import com.example.agent.StreamingTurnState
import com.example.agent.TaskPlanPayload
import com.example.data.ChatBackgroundPreset
import com.example.data.db.ChatMessageEntity
import com.example.data.db.ChatSessionEntity
import com.example.data.db.DocumentEntity
import com.example.data.db.WorkspaceEntity
import com.example.llm.ToolCallData
import com.example.ui.components.LiveToolTimelineCard
import com.example.ui.components.MarkdownText
import com.example.ui.components.NexoLogoIcon
import com.example.ui.components.OfficeCliToolCard
import com.example.ui.components.TaskPlanCard
import com.example.ui.components.ThinkingBlock
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalChatTypography
import com.example.ui.theme.LocalNexoColors
import com.example.ui.theme.NexoDanger
import com.example.ui.theme.NexoSuccess
import com.example.ui.viewmodel.ChatScrollState
import com.example.ui.viewmodel.QueuedPrompt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(
    workspace: WorkspaceEntity?,
    activeWorkspacePath: String = "",
    sessions: List<ChatSessionEntity>,
    activeSession: ChatSessionEntity?,
    messages: List<ChatMessageEntity>,
    attachedDocs: List<DocumentEntity>,
    activeModelId: String,
    isFastMode: Boolean,
    isImeVisible: Boolean,
    streamState: StreamingTurnState,
    bottomNavInsetPadding: PaddingValues,
    chatBackgroundPreset: ChatBackgroundPreset = ChatBackgroundPreset.DEFAULT,
    chatBackgroundImagePath: String = "",
    chatBackgroundOpacity: Float = 0.42f,
    queuedMessages: List<QueuedPrompt> = emptyList(),
    pendingComposerText: String? = null,
    onConsumePendingComposerText: () -> Unit = {},
    onSelectSession: (String) -> Unit,
    onNewChat: () -> Unit,
    onDeleteSession: (String) -> Unit,
    onSendMessage: (String) -> Unit,
    onEditAndResend: (ChatMessageEntity, String) -> Unit = { _, _ -> },
    onRegenerateMessage: (ChatMessageEntity) -> Unit = {},
    onStopGeneration: () -> Unit,
    onRemoveQueued: (String) -> Unit = {},
    onPromoteQueued: (String) -> Unit = {},
    onClearQueue: () -> Unit = {},
    onSendNextQueuedNow: () -> Unit = {},
    onAttachUris: (List<Uri>) -> Unit,
    onToggleAttachDoc: (String) -> Unit,
    onToggleFastMode: (Boolean) -> Unit,
    onOpenWorkspaceSheet: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenFileByName: (String) -> Unit,
    onOpenDocumentsTab: () -> Unit,
    onExportMessageDoc: (String, String) -> Unit = { _, _ -> },
    activeSkillsPluginsCount: Int = 0,
    onOpenSkillsPlugins: () -> Unit = {},
    onOpenScanPdf: () -> Unit = {},
    hasActiveAgentActivity: Boolean = false,
    onOpenAgentActivity: () -> Unit = {},
    onGetSavedScrollState: (String) -> ChatScrollState? = { null },
    onSaveScrollState: (String, Int, Int, Boolean) -> Unit = { _, _, _, _ -> },
    onDrawerOpenChanged: (Boolean) -> Unit = {},
    onModelPillPositioned: (Rect) -> Unit = {},
    onWorkspaceChipPositioned: (Rect) -> Unit = {},
) {
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current
    val chatTypo = LocalChatTypography.current
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var inputText by rememberSaveable { mutableStateOf("") }
    var showExpandedEditor by rememberSaveable { mutableStateOf(false) }
    var editingMessage by remember { mutableStateOf<ChatMessageEntity?>(null) }
    val sessionKey = activeSession?.id ?: "__new__"
    val listState = remember(sessionKey) {
        val saved = onGetSavedScrollState(sessionKey)
        if (saved != null && !saved.wasAtBottom) {
            LazyListState(saved.index.coerceAtLeast(0), saved.offset.coerceAtLeast(0))
        } else {
            LazyListState((messages.size - 1).coerceAtLeast(0), 0)
        }
    }
    var restoredForSession by remember(sessionKey) { mutableStateOf(false) }
    val json = remember { Json { ignoreUnknownKeys = true } }

    LaunchedEffect(pendingComposerText) {
        if (!pendingComposerText.isNullOrBlank()) {
            editingMessage = null
            inputText = pendingComposerText
            onConsumePendingComposerText()
        }
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotBlank()) {
                inputText = if (inputText.isBlank()) spoken else "${inputText.trimEnd()} $spoken"
            }
        }
    }

    val attachFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) onAttachUris(uris)
    }

    // Notify MainActivity when drawer opens/closes so FloatingPillNav hides cleanly
    LaunchedEffect(drawerState.currentValue, drawerState.targetValue) {
        onDrawerOpenChanged(drawerState.isOpen || drawerState.targetValue == DrawerValue.Open)
    }

    // Track if user is near bottom — NEVER steal scroll if user swipes up to read thinking/chat
    val isNearBottom by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            if (total <= 1) true
            else !listState.canScrollForward || (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= total - 1
        }
    }

    // Restore saved scroll position (or snap to bottom on first open) across tab/settings switches
    LaunchedEffect(sessionKey, messages.size, streamState.isRunning) {
        if (!restoredForSession && (messages.isNotEmpty() || streamState.isRunning)) {
            val saved = onGetSavedScrollState(sessionKey)
            val lastIdx = (messages.size + if (streamState.isRunning) 1 else 0) - 1
            if (saved != null && !saved.wasAtBottom) {
                val safeIdx = saved.index.coerceIn(0, lastIdx.coerceAtLeast(0))
                runCatching { listState.scrollToItem(safeIdx, saved.offset.coerceAtLeast(0)) }
            } else if (lastIdx >= 0) {
                runCatching { listState.scrollToItem(lastIdx) }
            }
            restoredForSession = true
        }
    }

    // Continuously persist scroll offset so leaving & returning keeps exact position
    LaunchedEffect(sessionKey, listState, restoredForSession) {
        if (!restoredForSession) return@LaunchedEffect
        snapshotFlow {
            Triple(
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
                isNearBottom,
            )
        }
            .distinctUntilChanged()
            .collect { (idx, off, atBottom) ->
                onSaveScrollState(sessionKey, idx, off, atBottom)
            }
    }

    DisposableEffect(sessionKey, listState) {
        onDispose {
            if (restoredForSession || listState.layoutInfo.totalItemsCount > 0) {
                onSaveScrollState(
                    sessionKey,
                    listState.firstVisibleItemIndex,
                    listState.firstVisibleItemScrollOffset,
                    isNearBottom,
                )
            }
        }
    }

    LaunchedEffect(
        messages.size,
        streamState.liveContent.length,
        streamState.liveThinking.length,
        streamState.toolSteps.size,
    ) {
        if (!restoredForSession) return@LaunchedEffect
        val targetIndex = (messages.size + if (streamState.isRunning) 1 else 0) - 1
        if (targetIndex >= 0 && isNearBottom) {
            runCatching { listState.scrollToItem(targetIndex) }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = colors.surface,
                drawerContentColor = colors.textPrimary,
                modifier = Modifier.widthIn(max = 310.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        NexoLogoIcon(size = 34.dp)
                        Text(
                            text = "NexoAI",
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.textPrimary,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    // Workspace switcher card inside drawer
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.surfaceElevated)
                            .border(1.dp, colors.border, RoundedCornerShape(14.dp))
                            .clickable {
                                scope.launch { drawerState.close() }
                                onOpenWorkspaceSheet()
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Workspaces,
                            contentDescription = strings.workspaceLabel,
                            tint = colors.accentSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.workspaceLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textSecondary,
                            )
                            Text(
                                text = workspace?.name ?: strings.defaultWorkspaceName,
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (activeWorkspacePath.isNotBlank()) {
                                Text(
                                    text = activeWorkspacePath,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = colors.textSecondary,
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            onNewChat()
                            scope.launch { drawerState.close() }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("drawer_new_chat_button"),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(strings.newChat)
                    }

                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = colors.border)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = strings.chatHistory,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textSecondary,
                    )
                    Spacer(Modifier.height(8.dp))

                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        itemsIndexed(sessions, key = { _, s -> s.id }) { _, session ->
                            val selected = session.id == activeSession?.id
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) colors.surfaceElevated else Color.Transparent)
                                    .clickable {
                                        onSelectSession(session.id)
                                        scope.launch { drawerState.close() }
                                    }
                                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            ) {
                                Text(
                                    text = session.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (selected) colors.textPrimary else colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { onDeleteSession(session.id) },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = strings.menuDelete,
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(17.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.bg)
                .padding(bottom = if (isImeVisible) 0.dp else bottomNavInsetPadding.calculateBottomPadding())
                .imePadding(),
        ) {
            // Streamlined Top Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                IconButton(
                    onClick = { scope.launch { drawerState.open() } },
                    modifier = Modifier.testTag("chat_menu_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Menu,
                        contentDescription = strings.chatHistory,
                        tint = colors.textPrimary,
                    )
                }

                NexoLogoIcon(size = 28.dp)
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = activeSession?.title?.takeIf { it.isNotBlank() } ?: "NexoAI",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .onGloballyPositioned { onModelPillPositioned(it.boundsInRoot()) }
                            .clip(CircleShape)
                            .clickable(onClick = onOpenModelPicker)
                            .padding(vertical = 1.dp)
                            .testTag("model_selector_pill"),
                    ) {
                        Text(
                            text = activeModelId.substringAfterLast("/"),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.accentSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = strings.defaultModel,
                            tint = colors.accentSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }

                Box(contentAlignment = Alignment.TopEnd) {
                    IconButton(
                        onClick = onOpenAgentActivity,
                        modifier = Modifier.testTag("chat_agent_activity_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AccountTree,
                            contentDescription = strings.agentActivityTitle,
                            tint = if (streamState.isRunning || hasActiveAgentActivity) colors.accentSecondary else colors.textSecondary,
                        )
                    }
                    if (streamState.isRunning || hasActiveAgentActivity) {
                        Box(
                            modifier = Modifier
                                .padding(top = 10.dp, end = 10.dp)
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(NexoSuccess),
                        )
                    }
                }

                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("chat_settings_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = strings.settingsTitle,
                        tint = colors.textSecondary,
                    )
                }
            }

            // Active workspace + Fast/Deep mode + attached docs strip
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .onGloballyPositioned { onWorkspaceChipPositioned(it.boundsInRoot()) }
                        .clip(CircleShape)
                        .background(colors.surface)
                        .border(1.dp, colors.border, CircleShape)
                        .clickable(onClick = onOpenWorkspaceSheet)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .testTag("chat_workspace_chip"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Workspaces,
                        contentDescription = null,
                        tint = colors.accentSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    val chipText = if (workspace != null && workspace.folderPath.isNotBlank()) {
                        "${workspace.name} • ${workspace.folderPath}"
                    } else {
                        workspace?.name ?: strings.workspaceLabel
                    }
                    Text(
                        text = chipText,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 220.dp),
                    )
                }

                // Fast Mode / Deep Mode pill toggle
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (isFastMode) colors.accentSecondary.copy(alpha = 0.16f)
                            else colors.surface,
                        )
                        .border(
                            1.dp,
                            if (isFastMode) colors.accentSecondary.copy(alpha = 0.55f) else colors.border,
                            CircleShape,
                        )
                        .clickable { onToggleFastMode(!isFastMode) }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .testTag("chat_fast_mode_chip"),
                ) {
                    Icon(
                        imageVector = if (isFastMode) Icons.Rounded.Bolt else Icons.Rounded.Psychology,
                        contentDescription = null,
                        tint = if (isFastMode) colors.accentSecondary else colors.textSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (isFastMode) strings.fastModeLabel else strings.deepModeLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textPrimary,
                    )
                }

                // Skills & Plugins pill
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (activeSkillsPluginsCount > 0) colors.accentPrimary.copy(alpha = 0.14f)
                            else colors.surface,
                        )
                        .border(
                            1.dp,
                            if (activeSkillsPluginsCount > 0) colors.accentPrimary.copy(alpha = 0.45f) else colors.border,
                            CircleShape,
                        )
                        .clickable(onClick = onOpenSkillsPlugins)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .testTag("chat_skills_chip"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Extension,
                        contentDescription = strings.skillsPluginsTitle,
                        tint = colors.accentSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "${strings.skillsTabLabel} ($activeSkillsPluginsCount)",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textPrimary,
                    )
                }

                // Scan Images -> PDF quick chip
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.surface)
                        .border(1.dp, colors.border, CircleShape)
                        .clickable(onClick = onOpenScanPdf)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .testTag("chat_scan_pdf_chip"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DocumentScanner,
                        contentDescription = strings.scanPdfTitle,
                        tint = colors.accentSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = strings.scanPdfAction,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textPrimary,
                    )
                }

                attachedDocs.forEach { doc ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.accentPrimary.copy(alpha = 0.16f))
                            .border(1.dp, colors.accentPrimary.copy(alpha = 0.45f), CircleShape)
                            .clickable { onOpenFileByName(doc.fileName) }
                            .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Description,
                            contentDescription = null,
                            tint = colors.accentSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = doc.fileName,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 150.dp),
                        )
                        IconButton(
                            onClick = { onToggleAttachDoc(doc.id) },
                            modifier = Modifier.size(22.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = strings.menuDelete,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                }
            }

            if (!streamState.failoverBanner.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.accentPrimary.copy(alpha = 0.14f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SwapHoriz,
                        contentDescription = null,
                        tint = colors.accentSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = streamState.failoverBanner,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textPrimary,
                    )
                }
            }

            // Main Transcript or Empty Greeting State
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                ChatWallpaperLayer(
                    preset = chatBackgroundPreset,
                    imagePath = chatBackgroundImagePath,
                    opacity = chatBackgroundOpacity,
                )
                if (messages.isEmpty() && !streamState.isRunning) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.widthIn(max = 520.dp),
                        ) {
                            NexoLogoIcon(size = 76.dp)
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = strings.chatGreetingTitle,
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.textPrimary,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = strings.chatGreetingSubtitle,
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.textSecondary,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(22.dp))
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            SuggestionChipButton(
                                icon = Icons.Rounded.Lightbulb,
                                label = strings.chipSummarize,
                                onClick = {
                                    if (attachedDocs.isNotEmpty()) {
                                        onSendMessage("Hãy đọc và tóm tắt chi tiết các tài liệu đang đính kèm.")
                                    } else {
                                        onSendMessage("Hãy kiểm tra danh sách tài liệu trong workspace và tóm tắt tài liệu gần nhất.")
                                    }
                                },
                            )
                            SuggestionChipButton(
                                icon = Icons.Rounded.BarChart,
                                label = strings.chipAnalyze,
                                onClick = {
                                    onSendMessage("Phân tích số liệu, các điểm quan trọng và đưa ra nhận xét từ tài liệu trong workspace.")
                                },
                            )
                            SuggestionChipButton(
                                icon = Icons.Rounded.EditNote,
                                label = strings.chipDraftDoc,
                                onClick = {
                                    onSendMessage("Soạn thảo một báo cáo tổng hợp chuyên nghiệp và xuất thành file DOCX trong workspace.")
                                },
                            )
                            SuggestionChipButton(
                                icon = Icons.Rounded.DocumentScanner,
                                label = strings.scanPdfAction,
                                onClick = onOpenScanPdf,
                            )
                            SuggestionChipButton(
                                icon = Icons.Rounded.MoreHoriz,
                                label = strings.chipPickDocs,
                                onClick = onOpenDocumentsTab,
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(messages, key = { _, m -> m.id }) { idx, msg ->
                            when (msg.role) {
                                "user" -> {
                                    val isLongMessage = remember(msg.id, msg.content) {
                                        msg.content.length > 260 || msg.content.count { it == '\n' } >= 5
                                    }
                                    var isUserExpanded by rememberSaveable(msg.id) { mutableStateOf(false) }
                                    var hasTextOverflow by remember(msg.id) { mutableStateOf(false) }

                                    Column(
                                        horizontalAlignment = Alignment.End,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .widthIn(max = 310.dp)
                                                .animateContentSize()
                                                .clip(RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp))
                                                .background(colors.accentBrush)
                                                .padding(horizontal = 15.dp, vertical = 11.dp),
                                        ) {
                                            Text(
                                                text = msg.content,
                                                maxLines = if (isUserExpanded) Int.MAX_VALUE else 5,
                                                overflow = TextOverflow.Ellipsis,
                                                onTextLayout = { res ->
                                                    if (!isUserExpanded) hasTextOverflow = res.hasVisualOverflow
                                                },
                                                style = MaterialTheme.typography.bodyLarge.copy(
                                                    fontFamily = chatTypo.fontFamily,
                                                    fontSize = (15.5f * chatTypo.fontScale).sp,
                                                    lineHeight = (22.5f * chatTypo.fontScale).sp,
                                                ),
                                                color = Color.White,
                                            )
                                            if (isLongMessage || hasTextOverflow || isUserExpanded) {
                                                Spacer(Modifier.height(7.dp))
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier
                                                        .align(Alignment.End)
                                                        .clip(CircleShape)
                                                        .background(Color.White.copy(alpha = 0.2f))
                                                        .clickable { isUserExpanded = !isUserExpanded }
                                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                                        .testTag("user_msg_toggle_${msg.id}"),
                                                ) {
                                                    Icon(
                                                        imageVector = if (isUserExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                                        contentDescription = if (isUserExpanded) strings.showLessLabel else strings.showMoreLabel,
                                                        tint = Color.White,
                                                        modifier = Modifier.size(14.dp),
                                                    )
                                                    Spacer(Modifier.width(4.dp))
                                                    Text(
                                                        text = if (isUserExpanded) strings.showLessLabel else strings.showMoreLabel,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = Color.White,
                                                        fontWeight = FontWeight.SemiBold,
                                                    )
                                                }
                                            }
                                        }
                                        if (!streamState.isRunning) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier
                                                    .padding(top = 3.dp)
                                                    .clip(CircleShape)
                                                    .clickable {
                                                        editingMessage = msg
                                                        inputText = msg.content
                                                    }
                                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Edit,
                                                    contentDescription = strings.editPromptLabel,
                                                    tint = colors.textSecondary,
                                                    modifier = Modifier.size(13.dp),
                                                )
                                                Spacer(Modifier.width(4.dp))
                                                Text(
                                                    text = strings.editPromptLabel,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = colors.textSecondary,
                                                )
                                            }
                                        }
                                    }
                                }
                                "assistant" -> {
                                    val toolCalls = remember(msg.toolCallsJson) {
                                        if (msg.toolCallsJson.isNullOrBlank()) emptyList()
                                        else runCatching { json.decodeFromString<List<ToolCallData>>(msg.toolCallsJson) }
                                            .getOrDefault(emptyList())
                                    }
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            if (!msg.modelId.isNullOrBlank()) {
                                                Text(
                                                    text = msg.modelId.substringAfterLast("/"),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = colors.accentSecondary,
                                                )
                                            }
                                            if (msg.cachedTokens > 0) {
                                                Box(
                                                    modifier = Modifier
                                                        .clip(CircleShape)
                                                        .background(NexoSuccess.copy(alpha = 0.16f))
                                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                                ) {
                                                    Text(
                                                        text = strings.cacheHitFormat(msg.cachedTokens),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = NexoSuccess,
                                                        fontWeight = FontWeight.SemiBold,
                                                    )
                                                }
                                            }
                                        }
                                        if (!msg.thinking.isNullOrBlank()) {
                                            ThinkingBlock(thinkingText = msg.thinking)
                                        }
                                        if (msg.content.isNotBlank()) {
                                            Surface(
                                                shape = RoundedCornerShape(18.dp),
                                                color = if (msg.isError) NexoDanger.copy(alpha = 0.12f) else colors.card,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .border(
                                                        1.dp,
                                                        if (msg.isError) NexoDanger.copy(alpha = 0.5f) else colors.border.copy(alpha = 0.65f),
                                                        RoundedCornerShape(18.dp),
                                                    ),
                                            ) {
                                                Column(modifier = Modifier.padding(14.dp)) {
                                                    MarkdownText(
                                                        markdown = msg.content,
                                                        onCitationClick = onOpenFileByName,
                                                    )
                                                    if (msg.isError) {
                                                        Spacer(Modifier.height(10.dp))
                                                        OutlinedButton(onClick = onOpenModelPicker) {
                                                            Icon(Icons.Rounded.SwapHoriz, contentDescription = null)
                                                            Spacer(Modifier.width(6.dp))
                                                            Text(strings.switchModelRetry)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        if (!streamState.isRunning && msg.content.isNotBlank()) {
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                MessageQuickActionPill(
                                                    icon = Icons.Rounded.ContentCopy,
                                                    label = strings.copyPlainTextLabel,
                                                    tint = colors.textSecondary,
                                                    modifier = Modifier.testTag("msg_copy_plain_${msg.id}"),
                                                    onClick = {
                                                        clipboard.setText(AnnotatedString(stripMarkdownForPlainCopy(msg.content)))
                                                        Toast.makeText(context, strings.copiedToast, Toast.LENGTH_SHORT).show()
                                                    },
                                                )
                                                MessageQuickActionPill(
                                                    icon = Icons.Rounded.Code,
                                                    label = strings.copyMarkdownLabel,
                                                    tint = colors.textSecondary,
                                                    modifier = Modifier.testTag("msg_copy_md_${msg.id}"),
                                                    onClick = {
                                                        clipboard.setText(AnnotatedString(msg.content))
                                                        Toast.makeText(context, strings.copiedToast, Toast.LENGTH_SHORT).show()
                                                    },
                                                )
                                                MessageQuickActionPill(
                                                    icon = Icons.Outlined.Description,
                                                    label = strings.exportDocxLabel,
                                                    tint = colors.accentSecondary,
                                                    modifier = Modifier.testTag("msg_export_docx_${msg.id}"),
                                                    onClick = { onExportMessageDoc(msg.content, "docx") },
                                                )
                                                MessageQuickActionPill(
                                                    icon = Icons.Rounded.PictureAsPdf,
                                                    label = strings.exportPdfLabel,
                                                    tint = colors.accentSecondary,
                                                    modifier = Modifier.testTag("msg_export_pdf_${msg.id}"),
                                                    onClick = { onExportMessageDoc(msg.content, "pdf") },
                                                )
                                                MessageQuickActionPill(
                                                    icon = Icons.Rounded.Refresh,
                                                    label = strings.regenerateLabel,
                                                    tint = colors.accentSecondary,
                                                    modifier = Modifier.testTag("msg_regenerate_${msg.id}"),
                                                    onClick = { onRegenerateMessage(msg) },
                                                )
                                            }
                                        }
                                        val lastTaskPlanIndexInMsg = remember(toolCalls) {
                                            toolCalls.indexOfLast { it.name == "task_plan" }
                                        }
                                        val hasLaterTaskPlanInTurn = remember(messages, idx) {
                                            messages.drop(idx + 1)
                                                .takeWhile { it.role != "user" }
                                                .any { later ->
                                                    !later.toolCallsJson.isNullOrBlank() &&
                                                        later.toolCallsJson.contains("\"task_plan\"")
                                                }
                                        }
                                        toolCalls.forEachIndexed { tcIndex, tc ->
                                            if (tc.name == "task_plan") {
                                                if (tcIndex == lastTaskPlanIndexInMsg && !hasLaterTaskPlanInTurn) {
                                                    val parsedPlan = remember(tc.argumentsJson) {
                                                        runCatching {
                                                            json.decodeFromString<TaskPlanPayload>(tc.argumentsJson)
                                                        }.getOrNull()
                                                    }
                                                    if (parsedPlan != null && parsedPlan.tasks.isNotEmpty()) {
                                                        TaskPlanCard(
                                                            goal = parsedPlan.goal,
                                                            tasks = parsedPlan.tasks,
                                                        )
                                                    }
                                                }
                                            } else {
                                                val cmd = runCatching {
                                                    val el = json.parseToJsonElement(tc.argumentsJson).jsonObject["command"]
                                                    (el as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
                                                }.getOrNull() ?: tc.name
                                                val matchedResult = messages.drop(idx + 1)
                                                    .firstOrNull { it.role == "tool" && it.toolCallId == tc.id }
                                                val humanTitle = AgentEngine.describeToolAction(tc.name, cmd, strings.langCode)
                                                OfficeCliToolCard(
                                                    command = cmd,
                                                    humanTitle = humanTitle,
                                                    output = matchedResult?.content,
                                                    isRunning = matchedResult == null && streamState.isRunning,
                                                    onOpenFileByName = onOpenFileByName,
                                                )
                                            }
                                        }
                                    }
                                }
                                "tool" -> {
                                    // Displayed inline under its assistant tool call card above.
                                }
                            }
                        }

                        if (streamState.isRunning) {
                            item(key = "streaming_live_item") {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    if (streamState.activeModelId.isNotBlank()) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text(
                                                text = "${streamState.activeModelId.substringAfterLast("/")} • ${strings.respondingLabel}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = colors.accentSecondary,
                                            )
                                            if (streamState.lastCachedTokens > 0) {
                                                Box(
                                                    modifier = Modifier
                                                        .clip(CircleShape)
                                                        .background(NexoSuccess.copy(alpha = 0.16f))
                                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                                ) {
                                                    Text(
                                                        text = strings.cacheHitFormat(streamState.lastCachedTokens),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = NexoSuccess,
                                                        fontWeight = FontWeight.SemiBold,
                                                    )
                                                }
                                            }
                                            if (streamState.didCompactContext) {
                                                Box(
                                                    modifier = Modifier
                                                        .clip(CircleShape)
                                                        .background(colors.accentPrimary.copy(alpha = 0.14f))
                                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                                        .testTag("context_compacted_badge"),
                                                ) {
                                                    Text(
                                                        text = strings.contextCompactedLabel,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = colors.accentSecondary,
                                                        fontWeight = FontWeight.SemiBold,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (streamState.liveThinking.isNotBlank()) {
                                        ThinkingBlock(thinkingText = streamState.liveThinking, isLive = true)
                                    }
                                    if (streamState.taskPlan.isNotEmpty()) {
                                        TaskPlanCard(
                                            goal = streamState.taskPlanGoal,
                                            tasks = streamState.taskPlan,
                                        )
                                    }
                                    if (streamState.toolSteps.isNotEmpty()) {
                                        LiveToolTimelineCard(
                                            steps = streamState.toolSteps,
                                            onOpenFileByName = onOpenFileByName,
                                        )
                                    } else if (!streamState.activeToolCommand.isNullOrBlank()) {
                                        OfficeCliToolCard(
                                            command = streamState.activeToolCommand,
                                            humanTitle = streamState.activeToolDescription,
                                            output = null,
                                            isRunning = true,
                                            onOpenFileByName = onOpenFileByName,
                                        )
                                    }
                                    if (streamState.liveContent.isNotBlank()) {
                                        Surface(
                                            shape = RoundedCornerShape(18.dp),
                                            color = colors.card,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .border(1.dp, colors.border.copy(alpha = 0.65f), RoundedCornerShape(18.dp)),
                                        ) {
                                            Box(modifier = Modifier.padding(14.dp)) {
                                                MarkdownText(
                                                    markdown = streamState.liveContent,
                                                    enableSelection = false,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Quick Scroll-to-Bottom Pill when user swipes up during thinking/streaming
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 16.dp, bottom = 10.dp),
                    ) {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = !isNearBottom && (messages.isNotEmpty() || streamState.isRunning),
                        ) {
                        Surface(
                            shape = CircleShape,
                            color = colors.surfaceElevated,
                            shadowElevation = 6.dp,
                            modifier = Modifier
                                .border(1.dp, colors.border, CircleShape)
                                .clickable {
                                    scope.launch {
                                        val lastIdx = (messages.size + if (streamState.isRunning) 1 else 0) - 1
                                        if (lastIdx >= 0) listState.animateScrollToItem(lastIdx)
                                    }
                                },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ArrowDownward,
                                    contentDescription = strings.scrollToBottom,
                                    tint = colors.accentSecondary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = strings.scrollToBottom,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textPrimary,
                                )
                            }
                        }
                        }
                    }
                }
            }

            val isSending = streamState.isRunning

            val slashCommands = remember(strings.langCode) { slashCommandPresets(strings.langCode) }
            val matchingSlashCommands = remember(inputText, slashCommands, editingMessage) {
                if (editingMessage != null || !inputText.startsWith("/") || inputText.contains('\n')) {
                    emptyList()
                } else {
                    val needle = inputText.trim().lowercase()
                    slashCommands.filter { it.trigger.startsWith(needle) }
                }
            }

            // Editing Message Banner
            AnimatedVisibility(visible = editingMessage != null) {
                editingMessage?.let { target ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(top = 6.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.accentPrimary.copy(alpha = 0.14f))
                            .border(1.dp, colors.accentSecondary.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null,
                            tint = colors.accentSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.editingBannerLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.accentSecondary,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = target.content,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(
                            onClick = {
                                editingMessage = null
                                inputText = ""
                            },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = strings.cancelLabel,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }

            // Slash Command Popup
            AnimatedVisibility(visible = matchingSlashCommands.isNotEmpty()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(top = 6.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.surfaceElevated)
                        .border(1.dp, colors.border, RoundedCornerShape(16.dp))
                        .padding(10.dp)
                        .testTag("chat_slash_popup"),
                ) {
                    Text(
                        text = strings.slashCommandsTitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                    matchingSlashCommands.forEach { preset ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { inputText = preset.template }
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = preset.trigger,
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.accentSecondary,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = preset.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // Queued Messages Tray above composer
            AnimatedVisibility(visible = queuedMessages.isNotEmpty()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(top = 6.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.surfaceElevated)
                        .border(1.dp, colors.border, RoundedCornerShape(16.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("chat_queue_tray"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                            contentDescription = null,
                            tint = colors.accentSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = strings.queueTitleFormat(queuedMessages.size),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        if (!isSending) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(colors.accentPrimary.copy(alpha = 0.2f))
                                    .clickable(onClick = onSendNextQueuedNow)
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                                    .testTag("chat_queue_send_now_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = strings.queueSendNext,
                                    tint = colors.accentSecondary,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    text = strings.queueSendNext,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.textPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            text = strings.queueClearAll,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onClearQueue)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("chat_queue_clear_button"),
                        )
                    }

                    Column(
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 132.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        queuedMessages.forEachIndexed { idx, item ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.surface)
                                    .border(1.dp, colors.border.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                                    .clickable {
                                        inputText = if (inputText.isBlank()) item.text else "$inputText\n${item.text}"
                                        onRemoveQueued(item.id)
                                    }
                                    .padding(start = 10.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                            ) {
                                Text(
                                    text = "#${idx + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.accentSecondary,
                                    fontWeight = FontWeight.Bold,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = item.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (idx > 0) {
                                    IconButton(
                                        onClick = { onPromoteQueued(item.id) },
                                        modifier = Modifier.size(32.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ArrowUpward,
                                            contentDescription = strings.queueMoveUp,
                                            tint = colors.accentSecondary,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        inputText = if (inputText.isBlank()) item.text else "$inputText\n${item.text}"
                                        onRemoveQueued(item.id)
                                    },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = strings.queueEditItem,
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                                IconButton(
                                    onClick = { onRemoveQueued(item.id) },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = strings.menuDelete,
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            fun dispatchComposerText(text: String) {
                val targetEdit = editingMessage
                editingMessage = null
                inputText = ""
                if (targetEdit != null) {
                    onEditAndResend(targetEdit, text)
                } else {
                    onSendMessage(text)
                }
            }

            // Expandable Composer Bar (jumps above keyboard cleanly via .imePadding())
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(26.dp))
                        .background(colors.surface)
                        .border(1.dp, colors.border, RoundedCornerShape(26.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    IconButton(
                        onClick = { attachFilesLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("chat_attach_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AttachFile,
                            contentDescription = strings.chipPickDocs,
                            tint = colors.textSecondary,
                        )
                    }

                    Box(
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp, max = 180.dp)
                            .padding(horizontal = 4.dp, vertical = 9.dp),
                    ) {
                        if (inputText.isEmpty()) {
                            Text(
                                text = strings.chatInputPlaceholder,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontFamily = chatTypo.fontFamily,
                                    fontSize = (15.5f * chatTypo.fontScale).sp,
                                    lineHeight = (22.5f * chatTypo.fontScale).sp,
                                ),
                                color = colors.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = inputText,
                            onValueChange = { inputText = it },
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                fontFamily = chatTypo.fontFamily,
                                fontSize = (15.5f * chatTypo.fontScale).sp,
                                lineHeight = (22.5f * chatTypo.fontScale).sp,
                                color = colors.textPrimary,
                            ),
                            cursorBrush = SolidColor(colors.accentSecondary),
                            maxLines = 8,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("chat_input_field"),
                        )
                    }

                    if (inputText.isEmpty()) {
                        IconButton(
                            onClick = {
                                val localeTag = when (strings.langCode) {
                                    "en" -> "en-US"
                                    "id" -> "id-ID"
                                    else -> "vi-VN"
                                }
                                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                                    putExtra(RecognizerIntent.EXTRA_PROMPT, strings.voiceInputLabel)
                                }
                                try {
                                    voiceLauncher.launch(intent)
                                } catch (_: ActivityNotFoundException) {
                                    Toast.makeText(context, strings.voiceUnavailableToast, Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier
                                .size(40.dp)
                                .testTag("chat_voice_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = strings.voiceInputLabel,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    IconButton(
                        onClick = { showExpandedEditor = true },
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("chat_expand_editor_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInFull,
                            contentDescription = strings.expandEditorLabel,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    Spacer(Modifier.width(4.dp))

                    if (isSending && inputText.isNotBlank()) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(colors.accentBrush)
                                .clickable { dispatchComposerText(inputText) }
                                .testTag("chat_queue_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                contentDescription = strings.queueSendButton,
                                tint = Color.White,
                                modifier = Modifier.size(21.dp),
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                    }

                    if (isSending) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(NexoDanger)
                                .clickable(onClick = onStopGeneration)
                                .testTag("chat_stop_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = strings.stopGenerationLabel,
                                tint = Color.White,
                                modifier = Modifier.size(21.dp),
                            )
                        }
                    } else {
                        val canSend = inputText.isNotBlank()
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(if (canSend) colors.accentBrush else Brush.linearGradient(listOf(colors.surfaceElevated, colors.surfaceElevated)))
                                .clickable(enabled = canSend) { dispatchComposerText(inputText) }
                                .testTag("chat_send_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                contentDescription = strings.tabChat,
                                tint = if (canSend) Color.White else colors.textSecondary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showExpandedEditor) {
        ExpandedPromptEditorDialog(
            text = inputText,
            isSending = streamState.isRunning,
            onTextChange = { inputText = it },
            onSendOrQueue = {
                if (inputText.isNotBlank()) {
                    val msg = inputText
                    val targetEdit = editingMessage
                    editingMessage = null
                    inputText = ""
                    showExpandedEditor = false
                    if (targetEdit != null) onEditAndResend(targetEdit, msg) else onSendMessage(msg)
                }
            },
            onStopGeneration = onStopGeneration,
            onDismiss = { showExpandedEditor = false },
        )
    }
}

private data class SlashCommandPreset(
    val trigger: String,
    val description: String,
    val template: String,
)

private fun slashCommandPresets(langCode: String): List<SlashCommandPreset> = when (langCode) {
    "en" -> listOf(
        SlashCommandPreset("/summarize", "Summarize attached or workspace documents", "Summarize key points, action items, and takeaways from the current documents cleanly."),
        SlashCommandPreset("/a4", "Format existing file in-place for A4 print", "Format the existing file in the workspace directly in-place for A4 printing (standard margins, clean tables, no duplicate file)."),
        SlashCommandPreset("/analyze", "Deep KPI & table comparison analysis", "Analyze all metrics, trends, and risks across these documents in a comparison table."),
        SlashCommandPreset("/docx", "Draft & export a structured Word report", "Draft a clean professional report and save it as a DOCX file in the workspace."),
        SlashCommandPreset("/excel", "Extract metrics into an Excel table", "Extract numeric data and build an Excel XLSX spreadsheet with formulas."),
        SlashCommandPreset("/web", "Fetch & summarize a webpage link to file", "Fetch and summarize the content from this webpage into a workspace DOCX file: https://"),
    )
    "id" -> listOf(
        SlashCommandPreset("/ringkas", "Ringkas dokumen terlampir dengan rapi", "Ringkas poin utama, temuan penting, dan tindak lanjut dari dokumen saat ini."),
        SlashCommandPreset("/a4", "Format file yang ada langsung ke A4", "Format file yang sudah ada di workspace langsung untuk cetak A4 (margin rapi, tanpa membuat file salinan baru)."),
        SlashCommandPreset("/analisis", "Analisis angka & buat tabel perbandingan", "Analisis data angka, tren, dan risiko utama dari dokumen lalu tampilkan dalam tabel."),
        SlashCommandPreset("/docx", "Buat laporan lengkap berformat DOCX", "Susun laporan terstruktur dan simpan sebagai file DOCX di workspace."),
        SlashCommandPreset("/excel", "Ekstrak data ke spreadsheet XLSX", "Ekstrak data tabel ke file Excel XLSX dengan rumus."),
        SlashCommandPreset("/web", "Ambil & rangkum isi halaman web", "Baca dan rangkum isi halaman web berikut lalu simpan ke file DOCX: https://"),
    )
    else -> listOf(
        SlashCommandPreset("/tomtat", "Tóm tắt trọng tâm & đầu việc từ tài liệu", "Hãy tóm tắt đầy đủ các ý chính, số liệu nổi bật và việc cần làm từ tài liệu hiện tại."),
        SlashCommandPreset("/a4", "Căn chỉnh file hiện có để in A4 (sửa trực tiếp)", "Hãy định dạng trực tiếp file hiện có trong workspace sao cho đẹp để in A4 (lề chuẩn, bảng vừa trang, không tạo file bản sao mới)."),
        SlashCommandPreset("/phantich", "Phân tích số liệu & lập bảng so sánh", "Phân tích chi tiết các chỉ số, xu hướng và điểm bất thường trong tài liệu, trình bày kèm bảng."),
        SlashCommandPreset("/baocao", "Soạn báo cáo hoàn chỉnh xuất file DOCX", "Soạn thảo báo cáo tổng hợp chuyên nghiệp theo mẫu chuẩn và lưu thành file DOCX trong workspace."),
        SlashCommandPreset("/excel", "Trích xuất dữ liệu & công thức ra XLSX", "Trích xuất bảng số liệu từ tài liệu và tạo file Excel XLSX có công thức tổng hợp."),
        SlashCommandPreset("/web", "Đọc link web & tổng hợp vào file", "Hãy truy cập đường dẫn web sau, tổng hợp chi tiết nội dung và lưu thành file DOCX trong workspace: https://"),
    )
}

@Composable
private fun SuggestionChipButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val colors = LocalNexoColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .defaultMinSize(minHeight = 44.dp)
            .clip(CircleShape)
            .background(colors.surfaceElevated)
            .border(1.dp, colors.border, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.accentSecondary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = colors.textPrimary,
        )
    }
}

@Composable
private fun ChatWallpaperLayer(
    preset: ChatBackgroundPreset,
    imagePath: String,
    opacity: Float,
) {
    val colors = LocalNexoColors.current
    if (preset == ChatBackgroundPreset.DEFAULT) return

    if (preset == ChatBackgroundPreset.CUSTOM_IMAGE && imagePath.isNotBlank()) {
        val bitmap by produceState<ImageBitmap?>(initialValue = null, imagePath) {
            value = withContext(Dispatchers.IO) {
                val f = File(imagePath)
                if (!f.exists()) null
                else runCatching {
                    val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                    BitmapFactory.decodeFile(f.absolutePath, opts)?.asImageBitmap()
                        ?: BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap()
                }.getOrNull()
            }
        }
        val bmp = bitmap
        if (bmp != null) {
            Box(modifier = Modifier.fillMaxSize()) {
                Image(
                    bitmap = bmp,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.bg.copy(alpha = (1f - opacity).coerceIn(0.15f, 0.88f))),
                )
            }
            return
        }
    }

    val (c1, c2, c3) = when (preset) {
        ChatBackgroundPreset.AURORA, ChatBackgroundPreset.CUSTOM_IMAGE -> Triple(
            Color(0xFF7C5CFF),
            Color(0xFF06B6D4),
            Color(0xFF4F46E5),
        )
        ChatBackgroundPreset.MIDNIGHT_OCEAN -> Triple(
            Color(0xFF0EA5E9),
            Color(0xFF1D4ED8),
            Color(0xFF0F766E),
        )
        ChatBackgroundPreset.WARM_SUNSET -> Triple(
            Color(0xFFF43F5E),
            Color(0xFFF59E0B),
            Color(0xFF9333EA),
        )
        ChatBackgroundPreset.FOREST_MIST -> Triple(
            Color(0xFF10B981),
            Color(0xFF0D9488),
            Color(0xFF065F46),
        )
        ChatBackgroundPreset.DEFAULT -> return
    }

    val strength = opacity.coerceIn(0.15f, 0.9f) * (if (colors.isDark) 0.55f else 0.35f)
    Canvas(modifier = Modifier.fillMaxSize()) {
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    c1.copy(alpha = strength * 0.65f),
                    Color.Transparent,
                    c2.copy(alpha = strength * 0.55f),
                ),
                start = Offset.Zero,
                end = Offset(size.width, size.height),
            ),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(c1.copy(alpha = strength), Color.Transparent),
                center = Offset(size.width * 0.18f, size.height * 0.22f),
                radius = size.minDimension * 0.65f,
            ),
            radius = size.minDimension * 0.65f,
            center = Offset(size.width * 0.18f, size.height * 0.22f),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(c3.copy(alpha = strength * 0.9f), Color.Transparent),
                center = Offset(size.width * 0.85f, size.height * 0.72f),
                radius = size.minDimension * 0.7f,
            ),
            radius = size.minDimension * 0.7f,
            center = Offset(size.width * 0.85f, size.height * 0.72f),
        )
    }
}

@Composable
private fun ExpandedPromptEditorDialog(
    text: String,
    isSending: Boolean,
    onTextChange: (String) -> Unit,
    onSendOrQueue: () -> Unit,
    onStopGeneration: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current
    val chatTypo = LocalChatTypography.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .imePadding()
                .padding(horizontal = 14.dp, vertical = 20.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 320.dp, max = 580.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(colors.surface)
                    .border(1.dp, colors.border, RoundedCornerShape(24.dp))
                    .padding(16.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = strings.expandedPromptTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = strings.charCountFormat(text.length),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                        )
                    }
                    if (text.isNotEmpty()) {
                        TextButton(onClick = { onTextChange("") }) {
                            Text(strings.clearLabel, color = colors.textSecondary)
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("expanded_editor_collapse_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloseFullscreen,
                            contentDescription = strings.collapseEditorLabel,
                            tint = colors.textPrimary,
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.surfaceElevated)
                        .border(1.dp, colors.border, RoundedCornerShape(16.dp))
                        .padding(14.dp),
                ) {
                    if (text.isEmpty()) {
                        Text(
                            text = strings.chatInputPlaceholder,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontFamily = chatTypo.fontFamily,
                                fontSize = (15.5f * chatTypo.fontScale).sp,
                                lineHeight = (22.5f * chatTypo.fontScale).sp,
                            ),
                            color = colors.textSecondary,
                        )
                    }
                    BasicTextField(
                        value = text,
                        onValueChange = onTextChange,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            fontFamily = chatTypo.fontFamily,
                            fontSize = (15.5f * chatTypo.fontScale).sp,
                            lineHeight = (22.5f * chatTypo.fontScale).sp,
                            color = colors.textPrimary,
                        ),
                        cursorBrush = SolidColor(colors.accentSecondary),
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .testTag("expanded_prompt_input_field"),
                    )
                }

                Spacer(Modifier.height(12.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.defaultMinSize(minHeight = 46.dp),
                    ) {
                        Text(strings.collapseEditorLabel)
                    }
                    Spacer(Modifier.weight(1f))
                    if (isSending) {
                        Button(
                            onClick = onStopGeneration,
                            colors = ButtonDefaults.buttonColors(containerColor = NexoDanger),
                            modifier = Modifier.defaultMinSize(minHeight = 46.dp),
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(strings.stopGenerationLabel)
                        }
                    }
                    Button(
                        onClick = onSendOrQueue,
                        enabled = text.isNotBlank(),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 46.dp)
                            .testTag("expanded_editor_send_button"),
                    ) {
                        Icon(
                            imageVector = if (isSending) Icons.AutoMirrored.Rounded.PlaylistAdd else Icons.AutoMirrored.Rounded.Send,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (isSending) strings.queueSendButton else strings.tabChat)
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageQuickActionPill(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalNexoColors.current
    Surface(
        shape = RoundedCornerShape(99.dp),
        color = colors.surfaceElevated.copy(alpha = 0.65f),
        modifier = modifier
            .heightIn(min = 38.dp)
            .clip(RoundedCornerShape(99.dp))
            .border(1.dp, colors.border.copy(alpha = 0.7f), RoundedCornerShape(99.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = tint,
                maxLines = 1,
            )
        }
    }
}

private fun stripMarkdownForPlainCopy(markdown: String): String {
    var out = markdown.replace("\r\n", "\n")
    // Strip code fence delimiters while keeping code body
    out = out.replace(Regex("(?m)^```[a-zA-Z0-9_-]*\\s*$"), "")
    out = out.replace(Regex("`([^`]+)`"), "$1")
    // Convert markdown links & images [label](url) -> label
    out = out.replace(Regex("!\\[([^\\]]*)\\]\\([^)]+\\)"), "$1")
    out = out.replace(Regex("\\[([^\\]]+)\\]\\([^)]+\\)"), "$1")
    // Strip headings & blockquotes
    out = out.replace(Regex("(?m)^[ \\t]{0,3}#{1,6}[ \\t]+"), "")
    out = out.replace(Regex("(?m)^[ \\t]*>[ \\t]?"), "")
    // Remove horizontal rules and table separator rows
    out = out.replace(Regex("(?m)^\\s*[-*_]{3,}\\s*$"), "")
    out = out.replace(Regex("(?m)^\\s*\\|?[\\s:-]+\\|[\\s|:-]*$"), "")
    // Clean table pipes into readable spacing
    out = out.lines().joinToString("\n") { line ->
        val trimmed = line.trim()
        if (trimmed.startsWith("|") && trimmed.endsWith("|") && trimmed.count { it == '|' } >= 2) {
            trimmed.trim('|').split('|').joinToString("  |  ") { it.trim() }
        } else {
            line
        }
    }
    // Strip bold/italic/strikethrough without mangling snake_case identifiers
    out = out.replace(Regex("\\*\\*\\*(.+?)\\*\\*\\*"), "$1")
    out = out.replace(Regex("\\*\\*(.+?)\\*\\*"), "$1")
    out = out.replace(Regex("__(.+?)__"), "$1")
    out = out.replace(Regex("~~(.+?)~~"), "$1")
    out = out.replace(Regex("(?<!\\w)\\*([^\\n*]+?)\\*(?!\\w)"), "$1")
    out = out.replace(Regex("(?<!\\w)_([^\\n_]+?)_(?!\\w)"), "$1")
    return out.replace(Regex("\\n{3,}"), "\n\n").trim()
}

