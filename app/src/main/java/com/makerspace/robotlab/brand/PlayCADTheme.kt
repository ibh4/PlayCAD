package com.makerspace.robotlab.brand

import androidx.compose.runtime.Composable
import com.pico.spatial.ui.design.PicoTheme

/** Shared visual language for PlayCAD: industrial studio, restrained motion, warm ceramic + orange. */
object PlayCADTheme {
    val colors = PlayCADColors
    val cornerRadiusDp = 16
    val panelMaxWidthDp = 980
    val introBrandTitleSp = 52
    val introBrandSubtitleSp = 18
    val introSloganSp = 15
}

@Composable
fun PlayCADTheme(content: @Composable () -> Unit) {
    PicoTheme(content = content)
}
