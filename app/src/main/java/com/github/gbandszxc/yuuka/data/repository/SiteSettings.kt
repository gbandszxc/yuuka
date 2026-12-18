package com.github.gbandszxc.yuuka.data.repository

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject

fun siteHost(url: String): String? = url.toHttpUrlOrNull()?.host

data class SiteSettings(
    val textZoom: Int? = null,
    val blockImages: Boolean = false,
    val blockThirdParty: Boolean? = null,
    val blockedImages: Set<String> = emptySet(),
) {
    internal fun encode(): String = JSONObject()
        .put("zoom", textZoom)
        .put("blockImages", blockImages)
        .put("blockThirdParty", blockThirdParty)
        .put("blocked", JSONArray(blockedImages.toList())).toString()

    companion object {
        internal fun decode(raw: String): SiteSettings = runCatching {
            val json = JSONObject(raw)
            val hashes = json.optJSONArray("blocked")
            SiteSettings(
                textZoom = json.optInt("zoom").takeIf { it in 50..200 },
                blockImages = json.optBoolean("blockImages"),
                blockThirdParty = json.opt("blockThirdParty") as? Boolean,
                blockedImages = if (hashes == null) emptySet() else
                    (0 until hashes.length()).mapNotNull { hashes.optString(it).takeIf { s -> s.length == 64 } }.toSet(),
            )
        }.getOrDefault(SiteSettings())
    }
}
