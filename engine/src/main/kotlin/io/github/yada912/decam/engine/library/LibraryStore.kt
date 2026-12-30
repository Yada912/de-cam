package io.github.yada912.decam.engine.library

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import io.github.yada912.decam.core.library.Mark
import io.github.yada912.decam.core.library.MarkColor

/** Marks on photos, and the list of copies still to be made. In the app's own folder, so photos are never touched. */
internal class LibraryStore private constructor(context: Context, name: String?) : SQLiteOpenHelper(context, name, null, 1) {
    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE mark (uri TEXT PRIMARY KEY NOT NULL, color TEXT, labels TEXT NOT NULL, note TEXT NOT NULL)")
        db.execSQL(
            """CREATE TABLE copy (
                id INTEGER PRIMARY KEY, uri TEXT NOT NULL, name TEXT NOT NULL, mime TEXT NOT NULL, target TEXT NOT NULL, place TEXT NOT NULL,
                session TEXT, state INTEGER NOT NULL DEFAULT 0, error TEXT, UNIQUE(uri, target))""",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun marks(): Map<String, Mark> = readableDatabase.rawQuery("SELECT uri, color, labels, note FROM mark", null).use { r ->
        buildMap { while (r.moveToNext()) put(r.getString(0), Mark(MarkColor.of(r.getString(1)), r.getString(2).split('\n').filter { it.isNotEmpty() }, r.getString(3))) }
    }

    fun write(marks: Map<String, Mark>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            marks.forEach { (uri, m) ->
                if (m.isEmpty) db.delete("mark", "uri = ?", arrayOf(uri))
                else db.insertWithOnConflict(
                    "mark", null,
                    ContentValues().apply {
                        put("uri", uri)
                        put("color", m.color?.id)
                        put("labels", m.labels.joinToString("\n")) // A label is one line, see Mark.cleanLabel.
                        put("note", m.note.take(Mark.MAX_NOTE))
                    },
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    class Copy(val id: Long, val uri: String, val name: String, val mime: String, val place: String, val session: String?)

    /** False when this copy was made already or is waiting. One that failed gets a new chance. */
    fun add(uri: String, name: String, mime: String, target: String, place: String): Boolean {
        val db = writableDatabase
        db.delete("copy", "uri = ? AND target = ? AND state = $FAILED", arrayOf(uri, target))
        return db.insertWithOnConflict(
            "copy", null,
            ContentValues().apply {
                put("uri", uri)
                put("name", name)
                put("mime", mime)
                put("target", target)
                put("place", place)
            },
            SQLiteDatabase.CONFLICT_IGNORE,
        ) != -1L
    }

    fun next(target: String): Copy? = readableDatabase.rawQuery("SELECT id, uri, name, mime, place, session FROM copy WHERE target = ? AND state = $WAITING ORDER BY id LIMIT 1", arrayOf(target)).use {
        if (it.moveToFirst()) Copy(it.getLong(0), it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getString(5)) else null
    }

    fun session(id: Long, session: String?) = set(id) { put("session", session) }
    fun done(id: Long) = set(id) { put("state", DONE); putNull("session"); putNull("error") }
    fun failed(id: Long, error: String) = set(id) { put("state", FAILED); putNull("session"); put("error", error) }
    fun forget(id: Long) { writableDatabase.delete("copy", "id = ?", arrayOf("$id")) }
    fun retry() { writableDatabase.update("copy", ContentValues().apply { put("state", WAITING); putNull("error") }, "state = $FAILED", null) }

    /** Stops what was not sent yet. What is there already stays there. */
    fun dropWaiting(target: String) { writableDatabase.delete("copy", "target = ? AND state != $DONE", arrayOf(target)) }

    fun count(target: String, state: Int): Int = number("SELECT COUNT(*) FROM copy WHERE target = ? AND state = $state", target)
    fun lastError(): String? = readableDatabase.rawQuery("SELECT error FROM copy WHERE state = $FAILED ORDER BY id DESC LIMIT 1", null).use { if (it.moveToFirst()) it.getString(0) else null }
    fun places(uri: String): List<String> = readableDatabase.rawQuery("SELECT target FROM copy WHERE uri = ? AND state = $DONE", arrayOf(uri)).use { r -> buildList { while (r.moveToNext()) add(r.getString(0)) } }

    private fun number(sql: String, vararg args: String) = readableDatabase.rawQuery(sql, args).use { r: Cursor -> if (r.moveToFirst()) r.getInt(0) else 0 }
    private fun set(id: Long, values: ContentValues.() -> Unit) { writableDatabase.update("copy", ContentValues().apply(values), "id = ?", arrayOf("$id")) }

    companion object {
        const val WAITING = 0
        const val DONE = 1
        const val FAILED = 2

        @Volatile
        private var shared: LibraryStore? = null

        /** One for the whole app, because a job and the gallery write at the same time. */
        fun get(context: Context) = shared ?: synchronized(this) { shared ?: LibraryStore(context.applicationContext, "library.db").also { shared = it } }

        /** In memory, for tests. */
        fun temporary(context: Context) = LibraryStore(context, null)
    }
}
