package com.twentygx.tgxcode.data.install

import com.twentygx.tgxcode.core.AppJson
import kotlinx.serialization.Serializable
import java.io.File

/**
 * The APKs this phone has downloaded and not finished with.
 *
 * An install that fails or is dismissed on the phone used to take its APK with it, so
 * a prompt swiped away by accident meant downloading the whole thing again. Now the
 * file stays, ready for a **Retry install** that touches no network, until one of:
 * it installs, a newer build of the same package arrives, the user discards it, or
 * [RETENTION_MILLIS] have passed since it was first downloaded.
 *
 * **Where.** Handed a directory under `noBackupFilesDir` by [PhoneInstaller]: app-private
 * and never evicted. `cacheDir` was the old home, and Android may empty it whenever
 * storage runs short, which would quietly break the week this promises. The cost is
 * that the bytes count against the app's storage until the sweep, which is why the
 * size is shown on the Phone Installs screen.
 *
 * Plain files and a small `<id>.json` beside each, so no database is needed and the
 * sweep can run from anywhere — the periodic job, the service, an app start — without
 * the app's stores being up. [clock] is injectable so the week is testable.
 *
 * A file with no metadata is a download in progress (or one cut off): it is not "kept"
 * and is only swept, much later, if it was abandoned.
 */
class ApkVault(
    private val dir: File,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** What is remembered about one kept APK. */
    @Serializable
    data class Kept(
        val id: String,
        val packageName: String,
        val versionName: String? = null,
        /** What to call it: the app's own name when the APK gave one. */
        val label: String = "",
        /** Epoch ms of the first complete download — never moved by a retry. */
        val downloadedAt: Long,
    )

    /** A kept APK as the UI shows it. */
    data class Entry(val kept: Kept, val bytes: Long) {
        val id: String get() = kept.id
    }

    fun file(id: String): File = File(dir, "$id.apk")

    private fun meta(id: String): File = File(dir, "$id.json")

    /**
     * Mark [id]'s file as a complete, verified download worth keeping. The first call
     * fixes [Kept.downloadedAt]; calling it again for the same id (a retry that
     * re-verified the file) keeps the original time, so retrying cannot extend the week.
     */
    fun keep(id: String, packageName: String, versionName: String?, label: String): Kept {
        dir.mkdirs()
        val downloadedAt = read(id)?.downloadedAt ?: clock()
        val kept = Kept(id, packageName, versionName, label, downloadedAt)
        // Written whole and renamed, so a process killed mid-write leaves the old
        // metadata or none rather than half of it.
        val tmp = File(dir, "$id.json.tmp")
        tmp.writeText(AppJson.encodeToString(Kept.serializer(), kept))
        if (!tmp.renameTo(meta(id))) {
            meta(id).delete()
            tmp.renameTo(meta(id))
        }
        return kept
    }

    /** [id] as kept, only while its file is really there. */
    fun get(id: String): Entry? {
        val kept = read(id) ?: return null
        val file = file(id)
        return if (file.isFile) Entry(kept, file.length()) else null
    }

    /** Every kept APK, newest download first. */
    fun list(): List<Entry> =
        dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty()
            .mapNotNull { get(it.name.removeSuffix(".json")) }
            .sortedByDescending { it.kept.downloadedAt }

    fun totalBytes(): Long = list().sumOf { it.bytes }

    /** Forget [id] and delete its file, kept or partial. */
    fun delete(id: String) {
        file(id).delete()
        meta(id).delete()
        File(dir, "$id.json.tmp").delete()
    }

    /**
     * A newer build of [packageName] is arriving as [newId]: the kept ones for the same
     * package are the older builds, and nothing would ever install them again.
     * Returns the ids removed.
     */
    fun supersede(packageName: String, newId: String): List<String> =
        list().filter { it.kept.packageName == packageName && it.id != newId }
            .map { it.id }
            .onEach(::delete)

    /**
     * The periodic cleanup: delete what was downloaded more than [RETENTION_MILLIS]
     * ago and never installed (installing deletes it at once, so what is still here
     * is by definition one that was not), plus orphans — a file with no metadata that
     * nothing has written to for that long, or metadata with no file.
     *
     * [inHand] is what an install is working on right now; it is left alone however old.
     * Returns the ids removed.
     */
    fun sweep(inHand: Set<String> = emptySet()): List<String> {
        val now = clock()
        val removed = mutableListOf<String>()
        for (entry in list()) {
            if (entry.id in inHand) continue
            if (now - entry.kept.downloadedAt >= RETENTION_MILLIS) {
                delete(entry.id)
                removed += entry.id
            }
        }
        for (file in dir.listFiles().orEmpty()) {
            val id = file.name.substringBefore('.')
            if (id in inHand || !file.isFile) continue
            val orphan = when {
                file.name.endsWith(".json") -> !file(id).isFile
                file.name.endsWith(".apk") -> !meta(id).isFile && now - file.lastModified() >= RETENTION_MILLIS
                else -> now - file.lastModified() >= RETENTION_MILLIS
            }
            if (orphan) {
                file.delete()
                removed += id
            }
        }
        return removed.distinct()
    }

    private fun read(id: String): Kept? =
        runCatching { AppJson.decodeFromString(Kept.serializer(), meta(id).readText()) }.getOrNull()

    companion object {
        /** A week from the first download. */
        const val RETENTION_MILLIS = 7L * 24 * 60 * 60 * 1000

        /** When [kept] will be swept, for "clears in N days". */
        fun expiresAt(kept: Kept): Long = kept.downloadedAt + RETENTION_MILLIS
    }
}
