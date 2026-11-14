package org.xinutec.volume.protocol

/**
 * Why a payload was refused: [what] names the command (checkable against the docs),
 * [why] the consequence.
 */
data class Refusal(
    val what: String,
    val why: String,
)

/**
 * Payloads this repo refuses to send unless explicitly forced.
 *
 * A boundary check, not a driver check: the probe sends arbitrary hand-typed bytes,
 * including via `am start-foreground-service` directly, so the check sits where every
 * caller passes.
 *
 * A deny-list is a floor: it knows the destructive commands found so far, not the
 * hundreds unread. Sweeping stays forbidden. A refusal is always reported, never
 * silent; overriding is per call (the probe's `force` extra).
 */
object Hazards {
    /**
     * `aa 95`, BES factory reset: why the BES protocol is never swept. It would unpair
     * the JBL and erase its gestures, EQ and Personi-Fi profile (which has no getter, so
     * it cannot be saved first).
     */
    private const val BES_FACTORY_RESET: Byte = 0x95.toByte()

    /**
     * Bose `04 07`, CLEAR_DEVICE_LIST. Block `04` holds the pairing list; no writer takes
     * block and function as parameters, so none is a typo away from this.
     */
    private const val BOSE_DEVICE_BLOCK: Byte = 0x04
    private const val BOSE_CLEAR_LIST: Byte = 0x07

    /**
     * Bose `04 03`, REMOVE_DEVICE. Unpairs one device, but the address most at hand is the
     * phone's own (`04 04` returns it; `04 05` takes it), so a naive "forget" button
     * would unpair the app's own link.
     */
    private const val BOSE_REMOVE_DEVICE: Byte = 0x03

    /**
     * BMAP operators run `00` SET to `07` PROCESSING (`docs/protocols.md`). Above that the
     * frame is not BMAP and byte 3 is not a length ([boseLength]).
     */
    private const val BOSE_MAX_OPERATOR: Int = 0x07

    /**
     * Sony table-2 `38` PERI_SET_PARAM; `ConnectivityActionType` is `00` DISCONNECT,
     * `01` CONNECT, `02` UNPAIR. The hazard is a parameter value, not a command, which is
     * why the `30`-`3d` block must not be swept.
     */
    private const val SONY_PERI_SET: Byte = 0x38
    private const val SONY_UNPAIR: Byte = 0x02

    /** `aa a2`, the EQ curve: its length byte is one short, so [besLength] skips it. */
    private const val BES_EQ_CURVE: Byte = 0xa2.toByte()

    /** Sony `a8`, the PLAYBACK_CONTROLLER setter, which reaches the volume. */
    private const val SONY_PLAYBACK_SET: Byte = 0xa8.toByte()

    /**
     * The only way raw bytes become an [OutFrame], so [check] cannot be skipped. Refusal
     * is the default; [force] overrides per call, and the admission still carries the
     * refusal so the caller can print what was overridden.
     */
    fun admit(
        uuid: String?,
        payload: ByteArray,
        table: SonyTable,
        protocol: Channels.Protocol?,
        force: Boolean = false,
    ): Admission {
        val r = check(uuid, payload, table, protocol)
        return when {
            r == null -> Admission.Admitted(OutFrame(payload), overrode = null)
            force -> Admission.Admitted(OutFrame(payload), overrode = r)
            else -> Admission.Refused(r)
        }
    }

    /**
     * Inspects a payload bound for [uuid] (GATT when null).
     *
     * [table] says which Sony command table applies (`38` differs between them). No
     * default: a forgotten argument once selected the table where the unpair check does
     * not fire.
     *
     * Anything unrecognised is treated as BES, where the factory reset is: a false
     * refusal costs one `force`, a miss a wiped device.
     */
    fun check(
        uuid: String?,
        payload: ByteArray,
        table: SonyTable,
        protocol: Channels.Protocol?,
    ): Refusal? =
        when {
            payload.isEmpty() -> null

            // Keyed on the payload, before the channel checks: RCSP rides SPP like Bose, and
            // the NewPie 32 is detected as `UNKNOWN / NONE`. `fe dc ba` marks RCSP only.
            Rcsp.opcode(payload) != null -> rcsp(payload)

            uuid.equals(Channels.SONY, ignoreCase = true) -> sony(payload, table)

            uuid.equals(Channels.SPP, ignoreCase = true) -> bose(payload, protocol)

            else -> bes(payload)
        }

    /**
     * Jieli RCSP: the destructive opcodes, by name, from
     * `com/jieli/bluetooth/constant/Command.smali` (about 60 entries; the rest unread).
     * Written before anything was sent to an RCSP device. `22` FORMAT_DEVICE is its
     * factory reset; `e3` enters OTA update mode, which a read-back cannot undo.
     */
    private fun rcsp(payload: ByteArray): Refusal? {
        val opcode = Rcsp.opcode(payload) ?: return null
        val what = "RCSP %02x".format(opcode)
        if (opcode in RcspCommand.OTA_FIRST..RcspCommand.OTA_LAST) {
            return Refusal(what, "firmware update — enters or drives OTA, and `e3` leaves it there")
        }
        return when (opcode) {
            RcspCommand.FORMAT_DEVICE -> {
                Refusal(what, "FORMAT_DEVICE — erases the device's storage")
            }

            RcspCommand.REBOOT_DEVICE -> {
                Refusal(what, "REBOOT_DEVICE — drops the link and every unsaved setting")
            }

            RcspCommand.EXTERNAL_FLASH_IO_CTRL -> {
                Refusal(what, "raw flash IO — writes past anything this repo can read back")
            }

            RcspCommand.FILE_BROWSE_DELETE, RcspCommand.DELETE_FILE_BY_NAME -> {
                Refusal(what, "deletes a file on the device")
            }

            RcspCommand.DISCONNECT_CLASSIC_BLUETOOTH -> {
                Refusal(what, "disconnects the classic link — ends the session mid-exchange")
            }

            else -> {
                null
            }
        }
    }

    private fun sony(payload: ByteArray, table: SonyTable): Refusal? {
        val table2 = table == SonyTable.TABLE_2
        if (table2 && payload[0] == SONY_PERI_SET && payload.getOrNull(2) == SONY_UNPAIR) {
            return Refusal(
                "Sony PERI_SET_PARAM with ConnectivityActionType 02",
                "this UNPAIRS the headphones; they would have to be re-paired by hand",
            )
        }
        if (!table2 && payload[0] == SONY_PLAYBACK_SET) {
            return Refusal(
                "Sony PLAYBACK_SET_PARAM (a8)",
                "this block reaches the VOLUME — never send it to headphones being worn",
            )
        }
        return null
    }

    private fun bose(payload: ByteArray, protocol: Channels.Protocol?): Refusal? {
        if (payload[0] != BOSE_DEVICE_BLOCK) return boseLength(payload, protocol)
        return when (payload.getOrNull(1)) {
            BOSE_CLEAR_LIST -> {
                Refusal(
                    "Bose 04 07 CLEAR_DEVICE_LIST",
                    "this erases the pairing list, including this phone",
                )
            }

            BOSE_REMOVE_DEVICE -> {
                Refusal(
                    "Bose 04 03 REMOVE_DEVICE",
                    "this unpairs the device it names, and the address most easily to " +
                        "hand is this phone's own",
                )
            }

            else -> {
                boseLength(payload, protocol)
            }
        }
    }

    /**
     * `<block> <fn> <operator> <len>`: refuses a BMAP frame whose length byte disagrees
     * with its payload (`01 04 02 14` declares 20 bytes and carries none; the device
     * answers `04 01 01` bad-argument, which looks like a protocol fact).
     *
     * Needs [protocol], because the UUID does not identify the protocol: the JLab uses the
     * same SPP channel, and its ANC read `c0 ff 00 44 ...` would look like BMAP declaring
     * 68 bytes. So this only fires on a device identified as Bose; unidentified devices
     * stay unchecked, for probing. A byte 2 that is not an operator means it is not BMAP.
     */
    private fun boseLength(payload: ByteArray, protocol: Channels.Protocol?): Refusal? {
        if (protocol != Channels.Protocol.BOSE) return null
        val operator = payload.getOrNull(2)?.toInt()?.and(0xff) ?: return null
        if (operator > BOSE_MAX_OPERATOR) return null
        val declared =
            payload.getOrNull(3)?.toInt()?.and(0xff)
                ?: return Refusal(
                    "Bose frame with no length byte (${payload.size} bytes)",
                    "a <block> <fn> <operator> <len> header is FOUR bytes, so the device " +
                        "re-frames this into a command nobody typed — check the hex",
                )
        val actual = payload.size - 4
        if (declared == actual) return null
        return Refusal(
            "Bose frame with a wrong length byte (says $declared, carries $actual)",
            "the device parses by the length byte, so this sends a DIFFERENT frame " +
                "than the one meant — check the hex before forcing it",
        )
    }

    private fun bes(payload: ByteArray): Refusal? {
        if (payload[0] != Bes.HEADER) return null
        if (payload.getOrNull(1) == BES_FACTORY_RESET) {
            return Refusal(
                "BES aa 95 factory reset",
                "this wipes gestures, EQ and the Personi-Fi hearing profile — and the " +
                    "profile has no getter, so it cannot be read back first",
            )
        }
        return besGesture(payload) ?: besLength(payload)
    }

    /**
     * `aa <cmd> <len> <payload...>`: refuses a frame whose length byte disagrees with
     * its payload. A typo, not a hazard, but caught here for every caller: the device
     * parses by that byte and answers a different frame plausibly.
     *
     * Only frames that look like BES are checked, so ordinary GATT probing is not
     * refused. `aa a2` is exempt: its length byte is one short (`docs/protocols.md`).
     */
    private fun besLength(payload: ByteArray): Refusal? {
        if (payload.size < 3) return null
        if (payload[1] == BES_EQ_CURVE) return null
        val declared = payload[2].toInt() and 0xff
        val actual = payload.size - 3
        if (declared == actual) return null
        return Refusal(
            "BES frame with a wrong length byte " +
                "(says $declared, carries $actual)",
            "the device parses by the length byte, so this sends a DIFFERENT frame " +
                "than the one meant — check the hex before forcing it",
        )
    }

    /**
     * A gesture write that binds a button to a volume change, from
     * [GestureAction.volume] (three actions, one of them `0x56` VOLUME_CONTROL), not a
     * hand list.
     */
    private fun besGesture(payload: ByteArray): Refusal? {
        if (payload.getOrNull(1) != JblGestures.CMD) return null
        // `aa 77 03 <SET> <gesture> <action>`: the action is the sixth byte.
        val action = payload.getOrNull(5) ?: return null
        val named = GestureAction.entries.firstOrNull { it.wire == action } ?: return null
        return if (named.volume) {
            Refusal(
                "JBL gesture bound to ${named.label}",
                "a button that changes the volume is not offered by this app",
            )
        } else {
            null
        }
    }
}

/** What [Hazards.admit] decided. A refusal carries its reason; so does a forced pass. */
sealed interface Admission {
    data class Admitted(
        val frame: OutFrame,
        /** The refusal [Hazards.admit] was told to override, for printing, or null. */
        val overrode: Refusal?,
    ) : Admission

    data class Refused(
        val refusal: Refusal,
    ) : Admission
}
