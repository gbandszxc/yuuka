package com.github.gbandszxc.yuuka.browser

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject

internal fun String.sessionUrl(): String = toHttpUrlOrNull()
    ?.takeIf { it.username.isEmpty() && it.password.isEmpty() }?.toString().orEmpty()

data class TabHistoryEntry(
    val url: String = "",
    val title: String = "",
) {
    val isHome: Boolean get() = url.isEmpty()

    companion object {
        val Home = TabHistoryEntry()
    }
}

data class TabHistory(
    val entries: List<TabHistoryEntry> = listOf(TabHistoryEntry.Home),
    val currentIndex: Int = 0,
) {
    init {
        require(entries.isNotEmpty())
        require(currentIndex in entries.indices)
    }

    val current: TabHistoryEntry get() = entries[currentIndex]
    val isHome: Boolean get() = current.isHome
    val url: String get() = current.url
    val title: String get() = current.title
    val canGoBack: Boolean get() = currentIndex > 0
    val canGoForward: Boolean get() = currentIndex < entries.lastIndex

    fun push(entry: TabHistoryEntry, maxSize: Int = MAX_ENTRIES): Pair<TabHistory, Int> {
        require(maxSize >= 1)
        val normalized = if (entry.isHome) TabHistoryEntry.Home else entry
        if (normalized.isHome && current.isHome) return this to 0
        if (!normalized.isHome && !current.isHome && normalized.url == current.url) {
            val nextTitle = normalized.title.ifBlank { current.title }
            return replaceCurrent(normalized.copy(title = nextTitle)) to 0
        }
        val combined = entries.subList(0, currentIndex + 1) + normalized
        val overflow = (combined.size - maxSize).coerceAtLeast(0)
        val trimmed = if (overflow > 0) combined.subList(overflow, combined.size) else combined
        return TabHistory(trimmed, trimmed.lastIndex) to overflow
    }

    fun pushHome(maxSize: Int = MAX_ENTRIES): Pair<TabHistory, Int> = push(TabHistoryEntry.Home, maxSize)

    fun replaceCurrent(entry: TabHistoryEntry): TabHistory {
        val normalized = if (entry.isHome) TabHistoryEntry.Home else entry
        if (normalized == current) return this
        val next = entries.toMutableList()
        next[currentIndex] = normalized
        return TabHistory(next, currentIndex)
    }

    fun updateCurrentTitle(title: String): TabHistory {
        if (isHome || title.isBlank() || title == current.title) return this
        return replaceCurrent(current.copy(title = title))
    }

    fun goBack(): TabHistory? = goTo(currentIndex - 1)

    fun goForward(): TabHistory? = goTo(currentIndex + 1)

    fun goTo(index: Int): TabHistory? =
        if (index in entries.indices && index != currentIndex) copy(currentIndex = index) else null

    fun clearHistory(): TabHistory = TabHistory(listOf(current), 0)

    fun sanitized(maxSize: Int = MAX_ENTRIES): TabHistory {
        require(maxSize >= 1)
        val cleaned = ArrayList<TabHistoryEntry>(entries.size)
        var mappedIndex = -1
        for (i in entries.indices) {
            val raw = entries[i]
            val candidate = if (raw.isHome) {
                TabHistoryEntry.Home
            } else {
                val safeUrl = raw.url.sessionUrl()
                if (safeUrl.isEmpty()) {
                    if (i == currentIndex) TabHistoryEntry.Home else null
                } else {
                    TabHistoryEntry(safeUrl, raw.title.take(MAX_TITLE_LENGTH))
                }
            }
            if (candidate == null) continue
            if (candidate.isHome && cleaned.lastOrNull()?.isHome == true) {
                if (i == currentIndex) mappedIndex = cleaned.lastIndex
                continue
            }
            cleaned.add(candidate)
            if (i == currentIndex) mappedIndex = cleaned.lastIndex
        }
        if (cleaned.isEmpty()) return Home
        val safeIndex = if (mappedIndex in cleaned.indices) mappedIndex else cleaned.lastIndex
        if (cleaned.size <= maxSize) return TabHistory(cleaned, safeIndex)
        val start = when {
            safeIndex >= cleaned.size - maxSize / 2 -> cleaned.size - maxSize
            safeIndex < maxSize / 2 -> 0
            else -> safeIndex - maxSize / 2
        }.coerceIn(0, cleaned.size - maxSize)
        return TabHistory(cleaned.subList(start, start + maxSize), safeIndex - start)
    }

    fun encodeJson(): String {
        val array = JSONArray()
        for (entry in entries) {
            val obj = JSONObject().put("u", entry.url)
            if (entry.title.isNotEmpty()) obj.put("t", entry.title.take(MAX_TITLE_LENGTH))
            array.put(obj)
        }
        return array.toString()
    }

    companion object {
        const val MAX_ENTRIES = 64
        const val MAX_TITLE_LENGTH = 1024

        val Home = TabHistory()

        fun of(url: String = "", title: String = "", isHome: Boolean = url.isEmpty()): TabHistory =
            if (isHome || url.isEmpty()) Home else TabHistory(listOf(TabHistoryEntry(url, title)), 0)

        fun decodeJson(raw: String, index: Int, fallbackUrl: String, fallbackTitle: String): TabHistory {
            val safeFallback = fallbackUrl.sessionUrl()
            if (fallbackUrl.isNotEmpty() && safeFallback.isEmpty()) return Home
            val fallback = of(
                url = safeFallback,
                title = if (safeFallback.isEmpty()) "" else fallbackTitle.take(MAX_TITLE_LENGTH),
                isHome = safeFallback.isEmpty(),
            )
            if (raw.isBlank()) return fallback
            val parsed = runCatching {
                val array = JSONArray(raw)
                if (array.length() == 0 || index !in 0 until array.length()) return@runCatching null
                val items = ArrayList<TabHistoryEntry>(array.length())
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val rawUrl = obj.optString("u")
                    if (rawUrl.isEmpty()) {
                        items += TabHistoryEntry.Home
                    } else {
                        val validUrl = rawUrl.sessionUrl()
                        if (validUrl.isEmpty()) return@runCatching null
                        items += TabHistoryEntry(validUrl, obj.optString("t").take(MAX_TITLE_LENGTH))
                    }
                }
                TabHistory(items, index).sanitized()
            }.getOrNull() ?: return fallback
            return if (parsed.current.url == safeFallback) parsed else fallback
        }

        fun validateBackupJson(raw: String, index: Int, expectedUrl: String) {
            if (raw.isEmpty()) return
            val array = JSONArray(raw)
            require(array.length() > 0 && index in 0 until array.length())
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val url = obj.getString("u")
                if (url.isNotEmpty()) {
                    val address = requireNotNull(url.toHttpUrlOrNull())
                    require(address.username.isEmpty() && address.password.isEmpty())
                }
                if (i == index) require(url == expectedUrl)
            }
        }
    }
}

internal data class WebBackForwardSnapshot(
    val urls: List<String>,
    val currentIndex: Int,
)

internal data class BoundWebSlot(
    val historyIndex: Int,
    val url: String,
)

internal data class WebHistoryMirrorSnapshot(
    val slots: List<BoundWebSlot?>,
    val lastSnapshot: WebBackForwardSnapshot,
)

internal sealed interface WebNavigationAction {
    data object ShowHome : WebNavigationAction
    data object RevealCurrent : WebNavigationAction
    data class GoBackOrForward(val delta: Int, val targetWvIndex: Int) : WebNavigationAction
    data class LoadUrl(val url: String) : WebNavigationAction
}

internal data class WebCommitResult(
    val history: TabHistory,
    val revealIfHidden: Boolean,
)

internal class WebHistoryMirror {
    private sealed interface PendingWebNavigation {
        data class Load(val historyIndex: Int, val requestedUrl: String) : PendingWebNavigation
        data class Traverse(val historyIndex: Int, val targetWvIndex: Int, var started: Boolean = false) : PendingWebNavigation
    }

    private val slots = mutableListOf<BoundWebSlot?>()
    private var lastSnapshot = WebBackForwardSnapshot(emptyList(), -1)
    private var pending: PendingWebNavigation? = null

    val hasPendingNavigation: Boolean get() = pending != null

    fun onHistoryMutated(oldCurrentIndex: Int, droppedFromFront: Int) {
        for (i in slots.indices) {
            val slot = slots[i] ?: continue
            val shifted = slot.historyIndex - droppedFromFront
            slots[i] = when {
                slot.historyIndex > oldCurrentIndex || shifted < 0 -> null
                droppedFromFront > 0 -> slot.copy(historyIndex = shifted)
                else -> slot
            }
        }
    }

    fun onAppLoadUrl(historyIndex: Int, url: String) {
        pending = PendingWebNavigation.Load(historyIndex, url)
    }

    fun onShowHome() {
        pending = null
    }

    fun onPageStarted() {
        val current = pending
        if (current is PendingWebNavigation.Traverse) {
            current.started = true
        }
    }

    fun planNavigationTo(
        targetHistoryIndex: Int,
        targetEntry: TabHistoryEntry,
        currentSnapshot: WebBackForwardSnapshot,
    ): WebNavigationAction {
        if (targetEntry.isHome) {
            pending = null
            return WebNavigationAction.ShowHome
        }
        val wvIdx = slots.indexOfFirst { it?.historyIndex == targetHistoryIndex }
        if (wvIdx in currentSnapshot.urls.indices) {
            if (wvIdx == currentSnapshot.currentIndex) {
                pending = null
                lastSnapshot = currentSnapshot
                return WebNavigationAction.RevealCurrent
            }
            pending = PendingWebNavigation.Traverse(targetHistoryIndex, wvIdx)
            return WebNavigationAction.GoBackOrForward(wvIdx - currentSnapshot.currentIndex, wvIdx)
        }
        pending = PendingWebNavigation.Load(targetHistoryIndex, targetEntry.url)
        return WebNavigationAction.LoadUrl(targetEntry.url)
    }

    fun onWebHistoryCommitted(
        tabHistory: TabHistory,
        snapshot: WebBackForwardSnapshot,
        committedUrl: String,
        title: String,
        allowPendingHome: Boolean = false,
    ): WebCommitResult {
        val wvIdx = snapshot.currentIndex
        val effectiveUrl = committedUrl.ifBlank { snapshot.urls.getOrNull(wvIdx).orEmpty() }
        if ((!allowPendingHome && tabHistory.isHome) ||
            wvIdx !in snapshot.urls.indices ||
            effectiveUrl.isBlank() ||
            effectiveUrl == "about:blank" ||
            effectiveUrl.startsWith("javascript:", ignoreCase = true)
        ) {
            return WebCommitResult(tabHistory, revealIfHidden = false)
        }
        return when (val currentPending = pending) {
            is PendingWebNavigation.Load -> {
                pending = null
                val updated = updateCurrentEntry(tabHistory, effectiveUrl, title)
                bindSlot(wvIdx, currentPending.historyIndex, effectiveUrl, snapshot.urls.size)
                lastSnapshot = snapshot
                WebCommitResult(updated, revealIfHidden = false)
            }
            is PendingWebNavigation.Traverse -> {
                if (wvIdx != currentPending.targetWvIndex) {
                    lastSnapshot = snapshot
                    return WebCommitResult(tabHistory, revealIfHidden = false)
                }
                // Same-document back/forward omits onPageCommitVisible in Chromium WebView.
                val revealIfHidden = !currentPending.started
                pending = null
                val updated = updateCurrentEntry(tabHistory, effectiveUrl, title)
                bindSlot(wvIdx, updated.currentIndex, effectiveUrl, snapshot.urls.size)
                lastSnapshot = snapshot
                WebCommitResult(updated, revealIfHidden)
            }
            null -> commitAutonomous(tabHistory, snapshot, wvIdx, effectiveUrl, title)
        }
    }

    private fun commitAutonomous(
        tabHistory: TabHistory,
        snapshot: WebBackForwardSnapshot,
        wvIdx: Int,
        effectiveUrl: String,
        title: String,
    ): WebCommitResult {
        val lastIdx = lastSnapshot.currentIndex
        val nextHistory = when {
            wvIdx == lastIdx || lastIdx < 0 -> {
                val updated = updateCurrentEntry(tabHistory, effectiveUrl, title)
                bindSlot(wvIdx, updated.currentIndex, effectiveUrl, snapshot.urls.size)
                updated
            }
            wvIdx < lastIdx -> {
                val bound = slots.getOrNull(wvIdx)
                val target = if (bound != null &&
                    bound.historyIndex in tabHistory.entries.indices &&
                    !tabHistory.entries[bound.historyIndex].isHome
                ) {
                    tabHistory.goTo(bound.historyIndex) ?: tabHistory
                } else {
                    tabHistory
                }
                val updated = updateCurrentEntry(target, effectiveUrl, title)
                bindSlot(wvIdx, updated.currentIndex, effectiveUrl, snapshot.urls.size)
                updated
            }
            else -> {
                val delta = wvIdx - lastIdx
                val candidateHistIdx = tabHistory.currentIndex + delta
                val isJsForward = snapshot.urls.size == lastSnapshot.urls.size &&
                    candidateHistIdx in tabHistory.entries.indices &&
                    (1..delta).all { step ->
                        slots.getOrNull(lastIdx + step)?.historyIndex == tabHistory.currentIndex + step
                    } &&
                    slots.getOrNull(wvIdx)?.url == effectiveUrl
                if (isJsForward) {
                    val moved = tabHistory.goTo(candidateHistIdx) ?: tabHistory
                    val updated = updateCurrentEntry(moved, effectiveUrl, title)
                    bindSlot(wvIdx, updated.currentIndex, effectiveUrl, snapshot.urls.size)
                    updated
                } else {
                    val (pushed, dropped) = tabHistory.push(TabHistoryEntry(effectiveUrl, title))
                    onHistoryMutated(tabHistory.currentIndex, dropped)
                    bindSlot(wvIdx, pushed.currentIndex, effectiveUrl, snapshot.urls.size)
                    pushed
                }
            }
        }
        lastSnapshot = snapshot
        return WebCommitResult(nextHistory, revealIfHidden = false)
    }

    fun onHistoryCleared(tabHistory: TabHistory, snapshot: WebBackForwardSnapshot) {
        pending = null
        lastSnapshot = snapshot
        slots.clear()
        resizeSlots(snapshot.urls.size)
        if (!tabHistory.isHome && snapshot.currentIndex in snapshot.urls.indices) {
            slots[snapshot.currentIndex] = BoundWebSlot(tabHistory.currentIndex, tabHistory.url)
        }
    }

    fun snapshot(): WebHistoryMirrorSnapshot = WebHistoryMirrorSnapshot(slots.toList(), lastSnapshot)

    fun restore(saved: WebHistoryMirrorSnapshot, currentSnapshot: WebBackForwardSnapshot) {
        pending = null
        lastSnapshot = currentSnapshot
        slots.clear()
        for (i in currentSnapshot.urls.indices) {
            val savedSlot = saved.slots.getOrNull(i)
            val actualUrl = currentSnapshot.urls[i]
            slots.add(if (savedSlot != null && savedSlot.url == actualUrl) savedSlot else null)
        }
    }

    private fun updateCurrentEntry(history: TabHistory, url: String, title: String): TabHistory {
        val nextTitle = when {
            title.isNotBlank() -> title
            history.current.url == url -> history.current.title
            else -> ""
        }
        return history.replaceCurrent(TabHistoryEntry(url, nextTitle))
    }

    private fun resizeSlots(size: Int) {
        while (slots.size > size) slots.removeAt(slots.lastIndex)
        while (slots.size < size) slots.add(null)
    }

    private fun bindSlot(wvIdx: Int, historyIndex: Int, url: String, size: Int) {
        resizeSlots(size)
        for (i in slots.indices) {
            if (slots[i]?.historyIndex == historyIndex) slots[i] = null
        }
        if (wvIdx in slots.indices) {
            slots[wvIdx] = BoundWebSlot(historyIndex, url)
        }
    }
}
