package com.example.aalens

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.data.local.TranslationHistoryDao
import com.example.data.local.TranslationHistoryEntity

@Database(
    entities = [TranslationHistoryEntity::class],
    version = 1,
    exportSchema = false
)
abstract class AALensDatabase : RoomDatabase() {
    abstract fun translationHistoryDao(): TranslationHistoryDao

    companion object {
        @Volatile
        private var INSTANCE: AALensDatabase? = null

        fun getInstance(context: Context): AALensDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AALensDatabase::class.java,
                    "aa_lens_offline.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
