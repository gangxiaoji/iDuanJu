package app.iduanju.ui.player

/** Privacy-safe diagnostics for the Bilibili structured-DASH path only. */
internal object PlayerDashDiagnostics {
    private const val MAX_DIMENSION = 16_384
    private val safeCodec = Regex("[A-Za-z0-9._,+-]{1,80}")
    private val safeMime = Regex("(?:video|audio)/[A-Za-z0-9.+-]{1,40}")

    internal fun info(message: String) {
        runCatching { android.util.Log.i("IDJ_DASH", message) }
    }

    internal fun warn(message: String) {
        runCatching { android.util.Log.w("IDJ_DASH", message) }
    }

    internal fun phase(value: String): String = value.takeIf { it.matches(Regex("[a-z_]{1,40}")) } ?: "unknown"

    internal fun isBilibiliEpisode(vid: String): Boolean {
        val parsed = runCatching { app.iduanju.core.plugin.PluginVideo.parseEp(vid) }.getOrNull()
        return parsed?.first == "com.cue.bilibili"
    }

    internal data class Candidate(
        val streamIndex: Int,
        val videoRepresentationId: Int,
        val audioRepresentationId: Int,
        val videoWidth: Int,
        val videoHeight: Int,
    )

    internal data class ActualFormat(
        val id: String?,
        val sampleMimeType: String?,
        val codecs: String?,
        val width: Int = 0,
        val height: Int = 0,
        val channelCount: Int = 0,
        val sampleRate: Int = 0,
    )

    internal fun shortEdgeBadge(width: Int, height: Int): String? {
        val shortEdge = minOf(width, height)
        return shortEdge.takeIf { it in 1..MAX_DIMENSION }?.let { "${it}P" }
    }

    /** Event text intentionally contains only fixed keys and bounded numeric/whitelisted values. */
    internal fun event(
        event: String,
        candidate: Candidate?,
        actualVideo: ActualFormat?,
        actualAudio: ActualFormat?,
        frameOrigin: String? = null,
        displayedBadge: String? = null,
        resolveId: Long? = null,
    ): String = buildString {
        append("event=").append(eventToken(event))
        append(" resolve_id=").append(resolveId?.takeIf { it >= 0L } ?: "unknown")
        if (candidate != null) {
            append(" stream_index=").append(candidate.streamIndex.takeIf { it >= 0 } ?: "unknown")
            append(" candidate_video_rep=").append(candidate.videoRepresentationId.takeIf { it > 0 } ?: "unknown")
            append(" candidate_audio_rep=").append(candidate.audioRepresentationId.takeIf { it > 0 } ?: "unknown")
            append(" candidate_video=").append(dimensions(candidate.videoWidth, candidate.videoHeight))
            append(" candidate_badge=").append(shortEdgeBadge(candidate.videoWidth, candidate.videoHeight) ?: "unknown")
        }
        actualVideo?.let {
            append(" actual_video_id=").append(numericId(it.id))
            append(" actual_video=").append(dimensions(it.width, it.height))
            append(" actual_video_format=").append(format(it.sampleMimeType, it.codecs))
            append(" actual_video_badge=").append(shortEdgeBadge(it.width, it.height) ?: "unknown")
        }
        actualAudio?.let {
            append(" actual_audio_id=").append(numericId(it.id))
            append(" actual_audio_format=").append(format(it.sampleMimeType, it.codecs))
            append(" actual_audio_channels=").append(it.channelCount.takeIf { count -> count in 1..32 } ?: "unknown")
            append(" actual_audio_sample_rate=").append(it.sampleRate.takeIf { rate -> rate in 1..768_000 } ?: "unknown")
        }
        frameOrigin?.let { append(" frame_origin=").append(eventToken(it)) }
        displayedBadge?.let { append(" displayed_badge=").append(badgeToken(it)) }
    }

    internal fun candidate(
        streamIndex: Int,
        videoRepresentationId: Int,
        audioRepresentationId: Int,
        videoWidth: Int,
        videoHeight: Int,
    ) = Candidate(streamIndex, videoRepresentationId, audioRepresentationId, videoWidth, videoHeight)

    private fun eventToken(value: String): String = value.takeIf { it.matches(Regex("[a-z_]{1,40}")) } ?: "unknown"
    private fun badgeToken(value: String): String = value.takeIf { it.matches(Regex("[0-9]{1,5}P")) } ?: "unknown"
    private fun numericId(value: String?): String = value?.takeIf { it.matches(Regex("[0-9]{1,20}")) } ?: "unknown"
    private fun dimensions(width: Int, height: Int): String =
        if (width in 1..MAX_DIMENSION && height in 1..MAX_DIMENSION) "${width}x$height" else "unknown"

    private fun format(mime: String?, codecs: String?): String {
        val safeType = mime?.takeIf(safeMime::matches) ?: return "unknown"
        val safeCodecValue = codecs?.takeIf(safeCodec::matches) ?: return safeType
        return "$safeType;codec=$safeCodecValue"
    }
}
