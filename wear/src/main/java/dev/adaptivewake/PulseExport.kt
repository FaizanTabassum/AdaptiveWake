package dev.adaptivewake

import android.content.ContentValues
import android.content.Context
import android.provider.MediaStore
import java.io.File

/** Called only on the user's explicit export action. Failed writes never publish partial records. */
fun Context.exportPulse(file: File) {
    val values = ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, "pulse-${System.currentTimeMillis()}.csv")
        put(MediaStore.Downloads.MIME_TYPE, "text/csv")
        put(MediaStore.Downloads.RELATIVE_PATH, "Download/AdaptiveWake")
        put(MediaStore.Downloads.IS_PENDING, 1)
    }
    val resolver = contentResolver
    val item = checkNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
    try {
        checkNotNull(resolver.openOutputStream(item)).bufferedWriter().use { output ->
            file.useLines { writePulseSummary(it, output) }
        }
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        check(resolver.update(item, values, null, null) == 1)
    } catch (failure: Exception) {
        resolver.delete(item, null, null)
        throw failure
    }
}
