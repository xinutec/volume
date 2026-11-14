package org.xinutec.volume.protocol

/**
 * What asking the XM4 to change its CUSTOM key produced.
 *
 * [Asks] is neither failure nor success: the device asks the owner a question
 * (whether to disconnect their audio), and the caller must answer it explicitly.
 */
sealed interface ButtonWrite {
    /** The device wants an answer before it will commit. */
    data object Asks : ButtonWrite

    /** Nothing changed, including writing the value already set. */
    data object Unchanged : ButtonWrite
}

/**
 * The ANC drivers, one per wire format. The bytes and their evidence are in
 * `docs/protocols.md`; firmware can move them, so re-measure before trusting.
 */
object Drivers {
    /**
     * Bose QC45. ANC lives in block `1f` (blocks `0a`-`0d` answer "not supported",
     * which looks like the end of the map but is not).
     *
     * Slots are the device's own mode table, names read from `1f 01 05 00`: 0 Quiet,
     * 1 Aware, 2 Home, 3 unnamed. Only the two ends are mapped. Home is an
     * eleven-point level this driver cannot express: [read] reports any level but
     * `00` as AMBIENT.
     */
    object BoseQc45 :
        AncDriver,
        BoseSettingsDriver,
        MultipointDriver {
        override val modes = setOf(AncMode.ANC, AncMode.AMBIENT)

        /** Quiet, Aware, Home, Commute: see [AncDriver.namesOwnModes]. */
        override val namesOwnModes = true

        override fun readMultipoint(t: Transport): Boolean? =
            BoseMultipoint.state(t.exchange(BoseMultipoint.get()))

        override fun writeMultipoint(t: Transport, on: Boolean) {
            t.exchange(BoseMultipoint.set(on))
        }

        /**
         * The tone controls. Not an [EqDriver]: that interface assumes a preset id, and
         * the QC45 has none on the wire.
         */
        fun readEq(t: Transport): BoseBands? = BoseEq.state(t.exchange(BoseEq.get()))

        /**
         * One frame per band, as the vendor app sends; each reply carries the full
         * state, so the last one is the answer. Whether a partial write keeps the other
         * bands is untested.
         */
        internal fun writeEq(t: Transport, bands: BoseBands): BoseBands? {
            val replies = BoseEq.setAll(bands).map { t.exchange(it) }
            return BoseEq.state(replies.last())
        }

        /** The last band's reply, or a fresh read when it said nothing. */
        fun setTone(t: Transport, bands: BoseBands): Confirmation<BoseBands> =
            confirm(bands, writeEq(t, bands) ?: readEq(t))

        fun readButton(t: Transport): BoseButton.Action? =
            BoseButton.state(t.exchange(BoseButton.get()))

        internal fun writeButton(t: Transport, action: BoseButton.Action): BoseButton.Action? =
            BoseButton.state(t.exchange(BoseButton.set(action)))

        fun setButton(t: Transport, action: BoseButton.Action): Confirmation<BoseButton.Action> =
            confirm(action, writeButton(t, action) ?: readButton(t))

        /**
         * The mode table and the active slot in one exchange: the `1f 01` reply already
         * carries a `1f 03` Status.
         */
        fun readModes(t: Transport): CncModes? {
            val buffer = t.exchange(BoseCncModes.list())
            val modes = BoseCncModes.modes(buffer)
            if (modes.isEmpty()) return null
            // `1f 08` (slot occupancy) comes in the same reply; without it a free slot
            // cannot be told from a full one.
            return CncModes(modes, BoseCncModes.activeSlot(buffer), BoseCncModes.slotsOf(buffer))
        }

        /** Turns a mode's wind block on or off, confirmed against a fresh read of the table. */
        fun setWindBlock(t: Transport, slot: Int, on: Boolean): Confirmation<CncModes> {
            val mode =
                readModes(t)?.modes?.firstOrNull { it.slot == slot }
                    ?: return Confirmation.Unverifiable
            if (!mode.windBlockMutable) return Confirmation.Unverifiable
            t.exchange(BoseCncModes.setWindBlock(mode, on))
            return confirmBy(readModes(t)) { m ->
                m.modes.firstOrNull { it.slot == slot }?.windBlock ==
                    on
            }
        }

        /**
         * Fills an empty slot, then reads the table back. Sends both frames: the record
         * alone leaves the slot unoccupied and the mode invisible ([BoseCncModes.create]).
         */
        fun createMode(
            t: Transport,
            slot: Int,
            name: BosePromptName,
            level: Int,
        ): Confirmation<CncModes> {
            val slots = readModes(t)?.slots ?: return Confirmation.Unverifiable
            if (slots.holds(slot)) return Confirmation.Unverifiable
            for (frame in BoseCncModes.create(slot, name.id, name.label, level, slots)) {
                t.exchange(frame)
            }
            return confirmBy(readModes(t)) { it.slots?.holds(slot) == true }
        }

        /**
         * Empties a slot. Destructive; refuses slots the device marks not editable
         * (Quiet and Aware are built in and cannot be restored from here).
         *
         * Confirmed by the occupancy bit, not the record: a blanked slot still answers
         * with a full-length record.
         */
        fun deleteMode(t: Transport, slot: Int): Confirmation<CncModes> {
            val before = readModes(t) ?: return Confirmation.Unverifiable
            val slots = before.slots ?: return Confirmation.Unverifiable
            if (!slots.holds(slot)) return Confirmation.Unverifiable
            if (before.modes.none {
                    it.slot == slot && it.editable
                }
            ) {
                return Confirmation.Unverifiable
            }
            for (frame in BoseCncModes.delete(slot, slots)) {
                t.exchange(frame)
            }
            return confirmBy(readModes(t)) { it.slots?.holds(slot) == false }
        }

        /**
         * Selects a slot, confirmed against the slot the device reports: the button on
         * the headphones can change it at the same time.
         */
        fun selectMode(t: Transport, slot: Int): Confirmation<CncModes> {
            t.exchange(BoseCncModes.select(slot))
            return confirmBy(readModes(t)) { it.active == slot }
        }

        /**
         * Sets one mode's level on the eleven-point scale.
         *
         * Re-reads first: the level is written inside a record that also carries the
         * mode's name and [BoseCncModes.Mode.nameId], and stale copies would rename it.
         * Only modes the device marks editable; writes to Quiet and Aware are untested.
         */
        fun setModeLevel(t: Transport, slot: Int, level: Int): Confirmation<CncModes> {
            val mode =
                readModes(t)?.modes?.firstOrNull { it.slot == slot }
                    ?: return Confirmation.Unverifiable
            if (!mode.editable) return Confirmation.Unverifiable
            t.exchange(BoseCncModes.setLevel(mode, level))
            // A slot missing from the reading says nothing about the level.
            val after = readModes(t)?.takeIf { m -> m.modes.any { it.slot == slot } }
            return confirmBy(after) { m -> m.modes.first { it.slot == slot }.level == level }
        }

        private const val QUIET: Byte = 0x00
        private const val AWARE: Byte = 0x01

        override fun read(t: Transport): AncMode? {
            // `01 05` reads the active level and is read-only (writes are refused
            // `04 01 05`). The payload is `0b <level> 03`, so the level is the sixth
            // byte; `0b` is a constant.
            val r = t.exchange(BoseFrame.encode(0x01, 0x05, BoseOperator.GET))
            // `0a` is the transparent end and `00` the quiet one (cross-checked against
            // the slot table's "Aware"). Every level between reads AMBIENT here.
            val level = r.getOrNull(5) ?: return null
            return if (level == 0x00.toByte()) AncMode.ANC else AncMode.AMBIENT
        }

        override fun write(t: Transport, mode: AncMode) {
            val slot = if (mode == AncMode.ANC) QUIET else AWARE
            // Operator 05 is Start, and the payload is `<slot> 01`, not `01 <slot>`.
            t.exchange(BoseFrame.encode(0x1f, 0x03, BoseOperator.START, byteArrayOf(slot, 0x01)))
        }

        override fun name(t: Transport): String? = Bose.name(t)
    }

    /** Shared by both Bose models, whose framing is identical. */
    private object Bose {
        /**
         * `01 02`, the device name as the owner set it (see [BoseName.of] for the leading
         * byte). `01 01` GET_ALL returns the same frame, so callers already reading
         * settings should use [BoseAll.name]; this is for identifying a renamed device.
         */
        fun name(t: Transport): String? =
            BoseFrame.frames(t.exchange(BoseName.get())).firstNotNullOfOrNull {
                BoseFrame.payload(it, BoseName.BLOCK, BoseName.FN)?.let(BoseName::of)
            }
    }

    /**
     * Bose QC35. Same framing as the QC45; ANC is `01 06` (unsupported on the QC45)
     * with three states: `00` Off, `01` High, `03` Low. There is no pass-through
     * ([AncMode.ANC_LOW]).
     *
     * The byte meanings come from the vendor app's labels (Bose Connect shows
     * High/Low/Off), not from this code: an earlier table here was self-consistent
     * and inverted, and only an outside reference catches that.
     */
    object BoseQc35 :
        AncDriver,
        BoseSettingsDriver {
        private val table =
            ModeTable("the QC35", AncMode.OFF to 0x00, AncMode.ANC to 0x01, AncMode.ANC_LOW to 0x03)

        override val modes = table.modes

        override fun read(t: Transport): AncMode? =
            table.mode(t.exchange(BoseFrame.encode(0x01, 0x06, BoseOperator.GET)).getOrNull(4))

        override fun write(t: Transport, mode: AncMode) {
            t.exchange(
                BoseFrame.encode(0x01, 0x06, BoseOperator.SET_GET, byteArrayOf(table.byte(mode))),
            )
        }

        /**
         * Forgets a paired device, only one that is not connected. The connected check
         * uses a list read in this call: order and connected bits change, so a stale
         * list could name a different device. Narrower than Bose Connect, which also
         * forgets a live device.
         */
        fun forget(t: Transport, address: BoseAddress): Forget {
            val before = BoseDevices.state(t.exchange(BoseDevices.list()))
            val target = before.firstOrNull { it.address == address } ?: return Forget.Unverifiable
            if (target.connected) {
                val name = BoseDevices.name(t.exchange(BoseDevices.info(address.bytes)))
                return Forget.Connected(name)
            }
            t.exchange(BoseForget.frame(address.bytes))
            // Re-read: the Result echo repeats the address whether or not the entry went.
            val after = BoseDevices.state(t.exchange(BoseDevices.list()))
            if (after.isEmpty()) return Forget.Unverifiable
            return if (after.none { it.address == address }) Forget.Forgot else Forget.StillThere
        }

        /**
         * The paired devices with their names: one exchange for the list, then one
         * `04 05` INFO per device (it is keyed by address; there is no batch form).
         */
        fun readDevices(t: Transport): List<BoseDevice> =
            BoseDevices.state(t.exchange(BoseDevices.list())).map { d ->
                d.copy(name = BoseDevices.name(t.exchange(BoseDevices.info(d.address.bytes))))
            }

        /** Whether the headphones are advertising for a new device right now. */
        fun readPairing(t: Transport): Boolean? = BosePairing.on(t.exchange(BosePairing.get()))

        /**
         * Bose Connect's CONNECT NEW, confirmed by a separate Get: the START's Result
         * only says the transaction ran.
         */
        fun startPairing(t: Transport): Confirmation<Boolean> {
            t.exchange(BosePairing.enter())
            return confirm(true, BosePairing.on(t.exchange(BosePairing.get())))
        }

        override fun name(t: Transport): String? = Bose.name(t)
    }

    /**
     * SoundLink Revolve, a speaker. Same protocol and channel as the QC35 (BMAP over
     * SPP `00001101`); see `docs/bose-read-surface.md`.
     *
     * Not an [AncDriver]: `01 06` answers `04 01 04` (not supported), as do `01 09`
     * buttons and `01 0a` multipoint. It adds `02 05` charger detect and block `07`.
     */
    object BoseRevolve : BoseSettingsDriver {
        override fun name(t: Transport): String? = Bose.name(t)

        /** Its volume on its own scale, `05 05`. Read only; see [BoseVolume]. */
        fun readVolume(t: Transport): BoseLoudness? = BoseVolume.state(t.exchange(BoseVolume.get()))

        /**
         * Auto-standby in minutes, `01 04`. Read directly: GET_ALL was never tested on
         * this unit, while this function was (180 -> 60 -> 180).
         */
        fun readStandby(t: Transport): BoseStandby? =
            BoseStandbyTimer.state(
                BoseFrame.payload(
                    t.exchange(BoseStandbyTimer.get()),
                    0x01,
                    BoseStandbyTimer.FN,
                ) ?: return null,
            )

        /** Whether it is on the charger, `02 05`. */
        fun readCharging(t: Transport): Boolean? =
            when (
                BoseFrame
                    .payload(
                        t.exchange(BoseFrame.encode(0x02, 0x05, BoseOperator.GET)),
                        0x02,
                        0x05,
                    )?.getOrNull(0)
            ) {
                0x00.toByte() -> false
                0x01.toByte() -> true
                else -> null
            }
    }

    /**
     * JBL Tour One M2, over GATT. The ANC body is TLV pairs: `01` ANC, `02` ambient,
     * `03` TalkThru; exactly one is set, and all zero is OFF.
     */
    object JblBes :
        AncDriver,
        JblSharedSettings,
        SpatialDriver,
        SmartAvDriver {
        override val modes =
            setOf(AncMode.OFF, AncMode.ANC, AncMode.AMBIENT, AncMode.TALK_THRU)

        /** `aa 91 07 12 01 <anc> 02 <amb> 03 <talkthru>`. */
        override fun read(t: Transport): AncMode? {
            // Check the command byte, not only `aa`: every frame starts `aa`, including
            // the `aa b1` poll the chip sends every four seconds.
            return Bes.ask(t, Bes.encode(ANC_CMD, 0x11)) { r ->
                if (r.size < 10 || r[0] != Bes.HEADER || r[1] != ANC_CMD) return@ask null
                when {
                    r[5] == 0x01.toByte() -> AncMode.ANC
                    r[7] == 0x01.toByte() -> AncMode.AMBIENT
                    r[9] == 0x01.toByte() -> AncMode.TALK_THRU
                    else -> AncMode.OFF
                }
            }
        }

        private const val ANC_CMD: Byte = 0x91.toByte()

        /** `aa 11` asks; [Bes.name] decodes. Shared with the LIVE PRO 2. */
        override fun name(t: Transport): String? = Bes.ask(t, OutFrame(Bes.NAME_GET), Bes::name)

        override fun write(t: Transport, mode: AncMode) {
            val anc = if (mode == AncMode.ANC) 1 else 0
            val amb = if (mode == AncMode.AMBIENT) 1 else 0
            // Exactly one slot is set; OFF is all three zero, as the device reports it.
            val talk = if (mode == AncMode.TALK_THRU) 1 else 0
            t.exchange(
                Bes.encode(
                    ANC_CMD,
                    0x10,
                    0x01,
                    anc.toByte(),
                    0x02,
                    amb.toByte(),
                    0x03,
                    talk.toByte(),
                ),
            )
        }

        override fun readAutoOff(t: Transport): TimedOff? =
            Bes.ask(t, JblAutoOff.get(), JblAutoOff::state)

        /**
         * Returns Unit: the reply `aa 00 02 33 00` only acknowledges the frame.
         * [readAutoOff] is what says whether it took.
         */
        internal fun writeAutoOff(t: Transport, v: TimedOff) {
            t.exchange(JblAutoOff.set(v))
        }

        fun readCurve(t: Transport): EqCurve? = Bes.ask(t, JblEq.get(), JblEq::curve)

        /** Read only; [JblSafeSound] says why. */
        fun readVolumeLimit(t: Transport): Boolean? =
            Bes.ask(t, JblSafeSound.get(), JblSafeSound::state)

        fun readSpatial(t: Transport): Spatial? = Bes.ask(t, JblSpatial.get(), JblSpatial::state)

        /**
         * Writes the switch and the mode together (the device has no frame for the switch
         * alone) and returns the state from the reply: `aa 9d` answers with the status
         * frame. Null means unknown.
         */
        internal fun writeSpatial(t: Transport, v: Spatial): Spatial? =
            Bes.ask(t, JblSpatial.set(v), JblSpatial::state)

        override fun readVoiceAware(t: Transport): VoiceAware? =
            Bes.ask(t, JblVoiceAware.get(), JblVoiceAware::state)

        /** Level and switch in one frame; the reply is the state, as [writeSpatial]. */
        internal fun writeVoiceAware(t: Transport, v: VoiceAware): VoiceAware? =
            Bes.ask(t, JblVoiceAware.set(v), JblVoiceAware::state)

        fun readSmartTalk(t: Transport): SmartTalk? =
            Bes.ask(t, JblSmartTalk.get(), JblSmartTalk::state)

        /** Switch and hold in one frame; the reply is the state, as [writeSpatial]. */
        internal fun writeSmartTalk(t: Transport, v: SmartTalk): SmartTalk? =
            Bes.ask(t, JblSmartTalk.set(v), JblSmartTalk::state)

        fun readLowVolumeEq(t: Transport): Boolean? =
            Bes.ask(t, JblLowVolumeEq.get(), JblLowVolumeEq::state)

        internal fun writeLowVolumeEq(t: Transport, on: Boolean): Boolean? =
            Bes.ask(t, JblLowVolumeEq.set(on), JblLowVolumeEq::state)

        override fun readSmartAv(t: Transport): SmartAv? =
            Bes.ask(t, JblSmartAv.get(), JblSmartAv::state)

        override fun readGestures(t: Transport): Map<Gesture, GestureAction>? =
            Bes.ask(t, JblGestures.get(), JblGestures::state)

        /**
         * The charge and whether the cups agreed, from one frame: [JblBattery.cupsDiffer]
         * is what lets one byte stand for the pair.
         */
        fun readCharge(t: Transport): JblCharge? = Bes.ask(t, JblBattery.get(), JblBattery::charge)

        override fun readAutoPlay(t: Transport): Boolean? =
            Bes.ask(t, JblAutoPlay.get(), JblAutoPlay::state)

        /** The reply `aa 00 02 35 <on>` is an ack, so this re-reads. */
        internal fun writeAutoPlay(t: Transport, on: Boolean): Boolean? {
            t.exchange(JblAutoPlay.set(on))
            return readAutoPlay(t)
        }

        override fun readBalance(t: Transport): Balance? =
            Bes.ask(t, JblBalance.get(), JblBalance::state)

        /** Writes the level back as read; [Balance] says why it is not offered. */
        internal fun writeBalance(t: Transport, v: Balance): Balance? =
            Bes.ask(t, JblBalance.set(v), JblBalance::state)

        /** Read only; see [JblPsap]. */
        fun readPsap(t: Transport): Boolean? = Bes.ask(t, JblPsap.get(), JblPsap::state)

        /**
         * Binds [g] to [want], and writes [was] back if the device refuses.
         *
         * A refusal comes back as `<gesture> 00`, which clears the binding, so restoring
         * means writing the old value again. [was] is the caller's last read, not re-read
         * here. The restore is confirmed from its own status frame.
         */
        override fun writeGesture(
            t: Transport,
            g: Gesture,
            want: GestureAction,
            was: GestureAction,
        ): GestureWrite {
            val got =
                Bes.ask(t, JblGestures.set(g, want)) { JblGestures.changed(it, g) }
                    ?: return GestureWrite.Unanswered
            if (got == want) return GestureWrite.Took(got)
            // Nothing to restore into an empty slot.
            if (was == GestureAction.NONE) {
                return GestureWrite.RefusedAndRestored(want, GestureAction.NONE)
            }
            val back =
                Bes.ask(t, JblGestures.set(g, was)) { JblGestures.changed(it, g) }
                    ?: return GestureWrite.RefusedAndLost(want, was)
            return if (back == was) {
                GestureWrite.RefusedAndRestored(want, back)
            } else {
                GestureWrite.RefusedAndLost(want, was)
            }
        }

        /** Voice Prompts. Read only; [JblVoicePrompts] says why. */
        override fun readVoicePrompts(t: Transport): Boolean? =
            Bes.ask(t, JblVoicePrompts.get(), JblVoicePrompts::state)

        /** Customize ANC. Read only; [JblAdvancedAnc] says why. */
        override fun readAdvancedAnc(t: Transport): AdvancedAnc? =
            Bes.ask(t, JblAdvancedAnc.get(), JblAdvancedAnc::state)

        /**
         * One key of the `aa b1` feature bag ([JblFeature.Key.LE_AUDIO],
         * [JblFeature.Key.AURACAST]). One key per exchange: a get answers only the first
         * key asked.
         */
        fun readFeature(t: Transport, key: JblFeature.Key): Boolean? =
            Bes.ask(t, JblFeature.get(key)) { JblFeature.state(it, key) }

        /**
         * Switches the pair off, ending the session ([JblPowerOff]). Returns nothing: the
         * link drops before anything could be read back.
         */
        fun powerOff(t: Transport) {
            t.exchange(JblPowerOff.off())
        }

        internal fun writeSmartAv(t: Transport, v: SmartAv): SmartAv? =
            Bes.ask(t, JblSmartAv.set(v), JblSmartAv::state)

        /**
         * Reads the curve, writes [table] and [gains] into that frame, and reads back.
         * The read keeps the thirteen undecoded bytes as the device had them.
         */
        internal fun writeCurve(t: Transport, table: JblCurveTable, gains: List<Float>): EqCurve? {
            val read = t.exchange(JblEq.get())
            val frame = JblEq.set(read, table, gains) ?: return null
            t.exchange(frame)
            return readCurve(t)
        }

        /** The reply is an ack, so confirmed by a re-read. */
        override fun setAutoOff(t: Transport, v: TimedOff): Confirmation<TimedOff> {
            writeAutoOff(t, v)
            return confirm(v, readAutoOff(t))
        }

        /** The reply is the status frame; see [writeSpatial]. */
        override fun setSpatial(t: Transport, v: Spatial): Confirmation<Spatial> =
            confirm(v, writeSpatial(t, v))

        override fun setVoiceAware(t: Transport, v: VoiceAware): Confirmation<VoiceAware> =
            confirm(v, writeVoiceAware(t, v))

        fun setSmartTalk(t: Transport, v: SmartTalk): Confirmation<SmartTalk> =
            confirm(v, writeSmartTalk(t, v))

        fun setLowVolumeEq(t: Transport, on: Boolean): Confirmation<Boolean> =
            confirm(on, writeLowVolumeEq(t, on))

        override fun setAutoPlay(t: Transport, on: Boolean): Confirmation<Boolean> =
            confirm(on, writeAutoPlay(t, on))

        override fun setBalance(t: Transport, v: Balance): Confirmation<Balance> =
            confirm(v, writeBalance(t, v))

        override fun setSmartAv(t: Transport, v: SmartAv): Confirmation<SmartAv> =
            confirm(v, writeSmartAv(t, v))

        fun setCurve(t: Transport, curve: EqCurve): Confirmation<EqCurve> =
            confirm(curve, writeCurve(t, curve.table, curve.bands.map { it.gain }))
    }

    /**
     * JBL LIVE PRO 2 TWS: the same chip and service as [JblBes], a different ANC
     * protocol.
     *
     * ```
     * OFF        aa 31 01 00                        <- aa 00 02 31 00   ack
     * ANC        aa 31 01 01                        <- aa 00 02 31 00
     * AMBIENT    aa 91 07 10 01 00 02 01 03 00      <- echoed (the M2's frame)
     * TALK_THRU  aa 91 07 10 01 00 02 00 03 01      <- echoed
     * ```
     *
     * [JblBes.read]'s `aa 91 01 11` gives wrong, varying answers here. The state is
     * read with `aa 21 01 31`, which returns two status fields:
     *
     * ```
     * -> aa 21 01 31   <- aa 22 02 31 <anc>  aa 22 02 32 <aa-mode>
     * ```
     *
     * `32` is the SDK's `EnumAAStatus` (`00` off, `01` TalkThru, `02` Ambient) and
     * takes precedence: TalkThru reads `31 01` and `32 01` together. The SDK's own
     * `aa 32 01 <mode>` setter is refused (`aa 00 02 32 04`) except for off.
     *
     * Writes are refused with status `04` unless both buds are in ears, which is
     * why [read] is the confirmation.
     */
    object JblLivePro2 :
        AncDriver,
        EqDriver,
        SmartAvDriver,
        JblSharedSettings by JblBes {
        override val modes =
            setOf(AncMode.OFF, AncMode.ANC, AncMode.AMBIENT, AncMode.TALK_THRU)

        /** `aa 31 01 <on>`: ANC on/off, acked with `aa 00`, not echoed. */
        private const val SET_ANC: Byte = 0x31

        /** Status ids: `31` ANC, `32` ambient-aware mode. */
        private const val ANC_STATUS: Byte = 0x31
        private const val AA_STATUS: Byte = 0x32

        /** `EnumAAStatus` in the vendor SDK; `00` is off. */
        private const val AA_TALK_THRU: Byte = 0x01
        private const val AA_AMBIENT: Byte = 0x02

        private const val ON: Byte = 0x01

        override fun read(t: Transport): AncMode? {
            val buffer = t.exchange(Bes.encode(Bes.STATUS_GET, ANC_STATUS))
            // No ANC field means the reply is not an answer to this request.
            val anc = field(buffer, ANC_STATUS) ?: return null
            return when (field(buffer, AA_STATUS)) {
                AA_TALK_THRU -> AncMode.TALK_THRU
                AA_AMBIENT -> AncMode.AMBIENT
                else -> if (anc == ON) AncMode.ANC else AncMode.OFF
            }
        }

        override fun write(t: Transport, mode: AncMode) {
            val frame =
                when (mode) {
                    AncMode.OFF -> Bes.encode(SET_ANC, 0x00)
                    AncMode.ANC -> Bes.encode(SET_ANC, ON)
                    AncMode.AMBIENT -> advanced(ambient = ON, talkThru = 0)
                    AncMode.TALK_THRU -> advanced(ambient = 0, talkThru = ON)
                    AncMode.ANC_LOW -> throw IllegalArgumentException("the LIVE PRO 2 has no $mode")
                }
            t.exchange(frame)
        }

        /** `aa 11` asks; [Bes.name] decodes. Same as the M2. */
        override fun name(t: Transport): String? = Bes.ask(t, OutFrame(Bes.NAME_GET), Bes::name)

        /**
         * This model's Audio/Video payloads ([JblSmartAv.TOUR_ONE_M2] explains the
         * table). VIDEO matches the M2; AUDIO differs. No OFF: the vendor app offers
         * none on this model.
         */
        val SMART_AV =
            mapOf(
                SmartAv.AUDIO to Hex.parse("00012e001801ffff"),
                SmartAv.VIDEO to Hex.parse("c5002e005000ffff"),
            )

        /** Walks the buffer, as [readCharge] does. */
        override fun readSmartAv(t: Transport): SmartAv? = smartAv(t.exchange(JblSmartAv.get()))

        /** The reply is an `aa 83` status frame carrying the new mode, so no re-read. */
        internal fun writeSmartAv(t: Transport, v: SmartAv): SmartAv? {
            val payload = SMART_AV[v] ?: return null
            return smartAv(t.exchange(JblSmartAv.set(payload)))
        }

        override fun setSmartAv(t: Transport, v: SmartAv): Confirmation<SmartAv> =
            confirm(v, writeSmartAv(t, v))

        private fun smartAv(buffer: ByteArray): SmartAv? {
            JblSmartAv.state(buffer, SMART_AV)?.let { return it }
            val frame = Bes.frame(buffer) { JblSmartAv.state(it, SMART_AV) != null } ?: return null
            return JblSmartAv.state(frame, SMART_AV)
        }

        /** Which buds are worn; [findBud] needs it. */
        fun readInEar(t: Transport): InEar? = Bes.ask(t, JblInEar.get(), JblInEar::state)

        /**
         * Starts or stops the locating tone on one bud. Returns nothing: `aa 23` read
         * `00` while a bud was audibly beeping, so no read can confirm it. The in-ear
         * guard is the caller's, so the UI does not offer a control that does nothing.
         */
        fun findBud(t: Transport, bud: Bud, on: Boolean) {
            t.exchange(JblBeeping.set(bud, on))
        }

        /**
         * Charge, asked the way the vendor app asks ([JblBattery.getSdk]). Walks the
         * buffer: a reply can start with an unrequested frame.
         */
        fun readCharge(t: Transport): JblCharge? {
            val buffer = t.exchange(JblBattery.getSdk())
            return JblBattery.charge(buffer)
                ?: Bes.frame(buffer) { JblBattery.charge(it) != null }?.let(JblBattery::charge)
        }

        /**
         * The equaliser is a preset index on this model, not the M2's ten-band curve.
         * [EqSetting.levels] is empty: `aa a2` is silent here and `aa 42`'s reply is not
         * decoded, so no band sliders are drawn.
         */
        override fun readEq(t: Transport): EqSetting? =
            Bes.ask(t, JblEqPreset.get(), JblEqPreset::state)?.let { EqSetting(it, emptyList()) }

        /** `aa 40` answers nothing, so this returns a fresh read for `setEq` to compare. */
        override fun writeEq(t: Transport, preset: Int): EqSetting? {
            t.exchange(JblEqPreset.set(preset))
            return readEq(t)
        }

        /**
         * The M2's `aa 91` setter, used here for the two ambient modes. ANC stays `00`:
         * this frame cannot select ANC on this model; [SET_ANC] does.
         */
        private fun advanced(ambient: Byte, talkThru: Byte) =
            Bes.encode(0x91.toByte(), 0x10, 0x01, 0x00, 0x02, ambient, 0x03, talkThru)

        /**
         * One status field from a reply of several concatenated frames: `aa 21 01 31`
         * draws an `aa 22` for `31` and one for `32`, in no fixed order.
         */
        private fun field(buffer: ByteArray, id: Byte): Byte? {
            val frame = Bes.frame(buffer) { Bes.status(it, id) != null } ?: return null
            return Bes.status(frame, id)?.firstOrNull()
        }
    }

    /**
     * Sony WH-1000XM4. Reads answer only in a session whose DATA frames are acked
     * ([SonyFrame] frames, [ackFor] acks); one-shot, `66 02` gets a bare ACK.
     *
     * Bytes 1, 3 and 4 of the mode frame (`02 01 00` in every state) are not
     * identified and are echoed back as read.
     */
    class SonyXm4 :
        AncDriver,
        EqDriver,
        MultipointDriver {
        /**
         * The alternating sequence bit. A frame with the same bit as the last is taken as
         * a retransmission and silently ignored. Per instance, so two headphones never
         * share it; [Registry] builds a driver per device.
         */
        private var seq: Byte = 0

        private fun nextSeq(): Byte {
            val s = seq
            seq = (s.toInt() xor 1).toByte()
            return s
        }

        override val modes = setOf(AncMode.OFF, AncMode.ANC, AncMode.AMBIENT)

        /**
         * `CONNECT_GET_PROTOCOL_INFO`, which opens the session: on a fresh link, `66 02`
         * without it answers only an ACK.
         */
        override fun prepare(t: Transport) {
            exchangeFramed(t, SonyPayload.table1(0x00, 0x00))
        }

        private companion object {
            /** `NcAsmInquiredType.NOISE_CANCELLING_AND_AMBIENT_SOUND_MODE`. */
            const val TYPE: Byte = 0x02

            /** The top of the twenty ambient steps the capability reports. */
            const val AMBIENT_MAX: Byte = 0x14

            /** `AsmId.NORMAL`: Focus on Voice off. */
            const val NORMAL: Byte = 0x00

            /** `AsmId.VOICE`: Focus on Voice on. */
            const val VOICE: Byte = 0x01

            /**
             * Extra reads to find an answer displaced by a volunteered frame. Two covers
             * the one frame measured ahead of a reply; more would stall a silent device on
             * the settings path.
             */
            const val EXTRA_READS = 2

            /** `ALERT_NTFY_PARAM`: the device asking, not answering. */
            const val ALERT: Byte = 0x99.toByte()
        }

        override fun read(t: Transport): AncMode? {
            val asm = current(t) ?: return null
            return when {
                !asm.on -> AncMode.OFF
                !asm.noiseCancelling -> AncMode.AMBIENT
                else -> AncMode.ANC
            }
        }

        override fun write(t: Transport, mode: AncMode) {
            val on: Byte = if (mode == AncMode.OFF) 0x00 else 0x01
            val nc: Byte = if (mode == AncMode.ANC) 0x02 else 0x00
            val ambient: Byte = if (mode == AncMode.ANC) 0x00 else AMBIENT_MAX
            exchangeFramed(t, SonyPayload.table1(0x68, TYPE, on, 0x02, nc, 0x01, NORMAL, ambient))
        }

        /**
         * Focus on Voice: `AsmId`, byte 6 of the frame [write] sends. It only takes in
         * ambient mode; in ANC the write is accepted and ignored, so the setter refuses
         * instead.
         */
        fun readFocusOnVoice(t: Transport): Boolean? = current(t)?.focus

        /** Voice guidance, the spoken prompts. Table 2; see [SonyVoiceGuidance]. */
        fun readVoiceGuidance(t: Transport): Boolean? =
            exchangeFramed(t, SonyVoiceGuidance.get(), SonyVoiceGuidance.RET)
                ?.let(SonyVoiceGuidance::state)

        /**
         * The notify echoes the value; [setVoiceGuidance] still re-reads. Turning it on
         * can make the headphones speak.
         */
        internal fun writeVoiceGuidance(t: Transport, on: Boolean): Boolean? =
            exchangeFramed(t, SonyVoiceGuidance.set(on), SonyVoiceGuidance.NOTIFY)
                ?.let(SonyVoiceGuidance::state)

        /** Writes, then confirms with a read. */
        fun setVoiceGuidance(t: Transport, on: Boolean): Confirmation<Boolean> {
            writeVoiceGuidance(t, on)
            return confirm(on, readVoiceGuidance(t))
        }

        /**
         * Focus on Voice and whether it can be set, from one `67 02` read: each extra
         * exchange is another chance for a notification to put the session one behind.
         */
        fun readFocus(t: Transport): Focus {
            val asm = current(t) ?: return Focus(null, settable = false)
            return Focus(asm.focus, settable = asm.ambient)
        }

        fun setFocusOnVoice(t: Transport, on: Boolean): Confirmation<Boolean> {
            val before = current(t) ?: return Confirmation.Unverifiable
            // Not in ambient mode: the setting has no effect.
            if (!before.ambient) {
                return Confirmation.Contradicted(before.focus ?: return Confirmation.Unverifiable)
            }
            exchangeFramed(t, before.withFocus(on))
            val after = current(t)?.focus
            settle(t)
            return confirm(on, after)
        }

        /** The `67 02 …` frame, or null if the device did not answer with one. */
        private fun current(t: Transport): Asm? =
            exchangeFramed(t, SonyPayload.table1(0x66, TYPE))?.let(Asm::of)

        /**
         * `67 02 <NcAsmEffect> 02 <NcDualSingleValue> 01 <AsmId> <ambient 0-20>`. The
         * `02` and `01` are NcAsmSettingType.DUAL_SINGLE_OFF and
         * AsmSettingType.LEVEL_ADJUSTMENT.
         */
        private class Asm private constructor(
            private val body: ByteArray,
        ) {
            /** NcAsmEffect: the whole noise control on or off. */
            val on: Boolean get() = body[2] != 0x00.toByte()

            /** NcDualSingleValue: anything but off is noise cancelling. */
            val noiseCancelling: Boolean get() = body[4] != 0x00.toByte()

            /** The mode Focus on Voice works in. */
            val ambient: Boolean get() = on && !noiseCancelling

            val focus: Boolean?
                get() =
                    when (body[6]) {
                        NORMAL -> false
                        VOICE -> true
                        else -> null
                    }

            /** This state with only AsmId changed, as a write. */
            fun withFocus(voice: Boolean): SonyPayload {
                val want = body.copyOf()
                want[0] = 0x68
                want[6] = if (voice) VOICE else NORMAL
                return SonyPayload.table1(*want)
            }

            companion object {
                fun of(body: ByteArray): Asm? =
                    if (body.size >= 8 && body[0] == 0x67.toByte()) Asm(body) else null
            }
        }

        /**
         * The equaliser (`docs/sony-settings.md`). Presets seen: `a0`, `a1`, `a2` (the
         * Customs; `a1` reads flat), `16`, `17`. The menu has more, and no frame lists
         * them.
         */
        override fun readEq(t: Transport): EqSetting? =
            exchangeFramed(t, SonyEq.get())?.let(SonyEq::state)

        /**
         * The reply holds two frames, the ack and a `NTFY_PARAM` with the resulting
         * state; [exchangeFramed] takes the last DATA frame, so this returns the state.
         */
        override fun writeEq(t: Transport, preset: Int): EqSetting? =
            exchangeFramed(t, SonyEq.set(preset))?.let(SonyEq::state)

        /**
         * Sets the band levels of the selected preset. The reply is only an ack, so the
         * read is the evidence (Sony's app also re-reads: `58 01 ff ...` then `56 01`).
         * Compares levels only: the preset byte sent is `ff` and the device keeps
         * reporting the real slot.
         */
        fun setEqLevels(t: Transport, levels: List<Int>): Confirmation<EqSetting> {
            exchangeFramed(t, SonyEq.setLevels(levels))
            return confirmBy(readEq(t)) { it.levels == levels }
        }

        /** The band table; it did not change across presets in any capture. */
        override fun bands(t: Transport): List<Int> =
            exchangeFramed(t, SonyEq.getBands())?.let(SonyEq::bands) ?: emptyList()

        /**
         * Which presets this pair has. Empty means it would not say, not that it has
         * none: callers keep their current menu.
         */
        fun readEqPresets(t: Transport): List<Int> =
            exchangeFramed(t, SonyEqCapability.get(), SonyEqCapability.RET)
                ?.let(SonyEqCapability::presets)
                ?: emptyList()

        /**
         * Switches the pair off, ending the session ([SonyPowerOff]). Returns nothing:
         * the link drops; callers watch the radio.
         */
        fun powerOff(t: Transport) {
            exchangeFramed(t, SonyPowerOff.off())
        }

        /** The codec the link settled on. Read only; see [SonyCodec]. */
        fun readCodec(t: Transport): String? =
            exchangeFramed(t, SonyCodec.get(), SonyCodec.RET)?.let(SonyCodec::state)

        fun readAutoOff(t: Transport): AutoOff? =
            exchangeFramed(t, SonyAutoOff.get())?.let(SonyAutoOff::state)

        /** The notify echoes the value set, so this is confirmable from the reply. */
        internal fun writeAutoOff(t: Transport, mode: AutoOff): AutoOff? =
            exchangeFramed(t, SonyAutoOff.set(mode))?.let(SonyAutoOff::state)

        /** The notify, or a read when nothing came back. */
        fun setAutoOff(t: Transport, mode: AutoOff): Confirmation<AutoOff> =
            confirm(mode, writeAutoOff(t, mode) ?: readAutoOff(t))

        /**
         * Speak-to-Chat's three settings, one frame. Expects `fb` and `fd`: a write's
         * notify is a valid answer to a read that raced it.
         */
        fun readChatDetail(t: Transport): ChatDetail? =
            exchangeFramed(t, SonyChatDetail.get(), SonyChatDetail.RET, SonyChatDetail.NOTIFY)
                ?.let(SonyChatDetail::state)

        internal fun writeChatDetail(t: Transport, detail: ChatDetail): ChatDetail? =
            exchangeFramed(
                t,
                SonyChatDetail.set(detail),
                SonyChatDetail.RET,
                SonyChatDetail.NOTIFY,
            )?.let(SonyChatDetail::state)

        fun setChatDetail(t: Transport, detail: ChatDetail): Confirmation<ChatDetail> =
            confirm(detail, writeChatDetail(t, detail))

        fun readSoundQuality(t: Transport): SoundQuality? =
            exchangeFramed(t, SonySoundQuality.get())?.let(SonySoundQuality::state)

        internal fun writeSoundQuality(t: Transport, mode: SoundQuality): SoundQuality? =
            exchangeFramed(t, SonySoundQuality.set(mode))?.let(SonySoundQuality::state)

        /** The notify, or a read when nothing came back. */
        fun setSoundQuality(t: Transport, mode: SoundQuality): Confirmation<SoundQuality> =
            confirm(mode, writeSoundQuality(t, mode) ?: readSoundQuality(t))

        fun readButton(t: Transport): SonyButton.Action? =
            exchangeFramed(t, SonyButton.get())?.let(SonyButton::state)

        /** The actions this pair allows on its key, from `f0 06`. */
        fun buttonPresets(t: Transport): List<SonyButton.Action> =
            exchangeFramed(t, SonyButton.capabilities(), SonyButton.RET_CAPABILITY)
                ?.let(SonyButton::presets)
                .orEmpty()

        /**
         * Asks to change the key and returns what the device said. The device only
         * raises its confirmation alert after [SonyButton.subscribeAlerts], and only for
         * a real change: writing the current value draws nothing ([ButtonWrite.Unchanged]).
         */
        fun beginButtonWrite(t: Transport, action: SonyButton.Action): ButtonWrite {
            t.send(frame(SonyButton.subscribeAlerts()))
            val reply =
                exchangeFramed(t, SonyButton.set(action), ALERT, SonyButton.NOTIFY)
                    ?: return ButtonWrite.Unchanged
            return if (SonyButton.asksAboutKeyAssign(reply)) {
                ButtonWrite.Asks
            } else {
                ButtonWrite.Unchanged
            }
        }

        /**
         * Answers the device's question. A yes commits and drops the link at once, so
         * the send fails while succeeding; the exception is ignored. The caller must
         * reconnect and re-read to learn the outcome. A no is orderly: an `f9` echo and
         * no change.
         */
        fun answerButtonAlert(t: Transport, yes: Boolean) {
            runCatching {
                t.send(frame(SonyButton.answer(yes)))
            }
        }

        /**
         * The on/off settings in [SonySwitch] (reads confirmed against the XM4 and
         * Sound Connect). The write returns the echo; [setSwitch] confirms with a read.
         */
        fun readSwitch(t: Transport, switch: SonySwitch): Boolean? =
            exchangeFramed(t, switch.get(), *switch.answers)?.let(switch::state)

        internal fun writeSwitch(t: Transport, switch: SonySwitch, on: Boolean): Boolean? =
            exchangeFramed(t, switch.set(on), *switch.answers)?.let(switch::state)

        /**
         * Writes, reads back, and reports which happened. The read is never skipped:
         * some writes are acked and do not take ([SonyButton]).
         */
        fun setSwitch(t: Transport, switch: SonySwitch, on: Boolean): Confirmation<Boolean> {
            writeSwitch(t, switch, on)
            val after = readSwitch(t, switch)
            settle(t)
            return confirm(on, after)
        }

        /**
         * Acks whatever the write left in flight. A write can emit more than its answer
         * (DSEE draws an `e9` NTFY_PARAM and a late `17` upscaling notify), and an unacked
         * DATA frame stalls the stop-and-wait device. It belongs in the driver because
         * only the driver can parse frames to ack them. Bounded; contents are discarded.
         */
        private fun settle(t: Transport) {
            repeat(EXTRA_READS) {
                val more = t.receive()
                if (more.isEmpty()) return
                SonyFrame
                    .decodeAll(more)
                    .filter { f -> f.type == SonyFrame.TYPE_DATA_MDR }
                    .forEach { f -> ackFor(f)?.let(t::send) }
            }
        }

        /** See [SonyBattery]. */
        fun readBattery(t: Transport): Battery? =
            exchangeFramed(t, SonyBattery.get(), SonyBattery.RET, SonyBattery.NOTIFY)
                ?.let(SonyBattery::state)

        override fun readMultipoint(t: Transport): Boolean? =
            exchangeFramed(t, SonyMultipoint.get())?.let(SonyMultipoint::state)

        /**
         * Returns nothing: the reply is a notification about a different parameter, so
         * it cannot confirm this one ([SonyMultipoint]).
         */
        override fun writeMultipoint(t: Transport, on: Boolean) {
            exchangeFramed(t, SonyMultipoint.set(on))
        }

        /**
         * Sends one framed payload, acks the answer, and returns its payload.
         *
         * [expect] lists the command bytes that answer this request; without it the last
         * DATA frame is taken whatever it is (a stray `17` notify once read as the answer
         * to a working write). This turns a wrong answer into no answer; it does not
         * resynchronise a session that has fallen one behind. Callers passing nothing
         * keep the original behaviour, which the ANC, EQ and multipoint paths were
         * tested with.
         */
        private fun exchangeFramed(
            t: Transport,
            payload: SonyPayload,
            vararg expect: Byte,
        ): ByteArray? = exchangeOn(t, payload, expect.toList())

        /** [payload] framed for its table, with the next sequence bit. */
        private fun frame(payload: SonyPayload): OutFrame =
            SonyFrame.encode(payload.type, nextSeq(), payload.bytes)

        private fun exchangeOn(
            t: Transport,
            payload: SonyPayload,
            expect: List<Byte>,
        ): ByteArray? {
            val type = payload.type
            // Ack every DATA frame while the window is still open: the XM4 is
            // stop-and-wait, and acking afterwards let one volunteered notification
            // push every later reply one window behind ([Transport.exchange]).
            var got = t.exchange(frame(payload), ::acks)
            var rounds = 0
            while (true) {
                val frames = SonyFrame.decodeAll(got).filter { it.type == type }
                val answer =
                    if (expect.isEmpty()) {
                        frames.lastOrNull()
                    } else {
                        frames.lastOrNull { it.payload.firstOrNull() in expect }
                    }
                if (answer != null) return answer.payload
                // Bounded: covers an answer behind one volunteered frame.
                if (expect.isEmpty() || rounds++ >= EXTRA_READS) return null
                got = t.receive()
                if (got.isEmpty()) return null
            }
        }

        /**
         * One ack per DATA frame in [got], in order: the transport sends only the acks it
         * has not sent yet, so a missing one would shift the rest.
         */
        private fun acks(got: ByteArray): List<OutFrame> =
            SonyFrame.decodeAll(got).mapNotNull(::ackFor)

        /**
         * The ack a DATA frame expects: type 01, sequence inverted. Both tables: the
         * device withholds its next frame until the current one is acked, so an unacked
         * table-2 notify would stall the session.
         */
        private fun ackFor(frame: SonyFrame.Frame): OutFrame? =
            if (frame.type != SonyFrame.TYPE_DATA_MDR &&
                frame.type != SonyFrame.TYPE_DATA_MDR_NO2
            ) {
                null
            } else {
                SonyFrame.encode(
                    SonyFrame.TYPE_ACK,
                    (frame.seq.toInt() xor 1).toByte(),
                    ByteArray(0),
                )
            }
    }

    /**
     * JLab JBuds Sport ANC 4, on plain SPP. Its `47` reply is not a success signal
     * (a nonexistent mode draws the same), so [read] confirms.
     *
     * The vendor app reads the mode from the device: set it here, cold-start
     * `com.jlab.app`, and it shows the new mode. A quick way to tell whether a device
     * has a read.
     */
    object JLabQcy :
        AncDriver,
        SpatialDriver {
        private val table =
            ModeTable("the JLab", AncMode.OFF to 0x00, AncMode.ANC to 0x01, AncMode.AMBIENT to 0x02)

        override val modes = table.modes

        /**
         * `c0 ff 00 44 00 00 01 00 04` -> `00 ff 01 45 03 00 <mode> <a> <b> 00 <sum> 00`.
         *
         * The mode is the seventh byte of the reply, wherever the reply starts: after an
         * idle link it can arrive after its window and land in the next read, so [ask]
         * and [JLabFrame.replyTo] search for it. `<a> <b>` vary (`04 04` with ANC on,
         * `00 00` off). The reply checksum follows no rule found so far, so it is not
         * checked.
         */
        override fun read(t: Transport): AncMode? =
            ask(t, JLabFrame.read(0x44)) { r ->
                JLabFrame.replyTo(r, 0x45, atLeast = 7)?.let { table.mode(it[6]) }
            }

        /**
         * `00` is Off (tested). The trailing `04 04` is sent for every mode; the device normalises
         * it.
         */
        override fun write(t: Transport, mode: AncMode) {
            val m = table.byte(mode)
            t.exchange(JLabFrame.request(0x46, m, 0x04, 0x04))
        }

        /** The framing lives in [JLabFrame]; this name stays for the ANC code above. */
        fun checksummed(body: ByteArray): OutFrame = JLabFrame.checksummed(body)

        /**
         * Asks, and reads once more if the window closed empty (a first read after an
         * idle link took 420 ms against a ~400 ms window). One retry, not a loop. Also
         * drains the `31` battery frame the device broadcasts every ten seconds.
         */
        private fun <T> ask(t: Transport, request: OutFrame, decode: (ByteArray) -> T?): T? =
            decode(t.exchange(request)) ?: decode(t.receive())

        fun readBattery(t: Transport): BudBattery? = ask(t, JLabBattery.get(), JLabBattery::state)

        fun readSpatial(t: Transport): Boolean? = ask(t, JLabSpatial.get(), JLabSpatial::state)

        fun readSpatialMode(t: Transport): SpatialMode? =
            ask(t, JLabSpatialMode.get(), JLabSpatialMode::state)

        /**
         * Two writes, and either can land alone (no frame carries both); each is read
         * back, so a half-applied edit shows as a mismatch. Switch first, mode last.
         */
        override fun setSpatial(t: Transport, v: Spatial): Confirmation<Spatial> {
            val on = writeSpatial(t, v.on)
            val mode = writeSpatialMode(t, v.mode)
            return confirm(v, if (on == null || mode == null) null else Spatial(on, mode))
        }

        /** Re-reads: `75` echoes the value sent, not the device's state. */
        internal fun writeSpatial(t: Transport, on: Boolean): Boolean? {
            t.exchange(JLabSpatial.set(on))
            return readSpatial(t)
        }

        /** Re-reads: `53` answers `01` for every mode, carrying no state. */
        internal fun writeSpatialMode(t: Transport, mode: SpatialMode): SpatialMode? {
            val frame = JLabSpatialMode.set(mode) ?: return null
            t.exchange(frame)
            return readSpatialMode(t)
        }

        fun readEq(t: Transport): JLabCurve? = ask(t, JLabEq.get(), JLabEq::state)

        /** The four stored curves, needed to send a preset's curve. */
        fun readEqPresets(t: Transport): List<List<Int>>? =
            ask(t, JLabEq.presets(), JLabEq::allPresets)

        /**
         * Can raise band levels. Re-reads: `4b` reports neither the request nor the
         * state.
         */
        fun setEq(t: Transport, curve: JLabCurve): Confirmation<JLabCurve> {
            val frame = JLabEq.set(curve.preset, curve.levels) ?: return Confirmation.Unverifiable
            t.exchange(frame)
            return confirm(curve, readEq(t))
        }

        fun readSafeHearing(t: Transport): JLabSafeHearing.Level? =
            ask(t, JLabSafeHearing.get(), JLabSafeHearing::state)

        /** Re-reads: `69` answers `01` for every level. */
        fun setSafeHearing(
            t: Transport,
            level: JLabSafeHearing.Level,
        ): Confirmation<JLabSafeHearing.Level> {
            t.exchange(JLabSafeHearing.set(level))
            return confirm(level, readSafeHearing(t))
        }

        fun readTouch(t: Transport): Map<Pair<JLabTouch.Side, JLabTouch.Tap>, JLabTouch.Action>? =
            ask(t, JLabTouch.get(), JLabTouch::state)
    }
}
