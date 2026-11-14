package org.xinutec.volume.protocol

/**
 * An equaliser setting: a preset and the levels it puts the bands at. Levels are in
 * dB here; each vendor's wire offset (Sony's is 10) stays in its decoder.
 */
data class EqSetting(
    /** Vendor preset id, opaque. */
    val preset: Int,
    /**
     * Levels in dB, in the device's band order. On the Sony: six entries for five drawn
     * bands; the first is CLEAR BASS, which the app draws separately.
     */
    val levels: List<Int>,
)

/**
 * One point on a drawn equaliser curve: a band centre and its gain. Float because
 * the JBL sends IEEE singles (its curves use halves, `+2.5`). Writes are echoed bit
 * for bit, so exact equality is meaningful.
 */
data class EqBand(
    val hz: Int,
    val gain: Float,
)

/**
 * A whole curve and the table id the device keeps it under. Not [EqSetting]: Sony
 * sends a preset id and the device supplies the curve, while the JBL is sent both,
 * and which it honours is unknown. [table] values seen: `00` flat, `01` JAZZ.
 */
data class EqCurve(
    val table: JblCurveTable,
    val bands: List<EqBand>,
)

/**
 * An `aa a2` table id ([JBL_EQ_PRESETS] names them). Its own type because the LIVE
 * PRO 2's `aa 40` ids reuse the same integers for other presets ([JblEqPreset.NAMES]).
 */
@JvmInline
value class JblCurveTable(
    val id: Int,
)

/** The Sony EQEBB frames, as captured (`docs/sony-settings.md`); tested against real frames. */
object SonyEq {
    /** `0a` is 0 dB: the wire is unsigned, the domain signed. */
    const val ZERO = 0x0a

    /**
     * The vendor app's slider axis (`-10 ... +10`); no frame declares a range. A guard on
     * our side: do not report a value outside it as refused by the headphones.
     */
    val RANGE = -10..10

    /**
     * `EqEbbInquiredType`: `01` in every EQ frame captured. Not the `00` of `52 00`, a
     * different command (GET_STATUS).
     */
    const val TYPE: Byte = 0x01

    const val GET: Byte = 0x56
    const val RET: Byte = 0x57
    const val SET: Byte = 0x58
    const val NOTIFY: Byte = 0x59
    const val GET_BANDS: Byte = 0x5a
    const val BANDS: Byte = 0x5b

    /** Kept for the frame this was first written against; same byte as [NOTIFY]. */
    const val STATE: Byte = NOTIFY

    /**
     * `56 01`, GET_PARAM (seen in the capture: `-> 56 01` drew `<- 57 01 a2 06 0d 0a 0a 0c 0e 10`).
     */
    fun get(): SonyPayload = SonyPayload.table1(GET, TYPE)

    /** `5a 01`: the band table. The app re-asks after every preset change. */
    fun getBands(): SonyPayload = SonyPayload.table1(GET_BANDS, TYPE)

    /** `58 01 <preset> 00`: selects a preset, sending no levels. */
    fun set(preset: Int): SonyPayload = SonyPayload.table1(SET, TYPE, preset.toByte(), 0x00)

    /**
     * `ff`, `EqPresetId.UNSPECIFIED`: the preset byte of a levels write, meaning "leave
     * the selection alone". Not a slot; no read returns it.
     */
    const val UNSPECIFIED = 0xff

    /**
     * `58 01 ff <count> <levels...>`: sets the band levels of the selected preset. The
     * preset byte must be [UNSPECIFIED]: with the slot's own id the XM4 acks and drops
     * the write. The SDK's `sendEqBandSteps` also hardcodes it, hence no preset
     * parameter.
     */
    fun setLevels(levels: List<Int>): SonyPayload {
        require(levels.all { it in RANGE }) { "$levels leaves $RANGE" }
        return SonyPayload.table1(
            SET,
            TYPE,
            UNSPECIFIED.toByte(),
            levels.size.toByte(),
            *ByteArray(levels.size) { (levels[it] + ZERO).toByte() },
        )
    }

    /**
     * Decodes `59 01 <preset> <count> <levels...>`, or null. Accepts [RET] and [NOTIFY]:
     * the same payload arrives under either. Null for short or unrelated frames.
     */
    fun state(payload: ByteArray): EqSetting? {
        if (payload.size < 4) return null
        if (payload[0] != NOTIFY && payload[0] != RET) return null
        if (payload[1] != TYPE) return null
        val count = payload[3].toInt() and 0xFF
        if (payload.size < 4 + count) return null
        val levels = (0 until count).map { (payload[4 + it].toInt() and 0xFF) - ZERO }
        return EqSetting(payload[2].toInt() and 0xFF, levels)
    }

    /**
     * Band centres in Hz from `5b 01 <count> ...`. The header is six bytes
     * (`5b 01 <count> 10 00 01`; the last byte is unexplained); one byte early reads a
     * plausible 257 Hz. Takes the unescaped payload from [SonyFrame.decodeAll]: the top
     * band `01 3e 80` (16000) is `01 3d 2e 80` on the wire.
     *
     * The XM4's bands, matching the app's labels: 400, 1k, 2.5k, 6.3k, 16k.
     */
    fun bands(payload: ByteArray): List<Int> {
        if (payload.size < 6 || payload[0] != BANDS) return emptyList()
        val out = mutableListOf<Int>()
        var i = 6
        while (i + 2 < payload.size) {
            // Each band is `01 <hi> <lo>`; the leading 01 marks it.
            if (payload[i] == 0x01.toByte()) {
                out +=
                    ((payload[i + 1].toInt() and 0xFF) shl 8) or (payload[i + 2].toInt() and 0xFF)
                i += 3
            } else {
                i++
            }
        }
        return out
    }
}

/**
 * `50 01 <language>`: asks which presets this pair accepts. The SDK's `EqPresetId`
 * names 23 ids across all models; this is the device's own subset.
 *
 * Three bytes: the request takes `(EqEbbInquiredType, DisplayLanguage)`. The XM4
 * returns empty names, so names come from [SonyEqPresets].
 *
 * Bytes 2 and 3 of the reply (level count `06`, step count `15` on the XM4) are
 * skipped; they agree with six levels and the 21 stops of [SonyEq.RANGE].
 *
 * The command byte follows the SDK's v2 table (`EQEBB_GET_PARAM` = `0x56`) but the
 * type byte follows v1 (`01` returns preset ids; v2 calls `01` EBB). Do not
 * "correct" either.
 *
 * Types `00`, `02` and `03` got no answer from a one-shot socket, which does not
 * mean unsupported (the same socket stopped answering `01` too).
 */
object SonyEqCapability {
    private const val GET: Byte = 0x50

    /** Public because the driver matches on it. */
    const val RET: Byte = 0x51

    /** `EqEbbInquiredType.PRESET_EQ`; the same `01` [SonyEq] uses. */
    private const val PRESET_EQ: Byte = 0x01

    /** `DisplayLanguage.ENGLISH`. */
    private const val ENGLISH: Byte = 0x01

    /** Where the count sits; the id pairs follow. */
    private const val COUNT = 4
    private const val FIRST = 5

    fun get(): SonyPayload = SonyPayload.table1(GET, PRESET_EQ, ENGLISH)

    /**
     * The preset ids this device supports, in its order, or null. Null on a short frame,
     * never a truncated list, which would shrink the menu.
     */
    fun presets(payload: ByteArray): List<Int>? {
        header(payload) ?: return null
        val count = payload[COUNT].toInt() and 0xff
        // Each entry is <id> <name length>; the XM4 sends every length as zero.
        if (payload.size < FIRST + count * 2) return null
        return (0 until count).map { payload[FIRST + it * 2].toInt() and 0xff }
    }

    private fun header(payload: ByteArray): Unit? {
        if (payload.size <= COUNT) return null
        if (payload[0] != RET || payload[1] != PRESET_EQ) return null
        return Unit
    }
}

/**
 * Sony's names for its preset ids, from `EqPresetId` in `com.sony.songpal.mdr`. A
 * name, not a claim that a device has the preset (that is [SonyEqCapability]).
 *
 * The ids are signed bytes in the smali (`0xa0` is `-0x60`). `0xff` UNSPECIFIED is
 * left out: it is not a slot.
 */
object SonyEqPresets {
    /** The ids seen on the wire, offered when the device will not list its own. */
    val SEEN = listOf(0xa0, 0xa1, 0xa2)

    val NAMES =
        mapOf(
            0x00 to "Off",
            0x01 to "Rock",
            0x02 to "Pop",
            0x03 to "Jazz",
            0x04 to "Dance",
            0x05 to "EDM",
            0x06 to "R&B / Hip-Hop",
            0x07 to "Acoustic",
            0x10 to "Bright",
            0x11 to "Excited",
            0x12 to "Mellow",
            0x13 to "Relaxed",
            0x14 to "Vocal",
            0x15 to "Treble",
            0x16 to "Bass",
            0x17 to "Speech",
            0xa0 to "Custom",
            0xa1 to "User Setting 1",
            0xa2 to "User Setting 2",
            0xa3 to "User Setting 3",
            0xa4 to "User Setting 4",
            0xa5 to "User Setting 5",
        )

    /** Sony's name for [id], or null; callers fall back, never invent one. */
    fun name(id: Int): String? = NAMES[id]
}

/**
 * One headphone family's equaliser. Separate from [AncDriver]: not every device has
 * an EQ, and a driver may implement either.
 *
 * No shared preset vocabulary: Sony sends an opaque id and the device supplies the
 * curve; Bose has no preset on the wire, only three band values.
 */
interface EqDriver {
    /** What the device reports, or null when it will not say. */
    fun readEq(t: Transport): EqSetting?

    /**
     * Asks for [preset] and returns the state the device volunteered, or null (the usual
     * case). The Sony's SET draws an ack and then a `NTFY_PARAM` with the resulting state.
     * Not a confirmation by itself: [setEq] compares it with the request, and a device
     * that ignored the write reports the old preset here.
     */
    fun writeEq(t: Transport, preset: Int): EqSetting?

    /** Band centres in Hz, in [EqSetting.levels] order. */
    fun bands(t: Transport): List<Int> = emptyList()
}

/**
 * Writes a preset, reads what the device holds, and reports which happened. Only the
 * preset is compared: the levels are whatever the device says the preset means.
 */
fun EqDriver.setEq(t: Transport, preset: Int): Confirmation<EqSetting> =
    confirmBy(writeEq(t, preset) ?: readEq(t)) { it.preset == preset }
