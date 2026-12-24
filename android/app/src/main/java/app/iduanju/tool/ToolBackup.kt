package app.iduanju.tool

import org.json.JSONArray
import org.json.JSONObject

/**
 * Portable tool favorites/recent backup. Export uses the upstream
 * versioned object shape; import also accepts the fork's legacy bare
 * JSONArray shape so older fork backups keep restoring.
 */
class ToolBackup(private val store: ToolStore) {
    fun exportJson(): JSONObject = JSONObject().put("version", 1)
        .put("items", JSONArray(store.portableItems().map(ToolPortableItem::toJson)))

    fun importJson(value: JSONObject) {
        store.importPortableJson(value.optJSONArray("items"))
    }

    fun importJson(value: JSONArray?) {
        store.importPortableJson(value)
    }
}
