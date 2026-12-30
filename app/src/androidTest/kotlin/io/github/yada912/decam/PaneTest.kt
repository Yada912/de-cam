package io.github.yada912.decam

import android.Manifest
import android.content.Context
import android.graphics.Canvas
import android.graphics.PorterDuff
import android.view.View
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import io.github.yada912.decam.ui.Pane
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Clears like SurfaceView does on Android 10 and 11: everything that its canvas lets it reach. */
private class OldSurface(context: Context) : View(context) {
    override fun onDraw(canvas: Canvas) = canvas.drawColor(0, PorterDuff.Mode.CLEAR)
}

@RunWith(AndroidJUnit4::class)
class PaneTest {
    @get:Rule
    val allowed: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)

    /** The colour of a bar that is drawn before the picture, as the editor's top buttons are. */
    private fun barAbove(picture: @Composable () -> Unit): Int {
        ActivityScenario.launch(MainActivity::class.java).use { s ->
            s.onActivity {
                it.setContent {
                    Column(Modifier.fillMaxSize().background(Color.Blue)) {
                        Box(Modifier.fillMaxWidth().height(200.dp).background(Color.Green))
                        picture()
                    }
                }
            }
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            Thread.sleep(1_000)
            val shot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            return shot.getPixel(shot.width / 2, (150 * shot.width / 411f).toInt())
        }
    }

    @Test fun aPlainViewWipesTheBarOnOldAndroid() =
        assertNotEquals("The test no longer shows the fault", Color.Green.toArgb(), barAbove { AndroidView(::OldSurface, Modifier.fillMaxSize()) })

    @Test fun aPaneLeavesTheBarAlone() = assertEquals(Color.Green.toArgb(), barAbove { Pane(::OldSurface, Modifier.fillMaxSize()) })
}
