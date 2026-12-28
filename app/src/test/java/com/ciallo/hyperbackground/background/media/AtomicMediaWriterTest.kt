package com.ciallo.hyperbackground.background.media

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AtomicMediaWriterTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test fun completeReplacementOverwritesOldMedia() {
        val target = temporaryFolder.newFile("image.bin")
        target.writeText("old")
        AtomicMediaWriter.replace(target) { ByteArrayInputStream("new".toByteArray()) }
        assertEquals("new", target.readText())
        assertFalse(File(target.absolutePath + ".tmp").exists())
    }

    @Test fun failedStreamLeavesPriorMediaAndRemovesPartialFile() {
        val target = temporaryFolder.newFile("image.bin")
        target.writeText("old")
        val brokenInput = object : InputStream() {
            private var calls = 0
            override fun read(): Int {
                if (calls++ == 0) return 1
                throw IOException("Interrupted image transfer")
            }
        }
        try {
            AtomicMediaWriter.replace(target) { brokenInput }
            fail("Expected interrupted write to fail")
        } catch (_: IOException) {
            assertEquals("old", target.readText())
            assertFalse(File(target.absolutePath + ".tmp").exists())
        }
    }
}