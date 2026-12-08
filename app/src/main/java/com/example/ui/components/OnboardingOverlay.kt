package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.ui.i18n.AppLanguageOption
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalNexoColors
import kotlin.math.roundToInt

enum class DiscoveryTarget {
    MODEL_PILL,
    WORKSPACE_CHIP,
    DOCS_TAB,
    DOCS_IMPORT_FAB,
}

@Composable
fun OnboardingAndDiscoveryOverlay(
    currentLangCode: String,
    targetBounds: Map<DiscoveryTarget, Rect>,
    onSelectLanguage: (String) -> Unit,
    onPrepareTargetTab: (DiscoveryTarget) -> Unit,
    onFinish: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val colors = LocalNexoColors.current
    var phase by remember { mutableIntStateOf(0) } // 0 = Welcome slides, 1 = Feature discovery spotlights
    var slideIndex by remember { mutableIntStateOf(0) }
    var spotlightIndex by remember { mutableIntStateOf(0) }

    if (phase == 0) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.72f))
                .systemBarsPadding()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(20.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = colors.surface,
                tonalElevation = 8.dp,
                modifier = Modifier
                    .widthIn(max = 440.dp)
                    .fillMaxWidth()
                    .border(1.dp, colors.border, RoundedCornerShape(26.dp)),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(22.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        NexoLogoIcon(size = 36.dp)
                        TextButton(
                            onClick = onFinish,
                            modifier = Modifier.testTag("onboarding_skip_button"),
                        ) {
                            Text(strings.onboardingSkip, color = colors.textSecondary)
                        }
                    }

                    // Quick 3-language selector right in onboarding
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    ) {
                        AppLanguageOption.entries.forEach { option ->
                            val selected = currentLangCode.equals(option.code, ignoreCase = true)
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .background(
                                        if (selected) colors.accentPrimary.copy(alpha = 0.22f)
                                        else colors.surfaceElevated,
                                    )
                                    .border(
                                        1.dp,
                                        if (selected) colors.accentSecondary else colors.border,
                                        CircleShape,
                                    )
                                    .clickable { onSelectLanguage(option.code) }
                                    .padding(vertical = 8.dp, horizontal = 6.dp),
                            ) {
                                Text(
                                    text = option.nativeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) colors.textPrimary else colors.textSecondary,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    AnimatedContent(targetState = slideIndex, label = "onboardingSlide") { idx ->
                        val (icon, title, desc) = when (idx) {
                            0 -> Triple(Icons.Rounded.Description, strings.slide1Title, strings.slide1Desc)
                            1 -> Triple(Icons.Rounded.Bolt, strings.slide2Title, strings.slide2Desc)
                            else -> Triple(Icons.Rounded.CloudDone, strings.slide3Title, strings.slide3Desc)
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(colors.accentBrush),
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(36.dp),
                                )
                            }
                            Spacer(Modifier.height(18.dp))
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.textPrimary,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = desc,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.textSecondary,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }

                    Spacer(Modifier.height(20.dp))

                    // Dots indicator
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        repeat(3) { i ->
                            Box(
                                modifier = Modifier
                                    .height(7.dp)
                                    .width(if (i == slideIndex) 22.dp else 7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (i == slideIndex) colors.accentSecondary
                                        else colors.border,
                                    ),
                            )
                        }
                    }

                    Spacer(Modifier.height(20.dp))

                    Button(
                        onClick = {
                            if (slideIndex < 2) {
                                slideIndex++
                            } else {
                                phase = 1
                                spotlightIndex = 0
                                onPrepareTargetTab(DiscoveryTarget.MODEL_PILL)
                            }
                        },
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("onboarding_next_button"),
                    ) {
                        Text(
                            text = if (slideIndex < 2) strings.onboardingNext else strings.onboardingStartTour,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
        return
    }

    // Phase 2: Interactive Spotlight Coachmarks over live UI
    val steps = listOf(
        DiscoveryTarget.MODEL_PILL to (strings.spot1Title to strings.spot1Desc),
        DiscoveryTarget.WORKSPACE_CHIP to (strings.spot2Title to strings.spot2Desc),
        DiscoveryTarget.DOCS_TAB to (strings.spot3Title to strings.spot3Desc),
        DiscoveryTarget.DOCS_IMPORT_FAB to (strings.spot4Title to strings.spot4Desc),
    )
    val currentStep = steps[spotlightIndex.coerceIn(0, steps.lastIndex)]
    val targetRect = targetBounds[currentStep.first]
    val padPx = with(LocalDensity.current) { 8.dp.toPx() }
    val pulse by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(320),
        label = "spotlightPulse",
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
    ) {
        val density = LocalDensity.current
        val maxH = with(density) { maxHeight.toPx() }
        val maxW = with(density) { maxWidth.toPx() }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val scrimColor = Color.Black.copy(alpha = 0.72f * pulse)
            if (targetRect != null && !targetRect.isEmpty) {
                val padded = Rect(
                    left = (targetRect.left - padPx).coerceAtLeast(0f),
                    top = (targetRect.top - padPx).coerceAtLeast(0f),
                    right = (targetRect.right + padPx).coerceAtMost(size.width),
                    bottom = (targetRect.bottom + padPx).coerceAtMost(size.height),
                )
                val path = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(Rect(Offset.Zero, size))
                    addRoundRect(
                        RoundRect(
                            rect = padded,
                            cornerRadius = CornerRadius(24f, 24f),
                        ),
                    )
                }
                drawPath(path = path, color = scrimColor)
                drawRoundRect(
                    color = colors.accentSecondary,
                    topLeft = Offset(padded.left, padded.top),
                    size = Size(padded.width, padded.height),
                    cornerRadius = CornerRadius(24f, 24f),
                    style = Stroke(width = 4f),
                )
            } else {
                drawRect(color = scrimColor)
            }
        }

        // Place coachmark card cleanly below target if target is in upper half, else above
        val showBelow = targetRect == null || targetRect.center.y < maxH * 0.52f
        val yOffsetPx = if (targetRect == null) {
            (maxH * 0.35f).roundToInt()
        } else if (showBelow) {
            (targetRect.bottom + padPx + with(density) { 16.dp.toPx() })
                .coerceAtMost(maxH - with(density) { 230.dp.toPx() })
                .roundToInt()
        } else {
            (targetRect.top - padPx - with(density) { 220.dp.toPx() })
                .coerceAtLeast(with(density) { 48.dp.toPx() })
                .roundToInt()
        }

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = colors.surface,
            tonalElevation = 10.dp,
            modifier = Modifier
                .offset { IntOffset(0, yOffsetPx) }
                .padding(horizontal = 20.dp)
                .fillMaxWidth()
                .widthIn(max = maxW.dp)
                .border(1.dp, colors.accentSecondary.copy(alpha = 0.7f), RoundedCornerShape(20.dp)),
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = colors.accentSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${spotlightIndex + 1}/${steps.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.accentSecondary,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onFinish) {
                        Text(strings.onboardingSkip, color = colors.textSecondary)
                    }
                }
                Text(
                    text = currentStep.second.first,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = currentStep.second.second,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                )
                Spacer(Modifier.height(14.dp))
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Button(
                        onClick = {
                            if (spotlightIndex < steps.lastIndex) {
                                spotlightIndex++
                                onPrepareTargetTab(steps[spotlightIndex].first)
                            } else {
                                onFinish()
                            }
                        },
                        shape = CircleShape,
                        modifier = Modifier.testTag("coachmark_next_button"),
                    ) {
                        Text(
                            if (spotlightIndex < steps.lastIndex) strings.onboardingNext
                            else strings.onboardingDone,
                        )
                    }
                }
            }
        }
    }
}
