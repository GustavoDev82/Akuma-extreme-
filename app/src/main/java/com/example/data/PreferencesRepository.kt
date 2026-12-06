package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.akumaDataStore by preferencesDataStore(name = "akuma_prefs")

data class UserPreferences(
  val language: String = "pt-BR",
  val mode: String = "standard", // "standard", "advanced", "experimental"
  val adpfHintsEnabled: Boolean = true,
  val activeGamePkg: String = "",
  val activeProfileId: String = "equilibrado",
  val privacyAccepted: Boolean = true,
  val activeSessionWatchdogPkg: String = "",
)

class PreferencesRepository(private val context: Context) {

  private object Keys {
    val LANGUAGE = stringPreferencesKey("language")
    val MODE = stringPreferencesKey("mode")
    val ADPF_HINTS = booleanPreferencesKey("adpf_hints")
    val ACTIVE_GAME = stringPreferencesKey("active_game")
    val ACTIVE_PROFILE = stringPreferencesKey("active_profile")
    val PRIVACY_ACCEPTED = booleanPreferencesKey("privacy_accepted")
    val WATCHDOG_SESSION_PKG = stringPreferencesKey("watchdog_session_pkg")
  }

  val preferences: Flow<UserPreferences> = context.akumaDataStore.data.map { prefs ->
    UserPreferences(
      language = prefs[Keys.LANGUAGE] ?: "pt-BR",
      mode = prefs[Keys.MODE] ?: "standard",
      adpfHintsEnabled = prefs[Keys.ADPF_HINTS] ?: true,
      activeGamePkg = prefs[Keys.ACTIVE_GAME] ?: "",
      activeProfileId = normalizeProfileId(prefs[Keys.ACTIVE_PROFILE] ?: "equilibrado"),
      privacyAccepted = prefs[Keys.PRIVACY_ACCEPTED] ?: true,
      activeSessionWatchdogPkg = prefs[Keys.WATCHDOG_SESSION_PKG] ?: "",
    )
  }

  suspend fun getCurrent(): UserPreferences = preferences.first()

  suspend fun setLanguage(lang: String) {
    val normalized = if (lang == "en") "en" else "pt-BR"
    context.akumaDataStore.edit { it[Keys.LANGUAGE] = normalized }
  }

  suspend fun setMode(mode: String) {
    val valid = if (mode in setOf("standard", "advanced", "experimental")) mode else "standard"
    context.akumaDataStore.edit { it[Keys.MODE] = valid }
  }

  suspend fun setAdpfHints(enabled: Boolean) {
    context.akumaDataStore.edit { it[Keys.ADPF_HINTS] = enabled }
  }

  suspend fun setActiveGame(pkg: String) {
    context.akumaDataStore.edit { it[Keys.ACTIVE_GAME] = pkg }
  }

  suspend fun setActiveProfile(profileId: String) {
    context.akumaDataStore.edit { it[Keys.ACTIVE_PROFILE] = normalizeProfileId(profileId) }
  }

  suspend fun setWatchdogSessionPkg(pkg: String) {
    context.akumaDataStore.edit { it[Keys.WATCHDOG_SESSION_PKG] = pkg }
  }

  companion object {
    fun normalizeProfileId(id: String): String = when (id) {
      "economy" -> "economia"
      "balanced" -> "equilibrado"
      "performance" -> "desempenho"
      "custom" -> "personalizado"
      else -> id.ifBlank { "equilibrado" }
    }
  }
}
