package app.iduanju.plugin

/** Playback and request guards for the one source currently authorized to write Bilibili UGC history. */
internal object PluginProgressReportPolicy {
    const val BILIBILI_PLUGIN_ID = "com.cue.bilibili"
    const val REPORT_THROTTLE_MS = 30_000L
    private val bvId = Regex("^BV[0-9A-Za-z]{10}$")
    private val avId = Regex("^av[1-9][0-9]*$", RegexOption.IGNORE_CASE)
    private val cid = Regex("^[1-9][0-9]*$")

    fun isUgcIdentity(seriesId: String, episodeId: String): Boolean =
        (bvId.matches(seriesId) || avId.matches(seriesId)) && cid.matches(episodeId)

    /** Non-force reports require an active player; force is only a final flush after >=1s actually watched. */
    fun shouldReportFromPlayer(
        pluginId: String,
        seriesId: String,
        episodeId: String,
        isLive: Boolean,
        queued: Boolean,
        mediaReady: Boolean,
        playerReady: Boolean,
        isPlaying: Boolean,
        positionMs: Long,
        accumulatedMs: Long,
        force: Boolean,
    ): Boolean {
        if (pluginId != BILIBILI_PLUGIN_ID || !isUgcIdentity(seriesId, episodeId)) return false
        if (isLive || queued || !mediaReady || !playerReady || positionMs <= 0L || accumulatedMs < 1_000L) return false
        return force || isPlaying
    }

    fun isEligibleRequest(
        pluginId: String,
        loggedIn: Boolean,
        hasReportCapability: Boolean,
        seriesId: String,
        episodeId: String,
        episodeNumber: Int,
        positionMs: Long,
        accumulatedMs: Long,
    ): Boolean = pluginId == BILIBILI_PLUGIN_ID && loggedIn && hasReportCapability &&
        isUgcIdentity(seriesId, episodeId) && episodeNumber > 0 && positionMs > 0L && accumulatedMs >= 1_000L

    fun isThrottled(nowMs: Long, previousMs: Long, force: Boolean): Boolean =
        !force && previousMs > 0L && nowMs - previousMs < REPORT_THROTTLE_MS
}
