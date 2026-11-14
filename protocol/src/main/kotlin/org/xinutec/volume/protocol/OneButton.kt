package org.xinutec.volume.protocol

/**
 * What a single button does with several headphones and several modes. A Quick Settings
 * tile has one tap and no picker, so which pair and which mode are decided here and
 * tested.
 */
object OneButton {
    /**
     * The pair a tap acts on: the one playing audio, so the tile never changes the pair
     * that is not in your ears. Only when the system names none of them does a sole
     * connected pair get it.
     *
     * @param connected drivable pairs that are here, in list order.
     * @param active the system's current audio route, if it names one of them.
     */
    fun target(connected: List<String>, active: String?): String? =
        when {
            active != null && active in connected -> active
            connected.size == 1 -> connected.single()
            else -> null
        }

    /**
     * The next mode in the driver's order, never the current one (a no-op would look like a
     * broken write).
     *
     * @param current null when the device cannot report one; then the first mode.
     */
    fun next(modes: List<AncMode>, current: AncMode?): AncMode {
        require(modes.isNotEmpty()) { "a device with no modes has no button" }
        val at = modes.indexOf(current)
        if (at < 0) return modes.first()
        return modes[(at + 1) % modes.size]
    }
}
