package dev.byteghst.tally

import org.json.JSONObject

class UpdateInfo(val build: Int, val url: String, val notes: String)

private const val REPO = "https://github.com/byteghst/tally-native"

/** Compares this build with the newest `build-N` GitHub release; returns null when up to date. */
suspend fun fetchUpdate(): UpdateInfo? {
    // Primary: redirect lookup (no rate limit). The APK name is deterministic: Tally-build-N.apk.
    try {
        val tag = Api.latestTag()
        val n = tag.removePrefix("build-").toIntOrNull() ?: return null
        if (n <= BuildConfig.BUILD_NUMBER) return null
        // The release text is the commit subject of that build. One best-effort API call; the popup works without it.
        val notes = runCatching { JSONObject(Api.latestRelease()).optString("body", "") }.getOrDefault("")
        return UpdateInfo(n, "$REPO/releases/download/$tag/Tally-$tag.apk", notes)
    } catch (e: Exception) {
        // fall through to the API
    }
    val j = JSONObject(Api.latestRelease())
    val tag = j.optString("tag_name", "")
    val n = tag.removePrefix("build-").toIntOrNull() ?: return null
    if (n <= BuildConfig.BUILD_NUMBER) return null
    val assets = j.optJSONArray("assets") ?: return null
    var url: String? = null
    for (i in 0 until assets.length()) {
        val a = assets.getJSONObject(i)
        if (a.optString("name").endsWith(".apk")) url = a.optString("browser_download_url")
    }
    return url?.let { UpdateInfo(n, it, j.optString("body", "")) }
}
