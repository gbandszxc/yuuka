package com.github.gbandszxc.yuuka.browser

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.core.content.pm.PackageInfoCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile

enum class WebViewHealth {
    Modern,
    Aging,
    Outdated,
    Missing,
}

enum class WebViewProviderType {
    Google,
    Aosp,
    Oem,
    Custom,
    Unknown,
}

data class WebViewDiagnostics(
    val packageName: String?,
    val versionName: String?,
    val versionCode: Long,
    val majorVersion: Int,
    val health: WebViewHealth,
    val primaryAbi: String?,
    val signingSha256: String?,
    val providerType: WebViewProviderType,
    val features: Map<String, Boolean>,
    val upgradabilitySummary: String,
    val isMultiProcessEnabled: Boolean = false,
)

data class WebViewCandidateMetadata(
    val packageName: String,
    val versionName: String?,
    val versionCode: Long,
    val signingSha256: String?,
    val supportedAbis: List<String>,
    val splitNames: List<String> = emptyList(),
    val isBundle: Boolean = false,
)

enum class WebViewCandidateVerdict {
    CanOverwrite,
    CanSwitchProvider,
    SignatureMismatch,
    DowngradeOrSame,
    AbiIncompatible,
    InvalidArchive,
}

data class WebViewCandidateVerdictInfo(
    val verdict: WebViewCandidateVerdict,
    val summary: String,
    val majorVersion: Int,
    val requiresProviderSwitch: Boolean,
)

data class WebViewCandidateInspection(
    val metadata: WebViewCandidateMetadata,
    val verdictInfo: WebViewCandidateVerdictInfo,
    val stagedArchivePath: String? = null,
)

data class WebViewDownloadSource(
    val id: String,
    val title: String,
    val url: String,
    val tag: String,
)

val webViewDownloadSources: List<WebViewDownloadSource> = listOf(
    WebViewDownloadSource(
        id = "apkmirror_webview",
        title = "Android System WebView",
        url = "https://www.apkmirror.com/apk/google-inc/android-system-webview/",
        tag = "APKMirror",
    ),
    WebViewDownloadSource(
        id = "apkmirror_trichrome",
        title = "Trichrome Library",
        url = "https://www.apkmirror.com/apk/google-inc/trichrome-library/",
        tag = "APKMirror",
    ),
    WebViewDownloadSource(
        id = "mulch_webview",
        title = "Mulch WebView",
        url = "https://gitlab.com/divested-mobile/mulch/-/releases",
        tag = "DivestOS",
    ),
    WebViewDownloadSource(
        id = "vanadium_webview",
        title = "Vanadium WebView",
        url = "https://github.com/GrapheneOS/Vanadium/releases",
        tag = "GrapheneOS",
    ),
)

fun evaluateWebViewCandidate(
    current: WebViewDiagnostics,
    candidate: WebViewCandidateMetadata,
    deviceAbis: List<String>,
): WebViewCandidateVerdictInfo {
    val major = parseMajorVersion(candidate.versionName)
    if (candidate.packageName.isBlank() || candidate.versionCode <= 0L) {
        return WebViewCandidateVerdictInfo(
            verdict = WebViewCandidateVerdict.InvalidArchive,
            summary = "Invalid WebView package archive",
            majorVersion = major,
            requiresProviderSwitch = false,
        )
    }

    val normalizedDeviceAbis = deviceAbis.map { normalizeAbiToken(it) }.toSet()
    val normalizedCandidateAbis = candidate.supportedAbis.map { normalizeAbiToken(it) }.filter { it.isNotEmpty() }
    if (normalizedCandidateAbis.isNotEmpty() &&
        normalizedDeviceAbis.isNotEmpty() &&
        normalizedCandidateAbis.none { it in normalizedDeviceAbis }
    ) {
        return WebViewCandidateVerdictInfo(
            verdict = WebViewCandidateVerdict.AbiIncompatible,
            summary = "Archive ABI (${candidate.supportedAbis.joinToString()}) incompatible with device (${deviceAbis.joinToString()})",
            majorVersion = major,
            requiresProviderSwitch = false,
        )
    }

    if (current.packageName.isNullOrBlank() || current.health == WebViewHealth.Missing) {
        return WebViewCandidateVerdictInfo(
            verdict = WebViewCandidateVerdict.CanSwitchProvider,
            summary = "System WebView missing; install ${candidate.packageName} ($major)",
            majorVersion = major,
            requiresProviderSwitch = true,
        )
    }

    if (candidate.packageName == current.packageName) {
        val currentSig = current.signingSha256?.trim()
        val candidateSig = candidate.signingSha256?.trim()
        if (!currentSig.isNullOrEmpty() &&
            !candidateSig.isNullOrEmpty() &&
            !currentSig.equals(candidateSig, ignoreCase = true)
        ) {
            return WebViewCandidateVerdictInfo(
                verdict = WebViewCandidateVerdict.SignatureMismatch,
                summary = "Signing certificate mismatch with installed ${current.packageName}",
                majorVersion = major,
                requiresProviderSwitch = false,
            )
        }
        if (candidate.versionCode <= current.versionCode) {
            return WebViewCandidateVerdictInfo(
                verdict = WebViewCandidateVerdict.DowngradeOrSame,
                summary = "Candidate versionCode ${candidate.versionCode} is not newer than ${current.versionCode}",
                majorVersion = major,
                requiresProviderSwitch = false,
            )
        }
        return WebViewCandidateVerdictInfo(
            verdict = WebViewCandidateVerdict.CanOverwrite,
            summary = "Ready to upgrade ${current.packageName} (${current.majorVersion} -> $major)",
            majorVersion = major,
            requiresProviderSwitch = false,
        )
    }

    return WebViewCandidateVerdictInfo(
        verdict = WebViewCandidateVerdict.CanSwitchProvider,
        summary = "Install side-by-side provider ${candidate.packageName} ($major) and switch in WebView settings",
        majorVersion = major,
        requiresProviderSwitch = true,
    )
}

internal fun parseMajorVersion(versionName: String?): Int {
    if (versionName.isNullOrBlank()) return 0
    return versionName.trim().substringBefore('.').toIntOrNull() ?: 0
}

internal fun normalizeAbiToken(raw: String): String = when (raw.trim().lowercase(Locale.US).replace('_', '-')) {
    "arm64-v8a", "arm64" -> "arm64-v8a"
    "armeabi-v7a", "armeabi", "arm" -> "armeabi-v7a"
    "x86-64", "x86_64" -> "x86_64"
    "x86" -> "x86"
    else -> raw.trim().lowercase(Locale.US)
}

object WebViewInspector {
    private val TRACKED_FEATURES = listOf(
        WebViewFeature.DOCUMENT_START_SCRIPT,
        WebViewFeature.WEB_MESSAGE_LISTENER,
        WebViewFeature.ALGORITHMIC_DARKENING,
        WebViewFeature.SAFE_BROWSING_ENABLE,
        WebViewFeature.MULTI_PROCESS,
        WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST,
        WebViewFeature.PROXY_OVERRIDE,
    )

    private val KNOWN_ABI_MARKERS = mapOf(
        "arm64_v8a" to "arm64-v8a",
        "arm64-v8a" to "arm64-v8a",
        "armeabi_v7a" to "armeabi-v7a",
        "armeabi-v7a" to "armeabi-v7a",
        "armeabi" to "armeabi-v7a",
        "x86_64" to "x86_64",
        "x86" to "x86",
    )

    fun inspectSystemWebView(context: Context): WebViewDiagnostics {
        val features = TRACKED_FEATURES.associateWith { WebViewFeature.isFeatureSupported(it) }
        val isMultiProcess = runCatching { WebViewCompat.isMultiProcessEnabled() }.getOrDefault(false)
        val primaryAbi = Build.SUPPORTED_ABIS.firstOrNull()
        val basicPkg = runCatching { WebViewCompat.getCurrentWebViewPackage(context) }.getOrNull()
        if (basicPkg == null) {
            return WebViewDiagnostics(
                packageName = null,
                versionName = null,
                versionCode = 0L,
                majorVersion = 0,
                health = WebViewHealth.Missing,
                primaryAbi = primaryAbi,
                signingSha256 = null,
                providerType = WebViewProviderType.Unknown,
                features = features,
                upgradabilitySummary = "System WebView unavailable",
                isMultiProcessEnabled = isMultiProcess,
            )
        }

        val fullInfo = runCatching {
            context.packageManager.getPackageInfo(
                basicPkg.packageName,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
            )
        }.getOrDefault(basicPkg)

        val versionCode = PackageInfoCompat.getLongVersionCode(fullInfo)
        val versionName = fullInfo.versionName
        val major = parseMajorVersion(versionName)
        val health = when {
            major >= 120 -> WebViewHealth.Modern
            major in 105..119 -> WebViewHealth.Aging
            major > 0 -> WebViewHealth.Outdated
            else -> WebViewHealth.Missing
        }
        val providerType = classifyProvider(fullInfo.packageName)
        val signingSha256 = extractSigningSha256(fullInfo)
        val summary = buildUpgradabilitySummary(fullInfo.packageName, major, health, providerType)

        return WebViewDiagnostics(
            packageName = fullInfo.packageName,
            versionName = versionName,
            versionCode = versionCode,
            majorVersion = major,
            health = health,
            primaryAbi = primaryAbi,
            signingSha256 = signingSha256,
            providerType = providerType,
            features = features,
            upgradabilitySummary = summary,
            isMultiProcessEnabled = isMultiProcess,
        )
    }

    suspend fun inspectCandidateArchive(
        context: Context,
        uri: Uri,
        displayName: String? = null,
    ): WebViewCandidateInspection = withContext(Dispatchers.IO) {
        val current = inspectSystemWebView(context)
        val inspectDir = File(context.cacheDir, "webview-inspect").apply { mkdirs() }
        pruneOldInspectFiles(inspectDir)

        val resolvedName = displayName?.takeIf { it.isNotBlank() }
            ?: queryDisplayName(context, uri)
            ?: "candidate.apk"
        val stagedFile = File(inspectDir, MediaStoreSaver.sanitizeFilename(resolvedName))
        copyUriToFile(context, uri, stagedFile)

        val metadata = runCatching {
            parseArchiveMetadata(context, stagedFile, inspectDir)
        }.getOrElse {
            WebViewCandidateMetadata(
                packageName = "",
                versionName = null,
                versionCode = 0L,
                signingSha256 = null,
                supportedAbis = emptyList(),
            )
        }

        val verdict = evaluateWebViewCandidate(
            current = current,
            candidate = metadata,
            deviceAbis = Build.SUPPORTED_ABIS.toList(),
        )
        WebViewCandidateInspection(
            metadata = metadata,
            verdictInfo = verdict,
            stagedArchivePath = stagedFile.absolutePath,
        )
    }

    fun canRequestPackageInstalls(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun createUnknownSourcesSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    suspend fun installWebViewArchive(
        context: Context,
        uri: Uri,
        displayName: String? = null,
        onUserConfirmIntent: (Intent) -> Unit,
    ): Result<Int> = withContext(Dispatchers.IO) {
        if (!canRequestPackageInstalls(context)) {
            return@withContext Result.failure(SecurityException("INSTALL_PACKAGES permission required"))
        }

        val inspectDir = File(context.cacheDir, "webview-inspect").apply { mkdirs() }
        val resolvedName = displayName?.takeIf { it.isNotBlank() }
            ?: queryDisplayName(context, uri)
            ?: "webview_update.apk"
        val stagedFile = File(inspectDir, "install_${System.currentTimeMillis()}_${MediaStoreSaver.sanitizeFilename(resolvedName)}")

        var session: PackageInstaller.Session? = null
        var receiverRegistered = false
        val appContext = context.applicationContext
        val resultDeferred = CompletableDeferred<Result<Int>>()
        var actionString = ""
        var receiver: BroadcastReceiver? = null

        try {
            copyUriToFile(context, uri, stagedFile)
            val packageInstaller = appContext.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setInstallReason(PackageManager.INSTALL_REASON_USER)
            }
            val sessionId = packageInstaller.createSession(params)
            session = packageInstaller.openSession(sessionId)

            writeArchiveEntriesToSession(
                context = appContext,
                archiveFile = stagedFile,
                session = session,
            )

            actionString = "${appContext.packageName}.ACTION_WEBVIEW_INSTALL_$sessionId"
            receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    if (intent == null) return
                    val status = intent.getIntExtra(
                        PackageInstaller.EXTRA_STATUS,
                        PackageInstaller.STATUS_FAILURE,
                    )
                    when (status) {
                        // Keep receiver registered: Android delivers a second broadcast after user confirms.
                        PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                            val confirmIntent = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                            if (confirmIntent != null) {
                                confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                onUserConfirmIntent(confirmIntent)
                            } else {
                                resultDeferred.complete(Result.failure(IllegalStateException("Missing install confirmation intent")))
                            }
                        }
                        PackageInstaller.STATUS_SUCCESS -> {
                            resultDeferred.complete(Result.success(sessionId))
                        }
                        else -> {
                            val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                                ?: "PackageInstaller failed with status=$status"
                            resultDeferred.complete(Result.failure(IllegalStateException(message)))
                        }
                    }
                }
            }

            appContext.registerReceiver(
                receiver,
                IntentFilter(actionString),
                Context.RECEIVER_NOT_EXPORTED,
            )
            receiverRegistered = true

            // Android 14+ rejects FLAG_MUTABLE PendingIntents backed by implicit Intents.
            val callbackIntent = Intent(actionString).setPackage(appContext.packageName)
            val pendingIntent = PendingIntent.getBroadcast(
                appContext,
                sessionId,
                callbackIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(pendingIntent.intentSender)
            session.close()
            session = null

            resultDeferred.await()
        } catch (t: Throwable) {
            runCatching { session?.abandon() }
            runCatching { session?.close() }
            Result.failure(t)
        } finally {
            if (receiverRegistered && receiver != null) {
                runCatching { appContext.unregisterReceiver(receiver) }
            }
            runCatching { stagedFile.delete() }
        }
    }

    fun openSystemWebViewSettings(context: Context): Boolean {
        val intent = Intent(Settings.ACTION_WEBVIEW_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun writeArchiveEntriesToSession(
        context: Context,
        archiveFile: File,
        session: PackageInstaller.Session,
    ) {
        ZipFile(archiveFile).use { zip ->
            val apkEntries = zip.entries().asSequence()
                .filter { !it.isDirectory && it.name.endsWith(".apk", ignoreCase = true) }
                .toList()

            if (apkEntries.isEmpty()) {
                archiveFile.inputStream().use { input ->
                    session.openWrite("base.apk", 0, archiveFile.length()).use { out ->
                        input.copyTo(out)
                        session.fsync(out)
                    }
                }
                return
            }

            val deviceLocales = buildSet {
                val locales = context.resources.configuration.locales
                for (i in 0 until locales.size()) {
                    add(locales[i].language.lowercase(Locale.US))
                }
                add("en")
            }
            val selectedNames = selectBundleApkEntries(
                entryNames = apkEntries.map { it.name },
                deviceAbis = Build.SUPPORTED_ABIS.toList(),
                densityDpi = context.resources.displayMetrics.densityDpi,
                localeLanguages = deviceLocales,
            )
            val entryByName = apkEntries.associateBy { it.name }
            selectedNames.forEachIndexed { index, entryName ->
                val entry = entryByName[entryName] ?: return@forEachIndexed
                val writeName = "${index}_${MediaStoreSaver.sanitizeFilename(entryName.substringAfterLast('/'))}"
                val size = entry.size.takeIf { it >= 0L } ?: -1L
                zip.getInputStream(entry).use { input ->
                    session.openWrite(writeName, 0, size).use { out ->
                        input.copyTo(out)
                        session.fsync(out)
                    }
                }
            }
        }
    }

    internal fun selectBundleApkEntries(
        entryNames: List<String>,
        deviceAbis: List<String>,
        densityDpi: Int,
        localeLanguages: Set<String>,
    ): List<String> {
        val base = entryNames.firstOrNull { isBaseApkName(it) }
        val normalizedDeviceAbis = deviceAbis.map { normalizeAbiToken(it) }.toSet()
        val result = ArrayList<String>()
        if (base != null) result += base

        val densityTarget = closestDensityToken(densityDpi)
        var pickedDensityEntry: String? = null
        val otherEntries = entryNames.filter { it != base }

        for (name in otherEntries) {
            val lower = name.substringAfterLast('/').lowercase(Locale.US)
            val splitAbi = detectAbiFromFilename(lower)
            if (splitAbi != null) {
                if (normalizeAbiToken(splitAbi) in normalizedDeviceAbis) {
                    result += name
                }
                continue
            }
            val splitDensity = detectDensityToken(lower)
            if (splitDensity != null) {
                if (splitDensity == "nodpi" || splitDensity == "anydpi" || splitDensity == "tvdpi") {
                    result += name
                } else if (splitDensity == densityTarget || pickedDensityEntry == null) {
                    pickedDensityEntry = name
                }
                continue
            }
            val splitLang = detectLanguageToken(lower)
            if (splitLang != null) {
                if (splitLang in localeLanguages) {
                    result += name
                }
                continue
            }
            result += name
        }
        if (pickedDensityEntry != null && pickedDensityEntry !in result) {
            result += pickedDensityEntry
        }
        return if (result.isNotEmpty()) result else entryNames.take(1)
    }

    private fun parseArchiveMetadata(
        context: Context,
        stagedFile: File,
        inspectDir: File,
    ): WebViewCandidateMetadata {
        ZipFile(stagedFile).use { zip ->
            val entries = zip.entries().asSequence().filter { !it.isDirectory }.toList()
            val apkEntries = entries.filter { it.name.endsWith(".apk", ignoreCase = true) }

            if (apkEntries.isEmpty()) {
                val info = queryArchivePackageInfo(context, stagedFile)
                val abisFromLib = entries.mapNotNull { extractAbiFromLibPath(it.name) }.distinct()
                return WebViewCandidateMetadata(
                    packageName = info?.packageName.orEmpty(),
                    versionName = info?.versionName,
                    versionCode = info?.let { PackageInfoCompat.getLongVersionCode(it) } ?: 0L,
                    signingSha256 = info?.let { extractSigningSha256(it) },
                    supportedAbis = abisFromLib,
                    splitNames = emptyList(),
                    isBundle = false,
                )
            }

            val baseEntry = resolveBundleBaseEntry(zip, apkEntries)
            val tempBaseApk = File(inspectDir, "inspect_base_${System.currentTimeMillis()}.apk")
            try {
                zip.getInputStream(baseEntry).use { input ->
                    FileOutputStream(tempBaseApk).use { out -> input.copyTo(out) }
                }
                val info = queryArchivePackageInfo(context, tempBaseApk)
                val abis = HashSet<String>()
                apkEntries.forEach { entry ->
                    detectAbiFromFilename(entry.name)?.let { abis += it }
                }
                ZipFile(tempBaseApk).use { baseZip ->
                    baseZip.entries().asSequence().forEach { entry ->
                        extractAbiFromLibPath(entry.name)?.let { abis += it }
                    }
                }
                val splitNames = apkEntries
                    .filter { it.name != baseEntry.name }
                    .map { it.name.substringAfterLast('/') }

                return WebViewCandidateMetadata(
                    packageName = info?.packageName.orEmpty(),
                    versionName = info?.versionName,
                    versionCode = info?.let { PackageInfoCompat.getLongVersionCode(it) } ?: 0L,
                    signingSha256 = info?.let { extractSigningSha256(it) },
                    supportedAbis = abis.toList(),
                    splitNames = splitNames,
                    isBundle = true,
                )
            } finally {
                runCatching { tempBaseApk.delete() }
            }
        }
    }

    private fun resolveBundleBaseEntry(
        zip: ZipFile,
        apkEntries: List<java.util.zip.ZipEntry>,
    ): java.util.zip.ZipEntry {
        apkEntries.firstOrNull { isBaseApkName(it.name) }?.let { return it }
        val manifestEntry = zip.getEntry("manifest.json")
        if (manifestEntry != null) {
            val baseFromManifest = runCatching {
                val raw = zip.getInputStream(manifestEntry).bufferedReader().readText()
                val obj = JSONObject(raw)
                val pkg = obj.optString("package_name", "")
                val splitArr = obj.optJSONArray("split_apks")
                var candidateName: String? = null
                if (splitArr != null) {
                    for (i in 0 until splitArr.length()) {
                        val item = splitArr.optJSONObject(i) ?: continue
                        if (item.optString("id") == "base") {
                            candidateName = item.optString("file")
                            break
                        }
                    }
                }
                candidateName?.let { target -> apkEntries.firstOrNull { it.name == target } }
                    ?: apkEntries.firstOrNull { pkg.isNotEmpty() && it.name.equals("$pkg.apk", ignoreCase = true) }
            }.getOrNull()
            if (baseFromManifest != null) return baseFromManifest
        }
        return apkEntries.maxByOrNull { it.size } ?: apkEntries.first()
    }

    private fun queryArchivePackageInfo(context: Context, apkFile: File): PackageInfo? = runCatching {
        context.packageManager.getPackageArchiveInfo(
            apkFile.absolutePath,
            PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
        )
    }.getOrNull()

    private fun extractSigningSha256(info: PackageInfo): String? {
        val signingInfo = info.signingInfo ?: return null
        val cert = signingInfo.apkContentsSigners?.firstOrNull()
            ?: signingInfo.signingCertificateHistory?.firstOrNull()
            ?: return null
        return sha256Hex(cert.toByteArray())
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun extractAbiFromLibPath(entryPath: String): String? {
        if (!entryPath.startsWith("lib/", ignoreCase = true)) return null
        val parts = entryPath.split('/')
        if (parts.size < 3) return null
        return KNOWN_ABI_MARKERS[parts[1].lowercase(Locale.US)]
    }

    private fun detectAbiFromFilename(name: String): String? {
        val lower = name.substringAfterLast('/').lowercase(Locale.US)
        for ((marker, canonical) in KNOWN_ABI_MARKERS) {
            if (lower.startsWith("$marker.") ||
                lower.contains(".$marker.") ||
                lower.contains("_$marker.") ||
                lower.contains("-$marker.")
            ) {
                return canonical
            }
        }
        return null
    }

    private fun isBaseApkName(entryName: String): Boolean {
        val fileName = entryName.substringAfterLast('/').lowercase(Locale.US)
        return fileName == "base.apk" || fileName == "base-master.apk"
    }

    private fun detectDensityToken(lowerFilename: String): String? {
        val densities = listOf("xxxhdpi", "xxhdpi", "xhdpi", "hdpi", "mdpi", "ldpi", "tvdpi", "nodpi", "anydpi")
        return densities.firstOrNull { token ->
            lowerFilename.contains(".$token.") || lowerFilename.contains("_$token.")
        }
    }

    private fun closestDensityToken(dpi: Int): String = when {
        dpi >= 560 -> "xxxhdpi"
        dpi >= 400 -> "xxhdpi"
        dpi >= 280 -> "xhdpi"
        dpi >= 200 -> "hdpi"
        dpi >= 140 -> "mdpi"
        else -> "ldpi"
    }

    private fun detectLanguageToken(lowerFilename: String): String? {
        val match = Regex("(?:config|split_config)\\.([a-z]{2})(?:[-_][a-z]{2})?\\.apk$").find(lowerFilename)
            ?: return null
        return match.groupValues.getOrNull(1)
    }

    private fun classifyProvider(packageName: String): WebViewProviderType = when {
        packageName == "com.google.android.webview" ||
            packageName == "com.android.chrome" ||
            packageName.startsWith("com.chrome.") -> WebViewProviderType.Google
        packageName == "com.android.webview" -> WebViewProviderType.Aosp
        packageName.startsWith("us.spotco.mulch") ||
            packageName.startsWith("app.vanadium") ||
            packageName.startsWith("org.cromite") -> WebViewProviderType.Custom
        packageName.startsWith("com.sec.") ||
            packageName.startsWith("com.miui.") ||
            packageName.startsWith("com.huawei.") ||
            packageName.startsWith("com.oplus.") -> WebViewProviderType.Oem
        else -> WebViewProviderType.Unknown
    }

    private fun buildUpgradabilitySummary(
        packageName: String,
        major: Int,
        health: WebViewHealth,
        providerType: WebViewProviderType,
    ): String {
        val label = when (providerType) {
            WebViewProviderType.Google -> "Google WebView"
            WebViewProviderType.Aosp -> "AOSP WebView"
            WebViewProviderType.Oem -> "OEM WebView"
            WebViewProviderType.Custom -> "Custom WebView"
            WebViewProviderType.Unknown -> packageName
        }
        return "$label v$major (${health.name})"
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun copyUriToFile(context: Context, uri: Uri, dest: File) {
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { output ->
                input.copyTo(output)
            }
        } ?: throw IOException("Unable to read archive URI: $uri")
    }

    private fun pruneOldInspectFiles(dir: File) {
        val cutoff = System.currentTimeMillis() - 60 * 60 * 1000L
        dir.listFiles()?.forEach { file ->
            if (file.lastModified() < cutoff) {
                runCatching { file.delete() }
            }
        }
    }
}
