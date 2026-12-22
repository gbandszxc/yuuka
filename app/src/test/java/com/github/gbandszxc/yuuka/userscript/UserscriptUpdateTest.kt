package com.github.gbandszxc.yuuka.userscript

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UserscriptUpdateTest {
    @Test
    fun checkingDoesNotInstallAndConfirmationAppliesOnlyTheReviewedVersion() = runBlocking {
        fun header(version: String) = """
            // ==UserScript==
            // @name Test
            // @namespace test
            // @version $version
            // @updateURL https://example.org/test.meta.js
            // @downloadURL https://example.org/test.user.js
            // ==/UserScript==
        """.trimIndent()
        val code = header("1") + "\nvoid 0;"
        val meta = requireNotNull(UserscriptMetadataParser.parse(code))
        val original = InstalledUserscript(meta.id, meta, code, false, 123, 123)
        val store = TestStore(original)
        var payload = header("3") + "\nvoid 0;"
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = if (request.url.encodedPath.endsWith(".meta.js")) header("2") else payload
            Response.Builder().request(request).code(200).message("OK")
                .protocol(Protocol.HTTP_1_1).body(body.toResponseBody()).build()
        }.build()
        val installer = UserscriptInstaller(store, client)
        val summary = original.toSummary()
        assertEquals("2", installer.checkUpdate(original))
        assertEquals(original, store.current)
        assertTrue(installer.applyUpdate(summary, "2").isFailure)
        assertEquals(original, store.current)
        payload = header("2") + "\nvoid 0;"
        installer.applyUpdate(summary, "2").getOrThrow()
        assertEquals("2", store.current.metadata.version)
        assertEquals(payload, store.current.sourceCode)
        assertEquals(false, store.current.enabled)
        assertEquals(123L, store.current.installedAt)
    }

    private class TestStore(var current: InstalledUserscript) : UserscriptStore {
        override suspend fun getScript(scriptId: String) = current.takeIf { it.id == scriptId }
        override suspend fun saveScript(script: InstalledUserscript) { current = script }
        override suspend fun replaceCachedResources(scriptId: String, resources: List<CachedUserscriptResource>) = Unit
        override suspend fun getAllScripts() = error("unexpected")
        override suspend fun getEnabledScripts() = error("unexpected")
        override suspend fun deleteScript(scriptId: String) = error("unexpected")
        override suspend fun setScriptEnabled(scriptId: String, enabled: Boolean) = error("unexpected")
        override suspend fun getValues(scriptId: String) = error("unexpected")
        override suspend fun setValue(scriptId: String, key: String, valueJson: String) = error("unexpected")
        override suspend fun deleteValue(scriptId: String, key: String) = error("unexpected")
        override suspend fun getCachedResources(scriptId: String) = error("unexpected")
    }
}
