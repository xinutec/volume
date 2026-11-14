package org.xinutec.volume.protocol

import org.json.JSONArray
import org.json.JSONObject

/** One HTTP exchange with the Mac, reduced to what any decision here needs. */
data class ThothReply(
    val status: Int,
    val body: String,
)

/**
 * The socket, supplied by `:app`. Here so every request and reply can be tested on a
 * JVM with a fake returning captured bodies.
 */
interface ThothTransport {
    /**
     * @param body the request entity for a POST, or null for a GET.
     * @throws java.io.IOException when the host could not be reached at all (being told
     *   no is [ThothRefused]).
     */
    fun send(method: String, path: String, body: String?): ThothReply
}

/**
 * The Mac answered no. [reason] is the server's own words, to be shown (now: a
 * malformed body or an unknown cabinet).
 */
class ThothRefused(
    val status: Int,
    val reason: String,
) : RuntimeException(reason)

/** A change to the pair. Every field optional; null means leave it. */
data class PairPatch(
    val left: String? = null,
    val right: String? = null,
    val stereo: Boolean? = null,
    val balance: Double? = null,
    val volume: Double? = null,
) {
    val empty: Boolean
        get() = left == null && right == null && stereo == null && balance == null && volume == null

    /**
     * Folds a later change into this one, later wins per field: a drag produces a change
     * per frame, and only the last value of each field should be sent.
     */
    fun and(next: PairPatch) =
        PairPatch(
            left = next.left ?: left,
            right = next.right ?: right,
            stereo = next.stereo ?: stereo,
            balance = next.balance ?: balance,
            volume = next.volume ?: volume,
        )
}

/**
 * Every byte to and from the Mac. A reply that does not parse throws: no field is
 * defaulted, since a slider seeded with an invented value would move the speakers on
 * first touch. The controller turns the throw into [ThothReach.AWAY].
 *
 * `ceiling` is ignored: the server no longer sends it.
 */
object ThothWire {
    fun pair(json: String): ThothPair {
        val o = JSONObject(json)
        return ThothPair(
            left = o.uidOrNull("left"),
            right = o.uidOrNull("right"),
            stereo = o.getBoolean("stereo"),
            balance = o.getDouble("balance"),
            volume = o.getDouble("volume"),
            active = o.getBoolean("active"),
        )
    }

    fun devices(json: String): List<ThothDevice> =
        each(JSONObject(json).getJSONArray("devices")) {
            ThothDevice(
                name = it.getString("name"),
                uid = it.getString("uid"),
                aggregate = it.getBoolean("aggregate"),
            )
        }

    fun input(json: String): ThothInput {
        val o = JSONObject(json)
        return ThothInput(
            devices =
                each(o.getJSONArray("devices")) {
                    ThothInputDevice(name = it.getString("name"), uid = it.getString("uid"))
                },
            current = o.uidOrNull("current"),
            pinned = o.uidOrNull("pinned"),
        )
    }

    fun cabinets(json: String): List<ThothCabinet> =
        each(JSONObject(json).getJSONArray("cabinets")) { cabinet(it) }

    fun cabinet(json: String): ThothCabinet = cabinet(JSONObject(json))

    /**
     * `raw` and `steps` are read via [JSONObject.has]: `optInt`'s absent value 0 is also a
     * real reading.
     */
    private fun cabinet(o: JSONObject) =
        ThothCabinet(
            host = o.getString("host"),
            status = CabinetStatus.of(o.getString("status")),
            volume = if (o.has("volume")) o.getDouble("volume") else null,
            raw = if (o.has("raw")) o.getInt("raw") else null,
            steps = if (o.has("ceiling")) o.getInt("ceiling") else null,
        )

    /** The body of a pair change; absent fields are left out, not null. */
    fun body(patch: PairPatch): String {
        val o = JSONObject()
        patch.left?.let { o.put("left", it) }
        patch.right?.let { o.put("right", it) }
        patch.stereo?.let { o.put("stereo", it) }
        patch.balance?.let { o.put("balance", it) }
        patch.volume?.let { o.put("volume", it) }
        return o.toString()
    }

    /** The body of an input pick or pin; `""` clears a pin. */
    fun uid(uid: String): String = JSONObject().put("uid", uid).toString()

    fun picade(host: String, volume: Double): String =
        JSONObject().put("host", host).put("volume", volume).toString()

    /** thoth says "none" with `""` or by omitting the key. */
    private fun JSONObject.uidOrNull(key: String): String? = optString(key, "").ifEmpty { null }

    private fun <T> each(a: JSONArray, one: (JSONObject) -> T): List<T> =
        (0 until a.length()).map { one(a.getJSONObject(it)) }
}

/**
 * The Mac's audio, as calls: a path and body in, a parsed reply out, a non-2xx as
 * [ThothRefused]. Decisions are in `Thoth.kt`; blocking is the caller's.
 */
class ThothClient(
    private val io: ThothTransport,
) {
    fun pair(): ThothPair = ThothWire.pair(get("/api/pair"))

    fun devices(): List<ThothDevice> = ThothWire.devices(get("/api/devices"))

    fun input(): ThothInput = ThothWire.input(get("/api/input"))

    fun cabinets(): List<ThothCabinet> = ThothWire.cabinets(get("/api/picades"))

    fun setPair(patch: PairPatch): ThothPair =
        ThothWire.pair(post("/api/pair", ThothWire.body(patch)))

    fun recalibrate(): ThothPair = ThothWire.pair(post("/api/pair/recalibrate", "{}"))

    /** Switches the default input now, keeping any pin. */
    fun setInput(uid: String): ThothInput = ThothWire.input(post("/api/input", ThothWire.uid(uid)))

    /** Moves the pin, or clears it with null (`""` on the wire). */
    fun setInputPin(uid: String?): ThothInput =
        ThothWire.input(post("/api/input/pin", ThothWire.uid(uid ?: "")))

    fun setCabinet(host: String, volume: Double): ThothCabinet =
        ThothWire.cabinet(post("/api/picades", ThothWire.picade(host, volume)))

    private fun get(path: String) = ok(io.send("GET", path, null))

    private fun post(path: String, body: String) = ok(io.send("POST", path, body))

    private fun ok(r: ThothReply): String {
        if (r.status !in 200..299) {
            throw ThothRefused(r.status, r.body.trim().ifEmpty { "HTTP ${r.status}" })
        }
        return r.body
    }
}

/**
 * A typed host as an origin. Accepts what people type: `http://host:8089/` and `host`
 * reach the same place; the port defaults to [THOTH_PORT].
 */
fun thothOrigin(host: String): String {
    var h =
        host
            .trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .trimEnd('/')
    if (h.isEmpty()) h = THOTH_DEFAULT_HOST
    if (!h.contains(':')) h = "$h:$THOTH_PORT"
    return "http://$h"
}
