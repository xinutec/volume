package org.xinutec.volume

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The two number formatters on the settings screen. [hz] once rendered `2.5kk` for the
 * bands that are not whole thousands, so the cases are the XM4's five real band centres
 * (`docs/sony-settings.md`).
 */
class VolumeFormatTest {
    @Test
    fun `the XM4's own band table renders as its app labels it`() {
        assertEquals(
            listOf("400 Hz", "1 kHz", "2.5 kHz", "6.3 kHz", "16 kHz"),
            listOf(400, 1000, 2500, 6300, 16000).map(::hz),
        )
    }

    /** dB is signed, so a boost shows `+`. Zero is bare, not "+0". */
    @Test
    fun `tone levels carry their sign`() {
        assertEquals("+8", signed(8))
        assertEquals("-10", signed(-10))
        assertEquals("0", signed(0))
    }
}
