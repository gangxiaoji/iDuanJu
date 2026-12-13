package app.iduanju.ui.player

import app.iduanju.core.hongguo.HGDashLimits
import java.math.BigDecimal
import java.net.URI

/** App-side snapshot of the core DASH model; keeps MPD generation independently testable. */
internal data class DashMpdTrack(
    val id: String,
    val url: String,
    val backupUrls: List<String>,
    val mimeType: String,
    val codecs: String,
    val bandwidth: Long,
    val width: Int = 0,
    val height: Int = 0,
    val frameRate: String? = null,
    val initializationRange: String,
    val indexRange: String,
)

internal data class DashMpdInfo(
    val durationSeconds: Double,
    val minBufferTimeSeconds: Double,
    val video: DashMpdTrack,
    val audio: DashMpdTrack,
)

/** Produces a deliberately small static MPD: only fixed XML structure and validated attributes are emitted. */
internal object DashMpd {
    private const val MAX_URL_CHARS = 8_192
    private val byteRange = Regex("([0-9]{1,19})-([0-9]{1,19})")
    private val videoCodec = Regex("(?:avc1|avc3)\\.[0-9A-Fa-f]{6}|(?:hev1|hvc1)\\.[A-Za-z0-9.]{1,80}|av01\\.[A-Za-z0-9.]{1,80}|vp09\\.[A-Za-z0-9.]{1,80}")
    private val audioCodec = Regex("mp4a\\.40\\.(?:2|5|29)|(?:ac-3|ec-3|opus)", RegexOption.IGNORE_CASE)
    private val frameRatePattern = Regex("[0-9]{1,5}(?:\\.[0-9]{1,6})?(?:/[1-9][0-9]{0,4})?")

    internal fun render(info: DashMpdInfo): String {
        require(info.durationSeconds.isFinite() && info.durationSeconds in HGDashLimits.MIN_DURATION_SECONDS..HGDashLimits.MAX_DURATION_SECONDS) { "invalid DASH duration" }
        require(info.minBufferTimeSeconds.isFinite() && info.minBufferTimeSeconds in HGDashLimits.MIN_MIN_BUFFER_SECONDS..HGDashLimits.MAX_MIN_BUFFER_SECONDS) { "invalid DASH buffer time" }
        val videoUrl = selectValidHttps(info.video)
        val audioUrl = selectValidHttps(info.audio)
        validateTrack(info.video, video = true)
        validateTrack(info.audio, video = false)
        return buildString(1_600) {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
            append("<MPD xmlns=\"urn:mpeg:dash:schema:mpd:2011\" type=\"static\" profiles=\"urn:mpeg:dash:profile:isoff-on-demand:2011\"")
            append(" minBufferTime=\"PT").append(decimal(info.minBufferTimeSeconds)).append("S\"")
            append(" mediaPresentationDuration=\"PT").append(decimal(info.durationSeconds)).append("S\">")
            append("<Period><AdaptationSet contentType=\"video\" mimeType=\"video/mp4\" segmentAlignment=\"true\">")
            appendRepresentation(info.video, videoUrl, video = true)
            append("</AdaptationSet><AdaptationSet contentType=\"audio\" mimeType=\"audio/mp4\" segmentAlignment=\"true\">")
            appendRepresentation(info.audio, audioUrl, video = false)
            append("</AdaptationSet></Period></MPD>")
        }
    }

    private fun StringBuilder.appendRepresentation(track: DashMpdTrack, selectedUrl: String, video: Boolean) {
        append("<Representation id=\"").append(xml(track.id)).append("\" bandwidth=\"").append(track.bandwidth).append("\" codecs=\"").append(xml(track.codecs)).append("\"")
        if (video) {
            append(" width=\"").append(track.width).append("\" height=\"").append(track.height).append("\"")
            track.frameRate?.takeIf { it.isNotBlank() }?.let { append(" frameRate=\"").append(xml(it)).append("\"") }
        }
        append(" mimeType=\"").append(track.mimeType).append("\">")
        append("<BaseURL>").append(xml(selectedUrl)).append("</BaseURL>")
        append("<SegmentBase indexRange=\"").append(xml(track.indexRange)).append("\"><Initialization range=\"")
            .append(xml(track.initializationRange)).append("\"/></SegmentBase></Representation>")
    }

    private fun validateTrack(track: DashMpdTrack, video: Boolean) {
        require(track.id.isNotBlank() && track.id.length <= 32 && track.id.all { it.isLetterOrDigit() || it in "_-" }) { "invalid DASH representation id" }
        require(track.mimeType == if (video) "video/mp4" else "audio/mp4") { "unsupported DASH MIME type" }
        require((if (video) videoCodec else audioCodec).matches(track.codecs)) { "unsupported DASH codec" }
        require(track.bandwidth in 1..HGDashLimits.MAX_BANDWIDTH) { "invalid DASH bandwidth" }
        require(track.initializationRange.matches(byteRange) && validRange(track.initializationRange)) { "invalid DASH initialization range" }
        require(track.indexRange.matches(byteRange) && validRange(track.indexRange)) { "invalid DASH index range" }
        if (video) {
            require(track.width in 1..HGDashLimits.MAX_DIMENSION && track.height in 1..HGDashLimits.MAX_DIMENSION) { "invalid DASH video dimensions" }
            track.frameRate?.takeIf { it.isNotBlank() }?.let { rate ->
                require(validFrameRate(rate)) { "invalid DASH frame rate" }
            }
        }
    }

    private fun validRange(value: String): Boolean {
        val (first, last) = value.split('-', limit = 2)
        val start = first.toLongOrNull() ?: return false
        val end = last.toLongOrNull() ?: return false
        return start <= end && end <= HGDashLimits.MAX_RANGE
    }

    private fun validFrameRate(value: String): Boolean {
        if (value.length > 20 || !frameRatePattern.matches(value)) return false
        val parts = value.split('/')
        val numerator = parts[0].toDoubleOrNull() ?: return false
        val denominator = parts.getOrNull(1)?.toDoubleOrNull() ?: 1.0
        val rate = numerator / denominator
        return rate.isFinite() && rate in 0.1..240.0
    }

    private fun selectValidHttps(track: DashMpdTrack): String {
        // Try a backup only if that exact candidate independently passes the same URL-structure checks.
        return (listOf(track.url) + track.backupUrls).asSequence()
            .filter { it.length <= MAX_URL_CHARS && it.none { c -> c.code < 0x20 || c.code == 0x7f } }
            .firstOrNull(::isValidHttpsUrl)
            ?: throw IllegalArgumentException("no valid DASH URL")
    }

    internal fun isValidHttpsUrl(value: String): Boolean {
        return try {
            if (value.isBlank() || value.length > MAX_URL_CHARS || value.any { it.code < 0x20 || it.code == 0x7f }) return false
            val uri = URI(value)
            if (!uri.scheme.equals("https", true) || uri.rawUserInfo != null || uri.port !in setOf(-1, 443) || uri.rawFragment != null) return false
            uri.host?.isNotBlank() == true
        } catch (_: Exception) {
            false
        }
    }

    private fun decimal(value: Double): String = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()

    /** XML 1.0 escaping plus character validation; fixed tags mean input can never create markup or a DTD. */
    private fun xml(value: String): String = buildString(value.length + 16) {
        value.forEach { ch ->
            val code = ch.code
            require(code == 0x9 || code == 0xa || code == 0xd || code in 0x20..0xd7ff || code in 0xe000..0xfffd) { "invalid XML character" }
            append(when (ch) {
                '&' -> "&amp;"
                '<' -> "&lt;"
                '>' -> "&gt;"
                '"' -> "&quot;"
                '\'' -> "&apos;"
                else -> ch.toString()
            })
        }
    }
}
