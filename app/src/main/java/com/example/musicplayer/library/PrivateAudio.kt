package com.example.musicplayer.library

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

internal class PrivateAudio(context: Context) {
    private val directory = File(context.noBackupFilesDir, "audio")
    private val resolver = context.contentResolver

    fun file(id: String) = File(directory, "${digest(id)}.audio")

    fun copy(id: String, source: Uri): File = copy(id) {
        resolver.openInputStream(source) ?: throw IOException("Cannot open audio")
    }

    fun copy(id: String, openAudio: () -> InputStream): File {
        val target = file(id)
        if (target.isFile && target.length() > 0) return target
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create audio storage")
        val pending = File(directory, target.name + ".pending")
        try {
            openAudio().use { input ->
                pending.outputStream().use { output ->
                    if (input.copyTo(output, 128 * 1024) == 0L) throw IOException("Empty audio file")
                    output.fd.sync()
                }
            }
            Files.move(pending.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            return target
        } finally {
            pending.delete()
        }
    }

    fun delete(id: String): Boolean {
        val target = file(id)
        return target.delete() || !target.exists()
    }

    fun removeUnindexed(ids: Set<String>) {
        val expected = ids.mapTo(hashSetOf()) { file(it).name }
        directory.listFiles()?.forEach { entry ->
            if (entry.name.endsWith(".pending") || (entry.name.endsWith(".audio") && entry.name !in expected)) {
                entry.delete()
            }
        }
    }

    companion object {
        fun sourceKey(uri: Uri): String {
            val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
            return digest(if (id == null) uri.toString() else "${uri.authority}:$id")
        }

        private fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
}
