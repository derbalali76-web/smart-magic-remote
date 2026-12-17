package com.derbal.magicremote.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.derbal.magicremote.motion.AirMouseParams
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class ControlMode { DPAD, AIR_MOUSE }

data class RemoteSettings(
    val sensitivity: Float = 1.0f,
    val acceleration: Float = 0.6f,
    val deadZone: Float = 1.2f,
    val smoothing: Float = 0.5f,
    val invertX: Boolean = false,
    val invertY: Boolean = false,
    val defaultMode: ControlMode = ControlMode.DPAD,
    val voiceUsesSearch: Boolean = false,
    val biasX: Float = 0f, val biasY: Float = 0f, val biasZ: Float = 0f,
    val lastHost: String? = null
) {
    fun airMouseParams() = AirMouseParams(sensitivity, acceleration, deadZone, smoothing, invertX, invertY)
}

private val Context.dataStore by preferencesDataStore(name = "smr_settings")

/** Local-only persistence (Jetpack DataStore). No cloud. */
class SettingsRepository(private val context: Context) {
    private object K {
        val SENS = floatPreferencesKey("sensitivity")
        val ACC = floatPreferencesKey("acceleration")
        val DZ = floatPreferencesKey("dead_zone")
        val SMOOTH = floatPreferencesKey("smoothing")
        val INV_X = booleanPreferencesKey("invert_x")
        val INV_Y = booleanPreferencesKey("invert_y")
        val MODE = stringPreferencesKey("default_mode")
        val VOICE_SEARCH = booleanPreferencesKey("voice_uses_search")
        val BX = floatPreferencesKey("bias_x")
        val BY = floatPreferencesKey("bias_y")
        val BZ = floatPreferencesKey("bias_z")
        val HOST = stringPreferencesKey("last_host")
    }

    val settings: Flow<RemoteSettings> = context.dataStore.data.map { p -> p.toSettings() }

    private fun Preferences.toSettings(): RemoteSettings {
        val d = RemoteSettings()
        return RemoteSettings(
            sensitivity = this[K.SENS] ?: d.sensitivity,
            acceleration = this[K.ACC] ?: d.acceleration,
            deadZone = this[K.DZ] ?: d.deadZone,
            smoothing = this[K.SMOOTH] ?: d.smoothing,
            invertX = this[K.INV_X] ?: d.invertX,
            invertY = this[K.INV_Y] ?: d.invertY,
            defaultMode = this[K.MODE]?.let { runCatching { ControlMode.valueOf(it) }.getOrNull() } ?: d.defaultMode,
            voiceUsesSearch = this[K.VOICE_SEARCH] ?: d.voiceUsesSearch,
            biasX = this[K.BX] ?: 0f, biasY = this[K.BY] ?: 0f, biasZ = this[K.BZ] ?: 0f,
            lastHost = this[K.HOST]
        )
    }

    suspend fun update(transform: (RemoteSettings) -> RemoteSettings) {
        context.dataStore.edit { p ->
            val s = transform(p.toSettings())
            p[K.SENS] = s.sensitivity
            p[K.ACC] = s.acceleration
            p[K.DZ] = s.deadZone
            p[K.SMOOTH] = s.smoothing
            p[K.INV_X] = s.invertX
            p[K.INV_Y] = s.invertY
            p[K.MODE] = s.defaultMode.name
            p[K.VOICE_SEARCH] = s.voiceUsesSearch
            p[K.BX] = s.biasX; p[K.BY] = s.biasY; p[K.BZ] = s.biasZ
            if (s.lastHost != null) p[K.HOST] = s.lastHost else p.remove(K.HOST)
        }
    }
}
