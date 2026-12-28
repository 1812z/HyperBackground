package com.ciallo.hyperbackground.background.media

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Publish complete media files only; failed writes leave the existing image untouched. */
internal object AtomicMediaWriter {
    private const val MAX_MEDIA_BYTES = 200L * 1024L * 1024L

    fun replace(target: File, openInput: () -> InputStream) {
        target.parentFile?.mkdirs()
        val temp = File(target.absolutePath + ".tmp")
        try {
            openInput().use { input ->
                FileOutputStream(temp).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_MEDIA_BYTES) { "Media file is too large" }
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            target.setLastModified(System.currentTimeMillis())
        } finally {
            temp.delete()
        }
    }
}