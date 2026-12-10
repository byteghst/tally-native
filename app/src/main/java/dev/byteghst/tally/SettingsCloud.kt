package dev.byteghst.tally

import org.json.JSONArray
import org.json.JSONObject

/**
 * The account's settings row (shared with the web app). Writes read the current row first and change only the
 * keys they own, so one app never wipes the other's settings. A failed read throws, so nothing is overwritten
 * on a guess.
 */
object SettingsCloud {
    /** The stored settings, or an empty object when the account has none yet. Throws when the read fails. */
    suspend fun fetch(): JSONObject {
        val s = Api.session ?: throw HttpFail(401, "not signed in")
        val a = JSONArray(Api.rest("GET", "app_settings?user_id=eq.${s.userId}&select=data"))
        return if (a.length() > 0) a.getJSONObject(0).optJSONObject("data") ?: JSONObject() else JSONObject()
    }

    suspend fun patch(changes: JSONObject) {
        val data = fetch()
        for (k in changes.keys()) data.put(k, changes.get(k))
        save(data)
    }

    /** Like [patch], but changes keys inside one nested object (such as "notificationPrefs"). */
    suspend fun patchIn(section: String, changes: JSONObject) {
        val data = fetch()
        val inner = data.optJSONObject(section) ?: JSONObject()
        for (k in changes.keys()) inner.put(k, changes.get(k))
        data.put(section, inner)
        save(data)
    }

    private suspend fun save(data: JSONObject) {
        val s = Api.session ?: return
        val row = JSONObject().put("user_id", s.userId).put("data", data)
        Api.rest("POST", "app_settings", row.toString(), "resolution=merge-duplicates,return=minimal")
    }
}
