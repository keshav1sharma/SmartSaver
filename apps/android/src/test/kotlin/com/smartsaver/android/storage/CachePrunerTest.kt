package com.smartsaver.android.storage

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CachePrunerTest {
    @Test
    fun prunesOldestCacheFilesWhenOverThresholdWhilePreservingCookiesAndLocalStorage() {
        val root = Files.createTempDirectory("cache-pruner-test").toFile()
        try {
            val oldImage = File(root, "images/old.bin").apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(600))
                setLastModified(1_000L)
            }
            val newImage = File(root, "images/new.bin").apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(600))
                setLastModified(2_000L)
            }
            val cookiesFile = File(root, "webview/Default/Cookies").apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(800))
                setLastModified(500L)
            }
            val localStorageFile = File(root, "webview/Default/Local Storage/leveldb/00001.ldb").apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(800))
                setLastModified(500L)
            }

            val result = CachePruner(maxBytes = 700L).prune(root)

            assertEquals(1_200L, result.bytesBefore)
            assertEquals(600L, result.bytesAfter)
            assertEquals(1, result.deletedFiles)
            assertFalse(oldImage.exists())
            assertTrue(newImage.exists())
            assertTrue(cookiesFile.exists())
            assertTrue(localStorageFile.exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
