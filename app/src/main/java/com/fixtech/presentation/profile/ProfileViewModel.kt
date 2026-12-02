package com.fixtech.presentation.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fixtech.core.common.Constants
import com.fixtech.core.common.Resource
import com.fixtech.data.local.SessionManager
import com.fixtech.domain.model.Certificate
import com.fixtech.domain.repository.AuthRepository
import com.fixtech.domain.repository.DeviceRepository
import com.fixtech.domain.repository.GuideRepository
import com.fixtech.integration.MediaPickerHelper
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModel(
    private val authRepository: AuthRepository,
    private val deviceRepository: DeviceRepository,
    private val guideRepository: GuideRepository,
    private val sessionManager: SessionManager? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProfileUiState())
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    private val _publicTechProfile = MutableStateFlow(PublicTechProfileState())
    val publicTechProfile: StateFlow<PublicTechProfileState> = _publicTechProfile.asStateFlow()

    private var publicTechLoadJob: Job? = null

    init {
        observeRoomStreams()
    }

    private fun observeRoomStreams() {
        // 1. Usuario actual
        viewModelScope.launch {
            authRepository.currentUser.collect { user ->
                val resolvedName = user.fullName.ifBlank { "Usuario" }
                val initial = resolvedName.firstOrNull()?.uppercase() ?: "U"
                _uiState.update {
                    it.copy(
                        userName = resolvedName,
                        userEmail = user.email,
                        userInitial = initial,
                        userAvatarUri = user.avatarUri,
                        userNotificationsEnabled = user.notificationsEnabled
                    )
                }
            }
        }

        // 2. Técnico actual (Nombre real, correo real, avatar, etiqueta "Técnico Administrador")
        viewModelScope.launch {
            authRepository.currentTech.collect { tech ->
                val resolvedId = tech.id.ifBlank { Constants.DEFAULT_TECH_ID }
                val resolvedName = tech.fullName.ifBlank { Constants.DEFAULT_TECH_NAME }
                val resolvedEmail = tech.email.ifBlank { "carlos.tech@fixtech.com" }
                val initial = resolvedName.firstOrNull()?.uppercase() ?: "C"
                _uiState.update {
                    it.copy(
                        techId = resolvedId,
                        techName = resolvedName,
                        techEmail = resolvedEmail,
                        techInitial = initial,
                        techAvatarUri = tech.avatarUri,
                        techBadge = "Técnico Administrador",
                        techNotificationsEnabled = tech.notificationsEnabled
                    )
                }
            }
        }

        // 3. Contador de Equipos Guardados desde Room (Usuario Normal)
        viewModelScope.launch {
            authRepository.observeCurrentUserId()
                .flatMapLatest { userId ->
                    deviceRepository.observeSavedDevicesCount(userId)
                }
                .catch { e ->
                    _uiState.update { it.copy(errorMessage = e.message) }
                }
                .collect { savedCount ->
                    _uiState.update { it.copy(savedDevicesCount = savedCount) }
                }
        }

        // 4. Contador de Guías Favoritas desde Room (Usuario Normal)
        viewModelScope.launch {
            authRepository.observeCurrentUserId()
                .flatMapLatest { userId ->
                    guideRepository.observeFavoriteGuidesCount(userId)
                }
                .catch { e ->
                    _uiState.update { it.copy(errorMessage = e.message) }
                }
                .collect { favCount ->
                    _uiState.update { it.copy(favoriteGuidesCount = favCount) }
                }
        }

        // 5. Contador real de "Mis Equipos" del técnico desde Room
        viewModelScope.launch {
            authRepository.currentTech
                .flatMapLatest { tech ->
                    deviceRepository.observeTechDevicesCount(tech.id.ifBlank { Constants.DEFAULT_TECH_ID })
                }
                .catch { e ->
                    _uiState.update { it.copy(errorMessage = e.message) }
                }
                .collect { devicesCount ->
                    _uiState.update { it.copy(techMyDevicesCount = devicesCount) }
                }
        }

        // 6. Contador real de "Mis Guías" del técnico desde Room
        viewModelScope.launch {
            authRepository.currentTech
                .flatMapLatest { tech ->
                    guideRepository.observeTechGuidesCount(tech.id.ifBlank { Constants.DEFAULT_TECH_ID })
                }
                .catch { e ->
                    _uiState.update { it.copy(errorMessage = e.message) }
                }
                .collect { guidesCount ->
                    _uiState.update { it.copy(techMyGuidesCount = guidesCount) }
                }
        }

        // 7. Lista y contador real de "Certificados" del técnico desde Room (con sincronización desde Render)
        viewModelScope.launch {
            authRepository.currentTech
                .flatMapLatest { tech ->
                    val resolvedId = tech.id.ifBlank { Constants.DEFAULT_TECH_ID }
                    viewModelScope.launch {
                        try {
                            authRepository.refreshCertificatesForTech(resolvedId)
                        } catch (_: Exception) {
                        }
                    }
                    authRepository.observeCertificatesForTech(resolvedId)
                }
                .catch { e ->
                    _uiState.update { it.copy(errorMessage = e.message) }
                }
                .collect { certs ->
                    _uiState.update {
                        it.copy(
                            techCertificates = certs,
                            techCertificatesCount = certs.size,
                            uploadedCertificateName = certs.lastOrNull()?.fileName
                        )
                    }
                }
        }
    }

    /**
     * Carga el perfil público de un técnico específico por su technicianId desde backend/Room,
     * incluyendo sus certificados compartidos desde GET /api/users/{technicianId}/certificates.
     * Nunca lee datos del usuario en sesión (SessionManager).
     */
    fun loadPublicTechProfile(technicianId: String) {
        val targetId = technicianId.trim()
        publicTechLoadJob?.cancel()
        if (targetId.isBlank()) {
            _publicTechProfile.value = PublicTechProfileState(isLoading = false)
            return
        }
        _publicTechProfile.value = PublicTechProfileState(
            technicianId = targetId,
            fullName = "",
            email = "",
            avatarUri = null,
            certificates = emptyList(),
            isLoading = true
        )
        publicTechLoadJob = viewModelScope.launch {
            try {
                supervisorScope {
                    val userDeferred = async {
                        runCatching { authRepository.getUserById(targetId) }.getOrNull()
                    }
                    val certificatesDeferred = async {
                        runCatching { authRepository.refreshCertificatesForTech(targetId) }
                            .getOrDefault(emptyList())
                    }
                    val devicesDeferred = async {
                        runCatching { deviceRepository.refreshFromRemote() }
                    }
                    val guidesDeferred = async {
                        runCatching { guideRepository.refreshFromRemote() }
                    }

                    val remoteOrLocalUser = userDeferred.await()
                    val remoteAvatarUrl = MediaPickerHelper.toRemoteImageUrlOrEmpty(
                        remoteOrLocalUser?.avatarUri.orEmpty()
                    ).ifBlank { null }

                    _publicTechProfile.update { current ->
                        if (current.technicianId == targetId) {
                            current.copy(
                                fullName = remoteOrLocalUser?.fullName.orEmpty(),
                                email = remoteOrLocalUser?.email.orEmpty(),
                                avatarUri = remoteAvatarUrl
                            )
                        } else {
                            current
                        }
                    }

                    val remoteOrLocalCertificates = certificatesDeferred.await()
                    _publicTechProfile.update { current ->
                        if (current.technicianId == targetId) {
                            current.copy(
                                certificates = remoteOrLocalCertificates,
                                isLoading = false
                            )
                        } else {
                            current
                        }
                    }

                    devicesDeferred.await()
                    guidesDeferred.await()
                }
            } catch (_: Exception) {
                _publicTechProfile.update {
                    if (it.technicianId == targetId) it.copy(isLoading = false) else it
                }
            } finally {
                _publicTechProfile.update {
                    if (it.technicianId == targetId) it.copy(isLoading = false) else it
                }
            }
        }
    }

    fun observeCertificatesForTech(technicianId: String): Flow<List<Certificate>> {
        val resolvedId = technicianId.trim()
        if (resolvedId.isBlank()) return flowOf(emptyList())
        return authRepository.observeCertificatesForTech(resolvedId)
    }

    fun updateUserAvatar(
        avatarUri: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        if (_uiState.value.isUploadingAvatar) return
        viewModelScope.launch {
            _uiState.update { it.copy(isUploadingAvatar = true, errorMessage = null) }
            try {
                authRepository.updateUserAvatar(avatarUri)
                onSuccess()
            } catch (e: Exception) {
                val msg = e.message?.takeIf { it.isNotBlank() }
                    ?: "No se pudo actualizar la foto de perfil"
                _uiState.update { it.copy(errorMessage = msg) }
                onError(msg)
            } finally {
                _uiState.update { it.copy(isUploadingAvatar = false) }
            }
        }
    }

    fun updateTechAvatar(
        avatarUri: String,
        onSuccess: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        if (_uiState.value.isUploadingAvatar) return
        viewModelScope.launch {
            _uiState.update { it.copy(isUploadingAvatar = true, errorMessage = null) }
            try {
                authRepository.updateTechAvatar(avatarUri)
                onSuccess()
            } catch (e: Exception) {
                val msg = e.message?.takeIf { it.isNotBlank() }
                    ?: "No se pudo actualizar la foto de perfil"
                _uiState.update { it.copy(errorMessage = msg) }
                onError(msg)
            } finally {
                _uiState.update { it.copy(isUploadingAvatar = false) }
            }
        }
    }

    fun toggleUserNotifications(enabled: Boolean) {
        viewModelScope.launch {
            authRepository.updateUserNotifications(enabled)
        }
    }

    fun toggleTechNotifications(enabled: Boolean) {
        viewModelScope.launch {
            authRepository.updateTechNotifications(enabled)
        }
    }

    fun dismissCertNotice() {
        _uiState.update { it.copy(isCertNoticeDismissed = true) }
    }

    fun addTechCertificate(
        title: String,
        institution: String,
        fileName: String,
        localFilePath: String,
        mimeType: String,
        onSuccess: () -> Unit = {}
    ) {
        val cleanTitle = title.trim()
        val cleanInstitution = institution.trim()
        val cleanFileName = fileName.trim().ifEmpty { "certificado_tecnico.pdf" }
        if (cleanTitle.isEmpty()) return

        _uiState.update { it.copy(isUploadingCertificate = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                val activeTechId = authRepository.currentTech.value.id.ifBlank { Constants.DEFAULT_TECH_ID }
                authRepository.addCertificate(
                    technicianId = activeTechId,
                    title = cleanTitle,
                    institution = cleanInstitution,
                    fileName = cleanFileName,
                    localFilePath = localFilePath,
                    mimeType = mimeType
                )
                _uiState.update {
                    it.copy(
                        isUploadingCertificate = false,
                        uploadedCertificateName = cleanFileName,
                        errorMessage = null
                    )
                }
                onSuccess()
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isUploadingCertificate = false,
                        errorMessage = "Error al guardar el certificado en Room"
                    )
                }
            }
        }
    }

    fun deleteTechCertificate(certificateId: String) {
        viewModelScope.launch {
            try {
                authRepository.deleteCertificate(certificateId)
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = "Error al eliminar el certificado") }
            }
        }
    }

    fun uploadCertificate(fileName: String = "certificado_tecnico.pdf") {
        addTechCertificate(
            title = "Certificado Técnico Especialista",
            institution = "FixTech Academy",
            fileName = fileName,
            localFilePath = "",
            mimeType = "application/pdf"
        )
    }

    fun verifyPasswordAndDeleteAccount(
        isTech: Boolean,
        password: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (_uiState.value.isDeletingAccount || _uiState.value.isVerifyingDeletePassword) return
        val trimmedPassword = password.trim()
        if (trimmedPassword.isBlank()) {
            onError("Ingresa tu contraseña actual")
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isVerifyingDeletePassword = true, errorMessage = null) }
            val session = sessionManager?.sessionFlow?.firstOrNull()
            val targetId = when {
                session != null && session.userId.isNotBlank() -> session.userId.trim()
                isTech -> authRepository.currentTech.value.id.trim()
                else -> authRepository.currentUser.value.id.trim()
            }
            val targetEmail = if (isTech) {
                authRepository.currentTech.value.email.trim()
            } else {
                authRepository.currentUser.value.email.trim()
            }
            val role = if (isTech) "TECH" else "USER"

            when (val verifyResult = authRepository.verifyPassword(targetId, targetEmail, role, trimmedPassword)) {
                is Resource.Success -> {
                    _uiState.update { it.copy(isVerifyingDeletePassword = false) }
                    deleteAccount(isTech = isTech, onSuccess = onSuccess)
                }
                is Resource.Error -> {
                    _uiState.update { it.copy(isVerifyingDeletePassword = false) }
                    onError(verifyResult.message.ifBlank { "Contraseña incorrecta" })
                }
                is Resource.Loading -> Unit
            }
        }
    }

    fun deleteAccount(isTech: Boolean, onSuccess: () -> Unit) {
        if (_uiState.value.isDeletingAccount) return
        viewModelScope.launch {
            _uiState.update { it.copy(isDeletingAccount = true, errorMessage = null) }
            val session = sessionManager?.sessionFlow?.firstOrNull()
            val targetId = when {
                session != null && session.userId.isNotBlank() -> session.userId.trim()
                isTech -> authRepository.currentTech.value.id.trim()
                else -> authRepository.currentUser.value.id.trim()
            }
            when (val result = authRepository.deleteAccount(targetId)) {
                is Resource.Success -> {
                    sessionManager?.clearBiometricCredentials()
                    sessionManager?.clearSession()
                    _uiState.update { it.copy(isDeletingAccount = false, errorMessage = null) }
                    onSuccess()
                }
                is Resource.Error -> {
                    _uiState.update {
                        it.copy(
                            isDeletingAccount = false,
                            errorMessage = result.message
                        )
                    }
                }
                is Resource.Loading -> Unit
            }
        }
    }

    fun clearSession() {
        viewModelScope.launch {
            sessionManager?.clearSession()
            authRepository.logoutUser()
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }
}
