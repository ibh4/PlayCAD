package com.makerspace.robotlab

import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.makerspace.robotlab.brand.PlayCADTheme
import com.makerspace.robotlab.state.StudioController
import com.makerspace.robotlab.ui.MakerSpaceApp
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.Stage
import com.makerspace.robotlab.room.ROOM_STAGE
import com.makerspace.robotlab.room.RoomStage

fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        Stage(id = ROOM_STAGE) { RoomStage() }
        DefaultWindowContainer {
            PlayCADTheme {
                val context = LocalContext.current
                val controller = remember { StudioController(context.applicationContext) }
                MakerSpaceApp(controller)
            }
        }
    }
