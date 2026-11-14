package org.xinutec.volume.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The JBL gesture map. Frames are from the wire except where a test says synthetic. */
class JblGesturesTest {
    /** The map as the M2 shipped, unchanged across every read. */
    private val asShipped = "aa771102060b070408000c0009000a000b000e00"

    @Test
    fun `the shipped map decodes to the two bindings the app shows`() {
        val map = JblGestures.state(Hex.parse(asShipped))!!
        assertEquals(8, map.size)
        assertEquals(GestureAction.ANC_AMBIENT, map[Gesture.LEFT_TAP])
        assertEquals(GestureAction.TALK_THRU, map[Gesture.LEFT_DOUBLE_TAP])
        assertEquals(GestureAction.NONE, map[Gesture.RIGHT_TAP])
        assertEquals(6, map.count { it.value == GestureAction.NONE })
    }

    @Test
    fun `the frames are the ones the vendor app builds`() {
        assertEquals("aa770201ff", hex(JblGestures.get().bytes))
        // What was sent, and what restored it.
        assertEquals(
            "aa7703000605",
            hex(JblGestures.set(Gesture.LEFT_TAP, GestureAction.NEXT_TRACK).bytes),
        )
        assertEquals(
            "aa770300060b",
            hex(JblGestures.set(Gesture.LEFT_TAP, GestureAction.ANC_AMBIENT).bytes),
        )
    }

    /**
     * The reply to a write says what the device did. Both real: `06 -> 0b` taken; `06 -> 07`
     * refused, answered `00`, clearing the binding.
     */
    @Test
    fun `a refused write reports NONE, not the action asked for`() {
        assertEquals(
            GestureAction.ANC_AMBIENT,
            JblGestures.changed(Hex.parse("aa770302060b"), Gesture.LEFT_TAP),
        )
        assertEquals(
            GestureAction.NONE,
            JblGestures.changed(Hex.parse("aa7703020600"), Gesture.LEFT_TAP),
        )
    }

    /** A status about one gesture says nothing about another. */
    @Test
    fun `a single-gesture status does not answer for the rest`() {
        assertNull(JblGestures.changed(Hex.parse("aa770302060b"), Gesture.RIGHT_TAP))
    }

    /**
     * The map the vendor app's Touch Panel bundle wrote, read at 23:23. `a1` is in no SDK
     * array; `product_gesture_config.json` calls it `activateNativeVoiceAssistant`.
     */
    @Test
    fun `the vendor bundle's four right-cup bindings all decode`() {
        val map = JblGestures.state(Hex.parse("aa771102060b070408000c00090a0a050b060ea1"))!!
        assertEquals(8, map.size)
        assertEquals(GestureAction.PLAY_PAUSE_DISMISS_VA, map[Gesture.RIGHT_TAP])
        assertEquals(GestureAction.NEXT_TRACK, map[Gesture.RIGHT_DOUBLE_TAP])
        assertEquals(GestureAction.PREVIOUS_TRACK, map[Gesture.RIGHT_TRIPLE_TAP])
        assertEquals(GestureAction.ACTIVATE_ASSISTANT, map[Gesture.RIGHT_HOLD])
    }

    /**
     * Three actions are volume, derived not listed, including `56` VOLUME_CONTROL (found only
     * in the SDK's `values_Action` array). If this passes with a volume action offerable, a
     * UI could bind a button to the volume.
     */
    @Test
    fun `no volume action is ever offerable`() {
        assertTrue(GestureAction.offerable.none { it.volume })
        assertFalse(GestureAction.VOLUME_UP in GestureAction.offerable)
        assertFalse(GestureAction.VOLUME_DOWN in GestureAction.offerable)
        assertFalse(GestureAction.VOLUME_CONTROL in GestureAction.offerable)
        assertEquals(3, GestureAction.entries.count { it.volume })
        assertEquals(0x56.toByte(), GestureAction.VOLUME_CONTROL.wire)
    }

    /** Wire values past `0x0d` are not the enum ordinals. */
    @Test
    fun `the assistant actions sit where the SDK array puts them`() {
        assertEquals(0x60.toByte(), GestureAction.CANCEL_ASSISTANT.wire)
        assertEquals(0x5f.toByte(), GestureAction.TALK_TO_ASSISTANT.wire)
        assertEquals(0x54.toByte(), GestureAction.LED_STATUS.wire)
        // And the value the device used, which the array does not contain.
        assertEquals(0xa1.toByte(), GestureAction.ACTIVATE_ASSISTANT.wire)
    }

    /**
     * A frame for another command is not a gesture map. Synthetic: Smart Talk's command with
     * this command's length and operator and valid pairs, so only the command check refuses it.
     */
    @Test
    fun `another command is not read as a gesture map`() {
        assertNull(JblGestures.state(Hex.parse("aa9f1102060b070408000c0009000a000b000e00")))
        // A set is not a status.
        assertNull(JblGestures.state(Hex.parse("aa771100060b070408000c0009000a000b000e00")))
    }

    /** An odd number of payload bytes refuses the whole map. */
    @Test
    fun `a truncated or odd frame is refused outright`() {
        assertNull(JblGestures.state(Hex.parse("aa77100206")))
        assertNull(JblGestures.state(Hex.parse("aa770402060b07")))
    }

    /** Unknown pairs are dropped; the rest of the map stands. */
    @Test
    fun `a pair nobody has seen is dropped rather than invented`() {
        // `1f` is not a gesture this device reports; `06 0b` beside it is.
        val map = JblGestures.state(Hex.parse("aa770502060b1f03"))!!
        assertEquals(mapOf(Gesture.LEFT_TAP to GestureAction.ANC_AMBIENT), map)
    }

    private fun hex(b: ByteArray) = Hex.format(b).replace(" ", "")
}
