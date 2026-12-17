package com.makerspace.robotlab.platform

import android.app.Application
import com.makerspace.robotlab.mainApp
import com.pico.spatial.ui.foundation.dsl.launch

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
