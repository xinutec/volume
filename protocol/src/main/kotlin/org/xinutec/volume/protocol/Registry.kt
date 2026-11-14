package org.xinutec.volume.protocol

/** How to reach a device's control channel. Implemented by `:app`, chosen here. */
sealed interface Route {
    /** An RFCOMM socket on [uuid]. */
    data class Rfcomm(
        val uuid: String,
    ) : Route

    /**
     * A GATT connection: subscribe [notify], write [write]. No address: a GATT device's LE
     * address rotates, so it comes from a scan.
     */
    data class Gatt(
        val service: String,
        val write: String,
        val notify: String,
        /** What to look for in an LE scan to find the current address. */
        val advertises: String,
    ) : Route
}

/** A device this app can drive: where to connect and what to say. */
data class Headphones(
    val vendor: Channels.Vendor,
    val model: String,
    val route: Route,
    val driver: Driver,
)

/**
 * Which driver a bonded device gets. Two devices can share vendor, channel and
 * protocol and still need different tables (QC45 and QC35); see also `Channels`.
 */
object Registry {
    /**
     * From the advertisement alone. Null when the SDP record cannot settle it (a renamed
     * QC35 advertises only standard and shared UUIDs); then use [identifyBose].
     */
    fun fromAdvertisement(name: String, uuids: Set<String>): Headphones? {
        val d = Channels.detect(name, uuids)
        val n = name.lowercase()
        return when {
            d.vendor == Channels.Vendor.SONY -> {
                // A fresh driver per device: the Sony's sequence bit is per-connection state.
                Headphones(
                    d.vendor,
                    "Sony WH-1000XM4",
                    Route.Rfcomm(Channels.SONY),
                    Drivers.SonyXm4(),
                )
            }

            // Only the QC45 among the Bose models carries a unique marker.
            Channels.BOSE_MUSIC in uuids.map { it.lowercase() } -> {
                Headphones(d.vendor, "Bose QC45", Route.Rfcomm(Channels.SPP), Drivers.BoseQc45)
            }

            d.vendor == Channels.Vendor.BOSE && "qc35" in n -> {
                Headphones(d.vendor, "Bose QC35", Route.Rfcomm(Channels.SPP), Drivers.BoseQc35)
            }

            // Before the QC35 rule, by model: the Revolve is a speaker without ANC, and
            // `identifyBose` cannot tell it from a QC45 (both answer `01 06` "unsupported").
            d.vendor == Channels.Vendor.BOSE && "revolve" in n -> {
                Headphones(
                    d.vendor,
                    "Bose SoundLink Revolve",
                    Route.Rfcomm(Channels.SPP),
                    Drivers.BoseRevolve,
                )
            }

            // Its own driver: same service and name frame as the M2, different ANC protocol
            // in both directions ([Drivers.JblLivePro2]).
            d.vendor == Channels.Vendor.JBL && "live pro 2" in n -> {
                Headphones(
                    d.vendor,
                    "JBL LIVE PRO 2",
                    Route.Gatt(
                        Channels.BES_GATT_SERVICE,
                        Channels.BES_GATT_WRITE,
                        Channels.BES_GATT_NOTIFY,
                        advertises = "JBL LIVE PRO 2",
                    ),
                    Drivers.JblLivePro2,
                )
            }

            // Matched by model, not vendor: BES has factory reset at `aa 95`, so another JBL
            // model driven with the M2's frames would be an untested write.
            d.vendor == Channels.Vendor.JBL && "tour one m2" in n -> {
                Headphones(
                    d.vendor,
                    "JBL Tour One M2",
                    Route.Gatt(
                        Channels.BES_GATT_SERVICE,
                        Channels.BES_GATT_WRITE,
                        Channels.BES_GATT_NOTIFY,
                        advertises = "JBL TOUR",
                    ),
                    Drivers.JblBes,
                )
            }

            // Matched by model, not vendor: this protocol's id space includes a factory reset at
            // an unknown id, so another JLab model must not get these frames. A renamed JBuds is
            // therefore not driven (there is no JLab equivalent of [identifyBose]); undriven is
            // visible and fixable, mis-driven is not.
            d.vendor == Channels.Vendor.JLAB && "jbuds sport anc 4" in n -> {
                Headphones(
                    d.vendor,
                    "JLab JBuds Sport ANC 4",
                    Route.Rfcomm(Channels.SPP),
                    Drivers.JLabQcy,
                )
            }

            else -> {
                null
            }
        }
    }

    /**
     * Whether to list a bonded device: known from its record, or headphones on SPP that
     * [identifyBose] can ask. One rule, so the app and the tile list the same devices.
     */
    fun drivable(name: String, uuids: Set<String>, deviceClass: Int): Boolean =
        fromAdvertisement(name, uuids) != null ||
            (
                Wearable.couldBeHeadphones(
                    deviceClass,
                ) && Channels.SPP in uuids.map { it.lowercase() }
            )

    /**
     * Wakes a Bose BMAP session: a QC35 sometimes answers nothing (any block but `00`)
     * until a block-`00` read is sent. Sent unconditionally; it costs one read and the
     * QC45 answers it harmlessly (`00 01` gives the protocol version: QC45 `1.1.0`, QC35
     * `1.0.4`).
     *
     * The silence is a device state, not a property of a fresh socket: it persists across
     * sockets in one session, and appears after the headset has been powered off for a
     * while (20 min 51 s off was silent; about 20 s off was not). Any block-`00` read
     * clears it (`00 01` and `00 02` both work).
     */
    fun wakeBose(t: Transport) {
        t.exchange(BoseFrame.encode(0x00, 0x01, BoseOperator.GET))
    }

    /**
     * Tells a QC45 from a QC35 by asking `01 06`: the QC35's ANC function, unsupported on
     * the QC45. A read, so safe on worn headphones. Wakes the session first ([wakeBose]).
     * See [BoseIdentity] for the outcomes; the caller says "unidentified" rather than
     * guessing, since the two models disagree about what `01 06` means.
     */
    fun identifyBose(t: Transport): BoseIdentity {
        wakeBose(t)
        val r = t.exchange(BoseFrame.encode(0x01, 0x06, BoseOperator.GET))
        val operator = r.getOrNull(2) ?: return BoseIdentity.Silent(r.size)
        return when (BoseOperator.of(operator)) {
            // Error: the function is not on this model.
            BoseOperator.ERROR -> BoseIdentity.Known(Drivers.BoseQc45, "QC45")

            // Status: it answered with a value, so the function exists.
            BoseOperator.STATUS -> BoseIdentity.Known(Drivers.BoseQc35, "QC35")

            else -> BoseIdentity.Unexpected(r)
        }
    }
}

/**
 * What `01 06` produced: a known model, an unexpected reply, or silence. A silent
 * device and one that answers oddly are different facts; only the second is worth
 * probing again.
 */
sealed interface BoseIdentity {
    data class Known(
        val driver: Driver,
        val model: String,
    ) : BoseIdentity

    /** It replied, and the operator byte was neither Status nor Error. */
    data class Unexpected(
        val reply: ByteArray,
    ) : BoseIdentity

    /** Nothing came back; [bytes] is what arrived (0 when the read timed out empty). */
    data class Silent(
        val bytes: Int,
    ) : BoseIdentity
}
