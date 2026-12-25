package org.xinutec.volume

import androidx.compose.ui.test.onNodeWithText
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.xinutec.volume.protocol.DeviceCard
import org.xinutec.volume.protocol.DeviceState
import org.xinutec.volume.protocol.Emptiness
import org.xinutec.volume.protocol.Screen
import org.xinutec.volume.protocol.ThothScreen

/** The list, in each state it is met in. Passing means it draws; look at the pictures. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = PHONE)
class ListPicturesTest : OnScreen() {
    private val two = Screen(listOf(Fixtures.xm4, Fixtures.qc45), activeAddress = "aa")

    @Test
    fun `at home with two pairs`() {
        show(two)
        picture("list")
    }

    @Test
    @Config(qualifiers = "+notnight")
    fun `in light mode`() {
        show(two)
        picture("list-light")
    }

    @Test
    fun `out with one pair`() {
        show(Screen(listOf(Fixtures.jblLive), activeAddress = "ee"), ThothScreen.away("mac:8089"))
        picture("list-out")
    }

    @Test
    fun `with no headphones`() {
        show(Screen(emptyList(), Emptiness.NONE_CONNECTED))
        picture("list-none")
    }

    @Test
    fun `connecting, failed, and without settings`() {
        val looking = "Looking for the JBL Tour One M2 nearby"
        val lost = DeviceState.Unavailable(NoLink.NOT_NEARBY.say)
        show(
            Screen(
                listOf(
                    Fixtures.jblM2.copy(state = DeviceState.Idle, busy = looking, settings = null),
                    Fixtures.jblLive.copy(state = lost, settings = null),
                    Fixtures.speaker,
                ),
                activeAddress = "22",
            ),
            ThothScreen.away("mac:8089"),
        )
        picture("list-trouble")
    }

    @Test
    @Config(fontScale = 1.5f)
    fun `with large text`() {
        show(Screen(listOf(Fixtures.jblLive, Fixtures.jlab, Fixtures.qc45), activeAddress = "ee"))
        picture("list-large-text")
    }

    /** Beside the agent console, which is how the phone usually has it. */
    @Test
    @Config(qualifiers = HALF)
    fun `in half a screen`() {
        show(Screen(listOf(Fixtures.xm4), activeAddress = "aa"))
        picture("half-list")
        tap("WH-1000XM4")
        picture("half-page")
        tap("Equaliser")
        picture("half-equaliser")
    }
}

/** Every device's page, whole. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = TALL)
class PagePicturesTest : OnScreen() {
    private fun draw(card: DeviceCard) {
        page(card)
        picture("page-" + card.name.lowercase().replace(' ', '-'))
    }

    @Test
    fun `Sony XM4`() = draw(Fixtures.xm4)

    @Test
    fun `Bose QC45`() = draw(Fixtures.qc45)

    @Test
    fun `Bose QC35`() = draw(Fixtures.qc35)

    @Test
    fun `JBL Tour One M2`() = draw(Fixtures.jblM2)

    @Test
    fun `JBL LIVE PRO 2`() = draw(Fixtures.jblLive)

    @Test
    fun `JLab JBuds`() = draw(Fixtures.jlab)

    @Test
    fun `Bose Revolve`() = draw(Fixtures.revolve)

    @Test
    fun `the Mac`() {
        show(Screen(listOf(Fixtures.xm4)))
        tap("Audio Home")
        picture("page-mac")
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `the equaliser, a choice, and the buttons`() {
        page(Fixtures.jblM2)
        tap("Spatial sound")
        picture("choice")
        tap("Cancel")
        tap("Equaliser")
        picture("equaliser-read-only")
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `a refusal`() {
        val note = "These headphones will not put volume up there. It is back to next track."
        page(Fixtures.jblLive.copy(note = note))
        rule.onNodeWithText(note).assertExists()
        picture("refusal")
    }
}
