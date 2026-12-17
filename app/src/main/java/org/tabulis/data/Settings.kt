package org.tabulis.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Theme ("system", "light", "dark"), language ("system" or a BookStack code) and offline images. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _theme = MutableStateFlow(prefs.getString("theme", "system") ?: "system")
    val theme: StateFlow<String> = _theme

    private val _language = MutableStateFlow(prefs.getString("language", "system") ?: "system")
    val language: StateFlow<String> = _language

    private val _offlineImages = MutableStateFlow(prefs.getBoolean("offline_images", true))
    val offlineImages: StateFlow<Boolean> = _offlineImages

    /** "markdown" or "wysiwyg"; BookStack's own default for new pages is not in the API. */
    private val _newPageEditor = MutableStateFlow(prefs.getString("new_page_editor", "markdown") ?: "markdown")
    val newPageEditor: StateFlow<String> = _newPageEditor

    fun setNewPageEditor(value: String) {
        prefs.edit().putString("new_page_editor", value).apply()
        _newPageEditor.value = value
    }

    fun setTheme(value: String) {
        prefs.edit().putString("theme", value).apply()
        _theme.value = value
    }

    fun setLanguage(value: String) {
        prefs.edit().putString("language", value).apply()
        _language.value = value
    }

    fun setOfflineImages(value: Boolean) {
        prefs.edit().putBoolean("offline_images", value).apply()
        _offlineImages.value = value
    }
}
