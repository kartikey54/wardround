package app.wardround

import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.wardround.ui.WardStage
import app.wardround.ui.WardState
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultStage
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope

fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        DefaultStage {
            PicoTheme {
                val context = LocalContext.current
                val state = remember { WardState(context) }
                WardStage(state)
            }
        }
    }
