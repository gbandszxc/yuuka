package com.github.gbandszxc.yuuka.userscript

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

enum class UserscriptRunAt(val wire: String) {
    DocumentStart("document-start"),
    DocumentBody("document-body"),
    DocumentEnd("document-end"),
    DocumentIdle("document-idle");

    companion object {
        fun fromWire(value: String?): UserscriptRunAt {
            val normalized = value?.trim()?.lowercase() ?: return DocumentIdle
            return entries.firstOrNull { it.wire == normalized } ?: DocumentIdle
        }
    }
}

data class UserscriptResourceSpec(
    val name: String,
    val url: String,
)

private val GREASY_FORK_SCRIPT_ID_REGEX = Regex("/scripts/([0-9]+)(?:[-/]|$)")

data class UserscriptMetadata(
    val id: String,
    val name: String,
    val localizedNames: Map<String, String> = emptyMap(),
    val namespace: String = "",
    val version: String = "0.0.0",
    val description: String = "",
    val author: String = "",
    val iconUrl: String? = null,
    val homepageUrl: String? = null,
    val supportUrl: String? = null,
    val updateUrl: String? = null,
    val downloadUrl: String? = null,
    val matches: List<String> = emptyList(),
    val includes: List<String> = emptyList(),
    val excludes: List<String> = emptyList(),
    val excludeMatches: List<String> = emptyList(),
    val grants: List<String> = emptyList(),
    val connects: List<String> = emptyList(),
    val requires: List<String> = emptyList(),
    val resources: List<UserscriptResourceSpec> = emptyList(),
    val runAt: UserscriptRunAt = UserscriptRunAt.DocumentIdle,
    val noFrames: Boolean = false,
    val metaHeaderText: String = "",
) {
    val checkUrl: String?
        get() = (updateUrl?.takeIf { it.isNotBlank() } ?: downloadUrl)?.toHttpUrlOrNull()?.toString()

    fun introductionUrl(preferredLocaleTag: String = "zh-CN"): String? {
        val gfLocale = if (preferredLocaleTag.startsWith("zh", ignoreCase = true)) "zh-CN" else "en"
        val sources = listOfNotNull(downloadUrl, updateUrl, homepageUrl)
            .mapNotNull { it.toHttpUrlOrNull() }
            .filter { it.username.isEmpty() && it.password.isEmpty() }
        for (url in sources) {
            val domain = url.host.removePrefix("update.").removePrefix("www.")
            if (domain == "greasyfork.org" || domain == "sleazyfork.org") {
                val id = GREASY_FORK_SCRIPT_ID_REGEX.find(url.encodedPath)?.groupValues?.get(1)
                if (id != null) return "https://$domain/$gfLocale/scripts/$id"
            }
            val repo = url.encodedPathSegments.take(2)
            if (repo.size != 2 || repo.any { it.isEmpty() }) continue
            val base = when (url.host) {
                "github.com", "raw.githubusercontent.com" -> "github.com"
                "gist.github.com", "gist.githubusercontent.com" -> "gist.github.com"
                else -> continue
            }
            return "https://$base/${repo.joinToString("/")}"
        }
        return homepageUrl?.toHttpUrlOrNull()?.takeIf {
            it in sources && !it.encodedPath.endsWith(".user.js", ignoreCase = true)
        }?.toString()
    }

    fun displayName(preferredLocaleTag: String = "zh-CN"): String =
        UserscriptMetadataParser.displayName(this, preferredLocaleTag)
}

data class UserscriptSummary(
    val metadata: UserscriptMetadata,
    val enabled: Boolean,
    val installedAt: Long,
    val updatedAt: Long,
) {
    val id: String get() = metadata.id
}

data class InstalledUserscript(
    val id: String,
    val metadata: UserscriptMetadata,
    val sourceCode: String,
    val enabled: Boolean,
    val installedAt: Long,
    val updatedAt: Long,
) {
    fun toSummary() = UserscriptSummary(metadata, enabled, installedAt, updatedAt)
}

data class CachedUserscriptResource(
    val scriptId: String,
    val name: String,
    val url: String,
    val kind: String,
    val contentText: String? = null,
    val dataUri: String? = null,
) {
    companion object {
        const val KIND_REQUIRE = "require"
        const val KIND_RESOURCE = "resource"
    }
}

data class RegisteredMenuCommand(
    val tabId: String,
    val scriptId: String,
    val scriptName: String,
    val commandId: String,
    val caption: String,
)

data class UserscriptPreview(
    val metadata: UserscriptMetadata,
    val sourceCode: String,
    val resolvedDownloadUrl: String,
)

interface UserscriptStore {
    suspend fun getAllScripts(): List<InstalledUserscript>
    suspend fun getEnabledScripts(): List<InstalledUserscript>
    suspend fun getScript(scriptId: String): InstalledUserscript?
    suspend fun saveScript(script: InstalledUserscript)
    suspend fun deleteScript(scriptId: String)
    suspend fun setScriptEnabled(scriptId: String, enabled: Boolean)

    suspend fun getValues(scriptId: String): Map<String, String>
    suspend fun getValuesBatch(scriptIds: List<String>): Map<String, Map<String, String>> =
        scriptIds.associateWith { getValues(it) }
    suspend fun setValue(scriptId: String, key: String, valueJson: String)
    suspend fun deleteValue(scriptId: String, key: String)

    suspend fun getCachedResources(scriptId: String): List<CachedUserscriptResource>
    suspend fun getCachedResourcesBatch(scriptIds: List<String>): Map<String, List<CachedUserscriptResource>> =
        scriptIds.associateWith { getCachedResources(it) }
    suspend fun replaceCachedResources(scriptId: String, resources: List<CachedUserscriptResource>)
}

interface UserscriptHostActions {
    fun openTab(url: String, active: Boolean)
    fun isPrivateTab(tabId: String): Boolean
    fun downloadCookie(url: String, incognito: Boolean): String?
    fun setDownloadCookie(url: String, incognito: Boolean, setCookieHeader: String) {}
    suspend fun downloadUrl(
        incognito: Boolean,
        url: String,
        filename: String,
        headers: Map<String, String>,
        onProgress: (Long, Long) -> Unit,
    ): Result<Unit>
    suspend fun downloadBlob(
        incognito: Boolean,
        base64Data: String,
        mimeType: String,
        filename: String,
    ): Result<Unit>
    fun copyToClipboard(text: String)
    fun showNotification(tabId: String, scriptId: String, title: String, text: String)
}
