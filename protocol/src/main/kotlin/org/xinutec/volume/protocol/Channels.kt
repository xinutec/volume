package org.xinutec.volume.protocol

/**
 * Which control channel to open on a bonded device, and which protocol it speaks.
 * Every mapping was tested against the real device (`docs/protocols.md`); firmware can
 * change what a device advertises.
 *
 * Which vendor a device is and which channel to open are separate questions:
 *
 *  - The QC45 advertises `9b26d8c0-...`, which looks like a control channel; it only
 *    identifies the device. The protocol is on plain SPP.
 *  - `df21fe2c-...` is on both the JBL and the JLab and answers a protocol, but it is
 *    Google's, and not a control channel ([FAST_PAIR]).
 *
 * So [Detection] carries vendor, channel and protocol separately, and [SHARED] only
 * affects the vendor.
 */
object Channels {
    /** Identifies the Sony, and is also its channel. */
    const val SONY = "96cc203e-5068-46ad-b32d-e316f5e069ba"

    /** Identifies a Bose QC45. Not its channel: Bose speaks on [SPP]. */
    const val BOSE_MUSIC = "9b26d8c0-a8ed-440b-95b0-c4714a518bcc"

    /** The Bose channel, for both the QC45 and the QC35 (RFCOMM channel 8). */
    const val SPP = "00001101-0000-1000-8000-00805f9b34fb"

    /**
     * Google Fast Pair Message Stream, present on the JBL and JLab because both are Fast
     * Pair certified: `[message group][message code][length: 2 BE][payload]`.
     *
     * Device state only (model ID, battery, firmware), no ANC or EQ. Identified from
     * payload shapes: 3-byte model ID, 8-byte session nonce, battery as one value
     * (over-ear) or three (earbuds), `ff 01 <len> <group><code>` acks.
     */
    const val FAST_PAIR = "df21fe2c-2515-4fdb-8886-f12c4d67927c"

    /**
     * The BES chip's OTA service (named in the JBL app's `BesSdkConstants`). Opens and
     * never answers: it is not a command session.
     */
    const val BES_OTA = "66666666-6666-6666-6666-666666666666"

    /** On the JLab: opens, never answers, named in neither vendor app. */
    const val JLAB_UNIDENTIFIED = "99999999-9999-9999-9999-999999999999"

    /**
     * The BES command service, over GATT: where JBL control lives. The UUID is ASCII for
     * "excelpoint.com" (BES's parent); `UUID_SERVICE_CMD_RXTX_UUID_00` in the JBL app.
     * Reached at the device's rotating LE address, not its BR/EDR one.
     */
    const val BES_GATT_SERVICE = "65786365-6c70-6f69-6e74-2e636f6d0000"

    /** Notifications come from `...0001`; writes go to `...0002`. */
    const val BES_GATT_NOTIFY = "65786365-6c70-6f69-6e74-2e636f6d0001"
    const val BES_GATT_WRITE = "65786365-6c70-6f69-6e74-2e636f6d0002"

    /** Seen on more than one vendor, so no use for identification. */
    val SHARED =
        setOf(
            "00000000-deca-fade-deca-deafdecacaff",
            "81c2e72a-0591-443e-a1ff-05f988593351",
            // Answers another framing on the JBL (`fe 03 01 04` then 16 zero bytes); not
            // identified. Also on the Sony and both Bose, so not the JBL's control channel.
            "931c7e8a-540f-4686-b798-e8df0a2ad9f7",
            "f8d1fbe4-7966-4334-8024-ff96c9330e15",
            FAST_PAIR,
        )

    /** The Bluetooth SIG's, by short code; never a vendor control channel. */
    private val STANDARD =
        mapOf(
            "1101" to "SPP",
            "1103" to "DUN",
            "1104" to "IrMCSync",
            "1105" to "OBEX push",
            "1106" to "OBEX file transfer",
            "1108" to "headset",
            "110a" to "A2DP source",
            "110b" to "A2DP sink",
            "110c" to "AVRCP target",
            "110e" to "AVRCP",
            "1112" to "headset AG",
            "1115" to "PAN",
            "111e" to "handsfree",
            "111f" to "handsfree AG",
            "112d" to "SAP",
            "112f" to "PBAP",
            "1132" to "MAP",
            "1133" to "MNS",
        )

    enum class Vendor { SONY, BOSE, JBL, JLAB, UNKNOWN }

    /** What a channel speaks: only formats that have answered. */
    enum class Protocol {
        /** `3e | type | seq | len(4 BE) | payload | sum | 3c`, see [SonyFrame]. */
        SONY_FRAMED,

        /** `[function block][function][operator][length][payload]`. */
        BOSE,

        /** `[message group][message code][length: 2 BE][payload]`, see [FAST_PAIR]. */
        FAST_PAIR,

        NONE,
    }

    /**
     * What an advertisement says about how to talk to the device. [basis] says how the
     * vendor was decided (name guess or UUID match), and is printed.
     */
    sealed interface Detection {
        val vendor: Vendor
        val basis: String

        /** The UUID to open, or null when there is nothing to talk to. */
        val channel: String?
        val protocol: Protocol

        /** A channel to open and how to speak on it; [Protocol.NONE] when nothing here can. */
        data class Open(
            override val vendor: Vendor,
            override val channel: String,
            override val protocol: Protocol,
            override val basis: String,
        ) : Detection {
            override fun toString(): String = "$vendor / $protocol via $channel ($basis)"
        }

        /** Nothing advertised that this repo can talk to. */
        data class Silent(
            override val vendor: Vendor,
            override val basis: String,
        ) : Detection {
            override val channel: String? get() = null
            override val protocol: Protocol get() = Protocol.NONE

            override fun toString(): String = "$vendor ($basis)"
        }
    }

    fun detect(name: String, uuids: Set<String>): Detection {
        val u = uuids.map { it.lowercase() }.toSet()
        val n = name.lowercase()

        // Unique UUID markers first; the channel is not always the marker.
        if (SONY in u) return Detection.Open(Vendor.SONY, SONY, Protocol.SONY_FRAMED, "unique uuid")
        if (BOSE_MUSIC in u) {
            // Identified by 9b26d8c0, spoken to over SPP.
            return Detection.Open(Vendor.BOSE, SPP, Protocol.BOSE, "unique uuid, speaks on spp")
        }

        // Fast Pair names no vendor (every certified device has it); the name does. Offered
        // as the channel because it is the only one that answers on these two, but it gives
        // state, not control.
        if (FAST_PAIR in u) {
            val who =
                when {
                    n.startsWith("jbl") -> Vendor.JBL
                    n.startsWith("jlab") -> Vendor.JLAB
                    else -> Vendor.UNKNOWN
                }
            val basis = if (who == Vendor.UNKNOWN) "fast pair, vendor unnamed" else "name"
            return Detection.Open(who, FAST_PAIR, Protocol.FAST_PAIR, basis)
        }

        // A JLab without Fast Pair: only an OTA service and an unknown one, neither answers.
        if (BES_OTA in u || JLAB_UNIDENTIFIED in u) {
            return Detection.Silent(Vendor.JLAB, "only silent uuids")
        }

        // A QC35 advertises plain SPP and nothing identifying, so only the name is left; the
        // basis says so.
        if (SPP in u) {
            return if ("bose" in n) {
                Detection.Open(Vendor.BOSE, SPP, Protocol.BOSE, "name, spp is ambiguous")
            } else {
                Detection.Open(
                    Vendor.UNKNOWN,
                    SPP,
                    Protocol.NONE,
                    "spp present, vendor unidentified",
                )
            }
        }
        return Detection.Silent(Vendor.UNKNOWN, "no control channel advertised")
    }

    /** A trailing note for the `list` output. */
    fun annotate(uuid: String): String {
        val u = uuid.lowercase()
        STANDARD[u.substring(4, 8)]?.let {
            if (u.endsWith("-0000-1000-8000-00805f9b34fb")) {
                return if (u == SPP) "  ← SPP (the BOSE control channel)" else "  ← $it"
            }
        }
        return when {
            u == SONY -> "  ← SONY CONTROL"
            u == BOSE_MUSIC -> "  ← identifies a QC45, but it speaks on SPP"
            u == FAST_PAIR -> "  ← Fast Pair message stream (state, not control; not an id)"
            u == BES_OTA -> "  ← BES chip OTA service, silent outside an OTA session"
            u == JLAB_UNIDENTIFIED -> "  ← on the JLab, opens but never answers"
            u in SHARED -> "  ← shared across vendors, not a marker"
            else -> "  ← unknown"
        }
    }
}
