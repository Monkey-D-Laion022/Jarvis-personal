package com.jarvis.android.core.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MemoryRepository(private val db: JarvisDb) {
    suspend fun saveMemory(text: String): Long = withContext(Dispatchers.IO) { db.insertMemory("memory", text.trim()) }
    suspend fun saveNote(text: String): Long = withContext(Dispatchers.IO) { db.insertMemory("note", text.trim()) }
    suspend fun search(query: String, limit: Int = 5): List<String> = withContext(Dispatchers.IO) { db.searchMemories(query, limit) }
    suspend fun recentMemories(limit: Int = 20): List<String> = withContext(Dispatchers.IO) { db.recentMemories(limit) }
    suspend fun recentNotes(limit: Int = 20): List<String> = withContext(Dispatchers.IO) { db.recentNotes(limit) }
}
