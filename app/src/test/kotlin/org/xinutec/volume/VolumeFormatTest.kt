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
            listOf("400", "1k", "2.5k", "6.3k", "16k"),
            listOf(400, 1000, 2500, 6300, 16000).map(::hz),
        )
    }

    /** The unit suffix appears once. */
    @Test
    fun `a band never gets two k`() {
        listOf(1000, 2500, 6300, 16000).forEach {
            assertEquals("$it", 1, hz(it).count { c -> c == 'k' })
        }
    }

    /** Below a kilohertz there is no unit; the row's label supplies it. */
    @Test
    fun `sub-kilohertz bands are plain`() {
        assertEquals("400", hz(400))
        assertEquals("999", hz(999))
    }

    /** dB is signed, so a boost shows `+`. Zero is bare, not "+0". */
    @Test
    fun `tone levels carry their sign`() {
        assertEquals("+8", signed(8))
        assertEquals("-10", signed(-10))
        assertEquals("0", signed(0))
    }

    /**
     * JBL gains are floats (its JAZZ curve has a half); a whole number shows as `+4`, not `+4.0`.
     */
    @Test
    fun `a gain shows a decimal only when it has one`() {
        assertEquals(
            listOf("+4", "+2", "+1", "+2.5", "-1.5", "-1.5", "0", "+1", "+2", "+4"),
            listOf(4f, 2f, 1f, 2.5f, -1.5f, -1.5f, 0f, 1f, 2f, 4f).map(::db),
        )
    }
}
