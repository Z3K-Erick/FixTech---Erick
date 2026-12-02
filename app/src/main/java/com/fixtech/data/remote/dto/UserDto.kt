package com.fixtech.data.remote.dto

import com.fixtech.data.local.entity.CertificateEntity
import com.fixtech.data.local.entity.UserEntity
import com.fixtech.domain.model.Certificate
import com.fixtech.domain.model.User

data class UserDto(
    val id: String = "",
    val fullName: String = "",
    val email: String = "",
    val role: String = "USER",
    val workshopCode: String = "",
    val profileImageUrl: String = ""
) {
    fun toDomain(
        notificationsEnabled: Boolean = true,
        avatarUri: String? = null
    ): User = User(
        id = id,
        fullName = fullName,
        email = email,
        role = role,
        workshopCode = workshopCode,
        notificationsEnabled = notificationsEnabled,
        avatarUri = profileImageUrl.trim().takeIf { it.isNotBlank() } ?: avatarUri
    )

    fun toEntity(
        notificationsEnabled: Boolean = true,
        avatarUri: String? = null
    ): UserEntity = UserEntity(
        id = id,
        fullName = fullName,
        email = email,
        role = role,
        workshopCode = workshopCode,
        notificationsEnabled = notificationsEnabled,
        avatarUri = profileImageUrl.trim().takeIf { it.isNotBlank() } ?: avatarUri
    )
}

fun User.toDto(): UserDto = UserDto(
    id = id,
    fullName = fullName,
    email = email,
    role = role,
    workshopCode = workshopCode,
    profileImageUrl = avatarUri.orEmpty()
)

data class LoginRequestDto(
    val email: String,
    val password: String,
    val role: String = "USER"
)

data class SendCodeRequestDto(
    val email: String
)

data class VerifyCodeRequestDto(
    val email: String,
    val code: String
)

data class VerifyPasswordRequestDto(
    val userId: String = "",
    val email: String = "",
    val role: String = "USER",
    val password: String
)

data class ForgotPasswordRequestDto(
    val email: String,
    val role: String = "USER"
)

data class ResetPasswordRequestDto(
    val email: String,
    val role: String = "USER",
    val code: String,
    val newPassword: String
)

data class RegisterRequestDto(
    val name: String,
    val email: String,
    val password: String,
    val role: String = "USER",
    val verificationCode: String = ""
)

data class AuthResponseDto(
    val success: Boolean,
    val message: String,
    val user: UserDto? = null
)

data class ApiMessageResponseDto(
    val success: Boolean,
    val message: String,
    val fallbackCode: String? = null
)

data class ImageUploadRequestDto(
    val base64: String,
    val fileName: String = "image.jpg"
)

data class ImageUploadResponseDto(
    val url: String
)

data class FileUploadRequestDto(
    val base64: String,
    val fileName: String = "certificado.pdf",
    val contentType: String = "application/pdf"
)

data class FileUploadResponseDto(
    val id: String = "",
    val url: String = "",
    val fileName: String = "",
    val contentType: String = ""
)

data class CertificateDto(
    val id: String = "",
    val technicianId: String = "",
    val title: String = "",
    val institution: String = "",
    val fileName: String = "",
    val fileUrl: String = "",
    val mimeType: String = "application/pdf"
) {
    fun toDomain(localFilePath: String = ""): Certificate = Certificate(
        id = id,
        technicianId = technicianId,
        title = title,
        institution = institution,
        fileName = fileName,
        localFilePath = localFilePath,
        fileUrl = fileUrl,
        mimeType = mimeType
    )

    fun toEntity(localFilePath: String = ""): CertificateEntity = CertificateEntity(
        id = id,
        technicianId = technicianId,
        title = title,
        institution = institution,
        fileName = fileName,
        localFilePath = localFilePath,
        fileUrl = fileUrl,
        mimeType = mimeType
    )
}

fun Certificate.toDto(): CertificateDto = CertificateDto(
    id = id,
    technicianId = technicianId,
    title = title,
    institution = institution,
    fileName = fileName,
    fileUrl = fileUrl,
    mimeType = mimeType
)
