package com.pesobudget.app.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID

data class StoredReceipt(val localPath: String, val mimeType: String)

/**
 * Receipt images in app-private storage. Paths are kept relative to the files directory so
 * they stay valid after a restore on another device.
 */
class AttachmentStore(private val context: Context) {
    private val filesDir: File get() = context.filesDir
    val receiptsDir: File get() = File(filesDir, RECEIPTS)

    fun file(localPath: String): File = File(filesDir, localPath)

    fun thumbnailFile(localPath: String): File =
        File(filesDir, "$RECEIPTS/$THUMBNAILS/${File(localPath).nameWithoutExtension}.jpg")

    /** An empty file in the cache for the camera app to write into. */
    fun newCameraFile(): File {
        val dir = File(context.cacheDir, CAMERA).apply { mkdirs() }
        return File(dir, "${UUID.randomUUID()}.jpg")
    }

    /** Copies a picked image into private storage; the source URI is not kept. */
    suspend fun importFrom(uri: Uri): StoredReceipt = withContext(Dispatchers.IO) {
        val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("The image could not be opened")
        store(input, mime)
    }

    suspend fun importCameraFile(file: File): StoredReceipt = withContext(Dispatchers.IO) {
        try {
            if (file.length() == 0L) throw IOException("The camera did not return a photo")
            store(file.inputStream(), "image/jpeg")
        } finally {
            file.delete()
        }
    }

    private fun store(input: InputStream, mime: String): StoredReceipt {
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "jpg"
        val localPath = "$RECEIPTS/${UUID.randomUUID()}.$extension"
        val target = file(localPath)
        receiptsDir.mkdirs()
        try {
            input.use { source -> target.outputStream().use { source.copyTo(it) } }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(target.path, bounds)
            if (bounds.outWidth <= 0) throw IOException("That file is not a supported image")
        } catch (e: IOException) {
            target.delete()
            throw e
        }
        createThumbnail(localPath)
        return StoredReceipt(localPath, mime)
    }

    /** Best effort: the full image is shown if a thumbnail cannot be made. */
    fun createThumbnail(localPath: String) {
        val source = file(localPath)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= THUMBNAIL_SIZE) sample *= 2
        val bitmap = BitmapFactory.decodeFile(
            source.path,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return
        val upright = rotate(bitmap, source)
        val target = thumbnailFile(localPath)
        target.parentFile?.mkdirs()
        runCatching {
            target.outputStream().use { upright.compress(Bitmap.CompressFormat.JPEG, 80, it) }
        }
    }

    private fun rotate(bitmap: Bitmap, source: File): Bitmap {
        val orientation = runCatching {
            ExifInterface(source.path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return bitmap
        }
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    suspend fun delete(localPaths: Collection<String>) = withContext(Dispatchers.IO) {
        for (path in localPaths) {
            file(path).delete()
            thumbnailFile(path).delete()
        }
    }

    /**
     * Removes receipts no transaction refers to. Recent files are kept because they may
     * belong to a transaction that is still being entered.
     */
    suspend fun deleteUnreferenced(referenced: Set<String>, modifiedBefore: Long) =
        withContext(Dispatchers.IO) {
            val orphans = receiptsDir.listFiles().orEmpty()
                .filter { it.isFile && it.lastModified() < modifiedBefore }
                .map { "$RECEIPTS/${it.name}" }
                .filter { it !in referenced }
            delete(orphans)
            File(context.cacheDir, CAMERA).listFiles().orEmpty()
                .filter { it.lastModified() < modifiedBefore }
                .forEach { it.delete() }
        }

    companion object {
        const val RECEIPTS = "receipts"
        private const val THUMBNAILS = "thumbs"
        private const val CAMERA = "camera"
        private const val THUMBNAIL_SIZE = 256
    }
}
