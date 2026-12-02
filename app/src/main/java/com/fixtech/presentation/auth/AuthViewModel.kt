package com.fixtech.presentation.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fixtech.core.common.Constants
import com.fixtech.core.common.Resource
import com.fixtech.data.local.SessionManager
import com.fixtech.data.local.SessionState
import com.fixtech.domain.repository.AuthRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class AuthViewModel(
    private val authRepository: AuthRepository,
    private val sessionManager: SessionManager? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(AuthUiState())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    val sessionFlow: Flow<SessionState>?
        get() = sessionManager?.sessionFlow

    suspend fun restoreSessionFromDataStore(session: SessionState) {
        if (session.isLoggedIn) {
            authRepository.restoreSession(
                userId = session.userId,
                name = session.userName,
                role = session.role
            )
        }
    }

    fun onBiometricLoginSuccess(isTech: Boolean, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            if (isTech) {
                val currentTech = authRepository.currentTech.value
                if (currentTech.email.isBlank() || !currentTech.role.equals("TECH", ignoreCase = true)) {
                    _uiState.update {
                        it.copy(errorMessage = "Inicia sesión primero con tu cuenta de técnico")
                    }
                    return@launch
                }
                val techSessionId = currentTech.id.ifBlank {
                    "tech_${currentTech.email.lowercase()}"
                }
                authRepository.restoreSession(
                    userId = techSessionId,
                    name = currentTech.fullName,
                    role = "TECH"
                )
                sessionManager?.saveSession(
                    userId = techSessionId,
                    name = currentTech.fullName,
                    role = "TECH"
                )
                onSuccess()
            } else {
                val currentUser = authRepository.currentUser.value
                if (currentUser.email.isBlank() || !currentUser.role.equals("USER", ignoreCase = true)) {
                    _uiState.update {
                        it.copy(errorMessage = "Inicia sesión primero con tu correo y contraseña")
                    }
                    return@launch
                }
                authRepository.restoreSession(
                    userId = currentUser.id,
                    name = currentUser.fullName,
                    role = "USER"
                )
                sessionManager?.saveSession(
                    userId = currentUser.id,
                    name = currentUser.fullName,
                    role = "USER"
                )
                onSuccess()
            }
        }
    }

    // User Login
    fun onEmailChanged(email: String) {
        _uiState.update {
            it.copy(
                email = email,
                isEmailError = if (email.isNotBlank()) false else it.isEmailError,
                errorMessage = null
            )
        }
    }

    fun onPasswordChanged(password: String) {
        _uiState.update {
            it.copy(
                password = password,
                isPasswordError = if (password.isNotBlank()) false else it.isPasswordError,
                errorMessage = null
            )
        }
    }

    fun validateUserLogin(onSuccess: () -> Unit = {}): Boolean {
        val current = _uiState.value
        val emailValid = current.email.isNotBlank()
        val passwordValid = current.password.isNotBlank()
        _uiState.update {
            it.copy(
                isEmailError = !emailValid,
                isPasswordError = !passwordValid,
                errorMessage = if (!emailValid || !passwordValid) {
                    "Ingresa tu correo electrónico y contraseña"
                } else {
                    null
                }
            )
        }
        if (emailValid && passwordValid) {
            val emailToLogin = current.email.trim()
            val passwordToLogin = current.password
            viewModelScope.launch {
                _uiState.update { it.copy(isLoading = true, errorMessage = null) }
                when (val result = authRepository.login(emailToLogin, passwordToLogin, "USER")) {
                    is Resource.Success -> {
                        val user = result.data
                        if (!user.role.equals("USER", ignoreCase = true)) {
                            _uiState.update {
                                it.copy(
                                    isLoading = false,
                                    errorMessage = "Esta cuenta pertenece a un técnico; inicia sesión desde el acceso de técnicos"
                                )
                            }
                            return@launch
                        }
                        sessionManager?.saveSession(
                            userId = user.id,
                            name = user.fullName,
                            role = "USER"
                        )
                        _uiState.update {
                            it.copy(
                                email = "",
                                password = "",
                                isEmailError = false,
                                isPasswordError = false,
                                isLoading = false,
                                errorMessage = null
                            )
                        }
                        onSuccess()
                    }
                    is Resource.Error -> {
                        _uiState.update { it.copy(isLoading = false, errorMessage = result.message) }
                    }
                    is Resource.Loading -> {
                        _uiState.update { it.copy(isLoading = true) }
                    }
                }
            }
        }
        return emailValid && passwordValid
    }

    // User Register
    fun onRegisterFullNameChanged(name: String) {
        _uiState.update {
            it.copy(
                registerFullName = name,
                isRegisterFullNameError = if (name.isNotBlank()) false else it.isRegisterFullNameError,
                errorMessage = null
            )
        }
    }

    fun onRegisterEmailChanged(email: String) {
        _uiState.update {
            it.copy(
                registerEmail = email,
                isRegisterEmailError = if (email.isNotBlank()) false else it.isRegisterEmailError,
                errorMessage = null
            )
        }
    }

    fun onRegisterPasswordChanged(password: String) {
        _uiState.update {
            it.copy(
                registerPassword = password,
                isRegisterPasswordError = if (password.isNotBlank()) false else it.isRegisterPasswordError,
                errorMessage = null
            )
        }
    }

    fun validateUserRegister(onSuccess: () -> Unit = {}): Boolean {
        val current = _uiState.value
        val nameValid = current.registerFullName.isNotBlank()
        val emailValid = current.registerEmail.isNotBlank()
        val passwordValid = current.registerPassword.isNotBlank()
        _uiState.update {
            it.copy(
                isRegisterFullNameError = !nameValid,
                isRegisterEmailError = !emailValid,
                isRegisterPasswordError = !passwordValid,
                errorMessage = if (!nameValid || !emailValid || !passwordValid) {
                    "Completa todos los campos obligatorios"
                } else {
                    null
                }
            )
        }
        if (nameValid && emailValid && passwordValid) {
            val fullName = current.registerFullName.trim()
            val email = current.registerEmail.trim()
            val password = current.registerPassword
            viewModelScope.launch {
                _uiState.update { it.copy(isLoading = true, errorMessage = null) }
                when (val result = authRepository.register(fullName, email, password, "USER")) {
                    is Resource.Success -> {
                        val user = result.data
                        sessionManager?.saveSession(
                            userId = user.id,
                            name = user.fullName,
                            role = "USER"
                        )
                        _uiState.update {
                            it.copy(
                                registerFullName = "",
                                registerEmail = "",
                                registerPassword = "",
                                isRegisterFullNameError = false,
                                isRegisterEmailError = false,
                                isRegisterPasswordError = false,
                                isLoading = false,
                                errorMessage = null
                            )
                        }
                        onSuccess()
                    }
                    is Resource.Error -> {
                        _uiState.update { it.copy(isLoading = false, errorMessage = result.message) }
                    }
                    is Resource.Loading -> {
                        _uiState.update { it.copy(isLoading = true) }
                    }
                }
            }
        }
        return nameValid && emailValid && passwordValid
    }

    // Tech Login
    fun onTechEmailChanged(email: String) {
        _uiState.update {
            it.copy(
                techEmail = email,
                isTechEmailError = if (email.isNotBlank()) false else it.isTechEmailError,
                errorMessage = null
            )
        }
    }

    fun onTechPasswordChanged(password: String) {
        _uiState.update {
            it.copy(
                techPassword = password,
                isTechPasswordError = if (password.isNotBlank()) false else it.isTechPasswordError,
                errorMessage = null
            )
        }
    }

    fun validateTechLogin(onSuccess: () -> Unit = {}): Boolean {
        val current = _uiState.value
        val emailValid = current.techEmail.isNotBlank()
        val passwordValid = current.techPassword.isNotBlank()
        _uiState.update {
            it.copy(
                isTechEmailError = !emailValid,
                isTechPasswordError = !passwordValid,
                errorMessage = if (!emailValid || !passwordValid) {
                    "Ingresa tu correo electrónico y contraseña"
                } else {
                    null
                }
            )
        }
        if (emailValid && passwordValid) {
            val email = current.techEmail.trim()
            val password = current.techPassword
            viewModelScope.launch {
                _uiState.update { it.copy(isLoading = true, errorMessage = null) }
                when (val result = authRepository.login(email, password, "TECH")) {
                    is Resource.Success -> {
                        val tech = result.data
                        if (!tech.role.equals("TECH", ignoreCase = true)) {
                            _uiState.update {
                                it.copy(
                                    isLoading = false,
                                    errorMessage = "Esta cuenta pertenece a un usuario normal y no tiene acceso de técnico"
                                )
                            }
                            return@launch
                        }
                        val techSessionId = tech.id.ifBlank {
                            if (tech.email.isNotBlank()) "tech_${tech.email.lowercase()}" else Constants.DEFAULT_TECH_ID
                        }
                        sessionManager?.saveSession(
                            userId = techSessionId,
                            name = tech.fullName,
                            role = "TECH"
                        )
                        _uiState.update {
                            it.copy(
                                techEmail = "",
                                techPassword = "",
                                isTechEmailError = false,
                                isTechPasswordError = false,
                                isLoading = false,
                                errorMessage = null
                            )
                        }
                        onSuccess()
                    }
                    is Resource.Error -> {
                        _uiState.update { it.copy(isLoading = false, errorMessage = result.message) }
                    }
                    is Resource.Loading -> {
                        _uiState.update { it.copy(isLoading = true) }
                    }
                }
            }
        }
        return emailValid && passwordValid
    }

    // Tech Register
    fun onTechFullNameChanged(name: String) {
        _uiState.update {
            it.copy(
                techFullName = name,
                isTechFullNameError = if (name.isNotBlank()) false else it.isTechFullNameError,
                errorMessage = null
            )
        }
    }

    fun onTechRegisterEmailChanged(email: String) {
        _uiState.update {
            it.copy(
                techRegisterEmail = email,
                isTechRegisterEmailError = if (email.isNotBlank()) false else it.isTechRegisterEmailError,
                errorMessage = null,
                verificationInfoMessage = null
            )
        }
    }

    fun onWorkshopCodeChanged(code: String) {
        _uiState.update {
            it.copy(
                workshopCode = code,
                isWorkshopCodeError = if (code.isNotBlank()) false else it.isWorkshopCodeError,
                errorMessage = null
            )
        }
    }

    fun onTechRegisterPasswordChanged(password: String) {
        _uiState.update {
            it.copy(
                techRegisterPassword = password,
                isTechRegisterPasswordError = if (password.isNotBlank()) false else it.isTechRegisterPasswordError,
                errorMessage = null
            )
        }
    }

    fun validateTechRegister(onSuccess: () -> Unit = {}): Boolean {
        val current = _uiState.value
        val nameValid = current.techFullName.isNotBlank()
        val emailValid = current.techRegisterEmail.isNotBlank()
        val codeValid = current.workshopCode.trim().length == 6
        val passwordValid = current.techRegisterPassword.isNotBlank()
        _uiState.update {
            it.copy(
                isTechFullNameError = !nameValid,
                isTechRegisterEmailError = !emailValid,
                isWorkshopCodeError = !codeValid,
                isTechRegisterPasswordError = !passwordValid,
                errorMessage = if (!codeValid && current.workshopCode.isNotBlank()) {
                    "Ingresa el código de verificación de 6 dígitos"
                } else {
                    null
                }
            )
        }
        if (nameValid && emailValid && codeValid && passwordValid) {
            val fullName = current.techFullName.trim()
            val email = current.techRegisterEmail.trim()
            val code = current.workshopCode.trim()
            val password = current.techRegisterPassword
            viewModelScope.launch {
                _uiState.update { it.copy(isLoading = true, errorMessage = null) }
                when (val verifyResult = authRepository.verifyVerificationCode(email, code)) {
                    is Resource.Error -> {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                isWorkshopCodeError = true,
                                errorMessage = verifyResult.message
                            )
                        }
                        return@launch
                    }
                    is Resource.Loading -> Unit
                    is Resource.Success -> Unit
                }

                when (val result = authRepository.register(fullName, email, password, "TECH", code)) {
                    is Resource.Success -> {
                        val tech = result.data
                        val techSessionId = tech.id.ifBlank {
                            if (tech.email.isNotBlank()) "tech_${tech.email.lowercase()}" else Constants.DEFAULT_TECH_ID
                        }
                        sessionManager?.saveSession(
                            userId = techSessionId,
                            name = tech.fullName,
                            role = "TECH"
                        )
                        _uiState.update {
                            it.copy(
                                techFullName = "",
                                techRegisterEmail = "",
                                workshopCode = "",
                                techRegisterPassword = "",
                                isTechFullNameError = false,
                                isTechRegisterEmailError = false,
                                isWorkshopCodeError = false,
                                isTechRegisterPasswordError = false,
                                verificationInfoMessage = null,
                                pendingNotificationCode = null,
                                isLoading = false,
                                errorMessage = null
                            )
                        }
                        onSuccess()
                    }
                    is Resource.Error -> {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                isWorkshopCodeError = result.message.contains("código", ignoreCase = true),
                                errorMessage = result.message
                            )
                        }
                    }
                    is Resource.Loading -> {
                        _uiState.update { it.copy(isLoading = true) }
                    }
                }
            }
        }
        return nameValid && emailValid && codeValid && passwordValid
    }

    fun sendVerificationCode(email: String = _uiState.value.techRegisterEmail) {
        val trimmedEmail = email.trim()
        if (trimmedEmail.isBlank() || !trimmedEmail.contains("@")) {
            _uiState.update {
                it.copy(
                    isTechRegisterEmailError = true,
                    verificationInfoMessage = null,
                    errorMessage = "Ingresa un correo electrónico válido para enviar el código"
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSendingCode = true,
                    isTechRegisterEmailError = false,
                    verificationInfoMessage = null,
                    pendingNotificationCode = null,
                    errorMessage = null
                )
            }
            when (val result = authRepository.sendVerificationCode(trimmedEmail)) {
                is Resource.Success -> {
                    val response = result.data
                    val fallbackCode = response.fallbackCode?.takeIf { it.isNotBlank() }
                    _uiState.update { state ->
                        state.copy(
                            isSendingCode = false,
                            isWorkshopCodeError = false,
                            verificationInfoMessage = response.message.ifBlank {
                                "Código de verificación enviado a $trimmedEmail"
                            },
                            pendingNotificationCode = fallbackCode,
                            errorMessage = null
                        )
                    }
                }
                is Resource.Error -> {
                    _uiState.update {
                        it.copy(
                            isSendingCode = false,
                            verificationInfoMessage = null,
                            pendingNotificationCode = null,
                            errorMessage = result.message
                        )
                    }
                }
                is Resource.Loading -> {
                    _uiState.update { it.copy(isSendingCode = true) }
                }
            }
        }
    }

    fun consumePendingNotificationCode() {
        _uiState.update { it.copy(pendingNotificationCode = null) }
    }

    fun sendWorkshopVerificationCode() {
        sendVerificationCode(_uiState.value.techRegisterEmail)
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null, verificationInfoMessage = null) }
    }
}
