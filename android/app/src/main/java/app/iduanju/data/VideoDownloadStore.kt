package app.iduanju.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** One offline-download task. The signed media address is never stored: [vid]/[page]/[media]
 *  re-resolve to a fresh address on every start or resume (CDN signatures expire). */
data class VideoDownloadTask(
    val id: String,
    val sid: String,
    val vid: String,
    val ep: Int,
    val epTitle: String,
    val page: String?,
    val media: String?,
    val title: String,
    val cover: String,
    val quality: String?,
    val codec: String,
    /** HGStreamKind name: mp4Clear / mp4Cenc / hls / dash. Live never reaches a task. */
    val kind: String,
    val state: VideoDownloadState,
    val downloaded: Long = 0L,
    val total: Long = 0L,
    val segmentsDone: Int = 0,
    val segmentsTotal: Int = 0,
    /** File or directory name relative to the downloads folder. */
    val relPath: String,
    val error: String = "",
    val homeFolderId: String = "",
    val homeFolderAdult: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    /** Player-preferred quality label captured at enqueue time; a multi-bitrate HLS
     *  master playlist picks its variant by this label. Null on pre-phase-2 tasks. */
    val preferQuality: String? = null,
) {
    val progress: Float get() = if (total > 0L) (downloaded.toFloat() / total).coerceIn(0f, 1f) else 0f

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("sid", sid); put("vid", vid); put("ep", ep); put("epTitle", epTitle)
        put("page", page ?: JSONObject.NULL); put("media", media ?: JSONObject.NULL)
        put("title", title); put("cover", cover); put("quality", quality ?: JSONObject.NULL)
        put("codec", codec); put("kind", kind); put("state", state.name)
        put("downloaded", downloaded); put("total", total)
        put("segmentsDone", segmentsDone); put("segmentsTotal", segmentsTotal)
        put("relPath", relPath); put("error", error)
        put("homeFolderId", homeFolderId); put("homeFolderAdult", homeFolderAdult)
        put("createdAt", createdAt); put("updatedAt", updatedAt)
        put("preferQuality", preferQuality ?: JSONObject.NULL)
    }

    companion object {
        private fun JSONObject.optNullableString(key: String): String? {
            val v = opt(key) ?: return null
            if (v == JSONObject.NULL) return null
            return v.toString().takeIf { it.isNotEmpty() && it != "null" }
        }

        fun fromJson(o: JSONObject): VideoDownloadTask? = runCatching {
            VideoDownloadTask(
                id = o.optString("id"),
                sid = o.optString("sid"),
                vid = o.optString("vid"),
                ep = o.optInt("ep", 1),
                epTitle = o.optString("epTitle"),
                page = o.optNullableString("page"),
                media = o.optNullableString("media"),
                title = o.optString("title"),
                cover = o.optString("cover"),
                quality = o.optNullableString("quality"),
                codec = o.optString("codec"),
                kind = o.optString("kind", "mp4Clear"),
                state = runCatching { VideoDownloadState.valueOf(o.optString("state")) }
                    .getOrDefault(VideoDownloadState.PAUSED),
                downloaded = o.optLong("downloaded"),
                total = o.optLong("total"),
                segmentsDone = o.optInt("segmentsDone"),
                segmentsTotal = o.optInt("segmentsTotal"),
                relPath = o.optString("relPath"),
                error = o.optString("error"),
                homeFolderId = o.optString("homeFolderId"),
                homeFolderAdult = o.optBoolean("homeFolderAdult"),
                createdAt = o.optLong("createdAt"),
                updatedAt = o.optLong("updatedAt"),
                preferQuality = o.optNullableString("preferQuality"),
            )
        }.getOrNull()?.takeIf { it.id.isNotEmpty() && it.vid.isNotEmpty() && it.relPath.isNotEmpty() }
    }
}

enum class VideoDownloadState { QUEUED, DOWNLOADING, PAUSED, COMPLETED, FAILED }

/** Persistent task list (SharedPreferences JSON, same pattern as LibraryStore). */
object VideoDownloadStore {
    private val lock = Any()
    private var prefs: android.content.SharedPreferences? = null
    private val _tasks = MutableStateFlow<List<VideoDownloadTask>>(emptyList())
    val tasks: StateFlow<List<VideoDownloadTask>> get() = _tasks

    /** Once per process. A task left DOWNLOADING by a dead process becomes PAUSED:
     *  its partial file stays on disk and 继续 reloads a fresh address. */
    fun init(ctx: Context) = synchronized(lock) {
        if (prefs != null) return@synchronized
        val sp = ctx.getSharedPreferences("video-downloads", Context.MODE_PRIVATE)
        prefs = sp
        val raw = sp.getString("tasks", null) ?: return@synchronized
        val loaded = runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                VideoDownloadTask.fromJson(arr.optJSONObject(i) ?: JSONObject())
            }
        }.getOrDefault(emptyList()).map { t ->
            if (t.state == VideoDownloadState.DOWNLOADING) t.copy(state = VideoDownloadState.PAUSED) else t
        }.sortedByDescending { it.createdAt }
        _tasks.value = loaded
    }

    fun snapshot(): List<VideoDownloadTask> = synchronized(lock) { _tasks.value }

    fun task(id: String): VideoDownloadTask? = synchronized(lock) { _tasks.value.firstOrNull { it.id == id } }

    /** Insert or replace by id, newest first. Returns the stored task. */
    fun upsert(task: VideoDownloadTask): VideoDownloadTask = synchronized(lock) {
        val list = _tasks.value.filterNot { it.id == task.id }.toMutableList()
        _tasks.value = (listOf(task) + list).sortedByDescending { it.createdAt }
        saveLocked()
        task
    }

    fun update(id: String, transform: (VideoDownloadTask) -> VideoDownloadTask): VideoDownloadTask? = synchronized(lock) {
        val cur = _tasks.value.firstOrNull { it.id == id } ?: return@synchronized null
        val next = transform(cur).copy(updatedAt = System.currentTimeMillis())
        _tasks.value = _tasks.value.map { if (it.id == id) next else it }
        saveLocked()
        next
    }

    fun remove(id: String) = synchronized(lock) {
        _tasks.value = _tasks.value.filterNot { it.id == id }
        saveLocked()
    }

    /** Remove several tasks in one save (whole-series delete); unknown ids are ignored. */
    fun removeAll(ids: Collection<String>) = synchronized(lock) {
        if (ids.isEmpty()) return@synchronized
        val drop = ids.toSet()
        _tasks.value = _tasks.value.filterNot { it.id in drop }
        saveLocked()
    }

    private fun saveLocked() {
        val sp = prefs ?: return
        val arr = JSONArray()
        _tasks.value.forEach { arr.put(it.toJson()) }
        sp.edit().putString("tasks", arr.toString()).apply()
    }
}
