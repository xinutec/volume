package org.xinutec.volume.protocol

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every value here was read from the user's phone (`dumpsys bluetooth_manager`). */
class WearableTest {
    @Test
    fun `the four drivable pairs are not ruled out`() {
        assertTrue(Wearable.couldBeHeadphones(0x240418)) // Bose QC45
        assertTrue(Wearable.couldBeHeadphones(0x240404)) // JBL, JLab, Sony XM4
    }

    /**
     * The renamed QC35 reports `0x001F00`, uncategorised like a Fitbit: an allow-list of
     * headphone classes would drop it.
     */
    @Test
    fun `an uncategorised device is NOT ruled out`() {
        assertTrue(Wearable.couldBeHeadphones(0x001F00))
    }

    /** Speakers that offer SPP must not list as drivable headphones. */
    @Test
    fun `speakers are ruled out`() {
        assertTrue(Wearable.couldBeHeadphones(0x240418)) // control: audio, not a speaker
        // False by class; the SoundLink Revolve is still listed because
        // `DeviceController.drivable` asks the Registry first.
        assertFalse(Wearable.couldBeHeadphones(0x240414)) // ACTON II, Crowley, SoundLink
    }

    @Test
    fun `computers are ruled out`() {
        assertFalse(Wearable.couldBeHeadphones(0x2A4104)) // HORUS
        assertFalse(Wearable.couldBeHeadphones(0x7C0104)) // a laptop
    }

    @Test
    fun `other audio equipment is ruled out`() {
        assertFalse(Wearable.couldBeHeadphones(0x240428)) // hi-fi
        assertFalse(Wearable.couldBeHeadphones(0x240420)) // car audio
        assertFalse(Wearable.couldBeHeadphones(0x240410)) // a display
    }

    @Test
    fun `phones and peripherals are ruled out`() {
        assertFalse(Wearable.couldBeHeadphones(0x5A020C)) // a phone
        assertFalse(Wearable.couldBeHeadphones(0x000540)) // a keyboard
    }

    /** A hands-free headset is a headset. */
    @Test
    fun `handsfree is allowed`() {
        assertTrue(Wearable.couldBeHeadphones(0x240408))
    }
}
