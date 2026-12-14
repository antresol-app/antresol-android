package app.antresol.core.cache

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID

/**
 * The server's JSON answers of the main screens, kept on disk so a screen opens at once with what it showed last time
 * and still shows it when the server cannot be reached (see [ResponseCache]).
 *
 * Every answer belongs to an owner (a profile on a server, [ResponseCache.ownerOf]): each owner has a folder of its own
 * under [dir] and is only ever read with its own token, so one profile never sees another's answers. Names on disk are
 * hashes; the first line of a file is its key (`path?query` and the language), the rest the body.
 *
 * At most [maxBytes] are kept: the least recently read or written answers go first. A body over a quarter of that is
 * not kept at all (it would push everything else out). Writes go to a temporary file that is then moved over the old
 * one, so a crash never leaves half an answer. All file work runs on [io].
 */
class JsonCache(
    private val dir: File,
    val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** [ownerHash]: the owner's folder name, as live entries and those read back from disk both know it. */
    private class Entry(val ownerHash: String, val key: String, val file: File, var bytes: Long)

    private val lock = Any()

    /** Least recently used first; read from [dir] at the first call. */
    private var index: LinkedHashMap<String, Entry>? = null
    private var total = 0L

    /** The body kept for [key] of [owner], or null. */
    suspend fun read(owner: String, key: String): String? = withContext(io) {
        synchronized(lock) {
            val entries = entries()
            val id = id(owner, key)
            val entry = entries[id] ?: return@synchronized null
            val text = try {
                entry.file.readText()
            } catch (_: IOException) {
                drop(id)
                return@synchronized null
            }
            val newline = text.indexOf('\n')
            if (newline < 0 || text.substring(0, newline) != key) {
                drop(id)
                return@synchronized null
            }
            // Read again later than the rest: it survives a restart's ordering too.
            entry.file.setLastModified(clock())
            text.substring(newline + 1)
        }
    }

    /** Keeps [body] as the answer for [key] of [owner], replacing an older one. */
    suspend fun write(owner: String, key: String, body: String) = withContext(io) {
        val content = key.replace('\n', ' ') + "\n" + body
        val bytes = content.toByteArray(Charsets.UTF_8)
        synchronized(lock) {
            val entries = entries()
            val id = id(owner, key)
            if (bytes.size > maxBytes / 4) {
                drop(id)
                return@synchronized
            }
            val folder = File(dir, hash(owner)).apply { mkdirs() }
            val target = File(folder, hash(key) + SUFFIX)
            val temp = File(folder, ".tmp-" + UUID.randomUUID())
            try {
                temp.writeBytes(bytes)
                move(temp, target)
            } catch (e: IOException) {
                temp.delete()
                return@synchronized
            }
            target.setLastModified(clock())
            entries.remove(id)?.let { total -= it.bytes }
            entries[id] = Entry(hash(owner), key, target, target.length())
            total += target.length()
            trim()
        }
    }

    /** Forgets the answers of [owner] whose key [matches]. */
    suspend fun remove(owner: String, matches: (key: String) -> Boolean) = withContext(io) {
        synchronized(lock) {
            val ownerHash = hash(owner)
            entries().entries.filter { it.value.ownerHash == ownerHash && matches(it.value.key) }.map { it.key }.forEach(::drop)
        }
    }

    /** Forgets everything of [owner] (signed out, its profile gone from this device). */
    suspend fun removeOwner(owner: String) = withContext(io) {
        synchronized(lock) {
            val ownerHash = hash(owner)
            entries().entries.filter { it.value.ownerHash == ownerHash }.map { it.key }.forEach(::drop)
            File(dir, hash(owner)).deleteRecursively()
        }
    }

    /** Forgets every answer of every owner. */
    suspend fun clear() = withContext(io) {
        synchronized(lock) {
            dir.listFiles()?.forEach { it.deleteRecursively() }
            index = LinkedHashMap(16, 0.75f, true)
            total = 0
        }
    }

    /** What the kept answers take on disk. */
    suspend fun sizeBytes(): Long = withContext(io) { synchronized(lock) { entries(); total } }

    /** The index, read from disk the first time: each owner folder's files, least recently used first. */
    private fun entries(): LinkedHashMap<String, Entry> {
        index?.let { return it }
        val found = ArrayList<Pair<Long, Entry>>()
        dir.listFiles()?.filter { it.isDirectory }?.forEach { folder ->
            folder.listFiles()?.forEach { file ->
                if (!file.name.endsWith(SUFFIX)) {
                    file.delete() // a temporary file a crash left
                    return@forEach
                }
                val key = runCatching { file.bufferedReader().use { it.readLine() } }.getOrNull()
                if (key == null) {
                    file.delete()
                    return@forEach
                }
                found += file.lastModified() to Entry(folder.name, key, file, file.length())
            }
        }
        val map = LinkedHashMap<String, Entry>(16, 0.75f, true)
        total = 0
        found.sortedBy { it.first }.forEach { (_, entry) ->
            map[entry.ownerHash + "/" + hash(entry.key)] = entry
            total += entry.bytes
        }
        index = map
        trim()
        return map
    }

    private fun id(owner: String, key: String) = hash(owner) + "/" + hash(key)

    private fun drop(id: String) {
        val entry = index?.remove(id) ?: return
        total -= entry.bytes
        entry.file.delete()
    }

    private fun trim() {
        val map = index ?: return
        while (total > maxBytes && map.isNotEmpty()) drop(map.keys.first())
    }

    private fun move(from: File, to: File) {
        try {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    companion object {
        /** About 20 MB: a few hundred pages of the library, small beside the pictures' 256 MB. */
        const val DEFAULT_MAX_BYTES = 20L * 1024 * 1024

        private const val SUFFIX = ".json"

        internal fun hash(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }.take(32)
    }
}
