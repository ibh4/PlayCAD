package com.makerspace.robotlab.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.makerspace.robotlab.brand.BrandStrings
import com.makerspace.robotlab.brand.PlayCADColors
import com.makerspace.robotlab.brand.PlayCADLogo
import com.makerspace.robotlab.state.StudioController
import com.makerspace.robotlab.state.StudioTab
import com.pico.spatial.ui.design.Text

/** Settings & About sheet: brand introduction, replay intro, launch skip and mute toggles. */
@Composable
fun SettingsOverlay(controller: StudioController) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xD90A0D11))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { controller.closeSettings() },
            ),
        contentAlignment = Alignment.Center,
    ) {
        val shape = RoundedCornerShape(20.dp)
        Column(
            Modifier
                .widthIn(max = 430.dp)
                .fillMaxWidth(0.82f)
                .heightIn(max = 520.dp)
                .clip(shape)
                .background(PlayCADColors.Panel)
                .border(1.dp, PlayCADColors.LineStrong, shape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlayCADLogo(textSize = 28.sp, letterSpacing = 1.sp, subtitleSize = 15.sp, showSubtitle = true)
                SettingsActionButton(BrandStrings.SETTINGS_CLOSE) { controller.closeSettings() }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                BrandStrings.SLOGAN_CN,
                color = PlayCADColors.Ceramic.copy(alpha = 0.92f),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                BrandStrings.SLOGAN_EN,
                color = PlayCADColors.Orange,
                fontSize = 16.sp,
                letterSpacing = 0.6.sp,
            )
            Spacer(Modifier.height(10.dp))
            SettingsSection(BrandStrings.SETTINGS_SECTION_ABOUT)
            Text(
                BrandStrings.SETTINGS_ABOUT_BODY,
                color = PlayCADColors.Ceramic.copy(alpha = 0.86f),
                fontSize = 16.sp,
                lineHeight = 22.sp,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                BrandStrings.SETTINGS_ABOUT_CREDIT,
                color = PlayCADColors.CeramicMuted.copy(alpha = 0.78f),
                fontSize = 16.sp,
                lineHeight = 22.sp,
            )
            Spacer(Modifier.height(10.dp))
            SettingsSection(BrandStrings.SETTINGS_SECTION_INTRO)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SettingsActionButton(BrandStrings.SETTINGS_REPLAY_INTRO, accent = true) { controller.replayIntro() }
                Text(
                    BrandStrings.SETTINGS_SKIP_INTRO_NOTE,
                    color = PlayCADColors.CeramicMuted.copy(alpha = 0.72f),
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(6.dp))
            ToggleRow(
                label = BrandStrings.SETTINGS_SKIP_INTRO,
                checked = controller.skipIntroOnLaunch,
                onToggle = { controller.updateSkipIntroOnLaunch(!controller.skipIntroOnLaunch) },
            )
            Spacer(Modifier.height(10.dp))
            SettingsSection(BrandStrings.SETTINGS_SECTION_AUDIO)
            ToggleRow(
                label = BrandStrings.SETTINGS_MUTE,
                checked = controller.muted,
                onToggle = { controller.updateMuted(!controller.muted) },
            )
            Text(
                BrandStrings.SETTINGS_MUTE_NOTE,
                color = PlayCADColors.CeramicMuted.copy(alpha = 0.68f),
                fontSize = 16.sp,
                lineHeight = 22.sp,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                BrandStrings.SETTINGS_VERSION,
                color = PlayCADColors.CeramicMuted.copy(alpha = 0.6f),
                fontSize = 16.sp,
                letterSpacing = 0.4.sp,
            )
        }
    }
}

@Composable
private fun SettingsSection(title: String) {
    Text(
        title,
        color = PlayCADColors.Orange,
        fontSize = 16.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp,
    )
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun SettingsActionButton(label: String, accent: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(9.dp)
    val bg = if (accent) PlayCADColors.Orange else PlayCADColors.DeepGray
    val fg = if (accent) PlayCADColors.OnOrange else PlayCADColors.Ceramic
    Box(
        Modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, if (accent) PlayCADColors.Orange else PlayCADColors.Line, shape)
            .clickable { onClick() }
            .semantics {
                contentDescription = label
                role = Role.Button
            }
            .padding(horizontal = 11.dp, vertical = 6.dp),
    ) {
        Text(label, color = fg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(PlayCADColors.PanelSoft)
            .border(1.dp, PlayCADColors.Line, RoundedCornerShape(10.dp))
            .clickable { onToggle() }
            .semantics {
                contentDescription = label
                role = Role.Button
            }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = PlayCADColors.Ceramic, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (checked) "开" else "关",
                color = if (checked) PlayCADColors.Orange else PlayCADColors.CeramicMuted,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Box(
                Modifier
                    .size(width = 30.dp, height = 16.dp)
                    .clip(CircleShape)
                    .background(if (checked) PlayCADColors.Orange else PlayCADColors.DeepGray)
                    .border(1.dp, if (checked) PlayCADColors.Orange else PlayCADColors.Line, CircleShape)
                    .padding(2.dp),
                contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                Box(
                    Modifier
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(if (checked) PlayCADColors.OnOrange else PlayCADColors.CeramicMuted)
                )
            }
        }
    }
}

@Composable
fun DegradedModelBanner(controller: StudioController) {
    Row(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0x33FF5B45))
            .border(1.dp, PlayCADColors.Danger, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "三维模型未载入：${controller.loadError ?: "未知错误"}",
            color = PlayCADColors.Ceramic,
            fontSize = 16.sp,
            modifier = Modifier.widthIn(max = 220.dp),
        )
        SettingsActionButton(BrandStrings.INTRO_RETRY) { controller.retryModelLoad() }
    }
}
