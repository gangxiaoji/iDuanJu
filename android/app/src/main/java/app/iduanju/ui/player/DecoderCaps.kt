package app.iduanju.ui.player

import android.media.MediaCodecList
import app.iduanju.core.hongguo.HGDashLimits
import app.iduanju.core.hongguo.HGStream
import app.iduanju.core.hongguo.HGStreamKind

/**
 * Android devices vary in AVC/HEVC support. Select DASH only when both advertised tracks are
 * recognizable and the device reports a compatible video decoder and audio decoder.
 */
object DecoderCaps {
    private val infos by lazy { runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder } }.getOrDefault(emptyList()) }
    private val memo = HashMap<String, Boolean>()

    /**
     * Enable Jellyfin FFmpeg extension renderers as fallback (`EXTENSION_RENDERER_MODE_ON`) so hardware
     * codecs still handle HEVC / HDR10 / Dolby Vision while FFmpeg transparently decodes DTS, TrueHD,
     * AC3, E-AC3, and other surround/lossless audio tracks.
     * Android 9 x86 images can crash the entire OMX service on HE-AAC v2 in the Google AAC decoder.
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun renderers(context: android.content.Context): androidx.media3.exoplayer.DefaultRenderersFactory {
        val preferExtension = android.os.Build.VERSION.SDK_INT == 28 &&
            android.os.Build.SUPPORTED_ABIS.any { it.startsWith("x86") }
        // Keep `enableAudioTrackPlaybackParams = false` so Media3's Sonic resampler maintains a deterministic
        // audio clock instead of OEM AudioTrack.setPlaybackParams drift over long playback / speed changes.
        return object : androidx.media3.exoplayer.DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                ctx: android.content.Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): androidx.media3.exoplayer.audio.AudioSink =
                androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(ctx)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(false)
                    .build()
        }
            .setEnableDecoderFallback(true)
            .setAllowedVideoJoiningTimeMs(5_000L)
            .setExtensionRendererMode(
                if (preferExtension) androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                else androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON,
            )
    }

    /** Maps RFC 6381 codec identifiers with profile/level suffixes to Android MIME families. */
    fun mime(codec: String): String? = when (codec.trim().substringBefore('.').lowercase()) {
        "bytevc1", "hevc", "h265", "hvc1", "hev1" -> "video/hevc"
        "h264", "avc", "avc1", "avc3" -> "video/avc"
        "av01" -> "video/av01"
        "vp09", "vp9" -> "video/x-vnd.on2.vp9"
        "mp4a", "aac" -> "audio/mp4a-latm"
        "ac-3", "ac3" -> "audio/ac3"
        "ec-3", "eac3" -> "audio/eac3"
        "opus" -> "audio/opus"
        else -> null
    }

    @Synchronized
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun canPlay(stream: HGStream): Boolean = canPlay(
        stream,
        videoSupported = ::deviceSupportsVideo,
        audioSupported = ::deviceSupportsAudio,
    )

    /** Injectable capability boundary for JVM tests; production delegates to Media3 and Android codec lists. */
    internal fun canPlay(
        stream: HGStream,
        videoSupported: (mime: String, width: Int, height: Int, frameRate: Double) -> Boolean,
        audioSupported: (mime: String) -> Boolean,
    ): Boolean {
        if (stream.kind == HGStreamKind.dash) {
            val dash = stream.dash ?: return false
            val videoMime = mime(dash.video.codecs)?.takeIf { it.startsWith("video/") } ?: return false
            val audioMime = mime(dash.audio.codecs)?.takeIf { it.startsWith("audio/") } ?: return false
            val width = dash.video.width ?: stream.width
            val height = dash.video.height ?: stream.height
            if (width !in 1..HGDashLimits.MAX_DIMENSION || height !in 1..HGDashLimits.MAX_DIMENSION) return false
            val frameRate = frameRate(dash.video.frameRate) ?: return false
            return videoSupported(videoMime, width, height, frameRate) && audioSupported(audioMime)
        }
        val m = mime(stream.codec) ?: return true
        if (m.startsWith("audio/")) return audioSupported(m)
        if (stream.width <= 0 || stream.height <= 0) return true
        return videoSupported(m, stream.width, stream.height, 30.0)
    }

    private fun frameRate(raw: String?): Double? {
        if (raw.isNullOrBlank() || raw.length > 20) return null
        val parts = raw.split('/')
        if (parts.size !in 1..2) return null
        if (!Regex("^[0-9]{1,5}(?:\\.[0-9]{1,6})?$").matches(parts[0])) return null
        if (parts.size == 2 && !Regex("^[1-9][0-9]{0,4}$").matches(parts[1])) return null
        val numerator = parts[0].toDoubleOrNull() ?: return null
        val denominator = parts.getOrNull(1)?.toDoubleOrNull() ?: 1.0
        return (numerator / denominator).takeIf { it.isFinite() && it in 0.1..240.0 }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun deviceSupportsVideo(mime: String, width: Int, height: Int, fps: Double): Boolean {
        val key = "$mime ${width}x$height@$fps"
        return synchronized(memo) {
            memo.getOrPut(key) {
                val first = runCatching { androidx.media3.exoplayer.mediacodec.MediaCodecUtil.getDecoderInfos(mime, false, false).firstOrNull() }.getOrNull()
                if (first != null) runCatching {
                    first.isVideoSizeAndRateSupportedV21(width, height, fps) || first.isVideoSizeAndRateSupportedV21(height, width, fps)
                }.getOrDefault(false)
                else infos.any { ci ->
                    ci.supportedTypes.any { it.equals(mime, true) } && runCatching {
                        val caps = ci.getCapabilitiesForType(mime).videoCapabilities
                        caps.areSizeAndRateSupported(width, height, fps) || caps.areSizeAndRateSupported(height, width, fps)
                    }.getOrDefault(false)
                }
            }
        }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun deviceSupportsAudio(mime: String): Boolean {
        val first = runCatching { androidx.media3.exoplayer.mediacodec.MediaCodecUtil.getDecoderInfos(mime, false, false).firstOrNull() }.getOrNull()
        return first != null || infos.any { ci -> ci.supportedTypes.any { it.equals(mime, true) } }
    }

    /** [prefer] = the quality label the viewer chose for this series. */
    fun pick(streams: List<HGStream>, prefer: String? = null): HGStream? = pick(streams, prefer) { canPlay(it) }

    internal fun pick(streams: List<HGStream>, prefer: String? = null, playable: (HGStream) -> Boolean): HGStream? =
        (prefer?.let { q -> streams.firstOrNull { it.quality == q && playable(it) } }
            ?: streams.firstOrNull(playable) ?: streams.firstOrNull()).also { picked ->
            runCatching {
                android.util.Log.i("idj", "DecoderCaps.pick " + streams.joinToString { "${it.quality}/${it.codec}/${it.width}x${it.height}" } + " -> " + picked?.let { "${it.quality}/${it.codec}" })
            }
        }
}
