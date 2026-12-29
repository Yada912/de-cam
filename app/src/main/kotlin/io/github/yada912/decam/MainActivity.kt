package io.github.yada912.decam

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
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
import io.github.yada912.decam.ui.EditorScreen

class MainActivity : ComponentActivity() {
    private val model: CameraModel by viewModels()
    private val editor: EditorModel by viewModels()
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (editor.uri == null) model.start() }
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
            DeCamTheme(config) {
                if (editor.uri != null) EditorScreen(editor, ::leaveEditor) else CameraScreen(model, ::askPermissions, ::edit)
            }
        }
    }

    /** The camera and the editor take turns, because together they need more memory than a small phone has. */
    private fun edit(uri: Uri) {
        model.stop()
        editor.open(uri)
    }

    private fun leaveEditor() {
        editor.result?.let(model::edited)
        editor.close()
        model.start()
    }

    /** The microphone is asked for together with the camera, but video still records without it. */
    private fun askPermissions() = permissions.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))

    private fun granted(name: String) = checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED

    override fun onStart() {
        super.onStart()
        tilt.enable()
        if (editor.uri == null) model.start()
    }

    override fun onStop() {
        tilt.disable()
        editor.keep()
        model.stop()
        super.onStop()
    }
}
