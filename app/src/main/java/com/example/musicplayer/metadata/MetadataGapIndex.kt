package com.example.musicplayer.metadata

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File

internal data class IndexedMetadata(
    val source: String,
    val album: String?,
    val lyrics: Boolean? = null,
    val artwork: Boolean? = null
)

internal enum class MetadataField(val column: String) { Lyrics("lyrics"), Artwork("artwork") }

internal data class MetadataGapSummary(val gaps: List<MetadataGap>) {
    val missingLyrics = gaps.count { it.lyrics }
    val missingArtwork = gaps.count { it.artwork }

    fun filled(field: MetadataField, affected: (MetadataGap) -> Boolean) = MetadataGapSummary(gaps.mapNotNull { gap ->
        if (!affected(gap)) gap
        else when (field) {
            MetadataField.Lyrics -> if (gap.artwork) gap.copy(lyrics = false) else null
            MetadataField.Artwork -> if (gap.lyrics) gap.copy(artwork = false) else null
        }
    })
}

/** Rebuildable index, kept beside the private audio and excluded from device backups. */
internal class MetadataGapIndex(context: Context) : SQLiteOpenHelper(
    context, File(context.noBackupFilesDir, "metadata-gaps.db").absolutePath, null, 1
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE tracks (
            id TEXT PRIMARY KEY, source TEXT NOT NULL, album TEXT, lyrics INTEGER, artwork INTEGER
        )""")
        db.execSQL("CREATE INDEX tracks_by_album ON tracks(album)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE tracks")
        onCreate(db)
    }

    fun entries(ids: List<String>): Map<String, IndexedMetadata> = buildMap {
        for (chunk in ids.chunked(500)) {
            val parameters = chunk.joinToString(",") { "?" }
            readableDatabase.rawQuery(
                "SELECT id, source, album, lyrics, artwork FROM tracks WHERE id IN ($parameters)", chunk.toTypedArray()
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    put(cursor.getString(0), IndexedMetadata(cursor.getString(1), cursor.getString(2),
                        cursor.nullableBoolean(3), cursor.nullableBoolean(4)))
                }
            }
        }
    }

    fun save(id: String, state: IndexedMetadata) {
        writableDatabase.replaceOrThrow("tracks", null, ContentValues().apply {
            put("id", id)
            put("source", state.source)
            put("album", state.album)
            put("lyrics", state.lyrics)
            put("artwork", state.artwork)
        })
    }

    fun remove(id: String) {
        writableDatabase.delete("tracks", "id = ?", arrayOf(id))
    }

    // A process can stop between an atomic media-file write and the index update. Only a
    // previously missing field can change in that window. NULL makes it eligible for repair.
    fun <T> recording(id: String, field: MetadataField, album: String?, onPresent: () -> Unit, write: () -> T): T {
        val where = if (album == null) "id = ?" else "(id = ? OR album = ?)"
        val args = if (album == null) arrayOf(id) else arrayOf(id, album)
        val column = field.column
        val db = writableDatabase
        db.update("tracks", ContentValues().apply { putNull(column) }, "$where AND $column = 0", args)
        val result = write()
        val changed = db.update("tracks", ContentValues().apply { put(column, true) }, "$where AND $column IS NOT 1", args)
        if (changed > 0) onPresent()
        return result
    }

    private fun Cursor.nullableBoolean(index: Int) = if (isNull(index)) null else getInt(index) != 0
}
