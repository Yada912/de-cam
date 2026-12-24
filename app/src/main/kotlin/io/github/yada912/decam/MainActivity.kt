package io.github.yada912.decam

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.OrientationEventListener
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yada912.decam.ui.CameraScreen
import io.github.yada912.decam.ui.DeCamTheme

class MainActivity : ComponentActivity() {
    private val model: CameraModel by viewModels()
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { model.start() }
    private lateinit var tilt: OrientationEventListener

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        tilt = object : OrientationEventListener(this) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees != ORIENTATION_UNKNOWN) model.deviceRotation = (degrees + 45) / 90 % 4 * 90
            }
        }
        if (savedInstanceState == null && !granted(Manifest.permission.CAMERA)) askPermissions()
        setContent {
            val config by model.config.config.collectAsStateWithLifecycle()
            DeCamTheme(config) { CameraScreen(model, ::askPermissions) }
        }
    }

    /** The microphone is asked for together with the camera, but video still records without it. */
    private fun askPermissions() = permissions.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))

    private fun granted(name: String) = checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED

    override fun onStart() {
        super.onStart()
        tilt.enable()
        model.start()
    }

    override fun onStop() {
        tilt.disable()
        model.stop()
        super.onStop()
    }
}
