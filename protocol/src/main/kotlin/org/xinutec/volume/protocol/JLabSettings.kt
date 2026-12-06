package org.xinutec.volume.protocol

/**
 * The JLab JBuds Sport ANC 4's protocol, on plain RFCOMM SPP. Captured from
 * `com.jlab.app`; see "The JLab's command map, decoded" in `docs/protocols.md`.
 *
 * Never sweep this protocol: it is a QCY rebrand of a Realtek SDK whose id space
 * includes a factory reset at an unknown id. Only ids the vendor app sends appear
 * here.
 *
 * ```
 * request  c0 ff 00 <cmd> 00 00 01 00 <sum>          sum = preceding bytes, mod 256
 * reply    00 ff 01 <cmd> <b1> 00 <payload...> <tail>  no rule found for <tail>
 * write    c0 ff 00 <cmd+2> ...                      each writer is its reader + 2
 * ```
 *
 * A reply cannot be delimited: `<b1>` is not a length (`4d` declares 27 and carries
 * 36), and the reply checksum follows no rule found. Decoders read fixed offsets
 * from a reply that arrives whole. The request checksum is real: the vendor app packs
 * up to three requests into one write, and the sum splits them.
 */
object JLabFrame {
    /**
     * Appends the sum mod 256. The device accepted a frame without it, but the vendor
     * app always sends it.
     */
    fun checksummed(body: ByteArray): OutFrame =
        OutFrame(body + body.fold(0) { acc, b -> acc + (b.toInt() and 0xff) }.toByte())

    /** `c0 ff 00 <cmd> <count> 00 <values...> 01 00 <sum>`, the app's request shape. */
    fun request(cmd: Byte, vararg values: Byte): OutFrame {
        require(values.size <= 0xff) { "a JLab count is one byte: ${values.size}" }
        return checksummed(
            byteArrayOf(0xc0.toByte(), 0xff.toByte(), 0x00, cmd, values.size.toByte(), 0x00) +
                values +
                byteArrayOf(0x01, 0x00),
        )
    }

    /** The app's getter shape: a request with no values. */
    fun read(cmd: Byte): OutFrame = request(cmd)

    /**
     * The answer to [cmd] wherever it sits in [r], or null.
     *
     * `76` and `7a` answer with their own id; every other read answers `cmd + 1`, so
     * callers pass the reply id. Scans rather than checking offset 0: after an idle link
     * a reply can miss its window (420 ms against ~400) and land in the next read's.
     * Requiring the header and the command id makes a false match in payload bytes
     * unlikely, not impossible.
     */
    fun replyTo(r: ByteArray, cmd: Byte, atLeast: Int): ByteArray? {
        for (i in 0..r.size - 4) {
            if (r[i] == 0x00.toByte() &&
                r[i + 1] == 0xff.toByte() &&
                r[i + 2] == 0x01.toByte() &&
                r[i + 3] == cmd &&
                r.size - i >= atLeast
            ) {
                return r.copyOfRange(i, r.size)
            }
        }
        return null
    }
}

/**
 * Each earbud's charge: `30` asks, `31` answers.
 *
 * ```
 * -> c0 ff 00 30 00 00 01 00 f0
 * <- 00 ff 01 31 <b1> 00 <a> <b> 04 00 02 00 00 <sum>
 * ```
 *
 * Plain percentages (seen 90/90 -> 90/80 -> 80/80). Byte 6 is left, byte 7 right:
 * at 70/60 the vendor app's `L` icon was the fuller. Byte 8 (`04` always) is not
 * decoded and is not the case. Charging is unknown, so [Battery.charging] is null.
 */
object JLabBattery {
    const val ASK: Byte = 0x30
    const val REPLY: Byte = 0x31

    fun get(): OutFrame = JLabFrame.read(ASK)

    fun state(r: ByteArray): BudBattery? {
        val f = JLabFrame.replyTo(r, REPLY, atLeast = 8) ?: return null
        return BudBattery(
            left = Battery(percent = f[6].toInt() and 0xff, charging = null),
            right = Battery(percent = f[7].toInt() and 0xff, charging = null),
        )
    }
}

/** Two cells, because this device has two that differ. */
data class BudBattery(
    val left: Battery,
    val right: Battery,
)

/**
 * Spatial Audio's switch: `76` reads, `74` writes.
 *
 * ```
 * -> c0 ff 00 76 00 00 01 00 36     <- 00 ff 01 76 01 00 <on> 00 00 <sum>
 * -> c0 ff 00 74 01 00 <on> 01 00 <sum>
 * ```
 *
 * `76` identified by switching the feature off, cold-starting the vendor app, and
 * diffing the full enumeration: only this frame changed. It answers with its own
 * id ([JLabFrame.replyTo]). Switch and mode are separate frames, so either can be
 * written without the other.
 */
object JLabSpatial {
    const val ASK: Byte = 0x76
    const val SET: Byte = 0x74

    fun get(): OutFrame = JLabFrame.read(ASK)

    fun state(r: ByteArray): Boolean? {
        val f = JLabFrame.replyTo(r, ASK, atLeast = 7) ?: return null
        return when (f[6]) {
            0x00.toByte() -> false
            0x01.toByte() -> true
            else -> null
        }
    }

    fun set(on: Boolean): OutFrame = JLabFrame.request(SET, if (on) 0x01 else 0x00)
}

/**
 * What Spatial Audio renders for: `50` reads, `52` writes.
 *
 * ```
 * -> c0 ff 00 50 00 00 01 00 10     <- 00 ff 01 51 02 00 <mode> 00 00 00 <sum>
 * -> c0 ff 00 52 01 00 <mode> 01 00 <sum>
 * ```
 *
 * `00` Music, `01` Movie. Not [SpatialMode]'s wire values (the JBL's start at `01`
 * and include Game); [SpatialMode] is only the vocabulary. No Game here: [of]
 * returns null for it.
 */
object JLabSpatialMode {
    const val ASK: Byte = 0x50
    const val REPLY: Byte = 0x51
    const val SET: Byte = 0x52

    fun get(): OutFrame = JLabFrame.read(ASK)

    fun of(wire: Byte): SpatialMode? =
        when (wire) {
            0x00.toByte() -> SpatialMode.MUSIC
            0x01.toByte() -> SpatialMode.MOVIE
            else -> null
        }

    fun state(r: ByteArray): SpatialMode? {
        val f = JLabFrame.replyTo(r, REPLY, atLeast = 7) ?: return null
        return of(f[6])
    }

    fun set(mode: SpatialMode): OutFrame? {
        val m: Byte =
            when (mode) {
                SpatialMode.MUSIC -> 0x00

                SpatialMode.MOVIE -> 0x01

                // Refused rather than sent as Music.
                SpatialMode.GAME -> return null
            }
        return JLabFrame.request(SET, m)
    }
}

/**
 * The equaliser: `48` reads the live curve, `70` reads all four presets.
 *
 * ```
 * -> c0 ff 00 48 00 00 01 00 08    <- 00 ff 01 49 0b 00 <preset> <10 levels> 06 00 <sum>
 * -> c0 ff 00 70 00 00 01 00 30    <- 00 ff 01 71 1e 00 <4 x 10 levels> 00 00 <sum>
 * -> c0 ff 00 4a 0b 00 <preset> <10 levels> 01 00 <sum>
 * <- 00 ff 01 4b 0b 00 ...         does not echo what was written
 * ```
 *
 * Presets are EQ1, EQ2, EQ3, Custom (index 3, matching the app's screen). The write
 * was captured from the vendor app. `4b` reports neither request nor state, so
 * [Drivers.JLabQcy.setEq] re-reads `48`.
 *
 * Writable at the user's explicit request. EQ1-3 are flat (`78`) while Custom cuts
 * two bands to `5a`, so selecting a preset raises them; the card says so.
 *
 * `49`'s ten bytes are the Custom slot's, not the selected preset's: selecting
 * presets 0 and 1 moved the index but the bytes stayed at slot 3's curve, and `71`
 * was unchanged. Whether the sound changes is not readable; assume the cut bands
 * were raised. Restoring with `custom` confirms trivially, since it re-sends slot
 * 3's own contents.
 *
 * Levels are raw device units; their dB values are unknown.
 */
object JLabEq {
    const val ASK: Byte = 0x48
    const val REPLY: Byte = 0x49
    const val ASK_PRESETS: Byte = 0x70
    const val REPLY_PRESETS: Byte = 0x71

    // dev-lint: allow-test-only the vendor's band labels, pinned; nothing draws an axis yet

    /** From the vendor app's axis labels. */
    val HZ = listOf(32, 64, 125, 250, 500, 1_000, 2_000, 4_000, 8_000, 16_000)

    const val BANDS = 10
    const val PRESETS = 4

    fun get(): OutFrame = JLabFrame.read(ASK)

    fun presets(): OutFrame = JLabFrame.read(ASK_PRESETS)

    fun state(r: ByteArray): JLabCurve? {
        val f = JLabFrame.replyTo(r, REPLY, atLeast = 7 + BANDS) ?: return null
        return JLabCurve(
            preset = f[6].toInt() and 0xff,
            levels = (0 until BANDS).map { f[7 + it].toInt() and 0xff },
        )
    }

    const val SET: Byte = 0x4a

    /**
     * Can raise band levels (presets are flat, the live Custom curve has two cuts).
     * Refuses a curve that is not exactly [BANDS] long.
     */
    fun set(preset: Int, levels: List<Int>): OutFrame? {
        if (levels.size != BANDS) return null
        if (levels.any { it !in 0..0xff }) return null
        return JLabFrame.request(SET, preset.toByte(), *levels.map { it.toByte() }.toByteArray())
    }

    /** All four stored curves, in the device's order. */
    fun allPresets(r: ByteArray): List<List<Int>>? {
        val f = JLabFrame.replyTo(r, REPLY_PRESETS, atLeast = 6 + PRESETS * BANDS) ?: return null
        return (0 until PRESETS).map { p ->
            (0 until BANDS).map { b -> f[6 + p * BANDS + b].toInt() and 0xff }
        }
    }
}

/** One stored curve and its slot. Not [EqCurve]: these levels have no known dB unit. */
data class JLabCurve(
    val preset: Int,
    val levels: List<Int>,
)

/**
 * Safe Hearing, the exposure ceiling: `66` reads, `68` writes.
 *
 * ```
 * -> c0 ff 00 66 00 00 01 00 26     <- 00 ff 01 67 01 00 <level> 00 00 <sum>
 * -> c0 ff 00 68 01 00 <level> 01 00 <sum>     <- 00 ff 01 69 01 00 01 00 00 <sum>
 * ```
 *
 * A higher value is a lower ceiling: `02` is the most protective, `00` the least.
 * Values identified going down from `Default` and back.
 *
 * The writer exists because the user explicitly asked for it; the JBL's Max Volume
 * Limiter and PSAP stay read-only. `69` answers `01` for every level, so
 * [Drivers.JLabQcy.setSafeHearing] re-reads.
 */
object JLabSafeHearing {
    const val ASK: Byte = 0x66
    const val REPLY: Byte = 0x67
    const val SET: Byte = 0x68

    /** In the device's order: most permissive first. */
    enum class Level(
        val wire: Byte,
    ) {
        DEFAULT(0x00),
        DB_95(0x01),
        DB_85(0x02),
        ;

        companion object {
            fun of(wire: Byte): Level? = entries.firstOrNull { it.wire == wire }
        }
    }

    fun get(): OutFrame = JLabFrame.read(ASK)

    fun state(r: ByteArray): Level? {
        val f = JLabFrame.replyTo(r, REPLY, atLeast = 7) ?: return null
        return Level.of(f[6])
    }

    /**
     * Can raise the exposure ceiling (`DEFAULT` is the least protective). A plain setter:
     * when to use it is the caller's and the wearer's decision.
     */
    fun set(level: Level): OutFrame = JLabFrame.request(SET, level.wire)
}

/**
 * What each tap does: `4c` reads the map.
 *
 * ```
 * -> c0 ff 00 4c 00 00 01 00 0c
 * <- 00 ff 01 4d 1b 00 <12 x (side, gesture, action)> 05 00 <sum>
 * ```
 *
 * The twelve triples match the app's Touch Controls screen row for row. Which side
 * is which is unknown (both sides were always identical), so [Side] is named by wire
 * value. Only six actions have been seen; [Action.of] returns null for others.
 *
 * Read only: `4e` (reader + 2) has never been captured, and the vendor app's screen
 * has no editable control.
 */
object JLabTouch {
    const val ASK: Byte = 0x4c
    const val REPLY: Byte = 0x4d

    /** Twelve triples: two sides, six gestures. */
    const val ENTRIES = 12
    const val TRIPLE = 3

    enum class Side(
        val wire: Byte,
    ) {
        /** Named by wire value; see the class note. */
        FIRST(0x01),
        SECOND(0x02),
        ;

        companion object {
            fun of(wire: Byte): Side? = entries.firstOrNull { it.wire == wire }
        }
    }

    /** The app's order, top to bottom, which is also the device's numbering. */
    enum class Tap(
        val wire: Byte,
    ) {
        ONE_TAP(0x01),
        TWO_TAPS(0x02),
        THREE_TAPS(0x03),
        LONG_PRESS(0x04),
        SWIPE_DOWN(0x05),
        SWIPE_UP(0x06),
        ;

        companion object {
            fun of(wire: Byte): Tap? = entries.firstOrNull { it.wire == wire }
        }
    }

    enum class Action(
        val wire: Byte,
    ) {
        LAST_TRACK(0x01),
        NEXT_TRACK(0x02),
        PLAY_PAUSE(0x03),
        VOLUME_UP(0x07),
        VOLUME_DOWN(0x08),
        NOISE_CONTROL(0x0b),
        ;

        companion object {
            fun of(wire: Byte): Action? = entries.firstOrNull { it.wire == wire }
        }
    }

    fun get(): OutFrame = JLabFrame.read(ASK)

    /** An unrecognised side, gesture or action drops that entry, not the whole map. */
    fun state(r: ByteArray): Map<Pair<Side, Tap>, Action>? {
        val f = JLabFrame.replyTo(r, REPLY, atLeast = 6 + ENTRIES * TRIPLE) ?: return null
        return buildMap {
            for (i in 0 until ENTRIES) {
                val at = 6 + i * TRIPLE
                val side = Side.of(f[at]) ?: continue
                val tap = Tap.of(f[at + 1]) ?: continue
                val action = Action.of(f[at + 2]) ?: continue
                put(side to tap, action)
            }
        }
    }
}
