package org.xinutec.volume.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LeasesTest {
    private val a = "E4:58:BC:3E:9D:AA"
    private val b = "80:99:E7:F9:D0:61"

    @Test
    fun `a lease expires once it has been idle long enough`() {
        val leases = Leases(idleMs = 5_000)
        leases.begin(a)
        leases.end(a, now = 1_000)
        assertTrue(leases.expired(now = 5_999).isEmpty())
        assertEquals(setOf(a), leases.expired(now = 6_000))
    }

    /**
     * Work in flight never expires: a read can take 25 seconds after an LE scan, and closing
     * the channel under it would look like the headphones misbehaving.
     */
    @Test
    fun `work in flight never expires, however long it runs`() {
        val leases = Leases(idleMs = 1_000)
        leases.begin(a)
        assertTrue(leases.expired(now = 1_000_000).isEmpty())
        leases.end(a, now = 1_000_000)
        assertTrue(leases.expired(now = 1_000_000).isEmpty())
        assertEquals(setOf(a), leases.expired(now = 1_001_000))
    }

    /** Using it again resets the clock. */
    @Test
    fun `beginning again resets an idle lease`() {
        val leases = Leases(idleMs = 5_000)
        leases.begin(a)
        leases.end(a, now = 0)
        leases.begin(a)
        assertTrue(leases.expired(now = 100_000).isEmpty())
        leases.end(a, now = 100_000)
        assertEquals(setOf(a), leases.expired(now = 105_000))
    }

    @Test
    fun `leases are independent`() {
        val leases = Leases(idleMs = 5_000)
        leases.begin(a)
        leases.end(a, now = 0)
        leases.begin(b)
        assertEquals(setOf(a), leases.expired(now = 10_000))
    }

    @Test
    fun `forgetting removes it from both idle and in-flight`() {
        val leases = Leases(idleMs = 1_000)
        leases.begin(a)
        leases.forget(a)
        assertTrue(leases.idle())
        leases.begin(b)
        leases.end(b, now = 0)
        leases.forget(b)
        assertTrue(leases.expired(now = 100_000).isEmpty())
        assertTrue(leases.idle())
    }

    @Test
    fun `nothing held reads as idle, so a sweep can stop rescheduling`() {
        val leases = Leases(idleMs = 1_000)
        assertTrue(leases.idle())
        leases.begin(a)
        assertFalse(leases.idle())
        leases.end(a, now = 0)
        assertFalse(leases.idle())
        leases.forget(a)
        assertTrue(leases.idle())
    }

    /** At the boundary it has expired: the comparison is inclusive. */
    @Test
    fun `the boundary belongs to expiry`() {
        val leases = Leases(idleMs = 5_000)
        leases.begin(a)
        leases.end(a, now = 0)
        assertEquals(setOf(a), leases.expired(now = 5_000))
    }
}
