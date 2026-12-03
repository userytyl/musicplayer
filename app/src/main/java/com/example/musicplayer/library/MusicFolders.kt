package com.example.musicplayer.library

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.util.Locale

internal data class FolderTrack(val audio: Uri, val lyrics: Uri?, val artwork: Uri?)

internal class MusicFolders(private val resolver: ContentResolver) {
    fun scan(tree: Uri): Sequence<FolderTrack> = sequence {
        val pending = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(tree)))
        val visited = mutableSetOf<String>()
        while (pending.isNotEmpty()) {
            val parent = pending.removeFirst()
            if (!visited.add(parent)) continue
            val files = children(tree, parent)
            pending.addAll(files.filter { it.mime == Document.MIME_TYPE_DIR }.map { it.id })
            val lyrics = files.filter { it.extension == "lrc" }.associateBy { it.stem }
            val images = files.filter { it.extension in imageExtensions }.associateBy { it.stem }
            val folderCover = images["cover"] ?: images["folder"]
            for (file in files.filter { it.mime.startsWith("audio/") || it.extension in audioExtensions }) {
                yield(FolderTrack(
                    file.uri(tree), lyrics[file.stem]?.uri(tree), (images[file.stem] ?: folderCover)?.uri(tree)
                ))
            }
        }
    }

    private fun children(tree: Uri, id: String): List<DocumentEntry> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE)
        return resolver.query(uri, columns, null, null, null)?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(DocumentEntry(cursor.getString(0), cursor.getString(1).orEmpty(), cursor.getString(2).orEmpty()))
            }
        }.orEmpty()
    }

    private data class DocumentEntry(val id: String, val name: String, val mime: String) {
        val stem get() = name.substringBeforeLast('.').lowercase(Locale.ROOT)
        val extension get() = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        fun uri(tree: Uri): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
    }

    private companion object {
        val imageExtensions = setOf("jpg", "jpeg", "png", "webp")
        val audioExtensions = setOf("mp3", "flac", "m4a", "aac", "wav", "ogg", "opus")
    }
}
