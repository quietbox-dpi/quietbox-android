package org.quietbox.android.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking

enum class ThemeMode(val key: String) {
    SYSTEM("system"),
    DARK("dark"),
    LIGHT("light");

    companion object {
        fun fromKey(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: DARK
    }
}

enum class SplitTunnelMode(val key: String) {
    EXCLUDE("exclude"),
    INCLUDE("include");

    companion object {
        fun fromKey(key: String?): SplitTunnelMode = entries.firstOrNull { it.key == key } ?: EXCLUDE
    }
}

data class AndroidPreferences(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val dynamicColor: Boolean = false,
    val splitTunnelMode: SplitTunnelMode = SplitTunnelMode.EXCLUDE,
    val splitTunnelPackages: Set<String> = emptySet(),
    val blockQuic: Boolean = true,
    val autoStartOnBoot: Boolean = false,
    val setupCompleted: Boolean = false,
    val animations: Boolean = true,
    val checkUpdates: Boolean = true,
)

private val Context.androidPrefsStore: DataStore<Preferences> by preferencesDataStore(name = "android_prefs")

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val SPLIT_MODE = stringPreferencesKey("split_tunnel_mode")
        val SPLIT_PACKAGES = stringSetPreferencesKey("split_tunnel_packages")
        val BLOCK_QUIC = booleanPreferencesKey("block_quic")
        val AUTO_START_ON_BOOT = booleanPreferencesKey("auto_start_on_boot")
        val SETUP_COMPLETED = booleanPreferencesKey("setup_completed")
        val ANIMATIONS = booleanPreferencesKey("animations")
        val CHECK_UPDATES = booleanPreferencesKey("check_updates")
        val UPDATES_CHECKED_AT = longPreferencesKey("updates_checked_at")
        val HIDDEN_UPDATE = stringPreferencesKey("hidden_update")
    }

    private val stored: Flow<AndroidPreferences> = context.androidPrefsStore.data.map { p ->
        AndroidPreferences(
            themeMode = ThemeMode.fromKey(p[Keys.THEME_MODE]),
            dynamicColor = p[Keys.DYNAMIC_COLOR] ?: false,
            splitTunnelMode = SplitTunnelMode.fromKey(p[Keys.SPLIT_MODE]),
            splitTunnelPackages = p[Keys.SPLIT_PACKAGES] ?: emptySet(),
            blockQuic = p[Keys.BLOCK_QUIC] ?: true,
            autoStartOnBoot = p[Keys.AUTO_START_ON_BOOT] ?: false,
            setupCompleted = p[Keys.SETUP_COMPLETED] ?: false,
            animations = p[Keys.ANIMATIONS] ?: true,
            checkUpdates = p[Keys.CHECK_UPDATES] ?: true,
        )
    }

    /** Waits for the disk once, so that the first frame already has the stored theme. */
    val preferences: StateFlow<AndroidPreferences> =
        stored.stateIn(CoroutineScope(SupervisorJob() + Dispatchers.IO), SharingStarted.Eagerly, runBlocking { stored.first() })

    /** From the store itself: [preferences] can still have the old value right after a change. */
    suspend fun current(): AndroidPreferences = stored.first()

    suspend fun setThemeMode(mode: ThemeMode) {
        context.androidPrefsStore.edit { it[Keys.THEME_MODE] = mode.key }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.androidPrefsStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun setSplitTunnelMode(mode: SplitTunnelMode) {
        context.androidPrefsStore.edit { it[Keys.SPLIT_MODE] = mode.key }
    }

    suspend fun toggleSplitTunnelPackage(packageName: String) {
        context.androidPrefsStore.edit { prefs ->
            val current = prefs[Keys.SPLIT_PACKAGES]?.toMutableSet() ?: mutableSetOf()
            if (!current.add(packageName)) {
                current.remove(packageName)
            }
            prefs[Keys.SPLIT_PACKAGES] = current
        }
    }

    suspend fun setBlockQuic(enabled: Boolean) {
        context.androidPrefsStore.edit { it[Keys.BLOCK_QUIC] = enabled }
    }

    suspend fun setAutoStartOnBoot(enabled: Boolean) {
        context.androidPrefsStore.edit { it[Keys.AUTO_START_ON_BOOT] = enabled }
    }

    suspend fun setAnimations(enabled: Boolean) {
        context.androidPrefsStore.edit { it[Keys.ANIMATIONS] = enabled }
    }

    suspend fun setCheckUpdates(enabled: Boolean) {
        context.androidPrefsStore.edit { it[Keys.CHECK_UPDATES] = enabled }
    }

    suspend fun updatesCheckedAt(): Long = context.androidPrefsStore.data.first()[Keys.UPDATES_CHECKED_AT] ?: 0

    suspend fun setUpdatesCheckedAt(time: Long) {
        context.androidPrefsStore.edit { it[Keys.UPDATES_CHECKED_AT] = time }
    }

    suspend fun hiddenUpdate(): String? = context.androidPrefsStore.data.first()[Keys.HIDDEN_UPDATE]

    suspend fun setHiddenUpdate(version: String) {
        context.androidPrefsStore.edit { it[Keys.HIDDEN_UPDATE] = version }
    }

    suspend fun setSetupCompleted(completed: Boolean) {
        context.androidPrefsStore.edit { it[Keys.SETUP_COMPLETED] = completed }
    }
}
