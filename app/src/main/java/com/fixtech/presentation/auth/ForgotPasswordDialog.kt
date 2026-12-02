package com.fixtech.presentation.auth

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.fixtech.core.ui.theme.BackgroundDark
import com.fixtech.core.ui.theme.BorderDark
import com.fixtech.core.ui.theme.DangerRed
import com.fixtech.core.ui.theme.PrimaryBlue
import com.fixtech.core.ui.theme.SurfaceDark
import com.fixtech.core.ui.theme.TextPrimary
import com.fixtech.core.ui.theme.TextSecondary
import com.fixtech.integration.VerificationNotificationHelper

@Composable
internal fun ForgotPasswordDialog(
    uiState: AuthUiState,
    onDismiss: () -> Unit,
    onEmailChanged: (String) -> Unit,
    onCodeChanged: (String) -> Unit,
    onNewPasswordChanged: (String) -> Unit,
    onConfirmPasswordChanged: (String) -> Unit,
    onSubmitEmail: () -> Unit,
    onSubmitResetPassword: () -> Unit,
    onConsumeResetNotificationCode: () -> Unit
) {
    val context = LocalContext.current

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        onSubmitEmail()
    }

    LaunchedEffect(uiState.pendingResetNotificationCode) {
        val code = uiState.pendingResetNotificationCode
        if (!code.isNullOrBlank()) {
            VerificationNotificationHelper.showPasswordResetCodeNotification(context, code)
            onConsumeResetNotificationCode()
        }
    }

    if (!uiState.showForgotPasswordDialog) return

    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = BackgroundDark,
        unfocusedContainerColor = BackgroundDark,
        errorContainerColor = BackgroundDark,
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

    val isStep1 = uiState.forgotPasswordStep == 1
    val isTechRole = uiState.forgotPasswordRole.equals("TECH", ignoreCase = true)

    AlertDialog(
        onDismissRequest = {
            if (!uiState.isForgotPasswordLoading) onDismiss()
        },
        containerColor = SurfaceDark,
        shape = RoundedCornerShape(14.dp),
        title = {
            Text(
                text = if (isStep1) {
                    "Recuperar contraseña"
                } else {
                    "Restablecer contraseña"
                },
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (isStep1) {
                    Text(
                        text = if (isTechRole) {
                            "Ingresa el correo de tu cuenta de técnico. Te enviaremos un código de 6 dígitos para restablecer tu contraseña."
                        } else {
                            "Ingresa el correo de tu cuenta. Te enviaremos un código de 6 dígitos para restablecer tu contraseña."
                        },
                        fontSize = 13.sp,
                        color = TextSecondary,
                        lineHeight = 18.sp
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    OutlinedTextField(
                        value = uiState.forgotPasswordEmail,
                        onValueChange = onEmailChanged,
                        label = { Text("Correo electrónico") },
                        placeholder = {
                            Text(
                                if (isTechRole) "tecnico@fixtech.com" else "ejemplo@fixtech.com",
                                color = TextSecondary
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        colors = textFieldColors
                    )
                } else {
                    if (!uiState.forgotPasswordInfo.isNullOrBlank()) {
                        Text(
                            text = uiState.forgotPasswordInfo,
                            fontSize = 12.sp,
                            color = PrimaryBlue,
                            lineHeight = 17.sp
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    OutlinedTextField(
                        value = uiState.forgotPasswordCode,
                        onValueChange = onCodeChanged,
                        label = { Text("Código de 6 dígitos") },
                        placeholder = { Text("123456", color = TextSecondary) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = textFieldColors
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = uiState.forgotPasswordNewPassword,
                        onValueChange = onNewPasswordChanged,
                        label = { Text("Nueva contraseña") },
                        placeholder = { Text("••••••••", color = TextSecondary) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        colors = textFieldColors
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = uiState.forgotPasswordConfirmPassword,
                        onValueChange = onConfirmPasswordChanged,
                        label = { Text("Confirmar nueva contraseña") },
                        placeholder = { Text("••••••••", color = TextSecondary) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        colors = textFieldColors
                    )
                }

                if (!uiState.forgotPasswordError.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = uiState.forgotPasswordError,
                        fontSize = 12.sp,
                        color = DangerRed,
                        lineHeight = 16.sp
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (isStep1) {
                        val needsNotificationPermission =
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.POST_NOTIFICATIONS
                                ) != PackageManager.PERMISSION_GRANTED
                        if (needsNotificationPermission) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            onSubmitEmail()
                        }
                    } else {
                        onSubmitResetPassword()
                    }
                },
                enabled = !uiState.isForgotPasswordLoading,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PrimaryBlue,
                    contentColor = Color.White
                )
            ) {
                if (uiState.isForgotPasswordLoading) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Text(
                        text = if (isStep1) "Enviar código" else "Actualizar contraseña",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                enabled = !uiState.isForgotPasswordLoading,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, BorderDark),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = BackgroundDark,
                    contentColor = TextPrimary
                )
            ) {
                Text(
                    text = "Cancelar",
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    )
}
