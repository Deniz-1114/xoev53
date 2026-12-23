package com.xoev53.companion.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.xoev53.companion.model.EQ_BAND_COUNT
import com.xoev53.companion.model.EQ_MAX_GAIN_DB
import com.xoev53.companion.model.EQ_MIN_GAIN_DB
import com.xoev53.companion.model.EqPreset
import com.xoev53.companion.model.EqSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.eqDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "xo_ev53_eq"
)

/**
 * Persists [EqSettings] in Preferences DataStore.
 *
 * Storage format (survives schema-free evolution, tolerates corruption):
 *  * `preset`         — [EqPreset] name
 *  * `gains_db`       — comma-separated dB ints, e.g. "-4,-2,3,6,2"
 *  * `bass_strength`  — 0..1000
 *  * `enabled`        — master EQ switch
 *
 * Any malformed value falls back to that field's default instead of
 * throwing, so a damaged store can never wedge the app on a blank screen.
 */
class EqSettingsRepository(context: Context) {

    private val dataStore = context.applicationContext.eqDataStore

    val settingsFlow: Flow<EqSettings> = dataStore.data
        .catch { error ->
            // DataStore throws IOException on disk-level failures, including
            // corruption. Emit defaults and keep the UI alive; the next
            // successful write re-initialises the file.
            if (error is IOException) {
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { prefs -> prefs.toEqSettings() }

    suspend fun save(settings: EqSettings) {
        dataStore.edit { prefs ->
            prefs[Keys.PRESET] = settings.preset.name
            prefs[Keys.GAINS_DB] =
                settings.gainsDb.joinToString(separator = ",")
            prefs[Keys.BASS_STRENGTH] = settings.bassStrength.coerceIn(0, 1000)
            prefs[Keys.ENABLED] = settings.enabled
        }
    }

    private fun Preferences.toEqSettings(): EqSettings {
        val defaults = EqSettings.Default
        val preset = EqPreset.fromName(this[Keys.PRESET])
        val gains = parseGains(this[Keys.GAINS_DB]) ?: defaults.gainsDb
        return EqSettings(
            preset = preset,
            gainsDb = gains,
            bassStrength = (this[Keys.BASS_STRENGTH] ?: defaults.bassStrength)
                .coerceIn(0, 1000),
            enabled = this[Keys.ENABLED] ?: defaults.enabled
        )
    }

    private fun parseGains(raw: String?): List<Int>? {
        if (raw.isNullOrBlank()) return null
        val parsed = raw.split(",").mapNotNull { it.trim().toIntOrNull() }
        if (parsed.size != EQ_BAND_COUNT) return null
        return parsed.map { it.coerceIn(EQ_MIN_GAIN_DB, EQ_MAX_GAIN_DB) }
    }

    private object Keys {
        val PRESET = stringPreferencesKey("preset")
        val GAINS_DB = stringPreferencesKey("gains_db")
        val BASS_STRENGTH = intPreferencesKey("bass_strength")
        val ENABLED = booleanPreferencesKey("enabled")
    }
}
