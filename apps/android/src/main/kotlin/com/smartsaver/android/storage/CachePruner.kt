package com.smartsaver.android.storage

import java.io.File

data class CachePruneResult(
    val bytesBefore: Long,
    val bytesAfter: Long,
    val deletedFiles: Int,
)

class CachePruner(
    private val maxBytes: Long = DEFAULT_MAX_CACHE_BYTES,
) {
    fun prune(rootDir: File): CachePruneResult {
        if (!rootDir.exists() || !rootDir.isDirectory) {
            return CachePruneResult(bytesBefore = 0L, bytesAfter = 0L, deletedFiles = 0)
        }

        val candidates = mutableListOf<File>()
        rootDir.walkTopDown()
            .onEnter { dir -> !isProtectedSessionEntry(dir) }
            .filter { file -> file.isFile && !isProtectedSessionEntry(file) }
            .forEach(candidates::add)

        var currentBytes = candidates.sumOf(File::length)
        val bytesBefore = currentBytes
        if (currentBytes <= maxBytes) {
            return CachePruneResult(bytesBefore = bytesBefore, bytesAfter = currentBytes, deletedFiles = 0)
        }

        var deleted = 0
        for (file in candidates.sortedBy(File::lastModified)) {
            if (currentBytes <= maxBytes) break
            val length = file.length()
            if (file.delete()) {
                currentBytes -= length
                deleted++
            }
        }

        return CachePruneResult(
            bytesBefore = bytesBefore,
            bytesAfter = currentBytes.coerceAtLeast(0L),
            deletedFiles = deleted,
        )
    }

    private fun isProtectedSessionEntry(file: File): Boolean {
        val name = file.name.lowercase()
        return PROTECTED_NAMES.any { name == it || name.contains(it) }
    }

    companion object {
        const val DEFAULT_MAX_CACHE_BYTES: Long = 100L * 1024L * 1024L
        private val PROTECTED_NAMES = setOf(
            "cookies",
            "local storage",
            "session storage",
            "localstorage",
            "sessionstorage",
            "indexeddb",
            "web data",
            "trust tokens",
        )
    }
}
