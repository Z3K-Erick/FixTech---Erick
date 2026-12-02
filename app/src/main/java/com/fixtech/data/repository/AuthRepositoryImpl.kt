package com.fixtech.data.repository

import android.content.Context
import com.fixtech.core.common.Constants
import com.fixtech.core.common.Resource
import com.fixtech.core.common.Result
import com.fixtech.data.local.SessionManager
import com.fixtech.data.local.dao.UserDao
import com.fixtech.data.local.entity.CertificateEntity
import com.fixtech.data.local.entity.UserEntity
import com.fixtech.data.local.entity.toDomain
import com.fixtech.data.local.entity.toEntity
import com.fixtech.data.remote.api.FixTechApiService
import com.fixtech.data.remote.dto.ApiMessageResponseDto
import com.fixtech.data.remote.dto.CertificateDto
import com.fixtech.data.remote.dto.ForgotPasswordRequestDto
import com.fixtech.data.remote.dto.LoginRequestDto
import com.fixtech.data.remote.dto.RegisterRequestDto
import com.fixtech.data.remote.dto.ResetPasswordRequestDto
import com.fixtech.data.remote.dto.SendCodeRequestDto
import com.fixtech.data.remote.dto.UserDto
import com.fixtech.data.remote.dto.VerifyCodeRequestDto
import com.fixtech.data.remote.dto.VerifyPasswordRequestDto
import com.fixtech.data.remote.dto.toDto
import com.fixtech.domain.model.Certificate
import com.fixtech.domain.model.User
import com.fixtech.domain.repository.AuthRepository
import com.fixtech.integration.CertificateDocumentHelper
import com.fixtech.integration.MediaPickerHelper
import com.google.gson.Gson
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.HttpException

class AuthRepositoryImpl(
    private val userDao: UserDao,
    private val sessionManager: SessionManager? = null,
    private val apiService: FixTechApiService? = null,
    private val appContext: Context? = null
) : AuthRepository {

    private val repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _currentUser = MutableStateFlow(
        User(
            id = Constants.DEFAULT_USER_ID,
            fullName = "Usuario",
            email = "",
            role = "USER",
            notificationsEnabled = true,
            avatarUri = null
        )
    )
    override val currentUser: StateFlow<User> = _currentUser.asStateFlow()

    private val _currentTech = MutableStateFlow(
        User(
            id = Constants.DEFAULT_TECH_ID,
            fullName = Constants.DEFAULT_TECH_NAME,
            email = "carlos@fixtech.com",
            role = "TECH",
            notificationsEnabled = true,
            avatarUri = null
        )
    )
    override val currentTech: StateFlow<User> = _currentTech.asStateFlow()

    private val _currentUserId = MutableStateFlow(Constants.DEFAULT_USER_ID)

    init {
        repositoryScope.launch {
            val savedUser = userDao.getUserById(Constants.DEFAULT_USER_ID)
            if (savedUser != null) {
                _currentUser.value = savedUser.toDomain()
                _currentUserId.value = savedUser.id
            }
            val savedTech = userDao.getUserById(Constants.DEFAULT_TECH_ID)
            if (savedTech != null) {
                _currentTech.value = savedTech.toDomain()
            } else {
                userDao.upsertUser(
                    UserEntity(
                        id = Constants.DEFAULT_TECH_ID,
                        fullName = Constants.DEFAULT_TECH_NAME,
                        email = "carlos@fixtech.com",
                        role = "TECH",
                        notificationsEnabled = true,
                        avatarUri = null
                    )
                )
            }
            if (userDao.getUserById("admin-other") == null) {
                userDao.upsertUser(
                    UserEntity(
                        id = "admin-other",
                        fullName = "Ana R.",
                        email = "ana@fixtech.com",
                        role = "TECH",
                        notificationsEnabled = true,
                        avatarUri = null
                    )
                )
            }

            // Si existe una sesión activa en DataStore, restauramos el usuario/técnico activo en memoria
            val activeSession = sessionManager?.sessionFlow?.firstOrNull()
            if (activeSession != null && activeSession.isLoggedIn) {
                restoreSession(
                    userId = activeSession.userId,
                    name = activeSession.userName,
                    role = activeSession.role
                )
            }
        }
    }

    override fun observeCurrentUserId(): Flow<String> = _currentUserId.asStateFlow()

    override fun observeAllCertificates(): Flow<Map<String, List<Certificate>>> {
        return userDao.observeAllCertificates().map { entities ->
            entities.map { it.toDomain() }.groupBy { it.technicianId }
        }
    }

    override fun observeCertificatesForTech(technicianId: String): Flow<List<Certificate>> {
        return userDao.observeCertificatesForTech(technicianId).map { entities ->
            entities.map { it.toDomain() }
        }
    }

    override fun observeCertificatesCountForTech(technicianId: String): Flow<Int> {
        return userDao.observeCertificatesCountForTech(technicianId)
    }

    override suspend fun login(email: String, password: String, role: String): Result<User> =
        withContext(Dispatchers.IO) {
            val normalizedRole = if (role.equals("TECH", ignoreCase = true)) "TECH" else "USER"
            val trimmedEmail = email.trim()
            if (trimmedEmail.isBlank() || password.isBlank()) {
                return@withContext Resource.Error("Ingresa tu correo electrónico y contraseña")
            }

            val api = apiService
                ?: return@withContext Resource.Error("Servicio de autenticación no disponible")

            try {
                val response = api.login(
                    LoginRequestDto(
                        email = trimmedEmail,
                        password = password,
                        role = normalizedRole
                    )
                )
                val remoteUser = response.user
                if (response.success && remoteUser != null) {
                    if (!remoteUser.role.equals(normalizedRole, ignoreCase = true)) {
                        val roleError = if (normalizedRole == "TECH") {
                            "Esta cuenta pertenece a un usuario normal y no tiene acceso de técnico"
                        } else {
                            "Esta cuenta pertenece a un técnico; inicia sesión desde el acceso de técnicos"
                        }
                        return@withContext Resource.Error(roleError)
                    }
                    val savedUser = persistRemoteUserAndSession(
                        remoteUser = remoteUser,
                        fallbackEmail = trimmedEmail,
                        fallbackName = remoteUser.fullName,
                        fallbackRole = normalizedRole,
                        fallbackWorkshopCode = remoteUser.workshopCode,
                        password = password
                    )
                    Resource.Success(savedUser)
                } else {
                    Resource.Error(response.message.ifBlank { "Credenciales incorrectas" })
                }
            } catch (e: HttpException) {
                val serverMessage = extractHttpErrorMessage(e) ?: "Credenciales incorrectas"
                Resource.Error(serverMessage, e)
            } catch (e: ConnectException) {
                Resource.Error("No se pudo conectar con el servidor. Verifica tu conexión a internet.", e)
            } catch (e: SocketTimeoutException) {
                Resource.Error("El servidor tardó demasiado en responder. Intenta de nuevo.", e)
            } catch (e: IOException) {
                Resource.Error("Error de conexión con el servidor. Intenta de nuevo.", e)
            } catch (e: Exception) {
                Resource.Error("No se pudo iniciar sesión. Intenta de nuevo.", e)
            }
        }

    override suspend fun register(
        name: String,
        email: String,
        password: String,
        role: String,
        verificationCode: String
    ): Result<User> = withContext(Dispatchers.IO) {
        val normalizedRole = if (role.equals("TECH", ignoreCase = true)) "TECH" else "USER"
        val trimmedName = name.trim()
        val trimmedEmail = email.trim()
        val trimmedCode = verificationCode.trim()
        val api = apiService
            ?: return@withContext Resource.Error("Servicio de registro no disponible")

        try {
            val response = api.register(
                RegisterRequestDto(
                    name = trimmedName,
                    email = trimmedEmail,
                    password = password,
                    role = normalizedRole,
                    verificationCode = trimmedCode
                )
            )
            val remoteUser = response.user
            if (response.success && remoteUser != null) {
                val savedUser = persistRemoteUserAndSession(
                    remoteUser = remoteUser,
                    fallbackEmail = trimmedEmail,
                    fallbackName = trimmedName,
                    fallbackRole = normalizedRole,
                    fallbackWorkshopCode = trimmedCode,
                    password = password
                )
                Resource.Success(savedUser)
            } else {
                Resource.Error(response.message.ifBlank { "No se pudo registrar la cuenta" })
            }
        } catch (e: HttpException) {
            val serverMessage = extractHttpErrorMessage(e) ?: "Datos de registro inválidos"
            Resource.Error(serverMessage, e)
        } catch (e: ConnectException) {
            Resource.Error("No se pudo conectar con el servidor. Verifica tu conexión a internet.", e)
        } catch (e: SocketTimeoutException) {
            Resource.Error("El servidor tardó demasiado en responder. Intenta de nuevo.", e)
        } catch (e: IOException) {
            Resource.Error("Error de conexión con el servidor. Intenta de nuevo.", e)
        } catch (e: Exception) {
            Resource.Error("No se pudo registrar la cuenta. Intenta de nuevo.", e)
        }
    }

    override suspend fun sendVerificationCode(email: String): Result<ApiMessageResponseDto> =
        withContext(Dispatchers.IO) {
            val trimmedEmail = email.trim()
            if (trimmedEmail.isBlank() || !trimmedEmail.contains("@")) {
                return@withContext Resource.Error("Ingresa un correo electrónico válido para enviar el código")
            }

            val api = apiService
                ?: return@withContext Resource.Error("Servicio de verificación no disponible")

            try {
                val response = api.requestVerificationCode(SendCodeRequestDto(email = trimmedEmail))
                if (response.success) {
                    Resource.Success(response)
                } else {
                    Resource.Error(response.message.ifBlank { "No se pudo enviar el código" })
                }
            } catch (e: HttpException) {
                val msg = extractHttpErrorMessage(e) ?: "No se pudo generar el código de verificación"
                Resource.Error(msg, e)
            } catch (e: Exception) {
                Resource.Error("No se pudo conectar con el servidor para solicitar el código", e)
            }
        }

    override suspend fun verifyVerificationCode(email: String, code: String): Result<ApiMessageResponseDto> =
        withContext(Dispatchers.IO) {
            val trimmedEmail = email.trim()
            val trimmedCode = code.trim()
            if (trimmedEmail.isBlank() || trimmedCode.isBlank()) {
                return@withContext Resource.Error("Ingresa tu correo y el código de 6 dígitos")
            }

            val api = apiService
                ?: return@withContext Resource.Error("Servicio de verificación no disponible")

            try {
                val response = api.verifyVerificationCode(
                    VerifyCodeRequestDto(email = trimmedEmail, code = trimmedCode)
                )
                if (response.success) {
                    Resource.Success(response)
                } else {
                    Resource.Error(response.message.ifBlank { "Código de verificación inválido o expirado" })
                }
            } catch (e: HttpException) {
                val msg = extractHttpErrorMessage(e) ?: "Código de verificación inválido o expirado"
                Resource.Error(msg, e)
            } catch (e: Exception) {
                Resource.Error("No se pudo validar el código con el servidor", e)
            }
        }

    override suspend fun requestPasswordReset(email: String, role: String): Result<ApiMessageResponseDto> =
        withContext(Dispatchers.IO) {
            val trimmedEmail = email.trim()
            val normalizedRole = if (role.equals("TECH", ignoreCase = true)) "TECH" else "USER"
            if (trimmedEmail.isBlank() || !trimmedEmail.contains("@")) {
                return@withContext Resource.Error("Ingresa un correo electrónico válido")
            }

            val api = apiService
                ?: return@withContext Resource.Error("Servicio de recuperación no disponible")

            try {
                val response = api.forgotPassword(
                    ForgotPasswordRequestDto(
                        email = trimmedEmail,
                        role = normalizedRole
                    )
                )
                if (response.success) {
                    Resource.Success(response)
                } else {
                    Resource.Error(response.message.ifBlank { "No se pudo enviar el código de recuperación" })
                }
            } catch (e: HttpException) {
                val msg = extractHttpErrorMessage(e)
                    ?: if (e.code() == 404) {
                        "No existe una cuenta registrada con ese correo electrónico"
                    } else {
                        "No se pudo solicitar el código de recuperación"
                    }
                Resource.Error(msg, e)
            } catch (e: ConnectException) {
                Resource.Error("No se pudo conectar con el servidor. Verifica tu conexión a internet.", e)
            } catch (e: SocketTimeoutException) {
                Resource.Error("El servidor tardó demasiado en responder. Intenta de nuevo.", e)
            } catch (e: IOException) {
                Resource.Error("Error de conexión con el servidor. Intenta de nuevo.", e)
            } catch (e: Exception) {
                Resource.Error("No se pudo solicitar el código de recuperación", e)
            }
        }

    override suspend fun resetPassword(
        email: String,
        role: String,
        code: String,
        newPassword: String
    ): Result<ApiMessageResponseDto> = withContext(Dispatchers.IO) {
        val trimmedEmail = email.trim()
        val normalizedRole = if (role.equals("TECH", ignoreCase = true)) "TECH" else "USER"
        val trimmedCode = code.trim()
        val trimmedPassword = newPassword.trim()

        if (trimmedEmail.isBlank() || trimmedCode.isBlank() || trimmedPassword.isBlank()) {
            return@withContext Resource.Error("Completa el código de 6 dígitos y la nueva contraseña")
        }

        val api = apiService
            ?: return@withContext Resource.Error("Servicio de recuperación no disponible")

        try {
            val response = api.resetPassword(
                ResetPasswordRequestDto(
                    email = trimmedEmail,
                    role = normalizedRole,
                    code = trimmedCode,
                    newPassword = trimmedPassword
                )
            )
            if (response.success) {
                // Sincronizar usuario en caché Room si existe (UserEntity no almacena contraseña en texto plano)
                runCatching {
                    val cachedUser = userDao.getUserByEmailAndRole(trimmedEmail, normalizedRole)
                    if (cachedUser != null) {
                        userDao.upsertUser(cachedUser)
                    }
                }
                // Limpiar credenciales biométricas previas asociadas a ese correo/rol
                val isTech = normalizedRole == "TECH"
                sessionManager?.clearBiometricCredentialsForEmail(trimmedEmail, isTech = isTech)
                val activeRoleMatchesEmail = if (isTech) {
                    _currentTech.value.email.equals(trimmedEmail, ignoreCase = true)
                } else {
                    _currentUser.value.email.equals(trimmedEmail, ignoreCase = true)
                }
                if (activeRoleMatchesEmail) {
                    sessionManager?.clearBiometricCredentials(isTech = isTech)
                }
                Resource.Success(response)
            } else {
                Resource.Error(response.message.ifBlank { "No se pudo actualizar la contraseña" })
            }
        } catch (e: HttpException) {
            val msg = extractHttpErrorMessage(e) ?: "Código de recuperación inválido o expirado"
            Resource.Error(msg, e)
        } catch (e: ConnectException) {
            Resource.Error("No se pudo conectar con el servidor. Verifica tu conexión a internet.", e)
        } catch (e: SocketTimeoutException) {
            Resource.Error("El servidor tardó demasiado en responder. Intenta de nuevo.", e)
        } catch (e: IOException) {
            Resource.Error("Error de conexión con el servidor. Intenta de nuevo.", e)
        } catch (e: Exception) {
            Resource.Error("No se pudo restablecer la contraseña. Intenta de nuevo.", e)
        }
    }

    private fun extractHttpErrorMessage(e: HttpException): String? {
        return try {
            val body = e.response()?.errorBody()?.string().orEmpty()
            if (body.isBlank()) return null
            Gson().fromJson(body, ApiMessageResponseDto::class.java)?.message?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveTechId(email: String, explicitId: String? = null): String {
        if (!explicitId.isNullOrBlank()) return explicitId.trim()
        val normalized = email.trim().lowercase()
        return when (normalized) {
            "" -> Constants.DEFAULT_TECH_ID
            "carlos@fixtech.com" -> "admin-current"
            "ana@fixtech.com" -> "admin-other"
            else -> "tech_$normalized"
        }
    }

    private suspend fun persistRemoteUserAndSession(
        remoteUser: UserDto?,
        fallbackEmail: String,
        fallbackName: String,
        fallbackRole: String,
        fallbackWorkshopCode: String,
        password: String = ""
    ): User {
        val role = remoteUser?.role?.ifBlank { fallbackRole } ?: fallbackRole
        val email = remoteUser?.email?.ifBlank { fallbackEmail } ?: fallbackEmail
        val name = remoteUser?.fullName?.ifBlank { fallbackName } ?: fallbackName
        val workshopCode = remoteUser?.workshopCode?.ifBlank { fallbackWorkshopCode } ?: fallbackWorkshopCode
        val remoteAvatarUrl = MediaPickerHelper.toRemoteImageUrlOrEmpty(
            remoteUser?.profileImageUrl.orEmpty()
        ).ifBlank { null }

        return if (role.equals("TECH", ignoreCase = true)) {
            registerTechLocal(
                fullName = name,
                email = email,
                workshopCode = workshopCode,
                password = password,
                explicitId = remoteUser?.id,
                remoteAvatarUrl = remoteAvatarUrl
            )
        } else {
            registerUserLocal(
                fullName = name,
                email = email,
                password = password,
                remoteAvatarUrl = remoteAvatarUrl
            )
        }
    }

    override suspend fun loginUser(email: String, password: String): User {
        return when (val result = login(email, password, "USER")) {
            is Resource.Success -> result.data
            is Resource.Error -> throw IllegalStateException(result.message)
            is Resource.Loading -> throw IllegalStateException("Autenticación en progreso")
        }
    }

    override suspend fun registerUser(fullName: String, email: String, password: String): User {
        return when (val result = register(fullName, email, password, "USER")) {
            is Resource.Success -> result.data
            is Resource.Error -> throw IllegalStateException(result.message)
            is Resource.Loading -> throw IllegalStateException("Registro en progreso")
        }
    }

    override suspend fun loginTech(email: String, password: String): User {
        return when (val result = login(email, password, "TECH")) {
            is Resource.Success -> result.data
            is Resource.Error -> throw IllegalStateException(result.message)
            is Resource.Loading -> throw IllegalStateException("Autenticación en progreso")
        }
    }

    override suspend fun registerTech(
        fullName: String,
        email: String,
        workshopCode: String,
        password: String
    ): User {
        return when (val result = register(fullName, email, password, "TECH", workshopCode)) {
            is Resource.Success -> result.data
            is Resource.Error -> throw IllegalStateException(result.message)
            is Resource.Loading -> throw IllegalStateException("Registro en progreso")
        }
    }

    private suspend fun loginUserLocal(email: String, password: String): User {
        val trimmedEmail = email.trim()
        val accountUserId = if (trimmedEmail.isNotEmpty()) {
            "user_${trimmedEmail.lowercase()}"
        } else {
            Constants.DEFAULT_USER_ID
        }
        val existingByEmail = userDao.getUserById(accountUserId)
            ?: userDao.getUserByEmailAndRole(trimmedEmail, "USER")
            ?: userDao.getUserById(trimmedEmail.lowercase())

        val resolvedId = existingByEmail?.id ?: accountUserId
        val resolvedName = when {
            existingByEmail != null && existingByEmail.fullName.isNotBlank() -> existingByEmail.fullName
            trimmedEmail.isNotEmpty() -> trimmedEmail.substringBefore("@").replaceFirstChar { it.uppercase() }
            else -> "Usuario"
        }
        val notifEnabled = existingByEmail?.notificationsEnabled ?: true
        val avatarUri = existingByEmail?.avatarUri

        val user = User(
            id = resolvedId,
            fullName = resolvedName,
            email = trimmedEmail,
            role = "USER",
            notificationsEnabled = notifEnabled,
            avatarUri = avatarUri
        )

        userDao.upsertUser(user.toEntity())
        userDao.upsertUser(
            UserEntity(
                id = Constants.DEFAULT_USER_ID,
                fullName = resolvedName,
                email = trimmedEmail,
                role = "USER",
                notificationsEnabled = notifEnabled,
                avatarUri = avatarUri
            )
        )

        _currentUser.value = user
        _currentUserId.value = resolvedId
        sessionManager?.saveSession(userId = resolvedId, name = resolvedName, role = "USER")
        return user
    }

    private suspend fun registerOrUpdateUserLocal(
        fullName: String,
        email: String,
        remoteAvatarUrl: String? = null
    ): User {
        return registerUserLocal(fullName, email, "", remoteAvatarUrl)
    }

    private suspend fun registerUserLocal(
        fullName: String,
        email: String,
        password: String,
        remoteAvatarUrl: String? = null
    ): User {
        val trimmedEmail = email.trim()
        val accountUserId = if (trimmedEmail.isNotEmpty()) {
            "user_${trimmedEmail.lowercase()}"
        } else {
            Constants.DEFAULT_USER_ID
        }
        val existing = userDao.getUserById(accountUserId)
            ?: userDao.getUserByEmailAndRole(trimmedEmail, "USER")

        val resolvedId = existing?.id ?: accountUserId
        val trimmedName = fullName.trim().ifEmpty {
            existing?.fullName?.takeIf { it.isNotBlank() }
                ?: trimmedEmail.substringBefore("@").replaceFirstChar { it.uppercase() }.ifEmpty { "Usuario" }
        }
        val notifEnabled = existing?.notificationsEnabled ?: true
        val avatarUri = remoteAvatarUrl ?: existing?.avatarUri

        val user = User(
            id = resolvedId,
            fullName = trimmedName,
            email = trimmedEmail,
            role = "USER",
            notificationsEnabled = notifEnabled,
            avatarUri = avatarUri
        )

        userDao.upsertUser(user.toEntity())
        userDao.upsertUser(
            UserEntity(
                id = Constants.DEFAULT_USER_ID,
                fullName = trimmedName,
                email = trimmedEmail,
                role = "USER",
                notificationsEnabled = notifEnabled,
                avatarUri = avatarUri
            )
        )

        _currentUser.value = user
        _currentUserId.value = resolvedId
        sessionManager?.saveSession(
            userId = resolvedId,
            name = trimmedName,
            role = "USER",
            avatarUrl = avatarUri
        )
        sessionManager?.saveBiometricAccount(
            userId = resolvedId,
            email = trimmedEmail,
            isTech = false,
            password = password,
            role = "USER",
            fullName = trimmedName
        )
        return user
    }

    private suspend fun loginTechLocal(email: String, password: String): User {
        val trimmedEmail = email.trim()
        val techAccountId = resolveTechId(trimmedEmail)
        val existingTech = userDao.getUserById(techAccountId)
            ?: userDao.getUserByEmailAndRole(trimmedEmail, "TECH")

        val resolvedName = when {
            existingTech != null && existingTech.fullName.isNotBlank() -> existingTech.fullName
            trimmedEmail.isNotEmpty() -> trimmedEmail.substringBefore("@").replaceFirstChar { it.uppercase() }
            else -> Constants.DEFAULT_TECH_NAME
        }
        val resolvedAvatar = existingTech?.avatarUri
        val resolvedNotif = existingTech?.notificationsEnabled ?: true
        val resolvedWorkshop = existingTech?.workshopCode.orEmpty()

        val tech = User(
            id = techAccountId,
            fullName = resolvedName,
            email = trimmedEmail.ifBlank { existingTech?.email ?: "carlos@fixtech.com" },
            role = "TECH",
            workshopCode = resolvedWorkshop,
            notificationsEnabled = resolvedNotif,
            avatarUri = resolvedAvatar
        )

        userDao.upsertUser(tech.toEntity())
        _currentTech.value = tech
        sessionManager?.saveSession(
            userId = techAccountId,
            name = resolvedName,
            role = "TECH"
        )
        return tech
    }

    private suspend fun registerOrUpdateTechLocal(
        fullName: String,
        email: String,
        workshopCode: String,
        explicitId: String? = null,
        remoteAvatarUrl: String? = null
    ): User {
        return registerTechLocal(fullName, email, workshopCode, "", explicitId, remoteAvatarUrl)
    }

    private suspend fun registerTechLocal(
        fullName: String,
        email: String,
        workshopCode: String,
        password: String,
        explicitId: String? = null,
        remoteAvatarUrl: String? = null
    ): User {
        val trimmedEmail = email.trim()
        val techAccountId = resolveTechId(trimmedEmail, explicitId)
        val existingTech = userDao.getUserById(techAccountId)
            ?: userDao.getUserByEmailAndRole(trimmedEmail, "TECH")

        val trimmedName = fullName.trim().ifEmpty {
            existingTech?.fullName?.takeIf { it.isNotBlank() }
                ?: trimmedEmail.substringBefore("@").replaceFirstChar { it.uppercase() }.ifEmpty { Constants.DEFAULT_TECH_NAME }
        }

        val resolvedAvatar = remoteAvatarUrl ?: existingTech?.avatarUri

        val tech = User(
            id = techAccountId,
            fullName = trimmedName,
            email = trimmedEmail.ifBlank { existingTech?.email ?: "carlos@fixtech.com" },
            role = "TECH",
            workshopCode = workshopCode.trim().ifEmpty { existingTech?.workshopCode.orEmpty() },
            notificationsEnabled = existingTech?.notificationsEnabled ?: true,
            avatarUri = resolvedAvatar
        )

        userDao.upsertUser(tech.toEntity())
        _currentTech.value = tech
        sessionManager?.saveSession(
            userId = techAccountId,
            name = trimmedName,
            role = "TECH",
            avatarUrl = resolvedAvatar
        )
        sessionManager?.saveBiometricAccount(
            userId = techAccountId,
            email = tech.email,
            isTech = true,
            password = password,
            role = "TECH",
            fullName = trimmedName
        )
        return tech
    }

    override suspend fun restoreSession(userId: String, name: String, role: String) {
        val sessionAvatar = sessionManager?.sessionFlow?.firstOrNull()?.avatarUrl?.trim()?.takeIf { it.isNotBlank() }
        if (role.equals("TECH", ignoreCase = true)) {
            val existingTech = userDao.getUserById(userId)
                ?: userDao.getUserByEmailAndRole(userId.removePrefix("tech_"), "TECH")
                ?: userDao.getUserById(Constants.DEFAULT_TECH_ID)

            val resolvedId = existingTech?.id ?: userId.ifBlank { Constants.DEFAULT_TECH_ID }
            val resolvedName = existingTech?.fullName?.takeIf { it.isNotBlank() }
                ?: name.ifBlank { Constants.DEFAULT_TECH_NAME }
            val resolvedEmail = existingTech?.email?.takeIf { it.isNotBlank() }
                ?: userId.removePrefix("tech_").ifBlank { "carlos@fixtech.com" }
            val resolvedAvatar = existingTech?.avatarUri?.takeIf { it.isNotBlank() } ?: sessionAvatar

            val tech = User(
                id = resolvedId,
                fullName = resolvedName,
                email = resolvedEmail,
                role = "TECH",
                workshopCode = existingTech?.workshopCode.orEmpty(),
                notificationsEnabled = existingTech?.notificationsEnabled ?: true,
                avatarUri = resolvedAvatar
            )
            userDao.upsertUser(tech.toEntity())
            _currentTech.value = tech

            // Sincronizar foto/datos remotos en segundo plano sin bloquear el arranque
            repositoryScope.launch {
                val remoteTech = getUserById(resolvedId)
                if (remoteTech != null && !remoteTech.avatarUri.isNullOrBlank()) {
                    val synced = _currentTech.value.copy(
                        fullName = remoteTech.fullName.ifBlank { _currentTech.value.fullName },
                        avatarUri = remoteTech.avatarUri
                    )
                    _currentTech.value = synced
                    sessionManager?.updateAvatarUrl(remoteTech.avatarUri)
                }
            }
        } else {
            val existingUser = userDao.getUserById(userId)
                ?: userDao.getUserByEmailAndRole(userId.removePrefix("user_"), "USER")
                ?: userDao.getUserById(Constants.DEFAULT_USER_ID)

            val resolvedId = existingUser?.id ?: userId.ifBlank { Constants.DEFAULT_USER_ID }
            val resolvedName = existingUser?.fullName?.takeIf { it.isNotBlank() }
                ?: name.ifBlank { "Usuario" }
            val resolvedEmail = existingUser?.email?.takeIf { it.isNotBlank() }
                ?: userId.removePrefix("user_")
            val resolvedAvatar = existingUser?.avatarUri?.takeIf { it.isNotBlank() } ?: sessionAvatar

            val user = User(
                id = resolvedId,
                fullName = resolvedName,
                email = resolvedEmail,
                role = "USER",
                notificationsEnabled = existingUser?.notificationsEnabled ?: true,
                avatarUri = resolvedAvatar
            )
            userDao.upsertUser(user.toEntity())
            _currentUser.value = user
            _currentUserId.value = resolvedId

            repositoryScope.launch {
                val remoteUser = getUserById(resolvedId)
                if (remoteUser != null && !remoteUser.avatarUri.isNullOrBlank()) {
                    val synced = _currentUser.value.copy(
                        fullName = remoteUser.fullName.ifBlank { _currentUser.value.fullName },
                        avatarUri = remoteUser.avatarUri
                    )
                    _currentUser.value = synced
                    sessionManager?.updateAvatarUrl(remoteUser.avatarUri)
                }
            }
        }
    }

    override suspend fun verifyAccountExists(userId: String): Result<User> = withContext(Dispatchers.IO) {
        val cleanId = userId.trim()
        if (cleanId.isBlank()) {
            return@withContext Resource.Error("La cuenta no existe")
        }
        val api = apiService
            ?: return@withContext Resource.Error("Servicio de autenticación no disponible")
        try {
            val remoteUser = api.getUserById(cleanId)
            val normalizedRemoteAvatar = MediaPickerHelper.toRemoteImageUrlOrEmpty(
                remoteUser.profileImageUrl
            ).ifBlank { null }
            val resolvedId = remoteUser.id.trim().ifBlank { cleanId }
            val existingLocal = runCatching { userDao.getUserById(resolvedId) }.getOrNull()
            val mergedEntity = remoteUser.copy(
                id = resolvedId,
                profileImageUrl = normalizedRemoteAvatar.orEmpty()
            ).toEntity(
                notificationsEnabled = existingLocal?.notificationsEnabled ?: true,
                avatarUri = normalizedRemoteAvatar ?: existingLocal?.avatarUri
            )
            runCatching { userDao.upsertUser(mergedEntity) }
            Resource.Success(mergedEntity.toDomain())
        } catch (e: HttpException) {
            if (e.code() == 401 || e.code() == 404) {
                Resource.Error("La cuenta ya no existe o fue eliminada", e)
            } else {
                val msg = extractHttpErrorMessage(e) ?: "No se pudo verificar la cuenta"
                Resource.Error(msg, e)
            }
        } catch (e: IOException) {
            // Si no hay conexión, no invalidamos las credenciales biométricas locales
            val local = runCatching { userDao.getUserById(cleanId) }.getOrNull()
            if (local != null) {
                Resource.Success(local.toDomain())
            } else {
                Resource.Error("Error de conexión con el servidor", e)
            }
        } catch (e: Exception) {
            Resource.Error("No se pudo verificar la cuenta", e)
        }
    }

    override suspend fun verifyPassword(
        userId: String,
        email: String,
        role: String,
        password: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val trimmedPassword = password.trim()
        if (trimmedPassword.isBlank()) {
            return@withContext Resource.Error("Ingresa tu contraseña actual")
        }
        val api = apiService
            ?: return@withContext Resource.Error("Servicio de verificación no disponible")

        val normalizedRole = if (role.equals("TECH", ignoreCase = true)) "TECH" else "USER"
        try {
            val response = api.verifyPassword(
                VerifyPasswordRequestDto(
                    userId = userId.trim(),
                    email = email.trim(),
                    role = normalizedRole,
                    password = trimmedPassword
                )
            )
            if (response.success) {
                Resource.Success(Unit)
            } else {
                Resource.Error(response.message.ifBlank { "Contraseña incorrecta" })
            }
        } catch (e: HttpException) {
            val msg = extractHttpErrorMessage(e) ?: "Contraseña incorrecta"
            Resource.Error(msg, e)
        } catch (e: ConnectException) {
            Resource.Error("No se pudo conectar con el servidor. Verifica tu conexión a internet.", e)
        } catch (e: SocketTimeoutException) {
            Resource.Error("El servidor tardó demasiado en responder. Intenta de nuevo.", e)
        } catch (e: IOException) {
            Resource.Error("Error de conexión con el servidor. Intenta de nuevo.", e)
        } catch (e: Exception) {
            Resource.Error("No se pudo verificar tu contraseña. Intenta de nuevo.", e)
        }
    }

    override suspend fun getUserById(userId: String): User? = withContext(Dispatchers.IO) {
        val cleanId = userId.trim()
        if (cleanId.isBlank()) return@withContext null

        val localExisting = try {
            userDao.getUserById(cleanId)
        } catch (_: Exception) {
            null
        }

        val api = apiService
        if (api != null) {
            try {
                val remoteUser = api.getUserById(cleanId)
                val normalizedRemoteAvatar = MediaPickerHelper.toRemoteImageUrlOrEmpty(
                    remoteUser.profileImageUrl
                ).ifBlank { null }
                val normalizedLocalAvatar = MediaPickerHelper.toRemoteImageUrlOrEmpty(
                    localExisting?.avatarUri.orEmpty()
                ).ifBlank { null }
                val resolvedAvatar = normalizedRemoteAvatar ?: normalizedLocalAvatar
                val resolvedId = remoteUser.id.trim().ifBlank { cleanId }
                val mergedEntity = remoteUser.copy(
                    id = resolvedId,
                    profileImageUrl = resolvedAvatar.orEmpty()
                ).toEntity(
                    notificationsEnabled = localExisting?.notificationsEnabled ?: true,
                    avatarUri = resolvedAvatar
                )
                try {
                    userDao.upsertUser(mergedEntity)
                } catch (_: Exception) {
                    // No depender de Room si falla la caché local
                }
                return@withContext mergedEntity.toDomain()
            } catch (_: Exception) {
                // Fallback a Room si el servidor no responde o el usuario es solo local
            }
        }
        localExisting?.toDomain()
    }

    override suspend fun updateUserNotifications(enabled: Boolean) {
        val updated = _currentUser.value.copy(notificationsEnabled = enabled)
        _currentUser.value = updated
        userDao.updateNotifications(updated.id, enabled)
        userDao.updateNotifications(Constants.DEFAULT_USER_ID, enabled)
        if (updated.email.isNotBlank()) {
            userDao.updateNotifications("user_${updated.email.trim().lowercase()}", enabled)
        }
    }

    override suspend fun updateTechNotifications(enabled: Boolean) {
        val updated = _currentTech.value.copy(notificationsEnabled = enabled)
        _currentTech.value = updated
        userDao.updateNotifications(updated.id, enabled)
    }

    private suspend fun uploadAndSyncAvatarWithServer(user: User, rawAvatarUri: String?): String? {
        val trimmedUri = rawAvatarUri?.trim().orEmpty()
        if (trimmedUri.isBlank()) return null

        val uploadedUrl = MediaPickerHelper.uploadImageIfNeeded(
            context = appContext,
            imageUri = trimmedUri,
            apiService = apiService
        )
        val remoteUrl = MediaPickerHelper.toRemoteImageUrlOrEmpty(uploadedUrl)
        if (remoteUrl.isBlank()) {
            throw IllegalStateException("No se pudo subir la foto de perfil al servidor. Verifica tu conexión e intenta de nuevo.")
        }

        val api = apiService
            ?: throw IllegalStateException("Servicio remoto no disponible para guardar la foto de perfil.")
        val targetId = user.id.trim().ifBlank {
            sessionManager?.sessionFlow?.firstOrNull()?.userId?.trim().orEmpty()
        }
        if (targetId.isBlank()) {
            throw IllegalStateException("No se pudo identificar la cuenta para actualizar la foto de perfil.")
        }

        var lastError: Exception? = null
        repeat(2) {
            try {
                val syncedUser = api.updateUser(
                    id = targetId,
                    user = user.copy(id = targetId, avatarUri = remoteUrl).toDto()
                )
                val serverUrl = MediaPickerHelper.toRemoteImageUrlOrEmpty(syncedUser.profileImageUrl)
                return serverUrl.ifBlank { remoteUrl }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("No se pudo sincronizar la foto de perfil con el servidor.")
    }

    override suspend fun updateUserAvatar(avatarUri: String?) {
        withContext(Dispatchers.IO) {
            val current = _currentUser.value
            val finalAvatarUrl = uploadAndSyncAvatarWithServer(current, avatarUri)
            val updated = current.copy(avatarUri = finalAvatarUrl)
            _currentUser.value = updated
            userDao.upsertUser(updated.toEntity())
            userDao.updateUserAvatar(current.id, finalAvatarUrl)
            userDao.updateUserAvatar(Constants.DEFAULT_USER_ID, finalAvatarUrl)
            if (current.email.isNotBlank()) {
                userDao.updateUserAvatar("user_${current.email.trim().lowercase()}", finalAvatarUrl)
            }
            sessionManager?.updateAvatarUrl(finalAvatarUrl)
        }
    }

    override suspend fun updateTechAvatar(avatarUri: String?) {
        withContext(Dispatchers.IO) {
            val current = _currentTech.value
            val finalAvatarUrl = uploadAndSyncAvatarWithServer(current, avatarUri)
            val updated = current.copy(avatarUri = finalAvatarUrl)
            _currentTech.value = updated
            userDao.upsertUser(updated.toEntity())
            userDao.updateUserAvatar(current.id, finalAvatarUrl)
            sessionManager?.updateAvatarUrl(finalAvatarUrl)
        }
    }

    override suspend fun addCertificate(
        technicianId: String,
        title: String,
        institution: String,
        fileName: String,
        localFilePath: String,
        mimeType: String
    ) = withContext(Dispatchers.IO) {
        val cleanTechId = technicianId.trim().ifBlank { Constants.DEFAULT_TECH_ID }
        val cleanTitle = title.trim()
        val cleanInstitution = institution.trim()
        val cleanFileName = fileName.trim().ifBlank { "certificado.pdf" }
        val cleanMime = mimeType.trim().ifBlank { "application/pdf" }
        val certId = "cert_${System.currentTimeMillis()}"

        val uploadedFileUrl = CertificateDocumentHelper.uploadCertificateFileIfNeeded(
            localFilePath = localFilePath,
            fileName = cleanFileName,
            mimeType = cleanMime,
            apiService = apiService
        )

        val localEntity = CertificateEntity(
            id = certId,
            technicianId = cleanTechId,
            title = cleanTitle,
            institution = cleanInstitution,
            fileName = cleanFileName,
            localFilePath = localFilePath,
            fileUrl = uploadedFileUrl,
            mimeType = cleanMime
        )
        userDao.insertCertificate(localEntity)

        val api = apiService
        if (api != null) {
            try {
                val remoteSaved = api.addUserCertificate(
                    technicianId = cleanTechId,
                    certificate = CertificateDto(
                        id = certId,
                        technicianId = cleanTechId,
                        title = cleanTitle,
                        institution = cleanInstitution,
                        fileName = cleanFileName,
                        fileUrl = uploadedFileUrl,
                        mimeType = cleanMime
                    )
                )
                if (remoteSaved.id.isNotBlank()) {
                    userDao.insertCertificate(
                        remoteSaved.toEntity(localFilePath = localFilePath)
                    )
                }
            } catch (_: Exception) {
                // Fallback offline resiliente: permanece guardado localmente en Room
            }
        }
    }

    override suspend fun deleteCertificate(certificateId: String) = withContext(Dispatchers.IO) {
        val existing = userDao.getCertificateById(certificateId)
        if (existing != null && existing.localFilePath.isNotBlank()) {
            try {
                File(existing.localFilePath).takeIf { it.exists() }?.delete()
            } catch (_: Exception) {
            }
        }
        userDao.deleteCertificateById(certificateId)

        val api = apiService
        val techId = existing?.technicianId?.ifBlank { _currentTech.value.id } ?: _currentTech.value.id
        if (api != null && techId.isNotBlank()) {
            try {
                api.deleteUserCertificate(techId, certificateId)
            } catch (_: Exception) {
                // Silencioso si no hay conexión
            }
        }
    }

    override suspend fun refreshCertificatesForTech(technicianId: String): List<Certificate> =
        withContext(Dispatchers.IO) {
            val cleanId = technicianId.trim()
            if (cleanId.isBlank()) return@withContext emptyList()

            val localExisting = userDao.getCertificatesForTech(cleanId)
            val localById = localExisting.associateBy { it.id }

            val api = apiService
            if (api != null) {
                try {
                    val remoteCerts = api.getUserCertificates(cleanId)
                    val remoteIds = remoteCerts.map { it.id }.toSet()

                    // Eliminar en Room los certificados que provenían del servidor y ya fueron borrados allá
                    localExisting.forEach { local ->
                        if (local.fileUrl.isNotBlank() && local.id !in remoteIds) {
                            userDao.deleteCertificateById(local.id)
                        }
                    }

                    val mergedEntities = remoteCerts
                        .filter { it.id.isNotBlank() }
                        .map { dto ->
                            val existingLocalPath = localById[dto.id]?.localFilePath.orEmpty()
                            val normalizedUrl = CertificateDocumentHelper.normalizeRemoteFileUrl(dto.fileUrl)
                            dto.copy(
                                technicianId = dto.technicianId.ifBlank { cleanId },
                                fileUrl = normalizedUrl.ifBlank { dto.fileUrl }
                            ).toEntity(localFilePath = existingLocalPath)
                        }

                    if (mergedEntities.isNotEmpty()) {
                        userDao.insertCertificates(mergedEntities)
                    }

                    return@withContext userDao.getCertificatesForTech(cleanId).map { it.toDomain() }
                } catch (_: Exception) {
                    // Fallback offline resiliente a Room
                }
            }
            localExisting.map { it.toDomain() }
        }

    override suspend fun deleteAccount(userId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanId = userId.trim()
        if (cleanId.isBlank()) {
            return@withContext Resource.Error("No se pudo identificar la cuenta actual")
        }

        val api = apiService
        if (api != null) {
            try {
                val response = api.deleteUser(cleanId)
                if (!response.isSuccessful && response.code() != 404) {
                    return@withContext Resource.Error("No se pudo eliminar la cuenta en el servidor. Intenta de nuevo.")
                }
            } catch (e: HttpException) {
                val serverMessage = extractHttpErrorMessage(e)
                    ?: "No se pudo eliminar la cuenta en el servidor"
                return@withContext Resource.Error(serverMessage, e)
            } catch (e: ConnectException) {
                return@withContext Resource.Error(
                    "No se pudo conectar con el servidor. Verifica tu conexión a internet.",
                    e
                )
            } catch (e: SocketTimeoutException) {
                return@withContext Resource.Error(
                    "El servidor tardó demasiado en responder. Intenta de nuevo.",
                    e
                )
            } catch (e: IOException) {
                return@withContext Resource.Error(
                    "Error de conexión con el servidor. Intenta de nuevo.",
                    e
                )
            } catch (e: Exception) {
                return@withContext Resource.Error("No se pudo eliminar la cuenta. Intenta de nuevo.", e)
            }
        }

        // Eliminar archivos locales de certificados asociados al usuario
        val localCerts = userDao.getCertificatesForTech(cleanId)
        localCerts.forEach { cert ->
            if (cert.localFilePath.isNotBlank()) {
                try {
                    File(cert.localFilePath).takeIf { it.exists() }?.delete()
                } catch (_: Exception) {
                }
            }
        }

        // Eliminar en cascada el usuario y todos sus datos asociados en Room
        userDao.deleteAccountCascade(cleanId)

        val isDeletingNormalUser = _currentUser.value.id.equals(cleanId, ignoreCase = true) ||
            _currentUserId.value.equals(cleanId, ignoreCase = true)
        if (isDeletingNormalUser) {
            if (!cleanId.equals(Constants.DEFAULT_USER_ID, ignoreCase = true)) {
                userDao.deleteAccountCascade(Constants.DEFAULT_USER_ID)
            }
            _currentUser.value = User(
                id = Constants.DEFAULT_USER_ID,
                fullName = "Usuario",
                email = "",
                role = "USER",
                notificationsEnabled = true,
                avatarUri = null
            )
            _currentUserId.value = Constants.DEFAULT_USER_ID
        }

        if (_currentTech.value.id.equals(cleanId, ignoreCase = true)) {
            _currentTech.value = User(
                id = "",
                fullName = "",
                email = "",
                role = "TECH",
                notificationsEnabled = true,
                avatarUri = null
            )
        }

        sessionManager?.clearBiometricCredentials()
        sessionManager?.clearSession()
        Resource.Success(Unit)
    }

    override suspend fun logoutUser() {
        // Limpia únicamente la sesión en DataStore; mantiene las tablas de Room intactas
        sessionManager?.clearSession()
    }
}
