package com.makerspace.robotlab.ui

import android.app.Activity
import com.makerspace.robotlab.room.*
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.OpenStageResult
import com.pico.spatial.ui.platform.containers.StageStyle
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import android.content.Context
import android.content.pm.PackageManager
import com.makerspace.robotlab.room.HAND_PERMISSION
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.makerspace.robotlab.brand.PlayCADColors
import com.makerspace.robotlab.data.Go2Catalog
import com.makerspace.robotlab.data.PartSpec
import com.makerspace.robotlab.gallery.GalleryCatalog
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import com.makerspace.robotlab.robot.Go2Kinematics
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.hoverable
import androidx.compose.ui.res.painterResource
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.composed
import com.makerspace.robotlab.intro.IntroOverlay
import com.makerspace.robotlab.intro.IntroState
import com.makerspace.robotlab.robot.ExplodeScope
import com.makerspace.robotlab.robot.LegId
import com.makerspace.robotlab.robot.MotionClip
import com.makerspace.robotlab.state.StudioController
import com.makerspace.robotlab.state.StudioTab
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.ui.design.Slider
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

// Whole-space zoom: paired with defaultsize=1920dp this scales the entire 2D+3D app ~1.5x
// closer to the user while preserving the verified internal composition.
private const val UI_SCALE = 2.78f

/** PlayCAD design tokens (legacy alias kept so existing feature screens share the palette). */
object MS {
    val Graphite = PlayCADColors.Graphite
    val GraphiteDeep = PlayCADColors.GraphiteDeep
    val Panel = PlayCADColors.Panel
    val PanelSoft = PlayCADColors.PanelSoft
    val Line = PlayCADColors.Line
    val WarmWhite = PlayCADColors.Ceramic
    val Muted = PlayCADColors.CeramicMuted
    val Orange = PlayCADColors.Orange
    val OrangeSoft = PlayCADColors.OrangeSoft
    val Danger = PlayCADColors.Danger
    val Green = PlayCADColors.Mint
    val Blue = PlayCADColors.ElectricBlue
}

@Composable
fun MakerSpaceApp(controller: StudioController) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(controller) {
        controller.applyDebugIntent(findHostActivity(context)?.intent)
        try {
            val raw = android.provider.Settings.Global.getString(
                context.applicationContext.contentResolver,
                "playcad_intro_debug",
            )
            controller.applyDebugSetting(raw)
        } catch (_: Throwable) {
        }
        while (true) {
            withFrameNanos { frameNanos ->
                controller.onFrame(frameNanos)
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose { controller.dispose() }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> controller.onHostPause()
                Lifecycle.Event.ON_RESUME -> controller.onHostResume()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val intro = controller.intro
    val introActive = intro.active
    val introState = intro.state
    val transition = intro.transitionFrame
    // Intro is fully transparent (real space / passthrough visible). Only when entering the
    // workspace does the graphite workbench backdrop fade in behind the panels.
    val room = RoomSession.current
    val stageScope=rememberCoroutineScope()
    val navigator=LocalSpatialNavigator.current
    val enterRoom: (Boolean) -> Unit = { firstPerson ->
        if(RoomSession.current==null) stageScope.launch {
            val p=Placement(controller.chosen,firstPerson)
            RoomSession.current=p
            RoomSession.warning=null
            controller.hideForRoom(true)
            try {
                val result=navigator.openStage(ROOM_STAGE,style=StageStyle.Mixed)
                if(result !is OpenStageResult.Allowed) {
                    android.util.Log.w("PlayCADRoom","Open result $result")
                    RoomSession.warning="无法进入室内模式，请检查系统空间权限。"
                    RoomSession.finish(p)
                }
            } catch(t:Exception) {
                android.util.Log.e("PlayCADRoom","Cannot open stage",t)
                RoomSession.warning="未能开启室内模式，请重试。"
                RoomSession.finish(p)
            }
        }
    }
    LaunchedEffect(room,controller.exhibitState,controller.loadState) {
        controller.hideForRoom(room!=null)
    }
    val workspaceBackdropAlpha = when {
        room != null -> 0f
        !introActive -> 1f
        introState == IntroState.ENTER_WORKSPACE -> 1f - (transition?.introBackdropAlpha ?: 1f)
        else -> 0f
    }
    Box(modifier = Modifier.fillMaxSize()) {
        // 2D backdrop must be composed BEFORE SpatialView so the 3D robot renders in front of it.
        WorkspaceBackdrop(workspaceBackdropAlpha, controller.tab != StudioTab.GALLERY)
        if (introActive && transition != null) {
            val d=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density * UI_SCALE, d.fontScale)) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha=transition.chrome.library }) {
                    Library(controller, ((intro.transitionProgress-.86f)/.14f).coerceIn(0f,1f))
                }
            }
        }
        key(controller.loadAttempt) {
            SpatialView(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectSpatialTapGesture(context = context, targetedToEntity = TargetEntity.any()) { tap ->
                            val name = tap.targetEntity?.getName()
                            if(controller.wearing) {
                                controller.armDemo?.let { it.select(!it.mechanical) }
                                return@detectSpatialTapGesture
                            }
                            if (controller.isolatedOpen || controller.studyPart!=null || name=="rotate_handle") {
                                controller.autoRotate=!controller.autoRotate
                                return@detectSpatialTapGesture
                            }
                            if (name?.startsWith("study_")==true) controller.inspectStudyPart(name.removePrefix("study_"))
                            val partId = controller.rig.partFromHitName(name)
                            if (partId != null) {
                                if (controller.intro.active) {
                                    controller.intro.onRobotTapped()
                                } else {
                                    controller.onPartTapped(partId)
                                }
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectSpatialDragGesture(context = context, targetedToEntity = TargetEntity.any()) { drag ->
                            if (!controller.intro.active) {
                                controller.autoRotate=false
                                if(controller.wearing) controller.armDemo?.playing=false
                                controller.rotateVisible(drag.dragAmount.x*.16f,drag.dragAmount.y*.16f)
                            }
                        }
                    },
                initial = { content, _ ->
                    try {
                        val entity = withContext(Dispatchers.IO) {
                            Entity.load("asset://${Go2Catalog.GLB_ASSET}")
                        }
                        controller.bindRig(content, entity)
                    } catch (t: Throwable) {
                        controller.onLoadError(t.message ?: "GLB 加载失败")
                    }
                }
            )
        }

        val baseDensity = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(baseDensity.density * UI_SCALE, baseDensity.fontScale)
        ) {
            if (introActive) {
                IntroOverlay(controller, intro)
            }
            if (room != null) {
                RoomControls(room)
            } else if (!introActive) {
                WorkspaceScreen(controller,enterRoom)
            }
            if (controller.settingsOpen) {
                SettingsOverlay(controller)
            }
        }
    }
}

@Composable
private fun WorkspaceBackdrop(alpha: Float, grid: Boolean) {
    if (alpha <= 0.001f) return
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = alpha.coerceIn(0f, 1f) }
            .clip(RoundedCornerShape(90.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFFD7E8F4), Color(0xFF89A8C5), Color(0xFF526E8E))))
    ) {
        if (grid) Canvas(Modifier.fillMaxSize()) {
            val spacing = size.width / 18f
            for (i in 1..17) {
                val k = i*spacing
                val color = Color.White.copy(alpha=if(i%3==0) .12f else .054f)
                drawLine(color, Offset(k,0f), Offset(k,size.height), 1.5f)
                drawLine(color, Offset(0f,k), Offset(size.width,k), 1.5f)
            }
        }
    }
}

private fun findHostActivity(context: Context?): Activity? {
    var c = context
    while (c != null) {
        if (c is Activity) return c
        if (c is ContextWrapper) {
            c = c.baseContext
        } else {
            return null
        }
    }
    return null
}

@Composable
private fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(MS.Panel)
            .border(1.dp, MS.Line, RoundedCornerShape(18.dp))
            .padding(2.dp)
    ) {
        content()
    }
}

@Composable
private fun PartDetails(controller: StudioController, part: PartSpec, compact: Boolean) {
    Text(part.roleCn, color = MS.WarmWhite.copy(alpha = 0.9f), fontSize = 19.sp, lineHeight = 23.sp)
    Spacer(Modifier.height(8.dp))
    val parent = part.parent?.let { controller.assembly.byId[it]?.nameCn ?: it }
    InfoLine("所属结构", parent ?: "根节点（机身）")
    val neighborList = controller.assembly.neighborsOf(part.id)
    if (neighborList.isNotEmpty()) {
        InfoLine("相邻零件", neighborList.joinToString("、") { it.nameCn })
    }
    val sz = part.bboxSize
    InfoLine(
        "包围盒",
        "%.0f × %.0f × %.0f mm".format(sz.x * 1000f, sz.y * 1000f, sz.z * 1000f),
    )
    if (part.joints.isNotEmpty()) {
        val j = part.joints.first()
        val current = currentAngleDeg(controller, part.id)
        InfoLine("所属关节", j.labelCn)
        InfoLine(
            "关节限位",
            "%+.0f° ~ %+.0f°  ·  当前 %+.0f°".format(
                Math.toDegrees(j.min.toDouble()).toFloat(),
                Math.toDegrees(j.max.toDouble()).toFloat(),
                current,
            ),
        )
    }
    if (compact) return
    if (part.id == "base") {
        Spacer(Modifier.height(6.dp))
        Text(
            "机身内部结构未在简化模型中提供，本应用不编造内部机械。",
            color = MS.Muted,
            fontSize = 16.sp,
            lineHeight = 23.sp,
        )
    }
}

private fun currentAngleDeg(controller: StudioController, partId: String): Float {
    if (!partId.contains("_")) return 0f
    val leg = try {
        LegId.ofPrefix(partId.substringBefore("_"))
    } catch (e: Exception) {
        return 0f
    }
    val angles = controller.motion.angles.getOrNull(leg.ordinal) ?: return 0f
    val rad = when (partId.substringAfter("_")) {
        "hip" -> angles.hipRad
        "thigh" -> angles.thighRad
        "calf" -> angles.calfRad
        else -> 0f
    }
    return Math.toDegrees(rad.toDouble()).toFloat()
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, color = MS.Muted, fontSize = 18.sp, modifier = Modifier.width(90.dp))
        Text(value, color = MS.WarmWhite, fontSize = 18.sp, lineHeight = 23.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun MotionPanel(controller: StudioController) {
    SectionTitle("腿部观察", "步态示意 · 运动学逆解")
    Spacer(Modifier.height(5.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for (leg in LegId.values()) {
            val active = controller.manualLeg == leg
            SmallButton(leg.nameCn, Modifier.weight(1f), compact = true, active = active) {
                controller.selectManualLeg(leg)
            }
        }
    }
    Spacer(Modifier.height(5.dp))
    val snap = controller.motion
    // compact 2x2 leg status grid
    for (rowIdx in 0..1) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (colIdx in 0..1) {
                val leg = LegId.values()[rowIdx * 2 + colIdx]
                val stance = snap.stance.getOrElse(leg.ordinal) { true }
                Row(
                    Modifier.weight(1f).clip(RoundedCornerShape(7.dp)).background(MS.PanelSoft).padding(horizontal = 5.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(leg.nameCn.take(2), color = MS.WarmWhite, fontSize = 16.sp, modifier = Modifier.width(38.dp))
                    Text(
                        if (stance) "支撑" else "摆动",
                        color = if (stance) MS.Green else MS.Orange,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.width(4.dp))
                    val ang = snap.angles.getOrNull(leg.ordinal)
                    if (ang != null) {
                        Text(
                            "大腿%+.0f°".format(Math.toDegrees(ang.thighRad.toDouble()).toFloat()),
                            color = MS.Muted,
                            fontSize = 16.sp,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(3.dp))
    }
    Spacer(Modifier.height(6.dp))
    SectionTitle("单关节控制", controller.manualLeg.nameCn + " · 滑杆或 ± 步进 10°")
    Spacer(Modifier.height(2.dp))
    val angles = if (controller.manualMode) controller.manualAngles else controller.motion.angles.getOrElse(controller.manualLeg.ordinal) { controller.manualAngles }
    val front = controller.manualLeg == LegId.FL || controller.manualLeg == LegId.FR
    JointControl(
        "髋关节",
        angles.hipRad,
        -Go2RobotLimits.hip,
        Go2RobotLimits.hip,
        onValue = { controller.setManualJoint(0, it) },
        onStep = { controller.adjustManualJoint(0, it) },
    )
    JointControl(
        "大腿",
        angles.thighRad,
        if (front) Go2RobotLimits.frontThighMin else Go2RobotLimits.backThighMin,
        if (front) Go2RobotLimits.frontThighMax else Go2RobotLimits.backThighMax,
        onValue = { controller.setManualJoint(1, it) },
        onStep = { controller.adjustManualJoint(1, it) },
    )
    JointControl(
        "小腿",
        angles.calfRad,
        Go2RobotLimits.calfMin,
        Go2RobotLimits.calfMax,
        onValue = { controller.setManualJoint(2, it) },
        onStep = { controller.adjustManualJoint(2, it) },
    )
    Spacer(Modifier.height(6.dp))
    SmallButton("一键回到站姿", Modifier.fillMaxWidth(), accent = true) { controller.resetManualPose() }
}

@Composable
private fun JointControl(
    label: String,
    valueRad: Float,
    minRad: Float,
    maxRad: Float,
    onValue: (Float) -> Unit,
    onStep: (Float) -> Unit,
) {
    val stepRad = Math.toRadians(10.0).toFloat()
    Column(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = MS.WarmWhite, fontSize = 16.sp, modifier = Modifier.width(58.dp))
            Text(
                "%+.0f°".format(Math.toDegrees(valueRad.toDouble()).toFloat()),
                color = MS.Orange,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            SmallButton("−10°", compact = true) { onStep(-stepRad) }
            Spacer(Modifier.width(4.dp))
            SmallButton("+10°", compact = true) { onStep(stepRad) }
        }
        Slider(
            value = valueRad.coerceIn(minRad, maxRad),
            onValueChange = onValue,
            valueRange = minRad..maxRad,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("%+.0f°".format(Math.toDegrees(minRad.toDouble()).toFloat()), color = MS.Muted.copy(alpha = 0.6f), fontSize = 16.sp)
            Text("%+.0f°".format(Math.toDegrees(maxRad.toDouble()).toFloat()), color = MS.Muted.copy(alpha = 0.6f), fontSize = 16.sp)
        }
    }
}

private object Go2RobotLimits {
    const val hip = 1.0472f
    const val calfMin = -2.7227f
    const val calfMax = -0.83776f
    const val frontThighMin = -1.5708f
    const val frontThighMax = 3.4907f
    const val backThighMin = -0.5236f
    const val backThighMax = 4.5379f
}

@Composable
private fun ExplodeControls(controller: StudioController) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("爆炸程度", color = MS.WarmWhite, fontSize = 18.sp, modifier = Modifier.width(82.dp))
            Slider(
                value = controller.explodeAmount,
                onValueChange = { controller.updateExplodeAmount(it) },
                valueRange = 0f..1f,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "${(controller.explodeAmount * 100).roundToInt()}%",
                color = MS.Orange,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.width(57.dp),
                textAlign = TextAlign.End,
            )
            Spacer(Modifier.width(10.dp))
            SmallButton("整机展开", active = controller.explodeScope == ExplodeScope.ALL) {
                controller.updateExplodeScope(ExplodeScope.ALL)
                controller.presetExplode(ExplodeScope.ALL)
            }
            Spacer(Modifier.width(6.dp))
            SmallButton("左前腿展开", active = controller.explodeScope == ExplodeScope.FRONT_LEFT) {
                controller.updateExplodeScope(ExplodeScope.FRONT_LEFT)
                controller.presetExplode(ExplodeScope.FRONT_LEFT)
            }
            Spacer(Modifier.width(6.dp))
            SmallButton("一键复原", accent = true) { controller.restoreExplode() }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            "拉动滑杆看连接位置，点选零件可以放大。",
            color = MS.Muted,
            fontSize = 16.sp,
        )
    }
}

@Composable
private fun AssemblyControls(controller: StudioController) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallButton("试拼", accent = true, enabled = controller.selectedParts.isNotEmpty()) {
                controller.attemptAssemble()
            }
            SmallButton("撤销", enabled = controller.history.isNotEmpty()) { controller.undoAssembly() }
            SmallButton("重做", enabled = controller.canRedo) { controller.redoAssembly() }
            SmallButton("解散") { controller.disbandAssembly() }
            SmallButton("重来") { controller.restartChallenge() }
            SmallButton("清空", enabled = controller.selectedParts.isNotEmpty()) { controller.clearSelection() }
            Spacer(Modifier.weight(1f))
            Text(
                when {
                    controller.challengeComplete -> "挑战完成！"
                    controller.selectedParts.isEmpty() -> "可多选"
                    else -> "已选 ${controller.selectedParts.size} 件"
                },
                color = if (controller.challengeComplete) MS.Green else MS.Muted,
                fontSize = 16.sp,
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val chips = controller.selectionOrderList()
            if (chips.isEmpty()) {
                Text(
                    "试试把左前大腿和小腿连在一起。",
                    color = MS.Muted,
                    fontSize = 16.sp,
                )
            } else {
                for ((idx, id) in chips.withIndex()) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(MS.OrangeSoft)
                            .border(1.dp, MS.Orange, RoundedCornerShape(6.dp))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            "${idx + 1}·${controller.assembly.byId[id]?.nameCn ?: id}",
                            color = MS.WarmWhite,
                            fontSize = 16.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, subtitle: String) {
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = MS.WarmWhite, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = MS.Orange, fontSize = 16.sp, letterSpacing = 0.5.sp)
    }
}

@Composable
private fun SmallButton(
    label: String,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
    active: Boolean = false,
    enabled: Boolean = true,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(9.dp)
    val bg = when {
        !enabled -> Color(0x33222830)
        active || accent -> MS.Orange
        else -> Color(0xFF2A313B)
    }
    val fg = when {
        !enabled -> MS.Muted.copy(alpha = 0.45f)
        active || accent -> Color(0xFF14171B)
        else -> MS.WarmWhite
    }
    val borderColor = if (!enabled) MS.Line else if (active || accent) MS.Orange else MS.Line
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(bg)
            .border(1.dp, borderColor, shape)
            .clickable(enabled = enabled) { onClick() }
            .semantics {
                contentDescription = label
                role = Role.Button
            }
            .padding(horizontal = if (compact) 6.dp else 10.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = fg,
            fontSize = if (compact) 17.sp else 19.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private val Ink = Color(0xFF152C45)
private val Ice = Color(0xFFF1F7FF)

private fun Modifier.target(label: String, action: () -> Unit) = composed {
    val src = remember { MutableInteractionSource() }
    val hot by src.collectIsHoveredAsState()
    val down by src.collectIsPressedAsState()
    this.graphicsLayer {
        scaleX = if (down) .96f else if (hot) 1.025f else 1f
        scaleY = scaleX
    }.hoverable(src).clickable(interactionSource = src, indication = null, role = Role.Button, onClick = action)
        .semantics { contentDescription = label }
}

@Composable
private fun Key(label: String, modifier: Modifier = Modifier, primary: Boolean = false,
                active: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(19.dp)
    val bg = when { primary -> MS.Orange; active -> Ice; else -> Ink }
    Box(modifier.height(if (primary) 68.dp else 56.dp).target(label,onClick)
        .clip(shape).background(bg).border(1.dp,Color.White.copy(.25f),shape)
        .padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
        Text(label, fontSize = if (primary) 26.sp else 21.sp, fontWeight = FontWeight.Bold,
            color = if (primary || active) MS.Graphite else Ice, maxLines = 1)
    }
}

@Composable
private fun Library(c: StudioController, landing:Float?=null) {
    Column(Modifier.fillMaxSize().padding(20.dp),verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Play",color = Ink, fontSize = 35.sp,fontWeight = FontWeight.Bold)
            Text("CAD",color = Color(0xFFC9440A),fontSize = 35.sp,fontWeight = FontWeight.Bold)
            Text("   机器人库",color = Ink,fontSize = 25.sp,fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Key("V8 发动机",primary=true) { if(landing==null) c.openModel("v8") }
            Spacer(Modifier.width(10.dp))
            Key("设置") { if(landing==null) c.openSettings() }
        }
        for (line in GalleryCatalog.specs.chunked(3)) {
            Row(Modifier.fillMaxWidth().weight(1f),horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                for (item in line) {
                    val featured = item.id == "go2"
                    val shape = RoundedCornerShape(23.dp)
                    Column(Modifier.weight(1f).fillMaxSize().target(item.title){ if(landing==null) c.openModel(item.id) }
                        .clip(shape).background(Brush.verticalGradient(if(item.id in setOf("panda","gripper","anybotics_anymal_c","go2","shadow_hand")) listOf(Color(0xFF98B3CD),Color(0xFF5A7796)) else listOf(Ice,Color(0xFFBDCFDF))))
                        .border(if(featured) 4.dp else 1.dp, if(featured) MS.Orange else Ice,shape),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Image(painterResource(item.image),null, Modifier.weight(1f).fillMaxWidth(),alpha=if(featured) landing ?: 1f else 1f)
                        Box(Modifier.fillMaxWidth().height(46.dp).background(if(featured) MS.Orange else Ink),
                            contentAlignment = Alignment.Center) {
                            Text(item.title,color = if(featured) MS.Graphite else Ice,fontSize = 22.sp,fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkspaceScreen(c: StudioController,enterRoom:(Boolean)->Unit) {
    if (c.tab == StudioTab.GALLERY) {
        Library(c)
        if (c.loadState == "error") DegradedModelBanner(c)
        return
    }
    val exhibit = c.tab == StudioTab.EXHIBIT
    val motion = c.tab == StudioTab.MOTION
    val challenge = c.tab == StudioTab.ASSEMBLY
    val study=c.studyPart
    var drawer by remember(c.tab, study) { mutableStateOf(false) }
    var quiz by remember(c.tab) { mutableStateOf(false) }
    var answer by remember(c.tab) { mutableStateOf<LegId?>(null) }
    fun question() {
        drawer = false
        quiz = true
        answer = null
        if (c.forwardWalk) c.toggleForward()
        c.playClip(MotionClip.WALK)
        c.pauseMotion()
        // The walking ramp integrates to t - 0.25s after the first half second.
        // Sample the middle of one swing, then grade from the rendered pose.
        c.seekTo(.25f + (1.125f + (0..3).random() * .25f) * Go2Kinematics.CYCLE_SECONDS)
    }
    var support by remember(c.tab) { mutableStateOf(false) }
    val part = if (!challenge && !motion) c.selectedParts.firstOrNull()?.let { c.assembly.byId[it] } else null
    val phase = if (motion && (if(quiz) answer != null else support) && !c.manualMode) c.motion.stance else null
    LaunchedEffect(drawer,c.tab,c.exhibitState,study,c.isolatedOpen,c.loadState) {
        c.setDirectoryOpen(drawer && !motion)
    }
    LaunchedEffect(motion,drawer) {
        if (motion) {
            val offset = if(drawer) -.31f else -.02f
            c.rig.resetWrapperProjection(-38f,if(drawer) .54f else .78f,com.makerspace.robotlab.robot.Vec3(offset,.015f,0f))
        }
    }
    LaunchedEffect(phase,c.loadAttempt) { c.rig.showSupport(phase) }
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Key("‹ 模型库") { c.switchTab(StudioTab.GALLERY) }
            Text(if(c.wearing) "右臂模拟试戴" else study?.title ?: part?.nameCn ?: c.chosen.title,color = Ink,fontWeight = FontWeight.Bold,fontSize = 28.sp,
                modifier = Modifier.weight(1f),textAlign = TextAlign.Center)
            if (!c.wearing && !drawer && part==null && study==null &&
                (c.tab==StudioTab.OBSERVE || (exhibit && c.exhibitState=="ready"))) {
                if(c.armDemo!=null) Key("模拟试戴",primary=true) { enterRoom(true) }
                Key(if(c.chosen.id=="gripper") "室内试戴" else "放到室内",active=true) { enterRoom(false) }
            }
            when {
                c.wearing -> Key("结束试戴") { c.showArm(false) }
                part != null -> Key("返回整机") { c.clearSelection() }
                study!=null -> Key("返回整机"){ c.closeStudyPart() }
                exhibit -> Key(if(c.studyParts.isEmpty()) "观察提示" else "零件目录",active=drawer) { drawer = !drawer }
                quiz -> Key("结束答题") { quiz=false; support=false }
                motion -> Key("关节实验",active=drawer) { drawer = !drawer; support=false }
                else -> Key("零件目录",active=drawer) { drawer = !drawer }
            }
        }
        RoomSession.warning?.let { msg ->
            LaunchedEffect(msg) { kotlinx.coroutines.delay(4000); RoomSession.warning=null }
            Notice(msg)
        }
        if (challenge && !drawer) Notice(if (c.challengeComplete) "挑战成功！左前腿已装回" else c.message)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (!drawer && exhibit && c.exhibitState != "ready") {
                Box(Modifier.align(Alignment.Center)) {
                    if (c.exhibitState == "error") Key("重新载入") { c.loadExhibit(c.chosen.id) }
                    else Notice("正在载入模型…")
                }
            }
            if (drawer) {
                if(exhibit && c.studyParts.isNotEmpty()) {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(10.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                            Text(c.chosen.hint,color=Ice,fontSize=19.sp,lineHeight=26.sp)
                            for(group in c.studyParts.chunked(3)) {
                                Row(horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                                    for(item in group) Key(item.title,Modifier.weight(1f)){ c.inspectStudyPart(item.id) }
                                }
                            }
                        }
                    }
                } else if(exhibit) Notice(c.chosen.hint)
                else if(motion) {
                    Card(Modifier.width(365.dp).align(Alignment.CenterEnd)) {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp)) { MotionPanel(c) }
                    }
                } else {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            for(group in c.assembly.parts.chunked(3)) {
                                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                    for (p in group) Key(p.nameCn,Modifier.weight(1f),active=p.id in c.selectedParts) {
                                        c.onPartTapped(p.id)
                                        drawer=false
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        when {
            drawer && !motion -> Key("收起目录", Modifier.fillMaxWidth()) { drawer=false }
            exhibit -> {
                if(study!=null) Notice(study.hint)
                key(study) { ViewTools(c,true) }
            }
            part != null -> Lesson(c,part)
            quiz -> {
                val lifted = LegId.values().firstOrNull { !c.motion.stance[it.ordinal] }
                Notice(when(answer) {
                    null -> "定格挑战  ·  哪条腿正抬起？请按机器狗自身的左右判断"
                    lifted -> "答对了！蓝色的${lifted?.nameCn}腾空，另外三条腿支撑身体。"
                    else -> "看蓝色的${lifted?.nameCn}，脚离开地面时不再承担地面支撑。"
                })
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    for(leg in LegId.values()) Key(leg.nameCn,Modifier.weight(1f),active=answer!=null && lifted==leg) {
                        if(answer==null) answer=leg
                    }
                }
            }
            motion -> MotionDock(c,support, { question() }) {
                drawer=false
                support=!support
                if (support) {
                    c.changeSpeed(.5f)
                    if(!c.loop) c.toggleLoop()
                    c.playClip(MotionClip.WALK)
                }
            }
            challenge -> Card { Column(Modifier.padding(10.dp)){ AssemblyControls(c) } }
            c.tab == StudioTab.EXPLODE -> Card { Column(Modifier.padding(10.dp)){ ExplodeControls(c) } }
            else -> {
                if(!drawer) Text("拖动旋转  ·  轻点零件看原理",Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink.copy(.72f)).padding(6.dp),color=Ice,fontSize=20.sp,textAlign=TextAlign.Center)
                ViewTools(c,false)
            }
        }
        if (!exhibit && part == null && (!drawer || motion)) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
                if (quiz) {
                    Key("换一题",Modifier.weight(1.55f),true) { question() }
                } else if (motion) {
                    Key(if(c.playing) "Ⅱ  暂停" else "▶  播放", Modifier.weight(1.55f),true) { c.togglePlay() }
                } else {
                    Key("▶  机器人动作",Modifier.weight(1.55f),true) {
                        c.switchTab(StudioTab.MOTION)
                        c.playClip(MotionClip.WALK)
                    }
                }
                Key("观察",Modifier.weight(1f),active=c.tab==StudioTab.OBSERVE) { c.switchTab(StudioTab.OBSERVE) }
                Key("拆解",Modifier.weight(1f),active=c.tab==StudioTab.EXPLODE) { c.switchTab(StudioTab.EXPLODE) }
                Key("拼装挑战",Modifier.weight(1.2f),active=challenge) { c.switchTab(StudioTab.ASSEMBLY) }
            }
        }
    }
}

@Composable
private fun Notice(text: String) {
    Text(text,Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink).padding(14.dp),
        color=Ice,fontSize=20.sp,lineHeight=28.sp,textAlign=TextAlign.Center)
}

@Composable
private fun SpinKey(c:StudioController, modifier:Modifier) {
    Key(if(c.autoRotate) "停止旋转" else "自动旋转",modifier,true) { c.autoRotate=!c.autoRotate }
}

@Composable
private fun ViewTools(c: StudioController, exhibit: Boolean) {
    val engine=c.engine
    val grip=c.gripper
    val demo=c.armDemo
    if(demo!=null && demo.active && grip!=null) {
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
            Key(if(demo.mechanical) "换回人手" else "换上夹爪",Modifier.weight(1.45f),true) { demo.select(!demo.mechanical) }
            Key(if(demo.playing)"暂停动作" else "继续动作",Modifier.weight(1.35f),active=demo.playing) { demo.playing=!demo.playing }
            Key("复位",Modifier.weight(.85f)){ demo.hold(false); c.exhibitReset() }
        }
        if(demo.mechanical) {
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                Key("屈肘",Modifier.weight(1f)){demo.hold(false)}
                Key("伸直",Modifier.weight(1f)){demo.hold(true)}
                Key("张开",Modifier.weight(1f)){demo.pinch(false)}
                Key("夹紧",Modifier.weight(1f)){demo.pinch(true)}
            }
        } else Notice("轻点手掌换上夹爪，按住拖动可调整视角")
        return
    }
    if (grip!=null && c.studyPart==null) {
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
            Key(if(grip.running)"Ⅱ 暂停开合" else "▶ 连续开合",Modifier.weight(1.55f),true){grip.running=!grip.running}
            Key("桌面试戴",Modifier.weight(1.3f)){ c.showArm(true) }
            Key("慢放",Modifier.weight(1f),active=grip.slow){ grip.slow=!grip.slow; grip.running=true }
            Key("张开",Modifier.weight(1f)){ grip.hold(false) }
            Key("合拢",Modifier.weight(1f)){ grip.hold(true) }
        }
    } else if (engine!=null && c.studyPart==null) {
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
            Key(if(engine.running)"Ⅱ 暂停" else "▶ 启动",Modifier.weight(1.4f),true){engine.running=!engine.running}
            Key("慢放",Modifier.weight(1f),active=engine.slow){ engine.slow=!engine.slow }
            Key("单步",Modifier.weight(1f)){ engine.step() }
            Key(if(engine.covered)"移除外壳" else "装上外壳",Modifier.weight(1.35f)){engine.cover()}
        }
    } else if(exhibit && c.studyPart==null) {
        Notice(if(c.studyParts.isEmpty()) "拖动旋转  ·  轻点模型自动旋转" else "拖动旋转  ·  轻点零件看原理")
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Key("左转",Modifier.weight(1f)) { if(exhibit)c.exhibitOrbit(-25f) else c.orbit(-25f) }
        Key("右转",Modifier.weight(1f)) { if(exhibit)c.exhibitOrbit(25f) else c.orbit(25f) }
        Key("放大",Modifier.weight(1f)) { if(exhibit)c.exhibitZoom(.15f) else c.zoom(.12f) }
        Key("缩小",Modifier.weight(1f)) { if(exhibit)c.exhibitZoom(-.15f) else c.zoom(-.12f) }
        SpinKey(c,Modifier.weight(1.65f))
        Key("复位",Modifier.weight(1f)) { if(exhibit)c.exhibitReset() else c.resetView() }
    }
}

@Composable
private fun Lesson(c: StudioController, part: PartSpec) {
    var details by remember(part.id) { mutableStateOf(false) }
    val tip = when(part.id.substringAfter('_')) {
        "hip" -> "髋部向外转，大腿和小腿一起侧移。试试改变站距。"
        "thigh" -> "大腿向前摆，会带着膝盖和脚一起向前。弯膝能让脚越过障碍。"
        "calf" -> "小腿绕膝转动。膝盖弯得越多，脚越靠近身体，抬脚就更容易。"
        else -> "足端接地时，地面的支撑力经小腿、大腿和髋部传到机身。"
    }
    if (c.isolatedOpen) {
        Row(horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            Key("左转",Modifier.weight(1f)){ c.rotateIsolated(-30f) }
            Key("右转",Modifier.weight(1f)){ c.rotateIsolated(30f) }
            SpinKey(c,Modifier.weight(1.65f))
            Key("放大",Modifier.weight(1f)){ c.zoomIsolated(.24f) }
            Key("缩小",Modifier.weight(1f)){ c.zoomIsolated(-.24f) }
            Key("复位",Modifier.weight(1f)){ c.resetIsolated() }
        }
    }
    Card(Modifier.fillMaxWidth().heightIn(max=160.dp)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(14.dp)) {
            if(details) PartDetails(c,part,true) else {
                Text(part.roleCn,color=MS.Orange,fontSize=20.sp,lineHeight=26.sp,fontWeight=FontWeight.Bold)
                Text(tip,color=Ice,fontSize=19.sp,lineHeight=26.sp)
            }
        }
    }
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
        Key(if(details)"原理" else "参数",Modifier.weight(1f),active=details){ details=!details }
        Key(if(c.isolatedOpen)"看位置" else "放大零件",Modifier.weight(1.25f)){
            c.toggleIsolatedView()
        }
        Key("▶  看联动",Modifier.weight(1.6f),true){
            val leg = LegId.values().firstOrNull { part.id.startsWith(it.code) } ?: LegId.FL
            c.switchTab(StudioTab.MOTION)
            c.selectManualLeg(leg)
            c.changeSpeed(.5f)
            c.playClip(MotionClip.WALK)
        }
    }
}

@Composable
private fun MotionDock(c: StudioController,support:Boolean,onQuiz:()->Unit,onSupport:()->Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
            if(support && !c.manualMode) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                    for(leg in LegId.values()) {
                        val planted=c.motion.stance.getOrElse(leg.ordinal){true}
                        Text(leg.nameCn + if(planted)" 支撑" else " 腾空",color=if(planted)MS.Orange else MS.Blue,fontSize=19.sp)
                    }
                }
                Text("受力示意 · 橙色支撑，蓝色摆动，仅按触地阶段着色",color=Ice,fontSize=17.sp)
            } else {
                val a=c.motion.angles[c.manualLeg.ordinal]
                Text("%s    髋 %.0f°   →   大腿 %.0f°   →   小腿 %.0f°".format(c.manualLeg.nameCn,a.hipRad*57.296f,a.thighRad*57.296f,a.calfRad*57.296f),color=Ice,fontSize=19.sp)
            }
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                for((clip,name) in listOf(MotionClip.WALK to "行走",MotionClip.CROUCH to "下蹲",MotionClip.GREET to "致意")) {
                    Key(name,Modifier.weight(1f),active=c.clip==clip){ c.playClip(clip) }
                }
                Key("受力示意",Modifier.weight(1.45f),active=support,onClick=onSupport)
                Key("猜步态",Modifier.weight(1.24f),onClick=onQuiz)
            }
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                SmallButton("${c.speed}×"){c.changeSpeed(when(c.speed){1f->.5f;.5f->.25f;else->1f})}
                SmallButton("循环",active=c.loop){c.toggleLoop()}
                SmallButton(if(c.forwardWalk)"前进" else "原地"){c.toggleForward()}
                SmallButton("−0.1s"){c.stepBy(-.1f)}
                val duration=c.clip?.duration ?: 1f
                Slider(value=(c.motion.time/duration).coerceIn(0f,1f),onValueChange={c.seekTo(it*duration)},enabled=c.clip!=null,valueRange=0f..1f,modifier=Modifier.weight(1f))
                SmallButton("+0.1s"){c.stepBy(.1f)}
            }
        }
    }
}

@Composable
private fun RoomControls(p:Placement) {
    val scope=rememberCoroutineScope()
    val navigator=LocalSpatialNavigator.current
    var closing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            Key("‹ 工作台",Modifier.weight(1f)) {
                if(!closing) scope.launch {
                    closing=true
                    try { navigator.closeStage() } finally { RoomSession.finish(p); closing=false }
                }
            }
            if(p.firstPerson) {
                p.reach?.let { reach ->
                    Key(if(reach.playing) "暂停动作" else "继续动作",Modifier.weight(1.25f),true){reach.playing=!reach.playing}
                    Key(if(reach.mechanical) "换回人手" else "换上夹爪",Modifier.weight(1.2f)) {
                        reach.select(!reach.mechanical)
                    }
                    Key("慢放",Modifier.weight(.85f),active=reach.slow){reach.slow=!reach.slow}
                }
            } else if(!p.wear) {
                Key(if(p.expanded)"收起调整" else "调整位置",Modifier.weight(1.2f),active=p.expanded) {
                    if(p.walking) p.stop()
                    p.expanded=!p.expanded
                }
                if(!p.walking) {
                    Key("地面",Modifier.weight(.83f),active=p.heightCm==0) { p.heightCm=0 }
                    Key("床面",Modifier.weight(.83f),active=p.heightCm==55) { p.heightCm=55 }
                }
                if(p.dog && p.ready) Key(if(p.walking)"停下" else "走几步",Modifier.weight(1.1f),true) {
                    p.expanded=false
                    if(p.walking) p.stop() else p.walking=true
                }
                if((p.model.id=="v8" || p.model.id=="gripper") && p.ready) Key(if(p.engineRunning)"暂停" else "启动",Modifier.weight(1f),true) {
                    p.engineRunning=!p.engineRunning
                }
            }
            if(!p.firstPerson && p.model.id=="gripper" && p.ready) {
                val context=LocalContext.current
                val ask=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
                    p.wear=allowed
                    if(!allowed) p.handNotice="未获得手部追踪权限，仍可自由摆放。"
                }
                Key(if(p.wear)"摘下夹爪" else "右手试戴",Modifier.weight(1.42f),true) {
                    p.handNotice=null
                    p.expanded=false
                    if(p.wear) p.wear=false
                    else if(context.checkSelfPermission(HAND_PERMISSION)==PackageManager.PERMISSION_GRANTED) p.wear=true
                    else ask.launch(HAND_PERMISSION)
                }
            }
        }
        when {
            p.error -> Notice("模型加载失败，请返回工作台重试。")
            !p.ready -> Notice("正在放置 ${p.model.title}…")
            p.firstPerson -> {
                p.reach?.let { reach ->
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        Key("屈肘",Modifier.weight(1f)){reach.hold(false)}
                        Key("伸直",Modifier.weight(1f)){reach.hold(true)}
                        if(reach.mechanical) {
                            Key("张开",Modifier.weight(1f)){reach.pinch(false)}
                            Key("夹紧",Modifier.weight(1f)){reach.pinch(true)}
                        }
                    }
                }
            }
            p.wear -> Notice(if(p.tracked) "捏合右手拇指和食指，控制夹爪开合" else "请开启手部追踪，把右手抬到视野中")
            p.handNotice!=null && !p.expanded -> Notice(p.handNotice.orEmpty())
            p.dragging -> Notice("松开放置  ·  离地 ${p.heightCm} cm")
            p.expanded && !p.walking -> {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text("手动对齐  ·  离地 ${p.heightCm} cm  ·  模型比例 ${(p.scale*100).roundToInt()}%",color=Ice,fontSize=20.sp)
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            Key("降低 5 cm",Modifier.weight(1f)){p.heightCm=(p.heightCm-5).coerceAtLeast(0)}
                            Key("抬高 5 cm",Modifier.weight(1f)){p.heightCm=(p.heightCm+5).coerceAtMost(160)}
                            Key("左转",Modifier.weight(.7f)){p.yaw-=20}
                            Key("右转",Modifier.weight(.7f)){p.yaw+=20}
                        }
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            Key("左移",Modifier.weight(1f)){p.left=(p.left-.15f).coerceAtLeast(-3f)}
                            Key("右移",Modifier.weight(1f)){p.left=(p.left+.15f).coerceAtMost(3f)}
                            Key("靠近",Modifier.weight(1f)){p.distance=(p.distance-.25f).coerceAtLeast(if(p.rover) 3f else 1f)}
                            Key("远离",Modifier.weight(1f)){p.distance=(p.distance+.25f).coerceAtMost(7f)}
                        }
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            Key("缩小",Modifier.weight(1f)){p.scale=(p.scale-.25f).coerceAtLeast(.25f)}
                            Key("原比例",Modifier.weight(1f),active=p.scale==1f){p.scale=1f}
                            Key("放大",Modifier.weight(1f)){p.scale=(p.scale+.25f).coerceAtMost(1.5f)}
                            Key("复位",Modifier.weight(1f)){p.reset()}
                        }
                    }
                }
            }
            p.heightCm>0 -> Notice("按住模型拖动  ·  手动高度 ${p.heightCm} cm")
            else -> Notice("按住模型拖动，松手放到地面")
        }
    }
}
