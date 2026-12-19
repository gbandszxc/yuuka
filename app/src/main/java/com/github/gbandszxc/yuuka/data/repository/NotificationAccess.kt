package com.github.gbandszxc.yuuka.data.repository

import com.github.gbandszxc.yuuka.data.crypto.loginOrigin

data class NotificationAccess(val account: String = "", val grants: Set<String> = emptySet()) {
    val origins = grants.filterTo(mutableSetOf()) { it.startsWith("https://") && loginOrigin(it) == it }

    fun allowsPage(owner: String, page: String?, frame: String, mainFrame: Boolean): Boolean =
        mainFrame && owner == account && WEB in grants && frame in origins && loginOrigin(page) == frame

    fun allowsScript(owner: String, id: String) =
        owner == account && SCRIPTS in grants && script(id) in grants

    companion object {
        const val WEB = "web"
        const val SCRIPTS = "scripts"
        fun script(id: String) = "script.$id"
    }
}
