package app.wardround.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import app.wardround.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
