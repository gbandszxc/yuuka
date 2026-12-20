package com.github.gbandszxc.yuuka.data.update

import android.content.Context
import android.os.Build
import android.os.Process
import androidx.core.content.pm.PackageInfoCompat
import com.github.gbandszxc.yuuka.BuildConfig
import com.github.gbandszxc.yuuka.data.net.SharedHttp
import java.util.concurrent.TimeUnit
import okhttp3.Request
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection

private const val GITHUB = "https://github.com"
private const val RELEASES = "/gbandszxc/yuuka/releases"
private const val VERSION = """(?:0|[1-9][0-9]{0,2})\.(?:0|[1-9][0-9]{0,2})\.(?:0|[1-9][0-9]{0,2})"""
private val releaseVersion = Regex(VERSION)
private val githubOrigin = Regex.escape(GITHUB)
// GitHub's releases HTML lazy-loads each tag's downloadable assets via expanded_assets fragments.
private val releaseFragments = Regex("""\bsrc="(?:$githubOrigin)?$RELEASES/expanded_assets/(v?($VERSION))"""")
private val nextPage = Regex("""<a\b(?=[^>]*\brel="next")[^>]*\bhref="(?:$githubOrigin)?($RELEASES\?page=[0-9]+)"""")

internal data class ReleaseApk(
    val version: String,
    val abi: String,
    val tag: String = version,
) {
    val fileName = "Yuuka-$version-release-$abi.apk"
    val path = "$RELEASES/download/$tag/$fileName"
}

internal val deviceReleaseAbi: String
    get() = (if (Process.is64Bit()) Build.SUPPORTED_64_BIT_ABIS else Build.SUPPORTED_32_BIT_ABIS)
        .firstOrNull().orEmpty()

internal object GitHubReleases {
    private val downloadLock = Mutex()

    suspend fun check(abi: String): ReleaseApk? = withContext(Dispatchers.IO) {
        findNewerRelease(BuildConfig.VERSION_NAME, abi) { path ->
            ensureActive()
            read(path) { input, _ -> input.bufferedReader().readText() }
        }
    }

    suspend fun download(
        context: Context,
        release: ReleaseApk,
        onProgress: suspend (Int) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        downloadLock.withLock {
            val directory = File(context.cacheDir, "app-updates").apply { mkdirs() }
            val apk = File(directory, release.fileName)
            if (!isUpdate(context, release, apk)) {
                val partial = File.createTempFile("download-", ".apk", directory)
                try {
                    read(release.path) { input, contentLength ->
                        partial.outputStream().buffered().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var downloaded = 0L
                            var lastPercent = 0
                            if (contentLength != null) onProgress(lastPercent)
                            while (true) {
                                ensureActive()
                                val count = input.read(buffer)
                                if (count == -1) break
                                output.write(buffer, 0, count)
                                if (contentLength != null) {
                                    downloaded += count
                                    val percent = (100.0 * downloaded / contentLength).toInt().coerceAtMost(100)
                                    if (percent != lastPercent) {
                                        lastPercent = percent
                                        onProgress(percent)
                                    }
                                }
                            }
                        }
                    }
                    ensureActive()
                    check(isUpdate(context, release, partial)) { "安装包与发布版本不匹配" }
                    check(partial.renameTo(apk)) { "无法保存安装包" }
                } finally {
                    partial.delete()
                }
            }
            directory.listFiles().orEmpty().filter { it != apk }.forEach(File::delete)
            apk
        }
    }

    private fun isUpdate(context: Context, release: ReleaseApk, file: File): Boolean {
        if (!file.isFile) return false
        val info = context.packageManager.getPackageArchiveInfo(file.absolutePath, 0) ?: return false
        return info.packageName == context.packageName &&
            info.versionName == release.version &&
            PackageInfoCompat.getLongVersionCode(info) > BuildConfig.VERSION_CODE
    }

    private val httpClient by lazy {
        SharedHttp.client.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private inline fun <T> read(path: String, consume: (InputStream, Long?) -> T): T {
        val request = Request.Builder()
            .url("$GITHUB$path")
            .header("User-Agent", "Yuuka/${BuildConfig.VERSION_NAME}")
            .build()
        return httpClient.newCall(request).execute().use { response ->
            check(response.code == 200) { "GitHub HTTP ${response.code}" }
            val body = checkNotNull(response.body)
            val contentLength = body.contentLength().takeIf { it > 0L }
            body.byteStream().use { consume(it, contentLength) }
        }
    }
}

internal fun findNewerRelease(
    currentVersion: String,
    abi: String,
    readPage: (path: String) -> String,
): ReleaseApk? {
    val current = currentVersion.substringBefore("-debug")
    check(releaseVersion.matches(current)) { "构建版本号无效" }
    val currentNumber = versionNumber(current)
    val candidates = linkedMapOf<String, String>()
    val visited = mutableSetOf<String>()
    var path: String? = RELEASES
    while (path != null && visited.add(path)) {
        val html = readPage(path)
        val matches = releaseFragments.findAll(html).toList()
        if (matches.isEmpty()) {
            if (path == RELEASES && ("blankslate" in html || """id="release_page_title"""" in html)) {
                return null
            }
            error("GitHub 发布页缺少版本信息")
        }
        matches.forEach { match ->
            candidates.putIfAbsent(match.groupValues[2], match.groupValues[1])
        }
        if (matches.all { versionNumber(it.groupValues[2]) <= currentNumber }) break
        path = nextPage.find(html)?.groupValues?.get(1)
    }
    val newerVersions = candidates.entries
        .filter { versionNumber(it.key) > currentNumber }
        .sortedByDescending { versionNumber(it.key) }
    val abis = listOf(abi, "universal").filter { it.isNotBlank() }.distinct()
    for ((version, tag) in newerVersions) {
        val assets = readPage("$RELEASES/expanded_assets/$tag")
        for (architecture in abis) {
            val apk = ReleaseApk(version = version, abi = architecture, tag = tag)
            if ("""href="${apk.path}"""" in assets || """href="$GITHUB${apk.path}"""" in assets) {
                return apk
            }
        }
    }
    return null
}

private fun versionNumber(version: String): Long {
    val (major, minor, patch) = version.split('.').map(String::toLong)
    return (major * 1_000L + minor) * 1_000L + patch
}
