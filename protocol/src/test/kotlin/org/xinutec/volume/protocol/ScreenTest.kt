package org.xinutec.volume.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenTest {
    /** The media volume belongs to whichever device the audio goes to, and to no other. */
    @Test
    fun `only the active device owns the media volume`() {
        val speaker = DeviceCard("NewPie 32", "aa", DeviceState.NoControl("it said nothing"))
        val sony = DeviceCard("XM4", "bb", DeviceState.Ready("XM4", emptyList(), null))
        val cards = listOf(speaker, sony)

        assertEquals(
            listOf(true, false),
            cards.map(Screen(cards, activeAddress = "aa")::ownsMediaVolume),
        )
        assertEquals(
            listOf(false, true),
            cards.map(Screen(cards, activeAddress = "bb")::ownsMediaVolume),
        )
        assertEquals(listOf(false, false), cards.map(Screen(cards)::ownsMediaVolume))
    }

    /** Reconciling carries the address across; a later one replaces it. */
    @Test
    fun `reconciling takes the active address`() {
        val s =
            Screen(emptyList(), emptiness = Emptiness.LOOKING)
                .reconciled(listOf("aa" to "One", "bb" to "Two"), Emptiness.NONE_CONNECTED, "bb")
        assertEquals("bb", s.activeAddress)

        val moved =
            s.reconciled(
                listOf("aa" to "One", "bb" to "Two"),
                Emptiness.NONE_CONNECTED,
                "aa",
            )
        assertEquals("aa", moved.activeAddress)
    }

    private val screen =
        Screen(
            listOf(
                DeviceCard("Bose QC Headphones", "E4:58:BC:3E:9D:AA", DeviceState.Idle),
                DeviceCard("JLab JBuds Sport ANC 4", "EC:9A:0C:E0:D2:96", DeviceState.Idle),
            ),
        )

    @Test
    fun `updating one card leaves the others and the order alone`() {
        val next = screen.busy("EC:9A:0C:E0:D2:96", "connecting")
        assertEquals(
            listOf("E4:58:BC:3E:9D:AA", "EC:9A:0C:E0:D2:96"),
            next.cards.map { it.address },
        )
        assertEquals(listOf(null, "connecting"), next.cards.map { it.busy })
        assertEquals(DeviceState.Idle, next.cards[1].state)
    }

    /** The device's own name replaces the bonded one and nothing else. */
    @Test
    fun `a rename touches one card and keeps its state`() {
        val busy = screen.busy("E4:58:BC:3E:9D:AA", "reading")
        val named = busy.renamed("E4:58:BC:3E:9D:AA", "Example Bose QC35")
        assertEquals("Example Bose QC35", named.cards[0].name)
        assertEquals("reading", named.cards[0].busy)
        assertEquals("JLab JBuds Sport ANC 4", named.cards[1].name)
    }

    @Test
    fun `an address that is not on screen changes nothing`() {
        assertEquals(screen, screen.with("00:00:00:00:00:00", DeviceState.Idle))
        assertEquals(screen, screen.renamed("00:00:00:00:00:00", "nobody"))
    }

    /** A device with no known read reports null for ever; the UI must not treat that as loading. */
    @Test
    fun `a device with no read command is ready, not pending`() {
        val ready = DeviceState.Ready("JLab", listOf(AncMode.ANC, AncMode.AMBIENT), mode = null)
        assertNull(ready.mode)
        assertEquals(2, ready.modes.size)
    }

    @Test
    fun `modes are offered only once we know what the device is`() {
        assertTrue(DeviceCard("x", "y", DeviceState.Idle).offer.isEmpty())
        assertTrue(DeviceCard("x", "y", DeviceState.Unavailable("off")).offer.isEmpty())
        assertEquals(
            listOf(AncMode.ANC),
            DeviceCard("x", "y", DeviceState.Ready("m", listOf(AncMode.ANC), AncMode.ANC)).offer,
        )
    }

    private val label: (AncMode) -> String = {
        if (it ==
            AncMode.ANC
        ) {
            "Noise cancelling"
        } else {
            "$it"
        }
    }

    /**
     * An unconfirmable write must not read like a confirmed one: the JLab acks modes that
     * do not exist.
     */
    @Test
    fun `an unverifiable result never reads like a confirmed one`() {
        val confirmed = Confirmation.Confirmed.note(AncMode.ANC, label)
        val unverifiable = Confirmation.Unverifiable.note(AncMode.ANC, label)
        assertNotEquals(confirmed, unverifiable)
        assertTrue(unverifiable!!.contains("cannot confirm"))
        assertNull(Confirmation.Unverifiable.resulting(AncMode.ANC))
    }

    /** A confirmed write says nothing: the selected control already shows it. */
    @Test
    fun `a confirmed write adds no note at all`() {
        assertNull(Confirmation.Confirmed.note(AncMode.ANC, label))
    }

    @Test
    fun `a contradicted write shows what the device actually says, and as a problem`() {
        val c = Confirmation.Contradicted(AncMode.AMBIENT).note(AncMode.ANC, label)!!
        assertTrue(c.contains("AMBIENT"))
        assertEquals(
            AncMode.AMBIENT,
            Confirmation.Contradicted(AncMode.AMBIENT).resulting(AncMode.ANC),
        )
    }

    /** The vendors' words come from the caller, so :protocol holds no UI text. */
    @Test
    fun `notes use the label the caller supplies`() {
        val c = Confirmation.Contradicted(AncMode.OFF).note(AncMode.ANC, label)!!
        assertTrue(c.contains("Noise cancelling"))
    }

    @Test
    fun `a confirmed write settles on what was asked for`() {
        assertEquals(AncMode.ANC, Confirmation.Confirmed.resulting(AncMode.ANC))
    }

    /**
     * The list follows devices coming and going without losing the mode, the device's name
     * or the note; a rebuild would reset every card to "connecting".
     */
    @Test
    fun `reconciling keeps what is known about devices that are still here`() {
        val live =
            screen
                .with(
                    "E4:58:BC:3E:9D:AA",
                    DeviceState.Ready("Bose QC45", listOf(AncMode.ANC), AncMode.ANC),
                ).renamed("E4:58:BC:3E:9D:AA", "Example Bose QC45")

        val next =
            live.reconciled(
                listOf(
                    "E4:58:BC:3E:9D:AA" to "Bose QC Headphones",
                    "EC:9A:0C:E0:D2:96" to "JLab JBuds Sport ANC 4",
                ),
                Emptiness.NONE_CONNECTED,
            )

        // Untouched: still Ready, still under its self-reported name.
        assertEquals("Example Bose QC45", next.cards[0].name)
        assertTrue(next.cards[0].state is DeviceState.Ready)
        assertTrue(next.cards[1].state is DeviceState.Idle)
    }

    @Test
    fun `a device that has gone is dropped, and a new one arrives idle`() {
        val next =
            screen.reconciled(
                listOf("80:99:E7:F9:D0:61" to "WH-1000XM4"),
                Emptiness.NONE_CONNECTED,
            )
        assertEquals(listOf("80:99:E7:F9:D0:61"), next.cards.map { it.address })
        assertTrue(next.cards[0].state is DeviceState.Idle)
        // A populated screen has no empty reason.
        assertNull(next.emptiness)
    }

    @Test
    fun `reconciling to nothing empties the list, and says why`() {
        val next = screen.reconciled(emptyList(), Emptiness.BLUETOOTH_OFF)
        assertTrue(next.cards.isEmpty())
        assertEquals(Emptiness.BLUETOOTH_OFF, next.emptiness)
    }

    /**
     * Each empty case gets its own reason. With the radio off `bondedDevices` is empty,
     * so only the caller can tell that from nothing being paired.
     */
    @Test
    fun `an empty screen must say why, and the reasons are distinct`() {
        val off = Screen(emptyList(), Emptiness.BLUETOOTH_OFF)
        val quiet = Screen(emptyList(), Emptiness.NONE_CONNECTED)
        assertNotEquals(off, quiet)
        assertThrows(IllegalArgumentException::class.java) { Screen(emptyList()) }
    }

    @Test
    fun `a populated screen may not claim to be empty`() {
        assertThrows(IllegalArgumentException::class.java) {
            Screen(listOf(DeviceCard("x", "y", DeviceState.Idle)), Emptiness.NONE_BONDED)
        }
    }

    /** Updating cards leaves the (absent) reason alone. */
    @Test
    fun `with and renamed preserve the invariant`() {
        val next = screen.busy("E4:58:BC:3E:9D:AA", "x")
        assertNull(next.emptiness)
        assertNull(screen.renamed("E4:58:BC:3E:9D:AA", "n").emptiness)
    }

    /** The caller's order wins, so the list does not reshuffle as devices arrive. */
    @Test
    fun `reconciling draws them in the order given`() {
        val next =
            screen.reconciled(
                listOf(
                    "EC:9A:0C:E0:D2:96" to "JLab JBuds Sport ANC 4",
                    "E4:58:BC:3E:9D:AA" to "Bose QC Headphones",
                ),
                Emptiness.NONE_CONNECTED,
            )
        assertEquals(
            listOf("EC:9A:0C:E0:D2:96", "E4:58:BC:3E:9D:AA"),
            next.cards.map { it.address },
        )
    }

    /** A failure keeps its reason. */
    @Test
    fun `unavailability carries why`() {
        val s = DeviceState.Unavailable("not advertising right now")
        assertTrue(s.why.isNotBlank())
    }

    // ---- settings ----------------------------------------------------------

    private val ready = DeviceState.Ready("Sony WH-1000XM4", listOf(AncMode.ANC), AncMode.ANC)

    private val multipointOff =
        Settings(listOf(MultipointRow(false, writable = false)), true)

    @Test
    fun `settings attach to a ready card`() {
        val next =
            screen
                .with("E4:58:BC:3E:9D:AA", ready)
                .withSettings("E4:58:BC:3E:9D:AA", multipointOff)
        assertEquals(
            false,
            next.cards
                .first()
                .settings
                ?.get<MultipointRow>()
                ?.on,
        )
    }

    /**
     * Being busy takes nothing off the card. When it was a state of its own, every write
     * removed the mode buttons, and the settings below moved up under the owner's thumb.
     */
    @Test
    fun `a busy card keeps its modes and its settings, and is busy until told otherwise`() {
        val address = "E4:58:BC:3E:9D:AA"
        val at = screen.with(address, ready).withSettings(address, multipointOff)
        val busy = at.busy(address, "x")
        assertEquals(at.cards.first().copy(busy = "x"), busy.cards.first())
        // An answer to one change is not the end of the next.
        assertEquals(
            "x",
            busy
                .with(address, ready)
                .withSettings(address, multipointOff)
                .cards
                .first()
                .busy,
        )
        assertEquals(at.cards.first(), busy.idle(address).cards.first())
    }

    /** What came of a change stays until the next one, so the same refusal twice is said twice. */
    @Test
    fun `the next change clears what came of the last`() {
        val address = "E4:58:BC:3E:9D:AA"
        val refused = screen.with(address, ready).noting(address, "Refused.")
        assertEquals(
            "Refused.",
            refused
                .idle(address)
                .cards
                .first()
                .note,
        )
        assertNull(
            refused
                .busy(address, "x")
                .cards
                .first()
                .note,
        )
    }

    /** A plain refresh, which rebuilds `Ready`, keeps them too. */
    @Test
    fun `settings survive a reconcile that keeps the card`() {
        val next =
            screen
                .with("E4:58:BC:3E:9D:AA", ready)
                .withSettings(
                    "E4:58:BC:3E:9D:AA",
                    Settings(listOf(AutoOffRow(AutoOff.NEVER)), true),
                ).reconciled(
                    listOf("E4:58:BC:3E:9D:AA" to "Bose QC Headphones"),
                    Emptiness.NONE_CONNECTED,
                )
        assertEquals(
            AutoOff.NEVER,
            next.cards
                .single()
                .settings
                ?.get<AutoOffRow>()
                ?.mode,
        )
    }

    /**
     * Settings landing after the device has gone are dropped, not attached to a dead card.
     */
    @Test
    fun `settings do not land on a card that went away mid-read`() {
        val next =
            screen
                .with("E4:58:BC:3E:9D:AA", DeviceState.Unavailable("switched off"))
                .withSettings("E4:58:BC:3E:9D:AA", multipointOff)
        assertTrue(next.cards.first().state is DeviceState.Unavailable)
        assertNull(next.cards.first().settings)
    }

    /** Nothing read yet and nothing to draw are the same for a renderer. */
    @Test
    fun `empty settings have nothing to show`() {
        assertFalse(Settings.NONE.any)
        assertTrue(Settings(listOf(ToneRow(BoseBands(0, 0, 0))), true).any)
    }

    /** An action is not a reading: a power-off or rename row alone is no settings section. */
    @Test
    fun `a card of actions alone has nothing to show`() {
        assertFalse(Settings(listOf(PowerOffRow, NameRow("Example")), true).any)
    }

    /** The card's order is by kind, not the order reads came back. */
    @Test
    fun `rows come out in card order`() {
        val read =
            Settings(
                listOf(
                    BatteryRow(Battery(percent = 60, charging = false)),
                    PowerOffRow,
                    ToneRow(BoseBands(0, 0, 0)),
                ),
                true,
            )
        assertEquals(
            listOf(SettingKind.TONE, SettingKind.POWER_OFF, SettingKind.BATTERY),
            read.rows.map { it.kind },
        )
    }

    /** Two rows of one kind are rejected. */
    @Test(expected = IllegalArgumentException::class)
    fun `a row cannot appear twice`() {
        Settings(listOf(AutoPlayRow(true), AutoPlayRow(false)), true)
    }

    /**
     * Every row kind is something to show unless it is an action. Fails when a kind is
     * added without a sample here.
     */
    @Test
    fun `every kind of row is something to show unless it is an action`() {
        val one =
            listOf(
                PresetEqRow(
                    EqSetting(preset = 0, levels = emptyList()),
                    emptyList(),
                    listOf(0),
                    emptyMap(),
                ),
                ToneRow(BoseBands(0, 0, 0)),
                CurveEqRow(EqCurve(table = JblCurveTable(0), bands = emptyList())),
                IdleTimerRow(TimedOff(on = true, minutes = 30)),
                SpatialRow(Spatial(true, SpatialMode.MUSIC), SpatialMode.entries),
                VoiceAwareRow(VoiceAware(true, VoiceLevel.MID)),
                SmartTalkRow(SmartTalk(true, TalkTimeout.SEC_5)),
                LowVolumeEqRow(true),
                SmartAvRow(SmartAv.AUDIO, SmartAv.entries),
                // Shown on its own: a bud reporting itself worn gets no button.
                FindBudsRow(InEar(left = false, right = false)),
                AutoPlayRow(true),
                BalanceRow(Balance(on = false, level = 100)),
                PsapRow(false),
                VoicePromptsRow(true, writable = false),
                NameRow("Example"),
                ConnectionsRow(
                    listOf(BoseDevice(address = BoseAddress("aa bb cc dd ee ff"))),
                    pairing = null,
                ),
                CncRow(
                    CncModes(
                        modes =
                            listOf(
                                BoseCncModes.Mode(
                                    2,
                                    nameId = 10,
                                    name = "Home",
                                    level = 4,
                                    editable = true,
                                ),
                            ),
                        active = 2,
                    ),
                ),
                StandbyRow(BoseStandby(60)),
                SelfVoiceRow(SidetoneLevel.MEDIUM),
                AdvancedAncRow(AdvancedAnc(tuning = AncTuning.ADAPTIVE)),
                LeAudioRow(false),
                AuracastRow(true),
                CodecRow("LDAC"),
                PowerOffRow,
                BatteryRow(Battery(percent = 60, charging = false)),
                // A volume alone is worth a card (a Revolve).
                LoudnessRow(BoseLoudness(steps = 100, level = 36)),
                BudBatteryRow(
                    BudBattery(
                        Battery(percent = 90, charging = null),
                        Battery(percent = 80, charging = null),
                    ),
                ),
                JLabEqRow(JLabCurve(preset = 3, levels = List(10) { 120 }), presets = null),
                // DEFAULT, the "no ceiling" value: a renderer treating it as absent would fail
                // here.
                SafeHearingRow(JLabSafeHearing.Level.DEFAULT),
                JLabTouchRow(
                    mapOf(
                        (JLabTouch.Side.FIRST to JLabTouch.Tap.ONE_TAP) to
                            JLabTouch.Action.PLAY_PAUSE,
                    ),
                ),
                GesturesRow(mapOf(Gesture.LEFT_TAP to GestureAction.ANC_AMBIENT)),
                VolumeLimitRow(true),
                CncPersistenceRow(true),
                MultipointRow(true, writable = true),
                DseeRow(true),
                PauseOnRemovalRow(true),
                SpeakToChatRow(false),
                ChatDetailRow(ChatDetail(ChatSensitivity.AUTO, false, ModeOutTime.MID)),
                TouchPanelRow(false),
                VoiceGuidanceRow(false),
                FocusOnVoiceRow(false),
                AutoOffRow(AutoOff.NEVER),
                SoundQualityRow(SoundQuality.QUALITY),
                SonyButtonRow(SonyButton.Action.entries.first(), SonyButton.Action.entries),
            )
        val actions = setOf(SettingKind.POWER_OFF, SettingKind.NAME)
        for (row in one) {
            assertEquals("${row.kind} alone", row.kind !in actions, Settings(listOf(row), true).any)
        }
        assertEquals(
            "a kind of row was added — give it a sample here",
            SettingKind.entries.toSet(),
            one.map { it.kind }.toSet(),
        )
    }

    /**
     * Reported and changeable are different: the XM4 answers `d6 d2` and ignores
     * `d8 d2 01 01`; the QC45 accepts both.
     */
    @Test
    fun `a setting can be reported and still not be writable`() {
        val row = multipointOff.get<MultipointRow>()!!
        assertEquals(false, row.on)
        assertFalse(row.writable)
    }

    /** A confirmed settings write says nothing: the row shows the new value. */
    @Test
    fun `a confirmed setting write is silent`() {
        assertNull(Confirmation.Confirmed.settingNote<Boolean> { "$it" })
    }

    /** A refusal reads as a refusal, not an unexplained change. */
    @Test
    fun `a refused setting write names what the device still reports`() {
        val note = Confirmation.Contradicted(false).settingNote { if (it) "on" else "off" }
        assertTrue(note!!.contains("Refused"))
        assertTrue(note.contains("off"))
    }

    /** "Sent, unverifiable" never renders as success. */
    @Test
    fun `an unconfirmable setting write is not silence`() {
        assertTrue(
            Confirmation.Unverifiable.settingNote<Boolean> { "$it" }!!.contains("cannot confirm"),
        )
    }

    /** Every driver either is an ANC driver with modes, or not one at all. */
    @Test
    fun `every driver has noise cancelling with modes, or has none`() {
        val withAnc =
            listOf<Driver>(
                Drivers.BoseQc45,
                Drivers.BoseQc35,
                Drivers.JblBes,
                Drivers.JblLivePro2,
                Drivers.JLabQcy,
                Drivers.SonyXm4(),
            )
        for (d in withAnc) {
            val anc = d as? AncDriver
            assertNotNull("${d::class.java.simpleName} should have noise cancelling", anc)
            assertTrue("${d::class.java.simpleName} should offer modes", anc!!.modes.isNotEmpty())
        }
        val withoutAnc = listOf<Driver>(Drivers.BoseRevolve)
        for (d in withoutAnc) {
            assertFalse("${d::class.java.simpleName} has no noise cancelling", d is AncDriver)
        }

        val declared =
            Drivers::class.java.declaredClasses
                .filter { Driver::class.java.isAssignableFrom(it) }
                .map { it.simpleName }
                .toSet()
        assertEquals(
            "a driver was added — say whether it has noise cancelling",
            declared,
            (withAnc + withoutAnc).map { it::class.java.simpleName }.toSet(),
        )
    }

    /** Not asked, and asked but silent, get different sentences. */
    @Test
    fun `settings that were asked for and came back empty are not settings nobody asked for`() {
        assertFalse(Settings.NONE.attempted)
        assertFalse(Settings.NONE.any)
        val silent = Settings(emptyList(), attempted = true)
        assertFalse(silent.any)
        assertTrue(silent.attempted)
    }
}
