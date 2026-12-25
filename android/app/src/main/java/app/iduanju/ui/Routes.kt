package app.iduanju.ui

import android.net.Uri
import app.iduanju.data.HomeFolderPlaybackOrigin
import app.iduanju.data.WatchProgress

/**
 * Route strings. Series ids are URI-encoded: TVBox ids (`tvb:<uid>:<vod_id>`) may contain slashes, `?` or whole URLs,
 * which would otherwise split the path. Navigation decodes the argument again.
 */
object Routes {
    private fun originQuery(origin: HomeFolderPlaybackOrigin?): String = origin?.takeIf { it.folderId.isNotBlank() }?.let {
        "?folderId=${Uri.encode(it.folderId)}&folderAdult=${it.adult}"
    }.orEmpty()

    fun detail(sid: String, origin: HomeFolderPlaybackOrigin? = null): String = "detail/${Uri.encode(sid)}" + originQuery(origin)

    /** [ep] = `HGEpisode.ep` (1-based; the channel number of live lists). */
    fun player(sid: String, ep: Int, origin: HomeFolderPlaybackOrigin? = null): String = "player/${Uri.encode(sid)}/$ep" + originQuery(origin)

    /** One drama's download page (outer list row / detail entry / player jump). */
    fun downloadSeries(seriesKey: String, ep: Int? = null): String =
        "downloads/series/${Uri.encode(seriesKey)}" + ep?.let { "?ep=$it" }.orEmpty()

    /** 继续观看: straight into the player at the recorded episode (live: the last channel). */
    fun resume(p: WatchProgress): String = player(
        p.seriesId,
        p.episodeNumber,
        p.homeGroupId.takeIf { it.isNotBlank() }?.let { HomeFolderPlaybackOrigin(it, p.homeGroupAdult) },
    )
}
