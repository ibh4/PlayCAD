package com.makerspace.robotlab.intro

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.makerspace.robotlab.brand.BrandStrings
import com.makerspace.robotlab.brand.ChineseWordmark
import com.makerspace.robotlab.brand.PlayCADColors
import com.makerspace.robotlab.brand.PlayCADLogo
import com.makerspace.robotlab.brand.PlayCADTheme
import com.makerspace.robotlab.state.StudioController
import com.pico.spatial.ui.design.Text

@Composable
fun IntroBackdrop(alpha: Float) {
    if (alpha <= 0.001f) return
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = alpha.coerceIn(0f, 1f) }
            .background(
                Brush.verticalGradient(
                    0.0f to PlayCADColors.IntroBackdropTop,
                    0.58f to Color(0xFF12161C),
                    1.0f to PlayCADColors.IntroBackdropBottom,
                )
            )
    ) {
        // Soft engineering-blue glow near the far horizon, kept extremely subtle.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.42f to Color(0x1438BDF8),
                        0.58f to Color(0x0DFF6B21),
                        1.0f to Color(0x66000000),
                    )
                )
        )
        // Restrained studio pool of light under the robot stage.
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(0.92f)
                .height(300.dp)
                .background(
                    Brush.radialGradient(
                        0.0f to Color(0x2E2B3A4D),
                        0.55f to Color(0x141E2835),
                        1.0f to Color(0x00161B22),
                    )
                )
        )
    }
}

@Composable
fun IntroOverlay(
    controller: StudioController,
    intro: IntroController,
) {
    val state = intro.state
    val frame = intro.frame
    val ui = frame.ui
    val tf = intro.transitionFrame

    Box(Modifier.fillMaxSize()) {
        if (state == IntroState.LOADING) {
            IntroLoadingContent(controller, intro)
        } else {
            val inTransition = state == IntroState.ENTER_WORKSPACE
            val brandMultiplier = if (inTransition) (tf?.brandOutAlpha ?: 0f) else 1f
            val brandScale = if (inTransition) (tf?.brandOutScale ?: 1f) else 1f
            val brandOffsetY = if (inTransition) (tf?.brandOutOffsetY ?: 0f) else 0f

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = IntroConfig.BRAND_COLUMN_TOP_DP.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
            Column(
                modifier = Modifier
                    // Soft radial readability halo only behind the brand block; the window background
                    // itself stays fully transparent so the real space remains visible.
                    .drawBehind {
                        val a = brandMultiplier.coerceIn(0f, 1f)
                        if (a > 0.01f) {
                            drawRect(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        Color(0xC20D1116).copy(alpha = 0.76f * a),
                                        Color(0x800D1116).copy(alpha = 0.42f * a),
                                        Color(0x000D1116),
                                    ),
                                    center = center,
                                    radius = size.minDimension * 0.52f,
                                )
                            )
                        }
                    }
                    .padding(horizontal = 48.dp, vertical = 36.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // ---------------- PlayCAD wordmark
                Box(
                    Modifier.graphicsLayer {
                        alpha = (ui.titleAlpha * brandMultiplier).coerceIn(0f, 1f)
                        scaleX = ui.titleScale * brandScale
                        scaleY = ui.titleScale * brandScale
                        translationY = (ui.titleOffsetY + brandOffsetY) * density
                    }
                ) {
                    PlayCADLogo(
                        textSize = IntroConfig.TITLE_SP.sp,
                        letterSpacing = 1.5.sp,
                        showSubtitle = false,
                    )
                }
                Spacer(Modifier.height(4.dp))
                // ---------------- 玩造CAD (two brand colours: 玩造 ceramic white, CAD engineering orange)
                Box(
                    Modifier.graphicsLayer {
                        alpha = (ui.subtitleAlpha * brandMultiplier).coerceIn(0f, 1f)
                        translationY = (ui.subtitleOffsetY + brandOffsetY * 0.8f) * density
                    }
                ) {
                    ChineseWordmark(
                        textSize = IntroConfig.SUBTITLE_SP.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacingValue = 4f,
                    )
                }
                Spacer(Modifier.height(18.dp))
                // ---------------- slogan (white + orange)
                Box(
                    Modifier.graphicsLayer {
                        alpha = (ui.sloganAlpha * brandMultiplier).coerceIn(0f, 1f)
                        translationY = (ui.sloganOffsetY + brandOffsetY * 0.6f) * density
                    }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = BrandStrings.SLOGAN_CN_PART1,
                            color = PlayCADColors.Ceramic,
                            fontSize = IntroConfig.SLOGAN_SP.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.sp,
                        )
                        Text(
                            text = BrandStrings.SLOGAN_CN_PART2,
                            color = PlayCADColors.Ceramic,
                            fontSize = IntroConfig.SLOGAN_SP.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                        )
                    }
                }
                Spacer(Modifier.height(22.dp))
                // ---------------- primary action
                Box(
                    Modifier.graphicsLayer {
                        alpha = (ui.buttonAlpha * brandMultiplier).coerceIn(0f, 1f)
                        val s = ui.buttonScale * brandScale
                        scaleX = s
                        scaleY = s
                        translationY = (ui.buttonOffsetY + brandOffsetY * 0.4f) * density
                    }
                ) {
                    IntroStartButton(
                        onClick = { intro.startEnterWorkspace() },
                        enabled = !inTransition,
                    )
                }
                // ---------------- Easter egg speech chip
                val easterText = intro.easterText
                if (easterText != null && intro.easterAlpha > 0.01f) {
                    Spacer(Modifier.height(16.dp))
                    Box(
                        Modifier
                            .graphicsLayer {
                                alpha = intro.easterAlpha
                                translationY = (1f - intro.easterAlpha) * 8f * density
                            }
                            .background(
                                PlayCADColors.Graphite.copy(alpha = 0.86f),
                                RoundedCornerShape(50),
                            )
                            .border(1.dp, PlayCADColors.Orange.copy(alpha = 0.55f), RoundedCornerShape(50))
                            .padding(horizontal = 20.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = easterText,
                            color = PlayCADColors.Ceramic,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            }
        }

        // ---------------- Skip button (top right, minimal)
        val skipAlpha = when {
            state == IntroState.LOADING -> 0.85f
            state == IntroState.ENTER_WORKSPACE -> tf?.skipAlpha ?: 0f
            else -> ui.skipAlpha * 0.9f
        }
        if (skipAlpha > 0.01f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                contentAlignment = Alignment.TopEnd,
            ) {
                SkipButton(
                    alpha = skipAlpha,
                    onClick = { intro.skipIntro() },
                )
            }
        }
    }
}

@Composable
private fun IntroStartButton(
    onClick: () -> Unit,
    enabled: Boolean,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    var hovered by remember { mutableStateOf(false) }
    val targetScale = when {
        pressed -> 0.965f
        hovered -> 1.035f
        else -> 1f
    }
    val scale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = tween(durationMillis = if (pressed) 90 else 160),
        label = "introStartScale",
    )
    val bg = if (pressed) Color(0xFFFF8345) else if (hovered) Color(0xFFFF7A35) else PlayCADColors.Orange
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        when (event.type) {
                            PointerEventType.Enter -> hovered = true
                            PointerEventType.Exit -> hovered = false
                            else -> {}
                        }
                    }
                }
            }
            .background(bg, shape)
            .border(
                width = if (hovered) 1.5.dp else 1.dp,
                color = if (hovered) PlayCADColors.Ceramic.copy(alpha = 0.85f) else Color(0x33FFFFFF),
                shape = shape,
            )
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .semantics {
                contentDescription = BrandStrings.INTRO_START
                role = Role.Button
            }
            .padding(horizontal = 30.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = BrandStrings.INTRO_START,
            color = PlayCADColors.OnOrange,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp,
        )
    }
}

@Composable
private fun SkipButton(
    alpha: Float,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .graphicsLayer { this.alpha = alpha.coerceIn(0f, 1f) }
            .background(PlayCADColors.Graphite.copy(alpha = 0.55f), RoundedCornerShape(50))
            .border(1.dp, PlayCADColors.Line, RoundedCornerShape(50))
            .clickable { onClick() }
            .semantics {
                contentDescription = BrandStrings.INTRO_SKIP
                role = Role.Button
            }
            .padding(horizontal = 13.dp, vertical = 6.dp),
    ) {
        Text(
            text = BrandStrings.INTRO_SKIP,
            color = PlayCADColors.CeramicMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.4.sp,
        )
    }
}

@Composable
private fun IntroLoadingContent(
    controller: StudioController,
    intro: IntroController,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            PlayCADLogo(
                textSize = 40.sp,
                letterSpacing = 1.2.sp,
                subtitleSize = 20.sp,
                showSubtitle = true,
            )
            Spacer(Modifier.height(18.dp))
            if (controller.loadState == "error") {
                Text(
                    text = BrandStrings.INTRO_LOAD_FAILED,
                    color = PlayCADColors.Danger,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = controller.loadError ?: BrandStrings.INTRO_LOADING_ERROR,
                    color = PlayCADColors.CeramicMuted,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                IntroFallbackButton(BrandStrings.INTRO_RETRY, accent = true) {
                    controller.retryModelLoad()
                }
                Spacer(Modifier.height(8.dp))
                IntroFallbackButton(BrandStrings.INTRO_DEGRADE_ENTER, accent = false) {
                    controller.enterWorkspaceWithoutModel()
                }
            } else {
                Text(
                    text = BrandStrings.INTRO_LOADING,
                    color = PlayCADColors.Ceramic,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 1.sp,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = BrandStrings.INTRO_LOAD_HINT,
                    color = PlayCADColors.CeramicMuted.copy(alpha = 0.7f),
                    fontSize = 10.sp,
                )
            }
        }
    }
}

@Composable
private fun IntroFallbackButton(label: String, accent: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    val bg = if (accent) PlayCADColors.Orange else PlayCADColors.DeepGray
    val fg = if (accent) PlayCADColors.OnOrange else PlayCADColors.Ceramic
    Box(
        Modifier
            .background(bg, shape)
            .border(1.dp, if (accent) PlayCADColors.Orange else PlayCADColors.LineStrong, shape)
            .clickable { onClick() }
            .semantics {
                contentDescription = label
                role = Role.Button
            }
            .padding(horizontal = 18.dp, vertical = 9.dp),
    ) {
        Text(text = label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}
