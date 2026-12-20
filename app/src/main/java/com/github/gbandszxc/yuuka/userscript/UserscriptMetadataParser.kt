package com.github.gbandszxc.yuuka.userscript

import java.math.BigInteger
import java.security.MessageDigest

object UserscriptMetadataParser {
    private val whitespaceRegex = Regex("\\s+")
    private val nonSlugRegex = Regex("[^a-z0-9]+")
    private val headerStartRegex = Regex("^\\s*//\\s*==UserScript==\\s*$")
    private val headerEndRegex = Regex("^\\s*//\\s*==/UserScript==\\s*$")
    private val tagLineRegex = Regex("^\\s*//\\s*@([^\\s]+)(?:\\s+(.*))?$")
    private val tokenSplitRegex = Regex("(?<=\\d)(?=\\D)|(?<=\\D)(?=\\d)")

    fun parse(sourceCode: String): UserscriptMetadata? {
        val len = sourceCode.length
        var pos = if (len > 0 && sourceCode[0] == '\uFEFF') 1 else 0
        var headerStart = -1
        var headerEnd = -1
        val headerLines = mutableListOf<String>()

        while (pos < len) {
            val nl = sourceCode.indexOf('\n', pos)
            val lineEnd = if (nl < 0) len else nl
            val trimmedEnd = if (lineEnd > pos && sourceCode[lineEnd - 1] == '\r') lineEnd - 1 else lineEnd
            val line = sourceCode.substring(pos, trimmedEnd)
            pos = if (nl < 0) len else nl + 1

            if (headerStart < 0) {
                if (headerStartRegex.matches(line)) {
                    headerStart = headerLines.size
                    headerLines.add(line)
                }
            } else {
                headerLines.add(line)
                if (headerEndRegex.matches(line)) {
                    headerEnd = headerLines.lastIndex
                    break
                }
            }
        }
        if (headerStart < 0 || headerEnd < 0) return null

        val metaHeaderText = headerLines.joinToString("\n")

        var name = ""
        val localizedNames = LinkedHashMap<String, String>()
        var namespace = ""
        var version = "0.0.0"
        var description = ""
        val localizedDescriptions = LinkedHashMap<String, String>()
        var author = ""
        var iconUrl: String? = null
        var icon64Url: String? = null
        var homepageUrl: String? = null
        var supportUrl: String? = null
        var updateUrl: String? = null
        var downloadUrl: String? = null
        val matches = mutableListOf<String>()
        val includes = mutableListOf<String>()
        val excludes = mutableListOf<String>()
        val excludeMatches = mutableListOf<String>()
        val grants = mutableListOf<String>()
        val connects = mutableListOf<String>()
        val requires = mutableListOf<String>()
        val resources = mutableListOf<UserscriptResourceSpec>()
        var runAt = UserscriptRunAt.DocumentIdle
        var noFrames = false

        for (i in 1 until headerEnd) {
            val match = tagLineRegex.matchEntire(headerLines[i]) ?: continue
            val rawKey = match.groupValues[1].trim()
            val value = match.groupValues[2].trim()
            val keyLower = rawKey.lowercase()

            when {
                keyLower == "name" -> {
                    if (name.isEmpty() && value.isNotEmpty()) name = value
                }
                keyLower.startsWith("name:") -> {
                    val locale = rawKey.substringAfter(':').trim()
                    if (locale.isNotEmpty() && value.isNotEmpty()) {
                        localizedNames[locale] = value
                    }
                }
                keyLower == "namespace" -> if (value.isNotEmpty()) namespace = value
                keyLower == "version" -> if (value.isNotEmpty()) version = value
                keyLower == "description" -> if (description.isEmpty() && value.isNotEmpty()) description = value
                keyLower.startsWith("description:") -> {
                    val locale = rawKey.substringAfter(':').trim()
                    if (locale.isNotEmpty() && value.isNotEmpty()) {
                        localizedDescriptions[locale] = value
                    }
                }
                keyLower == "author" -> if (value.isNotEmpty()) author = value
                keyLower == "icon" || keyLower == "iconurl" || keyLower == "defaulticon" -> {
                    if (iconUrl == null && value.isNotEmpty()) iconUrl = value
                }
                keyLower == "icon64" || keyLower == "icon64url" -> {
                    if (icon64Url == null && value.isNotEmpty()) icon64Url = value
                }
                keyLower == "homepage" || keyLower == "homepageurl" -> {
                    if (value.isNotEmpty()) homepageUrl = value
                }
                keyLower == "website" || keyLower == "source" -> {
                    if (homepageUrl == null && value.isNotEmpty()) homepageUrl = value
                }
                keyLower == "supporturl" -> if (value.isNotEmpty()) supportUrl = value
                keyLower == "updateurl" -> if (value.isNotEmpty()) updateUrl = value
                keyLower == "downloadurl" -> if (value.isNotEmpty()) downloadUrl = value
                keyLower == "installurl" -> if (downloadUrl == null && value.isNotEmpty()) downloadUrl = value
                keyLower == "match" -> if (value.isNotEmpty()) matches.add(value)
                keyLower == "include" -> if (value.isNotEmpty()) includes.add(value)
                keyLower == "exclude" -> if (value.isNotEmpty()) excludes.add(value)
                keyLower == "exclude-match" -> if (value.isNotEmpty()) excludeMatches.add(value)
                keyLower == "grant" -> if (value.isNotEmpty()) grants.add(value)
                keyLower == "connect" -> if (value.isNotEmpty()) connects.add(value)
                keyLower == "require" -> if (value.isNotEmpty()) requires.add(value)
                keyLower == "resource" -> {
                    val parts = value.split(whitespaceRegex, limit = 2)
                    if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                        resources.add(UserscriptResourceSpec(name = parts[0].trim(), url = parts[1].trim()))
                    }
                }
                keyLower == "run-at" -> runAt = UserscriptRunAt.fromWire(value)
                keyLower == "noframes" -> noFrames = !value.equals("false", ignoreCase = true)
            }
        }

        val resolvedName = name.ifBlank { localizedNames.values.firstOrNull().orEmpty() }
            .ifBlank { "Unnamed Userscript" }
        val resolvedDescription = description.ifBlank {
            localizedDescriptions["zh-CN"]
                ?: localizedDescriptions["en"]
                ?: localizedDescriptions.values.firstOrNull().orEmpty()
        }

        return UserscriptMetadata(
            id = computeId(namespace, resolvedName),
            name = resolvedName,
            localizedNames = localizedNames,
            namespace = namespace,
            version = version,
            description = resolvedDescription,
            author = author,
            iconUrl = iconUrl ?: icon64Url,
            homepageUrl = homepageUrl,
            supportUrl = supportUrl,
            updateUrl = updateUrl,
            downloadUrl = downloadUrl,
            matches = matches,
            includes = includes,
            excludes = excludes,
            excludeMatches = excludeMatches,
            grants = grants,
            connects = connects,
            requires = requires,
            resources = resources,
            runAt = runAt,
            noFrames = noFrames,
            metaHeaderText = metaHeaderText,
        )
    }

    fun computeId(namespace: String, name: String): String {
        val seed = "${namespace.trim()}::${name.trim()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        val hashPrefix = digest.take(6).joinToString("") { "%02x".format(it) }
        val slug = name.trim()
            .lowercase()
            .replace(nonSlugRegex, "-")
            .trim('-')
            .take(32)
            .ifEmpty { "script" }
        return "$slug-$hashPrefix"
    }

    fun displayName(metadata: UserscriptMetadata, preferredLocaleTag: String = "zh-CN"): String {
        if (metadata.localizedNames.isEmpty()) return metadata.name.ifBlank { metadata.id }
        val normalizedTarget = preferredLocaleTag.trim().replace('_', '-').lowercase()
        val entries = metadata.localizedNames.entries.map {
            it.key.trim().replace('_', '-').lowercase() to it.value
        }
        entries.firstOrNull { it.first == normalizedTarget }?.let { return it.second }
        val baseLang = normalizedTarget.substringBefore('-')
        if (baseLang.isNotEmpty()) {
            entries.firstOrNull { it.first == baseLang || it.first.startsWith("$baseLang-") }
                ?.let { return it.second }
        }
        return metadata.name.ifBlank { metadata.localizedNames.values.firstOrNull() ?: metadata.id }
    }

    fun compareVersions(a: String, b: String): Int {
        val parsedA = parseVersionParts(a)
        val parsedB = parseVersionParts(b)

        val maxCore = maxOf(parsedA.core.size, parsedB.core.size)
        for (i in 0 until maxCore) {
            val segA = parsedA.core.getOrElse(i) { "0" }
            val segB = parsedB.core.getOrElse(i) { "0" }
            val cmp = compareCoreSegment(segA, segB)
            if (cmp != 0) return cmp
        }

        val preA = parsedA.preRelease
        val preB = parsedB.preRelease
        if (preA == null && preB == null) return 0
        if (preA == null) return 1
        if (preB == null) return -1

        val maxPre = maxOf(preA.size, preB.size)
        for (i in 0 until maxPre) {
            if (i >= preA.size) return -1
            if (i >= preB.size) return 1
            val cmp = comparePreToken(preA[i], preB[i])
            if (cmp != 0) return cmp
        }
        return 0
    }

    private data class ParsedVersion(
        val core: List<String>,
        val preRelease: List<String>?,
    )

    private fun parseVersionParts(raw: String): ParsedVersion {
        var cleaned = raw.trim().substringBefore('+')
        if (cleaned.startsWith("v", ignoreCase = true) &&
            cleaned.length > 1 &&
            cleaned[1].isDigit()
        ) {
            cleaned = cleaned.substring(1)
        }
        if (cleaned.isEmpty()) return ParsedVersion(listOf("0"), null)

        val normalizedCoreInput: String
        val preRaw: String?
        if (!cleaned.contains('.') && cleaned.contains('-') &&
            cleaned.split('-').all { it.isNotEmpty() && it.all(Char::isDigit) }
        ) {
            normalizedCoreInput = cleaned.replace('-', '.')
            preRaw = null
        } else {
            val dashIdx = cleaned.indexOf('-')
            if (dashIdx >= 0) {
                normalizedCoreInput = cleaned.substring(0, dashIdx)
                preRaw = cleaned.substring(dashIdx + 1).ifEmpty { null }
            } else {
                normalizedCoreInput = cleaned
                preRaw = null
            }
        }

        val coreSegments = normalizedCoreInput.split('.').map { it.ifEmpty { "0" } }
        val preTokens = preRaw
            ?.split('.', '-', '_')
            ?.flatMap { part ->
                if (part.isEmpty()) emptyList() else part.split(tokenSplitRegex)
            }
            ?.filter { it.isNotEmpty() }
            ?.takeIf { it.isNotEmpty() }

        return ParsedVersion(coreSegments, preTokens)
    }

    private fun compareCoreSegment(segA: String, segB: String): Int {
        val tokensA = segA.split(tokenSplitRegex).filter { it.isNotEmpty() }
        val tokensB = segB.split(tokenSplitRegex).filter { it.isNotEmpty() }
        val maxLen = maxOf(tokensA.size, tokensB.size)
        for (i in 0 until maxLen) {
            if (i >= tokensA.size) {
                val numB = tokensB[i].toBigIntegerOrNull() ?: return 1
                if (numB == BigInteger.ZERO) continue
                return -1
            }
            if (i >= tokensB.size) {
                val numA = tokensA[i].toBigIntegerOrNull() ?: return -1
                if (numA == BigInteger.ZERO) continue
                return 1
            }
            val tA = tokensA[i]
            val tB = tokensB[i]
            val numA = tA.toBigIntegerOrNull()
            val numB = tB.toBigIntegerOrNull()
            val cmp = when {
                numA != null && numB != null -> numA.compareTo(numB)
                numA != null -> 1
                numB != null -> -1
                else -> tA.compareTo(tB, ignoreCase = true)
            }
            if (cmp != 0) return cmp
        }
        return 0
    }

    private fun comparePreToken(tA: String, tB: String): Int {
        val numA = tA.toBigIntegerOrNull()
        val numB = tB.toBigIntegerOrNull()
        return when {
            numA != null && numB != null -> numA.compareTo(numB)
            numA != null -> -1
            numB != null -> 1
            else -> tA.compareTo(tB, ignoreCase = true)
        }
    }
}
