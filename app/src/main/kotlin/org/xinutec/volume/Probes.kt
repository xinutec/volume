package org.xinutec.volume

import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import org.xinutec.volume.protocol.Admission
import org.xinutec.volume.protocol.AncDriver
import org.xinutec.volume.protocol.AncMode
import org.xinutec.volume.protocol.AutoOff
import org.xinutec.volume.protocol.BoseBands
import org.xinutec.volume.protocol.BoseButton
import org.xinutec.volume.protocol.BoseEq
import org.xinutec.volume.protocol.ButtonWrite
import org.xinutec.volume.protocol.Channels
import org.xinutec.volume.protocol.Confirmation
import org.xinutec.volume.protocol.Drivers
import org.xinutec.volume.protocol.Frames
import org.xinutec.volume.protocol.Hazards
import org.xinutec.volume.protocol.Hex
import org.xinutec.volume.protocol.OutFrame
import org.xinutec.volume.protocol.SonyButton
import org.xinutec.volume.protocol.SonyDsee
import org.xinutec.volume.protocol.SonyEq
import org.xinutec.volume.protocol.SonyEqPresets
import org.xinutec.volume.protocol.SonyFrame
import org.xinutec.volume.protocol.SonyPauseOnRemoval
import org.xinutec.volume.protocol.SonySpeakToChat
import org.xinutec.volume.protocol.SonyTable
import org.xinutec.volume.protocol.SonyTouchPanel
import org.xinutec.volume.protocol.SoundQuality
import org.xinutec.volume.protocol.Sweep
import org.xinutec.volume.protocol.Transport
import org.xinutec.volume.protocol.set
import org.xinutec.volume.protocol.setEq
import org.xinutec.volume.protocol.setMultipoint
import java.util.UUID

/**
 * Everything the probe does, independent of the caller. Extracted from [MainActivity]
 * so [ProbeService] can run it: an Activity can be started without receiving the
 * intent (`am start` brings the task forward and `onNewIntent` never fires), while a
 * Service gets `onStartCommand` for every start. [emit] is the only difference
 * between callers.
 *
 * Hearing safety: this sends whatever it is given. Probe with reads, never use a
 * volume command as the round-trip test, and restore any level touched in the same
 * step.
 */
class Probes(
    private val context: Context,
    private val emit: (String) -> Unit,
) {
    fun dispatch(op: String, intent: Intent?) {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null) {
            emit("no Bluetooth adapter")
            return
        }
        if (!adapter.isEnabled) {
            emit("Bluetooth is OFF — nothing to probe")
            return
        }
        when (op) {
            "list" -> {
                list(adapter)
            }

            "send" -> {
                send(adapter, intent ?: return)
            }

            "sweep" -> {
                sweep(adapter, intent ?: return)
            }

            "seq" -> {
                seq(adapter, intent ?: return)
            }

            "gatt" -> {
                gatt(adapter, intent ?: return)
            }

            "scan" -> {
                scan(adapter, intent)
            }

            "gattmap" -> {
                gattmap(adapter, intent ?: return)
            }

            "anc" -> {
                anc(adapter, intent ?: return)
            }

            "settings" -> {
                settings(adapter, intent ?: return)
            }

            else -> {
                emit(
                    "unknown op '$op' — list, scan, send, sweep, seq, gatt, gattmap, " +
                        "anc, settings",
                )
            }
        }
    }

    /**
     * What the bonded device at [mac] speaks, or null. Not from the UUID: SPP carries Bose
     * and the JLab ([Channels.detect] answers `NONE` when it cannot tell). Null on any
     * failure, including missing permission, since it feeds a check that must only fire
     * on evidence.
     */
    private fun protocolOf(
        adapter: android.bluetooth.BluetoothAdapter,
        mac: String,
    ): Channels.Protocol? =
        try {
            adapter.bondedDevices
                ?.firstOrNull { it.address.equals(mac, ignoreCase = true) }
                ?.let { d ->
                    Channels
                        .detect(
                            d.name.orEmpty(),
                            d.uuids
                                ?.map { it.uuid.toString() }
                                .orEmpty()
                                .toSet(),
                        ).protocol
                }
        } catch (e: SecurityException) {
            emit("  (protocol unknown: ${e.message})")
            null
        }

    private fun list(adapter: android.bluetooth.BluetoothAdapter) {
        val bonded =
            try {
                adapter.bondedDevices
            } catch (e: SecurityException) {
                emit("BLUETOOTH_CONNECT not granted: ${e.message}")
                return
            }
        emit("${bonded.size} bonded devices")
        bonded.sortedBy { it.name ?: it.address }.forEach { d ->
            val uuids = d.uuids?.map { it.uuid.toString() }.orEmpty()
            val detected = Channels.detect(d.name.orEmpty(), uuids.toSet())
            emit("")
            emit("${d.name ?: "(unnamed)"}  ${d.address}")
            emit("  detected: $detected")
            uuids.forEach { emit("    $it${Channels.annotate(it)}") }
        }
    }

    private fun send(adapter: android.bluetooth.BluetoothAdapter, intent: Intent) {
        val mac = intent.getStringExtra("mac")
        val uuid = intent.getStringExtra("uuid")
        if (mac == null || uuid == null) {
            emit("send needs --es mac and --es uuid")
            return
        }
        val raw = intent.getBooleanExtra("raw", false)
        val payload = Hex.parse(intent.getStringExtra("payload") ?: "")
        val type = Hex.parse(intent.getStringExtra("type") ?: "0c").first()
        val seq = Hex.parse(intent.getStringExtra("seq") ?: "00").first()
        val totalMs = intent.getIntExtra("wait", 3000).toLong()
        val quietMs = intent.getIntExtra("quiet", 600).toLong()

        // Checked here, before the frame is built or the socket opened. The protocol is
        // resolved from the device here (SPP carries BMAP and the JLab's framing;
        // `Hazards.boseLength`), so a caller going straight to the service cannot skip it.
        // Null when nothing is bonded at that address.
        val protocol = protocolOf(adapter, mac)
        val table = SonyFrame.tableOf(type)
        val admitted = admitted(uuid, payload, table, intent, protocol) ?: return
        if (dryRun(uuid, listOf(payload), table, intent)) return

        // The check judged the payload; this frames that same payload.
        val wire = if (raw) admitted else SonyFrame.encode(type, seq, payload)

        emit("→ ${if (raw) "raw" else "sony type=%02x seq=%02x".format(type, seq)} to $mac")
        emit("  uuid    $uuid")
        emit("  payload ${Hex.format(payload)}")
        emit("  wire    ${Hex.format(wire.bytes)}")

        val device = adapter.getRemoteDevice(mac)
        val r = Probe.exchange(adapter, device, UUID.fromString(uuid), wire, totalMs, quietMs)

        emit("")
        if (r.error != null) {
            emit("✗ no exchange — ${r.error}")
            emit("  if it says 'socket might closed', the vendor app probably holds")
            emit("  the channel: adb shell am force-stop <vendor package>")
            return
        }
        emit("✓ connected (${if (r.secure) "secure" else "insecure"} socket)")
        if (r.received.isEmpty()) {
            emit("← nothing in ${totalMs}ms — channel open, command not answered")
            return
        }
        emit("← ${r.received.size} bytes")
        emit("  ${Hex.format(r.received)}")
        if (!raw) {
            val frames = SonyFrame.decodeAll(r.received)
            if (frames.isEmpty()) {
                // The framing is confirmed (docs/sony-settings.md); this means a partial read or a
                // silent device.
                emit("  (no complete Sony frame — truncated, or nothing was sent)")
            } else {
                frames.forEach { emit("  $it") }
            }
        }
    }

    /**
     * The payload as a sendable frame, or null when refused. The only caller of
     * [Hazards.admit]; [Transport] accepts nothing else, so the check is the send's input.
     * Refusal is the default and `force` is per call. Prints the reason with the bytes so
     * it can be checked against the docs.
     */
    private fun admitted(
        uuid: String?,
        payload: ByteArray,
        table: SonyTable,
        intent: Intent,
        protocol: Channels.Protocol? = null,
    ): OutFrame? {
        // Printed for every send, before the verdict: the sentence makes a wrong frame
        // visible while it can still be stopped.
        emit("  means: ${Frames.describe(uuid, payload, table)}")
        return when (
            val a =
                Hazards.admit(
                    uuid,
                    payload,
                    table,
                    protocol,
                    intent.getBooleanExtra("force", false),
                )
        ) {
            is Admission.Admitted -> {
                a.overrode?.let {
                    emit("⚠ FORCED past a refusal: ${it.what}")
                    emit("  ${it.why}")
                }
                a.frame
            }

            is Admission.Refused -> {
                emit("⛔ REFUSED ${Hex.format(payload)}")
                emit("  ${a.refusal.what}")
                emit("  ${a.refusal.why}")
                emit("  nothing was sent. --ez force true sends it anyway.")
                null
            }
        }
    }

    /**
     * Every packet of a run, checked before any is sent: `seq` runs can be transactions
     * (an operator-`05` Start, then the change), and sending an allowed prefix would leave
     * one half done. Judged on the payloads, as [send] does.
     */
    private fun admittedAll(
        uuid: String?,
        packets: List<ByteArray>,
        table: SonyTable,
        intent: Intent,
        protocol: Channels.Protocol? = null,
    ): List<OutFrame>? {
        val frames =
            packets.mapIndexedNotNull { n, p ->
                emit("  [${n + 1}/${packets.size}]")
                admitted(uuid, p, table, intent, protocol)
            }
        if (frames.size < packets.size) {
            emit("⛔ nothing was sent — the whole run is refused, not just the packet.")
            return null
        }
        return frames
    }

    /**
     * Whether this run stops as a dry run. Dry run is the default; `--apply` sends, so a
     * forgotten flag is the safe outcome. Reads are exempt ([Frames.reads] answers false
     * for anything it cannot place). All or nothing across a run, as [admittedAll].
     */
    private fun dryRun(
        uuid: String?,
        packets: List<ByteArray>,
        table: SonyTable,
        intent: Intent,
    ): Boolean {
        if (intent.getBooleanExtra("apply", false)) return false
        val writes = packets.filterNot { Frames.reads(uuid, it) }
        if (writes.isEmpty()) return false
        emit("")
        emit("◻ DRY RUN — nothing was sent. ${writes.size} of ${packets.size} packet(s) are")
        emit("  not recognised as reads:")
        writes.forEach { emit("    ${Hex.format(it)} — ${Frames.describe(uuid, it, table)}") }
        emit("  --ez apply true sends them. (probe.sh: --apply)")
        return true
    }

    /**
     * Walks a protocol's read surface and prints only what answered, plus a count of the silent.
     */
    private fun sweep(adapter: android.bluetooth.BluetoothAdapter, intent: Intent) {
        val mac = intent.getStringExtra("mac")
        val uuid = intent.getStringExtra("uuid")
        val proto =
            when (intent.getStringExtra("proto")?.lowercase()) {
                "bose" -> Channels.Protocol.BOSE
                "fastpair" -> Channels.Protocol.FAST_PAIR
                else -> null
            }
        if (mac == null || uuid == null || proto == null) {
            emit("sweep needs --es mac, --es uuid and --es proto (bose|fastpair)")
            return
        }
        val blocks = Sweep.range(intent.getStringExtra("blocks") ?: "00-12")
        val fns = Sweep.range(intent.getStringExtra("fns") ?: "00-0f")
        val packets = Sweep.packets(proto, blocks, fns)

        emit("sweep $proto on $mac — ${packets.size} GET packets")
        emit("  blocks ${"%02x".format(blocks.first)}-${"%02x".format(blocks.last)}")
        emit("  fns    ${"%02x".format(fns.first)}-${"%02x".format(fns.last)}")

        var answered = 0
        var silent = 0
        var dropped = 0
        val err =
            Probe.exchangeAll(
                adapter,
                adapter.getRemoteDevice(mac),
                UUID.fromString(uuid),
                packets,
                intent.getIntExtra("per", 400).toLong(),
                intent.getIntExtra("quiet", 150).toLong(),
                intent.getBooleanExtra("reconnect", false),
            ) { sent, got, killedLink ->
                when {
                    killedLink -> {
                        dropped++
                        emit("  ${Hex.format(sent)}  ->  DROPPED THE LINK")
                    }

                    got.isEmpty() -> {
                        silent++
                    }

                    else -> {
                        answered++
                        emit("  ${Hex.format(sent)}  ->  ${Hex.format(got)}")
                    }
                }
            }
        if (err != null) {
            emit("✗ sweep failed — $err")
            return
        }
        emit("done: $answered answered, $silent silent, $dropped killed the link")
    }

    /**
     * Sends a list of packets down one socket, in order: the write tool, for transactions
     * (a Bose Start then the change) that [send]'s one packet per socket cannot do.
     *
     * ```
     * --es packets 1f010500,1f0602270200...,01050100
     * ```
     */
    private fun seq(adapter: android.bluetooth.BluetoothAdapter, intent: Intent) {
        val mac = intent.getStringExtra("mac")
        val uuid = intent.getStringExtra("uuid")
        val spec = intent.getStringExtra("packets")
        if (mac == null || uuid == null || spec == null) {
            emit("seq needs --es mac, --es uuid and --es packets (comma-separated hex)")
            return
        }
        val raw = spec.split(",").filter { it.isNotBlank() }.map { Hex.parse(it.trim()) }
        // Sony needs a session: its PARAM reads answer only when its DATA frames are acked.
        // `--ez sony true` frames each payload and acks what comes back.
        val sony = intent.getBooleanExtra("sony", false)
        // Table 2 (see the frame-type note below); read-only ops for now. The adb boolean
        // becomes a [SonyTable] here.
        val sonyType =
            if (intent.getBooleanExtra("table2", false)) {
                SonyFrame.TYPE_DATA_MDR_NO2
            } else {
                SonyFrame.TYPE_DATA_MDR
            }
        val table = SonyFrame.tableOf(sonyType)
        val acksFor: (ByteArray) -> List<OutFrame> =
            if (!sony) {
                { emptyList() }
            } else {
                { got ->
                    // Ack every DATA frame the device sent (not its acks): it expects one per
                    // frame.
                    SonyFrame
                        .decodeAll(got)
                        .filter { it.type == sonyType }
                        .map { f ->
                            SonyFrame.encode(
                                SonyFrame.TYPE_ACK,
                                (f.seq.toInt() xor 1).toByte(),
                                ByteArray(0),
                            )
                        }
                }
            }
        val how = if (sony) " (sony framed, acked)" else ""
        emit("seq: ${raw.size} packets on one socket to $mac$how")
        // Checked like `send`: `seq` is the write tool.
        val admittedRaw = admittedAll(uuid, raw, table, intent, protocolOf(adapter, mac)) ?: return
        if (dryRun(uuid, raw, table, intent)) return
        val packets =
            if (sony) {
                // The frame type selects the command table: `0c` DATA_MDR is table 1, `0e`
                // DATA_MDR_NO2 table 2, and the ranges overlap (`48` is VPT on one, voice guidance
                // on
                // the other). Default `0c`, which every tested frame used. These are the payloads
                // the check judged.
                raw.mapIndexed { n, p -> SonyFrame.encode(sonyType, (n % 2).toByte(), p) }
            } else {
                admittedRaw
            }
        var i = 0
        val err =
            Probe.exchangeAll(
                adapter,
                adapter.getRemoteDevice(mac),
                UUID.fromString(uuid),
                packets,
                intent.getIntExtra("per", 900).toLong(),
                intent.getIntExtra("quiet", 350).toLong(),
                intent.getBooleanExtra("reconnect", false),
                acksFor,
            ) { sent, got, _ ->
                i++
                emit("  [$i] → ${Hex.format(sent)}")
                emit("      ← ${if (got.isEmpty()) "(nothing)" else Hex.format(got)}")
                if (sony) {
                    SonyFrame.decodeAll(got).forEach { emit("        $it") }
                }
            }
        if (err != null) emit("✗ seq failed — $err") else emit("done")
    }

    /** What is advertising now, and under which address. */
    private fun scan(adapter: android.bluetooth.BluetoothAdapter, intent: Intent?) {
        val ms = intent?.getIntExtra("ms", 8000)?.toLong() ?: 8000L
        emit("scanning ${ms}ms…")
        val (seen, err) = Scan.run(adapter, ms)
        if (err != null) emit("⚠ $err")
        emit("${seen.size} advertisers")
        seen.forEach { emit("  $it") }
    }

    /**
     * The real stack end to end: resolve a bonded device to a driver, open its channel,
     * read the mode, optionally set one.
     *
     * ```
     * --es op anc --es device "JBL"            read
     * --es op anc --es device "JBL" --es mode ambient
     * ```
     */
    private fun anc(adapter: android.bluetooth.BluetoothAdapter, intent: Intent) {
        withSession(adapter, intent, "anc") {
            val anc = it.headphones.driver as? AncDriver
            if (anc == null) {
                emit("  ${it.headphones.model} has no noise cancelling")
                return@withSession
            }
            val before = anc.read(it.transport)
            emit("  mode: ${before ?: "(no answer)"}")

            val mode = intent.getStringExtra("mode") ?: return@withSession
            val target =
                AncMode.entries.firstOrNull { m -> m.name.equals(mode, ignoreCase = true) }
            if (target == null) {
                emit("  ✗ '$mode' is not one of ${AncMode.entries}")
                return@withSession
            }
            if (target !in anc.modes) {
                emit("  ✗ ${it.headphones.model} has no $target, only ${anc.modes}")
                return@withSession
            }
            emit("  → $target")
            report(anc.set(it.transport, target))
        }
    }

    /** Resolves `--es device` to an open session and passes it to [body]. */
    private fun withSession(
        adapter: android.bluetooth.BluetoothAdapter,
        intent: Intent,
        op: String,
        body: (Session) -> Unit,
    ) {
        val want = intent.getStringExtra("device")
        if (want == null) {
            emit("$op needs --es device (a bonded name substring)")
            return
        }
        val bonded =
            try {
                adapter.bondedDevices.firstOrNull {
                    it.name?.contains(want, ignoreCase = true) == true
                }
            } catch (e: SecurityException) {
                emit("BLUETOOTH_CONNECT not granted: ${e.message}")
                return
            }
        if (bonded == null) {
            emit("no bonded device matching '$want'")
            return
        }
        val uuids =
            bonded.uuids
                ?.map { it.uuid.toString() }
                ?.toSet()
                .orEmpty()
        emit("${bonded.name} ${bonded.address}")

        val session =
            // Named, not trailing: a trailing lambda would bind to the last parameter.
            Control.connect(
                context,
                adapter,
                bonded,
                bonded.name.orEmpty(),
                uuids,
                resolveLe = { model, advertises ->
                    emit("  scanning for $model over LE…")
                    Scan.find(adapter, advertises, 25000)?.device
                },
                onNote = { emit("  $it") },
            ) ?: return
        session.use {
            emit("  ${it.headphones.model} via ${it.headphones.route}")
            body(it)
        }
    }

    /** One line per outcome, so a write's evidence is always printed. */
    private fun report(c: Confirmation<Any>) =
        when (c) {
            is Confirmation.Confirmed -> emit("  ✓ confirmed by read-back")
            is Confirmation.Contradicted -> emit("  ✗ it reads back as ${c.actual}")
            is Confirmation.Unverifiable -> emit("  ⚠ sent; this device cannot confirm it")
        }

    /**
     * Everything decoded beyond ANC, to test drivers on real hardware. Reads only unless a
     * write argument is given.
     *
     * ```
     * --es op settings --es device "XM4"                     read everything
     * --es op settings --es device "XM4" --es eq a1          Sony: a preset id, hex
     * --es op settings --es device "XM4" --es autooff never  never | when_removed
     * --es op settings --es device "XM4" --es multipoint on
     * --es op settings --es device "XM4" --es dsee on      DSEE Extreme
     * --es op settings --es device "XM4" --es pause off    pause when removed
     * --es op settings --es device "XM4" --es chat on      Speak-to-Chat
     * --es op settings --es device "XM4" --es voice on     Focus on Voice ambient only
     * --es op settings --es device "Bose" --es eq 8,0,0      Bose: bass,mid,treble dB
     * --es op settings --es device "Bose" --es button spotify
     * ```
     */
    private fun settings(adapter: android.bluetooth.BluetoothAdapter, intent: Intent) {
        withSession(adapter, intent, "settings") { session ->
            val t = session.transport
            when (val d = session.headphones.driver) {
                is Drivers.SonyXm4 -> {
                    sonySettings(d, t, intent)
                }

                Drivers.BoseQc45 -> {
                    boseSettings(t, intent)
                }

                else -> {
                    emit("  ${session.headphones.model} has no settings decoded beyond ANC")
                }
            }
        }
    }

    private fun sonySettings(d: Drivers.SonyXm4, t: Transport, intent: Intent) {
        emit("  eq:         ${d.readEq(t) ?: "(no answer)"}")
        emit("  bands:      ${d.bands(t).ifEmpty { "(no answer)" }}")
        emit(
            "  presets:    " +
                d
                    .readEqPresets(t)
                    .joinToString { id ->
                        "%02x=%s".format(id, SonyEqPresets.name(id) ?: "?")
                    }.ifEmpty { "(no answer)" },
        )
        emit("  auto-off:   ${d.readAutoOff(t) ?: "(no answer)"}")
        emit("  multipoint: ${d.readMultipoint(t) ?: "(no answer)"}")
        emit("  quality:    ${d.readSoundQuality(t) ?: "(no answer)"}")
        emit("  button:     ${d.readButton(t) ?: "(unexercised code, or no answer)"}")
        emit("  dsee:       ${d.readSwitch(t, SonyDsee) ?: "(no answer)"}")
        emit("  pause:      ${d.readSwitch(t, SonyPauseOnRemoval) ?: "(no answer)"}")
        emit("  chat:       ${d.readSwitch(t, SonySpeakToChat) ?: "(no answer)"}")
        emit("  touch:      ${d.readSwitch(t, SonyTouchPanel) ?: "(no answer)"}")
        emit("  chat detail:${d.readChatDetail(t)?.let { " $it" } ?: " (no answer)"}")
        emit("  voice:      ${d.readFocusOnVoice(t) ?: "(no answer)"}")

        intent.getStringExtra("eq")?.let { arg ->
            val preset = arg.toIntOrNull(16)
            if (preset == null) {
                emit("  ✗ eq wants a preset id in hex, e.g. a1 — not '$arg'")
            } else {
                emit("  → preset ${arg.lowercase()}")
                report(d.setEq(t, preset))
            }
        }
        intent.getStringExtra("eqlevels")?.let { arg ->
            val want = arg.split(",").map { it.trim().toIntOrNull() }
            val levels = want.filterNotNull()
            when {
                levels.size != want.size -> {
                    emit("  ✗ eqlevels wants dB per band, e.g. 3,0,0,2,4,6 — not '$arg'")
                }

                levels.any { it !in SonyEq.RANGE } -> {
                    // The bound is the app's axis, not the device's; say so.
                    emit("  ✗ outside the vendor app's own scale ${SonyEq.RANGE}; not sent")
                }

                else -> {
                    emit("  → levels $levels")
                    report(d.setEqLevels(t, levels))
                }
            }
        }
        intent.getStringExtra("autooff")?.let { arg ->
            val mode = AutoOff.entries.firstOrNull { it.name.equals(arg, ignoreCase = true) }
            if (mode == null) {
                emit("  ✗ '$arg' is not one of ${AutoOff.entries}")
            } else {
                emit("  → $mode")
                report(d.setAutoOff(t, mode))
            }
        }
        intent.getStringExtra("multipoint")?.let { arg ->
            val on = onOff(arg) ?: return@let emit("  ✗ multipoint wants on|off, not '$arg'")
            emit("  → multipoint $arg")
            report(d.setMultipoint(t, on))
        }
        // Reversible owner settings; put back what was there.
        val switches =
            listOf(
                "dsee" to SonyDsee,
                "pause" to SonyPauseOnRemoval,
                "chat" to SonySpeakToChat,
                "touch" to SonyTouchPanel,
            )
        for ((key, switch) in switches) {
            intent.getStringExtra(key)?.let { arg ->
                val on = onOff(arg) ?: return@let emit("  ✗ $key wants on|off, not '$arg'")
                emit("  → $key $arg")
                report(d.setSwitch(t, switch, on))
            }
        }
        // Ambient mode only (see setFocusOnVoice); in ANC this reports the current value.
        intent.getStringExtra("voice")?.let { arg ->
            val on = onOff(arg) ?: return@let emit("  ✗ voice wants on|off, not '$arg'")
            emit("  → focus on voice $arg")
            report(d.setFocusOnVoice(t, on))
        }
        intent.getStringExtra("quality")?.let { arg ->
            val mode = SoundQuality.entries.firstOrNull { it.name.equals(arg, ignoreCase = true) }
            if (mode == null) {
                emit("  ✗ '$arg' is not one of ${SoundQuality.entries}")
            } else {
                emit("  → $mode (this renegotiates the codec; the link drops and returns)")
                report(d.setSoundQuality(t, mode))
            }
        }
        intent.getStringExtra("button")?.let { arg ->
            val action =
                SonyButton.Action.entries.firstOrNull { it.name.equals(arg, ignoreCase = true) }
            if (action == null) {
                emit("  ✗ '$arg' is not one of ${SonyButton.Action.entries}")
                return@let
            }
            // The device asks the owner; the probe answers for them, acceptable only because
            // someone is deliberately driving their own headphones from a terminal.
            emit("  → $action (subscribing to alerts first)")
            when (d.beginButtonWrite(t, action)) {
                ButtonWrite.Asks -> {
                    emit("  ← the device asks about disconnecting; answering yes")
                    // This drops the link on purpose; the read below reopens.
                    d.answerButtonAlert(t, true)
                }

                ButtonWrite.Unchanged -> {
                    emit("  ← no alert — nothing changed")
                }
            }
            val after = runCatching { d.readButton(t) }.getOrNull()
            when (after) {
                null -> emit("  ⚠ link went with the commit — re-run `settings` to see it")
                action -> emit("  ✓ confirmed")
                else -> emit("  ✗ it reads back as $after")
            }
        }
    }

    private fun boseSettings(t: Transport, intent: Intent) {
        val d = Drivers.BoseQc45
        emit("  eq:         ${d.readEq(t) ?: "(no answer)"}")
        emit("  multipoint: ${d.readMultipoint(t) ?: "(no answer)"}")
        emit("  button:     ${d.readButton(t) ?: "(unexercised code, or no answer)"}")

        intent.getStringExtra("eq")?.let { arg ->
            val n = arg.split(",").mapNotNull { it.trim().toIntOrNull() }
            if (n.size != 3) {
                emit("  ✗ eq wants bass,mid,treble in dB, e.g. 8,0,0 — not '$arg'")
                return@let
            }
            val want = BoseBands(bass = n[0], mid = n[1], treble = n[2])
            if (n.any { it !in BoseEq.RANGE }) {
                // The range is inferred, so say this is our limit, not the device's.
                emit("  ✗ $want is outside the INFERRED range ${BoseEq.RANGE}; not sent")
                return@let
            }
            emit("  → $want")
            report(d.setTone(t, want))
        }
        intent.getStringExtra("multipoint")?.let { arg ->
            val on = onOff(arg) ?: return@let emit("  ✗ multipoint wants on|off, not '$arg'")
            emit("  → multipoint $arg")
            report(d.setMultipoint(t, on))
        }
        intent.getStringExtra("button")?.let { arg ->
            val action =
                BoseButton.Action.entries.firstOrNull { it.name.equals(arg, ignoreCase = true) }
            if (action == null) {
                emit("  ✗ '$arg' is not one of ${BoseButton.Action.entries}")
                return@let
            }
            emit("  → $action")
            report(d.setButton(t, action))
        }
    }

    private fun onOff(arg: String): Boolean? =
        when (arg.lowercase()) {
            "on", "true", "1" -> true
            "off", "false", "0" -> false
            else -> null
        }

    /** Every GATT service and characteristic a device offers, with properties. */
    private fun gattmap(adapter: android.bluetooth.BluetoothAdapter, intent: Intent) {
        val name =
            intent.getStringExtra("name") ?: run {
                emit("gattmap needs --es name")
                return
            }
        emit("resolving '$name' by LE scan…")
        val seen = Scan.find(adapter, name, intent.getIntExtra("scan", 25000).toLong())
        if (seen?.device == null) {
            emit("✗ nothing advertising anything containing '$name'")
            return
        }
        emit("  $seen")
        val (lines, err) =
            Gatt.map(
                context,
                seen.device,
                intent.getIntExtra("connect", 20000).toLong(),
            )
        lines.forEach { emit("  $it") }
        if (err != null) emit("✗ $err")
    }

    /**
     * The GATT counterpart of [seq]: one LE connection, several writes, in order. Defaults
     * to the BES command service; `--es service/write/notify` override.
     *
     * ```
     * --es name "JBL TOUR" --es packets aa910111
     * ```
     *
     * Prefer `--es name` to `--es mac`: the address rotates, and a stale one fails slowly
     * and misleadingly.
     */
    private fun gatt(adapter: android.bluetooth.BluetoothAdapter, intent: Intent) {
        val spec = intent.getStringExtra("packets")
        val name = intent.getStringExtra("name")
        val mac = intent.getStringExtra("mac")
        if (spec == null || (name == null && mac == null)) {
            emit("gatt needs --es packets, and --es name (preferred) or --es mac")
            return
        }
        val device =
            if (name != null) {
                emit("resolving '$name' by LE scan…")
                // 25 s: these devices advertise in bursts and rotate address between them. The
                // scan stops on the first match, so a long window costs nothing when present.
                val seen = Scan.find(adapter, name, intent.getIntExtra("scan", 25000).toLong())
                if (seen?.device == null) {
                    emit("✗ nothing advertising anything containing '$name'")
                    return
                }
                emit("  $seen")
                seen.device
            } else {
                adapter.getRemoteDevice(mac)
            }
        val service = intent.getStringExtra("service") ?: Channels.BES_GATT_SERVICE
        val write = intent.getStringExtra("write") ?: Channels.BES_GATT_WRITE
        val notify = intent.getStringExtra("notify") ?: Channels.BES_GATT_NOTIFY
        val packets = spec.split(",").filter { it.isNotBlank() }.map { Hex.parse(it.trim()) }

        emit("gatt: ${packets.size} writes to ${device.address}")
        emit("  service $service")
        // Checked here: the JBL is driven over GATT, where `aa 95` (factory reset) would be
        // typed. A null uuid falls to the BES rules.
        val admittedPackets =
            admittedAll(null, packets, SonyTable.TABLE_1, intent = intent) ?: return
        if (dryRun(null, packets, SonyTable.TABLE_1, intent = intent)) return
        var i = 0
        val err =
            Gatt.exchange(
                context,
                device,
                UUID.fromString(service),
                UUID.fromString(write),
                UUID.fromString(notify),
                admittedPackets,
                intent.getIntExtra("per", 1500).toLong(),
                intent.getIntExtra("quiet", 500).toLong(),
                // Direct by default (see Gatt.exchange): an accept-list connect cannot catch a
                // rotating address. `--ez auto true` for a fixed address that may not be
                // advertising.
                intent.getBooleanExtra("auto", false),
                intent.getIntExtra("connect", 20000).toLong(),
            ) { r ->
                i++
                emit("  [$i] → ${Hex.format(r.sent)}")
                emit("      ← ${if (r.received.isEmpty()) "(nothing)" else Hex.format(r.received)}")
                r.error?.let { emit("      ⚠ $it") }
            }
        if (err != null) emit("✗ gatt failed — $err") else emit("done")
    }
}
