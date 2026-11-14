package org.xinutec.volume.protocol

/**
 * Whole JBL frames from the wire (`docs/captures.md`, which has the timeline), shared by
 * [JblSettingsTest] and [DriversTest]. Taken with `tshark -e btatt.value` (GATT).
 */
object JblFrames {
    /** 20:35:49: the answer to `aa a2 02 01 ff`, as found. */
    const val FLAT =
        "aaa274000200000000003000000000000000000a010000000000000042010100000000" +
            "000080420101000000000000fa4201010000000000007a430101000000000000fa43" +
            "01010000000000007a440101000000000000fa4401010000000000007a4501010000" +
            "00000000fa4501010000000000007a4601"

    /** 20:36:48: what the vendor app sent for JAZZ. */
    const val JAZZ_SENT =
        "aaa274000001000000003000000000000000000a0100008040000000420101000000400000" +
            "804201010000803f0000fa4201010000204000007a4301010000c0bf0000fa430101" +
            "0000c0bf00007a440101000000000000fa4401010000803f00007a45010100000040" +
            "0000fa4501010000804000007a4601"

    /** The echo it drew, differing only in the operator byte. */
    const val JAZZ_ECHO =
        "aaa274000201000000003000000000000000000a0100008040000000420101000000400000" +
            "804201010000803f0000fa4201010000204000007a4301010000c0bf0000fa430101" +
            "0000c0bf00007a440101000000000000fa4401010000803f00007a45010100000040" +
            "0000fa4501010000804000007a4601"

    /**
     * A `c9` table in the device's shape, synthesised: 196 bytes against a curve's 116, so a
     * size-only guard would decode it. All gains are zero; the real one (PERSONIFY_EQ, a
     * person's hearing profile) must not be committed to this public repo.
     */
    const val TABLE_C9 =
        "aaa2c40002c90000000030000000000000000012010000000000007a430101000000" +
            "000000fa4301010000000000007a440101000000000000fa4401010000000000007a" +
            "450101000000000080bb450101000000000000fa4501010000000000401c46010100" +
            "00000000803b4601010000000000007a430101000000000000fa4301010000000000" +
            "007a440101000000000000fa4401010000000000007a450101000000000080bb4501" +
            "01000000000000fa4501010000000000401c4601010000000000803b4601"

    /** `aa b1 03 00 01 00` answered: LE Audio off. */
    const val FEATURE_LE_AUDIO_OFF = "aab10402010100"

    /** `aa b1 03 00 02 00`: Auracast on. */
    const val FEATURE_AURACAST_ON = "aab10402020101"

    /**
     * 09:05: key `03`'s answer with a battery frame glued on; read to the end, it parses as more
     * triples.
     */
    const val FEATURE_03_OFF_THEN_BATTERY =
        "aab10402030100aa250d0100004646ffffffffffffffff"

    /** 11:11:28, :35, :43: Movie, Game, Music, one tap each; only the last byte differs. */
    const val SPATIAL_MOVIE_ON = "aa9d03020102"
    const val SPATIAL_GAME_ON = "aa9d03020103"
    const val SPATIAL_MUSIC_ON = "aa9d03020101"

    /**
     * 11:11:53 (switched off) and 10:40:01 (cold read): the same frame. The mode survives
     * switching off.
     */
    const val SPATIAL_OFF_MUSIC = "aa9d03020001"

    /** 12:13:41, :45, :46: Low, High, Mid, from dragging the bar by hand. */
    const val VOICEAWARE_LOW_ON = "aa9803020101"
    const val VOICEAWARE_HIGH_ON = "aa9803020301"
    const val VOICEAWARE_MID_ON = "aa9803020201"

    /** 10:40:01, the cold read: Mid, off. */
    const val VOICEAWARE_MID_OFF = "aa9803020200"

    /**
     * 09:20 and 10:40: Smart Talk off, hold 5 s. Same shape as VoiceAware's frame, hence
     * the command checks in `JblSettings.kt`.
     */
    const val SMART_TALK_OFF_5S = "aa9f03020005"

    /** As [Replay] wants them: lowercase, space-separated. */
    fun spaced(hex: String): String = Hex.format(Hex.parse(hex))
}
