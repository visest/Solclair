package com.example.picospatialstarter.p2026a1b2.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import com.example.picospatialstarter.p2026a1b2.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
