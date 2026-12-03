package com.fixtech.data.local

import android.content.Context
import android.util.Patterns
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.fixtech.integration.BiometricAuthHelper
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map

private val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "fixtech_session_prefs"
)

data class SessionState(
    val userId: String = "",
    val userName: String = "",
    val role: String = "",
    val avatarUrl: String = ""
) {
    val isLoggedIn: Boolean
        get() = userId.isNotBlank() && role.isNotBlank()
}

data class BiometricCredentials(
    val userId: String,
    val email: String,
    val password: String,
    val role: String,
    val fullName: String = ""
)

class SessionManager(context: Context) {

    private val appContext = context.applicationContext

    companion object {
        val LOGGED_IN_USER_ID = stringPreferencesKey("LOGGED_IN_USER_ID")
        val LOGGED_IN_USER_NAME = stringPreferencesKey("LOGGED_IN_USER_NAME")
        val USER_ROLE = stringPreferencesKey("USER_ROLE")
        val USER_AVATAR_URL = stringPreferencesKey("USER_AVATAR_URL")
        val BIOMETRIC_USER_EMAIL = stringPreferencesKey("BIOMETRIC_USER_EMAIL")
        val BIOMETRIC_TECH_EMAIL = stringPreferencesKey("BIOMETRIC_TECH_EMAIL")
        val BIOMETRIC_USER_ID = stringPreferencesKey("BIOMETRIC_USER_ID")
        val BIOMETRIC_TECH_ID = stringPreferencesKey("BIOMETRIC_TECH_ID")
        val BIOMETRIC_USER_PASSWORD = stringPreferencesKey("BIOMETRIC_USER_PASSWORD")
        val BIOMETRIC_TECH_PASSWORD = stringPreferencesKey("BIOMETRIC_TECH_PASSWORD")
        val BIOMETRIC_USER_ROLE = stringPreferencesKey("BIOMETRIC_USER_ROLE")
        val BIOMETRIC_TECH_ROLE = stringPreferencesKey("BIOMETRIC_TECH_ROLE")
        val BIOMETRIC_USER_NAME = stringPreferencesKey("BIOMETRIC_USER_NAME")
        val BIOMETRIC_TECH_NAME = stringPreferencesKey("BIOMETRIC_TECH_NAME")
        private val EMAIL_FALLBACK_REGEX =
            Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    }

    val sessionFlow: Flow<SessionState> = appContext.sessionDataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            SessionState(
                userId = preferences[LOGGED_IN_USER_ID].orEmpty(),
                userName = preferences[LOGGED_IN_USER_NAME].orEmpty(),
                role = preferences[USER_ROLE].orEmpty(),
                avatarUrl = preferences[USER_AVATAR_URL].orEmpty()
            )
        }

    val loggedInUserId: Flow<String?> = sessionFlow.map { it.userId.ifBlank { null } }
    val loggedInUserName: Flow<String?> = sessionFlow.map { it.userName.ifBlank { null } }
    val userRole: Flow<String?> = sessionFlow.map { it.role.ifBlank { null } }
    val userAvatarUrl: Flow<String?> = sessionFlow.map { it.avatarUrl.ifBlank { null } }

    suspend fun saveSession(
        userId: String,
        name: String,
        role: String,
        avatarUrl: String? = null
    ) {
        val cleanUserId = userId.trim()
        val cleanName = name.trim()
        val cleanRole = role.trim().uppercase()
        if (cleanUserId.isBlank() || cleanRole.isBlank()) {
            return
        }
        appContext.sessionDataStore.edit { preferences ->
            preferences[LOGGED_IN_USER_ID] = cleanUserId
            preferences[LOGGED_IN_USER_NAME] = cleanName
            preferences[USER_ROLE] = cleanRole
            if (avatarUrl != null) {
                val cleanAvatar = avatarUrl.trim()
                if (cleanAvatar.isNotBlank()) {
                    preferences[USER_AVATAR_URL] = cleanAvatar
                } else {
                    preferences.remove(USER_AVATAR_URL)
                }
            }
        }
    }

    suspend fun updateAvatarUrl(avatarUrl: String?) {
        appContext.sessionDataStore.edit { preferences ->
            val cleanAvatar = avatarUrl?.trim().orEmpty()
            if (cleanAvatar.isNotBlank()) {
                preferences[USER_AVATAR_URL] = cleanAvatar
            } else {
                preferences.remove(USER_AVATAR_URL)
            }
        }
    }

    suspend fun clearSession() {
        appContext.sessionDataStore.edit { preferences ->
            preferences.remove(LOGGED_IN_USER_ID)
            preferences.remove(LOGGED_IN_USER_NAME)
            preferences.remove(USER_ROLE)
            preferences.remove(USER_AVATAR_URL)
        }
    }

    private fun isValidEmail(email: String): Boolean {
        val trimmed = email.trim()
        if (trimmed.isBlank()) return false
        val androidPattern = Patterns.EMAIL_ADDRESS
        return if (androidPattern != null) {
            androidPattern.matcher(trimmed).matches()
        } else {
            EMAIL_FALLBACK_REGEX.matches(trimmed)
        }
    }

    suspend fun saveBiometricAccount(
        userId: String,
        email: String,
        isTech: Boolean,
        password: String = "",
        role: String = if (isTech) "TECH" else "USER",
        fullName: String = ""
    ) {
        val cleanId = userId.trim()
        val cleanEmail = email.trim().lowercase()
        val cleanPassword = password.trim()
        val cleanRole = role.trim().uppercase().ifBlank { if (isTech) "TECH" else "USER" }
        val cleanName = fullName.trim()
        if (cleanId.isBlank() || !isValidEmail(cleanEmail)) {
            return
        }
        appContext.sessionDataStore.edit { preferences ->
            if (isTech) {
                preferences[BIOMETRIC_TECH_ID] = cleanId
                preferences[BIOMETRIC_TECH_EMAIL] = cleanEmail
                if (cleanPassword.isNotBlank()) preferences[BIOMETRIC_TECH_PASSWORD] = cleanPassword
                preferences[BIOMETRIC_TECH_ROLE] = cleanRole
                if (cleanName.isNotBlank()) preferences[BIOMETRIC_TECH_NAME] = cleanName
            } else {
                preferences[BIOMETRIC_USER_ID] = cleanId
                preferences[BIOMETRIC_USER_EMAIL] = cleanEmail
                if (cleanPassword.isNotBlank()) preferences[BIOMETRIC_USER_PASSWORD] = cleanPassword
                preferences[BIOMETRIC_USER_ROLE] = cleanRole
                if (cleanName.isNotBlank()) preferences[BIOMETRIC_USER_NAME] = cleanName
            }
        }
    }

    suspend fun getBiometricCredentials(isTech: Boolean): BiometricCredentials? {
        if (!BiometricAuthHelper.isBiometricEnabled(appContext, isTech = isTech)) {
            return null
        }
        val prefs = appContext.sessionDataStore.data
            .catch { exception ->
                if (exception is IOException) emit(emptyPreferences()) else throw exception
            }
            .firstOrNull() ?: return null

        val userId = (if (isTech) prefs[BIOMETRIC_TECH_ID] else prefs[BIOMETRIC_USER_ID]).orEmpty().trim()
        val email = (if (isTech) prefs[BIOMETRIC_TECH_EMAIL] else prefs[BIOMETRIC_USER_EMAIL]).orEmpty().trim()
        val password = (if (isTech) prefs[BIOMETRIC_TECH_PASSWORD] else prefs[BIOMETRIC_USER_PASSWORD]).orEmpty().trim()
        val role = (if (isTech) prefs[BIOMETRIC_TECH_ROLE] else prefs[BIOMETRIC_USER_ROLE])
            .orEmpty()
            .trim()
            .ifBlank { if (isTech) "TECH" else "USER" }
        val fullName = (if (isTech) prefs[BIOMETRIC_TECH_NAME] else prefs[BIOMETRIC_USER_NAME]).orEmpty().trim()

        if (userId.isBlank() || !isValidEmail(email)) {
            return null
        }
        return BiometricCredentials(
            userId = userId,
            email = email,
            password = password,
            role = role,
            fullName = fullName
        )
    }

    /**
     * Desactiva la huella digital y borra por completo las credenciales biométricas almacenadas
     * (correo, contraseña, rol, nombre e ID).
     * Si [isTech] es null, limpia tanto el rol de usuario normal como el de técnico.
     */
    suspend fun clearBiometricCredentials(isTech: Boolean? = null) {
        BiometricAuthHelper.clearBiometricCredentials(appContext, isTech)
        appContext.sessionDataStore.edit { preferences ->
            when (isTech) {
                true -> {
                    preferences.remove(BIOMETRIC_TECH_ID)
                    preferences.remove(BIOMETRIC_TECH_EMAIL)
                    preferences.remove(BIOMETRIC_TECH_PASSWORD)
                    preferences.remove(BIOMETRIC_TECH_ROLE)
                    preferences.remove(BIOMETRIC_TECH_NAME)
                }
                false -> {
                    preferences.remove(BIOMETRIC_USER_ID)
                    preferences.remove(BIOMETRIC_USER_EMAIL)
                    preferences.remove(BIOMETRIC_USER_PASSWORD)
                    preferences.remove(BIOMETRIC_USER_ROLE)
                    preferences.remove(BIOMETRIC_USER_NAME)
                }
                null -> {
                    preferences.remove(BIOMETRIC_USER_ID)
                    preferences.remove(BIOMETRIC_USER_EMAIL)
                    preferences.remove(BIOMETRIC_USER_PASSWORD)
                    preferences.remove(BIOMETRIC_USER_ROLE)
                    preferences.remove(BIOMETRIC_USER_NAME)
                    preferences.remove(BIOMETRIC_TECH_ID)
                    preferences.remove(BIOMETRIC_TECH_EMAIL)
                    preferences.remove(BIOMETRIC_TECH_PASSWORD)
                    preferences.remove(BIOMETRIC_TECH_ROLE)
                    preferences.remove(BIOMETRIC_TECH_NAME)
                }
            }
        }
    }

    /**
     * Limpia las credenciales biométricas si corresponden al correo indicado (o si no hay correo
     * registrado para ese rol pero la huella estaba activa).
     */
    suspend fun clearBiometricCredentialsForEmail(email: String, isTech: Boolean) {
        val normalized = email.trim().lowercase()
        if (normalized.isBlank()) return
        val prefs = appContext.sessionDataStore.data
            .catch { exception ->
                if (exception is IOException) emit(emptyPreferences()) else throw exception
            }
            .firstOrNull()
        val storedEmail = if (isTech) {
            prefs?.get(BIOMETRIC_TECH_EMAIL).orEmpty()
        } else {
            prefs?.get(BIOMETRIC_USER_EMAIL).orEmpty()
        }
        if (storedEmail.isBlank() || storedEmail.equals(normalized, ignoreCase = true)) {
            clearBiometricCredentials(isTech = isTech)
        }
    }
}
