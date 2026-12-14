package app.antresol.core.cache

import app.antresol.core.cache.CachePolicy.Change
import app.antresol.core.cache.CachePolicy.Kind
import app.antresol.core.cache.CachePolicy.Shown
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
 * and still shows it when the server cannot be reached.
 *
 * Every answer belongs to an owner (a profile on a server): each owner has a folder of its own under [dir] and is only
 * ever read with its own token, so one profile never sees another's answers. Names on disk are hashes; a file's first
 * line is its key (`path?query` and the language), the second the items it shows ([CachePolicy.shown]), the rest the body.
 *
 * At most [maxBytes] and [maxEntries] are kept: the least recently read or written answers go first. A body over
 * [maxEntryBytes] is not kept at all (it would push out many small ones). Writes go to a temporary file that is then
 * moved over the old one, so a crash never leaves half an answer. All file work runs on [io].
 *
 * A write of this device forgets only the answers it can change ([invalidate], [CachePolicy.change]); an answer asked
 * before such a write ([stamp]) and received after it is not kept when the write could have changed it.
 */
class JsonCache(
    private val dir: File,
    val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
    val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    val maxEntryBytes: Long = DEFAULT_MAX_ENTRY_BYTES,
) {
    /** What a request saw of its owner when it was sent: see [write]. */
    data class Stamp internal constructor(internal val epoch: Int, internal val generation: Int)

    /** [ownerHash]: the owner's folder name, as live entries and those read back from disk both know it. */
    private class Entry(val ownerHash: String, val key: String, val kind: Kind?, val shown: Shown?, val file: File, var bytes: Long)

    private class Logged(val generation: Int, val change: Change, val affected: Set<Long>)

    private val lock = Any()

    /** Least recently used first; read from [dir] at the first call. */
    private var index: LinkedHashMap<String, Entry>? = null
    private var total = 0L

    /** Per owner hash: how many invalidations it had, and the latest of them. Bumped [epoch] by [clear]. */
    private val generations = HashMap<String, Int>()
    private val changes = HashMap<String, ArrayDeque<Logged>>()
    private var epoch = 0

    /** Taken when a kept answer is asked for; [write] gets it back. No file work. */
    fun stamp(owner: String): Stamp = synchronized(lock) { Stamp(epoch, generations[hash(owner)] ?: 0) }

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
            val first = text.indexOf('\n')
            val second = if (first < 0) -1 else text.indexOf('\n', first + 1)
            if (second < 0 || text.substring(0, first) != key) {
                drop(id)
                return@synchronized null
            }
            // Read again later than the rest: it survives a restart's ordering too.
            entry.file.setLastModified(clock())
            text.substring(second + 1)
        }
    }

    /**
     * Keeps [body] as the answer for [key] of [owner], replacing an older one, unless [stamp] (taken when it was asked
     * for) is older than an invalidation of the owner that could have changed it, or than [clear].
     */
    suspend fun write(owner: String, key: String, body: String, stamp: Stamp? = null) = withContext(io) {
        val kind = CachePolicy.kindOfKey(key)
        val shown = CachePolicy.shown(body, kind)
        val content = key.replace('\n', ' ') + "\n" + encode(shown) + "\n" + body
        val bytes = content.toByteArray(Charsets.UTF_8)
        val ownerHash = hash(owner)
        synchronized(lock) {
            if (stamp != null && !stillValid(ownerHash, stamp, kind, shown)) return@synchronized
            val entries = entries()
            val id = id(owner, key)
            if (bytes.size > maxEntryBytes) {
                drop(id)
                return@synchronized
            }
            val folder = File(dir, ownerHash).apply { mkdirs() }
            val target = File(folder, hash(key) + SUFFIX)
            val temp = File(folder, ".tmp-" + UUID.randomUUID())
            try {
                temp.writeBytes(bytes)
                move(temp, target)
            } catch (_: IOException) {
                temp.delete()
                return@synchronized
            }
            target.setLastModified(clock())
            entries.remove(id)?.let { total -= it.bytes }
            entries[id] = Entry(ownerHash, key, kind, shown, target, bytes.size.toLong())
            total += bytes.size
            trim()
        }
    }

    /** Whether an answer asked at [stamp] may still be kept: no invalidation since then covers it. */
    private fun stillValid(ownerHash: String, stamp: Stamp, kind: Kind?, shown: Shown): Boolean {
        if (stamp.epoch != epoch) return false
        val current = generations[ownerHash] ?: 0
        if (stamp.generation == current) return true
        val since = changes[ownerHash].orEmpty().filter { it.generation > stamp.generation }
        // Older than the invalidations still remembered, or one of them covers it.
        return since.size == current - stamp.generation && since.none { CachePolicy.hits(kind, shown, it.change, it.affected) }
    }

    /** Forgets what [change] (a write of this device went out) can have changed in [owner]'s answers. */
    suspend fun invalidate(owner: String, change: Change) {
        if (change.isEmpty) return
        withContext(io) {
            synchronized(lock) {
                val ownerHash = hash(owner)
                val mine = entries().entries.filter { it.value.ownerHash == ownerHash }
                // An episode's change is its series' too (the series' page, its guide, its card in the lists).
                val affected = HashSet(change.items)
                for (entry in mine) {
                    val parents = entry.value.shown?.parents ?: continue
                    for (id in change.items) parents[id]?.let(affected::add)
                }
                val generation = (generations[ownerHash] ?: 0) + 1
                generations[ownerHash] = generation
                val log = changes.getOrPut(ownerHash) { ArrayDeque() }
                log.addLast(Logged(generation, change, affected))
                while (log.size > KEPT_CHANGES) log.removeFirst()
                mine.filter { CachePolicy.hits(it.value.kind, it.value.shown, change, affected) }.forEach { drop(it.key) }
                if (change.everything) File(dir, ownerHash).deleteRecursively()
            }
        }
    }

    /** Forgets everything of [owner] (signed out, its profile gone from this device); an answer in flight is not kept. */
    suspend fun removeOwner(owner: String) = invalidate(owner, Change.ALL)

    /** Forgets every answer of every owner; no answer in flight is kept. */
    suspend fun clear() = withContext(io) {
        synchronized(lock) {
            epoch++
            generations.clear()
            changes.clear()
            dir.listFiles()?.forEach { it.deleteRecursively() }
            index = LinkedHashMap(16, 0.75f, true)
            total = 0
        }
    }

    /** What the kept answers take on disk. */
    suspend fun sizeBytes(): Long = withContext(io) { synchronized(lock) { entries(); total } }

    /** How many answers are kept. */
    suspend fun count(): Int = withContext(io) { synchronized(lock) { entries().size } }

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
                val head = runCatching { file.bufferedReader().use { it.readLine() to it.readLine() } }.getOrNull()
                if (head?.first == null || head.second == null) {
                    file.delete()
                    return@forEach
                }
                val key = head.first!!
                val entry = Entry(folder.name, key, CachePolicy.kindOfKey(key), decode(head.second!!), file, file.length())
                found += file.lastModified() to entry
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
        while ((total > maxBytes || map.size > maxEntries) && map.isNotEmpty()) drop(map.keys.first())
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
        const val DEFAULT_MAX_ENTRIES = 400
        const val DEFAULT_MAX_ENTRY_BYTES = 4L * 1024 * 1024

        /** The invalidations of an owner remembered for answers in flight; an answer older than all of them is not kept. */
        private const val KEPT_CHANGES = 64

        private const val SUFFIX = ".json"

        internal fun hash(text: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            val out = StringBuilder(32)
            for (i in 0 until 16) {
                val b = digest[i].toInt() and 0xff
                out.append(HEX[b ushr 4]).append(HEX[b and 0x0f])
            }
            return out.toString()
        }

        private const val HEX = "0123456789abcdef"

        /** The second line of a file: `ids|episode:series,…`. */
        internal fun encode(shown: Shown): String =
            shown.ids.joinToString(",") + "|" + shown.parents.entries.joinToString(",") { "${it.key}:${it.value}" }

        /** Null for a line of another shape: any item's change forgets that answer. */
        internal fun decode(line: String): Shown? {
            val bar = line.indexOf('|')
            if (bar < 0) return null
            return try {
                val ids = line.substring(0, bar).split(',').filter { it.isNotEmpty() }.map { it.toLong() }.toSet()
                val parents = line.substring(bar + 1).split(',').filter { it.isNotEmpty() }.associate {
                    val (a, b) = it.split(':')
                    a.toLong() to b.toLong()
                }
                Shown(ids, parents)
            } catch (_: Exception) {
                null
            }
        }
    }
}
