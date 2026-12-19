package com.github.gbandszxc.yuuka.data.sync

import com.github.gbandszxc.yuuka.R
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class CloudIndex(
    val generation: String = "",
    val backups: List<BackupSummary> = emptyList(),
    internal val etag: String? = null,
    internal val retired: List<String> = emptyList(),
)

class CloudBackups(private val client: WebDavClient) {
    suspend fun list(config: ResolvedWebDavCredentials): CloudIndex {
        var etag: String? = null
        val data = client.getBytes(config, INDEX, MAX_INDEX_BYTES) { etag = it }.getOrThrow()
            ?: return CloudIndex()
        return try {
            val root = JSONObject(data.decodeToString())
            require(root.getString("format") == FORMAT)
            val generation = checkedId(root.getString("generation"))
            val items = root.getJSONArray("backups")
            require(items.length() in 1..3)
            val backups = List(items.length()) { decodeSummary(items.getJSONObject(it)) }
            val active = backups.map { it.id }.toSet()
            require(active.size == backups.size)
            val obsolete = root.getJSONArray("retired")
            val retired = List(obsolete.length()) { checkedId(obsolete.getString(it)) }
            require(retired.size <= MAX_RETIRED && retired.none { it in active })
            CloudIndex(generation, backups, etag, retired)
        } catch (e: Exception) {
            throw WebDavClientException(client.msg(R.string.cloud_invalid_index, "Invalid cloud backup list"), e)
        }
    }

    suspend fun download(config: ResolvedWebDavCredentials, summary: BackupSummary, target: File): Unit = withContext(Dispatchers.IO) {
        validate(summary)
        val staging = File.createTempFile("yuuka-", ".part", target.absoluteFile.parentFile)
        try {
            client.readArchive(folder(config), name(summary.id), summary, staging).getOrThrow()
            Files.move(staging.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            staging.delete()
        }
    }

    suspend fun publish(
        config: ResolvedWebDavCredentials,
        previous: CloudIndex,
        summary: BackupSummary,
        source: File,
        reset: Boolean,
    ): CloudIndex {
        validate(summary)
        require(source.length() == summary.size)
        require(previous.backups.none { it.id == summary.id } && summary.id !in previous.retired)
        val folder = folder(config)
        client.ensureRemoteDirectory(folder).getOrThrow()
        val file = name(summary.id)
        var uploaded = false
        var keepArchive = false
        try {
            client.putArchive(folder, file, source).getOrThrow()
            uploaded = true
            client.readArchive(folder, file, summary, null).getOrThrow()
            val condition = when {
                previous.backups.isEmpty() -> "If-None-Match" to "*"
                previous.etag?.startsWith('"') == true -> "If-Match" to previous.etag
                else -> null
            }
            val lock = if (condition == null) {
                folder.copy(remotePath = "${folder.remotePath}/yuuka-lock-${checkedId(previous.backups.first().id)}")
            } else null
            if (lock != null) client.acquireLock(lock).getOrThrow()
            val published = try {
                if (list(config) != previous) throw BackupConflictException()
                val pending = previous.retired.filterNot { client.delete(folder, name(it)).getOrDefault(false) }
                if (pending.size >= MAX_RETIRED) {
                    throw WebDavClientException(client.msg(R.string.cloud_cleanup_failed, "Unable to remove old cloud backups"))
                }
                val next = rotate(previous.copy(retired = pending), summary, reset)
                val bytes = encodeIndex(next)
                require(bytes.size <= MAX_INDEX_BYTES)
                // A lost response may still mean the server committed this manifest.
                keepArchive = true
                client.putBytes(config, INDEX, bytes, "application/json; charset=utf-8", condition)
                    .onFailure { if (it is WebDavClientException && it.status != null && it.status in 400..499) keepArchive = false }
                    .getOrThrow()
                list(config).also {
                    if (it.copy(etag = null) != next) throw BackupConflictException()
                }
            } finally {
                if (lock != null) withContext(NonCancellable) { client.unlock(lock) }
            }
            for (id in published.retired - previous.retired.toSet()) client.delete(folder, name(id))
            return published
        } catch (e: WebDavClientException) {
            if (e.status != 412) throw e
            throw BackupConflictException()
        } finally {
            if (uploaded && !keepArchive) withContext(NonCancellable) { client.delete(folder, file) }
        }
    }

    private fun rotate(previous: CloudIndex, summary: BackupSummary, reset: Boolean): CloudIndex {
        val current = previous.backups.firstOrNull()
        val generation = if (reset || current == null) UUID.randomUUID().toString() else previous.generation
        val replace = current != null && !reset && !summary.manual && !current.manual &&
            current.createdAt / DAY == summary.createdAt / DAY
        val keep = listOf(summary) + previous.backups.drop(if (replace) 1 else 0).take(2)
        val obsolete = previous.backups.filterNot { it in keep }.map { it.id }
        return CloudIndex(generation, keep, retired = previous.retired + obsolete)
    }

    private fun folder(config: ResolvedWebDavCredentials) =
        config.copy(remotePath = config.remotePath.trim().trimEnd('/') + "/backups")

    private fun name(id: String) = "yuuka-${checkedId(id)}.zip"

    private fun checkedId(id: String) = id.also { require(UUID.fromString(it).toString() == it) }

    private fun validate(summary: BackupSummary) {
        checkedId(summary.id)
        require(summary.createdAt > 0 && summary.size in 1L..BackupArchive.MAX_BYTES.toLong())
        require(summary.sha256.matches(Regex("[a-f0-9]{64}")))
        require(summary.accounts >= 0 && summary.counts.values.all { it >= 0 })
    }

    private fun encodeIndex(index: CloudIndex): ByteArray {
        val items = JSONArray()
        for (item in index.backups) {
            val counts = JSONObject()
            for ((part, count) in item.counts) counts.put(part.name, count)
            items.put(
                JSONObject().put("id", item.id).put("createdAt", item.createdAt)
                    .put("device", item.device).put("size", item.size).put("sha256", item.sha256)
                    .put("encrypted", item.encrypted).put("accounts", item.accounts)
                    .put("counts", counts).put("manual", item.manual),
            )
        }
        return JSONObject().put("format", FORMAT).put("generation", index.generation)
            .put("backups", items).put("retired", JSONArray(index.retired)).toString().encodeToByteArray()
    }

    private fun decodeSummary(item: JSONObject): BackupSummary {
        val counts = item.getJSONObject("counts")
        return BackupSummary(
            id = item.getString("id"),
            createdAt = item.getLong("createdAt"),
            device = item.getString("device"),
            size = item.getLong("size"),
            sha256 = item.getString("sha256"),
            encrypted = item.getBoolean("encrypted"),
            accounts = item.getInt("accounts"),
            counts = counts.keys().asSequence().associate { BackupPart.valueOf(it) to counts.getInt(it) },
            manual = item.getBoolean("manual"),
        ).also(::validate)
    }

    private companion object {
        const val INDEX = "manifest.json"
        const val FORMAT = "yuuka-backups-v1"
        const val MAX_INDEX_BYTES = 128 * 1024
        const val MAX_RETIRED = 3
        const val DAY = 86_400_000L
    }
}
