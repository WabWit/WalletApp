package com.pesobudget.app.data.repository

import android.content.ContentResolver
import android.net.Uri
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Streams for files the user picked through the system file chooser. */
class Documents(private val resolver: ContentResolver) {
    fun read(uri: Uri): InputStream =
        resolver.openInputStream(uri) ?: throw IOException("The file could not be opened")

    /** Replaces whatever the file held before. */
    fun write(uri: Uri): OutputStream =
        resolver.openOutputStream(uri, "wt") ?: throw IOException("The file could not be written")
}
