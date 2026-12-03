package com.fixtech.presentation.auth

import android.util.Patterns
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

    companion object {
        private const val MIN_PASSWORD_LENGTH = 6
        private const val MIN_NAME_LETTERS = 2
        private val NAME_REGEX = Regex("^[\\p{L}]+(?:\\s+[\\p{L}]+)*$")
        private val EMAIL_FALLBACK_REGEX =
            Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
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

    private fun isValidFullName(name: String): Boolean {
        val trimmed = name.trim()
        return trimmed.count { it.isLetter() } >= MIN_NAME_LETTERS && NAME_REGEX.matches(trimmed)
    }

    private fun isValidRegistrationPassword(password: String): Boolean {
        return password.isNotBlank() && password.length >= MIN_PASSWORD_LENGTH
    }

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
            val credentials = sessionManager?.getBiometricCredentials(isTech = isTech)
            if (credentials == null || credentials.email.isBlank() || credentials.userId.isBlank()) {
                sessionManager?.clearBiometricCredentials(isTech = isTech)
                sessionManager?.clearSession()
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = if (isTech) {
                            "No hay credenciales biométricas válidas guardadas. Inicia sesión con tu correo y contraseña de técnico."
                        } else {
                            "No hay credenciales biométricas válidas guardadas. Inicia sesión con tu correo y contraseña."
                        }
                    )
                }
                return@launch
            }

            val expectedRole = if (isTech) "TECH" else "USER"
            if (!credentials.role.equals(expectedRole, ignoreCase = true)) {
                sessionManager?.clearBiometricCredentials(isTech = isTech)
                sessionManager?.clearSession()
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "Las credenciales biométricas no corresponden a este tipo de cuenta. Inicia sesión con tu correo y contraseña."
                    )
                }
                return@launch
            }

            if (credentials.password.isNotBlank()) {
                when (val loginResult = authRepository.login(credentials.email, credentials.password, expectedRole)) {
                    is Resource.Success -> {
                        val user = loginResult.data
                        sessionManager?.saveSession(
                            userId = user.id,
                            name = user.fullName,
                            role = expectedRole,
                            avatarUrl = user.avatarUri
                        )
                        _uiState.update { it.copy(isLoading = false, errorMessage = null) }
                        onSuccess()
                    }
                    is Resource.Error -> {
                        val httpCode = (loginResult.throwable as? retrofit2.HttpException)?.code()
                        val invalidOrMissing = httpCode == 401 || httpCode == 404 ||
                            loginResult.message.contains("no existe", ignoreCase = true) ||
                            loginResult.message.contains("incorrect", ignoreCase = true) ||
                            loginResult.message.contains("eliminada", ignoreCase = true)
                        if (invalidOrMissing) {
                            sessionManager?.clearBiometricCredentials(isTech = isTech)
                            sessionManager?.clearSession()
                            _uiState.update {
                                it.copy(
                                    isLoading = false,
                                    errorMessage = "Esta cuenta ya no existe o las credenciales cambiaron. Inicia sesión con tu correo y contraseña."
                                )
                            }
                        } else {
                            _uiState.update {
                                it.copy(
                                    isLoading = false,
                                    errorMessage = loginResult.message
                                )
                            }
                        }
                    }
                    is Resource.Loading -> Unit
                }
                return@launch
            }

            // Compatibilidad con sesiones previas sin contraseña almacenada: validar existencia en servidor
            when (val checkResult = authRepository.verifyAccountExists(credentials.userId)) {
                is Resource.Success -> {
                    val user = checkResult.data
                    authRepository.restoreSession(
                        userId = user.id,
                        name = user.fullName.ifBlank { credentials.fullName },
                        role = expectedRole
                    )
                    sessionManager?.saveSession(
                        userId = user.id,
                        name = user.fullName.ifBlank { credentials.fullName },
                        role = expectedRole,
                        avatarUrl = user.avatarUri
                    )
                    _uiState.update { it.copy(isLoading = false, errorMessage = null) }
                    onSuccess()
                }
                is Resource.Error -> {
                    val httpCode = (checkResult.throwable as? retrofit2.HttpException)?.code()
                    val accountMissing = httpCode == 401 || httpCode == 404 ||
                        checkResult.message.contains("no existe", ignoreCase = true) ||
                        checkResult.message.contains("eliminada", ignoreCase = true)
                    if (accountMissing) {
                        sessionManager?.clearBiometricCredentials(isTech = isTech)
                        sessionManager?.clearSession()
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                errorMessage = "Esta cuenta ya no existe. Inicia sesión con tu correo y contraseña."
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                errorMessage = checkResult.message
                            )
                        }
                    }
                }
                is Resource.Loading -> Unit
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
        val emailTrimmed = current.email.trim()
        val emailNotBlank = emailTrimmed.isNotBlank()
        val emailValid = isValidEmail(emailTrimmed)
        val passwordValid = current.password.isNotBlank()
        val validationError = when {
            !emailNotBlank && !passwordValid -> "Ingresa tu correo electrónico y contraseña"
            !emailNotBlank -> "Ingresa tu correo electrónico"
            !emailValid -> "Ingresa un correo electrónico válido (ej. usuario@dominio.com)"
            !passwordValid -> "Ingresa tu contraseña"
            else -> null
        }
        _uiState.update {
            it.copy(
                isEmailError = !emailValid,
                isPasswordError = !passwordValid,
                errorMessage = validationError
            )
        }
        if (emailValid && passwordValid) {
            val emailToLogin = emailTrimmed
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
        val nameValid = isValidFullName(current.registerFullName)
        val emailValid = isValidEmail(current.registerEmail)
        val passwordValid = isValidRegistrationPassword(current.registerPassword)
        val allBlank = current.registerFullName.isBlank() &&
            current.registerEmail.isBlank() &&
            current.registerPassword.isBlank()
        val validationError = when {
            allBlank -> "Completa todos los campos obligatorios"
            !nameValid -> "Ingresa un nombre válido (al menos 2 letras, solo letras y espacios)"
            !emailValid -> "Ingresa un correo electrónico válido (ej. usuario@dominio.com)"
            !passwordValid -> "La contraseña debe tener al menos $MIN_PASSWORD_LENGTH caracteres"
            else -> null
        }
        _uiState.update {
            it.copy(
                isRegisterFullNameError = !nameValid,
                isRegisterEmailError = !emailValid,
                isRegisterPasswordError = !passwordValid,
                errorMessage = validationError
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
        val emailTrimmed = current.techEmail.trim()
        val emailNotBlank = emailTrimmed.isNotBlank()
        val emailValid = isValidEmail(emailTrimmed)
        val passwordValid = current.techPassword.isNotBlank()
        val validationError = when {
            !emailNotBlank && !passwordValid -> "Ingresa tu correo electrónico y contraseña"
            !emailNotBlank -> "Ingresa tu correo electrónico"
            !emailValid -> "Ingresa un correo electrónico válido (ej. tecnico@dominio.com)"
            !passwordValid -> "Ingresa tu contraseña"
            else -> null
        }
        _uiState.update {
            it.copy(
                isTechEmailError = !emailValid,
                isTechPasswordError = !passwordValid,
                errorMessage = validationError
            )
        }
        if (emailValid && passwordValid) {
            val email = emailTrimmed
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
        val nameValid = isValidFullName(current.techFullName)
        val emailValid = isValidEmail(current.techRegisterEmail)
        val codeValid = current.workshopCode.trim().length == 6
        val passwordValid = isValidRegistrationPassword(current.techRegisterPassword)
        val allBlank = current.techFullName.isBlank() &&
            current.techRegisterEmail.isBlank() &&
            current.workshopCode.isBlank() &&
            current.techRegisterPassword.isBlank()
        val validationError = when {
            allBlank -> "Completa todos los campos obligatorios"
            !nameValid -> "Ingresa un nombre válido (al menos 2 letras, solo letras y espacios)"
            !emailValid -> "Ingresa un correo electrónico válido (ej. tecnico@dominio.com)"
            !codeValid -> "Ingresa el código de verificación de 6 dígitos"
            !passwordValid -> "La contraseña debe tener al menos $MIN_PASSWORD_LENGTH caracteres"
            else -> null
        }
        _uiState.update {
            it.copy(
                isTechFullNameError = !nameValid,
                isTechRegisterEmailError = !emailValid,
                isWorkshopCodeError = !codeValid,
                isTechRegisterPasswordError = !passwordValid,
                errorMessage = validationError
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
        if (!isValidEmail(trimmedEmail)) {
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

        if (!isValidEmail(email)) {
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

    fun clearLoginForm() {
        _uiState.update {
            it.copy(
                email = "",
                password = "",
                isEmailError = false,
                isPasswordError = false,
                errorMessage = null,
                passwordResetSuccessMessage = null
            )
        }
    }

    fun clearTechLoginForm() {
        _uiState.update {
            it.copy(
                techEmail = "",
                techPassword = "",
                isTechEmailError = false,
                isTechPasswordError = false,
                errorMessage = null,
                passwordResetSuccessMessage = null
            )
        }
    }

    fun clearRegisterForm() {
        _uiState.update {
            it.copy(
                registerFullName = "",
                registerEmail = "",
                registerPassword = "",
                isRegisterFullNameError = false,
                isRegisterEmailError = false,
                isRegisterPasswordError = false,
                errorMessage = null
            )
        }
    }

    fun clearTechRegisterForm() {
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
                errorMessage = null
            )
        }
    }
}
