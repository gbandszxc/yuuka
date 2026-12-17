package com.github.gbandszxc.yuuka.userscript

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
    fun displayName(preferredLocaleTag: String = "zh-CN"): String =
        UserscriptMetadataParser.displayName(this, preferredLocaleTag)
}

data class InstalledUserscript(
    val id: String,
    val metadata: UserscriptMetadata,
    val sourceCode: String,
    val enabled: Boolean,
    val installedAt: Long,
    val updatedAt: Long,
)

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

sealed interface UserscriptUpdateResult {
    data class UpToDate(val script: InstalledUserscript) : UserscriptUpdateResult
    data class Updated(val script: InstalledUserscript) : UserscriptUpdateResult
}

interface UserscriptStore {
    suspend fun getAllScripts(): List<InstalledUserscript>
    suspend fun getEnabledScripts(): List<InstalledUserscript>
    suspend fun getScript(scriptId: String): InstalledUserscript?
    suspend fun saveScript(script: InstalledUserscript)
    suspend fun deleteScript(scriptId: String)
    suspend fun setScriptEnabled(scriptId: String, enabled: Boolean)

    suspend fun getValues(scriptId: String): Map<String, String>
    suspend fun setValue(scriptId: String, key: String, valueJson: String)
    suspend fun deleteValue(scriptId: String, key: String)

    suspend fun getCachedResources(scriptId: String): List<CachedUserscriptResource>
    suspend fun replaceCachedResources(scriptId: String, resources: List<CachedUserscriptResource>)
}

interface UserscriptHostActions {
    fun openTab(url: String, active: Boolean)
    suspend fun downloadUrl(
        url: String,
        filename: String,
        headers: Map<String, String>,
        onProgress: (Long, Long) -> Unit,
    ): Result<Unit>
    suspend fun downloadBlob(
        base64Data: String,
        mimeType: String,
        filename: String,
    ): Result<Unit>
    fun copyToClipboard(text: String)
    fun showNotification(title: String, text: String)
}
