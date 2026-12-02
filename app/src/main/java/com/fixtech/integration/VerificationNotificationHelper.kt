package com.fixtech.integration

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.fixtech.R

object VerificationNotificationHelper {

    private const val CHANNEL_ID = "fixtech_verification_codes"
    private const val CHANNEL_NAME = "Códigos de verificación FixTech"
    private const val NOTIFICATION_ID = 4102
    private const val RESET_NOTIFICATION_ID = 4103

    fun showPasswordResetCodeNotification(context: Context, code: String) {
        val cleanCode = code.trim()
        if (cleanCode.isBlank()) return

        ensureChannel(context)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Recuperación de contraseña FixTech")
            .setContentText("Tu código de recuperación es: $cleanCode")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("Ingresa este código de 6 dígitos para restablecer tu contraseña en FixTech: $cleanCode")
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(RESET_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Permiso denegado por el usuario en tiempo de ejecución
        }
    }

    fun showVerificationCodeNotification(context: Context, code: String) {
        val cleanCode = code.trim()
        if (cleanCode.isBlank()) return

        ensureChannel(context)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Código de verificación FixTech")
            .setContentText("Tu código de verificación de técnico es: $cleanCode")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("Ingresa este código de 6 dígitos para completar tu registro de técnico: $cleanCode")
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Permiso denegado por el usuario en tiempo de ejecución
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notificaciones con el código de verificación de técnico"
            }
            manager.createNotificationChannel(channel)
        }
    }
}
