package com.example.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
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
import com.example.office.KotlinOoxmlEngine
import com.example.office.OfficeCliExecutor
import com.example.office.SlidePreviewCard
import com.example.office.XlsxChartPreviewData
import com.example.ui.components.DocumentTypeBadge
import com.example.ui.components.MarkdownText
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalNexoColors
import com.example.ui.theme.NexoDanger
import com.example.ui.viewmodel.DocumentPreviewState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.text.DecimalFormat
import kotlin.math.roundToInt

private val NUMERIC_FINANCIAL_REGEX = Regex(
    """^[+-]?(?:[$€£¥₫]|\b(?:VND|USD|EUR|IDR)\b)?\s*\d{1,3}(?:[.,]\d{3})*(?:[.,]\d+)?\s*(?:[%₫€£¥$]|VND|USD|EUR|IDR|đ)?$""",
    RegexOption.IGNORE_CASE,
)
private val SIMPLE_NUMBER_REGEX = Regex("""^[+-]?\d+(?:[.,]\d+)?%?$""")
private val DATE_LIKE_REGEX = Regex("""^(?:\d{4}[-/]\d{1,2}[-/]\d{1,2}|\d{1,2}[-/]\d{1,2}[-/]\d{2,4})$""")

fun isNumericOrFinancialCell(raw: String): Boolean {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || trimmed.length > 36) return false
    return SIMPLE_NUMBER_REGEX.matches(trimmed) ||
        NUMERIC_FINANCIAL_REGEX.matches(trimmed) ||
        DATE_LIKE_REGEX.matches(trimmed)
}

@Composable
fun DocumentPreviewDialog(
    state: DocumentPreviewState,
    onDismiss: () -> Unit,
    onOpenExternal: () -> Unit,
    onShare: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BackHandler { onDismiss() }
        val colors = LocalNexoColors.current
        val strings = LocalAppStrings.current
        val clipboard = LocalClipboardManager.current
        val context = LocalContext.current

        Surface(
            color = colors.bg,
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surface)
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("preview_close_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = strings.closeLabel,
                            tint = colors.textPrimary,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.document.fileName,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val subBadge = when {
                            !state.sheetFilter.isNullOrBlank() -> "Sheet: ${state.sheetFilter}"
                            state.spreadsheetSheets.isNotEmpty() -> "${state.spreadsheetSheets.size} sheet(s) • ${OfficeCliExecutor.formatBytes(state.document.sizeBytes)}"
                            state.slideCards.isNotEmpty() -> "${state.slideCards.size} slides (16:9)"
                            state.imageDimensions != null -> "${state.imageDimensions.first} × ${state.imageDimensions.second} px • ${OfficeCliExecutor.formatBytes(state.document.sizeBytes)}"
                            state.pdfPages.isNotEmpty() -> {
                                val totalStr = if (state.totalPdfPages > state.pdfPages.size) "${state.pdfPages.size}/${state.totalPdfPages}" else "${state.pdfPages.size}"
                                if (state.initialPage > 1) "Trang ${state.initialPage} ($totalStr)" else "$totalStr trang"
                            }
                            state.codeLanguage != null -> "${state.codeLanguage} • ${OfficeCliExecutor.formatBytes(state.document.sizeBytes)}"
                            else -> OfficeCliExecutor.formatBytes(state.document.sizeBytes)
                        }
                        Text(
                            text = subBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.accentSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (state.textContent.isNotBlank() && state.pdfPages.isEmpty() && state.imageBitmap == null) {
                        IconButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(state.textContent))
                                Toast.makeText(context, strings.copiedToast, Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.testTag("preview_copy_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = strings.copyLabel,
                                tint = colors.textPrimary,
                            )
                        }
                    }
                    IconButton(
                        onClick = onOpenExternal,
                        modifier = Modifier.testTag("preview_open_external_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = strings.menuOpenExternal,
                            tint = colors.accentSecondary,
                        )
                    }
                    IconButton(
                        onClick = onShare,
                        modifier = Modifier.testTag("preview_share_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = strings.menuShare,
                            tint = colors.textPrimary,
                        )
                    }
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(12.dp),
                ) {
                    when {
                        state.isLoading -> {
                            CircularProgressIndicator(color = colors.accentSecondary)
                        }
                        state.error != null -> {
                            Text(
                                text = state.error,
                                color = NexoDanger,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                        state.imageBitmap != null -> {
                            ZoomableImageViewer(state = state)
                        }
                        state.slideCards.isNotEmpty() -> {
                            PptxPreviewViewer(
                                slideCards = state.slideCards,
                                documentId = state.document.id,
                            )
                        }
                        state.pdfPages.isNotEmpty() -> {
                            PdfPreviewViewer(state = state)
                        }
                        state.spreadsheetSheets.isNotEmpty() -> {
                            SpreadsheetPreviewViewer(state = state)
                        }
                        state.isBinaryMetadataOnly -> {
                            BinaryMetadataFallbackCard(
                                state = state,
                                onOpenExternal = onOpenExternal,
                                onShare = onShare,
                            )
                        }
                        state.codeLanguage != null -> {
                            CodeAndStructuredViewer(state = state)
                        }
                        else -> {
                            var showRawCode by remember(state.document.id) { mutableStateOf(false) }
                            Column(modifier = Modifier.fillMaxSize()) {
                                if (state.isRawTextOrCode && state.textContent.isNotBlank()) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.padding(bottom = 8.dp),
                                    ) {
                                        PreviewModeChip(
                                            icon = Icons.Rounded.Description,
                                            label = strings.previewMarkdownView,
                                            selected = !showRawCode,
                                            onClick = { showRawCode = false },
                                        )
                                        PreviewModeChip(
                                            icon = Icons.Rounded.Code,
                                            label = strings.previewCodeView,
                                            selected = showRawCode,
                                            onClick = { showRawCode = true },
                                        )
                                    }
                                }
                                if (showRawCode) {
                                    LineNumberedMonospaceBox(text = state.textContent, modifier = Modifier.weight(1f))
                                } else {
                                    Box(
                                        contentAlignment = Alignment.TopCenter,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth()
                                            .verticalScroll(rememberScrollState()),
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(16.dp),
                                            color = colors.card,
                                            modifier = Modifier
                                                .widthIn(max = 700.dp)
                                                .fillMaxWidth()
                                                .border(1.dp, colors.border.copy(alpha = 0.75f), RoundedCornerShape(16.dp)),
                                        ) {
                                            Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
                                                MarkdownText(
                                                    markdown = state.textContent.ifBlank { "(Không có nội dung văn bản)" },
                                                )
                                                Spacer(Modifier.height(16.dp))
                                            }
                                        }
                                    }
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
private fun ZoomableImageViewer(state: DocumentPreviewState) {
    val bmp = state.imageBitmap ?: return
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current
    var zoom by remember(state.document.id) { mutableFloatStateOf(1f) }
    var panX by remember(state.document.id) { mutableFloatStateOf(0f) }
    var panY by remember(state.document.id) { mutableFloatStateOf(0f) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
        ) {
            IconButton(
                onClick = {
                    zoom = (zoom - 0.5f).coerceIn(1f, 4f)
                    if (zoom <= 1.02f) { panX = 0f; panY = 0f }
                },
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceElevated),
            ) {
                Icon(Icons.Rounded.ZoomOut, contentDescription = "Zoom out", tint = colors.textPrimary)
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.surfaceElevated)
                    .border(1.dp, colors.border, CircleShape)
                    .clickable {
                        zoom = 1f; panX = 0f; panY = 0f
                    }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    text = if (zoom <= 1.02f) strings.previewZoomReset else "${(zoom * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accentSecondary,
                    fontWeight = FontWeight.Bold,
                )
            }
            IconButton(
                onClick = { zoom = (zoom + 0.5f).coerceIn(1f, 4f) },
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceElevated),
            ) {
                Icon(Icons.Rounded.ZoomIn, contentDescription = "Zoom in", tint = colors.textPrimary)
            }
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(colors.surface)
                .border(1.dp, colors.border, RoundedCornerShape(14.dp))
                .clipToBounds()
                .pointerInput(state.document.id) {
                    detectTransformGestures { _, pan, gestureZoom, _ ->
                        val newZoom = (zoom * gestureZoom).coerceIn(1f, 4f)
                        zoom = newZoom
                        if (newZoom > 1.02f) {
                            panX += pan.x
                            panY += pan.y
                        } else {
                            panX = 0f
                            panY = 0f
                        }
                    }
                },
        ) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = state.document.fileName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                        translationX = panX
                        translationY = panY
                    },
            )
        }
    }
}

@Composable
private fun PdfPreviewViewer(state: DocumentPreviewState) {
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current
    val scope = rememberCoroutineScope()
    val targetIdx = (state.initialPage - 1).coerceIn(0, (state.pdfPages.size - 1).coerceAtLeast(0))
    val pdfListState = rememberLazyListState(initialFirstVisibleItemIndex = targetIdx)
    var pdfZoom by remember(state.document.id) { mutableFloatStateOf(1f) }
    var activeJumpPage by remember(state.document.id, state.initialPage) { mutableIntStateOf(targetIdx + 1) }

    LaunchedEffect(state.document.id, state.initialPage, state.pdfPages.size) {
        if (targetIdx in state.pdfPages.indices) {
            pdfListState.scrollToItem(targetIdx)
        }
    }

    LaunchedEffect(pdfListState) {
        snapshotFlow { pdfListState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { firstIdx ->
                if (state.pdfPages.isNotEmpty()) {
                    activeJumpPage = (firstIdx + 1).coerceIn(1, state.pdfPages.size)
                }
            }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Prev / Page Jump / Next + Zoom bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
        ) {
            IconButton(
                onClick = {
                    val prev = (activeJumpPage - 1).coerceAtLeast(1)
                    activeJumpPage = prev
                    scope.launch { pdfListState.animateScrollToItem(prev - 1) }
                },
                enabled = activeJumpPage > 1,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceElevated),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    contentDescription = strings.previewPrevLabel,
                    tint = if (activeJumpPage > 1) colors.textPrimary else colors.textSecondary.copy(alpha = 0.4f),
                )
            }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                items(state.pdfPages.size) { idx ->
                    val pageNum = idx + 1
                    val selected = activeJumpPage == pageNum
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (selected) colors.accentPrimary.copy(alpha = 0.22f) else colors.surfaceElevated)
                            .border(1.dp, if (selected) colors.accentSecondary else colors.border, CircleShape)
                            .clickable {
                                activeJumpPage = pageNum
                                scope.launch { pdfListState.animateScrollToItem(idx) }
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = strings.previewPageJumpFormat(pageNum),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) colors.accentSecondary else colors.textPrimary,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }
            IconButton(
                onClick = {
                    val next = (activeJumpPage + 1).coerceAtMost(state.pdfPages.size.coerceAtLeast(1))
                    activeJumpPage = next
                    scope.launch { pdfListState.animateScrollToItem(next - 1) }
                },
                enabled = activeJumpPage < state.pdfPages.size,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceElevated),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = strings.previewNextLabel,
                    tint = if (activeJumpPage < state.pdfPages.size) colors.textPrimary else colors.textSecondary.copy(alpha = 0.4f),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.surfaceElevated)
                    .border(1.dp, colors.border, CircleShape)
                    .clickable {
                        pdfZoom = when {
                            pdfZoom < 1.3f -> 1.5f
                            pdfZoom < 1.9f -> 2.0f
                            else -> 1f
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Icon(Icons.Rounded.ZoomIn, contentDescription = "Zoom PDF", tint = colors.accentSecondary, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(3.dp))
                Text(
                    text = "${(pdfZoom * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val zoomedWidth = maxWidth * pdfZoom
            val horizScroll = rememberScrollState()
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (pdfZoom > 1.02f) Modifier.horizontalScroll(horizScroll) else Modifier),
            ) {
                LazyColumn(
                    state = pdfListState,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .width(zoomedWidth)
                        .fillMaxHeight(),
                ) {
                    itemsIndexed(state.pdfPages) { index, bmp ->
                        val isCited = index + 1 == state.initialPage && state.initialPage > 1
                        Column {
                            Text(
                                text = strings.previewPageJumpFormat(index + 1) + if (isCited) " •" else "",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isCited) FontWeight.Bold else FontWeight.Normal,
                                color = if (isCited) colors.accentSecondary else colors.textSecondary,
                                modifier = Modifier.padding(bottom = 4.dp),
                            )
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = strings.previewPageJumpFormat(index + 1),
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(bmp.width.toFloat() / bmp.height.coerceAtLeast(1))
                                    .clip(RoundedCornerShape(10.dp)),
                            )
                        }
                    }
                }
            }
        }
    }
}

private enum class XlsxPreviewTab { TABLE, CHARTS, MARKDOWN }

@Composable
private fun SpreadsheetPreviewViewer(state: DocumentPreviewState) {
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current
    var activeTab by remember(state.document.id) { mutableStateOf(XlsxPreviewTab.TABLE) }
    var activeSheetIndex by remember(state.document.id) { mutableIntStateOf(0) }
    var selectedCell by remember(state.document.id) { mutableStateOf<Pair<String, String>?>(null) }
    var tableZoom by remember(state.document.id) { mutableFloatStateOf(1f) }

    val activeSheet = state.spreadsheetSheets.getOrElse(activeSheetIndex) { state.spreadsheetSheets.first() }
    val colWidthDp = (128f * tableZoom).roundToInt()

    Column(modifier = Modifier.fillMaxSize()) {
        // Top toggle + zoom + sheet tabs
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(bottom = 8.dp),
        ) {
            PreviewModeChip(
                icon = Icons.Rounded.TableChart,
                label = strings.previewTableView,
                selected = activeTab == XlsxPreviewTab.TABLE,
                onClick = { activeTab = XlsxPreviewTab.TABLE },
            )
            if (state.xlsxCharts.isNotEmpty()) {
                PreviewModeChip(
                    icon = Icons.Rounded.BarChart,
                    label = "${strings.previewChartsView} (${state.xlsxCharts.size})",
                    selected = activeTab == XlsxPreviewTab.CHARTS,
                    onClick = { activeTab = XlsxPreviewTab.CHARTS },
                )
            }
            PreviewModeChip(
                icon = Icons.Rounded.Description,
                label = strings.previewMarkdownView,
                selected = activeTab == XlsxPreviewTab.MARKDOWN,
                onClick = { activeTab = XlsxPreviewTab.MARKDOWN },
            )
            if (activeTab == XlsxPreviewTab.TABLE) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.surfaceElevated)
                        .border(1.dp, colors.border, CircleShape)
                        .clickable {
                            tableZoom = when {
                                tableZoom < 0.95f -> 1.0f
                                tableZoom < 1.15f -> 1.25f
                                else -> 0.85f
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Rounded.ZoomIn, contentDescription = null, tint = colors.accentSecondary, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "${(tableZoom * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        if (state.spreadsheetSheets.size > 1 && activeTab == XlsxPreviewTab.TABLE) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
            ) {
                itemsIndexed(state.spreadsheetSheets) { idx, sheet ->
                    val selected = idx == activeSheetIndex
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (selected) colors.accentPrimary.copy(alpha = 0.22f) else colors.surfaceElevated)
                            .border(1.dp, if (selected) colors.accentSecondary else colors.border, CircleShape)
                            .clickable {
                                activeSheetIndex = idx
                                selectedCell = null
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = sheet.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) colors.accentSecondary else colors.textPrimary,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }
        }

        if (activeTab == XlsxPreviewTab.TABLE) {
            selectedCell?.let { (ref, valText) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.surfaceElevated)
                        .border(1.dp, colors.accentSecondary.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = ref,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.accentSecondary,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = valText.ifEmpty { "(trống)" },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textPrimary,
                    )
                }
            }
        }

        when (activeTab) {
            XlsxPreviewTab.MARKDOWN -> {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                ) {
                    MarkdownText(markdown = state.textContent.ifBlank { "(Không có dữ liệu)" })
                    Spacer(Modifier.height(24.dp))
                }
            }
            XlsxPreviewTab.CHARTS -> {
                XlsxChartsGallery(
                    charts = state.xlsxCharts,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }
            XlsxPreviewTab.TABLE -> {
                val colCount = activeSheet.rows.maxOfOrNull { it.size } ?: 0
                val horizScroll = rememberScrollState()
                if (colCount == 0) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.weight(1f).fillMaxWidth()) {
                        Text("(Sheet trống)", style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.surface)
                            .border(1.dp, colors.border, RoundedCornerShape(12.dp)),
                    ) {
                        item(key = "header_${activeSheet.name}") {
                            Row(
                                modifier = Modifier
                                    .horizontalScroll(horizScroll)
                                    .background(colors.surfaceElevated),
                            ) {
                                TableCellBox(
                                    text = "#",
                                    widthDp = 44,
                                    isHeader = true,
                                    borderColor = colors.border,
                                    textColor = colors.textSecondary,
                                )
                                for (c in 0 until colCount) {
                                    TableCellBox(
                                        text = KotlinOoxmlEngine.colIndexToLetters(c),
                                        widthDp = colWidthDp,
                                        isHeader = true,
                                        alignEnd = false,
                                        fontScale = tableZoom,
                                        borderColor = colors.border,
                                        textColor = colors.accentSecondary,
                                    )
                                }
                            }
                        }

                        itemsIndexed(activeSheet.rows) { rIdx, row ->
                            val isFirstDataRow = rIdx == 0
                            Row(
                                modifier = Modifier
                                    .horizontalScroll(horizScroll)
                                    .background(
                                        when {
                                            isFirstDataRow -> colors.accentPrimary.copy(alpha = 0.12f)
                                            rIdx % 2 == 0 -> colors.surfaceElevated.copy(alpha = 0.45f)
                                            else -> Color.Transparent
                                        },
                                    ),
                            ) {
                                TableCellBox(
                                    text = "${rIdx + 1}",
                                    widthDp = 44,
                                    isHeader = false,
                                    alignEnd = true,
                                    fontScale = tableZoom,
                                    borderColor = colors.border.copy(alpha = 0.55f),
                                    textColor = colors.textSecondary,
                                )
                                for (c in 0 until colCount) {
                                    val cellVal = row.getOrElse(c) { "" }
                                    val cellRef = "${KotlinOoxmlEngine.colIndexToLetters(c)}${rIdx + 1}"
                                    val alignRight = !isFirstDataRow && isNumericOrFinancialCell(cellVal)
                                    TableCellBox(
                                        text = cellVal,
                                        widthDp = colWidthDp,
                                        isHeader = isFirstDataRow,
                                        alignEnd = alignRight,
                                        fontScale = tableZoom,
                                        borderColor = colors.border.copy(alpha = 0.55f),
                                        textColor = colors.textPrimary,
                                        onClick = { selectedCell = cellRef to cellVal },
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

private val CHART_PALETTE = listOf(
    Color(0xFF2563EB),
    Color(0xFF10B981),
    Color(0xFFF59E0B),
    Color(0xFF8B5CF6),
    Color(0xFFEC4899),
    Color(0xFF06B6D4),
    Color(0xFFF97316),
    Color(0xFF6366F1),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun XlsxChartsGallery(
    charts: List<XlsxChartPreviewData>,
    modifier: Modifier = Modifier,
) {
    val colors = LocalNexoColors.current
    val numFmt = remember { DecimalFormat("#,##0.##") }
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier,
    ) {
        itemsIndexed(charts) { idx, chart ->
            var selectedPoint by remember(idx, chart.title) { mutableIntStateOf(-1) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surface)
                    .border(1.dp, colors.border, RoundedCornerShape(16.dp))
                    .padding(14.dp),
            ) {
                val seriesSummary = if (chart.extraSeries.isEmpty()) {
                    chart.seriesName
                } else {
                    (listOf(chart.seriesName) + chart.extraSeries.map { it.name }).joinToString(" vs ")
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = chart.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "${chart.sheetName} • $seriesSummary • ${chart.chartType.uppercase()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.textSecondary,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))

                when (chart.chartType.lowercase()) {
                    "pie", "doughnut" -> PieChartCanvas(chart = chart)
                    "line", "area" -> LineChartCanvas(chart = chart)
                    "hbar" -> HorizontalBarChartCanvas(chart = chart)
                    else -> BarChartCanvas(chart = chart)
                }

                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    chart.categories.forEachIndexed { pIdx, label ->
                        val v = chart.values.getOrNull(pIdx) ?: 0.0
                        val dotColor = CHART_PALETTE[pIdx % CHART_PALETTE.size]
                        val isSel = selectedPoint == pIdx
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSel) dotColor.copy(alpha = 0.16f) else colors.surfaceElevated)
                                .border(1.dp, if (isSel) dotColor else colors.border.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                                .clickable { selectedPoint = if (isSel) -1 else pIdx }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(dotColor),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "$label: ${numFmt.format(v)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textPrimary,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HorizontalBarChartCanvas(chart: XlsxChartPreviewData) {
    val colors = LocalNexoColors.current
    val maxVal = (chart.values.maxOfOrNull { kotlin.math.abs(it) } ?: 1.0).coerceAtLeast(1.0)
    val numFmt = remember { DecimalFormat("#,##0.##") }
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        chart.categories.take(8).forEachIndexed { idx, cat ->
            val v = chart.values.getOrNull(idx) ?: 0.0
            val frac = (kotlin.math.abs(v) / maxVal).toFloat().coerceIn(0.03f, 1f)
            val barColor = CHART_PALETTE[idx % CHART_PALETTE.size]
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = cat,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(86.dp),
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(16.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.surfaceElevated),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(frac)
                            .clip(RoundedCornerShape(6.dp))
                            .background(barColor),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = numFmt.format(v),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun BarChartCanvas(chart: XlsxChartPreviewData) {
    val colors = LocalNexoColors.current
    val maxVal = (chart.values.maxOfOrNull { it } ?: 1.0).coerceAtLeast(1.0)
    val minVal = (chart.values.minOfOrNull { it } ?: 0.0).coerceAtMost(0.0)
    val span = (maxVal - minVal).coerceAtLeast(1.0)

    Column(modifier = Modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(190.dp)
                .padding(horizontal = 6.dp, vertical = 4.dp),
        ) {
            val gridColor = colors.border.copy(alpha = 0.5f)
            for (g in 0..3) {
                val y = size.height * g / 3f
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
                )
            }
            val n = chart.values.size.coerceAtLeast(1)
            val slotW = size.width / n
            val barW = (slotW * 0.56f).coerceIn(8.dp.toPx(), 42.dp.toPx())
            val zeroY = ((maxVal / span) * size.height).toFloat().coerceIn(0f, size.height)

            chart.values.forEachIndexed { idx, v ->
                val x = idx * slotW + (slotW - barW) / 2f
                val valY = (((maxVal - v) / span) * size.height).toFloat()
                val topY = minOf(valY, zeroY)
                val barH = kotlin.math.abs(zeroY - valY).coerceAtLeast(3.dp.toPx())
                drawRoundRect(
                    color = CHART_PALETTE[idx % CHART_PALETTE.size],
                    topLeft = Offset(x, topY),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            chart.categories.forEach { cat ->
                Text(
                    text = cat,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun LineChartCanvas(chart: XlsxChartPreviewData) {
    val colors = LocalNexoColors.current
    val maxVal = (chart.values.maxOfOrNull { it } ?: 1.0)
    val minVal = (chart.values.minOfOrNull { it } ?: 0.0).coerceAtMost(0.0)
    val span = (maxVal - minVal).coerceAtLeast(1.0)
    val strokeColor = colors.accentPrimary

    Column(modifier = Modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(190.dp)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            val gridColor = colors.border.copy(alpha = 0.5f)
            for (g in 0..3) {
                val y = size.height * g / 3f
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
                )
            }
            val n = chart.values.size
            if (n == 0) return@Canvas
            val pts = chart.values.mapIndexed { idx, v ->
                val x = if (n == 1) size.width / 2f else idx * (size.width / (n - 1).coerceAtLeast(1))
                val y = (((maxVal - v) / span) * size.height).toFloat()
                Offset(x, y)
            }
            if (pts.size >= 2) {
                val linePath = Path().apply {
                    moveTo(pts.first().x, pts.first().y)
                    pts.drop(1).forEach { lineTo(it.x, it.y) }
                }
                val areaPath = Path().apply {
                    addPath(linePath)
                    lineTo(pts.last().x, size.height)
                    lineTo(pts.first().x, size.height)
                    close()
                }
                drawPath(
                    path = areaPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(strokeColor.copy(alpha = 0.28f), strokeColor.copy(alpha = 0.02f)),
                    ),
                )
                drawPath(
                    path = linePath,
                    color = strokeColor,
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }
            pts.forEach { p ->
                drawCircle(color = colors.surface, radius = 5.dp.toPx(), center = p)
                drawCircle(color = strokeColor, radius = 3.5.dp.toPx(), center = p)
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            chart.categories.forEach { cat ->
                Text(
                    text = cat,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun PieChartCanvas(chart: XlsxChartPreviewData) {
    val colors = LocalNexoColors.current
    val positives = chart.values.map { kotlin.math.abs(it) }
    val total = positives.sum().coerceAtLeast(1e-9)
    val numFmt = remember { DecimalFormat("#,##0.#") }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(168.dp),
        ) {
            Canvas(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                var startAngle = -90f
                val strokeW = 34.dp.toPx()
                val inset = strokeW / 2f
                val arcSize = Size(size.width - strokeW, size.height - strokeW)
                positives.forEachIndexed { idx, v ->
                    val sweep = ((v / total) * 360.0).toFloat()
                    if (sweep > 0.5f) {
                        drawArc(
                            color = CHART_PALETTE[idx % CHART_PALETTE.size],
                            startAngle = startAngle,
                            sweepAngle = (sweep - 2f).coerceAtLeast(1f),
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = strokeW, cap = StrokeCap.Butt),
                        )
                    }
                    startAngle += sweep
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = numFmt.format(total),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Tổng",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.weight(1f),
        ) {
            chart.categories.take(6).forEachIndexed { idx, cat ->
                val v = positives.getOrNull(idx) ?: 0.0
                val pct = ((v / total) * 100.0).roundToInt()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(CHART_PALETTE[idx % CHART_PALETTE.size]),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "$cat ($pct%)",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun TableCellBox(
    text: String,
    widthDp: Int,
    isHeader: Boolean,
    alignEnd: Boolean = false,
    fontScale: Float = 1f,
    borderColor: Color,
    textColor: Color,
    onClick: (() -> Unit)? = null,
) {
    Box(
        contentAlignment = if (alignEnd) Alignment.CenterEnd else Alignment.CenterStart,
        modifier = Modifier
            .width(widthDp.dp)
            .defaultMinSize(minHeight = (36f * fontScale).dp)
            .border(0.5.dp, borderColor)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = (12f * fontScale).sp,
                lineHeight = (16f * fontScale).sp,
            ),
            fontWeight = if (isHeader) FontWeight.Bold else FontWeight.Normal,
            color = textColor,
            textAlign = if (alignEnd) TextAlign.End else TextAlign.Start,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CodeAndStructuredViewer(state: DocumentPreviewState) {
    LineNumberedMonospaceBox(
        text = state.textContent,
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun LineNumberedMonospaceBox(
    text: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalNexoColors.current
    val lines = remember(text) { text.lines() }
    val horizScroll = rememberScrollState()

    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
            .padding(vertical = 8.dp),
    ) {
        itemsIndexed(lines) { idx, line ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 1.5.dp),
            ) {
                Text(
                    text = "${idx + 1}".padStart(4, ' '),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = colors.textSecondary.copy(alpha = 0.65f),
                    modifier = Modifier.padding(end = 10.dp),
                )
                Text(
                    text = line,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = colors.textPrimary,
                    modifier = Modifier.horizontalScroll(horizScroll),
                )
            }
        }
    }
}

@Composable
private fun BinaryMetadataFallbackCard(
    state: DocumentPreviewState,
    onOpenExternal: () -> Unit,
    onShare: () -> Unit,
) {
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(18.dp))
            .padding(24.dp),
    ) {
        DocumentTypeBadge(extension = state.document.extension, size = 64.dp)
        Spacer(Modifier.height(14.dp))
        Text(
            text = state.document.fileName,
            style = MaterialTheme.typography.titleMedium,
            color = colors.textPrimary,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "${state.document.extension.uppercase()} • ${OfficeCliExecutor.formatBytes(state.document.sizeBytes)}",
            style = MaterialTheme.typography.labelMedium,
            color = colors.accentSecondary,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = strings.previewUnsupportedBinaryHint,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onOpenExternal, shape = RoundedCornerShape(12.dp)) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(strings.menuOpenExternal)
            }
            OutlinedButton(onClick = onShare, shape = RoundedCornerShape(12.dp)) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(strings.menuShare)
            }
        }
    }
}

@Composable
private fun PreviewModeChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalNexoColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) colors.accentPrimary.copy(alpha = 0.22f) else colors.surfaceElevated)
            .border(1.dp, if (selected) colors.accentSecondary else colors.border, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Icon(icon, contentDescription = null, tint = if (selected) colors.accentSecondary else colors.textSecondary, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) colors.accentSecondary else colors.textPrimary,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

private data class SlidePalette(
    val bg: Color,
    val coverBg: Color,
    val accent: Color,
    val accentSoft: Color,
    val title: Color,
    val body: Color,
    val cardFill: Color,
    val cardBorder: Color,
    val muted: Color,
)

private fun slidePaletteFor(themeId: String): SlidePalette = when (themeId.lowercase()) {
    "minimal" -> SlidePalette(
        bg = Color(0xFFFFFFFF),
        coverBg = Color(0xFF18181B),
        accent = Color(0xFF4F46E5),
        accentSoft = Color(0xFFEEF2FF),
        title = Color(0xFF111827),
        body = Color(0xFF374151),
        cardFill = Color(0xFFF9FAFB),
        cardBorder = Color(0xFFE5E7EB),
        muted = Color(0xFF6B7280),
    )
    "dark" -> SlidePalette(
        bg = Color(0xFF0F172A),
        coverBg = Color(0xFF090D16),
        accent = Color(0xFF38BDF8),
        accentSoft = Color(0xFF1E293B),
        title = Color(0xFFF8FAFC),
        body = Color(0xFFCBD5E1),
        cardFill = Color(0xFF1E293B),
        cardBorder = Color(0xFF334155),
        muted = Color(0xFF94A3B8),
    )
    "emerald" -> SlidePalette(
        bg = Color(0xFFF0FDF4),
        coverBg = Color(0xFF064E3B),
        accent = Color(0xFF059669),
        accentSoft = Color(0xFFD1FAE5),
        title = Color(0xFF064E3B),
        body = Color(0xFF1F2937),
        cardFill = Color(0xFFFFFFFF),
        cardBorder = Color(0xFFA7F3D0),
        muted = Color(0xFF4B5563),
    )
    "warm" -> SlidePalette(
        bg = Color(0xFFFFFBEB),
        coverBg = Color(0xFF7C2D12),
        accent = Color(0xFFEA580C),
        accentSoft = Color(0xFFFFEDD5),
        title = Color(0xFF431407),
        body = Color(0xFF44403C),
        cardFill = Color(0xFFFFFFFF),
        cardBorder = Color(0xFFFED7AA),
        muted = Color(0xFF78716C),
    )
    "midnight" -> SlidePalette(
        bg = Color(0xFF0B0F19),
        coverBg = Color(0xFF05070E),
        accent = Color(0xFF8B5CF6),
        accentSoft = Color(0xFF1E1B4B),
        title = Color(0xFFF8FAFC),
        body = Color(0xFFCBD5E1),
        cardFill = Color(0xFF13192B),
        cardBorder = Color(0xFF2E2A4F),
        muted = Color(0xFF94A3B8),
    )
    "corporate" -> SlidePalette(
        bg = Color(0xFFF8FAFC),
        coverBg = Color(0xFF4C0519),
        accent = Color(0xFF9F1239),
        accentSoft = Color(0xFFFFE4E6),
        title = Color(0xFF1E293B),
        body = Color(0xFF334155),
        cardFill = Color(0xFFFFFFFF),
        cardBorder = Color(0xFFFECDD3),
        muted = Color(0xFF64748B),
    )
    "ocean" -> SlidePalette(
        bg = Color(0xFFF0FDFA),
        coverBg = Color(0xFF134E4A),
        accent = Color(0xFF0F766E),
        accentSoft = Color(0xFFCCFBF1),
        title = Color(0xFF134E4A),
        body = Color(0xFF1E293B),
        cardFill = Color(0xFFFFFFFF),
        cardBorder = Color(0xFF99F6E4),
        muted = Color(0xFF475569),
    )
    else -> SlidePalette(
        bg = Color(0xFFF8FAFC),
        coverBg = Color(0xFF0F172A),
        accent = Color(0xFF2563EB),
        accentSoft = Color(0xFFDBEAFE),
        title = Color(0xFF0F172A),
        body = Color(0xFF334155),
        cardFill = Color(0xFFFFFFFF),
        cardBorder = Color(0xFFCBD5E1),
        muted = Color(0xFF64748B),
    )
}

@Composable
private fun PptxPreviewViewer(
    slideCards: List<SlidePreviewCard>,
    documentId: String,
) {
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current
    val scope = rememberCoroutineScope()
    var activeSlideIndex by remember(documentId) { mutableIntStateOf(0) }
    val thumbListState = rememberLazyListState()
    val currentSlide = slideCards.getOrElse(activeSlideIndex) { slideCards.first() }

    LaunchedEffect(activeSlideIndex) {
        if (activeSlideIndex in slideCards.indices) {
            thumbListState.animateScrollToItem(activeSlideIndex)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Prev / Slide X of N / Next Navigation Bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(colors.card)
                .border(1.dp, colors.border, RoundedCornerShape(14.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            OutlinedButton(
                onClick = { activeSlideIndex = (activeSlideIndex - 1).coerceAtLeast(0) },
                enabled = activeSlideIndex > 0,
                shape = CircleShape,
                modifier = Modifier.defaultMinSize(minHeight = 40.dp),
            ) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = strings.previewPrevLabel, modifier = Modifier.size(18.dp))
                Text(strings.previewPrevLabel)
            }
            Text(
                text = strings.previewSlideCounterFormat(activeSlideIndex + 1, slideCards.size),
                style = MaterialTheme.typography.labelLarge,
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
            OutlinedButton(
                onClick = { activeSlideIndex = (activeSlideIndex + 1).coerceAtMost(slideCards.lastIndex) },
                enabled = activeSlideIndex < slideCards.lastIndex,
                shape = CircleShape,
                modifier = Modifier.defaultMinSize(minHeight = 40.dp),
            ) {
                Text(strings.previewNextLabel)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = strings.previewNextLabel, modifier = Modifier.size(18.dp))
            }
        }

        // Main Interactive Stage
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            PptxSlideVisualCard(
                slide = currentSlide,
                totalSlides = slideCards.size,
            )
            if (currentSlide.bullets.isNotEmpty() || currentSlide.subtitle.isNotBlank() || currentSlide.speakerNotes.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.card,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, colors.border, RoundedCornerShape(14.dp)),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(14.dp),
                    ) {
                        Text(
                            text = currentSlide.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary,
                            fontWeight = FontWeight.Bold,
                        )
                        if (currentSlide.subtitle.isNotBlank()) {
                            Text(
                                text = currentSlide.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.accentSecondary,
                            )
                        }
                        currentSlide.bullets.forEach { b ->
                            Text(
                                text = "• $b",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textPrimary,
                            )
                        }
                        currentSlide.rightBullets.forEach { b ->
                            Text(
                                text = "• $b",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                            )
                        }
                        if (currentSlide.speakerNotes.isNotBlank()) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = colors.border)
                            Text(
                                text = "Speaker Notes: ${currentSlide.speakerNotes}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Slide Thumbnail Strip
        LazyRow(
            state = thumbListState,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            itemsIndexed(slideCards, key = { _, s -> s.slideNumber }) { idx, slide ->
                val selected = idx == activeSlideIndex
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(120.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) colors.accentPrimary.copy(alpha = 0.16f) else colors.card)
                        .border(
                            width = if (selected) 2.dp else 1.dp,
                            color = if (selected) colors.accentSecondary else colors.border,
                            shape = RoundedCornerShape(12.dp),
                        )
                        .clickable {
                            activeSlideIndex = idx
                            scope.launch { thumbListState.animateScrollToItem(idx) }
                        }
                        .padding(6.dp),
                ) {
                    Text(
                        text = "${slide.slideNumber}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) colors.accentSecondary else colors.textSecondary,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = slide.title,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun PptxSlideVisualCard(
    slide: SlidePreviewCard,
    totalSlides: Int,
) {
    val p = slidePaletteFor(slide.themeId)
    val isDarkFull = slide.layoutHint == "cover" || slide.layoutHint == "section"
    val cardBg = if (isDarkFull) p.coverBg else p.bg

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(12.dp))
            .background(cardBg)
            .border(1.dp, p.cardBorder, RoundedCornerShape(12.dp)),
    ) {
        if (isDarkFull) {
            Row(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .width(10.dp)
                        .fillMaxHeight()
                        .background(p.accent),
                )
                Column(
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                ) {
                    if (slide.layoutHint == "section" && slide.subtitle.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(p.accent)
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = slide.subtitle.lines().firstOrNull().orEmpty(),
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    Text(
                        text = slide.title,
                        color = Color.White,
                        fontSize = 16.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .width(44.dp)
                            .height(3.dp)
                            .background(p.accent, RoundedCornerShape(2.dp)),
                    )
                    if (slide.layoutHint == "cover" && slide.subtitle.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = slide.subtitle,
                            color = p.accentSoft,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(p.accent),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = slide.title,
                        color = p.title,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (slide.subtitle.isNotBlank()) {
                        Text(
                            text = slide.subtitle,
                            color = p.muted,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(6.dp))

                    when (slide.layoutHint) {
                        "kpi" -> {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                slide.kpis.take(4).forEach { (value, label) ->
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(p.cardFill)
                                            .border(0.8.dp, p.cardBorder, RoundedCornerShape(6.dp))
                                            .padding(horizontal = 6.dp, vertical = 8.dp),
                                    ) {
                                        Text(
                                            text = value,
                                            color = p.accent,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (label.isNotBlank()) {
                                            Text(
                                                text = label,
                                                color = p.body,
                                                fontSize = 9.sp,
                                                textAlign = TextAlign.Center,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                            if (slide.bullets.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(p.accentSoft)
                                        .padding(6.dp),
                                ) {
                                    slide.bullets.take(3).forEach { line ->
                                        Text(
                                            text = line,
                                            color = p.title,
                                            fontSize = 9.sp,
                                            lineHeight = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }

                        "quote" -> {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(p.cardFill)
                                    .border(1.dp, p.accent, RoundedCornerShape(8.dp))
                                    .padding(10.dp),
                            ) {
                                Column(verticalArrangement = Arrangement.Center) {
                                    Text(
                                        text = "“${slide.bullets.firstOrNull().orEmpty()}”",
                                        color = p.title,
                                        fontSize = 11.sp,
                                        lineHeight = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    slide.bullets.getOrNull(1)?.let { auth ->
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = auth,
                                            color = p.accent,
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            textAlign = TextAlign.End,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }
                        }

                        "bento" -> {
                            val cards = slide.bentoCards.take(4)
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            ) {
                                cards.forEach { card ->
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(p.cardFill)
                                            .border(0.8.dp, p.cardBorder, RoundedCornerShape(6.dp))
                                            .padding(6.dp),
                                    ) {
                                        Text(
                                            text = card.title,
                                            color = p.accent,
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        card.bullets.take(3).forEach { b ->
                                            Text(
                                                text = b,
                                                color = p.body,
                                                fontSize = 8.5.sp,
                                                lineHeight = 11.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        "chart" -> {
                            val chart = slide.chartData
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1.4f)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(p.cardFill)
                                        .border(0.8.dp, p.cardBorder, RoundedCornerShape(6.dp))
                                        .padding(6.dp),
                                ) {
                                    if (chart != null && chart.values.isNotEmpty()) {
                                        val cMax = chart.values.maxOf { kotlin.math.abs(it) }.coerceAtLeast(1.0)
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            verticalAlignment = Alignment.Bottom,
                                            modifier = Modifier.fillMaxSize().padding(top = 6.dp),
                                        ) {
                                            chart.values.take(6).forEachIndexed { cIdx, v ->
                                                val hFrac = (kotlin.math.abs(v) / cMax).toFloat().coerceIn(0.12f, 1f)
                                                Column(
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.Bottom,
                                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxWidth(0.65f)
                                                            .fillMaxHeight(hFrac * 0.78f)
                                                            .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                                                            .background(CHART_PALETTE[cIdx % CHART_PALETTE.size]),
                                                    )
                                                    Text(
                                                        text = chart.categories.getOrElse(cIdx) { "" },
                                                        color = p.muted,
                                                        fontSize = 7.5.sp,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                if (slide.rightBullets.isNotEmpty()) {
                                    SlideColumnBox(
                                        lines = slide.rightBullets,
                                        palette = p,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(),
                                    )
                                }
                            }
                        }

                        "two_col" -> {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            ) {
                                SlideColumnBox(
                                    lines = slide.bullets,
                                    palette = p,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                )
                                SlideColumnBox(
                                    lines = slide.rightBullets,
                                    palette = p,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                )
                            }
                        }

                        "table" -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .border(0.8.dp, p.cardBorder, RoundedCornerShape(6.dp)),
                            ) {
                                slide.tableRows.take(5).forEachIndexed { rIdx, row ->
                                    val isHead = rIdx == 0
                                    val rowBg = when {
                                        isHead -> p.accent
                                        rIdx % 2 == 1 -> p.cardFill
                                        else -> p.accentSoft
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(rowBg)
                                            .padding(horizontal = 6.dp, vertical = 3.dp),
                                    ) {
                                        row.take(5).forEach { cell ->
                                            Text(
                                                text = cell,
                                                color = if (isHead) Color.White else p.body,
                                                fontSize = 9.sp,
                                                fontWeight = if (isHead) FontWeight.Bold else FontWeight.Normal,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .padding(end = 3.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        else -> {
                            SlideColumnBox(
                                lines = slide.bullets,
                                palette = p,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            )
                        }
                    }
                }
                Text(
                    text = "${slide.slideNumber} / $totalSlides",
                    color = p.muted,
                    fontSize = 9.sp,
                    textAlign = TextAlign.End,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun SlideColumnBox(
    lines: List<String>,
    palette: SlidePalette,
    modifier: Modifier = Modifier,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(palette.cardFill)
            .border(0.8.dp, palette.cardBorder, RoundedCornerShape(6.dp))
            .padding(8.dp),
    ) {
        lines.take(6).forEach { line ->
            Text(
                text = line,
                color = palette.body,
                fontSize = 9.5.sp,
                lineHeight = 13.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
