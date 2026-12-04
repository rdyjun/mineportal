package com.mineportal.nativeproto

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.Foundation.NSFileManager
import platform.Foundation.NSHomeDirectory
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fwrite

@OptIn(ExperimentalForeignApi::class)
class FileServerStore(private val path: String) : ServerStore {
    override fun load(): List<StoredServer> = decodeStored(readFileText(path).orEmpty())

    override fun save(rows: List<StoredServer>) {
        val slash = path.lastIndexOf('/')
        if (slash > 0) {
            NSFileManager.defaultManager.createDirectoryAtPath(
                path.substring(0, slash),
                withIntermediateDirectories = true,
                attributes = null,
                error = null,
            )
        }
        writeFileText(path, encodeStored(rows))
    }
}

fun iosDocuments(name: String): String = NSHomeDirectory() + "/Documents/" + name

@OptIn(ExperimentalForeignApi::class)
fun readFileText(path: String): String? {
    val file = fopen(path, "rb") ?: return null
    return try {
        val out = ArrayList<Byte>()
        val chunk = ByteArray(4096)
        while (true) {
            val count =
                chunk.usePinned { pinned ->
                    fread(pinned.addressOf(0), 1.convert(), chunk.size.convert(), file).toInt()
                }
            if (count <= 0) {
                break
            }
            for (index in 0 until count) {
                out.add(chunk[index])
            }
        }
        ByteArray(out.size) { out[it] }.decodeToString()
    } finally {
        fclose(file)
    }
}

@OptIn(ExperimentalForeignApi::class)
fun writeFileText(path: String, text: String) {
    val file = fopen(path, "wb") ?: return
    try {
        val bytes = text.encodeToByteArray()
        bytes.usePinned { pinned ->
            fwrite(pinned.addressOf(0), 1.convert(), bytes.size.convert(), file)
        }
    } finally {
        fclose(file)
    }
}
