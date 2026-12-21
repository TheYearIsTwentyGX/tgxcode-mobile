package com.twentygx.tgxcode.data.attach

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Where a camera capture is written, and how it is named and swept.
 *
 * `ActivityResultContracts.TakePicture` needs a URI the camera app can write to, which
 * for a private app is a `FileProvider` URI into the cache dir (`res/xml/file_paths.xml`).
 * What comes back is then an ordinary URI like a picked photo's, and goes through the
 * same stage, re-encode and upload as one — see `AttachmentSource`.
 */
object CameraCapture {

    private const val DIR = "camera"
    private const val PREFIX = "photo-"

    /** The provider's authority; it must match the manifest's `${applicationId}.fileprovider`. */
    private fun authority(context: Context) = context.packageName + ".fileprovider"

    /**
     * A fresh, empty file for the camera to fill. Old captures are swept first, so the
     * cache does not keep every photo ever taken: a capture is only needed until it has
     * uploaded, or — on the New tab, which holds files until Start — until the form is done.
     */
    fun newFile(context: Context, now: Long = System.currentTimeMillis()): File {
        val dir = File(context.cacheDir, DIR).apply { mkdirs() }
        dir.listFiles()?.filter { isStaleCapture(it.name, it.lastModified(), now) }?.forEach { it.delete() }
        return File(dir, captureName(now)).also { it.createNewFile() }
    }

    fun uriFor(context: Context, file: File): Uri = FileProvider.getUriForFile(context, authority(context), file)

    /** Whether some app can take a photo for us; without one the menu does not offer Camera. */
    fun available(context: Context): Boolean =
        Intent(MediaStore.ACTION_IMAGE_CAPTURE).resolveActivity(context.packageManager) != null
}

/**
 * `photo-20261221-141530.jpg`: sortable, and says what it is in the chip, where the
 * camera's own name for it would not exist. The time zone is a parameter so a test can
 * pin it; the phone's own is what a person expects to read.
 */
internal fun captureName(now: Long, zone: TimeZone = TimeZone.getDefault()): String {
    val format = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).apply { timeZone = zone }
    return "photo-${format.format(Date(now))}.jpg"
}

/** How long a capture is kept: long enough for a form left half-filled overnight. */
internal const val CAPTURE_KEEP_MS = 24L * 60 * 60 * 1000

/** A file in the capture folder that is ours to delete: named like a capture and past its keep. */
internal fun isStaleCapture(name: String, lastModified: Long, now: Long): Boolean =
    name.startsWith("photo-") && now - lastModified > CAPTURE_KEEP_MS
