package com.github.gbandszxc.yuuka.data.sync

data class WebDavPreset(
    val id: String,
    val displayName: String,
    val defaultUrl: String,
    val urlPlaceholder: String,
    val defaultRemotePath: String,
)

object WebDavPresets {
    val all: List<WebDavPreset> = listOf(
        WebDavPreset(
            id = "jianguoyun",
            displayName = "坚果云",
            defaultUrl = "https://dav.jianguoyun.com/dav/",
            urlPlaceholder = "https://dav.jianguoyun.com/dav/",
            defaultRemotePath = "Yuuka",
        ),
        WebDavPreset(
            id = "nextcloud",
            displayName = "Nextcloud",
            defaultUrl = "",
            urlPlaceholder = "https://your-host/remote.php/dav/files/username/",
            defaultRemotePath = "Yuuka",
        ),
        WebDavPreset(
            id = "owncloud",
            displayName = "OwnCloud",
            defaultUrl = "",
            urlPlaceholder = "https://your-host/remote.php/webdav/",
            defaultRemotePath = "Yuuka",
        ),
        WebDavPreset(
            id = "koofr",
            displayName = "Koofr",
            defaultUrl = "https://app.koofr.net/dav/Koofr/",
            urlPlaceholder = "https://app.koofr.net/dav/Koofr/",
            defaultRemotePath = "Yuuka",
        ),
        WebDavPreset(
            id = "infinicloud",
            displayName = "InfiniCLOUD",
            defaultUrl = "https://teracloud.jp/dav/",
            urlPlaceholder = "https://teracloud.jp/dav/",
            defaultRemotePath = "Yuuka",
        ),
        WebDavPreset(
            id = "custom",
            displayName = "自定义 WebDAV",
            defaultUrl = "",
            urlPlaceholder = "https://your-server/dav/",
            defaultRemotePath = "Yuuka",
        ),
    )

    fun byId(id: String): WebDavPreset {
        return all.firstOrNull { it.id == id } ?: all.last()
    }

    fun isKnownDefaultUrl(url: String): Boolean {
        val normalized = url.trim().trimEnd('/')
        if (normalized.isEmpty()) return false
        return all.any { it.defaultUrl.isNotBlank() && it.defaultUrl.trimEnd('/') == normalized }
    }
}
