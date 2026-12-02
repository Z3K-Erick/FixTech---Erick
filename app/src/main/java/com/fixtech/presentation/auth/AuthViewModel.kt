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
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            if (isTech) {
                val currentTech = authRepository.currentTech.value
                if (currentTech.email.isBlank() || !currentTech.role.equals("TECH", ignoreCase = true)) {
                    sessionManager?.clearBiometricCredentials(isTech = true)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = "Inicia sesión primero con tu cuenta de técnico"
                        )
                    }
                    return@launch
                }
                val techSessionId = currentTech.id.ifBlank {
                    "tech_${currentTech.email.lowercase()}"
                }
                when (val checkResult = authRepository.verifyAccountExists(techSessionId)) {
                    is Resource.Error -> {
                        val httpCode = (checkResult.exception as? retrofit2.HttpException)?.code()
                        val accountMissing = httpCode == 401 || httpCode == 404 ||
                            checkResult.message.contains("no existe", ignoreCase = true) ||
                            checkResult.message.contains("eliminada", ignoreCase = true)
                        if (accountMissing) {
                            sessionManager?.clearBiometricCredentials(isTech = true)
                            sessionManager?.clearSession()
                            _uiState.update {
                                it.copy(
                                    isLoading = false,
                                    errorMessage = "Esta cuenta ya no existe. Inicia sesión con tu correo y contraseña."
                                )
                            }
                            return@launch
                        }
                    }
                    is Resource.Success, is Resource.Loading -> Unit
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
                _uiState.update { it.copy(isLoading = false, errorMessage = null) }
                onSuccess()
            } else {
                val currentUser = authRepository.currentUser.value
                if (currentUser.email.isBlank() || !currentUser.role.equals("USER", ignoreCase = true)) {
                    sessionManager?.clearBiometricCredentials(isTech = false)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = "Inicia sesión primero con tu correo y contraseña"
                        )
                    }
                    return@launch
                }
                when (val checkResult = authRepository.verifyAccountExists(currentUser.id)) {
                    is Resource.Error -> {
                        val httpCode = (checkResult.exception as? retrofit2.HttpException)?.code()
                        val accountMissing = httpCode == 401 || httpCode == 404 ||
                            checkResult.message.contains("no existe", ignoreCase = true) ||
                            checkResult.message.contains("eliminada", ignoreCase = true)
                        if (accountMissing) {
                            sessionManager?.clearBiometricCredentials(isTech = false)
                            sessionManager?.clearSession()
                            _uiState.update {
                                it.copy(
                                    isLoading = false,
                                    errorMessage = "Esta cuenta ya no existe. Inicia sesión con tu correo y contraseña."
                                )
                            }
                            return@launch
                        }
                    }
                    is Resource.Success, is Resource.Loading -> Unit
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
                _uiState.update { it.copy(isLoading = false, errorMessage = null) }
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

    // Recuperación de contraseña (usuario normal y técnico)
    fun openForgotPasswordDialog(role: String, prefillEmail: String = "") {
        val normalizedRole = if (role.equals("TECH", ignoreCase = true)) "TECH" else "USER"
        _uiState.update {
            it.copy(
                showForgotPasswordDialog = true,
                forgotPasswordStep = 1,
                forgotPasswordRole = normalizedRole,
                forgotPasswordEmail = prefillEmail.trim(),
                forgotPasswordCode = "",
                forgotPasswordNewPassword = "",
                forgotPasswordConfirmPassword = "",
                isForgotPasswordLoading = false,
                forgotPasswordError = null,
                forgotPasswordInfo = null,
                pendingResetNotificationCode = null,
                passwordResetSuccessMessage = null
            )
        }
    }

    fun dismissForgotPasswordDialog() {
        _uiState.update {
            it.copy(
                showForgotPasswordDialog = false,
                forgotPasswordStep = 1,
                forgotPasswordCode = "",
                forgotPasswordNewPassword = "",
                forgotPasswordConfirmPassword = "",
                isForgotPasswordLoading = false,
                forgotPasswordError = null,
                forgotPasswordInfo = null
            )
        }
    }

    fun onForgotPasswordEmailChanged(email: String) {
        _uiState.update {
            it.copy(
                forgotPasswordEmail = email,
                forgotPasswordError = null
            )
        }
    }

    fun onForgotPasswordCodeChanged(code: String) {
        val filtered = code.filter { it.isDigit() }.take(6)
        _uiState.update {
            it.copy(
                forgotPasswordCode = filtered,
                forgotPasswordError = null
            )
        }
    }

    fun onForgotPasswordNewPasswordChanged(password: String) {
        _uiState.update {
            it.copy(
                forgotPasswordNewPassword = password,
                forgotPasswordError = null
            )
        }
    }

    fun onForgotPasswordConfirmPasswordChanged(confirmPassword: String) {
        _uiState.update {
            it.copy(
                forgotPasswordConfirmPassword = confirmPassword,
                forgotPasswordError = null
            )
        }
    }

    fun submitForgotPasswordEmail() {
        val current = _uiState.value
        val email = current.forgotPasswordEmail.trim()
        val role = current.forgotPasswordRole

        if (email.isBlank() || !email.contains("@")) {
            _uiState.update {
                it.copy(forgotPasswordError = "Ingresa un correo electrónico válido")
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isForgotPasswordLoading = true,
                    forgotPasswordError = null,
                    forgotPasswordInfo = null,
                    pendingResetNotificationCode = null
                )
            }
            when (val result = authRepository.requestPasswordReset(email, role)) {
                is Resource.Success -> {
                    val response = result.data
                    val fallbackCode = response.fallbackCode?.takeIf { it.isNotBlank() }
                    _uiState.update {
                        it.copy(
                            isForgotPasswordLoading = false,
                            forgotPasswordStep = 2,
                            forgotPasswordError = null,
                            forgotPasswordInfo = response.message.ifBlank {
                                "Código de recuperación enviado a $email"
                            },
                            pendingResetNotificationCode = fallbackCode
                        )
                    }
                }
                is Resource.Error -> {
                    _uiState.update {
                        it.copy(
                            isForgotPasswordLoading = false,
                            forgotPasswordError = result.message,
                            forgotPasswordInfo = null,
                            pendingResetNotificationCode = null
                        )
                    }
                }
                is Resource.Loading -> {
                    _uiState.update { it.copy(isForgotPasswordLoading = true) }
                }
            }
        }
    }

    fun submitResetPassword() {
        val current = _uiState.value
        val email = current.forgotPasswordEmail.trim()
        val role = current.forgotPasswordRole
        val code = current.forgotPasswordCode.trim()
        val newPassword = current.forgotPasswordNewPassword.trim()
        val confirmPassword = current.forgotPasswordConfirmPassword.trim()

        if (code.length != 6 || !code.all { it.isDigit() }) {
            _uiState.update {
                it.copy(forgotPasswordError = "Ingresa el código numérico de 6 dígitos")
            }
            return
        }
        if (newPassword.length < 4) {
            _uiState.update {
                it.copy(forgotPasswordError = "La nueva contraseña debe tener al menos 4 caracteres")
            }
            return
        }
        if (newPassword != confirmPassword) {
            _uiState.update {
                it.copy(forgotPasswordError = "Las contraseñas no coinciden")
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isForgotPasswordLoading = true,
                    forgotPasswordError = null
                )
            }
            when (val result = authRepository.resetPassword(email, role, code, newPassword)) {
                is Resource.Success -> {
                    val isTech = role.equals("TECH", ignoreCase = true)
                    _uiState.update { state ->
                        state.copy(
                            showForgotPasswordDialog = false,
                            forgotPasswordStep = 1,
                            forgotPasswordCode = "",
                            forgotPasswordNewPassword = "",
                            forgotPasswordConfirmPassword = "",
                            isForgotPasswordLoading = false,
                            forgotPasswordError = null,
                            forgotPasswordInfo = null,
                            email = if (!isTech) email else state.email,
                            password = if (!isTech) "" else state.password,
                            techEmail = if (isTech) email else state.techEmail,
                            techPassword = if (isTech) "" else state.techPassword,
                            errorMessage = null,
                            passwordResetSuccessMessage = result.data.message.ifBlank {
                                "Contraseña actualizada. Ahora puedes iniciar sesión con tu nueva contraseña."
                            }
                        )
                    }
                }
                is Resource.Error -> {
                    _uiState.update {
                        it.copy(
                            isForgotPasswordLoading = false,
                            forgotPasswordError = result.message
                        )
                    }
                }
                is Resource.Loading -> {
                    _uiState.update { it.copy(isForgotPasswordLoading = true) }
                }
            }
        }
    }

    fun consumePendingResetNotificationCode() {
        _uiState.update { it.copy(pendingResetNotificationCode = null) }
    }

    fun clearPasswordResetSuccessMessage() {
        _uiState.update { it.copy(passwordResetSuccessMessage = null) }
    }

    fun clearError() {
        _uiState.update {
            it.copy(
                errorMessage = null,
                verificationInfoMessage = null,
                passwordResetSuccessMessage = null
            )
        }
    }
}
