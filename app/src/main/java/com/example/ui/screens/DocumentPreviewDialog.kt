package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.office.SlidePreviewCard
import com.example.ui.components.MarkdownText
import com.example.ui.theme.LocalNexoColors
import com.example.ui.theme.NexoDanger
import com.example.ui.viewmodel.DocumentPreviewState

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

        Surface(
            color = colors.bg,
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surface)
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Đóng xem trước",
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
                            state.slideCards.isNotEmpty() -> "${state.slideCards.size} slides (16:9)"
                            state.pdfPages.isNotEmpty() && state.initialPage > 1 -> "Trang ${state.initialPage}"
                            else -> null
                        }
                        if (subBadge != null) {
                            Text(
                                text = subBadge,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.accentSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    IconButton(onClick = onOpenExternal) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = "Mở bằng ứng dụng ngoài",
                            tint = colors.accentSecondary,
                        )
                    }
                    IconButton(onClick = onShare) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "Chia sẻ tài liệu",
                            tint = colors.textPrimary,
                        )
                    }
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(14.dp),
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
                        state.slideCards.isNotEmpty() -> {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                items(state.slideCards, key = { it.slideNumber }) { slide ->
                                    Column {
                                        Text(
                                            text = "Slide ${slide.slideNumber} / ${state.slideCards.size}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = colors.textSecondary,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(bottom = 4.dp),
                                        )
                                        PptxSlideVisualCard(
                                            slide = slide,
                                            totalSlides = state.slideCards.size,
                                        )
                                    }
                                }
                            }
                        }
                        state.pdfPages.isNotEmpty() -> {
                            val targetIdx = (state.initialPage - 1).coerceIn(0, (state.pdfPages.size - 1).coerceAtLeast(0))
                            val pdfListState = rememberLazyListState(initialFirstVisibleItemIndex = targetIdx)
                            LaunchedEffect(state.document.id, state.initialPage, state.pdfPages.size) {
                                if (targetIdx in state.pdfPages.indices) {
                                    pdfListState.scrollToItem(targetIdx)
                                }
                            }
                            LazyColumn(
                                state = pdfListState,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                itemsIndexed(state.pdfPages) { index, bmp ->
                                    val isCited = index + 1 == state.initialPage && state.initialPage > 1
                                    Column {
                                        Text(
                                            text = "Trang ${index + 1}" + if (isCited) " •" else "",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (isCited) FontWeight.Bold else FontWeight.Normal,
                                            color = if (isCited) colors.accentSecondary else colors.textSecondary,
                                            modifier = Modifier.padding(bottom = 4.dp),
                                        )
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "Trang ${index + 1}",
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
                        else -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                MarkdownText(
                                    markdown = state.textContent.ifBlank { "(Không có nội dung văn bản)" },
                                )
                                Spacer(Modifier.height(24.dp))
                            }
                        }
                    }
                }
            }
        }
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
private fun PptxSlideVisualCard(
    slide: SlidePreviewCard,
    totalSlides: Int,
) {
    val p = slidePaletteFor(slide.themeId)
    val isCover = slide.layoutHint == "cover"
    val cardBg = if (isCover) p.coverBg else p.bg

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(12.dp))
            .background(cardBg)
            .border(1.dp, p.cardBorder, RoundedCornerShape(12.dp)),
    ) {
        if (isCover) {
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
                    if (slide.subtitle.isNotBlank()) {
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
