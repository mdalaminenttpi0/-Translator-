package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "translation_history")
data class TranslationHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceText: String,
    val normalizedSourceText: String,
    val translatedText: String,
    val bijoyOutputText: String?,
    val sourceLangCode: String,
    val targetLangCode: String,
    val wasBijoyInput: Boolean,
    val inputMode: String, // "TEXT", "VOICE", "SCREEN"
    val isFavorite: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)
