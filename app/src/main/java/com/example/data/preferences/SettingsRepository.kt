package com.example.data.preferences

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.random.Random

private val Context.linkDeskDataStore: DataStore<Preferences> by preferencesDataStore(name = "linkdesk_settings")

data class LinkDeskSettings(
    val deviceName: String = Build.MODEL.ifBlank { "Android Phone" },
    val serverPort: Int = 8765,
    val autoStartServer: Boolean = true,
    val requirePin: Boolean = false,
    val pinCode: String = "482910",
    val saveTreeUri: String = "",
    val saveFolderDisplayName: String = "Downloads/LinkDesk",
    val organizeByType: Boolean = true,
    val pcSavePath: String = "~/Downloads/LinkDesk",
    val touchpadSensitivity: Float = 1.4f,
    val naturalScrolling: Boolean = false,
    val darkTheme: Boolean = true
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val DEVICE_NAME = stringPreferencesKey("device_name")
        val SERVER_PORT = intPreferencesKey("server_port")
        val AUTO_START_SERVER = booleanPreferencesKey("auto_start_server")
        val REQUIRE_PIN = booleanPreferencesKey("require_pin")
        val PIN_CODE = stringPreferencesKey("pin_code")
        val SAVE_TREE_URI = stringPreferencesKey("save_tree_uri")
        val SAVE_FOLDER_DISPLAY_NAME = stringPreferencesKey("save_folder_display_name")
        val ORGANIZE_BY_TYPE = booleanPreferencesKey("organize_by_type")
        val PC_SAVE_PATH = stringPreferencesKey("pc_save_path")
        val TOUCHPAD_SENSITIVITY = floatPreferencesKey("touchpad_sensitivity")
        val NATURAL_SCROLLING = booleanPreferencesKey("natural_scrolling")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
    }

    val settingsFlow: Flow<LinkDeskSettings> = context.linkDeskDataStore.data.map { prefs ->
        val defaultModel = Build.MODEL.ifBlank { "Android Phone" }
        LinkDeskSettings(
            deviceName = prefs[Keys.DEVICE_NAME] ?: defaultModel,
            serverPort = prefs[Keys.SERVER_PORT] ?: 8765,
            autoStartServer = prefs[Keys.AUTO_START_SERVER] ?: true,
            requirePin = prefs[Keys.REQUIRE_PIN] ?: false,
            pinCode = prefs[Keys.PIN_CODE] ?: generatePin(),
            saveTreeUri = prefs[Keys.SAVE_TREE_URI] ?: "",
            saveFolderDisplayName = prefs[Keys.SAVE_FOLDER_DISPLAY_NAME] ?: "Downloads/LinkDesk",
            organizeByType = prefs[Keys.ORGANIZE_BY_TYPE] ?: true,
            pcSavePath = prefs[Keys.PC_SAVE_PATH] ?: "~/Downloads/LinkDesk",
            touchpadSensitivity = prefs[Keys.TOUCHPAD_SENSITIVITY] ?: 1.4f,
            naturalScrolling = prefs[Keys.NATURAL_SCROLLING] ?: false,
            darkTheme = prefs[Keys.DARK_THEME] ?: true
        )
    }

    suspend fun updateDeviceName(name: String) {
        context.linkDeskDataStore.edit { it[Keys.DEVICE_NAME] = name.trim().ifBlank { Build.MODEL } }
    }

    suspend fun updateServerPort(port: Int) {
        val clamped = port.coerceIn(1024, 65535)
        context.linkDeskDataStore.edit { it[Keys.SERVER_PORT] = clamped }
    }

    suspend fun updateAutoStartServer(enabled: Boolean) {
        context.linkDeskDataStore.edit { it[Keys.AUTO_START_SERVER] = enabled }
    }

    suspend fun updateRequirePin(required: Boolean) {
        context.linkDeskDataStore.edit {
            it[Keys.REQUIRE_PIN] = required
            if (it[Keys.PIN_CODE].isNullOrBlank()) {
                it[Keys.PIN_CODE] = generatePin()
            }
        }
    }

    suspend fun regeneratePin(): String {
        val newPin = generatePin()
        context.linkDeskDataStore.edit { it[Keys.PIN_CODE] = newPin }
        return newPin
    }

    suspend fun updateSaveLocation(treeUri: String, displayName: String) {
        context.linkDeskDataStore.edit {
            it[Keys.SAVE_TREE_URI] = treeUri
            it[Keys.SAVE_FOLDER_DISPLAY_NAME] = displayName
        }
    }

    suspend fun resetSaveLocation() {
        context.linkDeskDataStore.edit {
            it[Keys.SAVE_TREE_URI] = ""
            it[Keys.SAVE_FOLDER_DISPLAY_NAME] = "Downloads/LinkDesk"
        }
    }

    suspend fun updateOrganizeByType(organize: Boolean) {
        context.linkDeskDataStore.edit { it[Keys.ORGANIZE_BY_TYPE] = organize }
    }

    suspend fun updatePcSavePath(path: String) {
        context.linkDeskDataStore.edit { it[Keys.PC_SAVE_PATH] = path.trim() }
    }

    suspend fun updateTouchpadSensitivity(sensitivity: Float) {
        context.linkDeskDataStore.edit { it[Keys.TOUCHPAD_SENSITIVITY] = sensitivity.coerceIn(0.4f, 3.5f) }
    }

    suspend fun updateNaturalScrolling(enabled: Boolean) {
        context.linkDeskDataStore.edit { it[Keys.NATURAL_SCROLLING] = enabled }
    }

    suspend fun updateDarkTheme(enabled: Boolean) {
        context.linkDeskDataStore.edit { it[Keys.DARK_THEME] = enabled }
    }

    companion object {
        private fun generatePin(): String = Random.nextInt(100000, 999999).toString()
    }
}
