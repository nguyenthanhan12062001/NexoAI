package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.LocalChatTypography
import com.example.ui.theme.LocalNexoColors
import com.example.ui.theme.NexoMonoFont

private val CITATION_REGEX = Regex(
    """\[([^\[\]\n\r]+\.(?:pdf|docx?|xlsx?|pptx?|csv|md|txt)(?:#p\d+|![^\[\]\n\r]+)?)\]""",
    RegexOption.IGNORE_CASE,
)

private sealed interface MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Paragraph(val text: String) : MdBlock
    data class Bullet(val text: String, val marker: String = "•") : MdBlock
    data class Blockquote(val text: String) : MdBlock
    data object Divider : MdBlock
    data class CodeBlock(val lang: String, val code: String) : MdBlock
    data class TableBlock(val headers: List<String>, val rows: List<List<String>>) : MdBlock
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MarkdownText(
    markdown: String,
    textColor: Color = LocalNexoColors.current.textPrimary,
    modifier: Modifier = Modifier,
    fontFamilyOverride: FontFamily? = null,
    fontScaleOverride: Float? = null,
    enableSelection: Boolean = true,
    onCitationClick: ((String) -> Unit)? = null,
) {
    val blocks = remember(markdown) {
        runCatching { parseMarkdownBlocks(markdown) }.getOrElse { listOf(MdBlock.Paragraph(markdown)) }
    }
    val citations = remember(markdown, onCitationClick != null) {
        if (onCitationClick == null) emptyList()
        else CITATION_REGEX.findAll(markdown).map { it.groupValues[1].trim() }.distinct().toList()
    }
    val colors = LocalNexoColors.current
    val chatTypo = LocalChatTypography.current
    val activeFamily = fontFamilyOverride ?: chatTypo.fontFamily
    val scale = fontScaleOverride ?: chatTypo.fontScale
    val clipboard = LocalClipboardManager.current

    fun scaledSp(base: Float) = (base * scale).sp

    val content: @Composable (Modifier) -> Unit = { colModifier ->
        Column(modifier = colModifier, verticalArrangement = Arrangement.spacedBy(9.dp)) {
            blocks.forEach { block ->
                when (block) {
                    is MdBlock.Heading -> {
                        val style = when (block.level) {
                            1 -> MaterialTheme.typography.titleLarge.copy(
                                fontFamily = activeFamily,
                                fontSize = scaledSp(20f),
                                lineHeight = scaledSp(26f),
                            )
                            2 -> MaterialTheme.typography.titleMedium.copy(
                                fontFamily = activeFamily,
                                fontSize = scaledSp(17f),
                                lineHeight = scaledSp(23f),
                            )
                            else -> MaterialTheme.typography.bodyLarge.copy(
                                fontFamily = activeFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = scaledSp(15.5f),
                                lineHeight = scaledSp(22f),
                            )
                        }
                        Text(
                            text = parseInlineStyles(block.text, colors.accentSecondary, colors.surfaceElevated),
                            style = style,
                            color = textColor,
                            modifier = Modifier.padding(top = if (block.level <= 2) 2.dp else 0.dp),
                        )
                    }
                    is MdBlock.Paragraph -> {
                        Text(
                            text = parseInlineStyles(block.text, colors.accentSecondary, colors.surfaceElevated),
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontFamily = activeFamily,
                                fontSize = scaledSp(15.5f),
                                lineHeight = scaledSp(23f),
                            ),
                            color = textColor,
                        )
                    }
                    is MdBlock.Bullet -> {
                        val bodyStyle = MaterialTheme.typography.bodyLarge.copy(
                            fontFamily = activeFamily,
                            fontSize = scaledSp(15.5f),
                            lineHeight = scaledSp(23f),
                        )
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = block.marker,
                                style = bodyStyle,
                                color = colors.accentSecondary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.width(20.dp),
                            )
                            Text(
                                text = parseInlineStyles(block.text, colors.accentSecondary, colors.surfaceElevated),
                                style = bodyStyle,
                                color = textColor,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    is MdBlock.Blockquote -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.surfaceElevated.copy(alpha = 0.55f))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(20.dp)
                                    .clip(CircleShape)
                                    .background(colors.accentSecondary),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = parseInlineStyles(block.text, colors.accentSecondary, colors.surfaceElevated),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = activeFamily,
                                    fontSize = scaledSp(14.5f),
                                    lineHeight = scaledSp(21f),
                                ),
                                color = colors.textSecondary,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    is MdBlock.Divider -> {
                        HorizontalDivider(
                            color = colors.border.copy(alpha = 0.7f),
                            thickness = 0.8.dp,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                    }
                    is MdBlock.CodeBlock -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.surfaceSubtle)
                                .border(1.dp, colors.border.copy(alpha = 0.85f), RoundedCornerShape(12.dp)),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(colors.surfaceElevated)
                                    .padding(horizontal = 12.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    text = block.lang.ifBlank { "code" }.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.accentSecondary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                IconButton(
                                    onClick = { clipboard.setText(AnnotatedString(block.code)) },
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = "Copy code",
                                        tint = colors.textSecondary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(12.dp),
                            ) {
                                Text(
                                    text = block.code,
                                    fontFamily = NexoMonoFont,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        lineHeight = 19.sp,
                                    ),
                                    color = textColor,
                                )
                            }
                        }
                    }
                    is MdBlock.TableBlock -> {
                        val scroll = rememberScrollState()
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.card)
                                .border(1.dp, colors.border.copy(alpha = 0.85f), RoundedCornerShape(12.dp))
                                .horizontalScroll(scroll),
                        ) {
                            Row(
                                modifier = Modifier
                                    .background(colors.surfaceElevated)
                                    .padding(vertical = 8.dp, horizontal = 12.dp),
                            ) {
                                block.headers.forEach { header ->
                                    Text(
                                        text = header,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = textColor,
                                        modifier = Modifier
                                            .width(132.dp)
                                            .padding(end = 8.dp),
                                    )
                                }
                            }
                            block.rows.forEachIndexed { rIdx, row ->
                                HorizontalDivider(color = colors.border.copy(alpha = 0.65f), thickness = 0.6.dp)
                                Row(
                                    modifier = Modifier
                                        .background(
                                            if (rIdx % 2 == 1) colors.surfaceSubtle.copy(alpha = 0.65f)
                                            else Color.Transparent,
                                        )
                                        .padding(vertical = 8.dp, horizontal = 12.dp),
                                ) {
                                    block.headers.indices.forEach { idx ->
                                        Text(
                                            text = row.getOrElse(idx) { "" },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = textColor,
                                            modifier = Modifier
                                                .width(132.dp)
                                                .padding(end = 8.dp),
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                    }
                }
            }
            if (citations.isNotEmpty() && onCitationClick != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                ) {
                    citations.take(6).forEach { cite ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colors.accentPrimary.copy(alpha = 0.14f))
                                .border(1.dp, colors.accentSecondary.copy(alpha = 0.45f), CircleShape)
                                .clickable { onCitationClick(cite) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Description,
                                contentDescription = cite,
                                tint = colors.accentSecondary,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = cite,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.textPrimary,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }

    if (enableSelection) {
        SelectionContainer(modifier = modifier) {
            content(Modifier)
        }
    } else {
        content(modifier)
    }
}

private fun parseInlineStyles(
    text: String,
    accentColor: Color,
    codeBg: Color,
): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end != -1) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(text.substring(i + 2, end))
                    }
                    i = end + 2
                } else {
                    append("**")
                    i += 2
                }
            }
            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end != -1) {
                    withStyle(
                        SpanStyle(
                            fontFamily = NexoMonoFont,
                            background = codeBg,
                            color = accentColor,
                        ),
                    ) {
                        append(" ${text.substring(i + 1, end)} ")
                    }
                    i = end + 1
                } else {
                    append('`')
                    i++
                }
            }
            text[i] == '*' && (i + 1 < text.length && text[i + 1] != ' ') -> {
                val end = text.indexOf('*', i + 1)
                if (end != -1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(text.substring(i + 1, end))
                    }
                    i = end + 1
                } else {
                    append('*')
                    i++
                }
            }
            else -> {
                append(text[i])
                i++
            }
        }
    }
}

private fun parseMarkdownBlocks(input: String): List<MdBlock> {
    val lines = input.lines()
    val blocks = mutableListOf<MdBlock>()
    var i = 0
    val paraBuffer = mutableListOf<String>()

    fun flushPara() {
        if (paraBuffer.isNotEmpty()) {
            blocks.add(MdBlock.Paragraph(paraBuffer.joinToString("\n")))
            paraBuffer.clear()
        }
    }

    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()
        when {
            trimmed.startsWith("```") -> {
                flushPara()
                val lang = trimmed.removePrefix("```").trim()
                val codeLines = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    codeLines.add(lines[i])
                    i++
                }
                blocks.add(MdBlock.CodeBlock(lang, codeLines.joinToString("\n")))
            }
            trimmed.startsWith("|") && i + 1 < lines.size && lines[i + 1].trim().startsWith("|") -> {
                flushPara()
                val tableLines = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith("|")) {
                    tableLines.add(lines[i].trim())
                    i++
                }
                i--
                val parsed = tableLines
                    .filterNot { it.matches(Regex("""^\|[\s\-:|]+\|$""")) }
                    .map { row -> row.trim('|').split('|').map { it.trim() } }
                if (parsed.isNotEmpty()) {
                    blocks.add(MdBlock.TableBlock(parsed.first(), parsed.drop(1)))
                }
            }
            trimmed.isEmpty() -> flushPara()
            trimmed.matches(Regex("""^([-*_])\1{2,}$""")) -> {
                flushPara()
                blocks.add(MdBlock.Divider)
            }
            trimmed.startsWith(">") -> {
                flushPara()
                val quoteLines = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    quoteLines.add(lines[i].trim().removePrefix(">").trim())
                    i++
                }
                i--
                blocks.add(MdBlock.Blockquote(quoteLines.joinToString("\n")))
            }
            trimmed.startsWith("### ") -> {
                flushPara()
                blocks.add(MdBlock.Heading(3, trimmed.removePrefix("### ").trim()))
            }
            trimmed.startsWith("## ") -> {
                flushPara()
                blocks.add(MdBlock.Heading(2, trimmed.removePrefix("## ").trim()))
            }
            trimmed.startsWith("# ") -> {
                flushPara()
                blocks.add(MdBlock.Heading(1, trimmed.removePrefix("# ").trim()))
            }
            trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                flushPara()
                blocks.add(MdBlock.Bullet(trimmed.drop(2).trim(), "•"))
            }
            trimmed.matches(Regex("""^\d+\.\s+.*""")) -> {
                flushPara()
                val dotIdx = trimmed.indexOf('.')
                blocks.add(
                    MdBlock.Bullet(
                        text = trimmed.substring(dotIdx + 1).trim(),
                        marker = trimmed.substring(0, dotIdx + 1),
                    ),
                )
            }
            else -> paraBuffer.add(line)
        }
        i++
    }
    flushPara()
    return blocks
}
