package org.xinutec.volume

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Context
import org.xinutec.volume.protocol.BoseFrame
import org.xinutec.volume.protocol.BoseIdentity
import org.xinutec.volume.protocol.BoseSettingsDriver
import org.xinutec.volume.protocol.Channels
import org.xinutec.volume.protocol.Driver
import org.xinutec.volume.protocol.Headphones
import org.xinutec.volume.protocol.Registry
import org.xinutec.volume.protocol.Route
import org.xinutec.volume.protocol.Transport
import java.io.Closeable
import java.util.UUID

/** A channel to a device that stays open until closed. */
interface Link :
    Transport,
    Closeable

/** An open connection to a headphone, plus what it turned out to be. */
class Session(
    val headphones: Headphones,
    val transport: Link,
) : Closeable by transport

/** Why there is no session, as the owner should read it. The technical reason goes to the log. */
enum class NoLink(
    val say: String,
) {
    REFUSED("Could not connect. Is another app using them?"),
    NOT_NEARBY("Not found. Are they on, and out of their case?"),
    UNKNOWN("Not a model this app knows"),

    /** A property of the device, not of this attempt: nothing answers, and asking again will not help. */
    SILENT("Plays sound, but has no settings to reach"),
}

/**
 * From a bonded device to a driver on an open channel. All I/O; the decisions (which
 * driver, which route) are in `:protocol` and tested there.
 */
object Control {
    /**
     * Opens the conversation. A session whose opening failed is still returned: every
     * exchange says for itself whether it was answered.
     */
    private fun prepare(driver: Driver, t: Transport, onNote: (String) -> Unit) {
        runCatching { driver.prepare(t) }
            .onFailure { onNote("its opening exchange failed: ${it.message}") }
    }

    /**
     * Connects to [bonded] and returns a driven session, or null with a reason logged.
     *
     * @param resolveLe finds a GATT device's current LE address; injected so a caller can
     *   reuse a slow scan's result.
     */
    fun connect(
        context: Context,
        adapter: BluetoothAdapter,
        bonded: BluetoothDevice,
        name: String,
        uuids: Set<String>,
        resolveLe: (model: String, advertises: String) -> BluetoothDevice?,
        onNote: (String) -> Unit = {},
        onFail: (NoLink) -> Unit = {},
    ): Session? {
        val known = Registry.fromAdvertisement(name, uuids)
        if (known != null) return open(context, adapter, bonded, known, resolveLe, onNote, onFail)

        // Nothing in the record settles it. With SPP it may be a renamed Bose: ask with a read.
        if (Channels.SPP !in uuids.map { it.lowercase() }) {
            onNote("no known control channel on '$name'")
            onFail(NoLink.UNKNOWN)
            return null
        }
        onNote("'$name' is unidentified from its record — asking it")
        val t =
            RfcommTransport.open(adapter, bonded, UUID.fromString(Channels.SPP))
                ?: run {
                    onNote("SPP would not open")
                    onFail(NoLink.REFUSED)
                    return null
                }
        val identity = Registry.identifyBose(t)
        if (identity !is BoseIdentity.Known) {
            // Silence and an unexpected answer are different ([BoseIdentity]); only silence
            // means no control channel.
            onFail(if (identity is BoseIdentity.Silent) NoLink.SILENT else NoLink.UNKNOWN)
            onNote(
                when (identity) {
                    is BoseIdentity.Silent -> {
                        "SPP opened and it said nothing — nothing to drive over SPP"
                    }

                    is BoseIdentity.Unexpected -> {
                        "it answered 01 06 in neither shape — leaving it unidentified"
                    }

                    else -> {
                        "unidentified"
                    }
                },
            )
            t.close()
            return null
        }
        val driver = identity.driver
        // Only now is it known to be Bose, so only now can its terminator be set
        // (RfcommTransport.endsWith).
        t.endsWith(BoseFrame::terminates)
        val model = identity.model
        onNote("identified by read: Bose $model")
        prepare(driver, t, onNote)
        return Session(
            Headphones(
                Channels.Vendor.BOSE,
                "Bose $model",
                Route.Rfcomm(Channels.SPP),
                driver,
            ),
            t,
        )
    }

    private fun open(
        context: Context,
        adapter: BluetoothAdapter,
        bonded: BluetoothDevice,
        h: Headphones,
        resolveLe: (model: String, advertises: String) -> BluetoothDevice?,
        onNote: (String) -> Unit,
        onFail: (NoLink) -> Unit,
    ): Session? =
        when (val r = h.route) {
            is Route.Rfcomm -> {
                // The early-stop rule is Bose's, so only for drivers that speak Bose: the JLab uses
                // the same SPP UUID and has no operator byte to end on. Checked by protocol, not by
                // model, so every Bose model gets it (matching on `Drivers.BoseQc35` once left the
                // QC45 waiting out the timer on every exchange).
                val ends =
                    if (r.uuid.equals(Channels.SPP, ignoreCase = true) &&
                        h.driver is BoseSettingsDriver
                    ) {
                        BoseFrame::terminates
                    } else {
                        null
                    }
                val t =
                    RfcommTransport.open(
                        adapter,
                        bonded,
                        UUID.fromString(r.uuid),
                        finished = ends,
                    )
                if (t == null) {
                    onNote("${h.model}: ${r.uuid} would not open — is a vendor app holding it?")
                    onFail(NoLink.REFUSED)
                    null
                } else {
                    prepare(h.driver, t, onNote)
                    Session(h, t)
                }
            }

            is Route.Gatt -> {
                // Not the bonded BR/EDR device: this one is reached over LE at a rotating address,
                // so
                // connect through the scanner's own device object.
                val le = resolveLe(h.model, r.advertises)
                if (le == null) {
                    onNote("${h.model}: not advertising right now")
                    onFail(NoLink.NOT_NEARBY)
                    null
                } else {
                    val opened =
                        GattTransport.open(
                            context,
                            le,
                            UUID.fromString(r.service),
                            UUID.fromString(r.write),
                            UUID.fromString(r.notify),
                        )
                    when (opened) {
                        is GattStep.Failed -> {
                            onNote(
                                "${h.model}: GATT would not open at ${le.address} — ${opened.why}",
                            )
                            onFail(NoLink.REFUSED)
                            null
                        }

                        is GattStep.Done -> {
                            val t = opened.value
                            prepare(h.driver, t, onNote)
                            Session(h, t)
                        }
                    }
                }
            }
        }
}
