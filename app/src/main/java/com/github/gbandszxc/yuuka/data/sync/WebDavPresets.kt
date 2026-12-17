package com.github.gbandszxc.yuuka.data.sync

data class WebDavPreset(
    val id: String,
    val displayName: String,
    val defaultUrl: String,
    val defaultRemotePath: String,
)

object WebDavPresets {
    val all: List<WebDavPreset> = listOf(
        WebDavPreset(
            id = "jianguoyun",
            displayName = "坚果云",
            defaultUrl = "https://dav.jianguoyun.com/dav/",
            defaultRemotePath = "Yuuka",
        ),
        WebDavPreset(
            id = "nextcloud",
            displayName = "Nextcloud",
            defaultUrl = "",
            defaultRemotePath = "Yuuka",
        ),
        WebDavPreset(
            id = "owncloud",
            displayName = "OwnCloud",
            defaultUrl = "",
            defaultRemotePath = "Yuuka",
        ),
        WebDavPreset(
            id = "koofr",
            displayName = "Koofr",
            defaultUrl = "https://app.koofr.net/dav/Koofr/",
            defaultRemotePath = "Yuuka",
        ),
        WebDavPreset(
            id = "infinicloud",
            displayName = "InfiniCLOUD",
            defaultUrl = "https://teracloud.jp/dav/",
            defaultRemotePath = "Yuuka",
        ),
        WebDavPreset(
            id = "custom",
            displayName = "自定义 WebDAV",
            defaultUrl = "",
            defaultRemotePath = "Yuuka",
        ),
    )

    fun byId(id: String): WebDavPreset {
        return all.firstOrNull { it.id == id } ?: all.last()
    }
}
