package com.example.picospatialstarter.p2026a1b2

import com.example.picospatialstarter.p2026a1b2.content.HomePage
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultStage
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope

fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        DefaultStage {
            PicoTheme {
                HomePage()
            }
        }
    }
