package com.fixtech.presentation.auth

data class AuthUiState(
    // User login
    val email: String = "",
    val password: String = "",
    val isEmailError: Boolean = false,
    val isPasswordError: Boolean = false,

    // User register
    val registerFullName: String = "",
    val registerEmail: String = "",
    val registerPassword: String = "",
    val isRegisterFullNameError: Boolean = false,
    val isRegisterEmailError: Boolean = false,
    val isRegisterPasswordError: Boolean = false,

    // Tech login
    val techEmail: String = "",
    val techPassword: String = "",
    val isTechEmailError: Boolean = false,
    val isTechPasswordError: Boolean = false,

    // Tech register
    val techFullName: String = "",
    val techRegisterEmail: String = "",
    val workshopCode: String = "",
    val techRegisterPassword: String = "",
    val isTechFullNameError: Boolean = false,
    val isTechRegisterEmailError: Boolean = false,
    val isWorkshopCodeError: Boolean = false,
    val isTechRegisterPasswordError: Boolean = false,

    // Envío de código de confirmación (Backend + Notificación local fallback)
    val isSendingCode: Boolean = false,
    val verificationInfoMessage: String? = null,
    val pendingNotificationCode: String? = null,

    // Recuperación de contraseña (2 pasos: correo -> código + nueva contraseña)
    val showForgotPasswordDialog: Boolean = false,
    val forgotPasswordStep: Int = 1,
    val forgotPasswordRole: String = "USER",
    val forgotPasswordEmail: String = "",
    val forgotPasswordCode: String = "",
    val forgotPasswordNewPassword: String = "",
    val forgotPasswordConfirmPassword: String = "",
    val isForgotPasswordLoading: Boolean = false,
    val forgotPasswordError: String? = null,
    val forgotPasswordInfo: String? = null,
    val pendingResetNotificationCode: String? = null,
    val passwordResetSuccessMessage: String? = null,

    // UI flags obligatorios (Bloque 3)
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)
