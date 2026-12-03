package com.fixtech.presentation.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fixtech.core.ui.components.FixTechLogo
import com.fixtech.core.ui.components.FixTechLogoVariant
import com.fixtech.core.ui.theme.BackgroundDark
import com.fixtech.core.ui.theme.BorderDark
import com.fixtech.core.ui.theme.DangerRed
import com.fixtech.core.ui.theme.PrimaryBlue
import com.fixtech.core.ui.theme.SuccessGreen
import com.fixtech.core.ui.theme.SurfaceDark
import com.fixtech.core.ui.theme.TextPrimary
import com.fixtech.core.ui.theme.TextSecondary
import com.fixtech.di.FixTechViewModelFactory
import com.fixtech.integration.BiometricAuthHelper

@Composable
fun LoginScreen(
    onNavigateToHome: () -> Unit,
    onNavigateToRegister: () -> Unit = {},
    onNavigateToTechLogin: () -> Unit = {},
    authViewModel: AuthViewModel = viewModel(factory = FixTechViewModelFactory)
) {
    val uiState by authViewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var biometricError by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            authViewModel.clearLoginForm()
        }
    }

    ForgotPasswordDialog(
        uiState = uiState,
        onDismiss = authViewModel::dismissForgotPasswordDialog,
        onEmailChanged = authViewModel::onForgotPasswordEmailChanged,
        onCodeChanged = authViewModel::onForgotPasswordCodeChanged,
        onNewPasswordChanged = authViewModel::onForgotPasswordNewPasswordChanged,
        onConfirmPasswordChanged = authViewModel::onForgotPasswordConfirmPasswordChanged,
        onSubmitEmail = authViewModel::submitForgotPasswordEmail,
        onSubmitResetPassword = authViewModel::submitResetPassword,
        onConsumeResetNotificationCode = authViewModel::consumePendingResetNotificationCode
    )

    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = SurfaceDark,
        unfocusedContainerColor = SurfaceDark,
        errorContainerColor = SurfaceDark,
        focusedTextColor = TextPrimary,
        unfocusedTextColor = TextPrimary,
        errorTextColor = TextPrimary,
        focusedLabelColor = PrimaryBlue,
        unfocusedLabelColor = TextSecondary,
        errorLabelColor = DangerRed,
        focusedBorderColor = PrimaryBlue,
        unfocusedBorderColor = BorderDark,
        errorBorderColor = DangerRed,
        errorCursorColor = DangerRed
    )

    Scaffold(
        containerColor = BackgroundDark
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // Logo con llave inglesa delineada (outlined, sin relleno) inclinada a la derecha (/)
            FixTechLogo(
                variant = FixTechLogoVariant.USER,
                size = 56.dp,
                showHalo = true
            )

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = "Bienvenido a FixTech",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "Ingresa tus datos para continuar",
                fontSize = 13.sp,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(32.dp))

            val displayError = biometricError ?: uiState.errorMessage
            if (displayError != null) {
                Text(
                    text = displayError,
                    fontSize = 13.sp,
                    color = DangerRed,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            } else if (!uiState.passwordResetSuccessMessage.isNullOrBlank()) {
                Text(
                    text = uiState.passwordResetSuccessMessage ?: "",
                    fontSize = 13.sp,
                    color = SuccessGreen,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }

            // Campo Correo Electrónico
            OutlinedTextField(
                value = uiState.email,
                onValueChange = authViewModel::onEmailChanged,
                label = { Text("Correo electrónico") },
                placeholder = { Text("ejemplo@fixtech.com", color = TextSecondary) },
                singleLine = true,
                isError = uiState.isEmailError,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                colors = textFieldColors
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Campo Contraseña
            OutlinedTextField(
                value = uiState.password,
                onValueChange = authViewModel::onPasswordChanged,
                label = { Text("Contraseña") },
                placeholder = { Text("••••••••", color = TextSecondary) },
                singleLine = true,
                isError = uiState.isPasswordError,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                colors = textFieldColors
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = {
                        biometricError = null
                        authViewModel.openForgotPasswordDialog(
                            role = "USER",
                            prefillEmail = uiState.email
                        )
                    }
                ) {
                    Text(
                        text = "¿Olvidaste tu contraseña?",
                        fontSize = 13.sp,
                        color = PrimaryBlue
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Botón Principal: "Iniciar Sesión"
            Button(
                onClick = {
                    biometricError = null
                    authViewModel.validateUserLogin(onSuccess = onNavigateToHome)
                },
                enabled = !uiState.isLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PrimaryBlue,
                    contentColor = Color.White
                )
            ) {
                if (uiState.isLoading) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Text(
                        text = "Iniciar Sesión",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Botón Secundario Delineado: "Iniciar sesión con huella"
            OutlinedButton(
                onClick = {
                    biometricError = null
                    val isEnabled = BiometricAuthHelper.isBiometricEnabled(context, isTech = false)
                    if (!isEnabled) {
                        biometricError = "El acceso con huella está desactivado. Actívalo en tu Perfil > Preferencias."
                    } else if (!BiometricAuthHelper.canAuthenticate(context)) {
                        biometricError = BiometricAuthHelper.getHardwareErrorMessage(context)
                    } else {
                        val activity = BiometricAuthHelper.findFragmentActivity(context)
                        if (activity != null) {
                            BiometricAuthHelper.authenticate(
                                activity = activity,
                                title = "Iniciar sesión con huella",
                                subtitle = "Coloca tu huella digital para ingresar",
                                onSuccess = {
                                    biometricError = null
                                    authViewModel.onBiometricLoginSuccess(
                                        isTech = false,
                                        onSuccess = onNavigateToHome
                                    )
                                },
                                onError = { error ->
                                    biometricError = error
                                }
                            )
                        } else {
                            biometricError = "No se pudo iniciar el servicio biométrico."
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = SurfaceDark,
                    contentColor = Color.White
                ),
                border = BorderStroke(1.dp, BorderDark)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Fingerprint,
                        contentDescription = "Huella digital",
                        tint = PrimaryBlue,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Iniciar sesión con huella",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            TextButton(
                onClick = {
                    biometricError = null
                    authViewModel.clearLoginForm()
                    onNavigateToRegister()
                }
            ) {
                Text(
                    text = "¿No tienes cuenta? Regístrate",
                    fontSize = 14.sp,
                    color = PrimaryBlue
                )
            }

            TextButton(
                onClick = {
                    biometricError = null
                    authViewModel.clearLoginForm()
                    onNavigateToTechLogin()
                }
            ) {
                Text(
                    text = "Acceso Técnico (Administrador)",
                    fontSize = 13.sp,
                    color = TextSecondary
                )
            }
        }
    }
}
