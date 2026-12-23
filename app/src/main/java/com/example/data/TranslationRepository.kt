package com.example.data

import com.example.data.local.TranslationHistoryDao
import com.example.data.local.TranslationHistoryEntity
import kotlinx.coroutines.flow.Flow

class TranslationRepository(private val dao: TranslationHistoryDao) {
    val allHistory: Flow<List<TranslationHistoryEntity>> = dao.getAllHistory()
    val favorites: Flow<List<TranslationHistoryEntity>> = dao.getFavorites()

    suspend fun saveTranslation(entry: TranslationHistoryEntity): Long {
        return dao.insert(entry)
    }

    suspend fun toggleFavorite(id: Long, currentlyFavorite: Boolean) {
        dao.setFavorite(id, !currentlyFavorite)
    }

    suspend fun deleteEntry(id: Long) {
        dao.deleteById(id)
    }

    suspend fun clearHistory() {
        dao.clearNonFavorites()
    }
}
