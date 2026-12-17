package com.makerspace.robotlab.brand

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text

/**
 * PlayCAD wordmark: "Play" in ceramic white, "CAD" in engineering orange.
 * The Chinese name 玩造CAD uses the same two brand colours: 玩造 in ceramic white, CAD in orange.
 */
@Composable
fun PlayCADLogo(
    modifier: Modifier = Modifier,
    textSize: TextUnit = 22.sp,
    letterSpacing: TextUnit = 1.sp,
    subtitleSize: TextUnit = 9.sp,
    showSubtitle: Boolean = true,
    subtitleWeight: FontWeight = FontWeight.Bold,
    horizontal: Boolean = false,
) {
    if (horizontal) {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Wordmark(textSize, letterSpacing)
            if (showSubtitle) {
                ChineseWordmark(subtitleSize, subtitleWeight, subtitleSize.value * 0.16f)
            }
        }
    } else {
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Wordmark(textSize, letterSpacing)
            if (showSubtitle) {
                ChineseWordmark(subtitleSize, subtitleWeight, subtitleSize.value * 0.16f)
            }
        }
    }
}

@Composable
private fun Wordmark(textSize: TextUnit, letterSpacing: TextUnit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = BrandStrings.APP_PLAY,
            color = PlayCADColors.Ceramic,
            fontSize = textSize,
            fontWeight = FontWeight.Bold,
            letterSpacing = letterSpacing,
        )
        Text(
            text = BrandStrings.APP_CAD,
            color = PlayCADColors.Orange,
            fontSize = textSize,
            fontWeight = FontWeight.Bold,
            letterSpacing = letterSpacing,
        )
    }
}

@Composable
fun ChineseWordmark(
    textSize: TextUnit,
    fontWeight: FontWeight = FontWeight.Bold,
    letterSpacingValue: Float = 0f,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = BrandStrings.APP_NAME_CN_PREFIX,
            color = PlayCADColors.Ceramic,
            fontSize = textSize,
            fontWeight = fontWeight,
            letterSpacing = letterSpacingValue.sp,
        )
        Text(
            text = BrandStrings.APP_CAD,
            color = PlayCADColors.Orange,
            fontSize = textSize,
            fontWeight = fontWeight,
            letterSpacing = letterSpacingValue.sp,
        )
    }
}
