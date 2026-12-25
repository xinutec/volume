package org.xinutec.volume.protocol

/**
 * The JBL's auto power off: a switch and a timeout. Not [AutoOff]: Sony's is a
 * rule (never, or when removed), the JBL's a timer.
 *
 * [minutes] is minutes: the app's 30 min, 1 hr and 2 hr send `1e`, `3c`, `78`.
 * The field is a whole byte, carried as read.
 */
data class TimedOff(
    val on: Boolean,
    val minutes: Int,
) {
    init {
        require(minutes in 0..0xff) { "$minutes minutes is not one byte" }
    }
}

/**
 * The idle timeouts the vendor app offers, in minutes. Other values read back are
 * shown as they are: the field is a whole byte and its range is unprobed.
 */
val JBL_IDLE_MINUTES = listOf(30, 60, 120)

/**
 * JBL auto power off: status field `33`.
 *
 * ```
 * -> aa 21 01 33                    <- aa 22 04 33 <on> <minutes> <?>
 * -> aa 33 03 <on> <minutes> <?>    <- aa 00 02 33 00     an ack, not the state
 * ```
 *
 * Confirmed by read-back, never by the ack.
 */
object JblAutoOff {
    const val FIELD: Byte = 0x33

    /** `aa 33` sets; `aa 21 01 33` asks and `aa 22 04 33 ...` answers. */
    const val SET: Byte = 0x33

    /**
     * The third payload byte: `00` in every frame seen. Possibly the high byte of a
     * 16-bit timeout; nothing observed tells. Sent as this constant.
     */
    private const val TRAILER: Byte = 0x00

    fun get(): OutFrame = Bes.encode(Bes.STATUS_GET, FIELD)

    /** Decodes `aa 22 04 33 <on> <minutes> <?>`, or null. */
    fun state(reply: ByteArray): TimedOff? {
        val p = Bes.status(reply, FIELD) ?: return null
        if (p.size < 2) return null
        return TimedOff(on = p[0] != 0x00.toByte(), minutes = p[1].toInt() and 0xff)
    }

    fun set(v: TimedOff): OutFrame =
        Bes.encode(SET, if (v.on) 0x01 else 0x00, v.minutes.toByte(), TRAILER)
}

/**
 * The JBL's equaliser: `aa a2`, in the layout of the vendor's
 * `com.harman.commands.EQCmd.parse`.
 *
 * ```
 * -> aa a2 02 01 ff              read the table in use
 * <- aa a2 <len16> 02 <id> ...   the table, and its id
 * -> aa a2 <len16> 00 <id> ...   write: the same frame with operator 00
 * ```
 *
 * ```
 * [2..3]   payload length, 16-bit little-endian, counted from [4]
 * [4]      operator: 01 request, 02 reply, 00 write
 * [5]      table id
 * [6..9]   calibration float   [10] sample rate   [11..14] left gain float
 * [15..18] right gain float    [19] band count
 * [20...]  band count x 10 bytes: <type> <gain f32> <frequency f32> <Q>
 * ```
 *
 * A request's length is one byte, a reply's two (the high byte has always been
 * `00`). `aa 21 01 34` (EQ_PRESET) is a legacy one-byte field that does not
 * change on this model.
 */
object JblEq {
    const val CMD: Byte = 0xa2.toByte()

    /** `ff` asks for the table in use; the reply says which. */
    const val CURRENT: Byte = 0xff.toByte()

    /** A user curve has ten bands; other tables on this command do not. */
    const val BANDS = 10

    private const val REQUEST: Byte = 0x01
    private const val REPLY: Byte = 0x02
    private const val WRITE: Byte = 0x00

    private const val LENGTH = 2
    private const val OPERATOR = 4
    private const val TABLE = 5
    private const val BAND_COUNT = 19
    private const val RECORDS = 20
    private const val RECORD = 10

    /** Header bytes the 16-bit length does not count: `aa`, the command, and the length. */
    private const val FRAMING = 4

    /** Offsets inside a record. */
    private const val GAIN = 1
    private const val FREQUENCY = 5

    fun get(table: Byte = CURRENT): OutFrame = Bes.encode(CMD, REQUEST, table)

    /**
     * A ten-band user curve, or null. Checks both band count and declared length, not
     * the size: the same command answers `c9` (PERSONIFY_EQ, a hearing profile, 18
     * bands) and `ca` (7 bands) in the same record shape, and replies can have an
     * unsolicited frame glued on. Table ids follow `EQSettings2`, not `EQSettings`
     * (which maps them differently).
     */
    fun curve(frame: ByteArray): EqCurve? {
        if (!isTable(frame) || bandCount(frame) != BANDS) return null
        return EqCurve(
            table = JblCurveTable(frame[TABLE].toInt() and 0xff),
            bands =
                (0 until BANDS).map {
                    val at = RECORDS + it * RECORD
                    EqBand(
                        hz = float(frame, at + FREQUENCY).toInt(),
                        gain = float(frame, at + GAIN),
                    )
                },
        )
    }

    private fun bandCount(frame: ByteArray): Int = frame[BAND_COUNT].toInt() and 0xff

    /**
     * Whether [frame] is a table reply whose declared length and band count both match
     * its size: the length catches glued or truncated reads, the count other shapes.
     */
    private fun isTable(frame: ByteArray): Boolean {
        if (frame.size <= BAND_COUNT) return false
        if (frame[0] != Bes.HEADER || frame[1] != CMD || frame[OPERATOR] != REPLY) return false
        val declared =
            (frame[LENGTH].toInt() and 0xff) or ((frame[LENGTH + 1].toInt() and 0xff) shl 8)
        if (declared != frame.size - FRAMING) return false
        return frame.size == RECORDS + bandCount(frame) * RECORD
    }

    /**
     * A write built from the frame just read, changing only the gains. The header
     * values (calibration, sample rate, ...) are echoed as read: what this unit does
     * with other values is unknown. Null if [read] is not a curve or [gains] is not
     * [BANDS] long.
     */
    fun set(read: ByteArray, table: JblCurveTable, gains: List<Float>): OutFrame? {
        if (curve(read) == null || gains.size != BANDS) return null
        val out = read.copyOf()
        out[OPERATOR] = WRITE
        out[TABLE] = table.id.toByte()
        for (i in 0 until BANDS) {
            putFloat(out, RECORDS + i * RECORD + GAIN, gains[i])
        }
        return OutFrame(out)
    }
}

/** The ten band centres, as each record carries them; they match the app's axis. */
val JBL_HZ = listOf(32, 64, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)

/**
 * The table ids `EQSettings2` declares. `EnumEqPresetIdx` (another SDK in the same
 * APK) numbers them differently from `04` up; `EQSettings2` is the one `EQCmd`
 * belongs to. Only `00` and `01` have been seen on the wire.
 *
 * Names only, so a curve set in the vendor app renders by name: a write needs the
 * ten gains too, and only [JBL_CURVES] has them.
 */
val JBL_EQ_PRESETS: Map<JblCurveTable, String> =
    mapOf(
        JblCurveTable(0x00) to "Off",
        JblCurveTable(0x01) to "Jazz",
        JblCurveTable(0x02) to "Vocal",
        JblCurveTable(0x03) to "Bass",
        JblCurveTable(0x04) to "Rock",
        JblCurveTable(0x05) to "Piano",
        JblCurveTable(0x06) to "Club",
        JblCurveTable(0x07) to "Studio",
        JblCurveTable(0x08) to "Extreme bass",
        JblCurveTable(0x09) to "Extreme bass 2",
        JblCurveTable(0x0a) to "Diablo",
        JblCurveTable(0x0b) to "Rock 2",
        JblCurveTable(0x0c) to "Funk",
        JblCurveTable(0xc8) to "Max preset",
        JblCurveTable(0xc9) to "Personi-Fi",
        JblCurveTable(0xca) to "Design EQ",
        JblCurveTable(0xe6) to "Customised",
    )

/**
 * The two curves the vendor app was captured sending (flat and JAZZ), with their
 * ids. Not the app's full preset menu. A write carries both an id and a curve, and
 * which the device honours is unknown, so both are sent as captured.
 */
val JBL_CURVES: List<Pair<String, EqCurve>> =
    listOf(
        "Flat" to EqCurve(JblCurveTable(0), JBL_HZ.map { EqBand(it, 0f) }),
        "Jazz" to
            EqCurve(
                JblCurveTable(1),
                JBL_HZ
                    .zip(listOf(4f, 2f, 1f, 2.5f, -1.5f, -1.5f, 0f, 1f, 2f, 4f))
                    .map { (hz, gain) -> EqBand(hz, gain) },
            ),
    )

/** IEEE 754 single, little-endian: how this vendor writes a gain. */
private fun float(b: ByteArray, at: Int): Float =
    Float.fromBits(
        (b[at].toInt() and 0xff) or
            ((b[at + 1].toInt() and 0xff) shl 8) or
            ((b[at + 2].toInt() and 0xff) shl 16) or
            ((b[at + 3].toInt() and 0xff) shl 24),
    )

private fun putFloat(b: ByteArray, at: Int, v: Float) {
    val bits = v.toRawBits()
    b[at] = (bits and 0xff).toByte()
    b[at + 1] = ((bits shr 8) and 0xff).toByte()
    b[at + 2] = ((bits shr 16) and 0xff).toByte()
    b[at + 3] = ((bits shr 24) and 0xff).toByte()
}

/**
 * The JBL's Max Volume Limiter: `aa a5`, the SDK's `SafeSoundCmd`.
 *
 * ```
 * -> aa a5 01 01        <- aa a5 03 02 01 <status>
 * ```
 *
 * Read only by decision: this is hearing protection. The offset is `SafeSoundCmd`'s
 * (`setStatus` from index 5), checked against `SpeakToChatCmd`, whose offsets match
 * Smart Talk's known values.
 */
object JblSafeSound {
    const val CMD: Byte = 0xa5.toByte()

    /** Where `SafeSoundCmd.setStatus` reads, counting the `aa`. */
    private const val STATUS_AT = 5

    fun get(): OutFrame = Bes.encode(CMD, 0x01)

    fun state(reply: ByteArray): Boolean? {
        if (reply.size <= STATUS_AT) return null
        if (reply[0] != Bes.HEADER || reply[1] != CMD) return null
        if (reply[3] != 0x02.toByte()) return null
        return reply[STATUS_AT] != 0x00.toByte()
    }
}

/**
 * Which spatial rendering the JBL uses. Wire values measured one tap each
 * ([JblSpatial]); they do not follow the on-screen order.
 */
enum class SpatialMode(
    val wire: Byte,
) {
    MUSIC(0x01),
    MOVIE(0x02),
    GAME(0x03),
    ;

    companion object {
        fun of(wire: Byte): SpatialMode? = entries.firstOrNull { it.wire == wire }
    }
}

/**
 * The JBL's Spatial Sound: a switch and a mode. The mode is kept when [on] is
 * false: the headphones remember it and the app shows it.
 */
data class Spatial(
    val on: Boolean,
    val mode: SpatialMode,
)

/**
 * JBL Spatial Sound: `aa 9d`.
 *
 * ```
 * -> aa 9d 01 01                  <- aa 9d 03 02 <on> <mode>
 * -> aa 9d 03 00 <on> <mode>      <- aa 9d 03 02 <on> <mode>
 * ```
 *
 * `mode`: `01` Music, `02` Movie, `03` Game. The mode travels with the switch, so
 * [set] sends both. The reply is the status frame, not an ack.
 *
 * When capturing, tap the tile, not its label: the label is not clickable and
 * sends nothing.
 */
object JblSpatial {
    const val CMD: Byte = 0x9d.toByte()

    private const val SET: Byte = 0x00
    private const val STATUS: Byte = 0x02

    fun get(): OutFrame = Bes.encode(CMD, 0x01)

    fun set(v: Spatial): OutFrame = Bes.encode(CMD, SET, if (v.on) 0x01 else 0x00, v.mode.wire)

    /**
     * The state from a status frame, or null. Checks the command byte: Smart Talk's
     * `aa 9f 03 02 00 05` differs by one byte.
     */
    fun state(reply: ByteArray): Spatial? {
        val v = Bes.answer(reply, CMD, STATUS, values = 2) ?: return null
        val mode = SpatialMode.of(v[1]) ?: return null
        return Spatial(on = v[0] != 0x00.toByte(), mode = mode)
    }
}

/** How much of your own voice VoiceAware lets through. Wire values follow screen order. */
enum class VoiceLevel(
    val wire: Byte,
) {
    LOW(0x01),
    MID(0x02),
    HIGH(0x03),
    ;

    companion object {
        fun of(wire: Byte): VoiceLevel? = entries.firstOrNull { it.wire == wire }
    }
}

/** VoiceAware's switch and level. [JblVoiceAware] frames it. */
data class VoiceAware(
    val on: Boolean,
    val level: VoiceLevel,
)

/**
 * JBL VoiceAware: `aa 98`.
 *
 * ```
 * -> aa 98 01 01                     <- aa 98 03 02 <level> <on>
 * -> aa 98 03 00 <level> <on>        <- aa 98 03 02 <level> <on>
 * ```
 *
 * `level`: `01` Low, `02` Mid, `03` High. Level and switch travel together, so the
 * vendor app's slider always turns VoiceAware on; this code need not.
 */
object JblVoiceAware {
    const val CMD: Byte = 0x98.toByte()

    private const val SET: Byte = 0x00
    private const val STATUS: Byte = 0x02

    fun get(): OutFrame = Bes.encode(CMD, 0x01)

    fun set(v: VoiceAware): OutFrame = Bes.encode(CMD, SET, v.level.wire, if (v.on) 0x01 else 0x00)

    /**
     * Checks the command byte: Spatial's `aa 9d 03 02 01 01` has the same length,
     * operator and a valid level.
     */
    fun state(reply: ByteArray): VoiceAware? {
        val v = Bes.answer(reply, CMD, STATUS, values = 2) ?: return null
        val level = VoiceLevel.of(v[0]) ?: return null
        return VoiceAware(on = v[1] != 0x00.toByte(), level = level)
    }
}

/**
 * How long Smart Talk stays in TalkThru after you stop speaking. The wire value is
 * the seconds (`05`, `0f`, `14` are the app's 5, 15, 20 s).
 */
enum class TalkTimeout(
    val wire: Byte,
    val seconds: Int,
) {
    SEC_5(0x05, 5),
    SEC_15(0x0f, 15),
    SEC_20(0x14, 20),
    ;

    companion object {
        fun of(wire: Byte): TalkTimeout? = entries.firstOrNull { it.wire == wire }
    }
}

/** Smart Talk's switch and hold, one value as [Spatial] is. */
data class SmartTalk(
    val on: Boolean,
    val timeout: TalkTimeout,
)

/**
 * JBL Smart Talk: `aa 9f`.
 *
 * ```
 * -> aa 9f 01 01                       <- aa 9f 03 02 <on> <seconds>
 * -> aa 9f 03 00 <on> <seconds>        <- aa 9f 03 02 <on> <seconds>
 * ```
 *
 * Same length and operator as VoiceAware's frame, so [state] checks the command.
 */
object JblSmartTalk {
    const val CMD: Byte = 0x9f.toByte()

    private const val SET: Byte = 0x00
    private const val STATUS: Byte = 0x02

    fun get(): OutFrame = Bes.encode(CMD, 0x01)

    fun set(v: SmartTalk): OutFrame = Bes.encode(CMD, SET, if (v.on) 0x01 else 0x00, v.timeout.wire)

    fun state(reply: ByteArray): SmartTalk? {
        val v = Bes.answer(reply, CMD, STATUS, values = 2) ?: return null
        val timeout = TalkTimeout.of(v[1]) ?: return null
        return SmartTalk(on = v[0] != 0x00.toByte(), timeout = timeout)
    }
}

/**
 * JBL Low Volume Dynamic EQ: `aa 9e`.
 *
 * ```
 * -> aa 9e 01 01            <- aa 9e 02 02 <on>
 * -> aa 9e 02 00 <on>       <- aa 9e 02 02 <on>
 * ```
 *
 * A plain switch; length `02` (operator plus one byte), not [JblSpatial]'s `03`.
 */
object JblLowVolumeEq {
    const val CMD: Byte = 0x9e.toByte()

    private const val SET: Byte = 0x00
    private const val STATUS: Byte = 0x02

    fun get(): OutFrame = Bes.encode(CMD, 0x01)

    fun set(on: Boolean): OutFrame = Bes.encode(CMD, SET, if (on) 0x01 else 0x00)

    fun state(reply: ByteArray): Boolean? {
        val v = Bes.answer(reply, CMD, STATUS, values = 1) ?: return null
        return v[0] != 0x00.toByte()
    }
}

/**
 * Smart Audio & Video: three whole frames, no enable byte. [OFF] is one of three
 * states, not a flag (switching off from Video sends the Audio-family payload).
 *
 * The payloads are undecoded (they look like DSP tuning) and sent as captured.
 */
enum class SmartAv(
    val payload: String,
) {
    OFF("000135 00e600 ffff"),
    AUDIO("000135 009600 ffff"),
    VIDEO("c5002e 005000 ffff"),
    ;

    /** The eight payload bytes, without this file's grouping. */
    val bytes: ByteArray get() = Hex.parse(payload.replace(" ", ""))

    companion object {
        fun of(payload: ByteArray): SmartAv? =
            entries.firstOrNull { it.bytes.contentEquals(payload) }
    }
}

/**
 * JBL Smart Audio & Video: `aa 81` sets, `aa 82` asks, `aa 83` answers.
 *
 * ```
 * -> aa 82 00              <- aa 83 08 <8 bytes>
 * -> aa 81 08 <8 bytes>    <- aa 83 08 <8 bytes>
 * ```
 *
 * Three commands, not the `<cmd> <len> <operator>` convention, so the shared
 * readers do not apply.
 */
object JblSmartAv {
    const val SET: Byte = 0x81.toByte()
    const val GET: Byte = 0x82.toByte()
    const val STATUS: Byte = 0x83.toByte()

    private const val LEN: Byte = 0x08
    private const val AT = 3

    fun get(): OutFrame = Bes.encode(GET)

    /**
     * Each mode's payload, per model: a LIVE PRO 2 uses the M2's VIDEO bytes but its
     * own AUDIO (`00 01 2e 00 18 01 ff ff` against `00 01 35 00 96 00 ff ff`). [set]
     * writes these bytes, so a wrong table mis-writes. A model's missing mode (the LIVE
     * PRO 2 has no OFF) is left out of its table.
     */
    val TOUR_ONE_M2: Map<SmartAv, ByteArray> = SmartAv.entries.associateWith { it.bytes }

    fun set(v: SmartAv): OutFrame = set(v.bytes)

    fun set(payload: ByteArray): OutFrame = Bes.encode(SET, *payload)

    /** Null for a payload not in the table, rather than the nearest mode. */
    fun state(reply: ByteArray): SmartAv? = state(reply, TOUR_ONE_M2)

    /** Which mode [table] says these bytes are, or null. */
    fun state(reply: ByteArray, table: Map<SmartAv, ByteArray>): SmartAv? {
        if (reply.size < AT + LEN) return null
        if (reply[0] != Bes.HEADER || reply[1] != STATUS || reply[2] != LEN) return null
        val payload = reply.copyOfRange(AT, AT + LEN)
        return table.entries.firstOrNull { it.value.contentEquals(payload) }?.key
    }
}

/**
 * `aa b1`: the JBL's key/value feature bag, for rows with no command of their own.
 *
 * ```
 * aa b1 <len> <op> [<key> <size> <value...>]...      op  00 get, 01 set, 02 status
 * ```
 *
 * The operator is followed by key/size/value triples, not a payload, so it has its
 * own reader (`aa b1 03 00 02 00` is a get of key `02`). A get answers only the
 * first key asked.
 */
object JblFeature {
    const val CMD: Byte = 0xb1.toByte()

    /** The named keys; others are skipped. */
    enum class Key(
        val code: Byte,
    ) {
        /** Renegotiates the audio link when it changes; see [LeAudioRow]. */
        LE_AUDIO(0x01),
        AURACAST(0x02),
    }

    private const val GET: Byte = 0x00
    private const val SET: Byte = 0x01
    private const val STATUS: Byte = 0x02

    fun get(key: Key): OutFrame = Bes.encode(CMD, GET, key.code, 0x00)

    /**
     * Not called yet: flipping [Key.LE_AUDIO] renegotiates the link this app uses, so it
     * needs a deliberate control.
     */
    fun set(key: Key, on: Boolean): OutFrame =
        Bes.encode(CMD, SET, key.code, 0x01, if (on) 0x01 else 0x00)

    /**
     * The value [key] has in a status reply, or null. Walks the triples: a reply may
     * carry several.
     */
    fun state(reply: ByteArray, key: Key): Boolean? = state(reply, key.code)

    /** [state] for any key byte, so tests can include unnamed keys. */
    internal fun state(reply: ByteArray, key: Byte): Boolean? {
        if (reply.size < 4) return null
        if (reply[0] != Bes.HEADER || reply[1] != CMD || reply[3] != STATUS) return null
        val end = minOf(reply.size, 3 + (reply[2].toInt() and 0xff))
        var at = 4
        while (at + 1 < end) {
            val size = reply[at + 1].toInt() and 0xff
            // at + 1 + size is the last value byte; it must be inside the frame.
            if (size == 0 || at + 1 + size >= end) return null
            if (reply[at] == key) return reply[at + 2] != 0x00.toByte()
            at += 2 + size
        }
        return null
    }
}

/**
 * Find My Buds: `aa 36` plays a locating tone. Loud; [JblInEar] gates it.
 *
 * Wire values are not ordinals: `generateSetEarBeepingCmd` maps `BesBeepingType`
 * `0..3` to `00 01 10 11`. A raw ordinal is acked and does nothing. [status] read
 * `00` while a bud was beeping, so it cannot confirm a write.
 */
object JblBeeping {
    const val SET: Byte = 0x36
    const val GET: Byte = 0x23

    /** `aa 24 01 <n>` comes back: reply command is `GET + 1`, as always on BES. */
    private const val RET: Byte = 0x24

    private const val STOP_RIGHT: Byte = 0x00
    private const val STOP_LEFT: Byte = 0x01
    private const val START_RIGHT: Byte = 0x10
    private const val START_LEFT: Byte = 0x11

    fun set(bud: Bud, on: Boolean): OutFrame {
        val v =
            when (bud) {
                Bud.LEFT -> if (on) START_LEFT else STOP_LEFT
                Bud.RIGHT -> if (on) START_RIGHT else STOP_RIGHT
            }
        return Bes.encode(SET, v)
    }

    fun get(): OutFrame = Bes.encode(GET)

    /** What the device claims; not a confirmation (see above). */
    fun status(reply: ByteArray): Int? {
        if (reply.size < 4 || reply[0] != Bes.HEADER || reply[1] != RET) return null
        return reply[3].toInt() and 0xff
    }
}

/**
 * Which buds are in an ear: `aa 21 01 41`, one byte each, `01` = in. `41` per
 * `CmdGen.generateGetInEarStatusCmd`; `3b` (from the enum's order) answers nothing.
 *
 * Both buds must be in for writes: every setter is refused `aa 00 02 <cmd> 04`
 * otherwise, and Ambient Sound Control follows wearing. A run that writes should
 * read this before and after.
 */
object JblInEar {
    private const val FIELD: Byte = 0x41
    private const val IN: Byte = 0x01

    fun get(): OutFrame = Bes.encode(Bes.STATUS_GET, FIELD)

    /** Left then right, as the frame carries them, or null. */
    fun state(reply: ByteArray): InEar? {
        val p = Bes.status(reply, FIELD) ?: return null
        if (p.size < 2) return null
        return InEar(left = p[0] == IN, right = p[1] == IN)
    }
}

/** Each bud's answer about whether it is worn. */
data class InEar(
    val left: Boolean,
    val right: Boolean,
) {
    fun worn(bud: Bud): Boolean =
        when (bud) {
            Bud.LEFT -> left
            Bud.RIGHT -> right
        }
}

enum class Bud(
    val label: String,
) {
    LEFT("left"),
    RIGHT("right"),
}

/**
 * The `EnumEqPresetIdx` index: `aa 40` writes it, status field `34` reports it.
 * Not [JBL_EQ_PRESETS], a different numbering (`04` is USER here, Rock there).
 *
 * Tested on a LIVE PRO 2 (`01`, `05`, `03`, `04` each read back). The write draws no
 * ack, so [state] is the only confirmation. The vendor app's EQ label is its
 * carousel position, not this field.
 */
object JblEqPreset {
    /** `aa 40` sets; there is no get; [FIELD] is the read. */
    const val SET: Byte = 0x40

    /** `EnumDeviceStatusType.EQ_PRESET`, read with `aa 21 01 34`. */
    const val FIELD: Byte = 0x34

    /** From the SDK's `EnumEqPresetIdx`. */
    val NAMES =
        mapOf(
            0x00 to "Off",
            0x01 to "Jazz",
            0x02 to "Vocal",
            0x03 to "Bass",
            0x04 to "User",
            0x05 to "Rock",
            0x06 to "Piano",
            0x07 to "Club",
            0x08 to "Studio",
        )

    fun get(): OutFrame = Bes.encode(Bes.STATUS_GET, FIELD)

    fun set(preset: Int): OutFrame {
        require(preset in NAMES) { "preset $preset is not one of ${NAMES.keys}" }
        return Bes.encode(SET, preset.toByte())
    }

    /** The index from `aa 22 02 34 <idx>`, or null. */
    fun state(reply: ByteArray): Int? {
        val first = Bes.status(reply, FIELD)?.firstOrNull() ?: return null
        return first.toInt() and 0xff
    }
}

/**
 * The BES chip's framing, shared by the JBL and the JLab: `aa <command> <length>
 * <payload...>`. A reply comes back as `command + 1` (`aa 11` -> `aa 12`), except
 * status, where `aa 21` asks and `aa 22` answers every field.
 */

object Bes {
    const val HEADER: Byte = 0xaa.toByte()

    /** `aa <cmd> <len> <payload...>`, the length computed. */
    fun encode(cmd: Byte, vararg payload: Byte): OutFrame {
        require(payload.size <= 0xff) { "a BES length is one byte: ${payload.size}" }
        return OutFrame(byteArrayOf(HEADER, cmd, payload.size.toByte()) + payload)
    }

    /**
     * The values of `aa <cmd> <len> <sub> <values...>` (`02` STATUS for most), when
     * [reply] has that shape and its length gives exactly [values] values.
     */
    fun answer(reply: ByteArray, cmd: Byte, sub: Byte, values: Int): ByteArray? {
        if (reply.size < 4 + values) return null
        if (reply[0] != HEADER || reply[1] != cmd || reply[3] != sub) return null
        if ((reply[2].toInt() and 0xff) != values + 1) return null
        return reply.copyOfRange(4, 4 + values)
    }

    /** `aa 21 01 <field>` asks; `aa 22 <len> <field> <payload...>` answers. */
    const val STATUS_GET: Byte = 0x21
    const val STATUS_RET: Byte = 0x22

    /**
     * `aa 11` asks the device its name; `aa 12 <len> <name...>` answers. Shared here
     * because both JBL models answer it the same way.
     */
    val NAME_GET = byteArrayOf(HEADER, 0x11, 0x00)

    private const val NAME_RET: Byte = 0x12

    /** The NUL-terminated ASCII at the start of an `aa 12` reply; battery follows. */
    fun name(reply: ByteArray): String? {
        if (reply.size < 4 || reply[0] != HEADER || reply[1] != NAME_RET) return null
        val end = (3 until reply.size).firstOrNull { reply[it] == 0x00.toByte() } ?: return null
        return String(reply, 3, end - 3, Charsets.UTF_8).trim().ifBlank { null }
    }

    /**
     * The frame in [buffer] that [wanted] accepts, or null.
     *
     * `Gatt.collect` concatenates every notification in the window (long answers span
     * several), and the device sends an `aa 25` battery frame every ten seconds; in
     * 8 of 64 reads it came before the reply.
     *
     * Returns the rest of the buffer from the match, not the frame by its length:
     * `aa a2`'s length byte is one short. For the same reason skipping cannot step past
     * an `aa a2`; none has arrived unsolicited, and it would show as null.
     */
    fun frame(buffer: ByteArray, wanted: (ByteArray) -> Boolean): ByteArray? {
        var at = 0
        while (at + 2 < buffer.size) {
            if (buffer[at] != HEADER) return null
            val rest = buffer.copyOfRange(at, buffer.size)
            if (wanted(rest)) return rest
            at += 3 + (buffer[at + 2].toInt() and 0xff)
        }
        return null
    }

    /**
     * Sends [request] and gives [decode] the frame it wants. Used by every BES read and
     * every write whose reply is the state, because the buffer can start with an
     * unsolicited frame ([frame]). [decode] is tried on the whole buffer first.
     */
    fun <T> ask(t: Transport, request: OutFrame, decode: (ByteArray) -> T?): T? {
        fun answer(buffer: ByteArray) =
            decode(buffer) ?: frame(buffer) { decode(it) != null }?.let(decode)
        return answer(t.exchange(request) { answer(it) != null })
    }

    /**
     * The payload of `aa 22 <len> <field> ...`, or null for another field: status
     * frames also arrive unsolicited.
     */
    fun status(reply: ByteArray, field: Byte): ByteArray? {
        if (reply.size < 5) return null
        if (reply[0] != HEADER || reply[1] != STATUS_RET || reply[3] != field) return null
        val len = reply[2].toInt() and 0xff
        if (len < 1 || reply.size < 3 + len) return null
        return reply.copyOfRange(4, 3 + len)
    }
}
