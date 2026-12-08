package org.ouver.core.datacopy

import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * The data copy file (M11): one zip the user saves and loads through Android's file picker.
 *
 * Its first entry is [MANIFEST], plain text naming the app, the file's schema, each part's own version
 * and the size and SHA-256 of every other entry. A file is read only after the manifest says it is
 * Ouver's and of a schema this build knows, and it is kept only when every entry matches the manifest.
 * Entries live under four roots: `db/` (database files), `prefs/` (settings), `trainer/` and
 * `dictionary/` (recordings). Downloaded language models are never in a copy.
 */
object DataCopyFormat {
    const val APP_ID = "org.ouver.app"

    /**
     * The file's own layout. Version 1 is the first (M11). Version 2 (M09d) adds the trainer's best
     * takes under `trainer/best/<language>/<exercise id>.wav`; older files are migrated in [migrate].
     */
    const val SCHEMA = 2
    const val MANIFEST = "manifest.txt"
    private const val MAGIC = "ouver-data-copy"

    val ROOTS = listOf("db/", "prefs/", "trainer/", "dictionary/")

    /** Limits that keep a hostile or damaged file from filling the phone. */
    const val MAX_ENTRIES = 20_000
    const val MAX_MANIFEST_BYTES = 4L * 1024 * 1024
    const val MAX_TOTAL_BYTES = 4L * 1024 * 1024 * 1024

    data class FileSum(val size: Long, val sha256: String)

    data class Manifest(
        val appId: String,
        val schema: Int,
        val createdMs: Long,
        val appVersion: String,
        /** Each part's own format version: a database's Room version, the trainer progress schema. */
        val parts: Map<String, Int>,
        /** What the review before loading shows: dictionary words, learned words, voices and so on. */
        val counts: Map<String, Int>,
        /** Every entry except the manifest, by path. */
        val files: Map<String, FileSum>,
    ) {
        val totalBytes: Long get() = files.values.sumOf { it.size }
    }

    /** Why a file is refused. The screen turns each into a plain message. */
    enum class Refusal {
        /** Not a zip, or a zip with no manifest: not an Ouver copy at all. */
        NOT_A_COPY,
        OTHER_APP,
        NEWER,
        /** Cut off, changed, or with entries the manifest does not list. */
        DAMAGED,
        TOO_LARGE,
    }

    class Refused(val reason: Refusal, message: String) : IOException(message)

    /** A path is safe when it stays inside one of the four roots: no `..`, no absolute path, no backslash. */
    fun safePath(path: String): Boolean {
        if (path.isEmpty() || path.length > 512 || path.startsWith("/") || '\\' in path || '\u0000' in path) return false
        if (ROOTS.none { path.startsWith(it) && path.length > it.length }) return false
        return path.split('/').none { it.isEmpty() || it == "." || it == ".." }
    }

    fun encode(m: Manifest): String = buildString {
        append(MAGIC).append('\n')
        append("app=").append(m.appId).append('\n')
        append("schema=").append(m.schema).append('\n')
        append("created=").append(m.createdMs).append('\n')
        append("appVersion=").append(m.appVersion).append('\n')
        m.parts.toSortedMap().forEach { (k, v) -> append("part.").append(k).append('=').append(v).append('\n') }
        m.counts.toSortedMap().forEach { (k, v) -> append("count.").append(k).append('=').append(v).append('\n') }
        m.files.toSortedMap().forEach { (path, s) -> append("file=").append(s.size).append(' ').append(s.sha256).append(' ').append(path).append('\n') }
    }

    /** Reads a manifest; throws [Refused] with NOT_A_COPY or DAMAGED when it cannot be trusted. */
    fun decode(text: String): Manifest {
        val lines = text.split('\n').filter { it.isNotEmpty() }
        if (lines.firstOrNull() != MAGIC) throw Refused(Refusal.NOT_A_COPY, "no data copy header")
        val fields = HashMap<String, String>()
        val parts = HashMap<String, Int>()
        val counts = HashMap<String, Int>()
        val files = HashMap<String, FileSum>()
        for (line in lines.drop(1)) {
            val eq = line.indexOf('=')
            if (eq <= 0) throw damaged("bad line")
            val key = line.substring(0, eq)
            val value = line.substring(eq + 1)
            when {
                key == "file" -> {
                    val bits = value.split(' ', limit = 3)
                    if (bits.size != 3) throw damaged("bad file line")
                    val size = bits[0].toLongOrNull()?.takeIf { it >= 0 } ?: throw damaged("bad size")
                    val sha = bits[1].takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } } ?: throw damaged("bad hash")
                    if (!safePath(bits[2])) throw damaged("unsafe path")
                    if (files.put(bits[2], FileSum(size, sha)) != null) throw damaged("path listed twice")
                }
                key.startsWith("part.") -> parts[key.removePrefix("part.")] = value.toIntOrNull() ?: throw damaged("bad part version")
                key.startsWith("count.") -> counts[key.removePrefix("count.")] = value.toIntOrNull() ?: throw damaged("bad count")
                else -> fields[key] = value
            }
        }
        if (files.size > MAX_ENTRIES) throw Refused(Refusal.TOO_LARGE, "too many entries")
        val m = Manifest(
            appId = fields["app"] ?: throw damaged("no app id"),
            schema = fields["schema"]?.toIntOrNull() ?: throw damaged("no schema"),
            createdMs = fields["created"]?.toLongOrNull() ?: throw damaged("no date"),
            appVersion = fields["appVersion"].orEmpty(),
            parts = parts, counts = counts, files = files,
        )
        if (m.totalBytes > MAX_TOTAL_BYTES) throw Refused(Refusal.TOO_LARGE, "too large")
        return m
    }

    /**
     * Checks who made the file before anything else is read: another app's file and a newer schema are
     * refused; an older schema is brought to [SCHEMA]. A schema below 1 can only come from a damaged file.
     */
    fun check(m: Manifest): Manifest {
        if (m.appId != APP_ID) throw Refused(Refusal.OTHER_APP, "made by ${m.appId}")
        if (m.schema > SCHEMA) throw Refused(Refusal.NEWER, "schema ${m.schema}")
        if (m.schema < 1) throw damaged("schema ${m.schema}")
        return migrate(m)
    }

    /**
     * Each step brings a manifest one schema forward. 1 to 2: a version 1 file has no best takes, and
     * its trainer progress (schema 3 or older) is migrated by the progress codec when the copy is
     * prepared, so only the number changes.
     */
    private val steps: Map<Int, (Manifest) -> Manifest> = mapOf(
        1 to { m -> m.copy(schema = 2) },
    )

    fun migrate(m: Manifest): Manifest {
        var cur = m
        while (cur.schema < SCHEMA) {
            val step = steps[cur.schema] ?: throw damaged("no migration from schema ${cur.schema}")
            cur = step(cur)
        }
        return cur
    }

    /**
     * Writes the copy: the manifest first, then every file of [files] from [root], each checked against
     * its sum while it is read, so a file that changed after it was hashed is never saved as whole.
     */
    fun write(out: OutputStream, manifest: Manifest, root: File) {
        val zip = ZipOutputStream(out)
        zip.putNextEntry(ZipEntry(MANIFEST))
        zip.write(encode(manifest).toByteArray(Charsets.UTF_8))
        zip.closeEntry()
        val buf = ByteArray(BUFFER)
        for ((path, sum) in manifest.files.toSortedMap()) {
            zip.putNextEntry(ZipEntry(path))
            val digest = MessageDigest.getInstance("SHA-256")
            var size = 0L
            FileInputStream(File(root, path)).use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    digest.update(buf, 0, n)
                    zip.write(buf, 0, n)
                    size += n
                }
            }
            if (size != sum.size || hex(digest.digest()) != sum.sha256) throw IOException("$path changed while it was saved")
            zip.closeEntry()
        }
        zip.finish()
        out.flush()
    }

    /**
     * Reads a copy into [dir] (which must be empty) and returns its checked manifest. Nothing outside
     * [dir] is touched; on any refusal the caller deletes [dir]. The manifest must come first, so a
     * file from another app or a newer build is refused before its contents are read.
     */
    fun read(input: InputStream, dir: File): Manifest {
        val zip = ZipInputStream(input)
        try {
            val first = zip.nextEntry ?: throw Refused(Refusal.NOT_A_COPY, "empty or not a zip")
            if (first.name != MANIFEST) throw Refused(Refusal.NOT_A_COPY, "no manifest")
            val manifest = check(decode(readLimited(zip, MAX_MANIFEST_BYTES).toString(Charsets.UTF_8)))
            val seen = HashSet<String>()
            val buf = ByteArray(BUFFER)
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val path = entry.name
                val sum = manifest.files[path] ?: throw damaged("unlisted entry")
                if (!seen.add(path)) throw damaged("entry twice")
                val target = File(dir, path)
                target.parentFile?.mkdirs()
                val digest = MessageDigest.getInstance("SHA-256")
                var size = 0L
                target.outputStream().use { out ->
                    while (true) {
                        val n = zip.read(buf)
                        if (n < 0) break
                        size += n
                        if (size > sum.size) throw damaged("entry longer than listed")
                        digest.update(buf, 0, n)
                        out.write(buf, 0, n)
                    }
                }
                if (size != sum.size || hex(digest.digest()) != sum.sha256) throw damaged("entry does not match")
            }
            if (seen.size != manifest.files.size) throw damaged("entries missing")
            return manifest
        } catch (e: Refused) {
            throw e
        } catch (e: ZipException) {
            throw damaged("zip: ${e.message}")
        } catch (e: java.io.EOFException) {
            throw damaged("cut off")
        } catch (e: IllegalArgumentException) {
            // ZipInputStream throws this on a malformed entry name.
            throw damaged("bad entry")
        }
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(BUFFER)
        FileInputStream(file).use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return hex(digest.digest())
    }

    /** The sums of every file under [root], by path relative to it with `/` separators. */
    fun sums(root: File): Map<String, FileSum> =
        root.walkTopDown().filter { it.isFile }.associate { f ->
            f.relativeTo(root).invariantSeparatorsPath to FileSum(f.length(), sha256(f))
        }

    private fun readLimited(input: InputStream, limit: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(BUFFER)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > limit) throw Refused(Refusal.TOO_LARGE, "manifest too large")
        }
        return out.toByteArray()
    }

    private fun damaged(why: String) = Refused(Refusal.DAMAGED, why)

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    private const val BUFFER = 64 * 1024
}

/**
 * Safety copies: a data copy saved inside the app before every load or restore, so the data it
 * replaced can be brought back. The newest [KEEP] are kept. Names carry the time and the reason, so
 * the list needs no index file that could disagree with the folder.
 */
object SafetyCopies {
    const val KEEP = 3
    private val NAME = Regex("""safety-(\d{13})-(load|restore)\.zip""")

    enum class Reason(val tag: String) { LOAD("load"), RESTORE("restore") }

    data class Entry(val name: String, val createdMs: Long, val reason: Reason)

    fun name(createdMs: Long, reason: Reason) = "safety-%013d-%s.zip".format(createdMs, reason.tag)

    /** The safety copies among [names], newest first; other names are ignored. */
    fun list(names: Collection<String>): List<Entry> = names.mapNotNull { n ->
        val m = NAME.matchEntire(n) ?: return@mapNotNull null
        Entry(n, m.groupValues[1].toLong(), Reason.entries.first { it.tag == m.groupValues[2] })
    }.sortedByDescending { it.createdMs }

    /** The copies to delete so only the newest [KEEP] remain. */
    fun surplus(names: Collection<String>): List<String> = list(names).drop(KEEP).map { it.name }
}
