package org.xinutec.volume

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.xinutec.volume.protocol.DeviceCard
import org.xinutec.volume.protocol.Screen
import org.xinutec.volume.protocol.ThothScreen
import java.io.File

/** Half a Pixel's screen, a whole one, and one tall enough for the longest page. */
internal const val HALF = "w411dp-h440dp-night-xhdpi"
internal const val PHONE = "w411dp-h923dp-night-xhdpi"
internal const val TALL = "w411dp-h3600dp-night-xhdpi"

/**
 * The app's screen with devices that are not there, for tests that tap it and tests that
 * draw it. [asked] is every action it called, as `setDsee(aa, true)`.
 */
abstract class OnScreen {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    protected val state = mutableStateOf(Screen(listOf(Fixtures.xm4)))
    protected val asked = mutableListOf<String>()

    /** How far the phone's volume was moved, in its steps. */
    protected val media = mutableListOf<Int>()

    protected fun show(screen: Screen, mac: ThothScreen = Fixtures.mac) {
        state.value = screen
        val ui = ThothUi(mac.host).also { it.adopt(mac) }
        // dev-lint: allow-compose-insets a test window has no bars; the app's Scaffold applies them
        rule.setContent { Content(ui) }
    }

    @Composable
    protected fun Content(mac: ThothUi) =
        MaterialTheme(if (isSystemInDarkTheme()) PhoneColours.dark else PhoneColours.light) {
            VolumeScreen(
                state.value,
                recording(asked),
                Media(11, 25) { media += it },
                mac,
                recording(asked),
            )
        }

    /** Opens [card]'s page, with nothing else on the list. */
    protected fun page(card: DeviceCard) {
        show(Screen(listOf(card)), ThothScreen.away("mac:8089"))
        tap(card.name)
    }

    /** The last of what says [text]: a dialog or a sheet comes after the page behind it. */
    protected fun tap(text: String) {
        rule.onAllNodesWithText(text).onLast().performClick()
        rule.waitForIdle()
    }

    /**
     * Draws the screen into `app/build/pictures`: what is worth looking at after a change to
     * it, for headphones that are not here. A dialog or a sheet is drawn over its page.
     */
    protected fun picture(name: String) {
        rule.waitForIdle()
        val windows =
            rule.onAllNodes(isRoot()).fetchSemanticsNodes().map {
                (it.root as ViewRootForTest).view.rootView
            }
        rule.runOnUiThread {
            val page = rule.activity.findViewById<View>(android.R.id.content)
            val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            page.draw(canvas)
            for (over in windows.filter { it !== page.rootView }) {
                canvas.drawARGB(120, 0, 0, 0)
                canvas.save()
                // A sheet's window is as high as the screen; a dialog's is only the dialog.
                if (over.height < page.height) {
                    canvas.translate(
                        (page.width - over.width) / 2f,
                        (page.height - over.height) / 2f,
                    )
                }
                over.draw(canvas)
                canvas.restore()
            }
            val file = File("build/pictures/$name.png").also { it.parentFile!!.mkdirs() }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
