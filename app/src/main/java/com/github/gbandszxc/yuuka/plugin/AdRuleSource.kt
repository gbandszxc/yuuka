package com.github.gbandszxc.yuuka.plugin

import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request

internal enum class AdRuleError { Http, FileTooLarge, EmptyDomains }

internal class AdRuleException(
    val source: AdRuleSource,
    val error: AdRuleError,
    val httpCode: Int = 0,
) : IOException("${source.name}:${error.name}" + if (httpCode > 0) ":$httpCode" else "")

internal enum class AdRuleSource(val label: String, val url: String) {
    China("EasyList China", "https://easylist-downloads.adblockplus.org/easylistchina.txt"),
    AdAway("AdAway", "https://adaway.org/hosts.txt"),
    Autumn("秋风广告规则", "https://raw.githubusercontent.com/TG-Twilight/AWAvenue-Ads-Rule/main/AWAvenue-Ads-Rule.txt");

    fun download(): Set<String> {
        val request = Request.Builder().url(url).build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw AdRuleException(this, AdRuleError.Http, response.code)
            val raw = response.peekBody(4_000_001).bytes()
            if (raw.size > 4_000_000) throw AdRuleException(this, AdRuleError.FileTooLarge)
            val domains = raw.decodeToString().lineSequence().mapNotNull(::domain).toSet()
            if (domains.isEmpty()) throw AdRuleException(this, AdRuleError.EmptyDomains)
            domains
        }
    }

    companion object {
        private val client by lazy { OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).followSslRedirects(false).build() }
        private val rule = Regex("""(?:\|\|([a-z0-9.-]+)\^|(?:0\.0\.0\.0|127\.0\.0\.1)\s+([a-z0-9.-]+))""")

        fun domain(line: String): String? {
            val match = rule.matchEntire(line.substringBefore('#').trim().lowercase()) ?: return null
            val host = match.groupValues[1].ifEmpty { match.groupValues[2] }
            return host.takeIf { '.' in it && it.length <= 253 && it.split('.').all { part -> part.length in 1..63 } }
        }
    }
}
