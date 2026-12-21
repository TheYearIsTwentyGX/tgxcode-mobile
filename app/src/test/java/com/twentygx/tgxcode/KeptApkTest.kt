package com.twentygx.tgxcode

import android.content.pm.PackageInstaller
import com.twentygx.tgxcode.data.install.ApkVault
import com.twentygx.tgxcode.data.install.PhoneInstallRules
import com.twentygx.tgxcode.data.install.PhoneInstallRules.KeptRetry
import com.twentygx.tgxcode.data.model.PhoneInstall
import com.twentygx.tgxcode.data.model.PhoneInstallState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.MessageDigest

/**
 * Failed installs keep their APK: how long, what clears it, and that a retry installs
 * from that file without a download.
 */
class KeptApkTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val day = 24L * 60 * 60 * 1000
    private var now = 1_000_000_000_000L
    private fun vault() = ApkVault(tmp.newFolder("vault"), clock = { now })

    private fun ApkVault.put(id: String, pkg: String = "com.x.$id", bytes: String = "apk-$id"): ApkVault.Kept {
        file(id).apply { parentFile?.mkdirs() }.writeText(bytes)
        return keep(id, pkg, "1.0", "App $id")
    }

    private fun sha(text: String) =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun record(
        id: String = "a",
        state: String = PhoneInstallState.FAILED,
        size: Long = 0,
        sha256: String = "",
    ) = PhoneInstall(id = id, state = state, size = size, sha256 = sha256)

    // ---------------------------------------------------------------- retention

    @Test
    fun `a kept APK is there with its size, until a week has passed`() {
        val vault = vault()
        vault.put("a", bytes = "12345")
        assertEquals(5L, vault.get("a")?.bytes)

        now += 7 * day - 1
        assertTrue(vault.sweep().isEmpty())
        assertNotNull(vault.get("a"))

        now += 1
        assertEquals(listOf("a"), vault.sweep())
        assertNull(vault.get("a"))
        assertFalse(vault.file("a").exists())
    }

    @Test
    fun `the week runs from the first download, not from a retry`() {
        val vault = vault()
        vault.put("a")
        now += 5 * day
        // A retry re-verifies the file and keeps it again.
        val again = vault.keep("a", "com.x.a", "1.0", "App a")
        assertEquals(1_000_000_000_000L, again.downloadedAt)

        now += 2 * day
        assertEquals(listOf("a"), vault.sweep())
    }

    @Test
    fun `the sweep takes the old and leaves the new`() {
        val vault = vault()
        vault.put("old")
        now += 6 * day
        vault.put("new")
        now += 2 * day
        assertEquals(listOf("old"), vault.sweep())
        assertEquals(listOf("new"), vault.list().map { it.id })
    }

    @Test
    fun `an install in hand is not swept however old`() {
        val vault = vault()
        vault.put("a")
        now += 30 * day
        assertTrue(vault.sweep(inHand = setOf("a")).isEmpty())
        assertNotNull(vault.get("a"))
    }

    @Test
    fun `a download with no metadata is left alone until it is a week stale`() {
        val vault = vault()
        val partial = vault.file("p").apply { parentFile?.mkdirs(); writeText("half") }
        partial.setLastModified(now)
        assertTrue(vault.sweep().isEmpty())
        assertTrue(partial.exists())
        assertTrue(vault.list().isEmpty())

        now += 8 * day
        assertEquals(listOf("p"), vault.sweep())
        assertFalse(partial.exists())
    }

    @Test
    fun `metadata whose file is gone is cleaned up`() {
        val vault = vault()
        vault.put("a")
        vault.file("a").delete()
        assertNull(vault.get("a"))
        vault.sweep()
        assertTrue(vault.list().isEmpty())
    }

    @Test
    fun `installed, removed or superseded deletes the file now`() {
        val vault = vault()
        vault.put("installed")
        vault.delete("installed")
        assertNull(vault.get("installed"))
        assertFalse(vault.file("installed").exists())

        vault.put("v1", pkg = "com.same")
        vault.put("other", pkg = "com.other")
        vault.put("v2", pkg = "com.same")
        assertEquals(listOf("v1"), vault.supersede("com.same", newId = "v2"))
        assertEquals(setOf("v2", "other"), vault.list().map { it.id }.toSet())
    }

    @Test
    fun `the total is what the screen shows`() {
        val vault = vault()
        vault.put("a", bytes = "123")
        vault.put("b", bytes = "4567")
        assertEquals(7L, vault.totalBytes())
    }

    // ---------------------------------------------------------------- what is kept

    @Test
    fun `a dismissed prompt keeps the APK, a corrupt or incompatible one does not`() {
        val aborted = PhoneInstallRules.outcomeOf(PackageInstaller.STATUS_FAILURE_ABORTED, null, "App")
        assertEquals(PhoneInstallState.FAILED, aborted.state)
        assertTrue(aborted.keepApk)

        for (status in listOf(
            PackageInstaller.STATUS_FAILURE_BLOCKED,
            PackageInstaller.STATUS_FAILURE_CONFLICT,
            PackageInstaller.STATUS_FAILURE_STORAGE,
            PackageInstaller.STATUS_FAILURE_TIMEOUT,
            PackageInstaller.STATUS_FAILURE,
        )) {
            assertTrue("status $status", PhoneInstallRules.outcomeOf(status, null, "App").keepApk)
        }
        assertTrue(
            PhoneInstallRules.outcomeOf(PackageInstaller.STATUS_FAILURE_CONFLICT, "INSTALL_FAILED_UPDATE_INCOMPATIBLE", "App").keepApk,
        )
        assertFalse(PhoneInstallRules.outcomeOf(PackageInstaller.STATUS_FAILURE_INVALID, null, "App").keepApk)
        assertFalse(PhoneInstallRules.outcomeOf(PackageInstaller.STATUS_FAILURE_INCOMPATIBLE, null, "App").keepApk)
        assertFalse(PhoneInstallRules.outcomeOf(PackageInstaller.STATUS_SUCCESS, null, "App").keepApk)
    }

    // ---------------------------------------------------------------- retry

    @Test
    fun `retry reuses the file when it still matches, and says installing`() {
        val vault = vault()
        vault.put("a", bytes = "the apk")
        val file = vault.file("a")
        val before = file.readBytes()

        val plan = PhoneInstallRules.planKeptRetry(
            record(size = file.length(), sha256 = sha("the apk")),
            fileBytes = file.length(),
            fileSha256 = sha("the apk"),
            packageName = "com.x.a",
            versionName = "1.0",
        )

        val reinstall = plan as KeptRetry.Reinstall
        assertEquals(PhoneInstallState.INSTALLING, reinstall.report?.state)
        assertEquals("com.x.a", reinstall.report?.packageName)
        // Nothing downloaded, nothing rewritten: the same bytes are what is installed.
        assertTrue(before.contentEquals(file.readBytes()))
        assertNotNull(vault.get("a"))
    }

    @Test
    fun `retry is not fooled by a short or altered file`() {
        val short = PhoneInstallRules.planKeptRetry(record(size = 100), 40, null, null, null)
        assertTrue(short is KeptRetry.Damaged)

        val altered = PhoneInstallRules.planKeptRetry(record(sha256 = sha("good")), 4, sha("evil"), null, null)
        assertTrue(altered is KeptRetry.Damaged)
    }

    @Test
    fun `retry checks only what the bridge gave`() {
        // No size, no sha256: nothing to check against, and the file was verified on arrival.
        val plan = PhoneInstallRules.planKeptRetry(record(size = 0, sha256 = ""), 40, sha("x"), null, null)
        assertTrue(plan is KeptRetry.Reinstall)

        val sizeOnly = PhoneInstallRules.planKeptRetry(record(size = 40), 40, sha("x"), null, null)
        assertTrue(sizeOnly is KeptRetry.Reinstall)
    }

    @Test
    fun `retry follows what the contract lets a phone say`() {
        // failed -> installing is allowed, also after the bridge expired its own copy.
        assertEquals(PhoneInstallState.INSTALLING, PhoneInstallRules.reportFor(PhoneInstallState.FAILED))
        assertEquals(PhoneInstallState.INSTALLING, PhoneInstallRules.reportFor(PhoneInstallState.NEEDS_ACTION))
        // cancelled accepts only `installed` or `cancelled`.
        assertNull(PhoneInstallRules.reportFor(PhoneInstallState.CANCELLED))

        for (state in listOf(PhoneInstallState.INSTALLED, PhoneInstallState.CANCELLED, PhoneInstallState.PENDING, PhoneInstallState.DOWNLOADING)) {
            assertTrue(state, PhoneInstallRules.planKeptRetry(record(state = state), 1, null, null, null) is KeptRetry.Refuse)
        }
    }

    @Test
    fun `Retry install is offered for a failed row with a file, and only then`() {
        assertTrue(PhoneInstallRules.canRetryKept(record(state = PhoneInstallState.FAILED), kept = true))
        assertFalse(PhoneInstallRules.canRetryKept(record(state = PhoneInstallState.FAILED), kept = false))
        assertFalse(PhoneInstallRules.canRetryKept(record(state = PhoneInstallState.INSTALLED), kept = true))
    }

    // ---------------------------------------------------------------- the badge

    @Test
    fun `the shortcut shows a dot for a tap waiting or a retryable failure`() {
        assertFalse(PhoneInstallRules.needsAttention(null, emptySet()))
        assertFalse(PhoneInstallRules.needsAttention(listOf(record("a", PhoneInstallState.INSTALLED)), setOf("a")))
        // Failed with nothing to retry from: the desktop's Retry exists, but this is about the phone.
        assertFalse(PhoneInstallRules.needsAttention(listOf(record("a", PhoneInstallState.FAILED)), emptySet()))
        assertTrue(PhoneInstallRules.needsAttention(listOf(record("a", PhoneInstallState.FAILED)), setOf("a")))
        assertTrue(PhoneInstallRules.needsAttention(listOf(record("a", PhoneInstallState.NEEDS_ACTION)), emptySet()))
    }
}
