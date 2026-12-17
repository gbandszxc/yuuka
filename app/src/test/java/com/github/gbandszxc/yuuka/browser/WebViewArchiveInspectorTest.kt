package com.github.gbandszxc.yuuka.browser

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WebViewArchiveInspectorTest {

    private fun baseDiagnostics(
        packageName: String? = "com.google.android.webview",
        versionName: String? = "131.0.6778.100",
        versionCode: Long = 677810033L,
        majorVersion: Int = 131,
        health: WebViewHealth = WebViewHealth.Modern,
        signingSha256: String? = "abcdef0123456789",
    ): WebViewDiagnostics = WebViewDiagnostics(
        packageName = packageName,
        versionName = versionName,
        versionCode = versionCode,
        majorVersion = majorVersion,
        health = health,
        primaryAbi = "arm64-v8a",
        signingSha256 = signingSha256,
        providerType = WebViewProviderType.Google,
        features = emptyMap(),
        upgradabilitySummary = "Google WebView",
    )

    @Test
    fun samePackageSameSignatureHigherVersionReturnsCanOverwrite() {
        val current = baseDiagnostics()
        val candidate = WebViewCandidateMetadata(
            packageName = "com.google.android.webview",
            versionName = "134.0.6998.135",
            versionCode = 699813533L,
            signingSha256 = "ABCDEF0123456789",
            supportedAbis = listOf("arm64-v8a"),
        )

        val result = evaluateWebViewCandidate(current, candidate, listOf("arm64-v8a"))

        assertEquals(WebViewCandidateVerdict.CanOverwrite, result.verdict)
        assertEquals(134, result.majorVersion)
        assertFalse(result.requiresProviderSwitch)
    }

    @Test
    fun samePackageSignatureMismatchReturnsSignatureMismatch() {
        val current = baseDiagnostics(signingSha256 = "1111aaaa")
        val candidate = WebViewCandidateMetadata(
            packageName = "com.google.android.webview",
            versionName = "134.0.6998.135",
            versionCode = 699813533L,
            signingSha256 = "2222bbbb",
            supportedAbis = listOf("arm64-v8a"),
        )

        val result = evaluateWebViewCandidate(current, candidate, listOf("arm64-v8a"))

        assertEquals(WebViewCandidateVerdict.SignatureMismatch, result.verdict)
        assertFalse(result.requiresProviderSwitch)
    }

    @Test
    fun samePackageLowerOrEqualVersionReturnsDowngradeOrSame() {
        val current = baseDiagnostics(versionCode = 699813533L, majorVersion = 134)
        val equalCandidate = WebViewCandidateMetadata(
            packageName = "com.google.android.webview",
            versionName = "134.0.6998.135",
            versionCode = 699813533L,
            signingSha256 = "abcdef0123456789",
            supportedAbis = listOf("arm64-v8a"),
        )
        val olderCandidate = equalCandidate.copy(
            versionName = "130.0.6723.58",
            versionCode = 672305833L,
        )

        assertEquals(
            WebViewCandidateVerdict.DowngradeOrSame,
            evaluateWebViewCandidate(current, equalCandidate, listOf("arm64-v8a")).verdict,
        )
        assertEquals(
            WebViewCandidateVerdict.DowngradeOrSame,
            evaluateWebViewCandidate(current, olderCandidate, listOf("arm64-v8a")).verdict,
        )
    }

    @Test
    fun differentPackageWithCompatibleAbiReturnsCanSwitchProvider() {
        val current = baseDiagnostics()
        val candidate = WebViewCandidateMetadata(
            packageName = "us.spotco.mulch_wv",
            versionName = "134.0.6998.135",
            versionCode = 699813550L,
            signingSha256 = "9999cccc",
            supportedAbis = listOf("arm64_v8a"),
            isBundle = true,
        )

        val result = evaluateWebViewCandidate(current, candidate, listOf("arm64-v8a"))

        assertEquals(WebViewCandidateVerdict.CanSwitchProvider, result.verdict)
        assertTrue(result.requiresProviderSwitch)
    }

    @Test
    fun incompatibleAbiReturnsAbiIncompatible() {
        val current = baseDiagnostics()
        val candidate = WebViewCandidateMetadata(
            packageName = "com.google.android.webview",
            versionName = "134.0.6998.135",
            versionCode = 699813533L,
            signingSha256 = "abcdef0123456789",
            supportedAbis = listOf("armeabi-v7a"),
        )

        val result = evaluateWebViewCandidate(current, candidate, listOf("arm64-v8a"))

        assertEquals(WebViewCandidateVerdict.AbiIncompatible, result.verdict)
        assertFalse(result.requiresProviderSwitch)
    }

    @Test
    fun missingSystemWebViewReturnsCanSwitchProvider() {
        val missingCurrent = baseDiagnostics(
            packageName = null,
            versionName = null,
            versionCode = 0L,
            majorVersion = 0,
            health = WebViewHealth.Missing,
            signingSha256 = null,
        )
        val candidate = WebViewCandidateMetadata(
            packageName = "app.vanadium.webview",
            versionName = "134.0.6998.135",
            versionCode = 699813533L,
            signingSha256 = "ffff0000",
            supportedAbis = listOf("arm64-v8a"),
        )

        val result = evaluateWebViewCandidate(missingCurrent, candidate, listOf("arm64-v8a"))

        assertEquals(WebViewCandidateVerdict.CanSwitchProvider, result.verdict)
        assertTrue(result.requiresProviderSwitch)
    }
}
