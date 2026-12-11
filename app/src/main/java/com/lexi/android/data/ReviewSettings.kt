package com.lexi.android.data

import android.content.Context
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.reviewStore by preferencesDataStore(name = "review_settings")

enum class AppTheme(val label: String) {
    System("跟随系统"), Light("浅色"), Dark("深色")
}

data class ReviewSettings(
    val newPerDay: Int = 20,
    val retention: Double = 0.9,
    val reverseCards: Boolean = false,
    val accessibilityExcludedPackages: Set<String> = emptySet(),
) {
    fun toBackupJson(): JsonObject = buildJsonObject {
        put("newPerDay", newPerDay)
        put("retention", retention)
        put("reverse", reverseCards)
    }
}

class ReviewSettingsRepository(private val context: Context) {
    val theme: Flow<AppTheme> = context.reviewStore.data.map { values ->
        AppTheme.entries.firstOrNull { it.name == values[THEME] } ?: AppTheme.System
    }

    suspend fun setTheme(theme: AppTheme) {
        context.reviewStore.edit { it[THEME] = theme.name }
    }

    val settings: Flow<ReviewSettings> = context.reviewStore.data.map { values ->
        val newPerDay = values[NEW_PER_DAY] ?: 20
        val retention = values[RETENTION] ?: 0.9
        ReviewSettings(
            newPerDay = newPerDay.takeIf { it in 0..200 } ?: 20,
            retention = retention.takeIf { it in RETENTIONS } ?: 0.9,
            reverseCards = values[REVERSE_CARDS] ?: false,
            accessibilityExcludedPackages = values[EXCLUDED_PACKAGES].orEmpty().filterTo(linkedSetOf(), PACKAGE_NAME::matches),
        )
    }

    suspend fun setNewPerDay(value: Int) {
        require(value in 0..200)
        context.reviewStore.edit { it[NEW_PER_DAY] = value }
    }

    suspend fun setRetention(value: Double) {
        require(value in RETENTIONS)
        context.reviewStore.edit { it[RETENTION] = value }
    }

    suspend fun setReverseCards(enabled: Boolean) {
        context.reviewStore.edit { it[REVERSE_CARDS] = enabled }
    }

    suspend fun importSettings(settings: kotlinx.serialization.json.JsonObject) {
        val newPerDay = settings["newPerDay"]?.jsonPrimitive?.intOrNull
        val retention = settings["retention"]?.jsonPrimitive?.doubleOrNull
        val reverse = settings["reverse"]?.jsonPrimitive?.booleanOrNull
        require(newPerDay == null || newPerDay in 0..200)
        require(retention == null || retention in RETENTIONS)
        context.reviewStore.edit { values ->
            newPerDay?.let { values[NEW_PER_DAY] = it }
            retention?.let { values[RETENTION] = it }
            reverse?.let { values[REVERSE_CARDS] = it }
        }
    }

    suspend fun setAccessibilityExcludedPackages(value: Set<String>) {
        require(value.size <= 100 && value.all(PACKAGE_NAME::matches)) { "应用包名列表无效" }
        context.reviewStore.edit { it[EXCLUDED_PACKAGES] = value }
    }

    private companion object {
        val THEME = stringPreferencesKey("app_theme")
        val NEW_PER_DAY = intPreferencesKey("new_per_day")
        val RETENTION = doublePreferencesKey("retention")
        val REVERSE_CARDS = booleanPreferencesKey("reverse_cards")
        val EXCLUDED_PACKAGES = stringSetPreferencesKey("accessibility_excluded_packages")
        val PACKAGE_NAME = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+")
        val RETENTIONS = setOf(0.85, 0.88, 0.9, 0.92, 0.95)
    }
}
