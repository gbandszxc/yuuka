package com.github.gbandszxc.yuuka.userscript

object UserscriptUrlMatcher {
    private val standardSchemes = setOf("http", "https", "file", "ftp", "ws", "wss")

    private val tldAlternation = listOf(
        "(?:com|net|org|edu|gov|ac|co|ne|or|go|me)\\.[a-z]{2}",
        "com", "org", "net", "edu", "gov", "mil", "int", "info", "biz", "name", "pro",
        "aero", "asia", "cat", "coop", "jobs", "mobi", "museum", "tel", "travel", "arpa",
        "io", "dev", "app", "ai", "me", "tv", "cc", "co", "gg", "im", "fm", "la", "to", "ly",
        "xyz", "top", "site", "online", "club", "vip", "shop", "store", "tech", "cloud",
        "space", "live", "life", "news", "work", "page", "zone", "run", "fun", "pub",
        "ink", "wiki", "moe", "icu", "ooo",
        "cn", "jp", "kr", "tw", "hk", "mo", "sg", "my", "th", "vn", "id", "ph", "in",
        "uk", "de", "fr", "ru", "it", "nl", "es", "pt", "se", "no", "fi", "dk", "pl",
        "ch", "at", "be", "ie", "cz", "hu", "ro", "gr", "tr", "il", "ua", "by", "kz",
        "us", "ca", "mx", "br", "ar", "cl", "au", "nz", "za", "eu",
    ).joinToString("|")

    private data class ParsedUrl(
        val raw: String,
        val scheme: String,
        val host: String,
        val explicitPort: Int?,
        val effectivePort: Int?,
        val pathAndQuery: String,
    )

    fun matches(metadata: UserscriptMetadata, url: String): Boolean {
        val parsed = parseUrl(url) ?: return false

        if (metadata.excludeMatches.any { matchPattern(it, parsed) }) return false
        if (metadata.excludes.any { matchIncludePattern(it, parsed) }) return false

        if (metadata.matches.isEmpty() && metadata.includes.isEmpty()) {
            return parsed.scheme in standardSchemes
        }

        return metadata.matches.any { matchPattern(it, parsed) } ||
            metadata.includes.any { matchIncludePattern(it, parsed) }
    }

    fun originRulesFor(metadata: UserscriptMetadata): Set<String> {
        if (metadata.matches.isEmpty() && metadata.includes.isEmpty()) return ALL_ORIGINS
        val rules = LinkedHashSet<String>()
        for (raw in metadata.matches) {
            val pattern = raw.trim()
            if (pattern.isEmpty()) continue
            val derived = deriveOriginRulesFromMatch(pattern) ?: return ALL_ORIGINS
            rules.addAll(derived)
        }
        for (raw in metadata.includes) {
            val pattern = raw.trim()
            if (pattern.isEmpty()) continue
            val derived = deriveOriginRulesFromInclude(pattern) ?: return ALL_ORIGINS
            rules.addAll(derived)
        }
        return rules.ifEmpty { ALL_ORIGINS }
    }

    private fun deriveOriginRulesFromMatch(pattern: String): List<String>? {
        if (pattern == "<all_urls>") return null
        val sep = pattern.indexOf("://")
        if (sep <= 0) return null
        val scheme = pattern.substring(0, sep).lowercase()
        val rest = pattern.substring(sep + 3)
        val slash = rest.indexOf('/')
        if (slash < 0) return null
        val authority = rest.substring(0, slash)
        if (scheme == "file" || authority.isEmpty()) return null
        val (rawHost, rawPort) = splitHostAndPort(authority) ?: return null
        val host = rawHost.lowercase().trimEnd('.')
        if (host.isEmpty() || host == "*" || (host.removePrefix("*.").contains('*'))) return null
        if (rawPort == "*") return null
        val portSuffix = rawPort?.let { if (it.toIntOrNull() != null) ":$it" else return null }.orEmpty()
        val schemes = when (scheme) {
            "*" -> listOf("http", "https")
            "http", "https" -> listOf(scheme)
            else -> return null
        }
        return schemes.map { "$it://$host$portSuffix" }
    }

    private fun deriveOriginRulesFromInclude(pattern: String): List<String>? {
        if (pattern.startsWith('/') || ".tld" in pattern.lowercase()) return null
        return deriveOriginRulesFromMatch(pattern)
    }

    private val ALL_ORIGINS = setOf("*")

    fun matchesMatchPattern(pattern: String, url: String): Boolean {
        val parsed = parseUrl(url) ?: return false
        return matchPattern(pattern, parsed)
    }

    fun matchesIncludePattern(pattern: String, url: String): Boolean {
        val parsed = parseUrl(url) ?: return false
        return matchIncludePattern(pattern, parsed)
    }

    private fun matchPattern(rawPattern: String, url: ParsedUrl): Boolean {
        val pattern = rawPattern.trim()
        if (pattern.isEmpty()) return false
        if (pattern == "<all_urls>") {
            return url.scheme in standardSchemes
        }

        val schemeSep = pattern.indexOf("://")
        if (schemeSep <= 0) return false
        val schemePattern = pattern.substring(0, schemeSep).lowercase()
        val rest = pattern.substring(schemeSep + 3)

        val slashIdx = rest.indexOf('/')
        if (slashIdx < 0) return false

        val hostAndPortPattern = rest.substring(0, slashIdx)
        val pathPattern = rest.substring(slashIdx)

        val schemeOk = when (schemePattern) {
            "*" -> url.scheme == "http" || url.scheme == "https"
            else -> url.scheme == schemePattern
        }
        if (!schemeOk) return false

        if (url.scheme == "file") {
            if (hostAndPortPattern.isNotEmpty() && hostAndPortPattern != "*") return false
        } else {
            if (!matchHostAndPort(hostAndPortPattern, url)) return false
        }

        return globToRegex(pathPattern, expandTld = false).matches(url.pathAndQuery)
    }

    private fun matchHostAndPort(hostAndPortPattern: String, url: ParsedUrl): Boolean {
        if (hostAndPortPattern.isEmpty() || url.host.isEmpty()) return false

        val (patternHost, patternPort) = splitHostAndPort(hostAndPortPattern) ?: return false

        if (patternPort != null && patternPort != "*") {
            val expectedPort = patternPort.toIntOrNull() ?: return false
            if (url.effectivePort != expectedPort) return false
        }

        val normalizedHostPattern = patternHost.lowercase().trimEnd('.')
        return when {
            normalizedHostPattern == "*" -> true
            normalizedHostPattern.startsWith("*.") -> {
                val baseHost = normalizedHostPattern.removePrefix("*.")
                if (baseHost.isEmpty() || baseHost.contains('*')) return false
                url.host == baseHost || url.host.endsWith(".$baseHost")
            }
            normalizedHostPattern.contains('*') -> false
            else -> url.host == normalizedHostPattern
        }
    }

    private fun splitHostAndPort(authority: String): Pair<String, String?>? {
        if (authority.startsWith("[")) {
            val closeIdx = authority.indexOf(']')
            if (closeIdx < 0) return null
            val host = authority.substring(0, closeIdx + 1)
            val tail = authority.substring(closeIdx + 1)
            return when {
                tail.isEmpty() -> host to null
                tail.startsWith(":") -> host to tail.substring(1)
                else -> null
            }
        }
        val colonIdx = authority.indexOf(':')
        return if (colonIdx < 0) {
            authority to null
        } else {
            authority.substring(0, colonIdx) to authority.substring(colonIdx + 1)
        }
    }

    private fun matchIncludePattern(rawPattern: String, url: ParsedUrl): Boolean {
        val pattern = rawPattern.trim()
        if (pattern.isEmpty()) return false

        if (pattern.startsWith("/")) {
            val parsedRegex = parseRegexLiteral(pattern)
            if (parsedRegex != null) {
                return runCatching { parsedRegex.containsMatchIn(url.raw) }.getOrDefault(false)
            }
        }

        if (pattern == "*") {
            return url.scheme in standardSchemes
        }

        if (!pattern.contains("://") && !pattern.startsWith("*")) {
            val prefixScheme = pattern.substringBefore(':', "")
            if (prefixScheme.isNotEmpty() && prefixScheme.lowercase() != url.scheme) {
                return false
            }
        } else if (url.scheme !in standardSchemes && !pattern.lowercase().startsWith("${url.scheme}:")) {
            return false
        }

        return globToRegex(pattern, expandTld = true).matches(url.raw)
    }

    private fun parseRegexLiteral(literal: String): Regex? {
        var closingSlash = -1
        for (i in literal.length - 1 downTo 1) {
            if (literal[i] == '/' && !isEscaped(literal, i)) {
                val trailingFlags = literal.substring(i + 1)
                if (trailingFlags.all { it in "gimsuy" }) {
                    closingSlash = i
                    break
                }
            }
        }
        if (closingSlash <= 0) return null

        val body = unescapeJsRegexSlashes(literal.substring(1, closingSlash))
        val flags = literal.substring(closingSlash + 1)
        val options = mutableSetOf<RegexOption>()
        if ('i' in flags) options.add(RegexOption.IGNORE_CASE)
        if ('m' in flags) options.add(RegexOption.MULTILINE)
        if ('s' in flags) options.add(RegexOption.DOT_MATCHES_ALL)

        return runCatching { Regex(body, options) }.getOrNull()
    }

    private fun isEscaped(text: String, index: Int): Boolean {
        var backslashes = 0
        var pos = index - 1
        while (pos >= 0 && text[pos] == '\\') {
            backslashes++
            pos--
        }
        return backslashes % 2 == 1
    }

    private fun unescapeJsRegexSlashes(body: String): String {
        val sb = StringBuilder(body.length)
        var i = 0
        while (i < body.length) {
            if (body[i] == '\\' && i + 1 < body.length) {
                if (body[i + 1] == '/') {
                    sb.append('/')
                    i += 2
                    continue
                }
                sb.append(body[i]).append(body[i + 1])
                i += 2
                continue
            }
            sb.append(body[i])
            i++
        }
        return sb.toString()
    }

    private fun globToRegex(glob: String, expandTld: Boolean): Regex {
        val sb = StringBuilder(glob.length * 2 + 4)
        sb.append('^')
        var i = 0
        while (i < glob.length) {
            if (expandTld && glob.startsWith(".tld", startIndex = i, ignoreCase = true)) {
                val afterIdx = i + 4
                val validBoundary = afterIdx == glob.length ||
                    glob[afterIdx] in charArrayOf('/', ':', '*', '?', '#')
                if (validBoundary) {
                    sb.append("\\.(?:").append(tldAlternation).append(")(?=[/:?#]|$)")
                    i += 4
                    continue
                }
            }
            val ch = glob[i]
            when (ch) {
                '*' -> sb.append(".*")
                '\\', '.', '+', '?', '^', '$', '(', ')', '[', ']', '{', '}', '|' -> {
                    sb.append('\\').append(ch)
                }
                else -> sb.append(ch)
            }
            i++
        }
        sb.append('$')
        return Regex(sb.toString())
    }

    private fun parseUrl(rawUrl: String): ParsedUrl? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        val colonIdx = trimmed.indexOf(':')
        if (colonIdx <= 0) return null

        val scheme = trimmed.substring(0, colonIdx).lowercase()
        val afterColon = trimmed.substring(colonIdx + 1)
        if (!afterColon.startsWith("//")) {
            return ParsedUrl(
                raw = trimmed,
                scheme = scheme,
                host = "",
                explicitPort = null,
                effectivePort = null,
                pathAndQuery = afterColon.substringBefore('#'),
            )
        }

        val rest = afterColon.substring(2)
        val pathStart = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
        val rawAuthority = if (pathStart < 0) rest else rest.substring(0, pathStart)
        val tail = if (pathStart < 0) "" else rest.substring(pathStart)

        val authorityNoUserInfo = rawAuthority.substringAfterLast('@')
        val (rawHost, rawPort) = if (scheme == "file") {
            rawAuthority to null
        } else {
            splitHostAndPort(authorityNoUserInfo) ?: return null
        }

        val host = rawHost.lowercase().trimEnd('.')
        val explicitPort = rawPort?.toIntOrNull()
        val effectivePort = explicitPort ?: defaultPortForScheme(scheme)

        val withoutFragment = tail.substringBefore('#')
        val pathAndQuery = when {
            withoutFragment.isEmpty() -> "/"
            withoutFragment.startsWith("/") -> withoutFragment
            else -> "/$withoutFragment"
        }

        return ParsedUrl(
            raw = trimmed,
            scheme = scheme,
            host = host,
            explicitPort = explicitPort,
            effectivePort = effectivePort,
            pathAndQuery = pathAndQuery,
        )
    }

    private fun defaultPortForScheme(scheme: String): Int? = when (scheme) {
        "http", "ws" -> 80
        "https", "wss" -> 443
        "ftp" -> 21
        else -> null
    }
}
