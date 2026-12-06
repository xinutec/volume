package org.xinutec.volume.protocol

/** The BMAP operator, byte 2 of every Bose frame (`BmapPacket$OPERATOR` in Bose Connect). */
enum class BoseOperator(
    val code: Byte,
    val label: String,
) {
    /** Never sent by this repo; what the QC45 does with it is unknown. */
    SET(0x00, "set"),
    GET(0x01, "get"),

    /**
     * Bose's name for `02`; `00` is the plain [SET]. Every Bose write here uses this.
     * It returns the resulting state, so a write answers with a status payload.
     */
    SET_GET(0x02, "set and get"),
    STATUS(0x03, "status"),
    ERROR(0x04, "error"),

    /**
     * Starts a transaction. The ANC mode table (`1f 03`) needs it; EQ, multipoint and the button
     * take [SET_GET].
     */
    START(0x05, "start"),

    /**
     * Ends a transaction: a [START] draws [PROCESSING], one Status frame per item,
     * then this. An end marker, not a setting.
     */
    RESULT(0x06, "result"),
    PROCESSING(0x07, "processing"),
    ;

    companion object {
        fun of(code: Byte): BoseOperator? = entries.firstOrNull { it.code == code }
    }
}

/**
 * The Bose frame: `<block> <fn> <operator> <len> <payload...>`. Every Bose request
 * is built here so the length byte is computed in one place.
 */
object BoseFrame {
    fun encode(block: Byte, fn: Byte, operator: BoseOperator, payload: ByteArray = ByteArray(0)) =
        OutFrame(byteArrayOf(block, fn, operator.code, payload.size.toByte()) + payload)

    /**
     * Splits a reply into its frames: one read can hold several (Bose Connect batches
     * its writes, and the device answers the same way).
     *
     * Driven by the length byte (`4 + payload[3]`); stops at a frame the buffer is too
     * short for rather than searching for the next header, which would invent frames
     * from payload bytes ([Bes.frame] does the same).
     */
    fun frames(buffer: ByteArray): List<ByteArray> {
        val out = mutableListOf<ByteArray>()
        var at = 0
        while (at + 4 <= buffer.size) {
            val end = at + 4 + (buffer[at + 3].toInt() and 0xff)
            if (end > buffer.size) break
            out += buffer.copyOfRange(at, end)
            at = end
        }
        return out
    }

    /**
     * Whether [buffer] already holds the frame that ends the exchange [sent] started,
     * so the transport can stop without waiting out its 400 ms quiet window.
     *
     * The terminator depends on the operator sent (a START draws Processing, one
     * Status per item, then Result; `01 01` GET_ALL returns eight frames):
     *
     * ```
     * sent 01 GET      ends at 03 STATUS    (or 04 ERROR)
     * sent 02 SET_GET  ends at 03 STATUS    (or 04 ERROR)
     * sent 05 START    ends at 06 RESULT    (or 04 ERROR)
     * ```
     *
     * False for anything else, so the caller falls back to its timeout: some
     * functions (`01 07`, `01 08`) answer nothing at all.
     */
    fun terminates(sent: ByteArray, buffer: ByteArray): Boolean {
        if (sent.size < 3) return false
        val block = sent[0]
        val fn = sent[1]
        val ends =
            when (BoseOperator.of(sent[2])) {
                // A GET can also end with RESULT: `04 08 01 00` draws `04 08 06 02 00 03`.
                BoseOperator.GET, BoseOperator.SET_GET -> {
                    setOf(BoseOperator.STATUS, BoseOperator.RESULT, BoseOperator.ERROR)
                }

                BoseOperator.START -> {
                    setOf(BoseOperator.RESULT, BoseOperator.ERROR)
                }

                else -> {
                    return false
                }
            }
        return frames(
            buffer,
        ).any { it[0] == block && it[1] == fn && BoseOperator.of(it[2]) in ends }
    }

    /**
     * The payload of [frame] if it is the expected block/fn/operator, else null.
     * Trusts the length byte, not the array size: the buffer may hold a second frame.
     */
    fun payload(
        frame: ByteArray,
        block: Byte,
        fn: Byte,
        operator: BoseOperator = BoseOperator.STATUS,
    ): ByteArray? {
        if (frame.size < 4) return null
        if (frame[0] != block || frame[1] != fn || frame[2] != operator.code) return null
        val len = frame[3].toInt() and 0xff
        if (frame.size < 4 + len) return null
        return frame.copyOfRange(4, 4 + len)
    }
}

/**
 * The three Bose tone controls, in dB. There is no preset id on the wire: Bose
 * Music's preset buttons just write three band values. [BoseEq.BASS_BOOST] and
 * [BoseEq.TREBLE_BOOST] are what the app was captured sending.
 */
data class BoseBands(
    val bass: Int,
    val mid: Int,
    val treble: Int,
)

/**
 * Bose QC45 equaliser: block `01`, function `07`, decoded from the Bose Music
 * capture (`docs/captures.md`).
 */
object BoseEq {
    const val BLOCK: Byte = 0x01
    const val FN: Byte = 0x07

    const val BASS = 0
    const val MID = 1
    const val TREBLE = 2

    /**
     * The device's own bounds: each band group starts `f6 0a` (`<min> <max> <level>
     * <band>`), and both ends were written and read back.
     */
    val RANGE = -10..10

    fun get() = BoseFrame.encode(BLOCK, FN, BoseOperator.GET)

    /** `01 07 02 02 <level> <band>`, one band per frame. Level first, band second. */
    fun set(band: Int, level: Int): OutFrame {
        require(band in BASS..TREBLE) { "no band $band" }
        require(level in RANGE) { "$level dB is outside $RANGE" }
        val payload = byteArrayOf(level.toByte(), band.toByte())
        return BoseFrame.encode(BLOCK, FN, BoseOperator.SET_GET, payload)
    }

    /** The frames to reach [bands], in the vendor app's order: treble, mid, bass. */
    fun setAll(bands: BoseBands): List<OutFrame> =
        listOf(set(TREBLE, bands.treble), set(MID, bands.mid), set(BASS, bands.bass))

    // dev-lint: allow-test-only the vendor's preset, pinned by its capture; no button yet

    /** What Bose Music sends for its "Bass Boost" button. */
    val BASS_BOOST = BoseBands(bass = 8, mid = 0, treble = 0)

    // dev-lint: allow-test-only the vendor's preset, pinned by its capture; no button yet

    /** What it sends for "Treble Boost": +6, not +8. */
    val TREBLE_BOOST = BoseBands(bass = 0, mid = 0, treble = 6)

    /** Flat. The app's "Reset" is three zeroes, not a separate command. */
    val FLAT = BoseBands(bass = 0, mid = 0, treble = 0)

    /**
     * Decodes `01 07 03 0c` + three groups of `<min> <max> <level> <band>`, indexed by
     * the band byte, not by position.
     */
    fun state(frame: ByteArray): BoseBands? {
        val payload = BoseFrame.payload(frame, BLOCK, FN) ?: return null
        if (payload.size % 4 != 0) return null
        val levels = mutableMapOf<Int, Int>()
        for (i in payload.indices step 4) {
            levels[payload[i + 3].toInt() and 0xff] = payload[i + 2].toInt()
        }
        val bass = levels[BASS] ?: return null
        val mid = levels[MID] ?: return null
        val treble = levels[TREBLE] ?: return null
        return BoseBands(bass, mid, treble)
    }
}

/**
 * `01 0e` SETTINGS_CNC_PERSISTENCE (Bose Music's `SettingsCncPersistence`).
 *
 * ```
 * -> 01 0e 01 00        <- 01 0e 03 01 01
 * -> 01 0e 02 01 00     <- 01 0e 03 01 00
 * -> 01 0e 02 01 01     <- 01 0e 03 01 01
 * ```
 *
 * A plain boolean: the Status echoes the byte written (unlike [BoseMultipoint]'s
 * flags). The name is the vendor's, but it does not govern whether the ANC mode
 * survives a power cycle: the slot and level came back with it on and with it off.
 * What it does control is unknown, and the card says so.
 */
object BoseCncPersistence {
    const val BLOCK: Byte = 0x01
    const val FN: Byte = 0x0e

    fun get() = BoseFrame.encode(BLOCK, FN, BoseOperator.GET)

    fun set(on: Boolean) =
        BoseFrame.encode(BLOCK, FN, BoseOperator.SET_GET, byteArrayOf(if (on) 0x01 else 0x00))

    fun state(frame: ByteArray): Boolean? {
        val payload = BoseFrame.payload(frame, BLOCK, FN) ?: return null
        return payload.firstOrNull()?.let { it.toInt() == 1 }
    }
}

/**
 * Multipoint: block `01`, function `0a`. Tested on and off with read-back. The XM4
 * refuses the same setting ([SonyMultipoint]), so neither vendor's result carries
 * over.
 *
 * The read sweep did not list `01 0a` though it answers a Get, so that sweep's
 * function list is incomplete.
 */

object BoseMultipoint {
    const val BLOCK: Byte = 0x01
    const val FN: Byte = 0x0a

    fun get() = BoseFrame.encode(BLOCK, FN, BoseOperator.GET)

    fun set(on: Boolean) =
        BoseFrame.encode(BLOCK, FN, BoseOperator.SET_GET, byteArrayOf(if (on) 0x01 else 0x00))

    /**
     * Whether it is on, from `01 0a 03 01 <flags>`. Enabled is bit 0 (off reads `06`,
     * on `07`); bits 1-2 are something else. The status is not the byte written.
     */
    fun state(frame: ByteArray): Boolean? {
        val payload = BoseFrame.payload(frame, BLOCK, FN) ?: return null
        val flags = payload.firstOrNull() ?: return null
        return (flags.toInt() and 0x01) != 0
    }
}

/**
 * The Action button's shortcut: block `01`, function `09`. Only two actions were
 * tested, so others decode to null.
 */
object BoseButton {
    const val BLOCK: Byte = 0x01
    const val FN: Byte = 0x09

    /** Undecoded; present in both directions of every frame seen, so sent as is. */
    private val SELECTOR = byteArrayOf(0x80.toByte(), 0x09)

    /** Named from Bose Music's labels; see the action log in `docs/captures.md`. */
    enum class Action(
        val code: Byte,
    ) {
        HEAR_BATTERY_LEVEL(0x03),
        SPOTIFY(0x10),
    }

    fun get() = BoseFrame.encode(BLOCK, FN, BoseOperator.GET)

    fun set(action: Action) =
        BoseFrame.encode(
            BLOCK,
            FN,
            BoseOperator.SET_GET,
            SELECTOR + action.code,
        )

    /**
     * `01 09 03 0b 80 09 <action>` + eight trailing bytes. The trailer
     * (`00 01 40 08 00 00 00 80`) did not change with the action and is not a mask of
     * the available actions; it is left undecoded.
     */
    fun state(frame: ByteArray): Action? {
        val payload = BoseFrame.payload(frame, BLOCK, FN) ?: return null
        if (payload.size < 3) return null
        if (payload[0] != SELECTOR[0] || payload[1] != SELECTOR[1]) return null
        return Action.entries.firstOrNull { it.code == payload[2] }
    }
}

/**
 * The settings block as `01 01` GET_ALL returns it. Read with operator `05` START:
 * a Get is refused `04 01 05`. The device streams Processing, one Status per
 * setting, then Result, all in one read ([BoseFrame.frames]).
 */
data class BoseAll(
    val voicePrompts: Boolean? = null,
    /** Shares [voicePrompts]' byte; see [BoseVoicePromptLanguage]. */
    val promptLanguage: BoseVoicePromptLanguage? = null,
    /**
     * The languages this unit offers, from the four bytes after the flags. Each model
     * offers a different subset of the SDK's twenty-two, so pickers use this list, not
     * the enum.
     */
    val supportedLanguages: List<BoseVoicePromptLanguage> = emptyList(),
    val standby: BoseStandby? = null,
    val sidetone: SidetoneLevel? = null,
    /** The three tone bands. Present on the QC45; the QC35 does not list `01 07`. */
    val tone: BoseBands? = null,
    /** What the action button does, `01 09`. */
    val button: BoseButton.Action? = null,
    /** Two devices at once, `01 0a`. */
    val multipoint: Boolean? = null,
    /** `01 0e`; the name is the vendor's, its effect unknown ([BoseCncPersistence]). */
    val cncPersistence: Boolean? = null,
    /**
     * The name the device holds, not the one Android has bonded: after a rename only
     * this shows the new name.
     */
    val name: String? = null,
)

/**
 * How long the QC35 waits before powering off, `01 04` STANDBY_TIMER.
 *
 * [minutes] is unsigned: "3 hours" is `b4` = 180. The vendor picker writes Never
 * `00`, 5 min `05`, 20 `14`, 40 `28`, 1 h `3c`, 3 h `b4`. Zero means never.
 *
 * `01 04` has a second form: a payload of two or more bytes with `payload[1] & 1`
 * set is an auto-power-down boolean in Bose Connect's parser. Not seen here.
 */
data class BoseStandby(
    val minutes: Int,
) {
    /** The device's own word for `00`. */
    val never: Boolean get() = minutes == 0
}

/**
 * How much of your own voice you hear on a call: `01 0b` SIDETONE, which Bose
 * Connect calls Self Voice. Named from `SidetoneMode` in `com.bose.monet`;
 * confirmed against the app (Medium `02`, Low `03`).
 */
enum class SidetoneLevel(
    val code: Byte,
) {
    OFF(0x00),
    HIGH(0x01),
    MEDIUM(0x02),
    LOW(0x03),
}

/**
 * `01 01` SETTINGS/GET_ALL: the whole block in one exchange (operator START,
 * several frames; see [BoseAll]).
 *
 * The reply lists the functions the device has. On the QC35 it omits `01 07` and
 * `01 08`, which also answer nothing when asked directly: absent, not silent.
 */
object BoseAllSettings {
    const val BLOCK: Byte = 0x01
    const val FN: Byte = 0x01

    fun get() = BoseFrame.encode(BLOCK, FN, BoseOperator.START)

    /**
     * The settings in a GET_ALL reply. Null only when nothing parsed; missing settings
     * stay null in [BoseAll], because absent and unreadable are drawn differently.
     */
    fun state(buffer: ByteArray): BoseAll? {
        val frames = BoseFrame.frames(buffer)
        if (frames.isEmpty()) return null
        var out = BoseAll()
        for (f in frames) {
            BoseFrame.payload(f, BLOCK, BoseVoicePrompts.FN)?.let {
                out =
                    out.copy(
                        voicePrompts = BoseVoicePrompts.enabled(it),
                        promptLanguage = BoseVoicePromptLanguage.of(it),
                        supportedLanguages = BoseVoicePrompts.supported(it),
                    )
            }
            BoseFrame.payload(f, BLOCK, BoseStandbyTimer.FN)?.let {
                out = out.copy(standby = BoseStandbyTimer.state(it))
            }
            BoseFrame.payload(f, BLOCK, BoseSidetone.FN)?.let {
                out = out.copy(sidetone = BoseSidetone.level(it))
            }
            BoseFrame.payload(f, BLOCK, BoseName.FN)?.let {
                out = out.copy(name = BoseName.of(it))
            }
            // Pass the frame, not the payload: each decoder checks block and function itself.
            BoseEq.state(f)?.let { out = out.copy(tone = it) }
            BoseButton.state(f)?.let { out = out.copy(button = it) }
            BoseMultipoint.state(f)?.let { out = out.copy(multipoint = it) }
            BoseCncPersistence.state(f)?.let { out = out.copy(cncPersistence = it) }
        }
        return out
    }
}

/** `01 04` STANDBY_TIMER; see [BoseStandby]. */
object BoseStandbyTimer {
    const val FN: Byte = 0x04

    /**
     * The six values the vendor app offers, in minutes (`0` is Never), each read back
     * from the wire. The field is a whole byte; other values are shown as they are.
     */
    val OFFERED = listOf(0, 5, 20, 40, 60, 180)

    fun get() = BoseFrame.encode(BoseAllSettings.BLOCK, FN, BoseOperator.GET)

    fun set(minutes: Int): OutFrame {
        require(minutes in OFFERED) { "$minutes minutes is not one of $OFFERED" }
        return BoseFrame.encode(
            BoseAllSettings.BLOCK,
            FN,
            BoseOperator.SET_GET,
            byteArrayOf(minutes.toByte()),
        )
    }

    /**
     * Unsigned: "3 hours" is `b4` = 180. Returns null for the auto-power-down form
     * (two or more bytes with bit 0 of `[1]` set) instead of misreading it.
     */
    fun state(payload: ByteArray): BoseStandby? {
        if (payload.isEmpty()) return null
        if (payload.size >= 2 && (payload[1].toInt() and 1) == 1) return null
        return BoseStandby(payload[0].toInt() and 0xff)
    }
}

/** `01 0b` SIDETONE (Bose Connect's Self Voice). */
object BoseSidetone {
    const val FN: Byte = 0x0b

    fun get() = BoseFrame.encode(BoseAllSettings.BLOCK, FN, BoseOperator.GET)

    /**
     * The level is payload `[1]`; `[0]` is a persist flag (`SidetoneEvent`'s first
     * argument). Device: Medium `01 02 0f`, Low `01 03 0f`. The trailing `0f` is not
     * decoded.
     */
    fun level(payload: ByteArray): SidetoneLevel? {
        val code = payload.getOrNull(1) ?: return null
        return SidetoneLevel.entries.firstOrNull { it.code == code }
    }
}

/** `01 03` VOICE_PROMPTS: the switch; the language shares the byte. */
object BoseVoicePrompts {
    const val FN: Byte = 0x03

    /** How many times [set] re-asks before reporting what it sees. */
    private const val SETTLE_READS = 2

    fun get() = BoseFrame.encode(BoseAllSettings.BLOCK, FN, BoseOperator.GET)

    /**
     * The payload as the device holds it now, the basis for any write. Walks the
     * frames: a preceding write can leave its Status ahead of this one.
     */
    fun read(t: Transport): ByteArray? =
        BoseFrame.frames(t.exchange(get())).firstNotNullOfOrNull {
            BoseFrame.payload(it, BoseAllSettings.BLOCK, FN)
        }

    /**
     * Changes the switch, the language, or both (they share one byte), and returns the
     * payload afterwards. Null leaves that half as it is.
     *
     * On a QC45 a write that changes the byte draws no reply, and the change applies
     * asynchronously: a Get sent at once still reads the old byte, one ~430 ms later
     * reads the new one. The QC35 answers at once. So the write is sent, not
     * exchanged, and [Transport.receive] waits before each Get; this costs the QC35 one
     * unneeded wait.
     *
     * Two attempts, not a loop: a refusal looks the same as a slow change. A no-op is
     * not written, so no unexpected Status is left in the socket.
     */
    fun set(
        t: Transport,
        on: Boolean? = null,
        language: BoseVoicePromptLanguage? = null,
    ): ByteArray? {
        val current = read(t) ?: return null
        val byte = current.getOrNull(0) ?: return null
        val frame =
            BoseWrites.voicePrompts(
                byte,
                on ?: enabled(current) ?: return null,
                language ?: BoseVoicePromptLanguage.of(current) ?: return null,
            )
        // One-byte payload: its last byte is the byte asked for.
        if (frame.bytes.last() == byte) return current
        t.send(frame)
        var after = current
        repeat(SETTLE_READS) {
            t.receive()
            after = read(t) ?: return null
            if (after.getOrNull(0) != byte) return after
        }
        // Still the old byte: "refused" and "slower than we waited" look the same.
        return after
    }

    /**
     * Bit 5 of byte 0 (from `SettingsBmapPacketParser`). Bit 7 is another flag; the
     * low five bits are the language. Bose Connect showed prompts on, English (U.S.),
     * for `a1`.
     */
    fun enabled(payload: ByteArray): Boolean? =
        payload.getOrNull(0)?.let { (it.toInt() shr 5) and 1 == 1 }

    /**
     * The languages this unit offers: bytes 1-4, big-endian, bit n set for wire value
     * n, read LSB-first (`BitSetUtil.b`).
     */
    fun supported(payload: ByteArray): List<BoseVoicePromptLanguage> {
        if (payload.size < 5) return emptyList()
        var mask = 0
        for (i in 1..4) mask = (mask shl 8) or (payload[i].toInt() and 0xff)
        return BoseVoicePromptLanguage.entries.filter { (mask shr it.code) and 1 == 1 }
    }
}

/**
 * The QC45's named ANC modes: block `1f`. Not in Bose Connect's SDK, and Bose
 * Music's `01 0f` is unsupported here, so this was captured off the wire while the
 * vendor app edited a mode, then replayed ("The mode-edit write, captured and
 * replayed" in `docs/bose-read-surface.md`).
 *
 * Four slots: two built in (Quiet, Aware), two the owner makes. The names are the
 * device's.
 */
object BoseCncModes {
    const val BLOCK: Byte = 0x1f

    /** `1f 01`: a Start whose transaction returns every slot. */
    const val LIST: Byte = 0x01

    /** `1f 03`: the active slot, or Start a selection. */
    const val ACTIVE: Byte = 0x03

    /** `1f 06`: one slot; Get by index, or SET_GET to edit. */
    const val SLOT: Byte = 0x06

    /** `1f 08`: `<capacity> <bitmask of occupied slots>`. */
    const val SLOTS: Byte = 0x08

    // `04 01 04` in this block means this device declines the function, not that the
    // protocol lacks it: Bose Music sends `1f 09 05 01 <slot>` as its delete, gets the
    // error, and falls back. It also probes `1f 0b`.
    //
    // Read-only and unnamed so far:
    //
    //   1f 00  "1.0.0"                the block's version
    //   1f 02  02 02 00 00 00 09      constant across a selection change
    //   1f 04  <slot>                 a second report of the active slot; purpose unknown
    //   1f 05  01                     constant across a selection change
    //   1f 07  00 01 02 03            static slot indices, not occupancy ([SLOTS] has that)

    /** Bytes the name takes in a record, NUL-padded, both directions. */
    private const val NAME_LEN = 32

    /** The level is `[35]` in the write and `[42]` in the reply: different records, not an echo. */
    private const val LEVEL_WRITE = 35
    private const val LEVEL_READ = 42

    /**
     * The wind-block byte: `[38]` out, `[46]` back. From Bose Music's
     * `AudioModesModeConfigResponse` (`0x2e`), then tested.
     */
    private const val WIND_WRITE = 38 // dev-lint: allow-detekt measured; kept beside WIND_READ
    private const val WIND_READ = 46

    /** `[41]`: mutability flags. */
    private const val FLAGS_READ = 41
    private const val WIND_MUTABLE_BIT = 3

    /** The quietest and most transparent ends of the eleven-point scale. */
    const val QUIETEST = 0
    const val MOST_AWARE = 10

    /**
     * One slot as the device describes it. [nameId] (`01` Quiet, `02` Aware, ...) is
     * part of the mode's identity, constant across edits; it is carried, not
     * interpreted.
     */
    data class Mode(
        val slot: Int,
        val nameId: Int,
        val name: String,
        val level: Int,
        val editable: Boolean,
        /**
         * `[46]`, Bose Music's `windBlockToggleEnabled`. Turning it on sets the level to
         * `00` (the vendor says it "automatically adjusts noise cancellation"); whether
         * the device forces 0 or only reports it is not known.
         */
        val windBlock: Boolean = false,
        /** `[41]` bit 3, `anrWindToggleMutable`. False on Quiet and Aware. */
        val windBlockMutable: Boolean = false,
    )

    fun list() = BoseFrame.encode(BLOCK, LIST, BoseOperator.START)

    fun active() = BoseFrame.encode(BLOCK, ACTIVE, BoseOperator.GET)

    fun slots() = BoseFrame.encode(BLOCK, SLOTS, BoseOperator.GET)

    /**
     * `1f 08`'s reply: how many slots there are and which are occupied. The bitmask is
     * the only place occupancy lives; a record's `[5]` mirrors it ([occupancy]).
     */
    data class Slots(
        val capacity: Int,
        val occupied: Int,
    ) {
        fun holds(slot: Int) = occupied and (1 shl slot) != 0

        fun with(slot: Int, held: Boolean) =
            copy(occupied = if (held) occupied or (1 shl slot) else occupied and (1 shl slot).inv())
    }

    fun slotsOf(buffer: ByteArray): Slots? {
        val p =
            BoseFrame.frames(buffer).firstNotNullOfOrNull {
                BoseFrame.payload(it, BLOCK, SLOTS)
            } ?: return null
        if (p.size < 2) return null
        return Slots(p[0].toInt() and 0xff, p[1].toInt() and 0xff)
    }

    /** `1f 08` as a write: half of both [create] and [delete]. */
    fun occupancy(slots: Slots): OutFrame =
        BoseFrame.encode(
            BLOCK,
            SLOTS,
            BoseOperator.SET_GET,
            byteArrayOf(slots.capacity.toByte(), slots.occupied.toByte()),
        )

    /**
     * The 39-byte record write. [setLevel] keeps everything but the level; an empty
     * [name] with [nameId] 0 blanks a slot.
     */
    private fun record(
        slot: Int,
        nameId: Int,
        name: String,
        level: Int,
        windBlock: Boolean = false,
    ): OutFrame {
        val padded = name.toByteArray(Charsets.UTF_8).copyOf(NAME_LEN)
        val tail =
            byteArrayOf(
                level.coerceIn(QUIETEST, MOST_AWARE).toByte(),
                0,
                0,
                if (windBlock) 1 else 0,
            )
        val body = byteArrayOf(slot.toByte(), 0x00, nameId.toByte()) + padded + tail
        check(body.size == LEVEL_WRITE + 4) { "record is ${body.size} bytes, not 39" }
        return BoseFrame.encode(BLOCK, SLOT, BoseOperator.SET_GET, body)
    }

    /**
     * Fills an empty slot: both frames, in order (captured from Bose Music, replayed
     * here). The record alone stores name and level but leaves the slot unoccupied
     * and invisible; the `1f 08` write makes it exist. [delete] is the inverse.
     *
     * [nameId] indexes a vendor table ([BosePromptName]); Home is `0a`, Commute `07`.
     * Use one seen on this device.
     */
    fun create(slot: Int, nameId: Int, name: String, level: Int, slots: Slots): List<OutFrame> {
        require(name.isNotEmpty()) { "an empty name is a delete, not a create" }
        return listOf(record(slot, nameId, name, level), occupancy(slots.with(slot, true)))
    }

    /**
     * Empties a slot: both frames, in order. The blanked record carries level `05`, as
     * Bose Music writes; the device reports it for an empty slot, so check
     * [Slots.holds] first. The protocol's own delete, `1f 09 05 01 <slot>`, is refused
     * here.
     */
    fun delete(slot: Int, slots: Slots): List<OutFrame> =
        listOf(record(slot, 0, "", DELETED_LEVEL), occupancy(slots.with(slot, false)))

    /** What Bose Music writes into a slot it is emptying. */
    private const val DELETED_LEVEL = 5

    /** Operator `05` Start, payload `<slot> 01` (not `01 <slot>`). */
    fun select(slot: Int) =
        BoseFrame.encode(BLOCK, ACTIVE, BoseOperator.START, byteArrayOf(slot.toByte(), 0x01))

    /**
     * Sets one mode's level, keeping its name and [Mode.nameId]. Send on release:
     * Bose Music writes once per slider step.
     */
    fun setLevel(mode: Mode, level: Int): OutFrame =
        record(mode.slot, mode.nameId, mode.name, level, mode.windBlock)

    /**
     * Turns wind block on or off, keeping the rest. Turning it on also zeroes the level
     * ([Mode.windBlock]).
     */
    fun setWindBlock(mode: Mode, on: Boolean): OutFrame =
        record(mode.slot, mode.nameId, mode.name, mode.level, on)

    /**
     * Every occupied slot in a `1f 01` reply (one buffer of a dozen frames; see
     * [BoseFrame.frames]) or one slot's Status.
     */
    fun modes(buffer: ByteArray): List<Mode> =
        BoseFrame.frames(buffer).mapNotNull { frame ->
            val p = BoseFrame.payload(frame, BLOCK, SLOT) ?: return@mapNotNull null
            if (p.size <= LEVEL_READ) return@mapNotNull null
            val name =
                String(p, 6, NAME_LEN.coerceAtMost(p.size - 6), Charsets.UTF_8)
                    .substringBefore('\u0000')
            // An empty name is an empty slot.
            if (name.isEmpty()) return@mapNotNull null
            Mode(
                slot = p[0].toInt() and 0xff,
                nameId = p[2].toInt() and 0xff,
                name = name,
                level = p[LEVEL_READ].toInt() and 0xff,
                editable = p[3].toInt() != 0,
                windBlock = p.getOrNull(WIND_READ)?.toInt() == 1,
                windBlockMutable =
                    (p.getOrNull(FLAGS_READ)?.toInt() ?: 0) shr WIND_MUTABLE_BIT and 1 == 1,
            )
        }

    /** Which slot is selected, from `1f 03 03 01 <slot>`. */
    fun activeSlot(buffer: ByteArray): Int? {
        val frames = BoseFrame.frames(buffer)
        val payload = frames.firstNotNullOfOrNull { BoseFrame.payload(it, BLOCK, ACTIVE) }
        return payload?.firstOrNull()?.toInt()?.and(0xff)
    }
}

/**
 * `02 02` BATTERY_LEVEL: one byte, a percentage (Bose Connect showed 100 for `64`).
 * Charging is not reported on the QC35 (`02 05` is unsupported), so it is null,
 * not false.
 */
object BoseBattery {
    const val BLOCK: Byte = 0x02
    const val FN: Byte = 0x02

    fun get() = BoseFrame.encode(BLOCK, FN, BoseOperator.GET)

    fun state(buffer: ByteArray): Battery? {
        val frame =
            BoseFrame.frames(buffer).firstOrNull { it[0] == BLOCK && it[1] == FN } ?: return null
        val payload = BoseFrame.payload(frame, BLOCK, FN) ?: return null
        val pct = payload.getOrNull(0)?.toInt()?.and(0xff) ?: return null
        if (pct > 100) return null
        return Battery(percent = pct, charging = null)
    }
}

/**
 * Volume and its scale: `05 05`, block `05` AUDIO.
 *
 * ```
 * -> 05 05 01 00     <- 05 05 03 02 <steps> <level>
 * ```
 *
 * Byte order checked against Android: the QC35's `19 12` matches `dumpsys audio`'s
 * Max 25 and level 18. The scale is per device (QC35 25 steps, Revolve 100), not a
 * percentage.
 *
 * No writer, deliberately: this repo never raises a volume above where it was
 * found, so a writer must be a decision. `BoseSettingsTest` checks it stays absent.
 */
object BoseVolume {
    const val BLOCK: Byte = 0x05
    const val FN: Byte = 0x05

    fun get() = BoseFrame.encode(BLOCK, FN, BoseOperator.GET)

    fun state(buffer: ByteArray): BoseLoudness? {
        val frame =
            BoseFrame.frames(buffer).firstOrNull { it[0] == BLOCK && it[1] == FN } ?: return null
        val payload = BoseFrame.payload(frame, BLOCK, FN) ?: return null
        val steps = payload.getOrNull(0)?.toInt()?.and(0xff) ?: return null
        val level = payload.getOrNull(1)?.toInt()?.and(0xff) ?: return null
        // A level above its own maximum is a misread frame.
        if (steps == 0 || level > steps) return null
        return BoseLoudness(steps = steps, level = level)
    }
}

/** A volume with its scale: the number alone means different things on different models. */
data class BoseLoudness(
    val steps: Int,
    val level: Int,
)

/**
 * The voice-prompt language, the low five bits of `01 03`'s first byte. The wire
 * value is not the enum ordinal: Bose Connect's enum starts with two sentinels it
 * subtracts. `00` is UK English, `01` US English.
 */
enum class BoseVoicePromptLanguage(
    val code: Int,
) {
    UK_ENGLISH(0),
    US_ENGLISH(1),
    FRENCH(2),
    ITALIAN(3),
    GERMAN(4),
    EUROPEAN_SPANISH(5),
    MEXICAN_SPANISH(6),
    BRAZILIAN_PORTUGUESE(7),
    MANDARIN_CHINESE(8),
    KOREAN(9),
    RUSSIAN(10),
    POLISH(11),
    HEBREW(12),
    TURKISH(13),
    DUTCH(14),
    JAPANESE(15),
    CANTONESE(16),
    ARABIC(17),
    SWEDISH(18),
    DANISH(19),
    NORWEGIAN(20),
    FINNISH(21),
    ;

    companion object {
        /** Five bits, so values outside the table return null. */
        fun of(payload: ByteArray): BoseVoicePromptLanguage? =
            payload
                .getOrNull(0)
                ?.toInt()
                ?.and(0x1f)
                ?.let { code -> entries.firstOrNull { it.code == code } }
    }
}

/**
 * The writes for `01 03` and `01 0b`, as captured from Bose Connect. Both are
 * read-modify-write: each byte or payload carries a field this app is not changing
 * (prompt switch and language share a byte; sidetone leads with a persist flag).
 */
object BoseWrites {
    /**
     * `01 03 02 01 <current bits 7-6 | (on ? 0x20 : 0) | language>`.
     *
     * Carries [current]'s high bits: bit 7 the device restores itself; bit 6 on one
     * QC45 was lost after a write that dropped it and cannot be set again (`61` reads
     * back `a1`). Writing the high bits back is accepted (`a1` and `81` read back
     * unchanged). The language is in the same byte, so it must be carried too.
     */
    fun voicePrompts(current: Byte, on: Boolean, language: BoseVoicePromptLanguage): OutFrame =
        BoseFrame.encode(
            BoseAllSettings.BLOCK,
            BoseVoicePrompts.FN,
            BoseOperator.SET_GET,
            byteArrayOf(
                (
                    (current.toInt() and 0xc0) or
                        (if (on) 0x20 else 0x00) or
                        language.code
                ).toByte(),
            ),
        )

    /**
     * `01 0b 02 02 <persist> <level>`: two payload bytes. [persist] is byte 0 of the
     * reply, sent back as read.
     */
    fun sidetone(persist: Byte, level: SidetoneLevel): OutFrame =
        BoseFrame.encode(
            BoseAllSettings.BLOCK,
            BoseSidetone.FN,
            BoseOperator.SET_GET,
            byteArrayOf(persist, level.code),
        )
}

/**
 * `04 08` PAIRING_MODE, Bose Connect's CONNECT NEW.
 *
 * ```
 * -> 04 08 05 01 01      operator 05 START, payload 01
 * <- 04 08 07 00         Processing
 * <- 04 08 06 02 01 01   Result
 * ```
 *
 * A START transaction, not a Set (captured). A Get answers with RESULT, payload
 * `<on> <?>`; byte 1 varies unexplained. Only entering is implemented; the mode
 * times out by itself.
 *
 * Block `04` also holds `04 07` CLEAR_DEVICE_LIST and `04 03` REMOVE_DEVICE, so
 * block and function are fixed here; see `docs/bose-settings.md`.
 */
object BosePairing {
    const val BLOCK: Byte = 0x04
    const val FN: Byte = 0x08

    fun get() = BoseFrame.encode(BLOCK, FN, BoseOperator.GET)

    /** Puts the headphones in pairing mode. */
    fun enter() = BoseFrame.encode(BLOCK, FN, BoseOperator.START, byteArrayOf(0x01))

    /** The reply is a RESULT, so [BoseFrame.payload] is asked for that operator. */
    fun on(buffer: ByteArray): Boolean? {
        val frame =
            BoseFrame.frames(buffer).firstOrNull { it[0] == BLOCK && it[1] == FN } ?: return null
        val payload = BoseFrame.payload(frame, BLOCK, FN, BoseOperator.RESULT) ?: return null
        return payload.getOrNull(0)?.let { it.toInt() != 0 }
    }
}

/**
 * One paired device, from `04 04` LIST_DEVICES and `04 05` INFO. [connected] comes
 * from a bitmask over the list, not a count ([BoseDevices]).
 */
data class BoseDevice(
    val address: BoseAddress,
    val name: String? = null,
    val connected: Boolean = false,
)

/**
 * A device address as the Bose paired list holds it, not this phone's address for
 * the headphones.
 */
@JvmInline
value class BoseAddress(
    val hex: String,
) {
    val bytes: ByteArray get() = Hex.parse(hex)
}

/** `04 04` LIST_DEVICES + `04 05` INFO. */
object BoseDevices {
    const val BLOCK: Byte = 0x04
    const val LIST: Byte = 0x04
    const val INFO: Byte = 0x05

    fun list() = BoseFrame.encode(BLOCK, LIST, BoseOperator.GET)

    /**
     * INFO is keyed by address: a bare Get or a one-byte index answers `04 01 01`
     * bad-argument.
     */
    fun info(address: ByteArray) = BoseFrame.encode(BLOCK, INFO, BoseOperator.GET, address)

    /**
     * The addresses and which are connected. Byte 0 is a bitmask over list positions
     * (two connected `03`; one disconnected, both still listed, `01`).
     */
    fun state(buffer: ByteArray): List<BoseDevice> {
        val frame = BoseFrame.frames(buffer).firstOrNull { it[0] == BLOCK && it[1] == LIST }
        val payload = frame?.let { BoseFrame.payload(it, BLOCK, LIST) } ?: return emptyList()
        val mask = payload.getOrNull(0)?.toInt()?.and(0xff) ?: return emptyList()
        val out = mutableListOf<BoseDevice>()
        var at = 1
        var slot = 0
        while (at + 6 <= payload.size) {
            out +=
                BoseDevice(
                    address = BoseAddress(Hex.format(payload, at, at + 6)),
                    connected = (mask shr slot) and 1 == 1,
                )
            at += 6
            slot++
        }
        return out
    }

    /** The friendly name from an `04 05` reply, after three status bytes. */
    fun name(buffer: ByteArray): String? {
        val frame = BoseFrame.frames(buffer).firstOrNull { it[0] == BLOCK && it[1] == INFO }
        val payload = frame?.let { BoseFrame.payload(it, BLOCK, INFO) } ?: return null
        if (payload.size <= 9) return null
        return String(
            payload,
            9,
            payload.size - 9,
            Charsets.UTF_8,
        ).trim { it <= ' ' }.ifBlank { null }
    }
}

/** What happened when a device was asked to be forgotten. */
sealed interface Forget {
    /** Gone from the list, confirmed by a re-read. */
    data object Forgot : Forget

    /**
     * Refused because the device is connected. Removing a connected device also
     * disconnects it (`04 03` draws `04 02` DISCONNECT frames), and the phone running
     * this app is always connected; refusing all connected entries protects our own
     * link without knowing which address is ours (Android hides its real address).
     */
    data class Connected(
        val name: String?,
    ) : Forget

    /** The list came back without it being asked, or not at all. */
    data object Unverifiable : Forget

    /** It answered, and the device is still listed. */
    data object StillThere : Forget
}

/**
 * `04 02` DISCONNECT: drops a device's link without forgetting it.
 *
 * ```
 * -> 04 02 05 06 <6-byte address>
 * <- (nothing)
 * ```
 *
 * No reply: the link and its socket close with the frame (ACL went 1 -> 0). The
 * phone does not reconnect by itself; Android Settings -> Connect brings it back.
 *
 * Not offered on the card: the QC45's list holds only the phone running this app,
 * so it could only cut its own link. Block and function are fixed, as for
 * [BosePairing].
 */
object BoseDisconnect { // dev-lint: allow-test-only unwired by decision, see the KDoc
    const val FN: Byte = 0x02

    /** START, payload the address to drop, as [BoseForget]. */
    fun frame(address: ByteArray) =
        BoseFrame.encode(BoseDevices.BLOCK, FN, BoseOperator.START, address)
}

/** `04 03` REMOVE_DEVICE, Bose Connect's "disconnect & forget". */
object BoseForget {
    /** START, payload the address to forget (captured from the vendor app). */
    fun frame(address: ByteArray) =
        BoseFrame.encode(BoseDevices.BLOCK, 0x03, BoseOperator.START, address)
}

/**
 * `01 02` PRODUCT_NAME, Bose Connect's "Nickname It".
 *
 * ```
 * -> 01 02 01 00                     <- 01 02 03 0a 00 "BoseTest1"
 * -> 01 02 02 09 "BoseTest1"         <- 01 02 03 0a 00 "BoseTest1"
 * ```
 *
 * The read has a leading byte before the name; the write does not (the payload is
 * the UTF-8 name only). Mirroring the read would prepend a NUL to the device name.
 */
object BoseName {
    const val BLOCK: Byte = 0x01
    const val FN: Byte = 0x02

    fun get() = BoseFrame.encode(BLOCK, FN, BoseOperator.GET)

    /** The name from a `01 02` payload; byte 0 is not part of it. */
    fun of(payload: ByteArray): String? {
        if (payload.size < 2) return null
        return String(payload, 1, payload.size - 1, Charsets.UTF_8)
            .trim { it <= ' ' }
            .ifBlank { null }
    }

    /**
     * Null rather than truncating: the device's limit is unknown, so only the length
     * byte is enforced.
     */
    fun set(name: String): OutFrame? {
        val bytes = name.toByteArray(Charsets.UTF_8)
        if (bytes.isEmpty() || bytes.size > 0xff) return null
        return BoseFrame.encode(BLOCK, FN, BoseOperator.SET_GET, bytes)
    }
}

/**
 * Block `01` settings both Bose models share: name, voice prompts, standby timer,
 * self voice. Each function here appears in both models' `01 01` list in the same
 * shape. Other block `01` functions differ between models (`01 05`, `01 06`).
 */
interface BoseSettingsDriver : Driver {
    /**
     * A QC35 can answer nothing until the session is woken ([Registry.wakeBose]). A
     * device found by advertisement skips `identifyBose`, so it is woken here.
     */
    override fun prepare(t: Transport) = Registry.wakeBose(t)

    /**
     * Every setting in one exchange. The reply lists what the unit has, so a missing
     * setting can be told from an unreadable one (QC35: no `01 07`, `01 08`; QC45:
     * ten settings including `01 07`).
     */
    fun readAll(t: Transport): BoseAll? = BoseAllSettings.state(t.exchange(BoseAllSettings.get()))

    /** `01 0e`. Confirmed by a separate Get: the SET_GET echo only repeats the request. */
    fun setCncPersistence(t: Transport, on: Boolean): Confirmation<Boolean> {
        t.exchange(BoseCncPersistence.set(on))
        return confirm(on, BoseCncPersistence.state(t.exchange(BoseCncPersistence.get())))
    }

    /** Confirmed by a separate Get, not the SET_GET echo. */
    fun setStandby(t: Transport, minutes: Int): Confirmation<BoseStandby> {
        t.exchange(BoseStandbyTimer.set(minutes))
        val after =
            BoseFrame.payload(
                t.exchange(BoseStandbyTimer.get()),
                BoseAllSettings.BLOCK,
                BoseStandbyTimer.FN,
            )
        return confirm(BoseStandby(minutes), after?.let(BoseStandbyTimer::state))
    }

    /**
     * Renames the headphones. Confirmed by a separate read; returns the name the device
     * reports, which is what the card should show.
     */
    private fun writeName(t: Transport, name: String): String? {
        val frame = BoseName.set(name) ?: return null
        t.exchange(frame)
        return name(t)
    }

    fun setName(t: Transport, name: String): Confirmation<String> =
        confirm(name, writeName(t, name))

    /**
     * Turns the prompts on or off, keeping the language. Same byte and same caveats
     * as [BoseVoicePrompts.set].
     */
    private fun writeVoicePrompts(t: Transport, on: Boolean): Boolean? =
        BoseVoicePrompts.set(t, on = on)?.let { BoseVoicePrompts.enabled(it) }

    fun setVoicePrompts(t: Transport, on: Boolean): Confirmation<Boolean> =
        confirm(on, writeVoicePrompts(t, on))

    /** The other half of the same byte; the switch is carried across unchanged. */
    private fun writePromptLanguage(
        t: Transport,
        language: BoseVoicePromptLanguage,
    ): BoseVoicePromptLanguage? =
        BoseVoicePrompts.set(t, language = language)?.let { BoseVoicePromptLanguage.of(it) }

    fun setPromptLanguage(
        t: Transport,
        language: BoseVoicePromptLanguage,
    ): Confirmation<BoseVoicePromptLanguage> = confirm(language, writePromptLanguage(t, language))

    /** The persist byte is read, not assumed (only `01` seen so far). */
    fun setSelfVoice(t: Transport, level: SidetoneLevel): Confirmation<SidetoneLevel> {
        val current =
            BoseFrame.payload(
                t.exchange(BoseSidetone.get()),
                BoseAllSettings.BLOCK,
                BoseSidetone.FN,
            )
                ?: return Confirmation.Unverifiable
        val persist = current.getOrNull(0) ?: return Confirmation.Unverifiable
        t.exchange(BoseWrites.sidetone(persist, level))
        val after =
            BoseFrame.payload(
                t.exchange(BoseSidetone.get()),
                BoseAllSettings.BLOCK,
                BoseSidetone.FN,
            )
        return confirm(level, after?.let(BoseSidetone::level))
    }
}

/**
 * The vendor's mode-name table; byte `[2]` of a slot record indexes it.
 *
 * From Bose Music's `AudioModesPrompt` (decompiled; `[1]` is zero in all 37
 * entries), and four entries match values measured on a QC45: Quiet `01`, Aware
 * `02`, Commute `07`, Home `0a`. The vendor picker is alphabetical, the table is
 * not, so wire values cannot be inferred from picker order.
 *
 * [OFFERED] is what Bose Music offers for the QC45; the others are untested on it.
 */
enum class BosePromptName(
    val id: Int,
    val label: String,
) {
    NONE(0x00, "None"),
    QUIET(0x01, "Quiet"),
    AWARE(0x02, "Aware"),
    TRANSPARENT(0x03, "Transparent"),
    TRANSPARENCY(0x04, "Transparency"),
    MASKING(0x05, "Masking"),
    COMFORT(0x06, "Comfort"),
    COMMUTE(0x07, "Commute"),
    OUTDOOR(0x08, "Outdoor"),
    WORKOUT(0x09, "Workout"),
    HOME(0x0a, "Home"),
    WORK(0x0b, "Work"),
    MUSIC(0x0c, "Music"),
    FOCUS(0x0d, "Focus"),
    RELAX(0x0e, "Relax"),
    FLIGHT(0x0f, "Flight"),
    AIRPORT(0x10, "Airport"),
    DRIVING(0x11, "Driving"),
    TRAINING(0x12, "Training"),
    GYM(0x13, "Gym"),
    RUN(0x14, "Run"),
    WALK(0x15, "Walk"),
    HIKE(0x16, "Hike"),
    TALK(0x17, "Talk"),
    CALL(0x18, "Call"),
    WHISPER(0x19, "Whisper"),
    HEARING(0x1a, "Hearing"),
    LEARN(0x1b, "Learn"),
    PODCAST(0x1c, "Podcast"),
    AUDIOBOOK(0x1d, "Audiobook"),
    CALM(0x1e, "Calm"),
    SLEEP(0x1f, "Sleep"),
    MEDITATE(0x20, "Meditate"),
    YOGA(0x21, "Yoga"),
    IMMERSION(0x22, "Immersion"),
    STEREO(0x23, "Stereo"),
    CINEMA(0x24, "Cinema"),
    ;

    companion object {
        fun of(id: Int) = entries.firstOrNull { it.id == id }

        /** What Bose Music offers on the QC45, in its (alphabetical) order. */
        val OFFERED = listOf(COMMUTE, FOCUS, HOME, MUSIC, OUTDOOR, RELAX, RUN, WALK, WORK, WORKOUT)
    }
}
