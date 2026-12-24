package com.example.aalens

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.mlkit.nl.translate.TranslateLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.aaLensDataStore: DataStore<Preferences> by preferencesDataStore(name = "aa_lens_prefs")

data class AALensPreferences(
    val sourceLangCode: String = TranslateLanguage.ENGLISH,
    val targetLangCode: String = TranslateLanguage.BENGALI,
    val autoDecodeBijoy: Boolean = true,
    val offlineOnlyMode: Boolean = false,
    val bijoyOnlyOutput: Boolean = false,
    val instantTranslateEnabled: Boolean = true,
    val themeMode: String = "SYSTEM",
    val digitalBlurBoost: Boolean = true
)

class AALensPreferencesRepository(private val context: Context) {

    private object Keys {
        val SOURCE_LANG = stringPreferencesKey("source_lang")
        val TARGET_LANG = stringPreferencesKey("target_lang")
        val AUTO_BIJOY = booleanPreferencesKey("auto_bijoy")
        val OFFLINE_ONLY = booleanPreferencesKey("offline_only")
        val BIJOY_ONLY_OUTPUT = booleanPreferencesKey("bijoy_only_output")
        val INSTANT_TRANSLATE = booleanPreferencesKey("instant_translate")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DIGITAL_BLUR_BOOST = booleanPreferencesKey("digital_blur_boost")
    }

    val preferencesFlow: Flow<AALensPreferences> = context.aaLensDataStore.data.map { prefs ->
        AALensPreferences(
            sourceLangCode = prefs[Keys.SOURCE_LANG] ?: TranslateLanguage.ENGLISH,
            targetLangCode = prefs[Keys.TARGET_LANG] ?: TranslateLanguage.BENGALI,
            autoDecodeBijoy = prefs[Keys.AUTO_BIJOY] ?: true,
            offlineOnlyMode = prefs[Keys.OFFLINE_ONLY] ?: false,
            bijoyOnlyOutput = prefs[Keys.BIJOY_ONLY_OUTPUT] ?: false,
            instantTranslateEnabled = prefs[Keys.INSTANT_TRANSLATE] ?: true,
            themeMode = prefs[Keys.THEME_MODE] ?: "SYSTEM",
            digitalBlurBoost = prefs[Keys.DIGITAL_BLUR_BOOST] ?: true
        )
    }

    suspend fun updateLanguages(sourceCode: String, targetCode: String) {
        context.aaLensDataStore.edit { prefs ->
            prefs[Keys.SOURCE_LANG] = sourceCode
            prefs[Keys.TARGET_LANG] = targetCode
        }
    }

    suspend fun setAutoDecodeBijoy(enabled: Boolean) {
        context.aaLensDataStore.edit { it[Keys.AUTO_BIJOY] = enabled }
    }

    suspend fun setOfflineOnlyMode(enabled: Boolean) {
        context.aaLensDataStore.edit { it[Keys.OFFLINE_ONLY] = enabled }
    }

    suspend fun setBijoyOnlyOutput(enabled: Boolean) {
        context.aaLensDataStore.edit { it[Keys.BIJOY_ONLY_OUTPUT] = enabled }
    }

    suspend fun setInstantTranslateEnabled(enabled: Boolean) {
        context.aaLensDataStore.edit { it[Keys.INSTANT_TRANSLATE] = enabled }
    }

    suspend fun setThemeMode(mode: String) {
        context.aaLensDataStore.edit { it[Keys.THEME_MODE] = mode }
    }

    suspend fun setDigitalBlurBoost(enabled: Boolean) {
        context.aaLensDataStore.edit { it[Keys.DIGITAL_BLUR_BOOST] = enabled }
    }
}
