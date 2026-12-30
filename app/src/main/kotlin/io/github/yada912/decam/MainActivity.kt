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
import androidx.lifecycle.lifecycleScope
import io.github.yada912.decam.ui.CameraScreen
import io.github.yada912.decam.ui.DeCamTheme
import io.github.yada912.decam.ui.EditorScreen
import io.github.yada912.decam.ui.GalleryScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val model: CameraModel by viewModels()
    private val editor: EditorModel by viewModels()
    private val gallery: GalleryModel by viewModels()
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (cameraShown) model.start() }
    private val cameraShown get() = editor.uri == null && !gallery.open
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
                when {
                    editor.uri != null -> EditorScreen(editor, ::leaveEditor, ::openGallery)
                    gallery.open -> GalleryScreen(gallery, config.storage.drive, ::edit, ::leaveGallery)
                    else -> CameraScreen(model, ::askPermissions, ::edit, ::openGallery)
                }
            }
        }
    }

    /** The camera is off here as well, because it would only use up memory and battery behind the photos. */
    private fun openGallery(uri: Uri?) {
        if (editor.uri != null) {
            if (editor.progress != null) return
            closeEditor()
        } else model.stop()
        gallery.open(uri)
    }

    private fun leaveGallery() {
        gallery.close()
        model.start()
    }

    /** The camera and the editor take turns, because together they need more memory than a small phone has. */
    private fun edit(uri: Uri) {
        model.stop()
        editor.open(uri)
    }

    /** Back to where the photo was opened: the gallery, now on the edited copy, or the camera. */
    private fun leaveEditor() {
        val result = editor.result
        closeEditor()
        if (gallery.open) gallery.open(result ?: gallery.viewing?.let(Uri::parse)) else model.start()
    }

    private fun closeEditor() {
        val from = editor.uri
        editor.result?.let {
            model.edited(it)
            if (from != null) gallery.inherit(from, it)
        }
        editor.close()
    }

    /** The microphone is asked for together with the camera, but video still records without it. */
    private fun askPermissions() = permissions.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))

    private fun granted(name: String) = checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED

    override fun onStart() {
        super.onStart()
        tilt.enable()
        if (cameraShown) model.start()
        // Photos may have come or gone, and Android may have changed what the app can see.
        if (gallery.open) gallery.refresh()
        lifecycleScope.launch { if (model.lastSaved == null) gallery.newest()?.let(model::found) }
    }

    override fun onStop() {
        tilt.disable()
        editor.keep()
        model.stop()
        super.onStop()
    }
}
