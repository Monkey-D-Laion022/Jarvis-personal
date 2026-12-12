package com.jarvis.android.core.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class JarvisDb(context: Context) : SQLiteOpenHelper(context, "jarvis.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE messages (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                role TEXT NOT NULL,
                content TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE memories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                kind TEXT NOT NULL,
                content TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE VIRTUAL TABLE memories_fts USING fts4(content, kind)
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS memories_fts")
        db.execSQL("DROP TABLE IF EXISTS memories")
        db.execSQL("DROP TABLE IF EXISTS messages")
        onCreate(db)
    }

    fun insertMemory(kind: String, content: String): Long {
        val now = System.currentTimeMillis()
        val id = writableDatabase.insert("memories", null, ContentValues().apply {
            put("kind", kind)
            put("content", content)
            put("created_at", now)
        })
        writableDatabase.execSQL(
            "INSERT INTO memories_fts(rowid, content, kind) VALUES(?, ?, ?)",
            arrayOf(id, content, kind)
        )
        return id
    }

    fun searchMemories(query: String, limit: Int = 5): List<String> {
        if (query.isBlank()) return recentMemories(limit)
        val safe = query.replace("\"", " ").trim().split(Regex("\\s+")).filter { it.length > 1 }
            .joinToString(" OR ") { "\"$it*\"" }
        if (safe.isBlank()) return recentMemories(limit)
        return runCatching {
            readableDatabase.rawQuery(
                "SELECT content FROM memories_fts WHERE memories_fts MATCH ? LIMIT ?",
                arrayOf(safe, limit.toString())
            ).use { c ->
                val out = mutableListOf<String>()
                while (c.moveToNext()) out.add(c.getString(0))
                out
            }
        }.getOrElse { recentMemories(limit) }
    }

    fun recentMemories(limit: Int = 10): List<String> {
        readableDatabase.rawQuery(
            "SELECT content FROM memories WHERE kind='memory' ORDER BY id DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            val out = mutableListOf<String>()
            while (c.moveToNext()) out.add(c.getString(0))
            return out
        }
    }

    fun recentNotes(limit: Int = 20): List<String> {
        readableDatabase.rawQuery(
            "SELECT content FROM memories WHERE kind='note' ORDER BY id DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            val out = mutableListOf<String>()
            while (c.moveToNext()) out.add(c.getString(0))
            return out
        }
    }
}
