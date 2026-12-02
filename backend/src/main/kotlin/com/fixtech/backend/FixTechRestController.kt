package com.fixtech.backend

import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import jakarta.annotation.PostConstruct
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.SecureRandom
import java.time.Duration
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.CrossOrigin
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile

data class UserDto(
    val id: String = "",
    val fullName: String = "",
    val email: String = "",
    val role: String = "USER",
    val workshopCode: String = "",
    val profileImageUrl: String = ""
)

data class LoginRequestDto(
    val email: String = "",
    val password: String = "",
    val role: String = "USER"
)

data class SendCodeRequestDto(
    val email: String = ""
)

data class VerifyCodeRequestDto(
    val email: String = "",
    val code: String = ""
)

data class VerifyPasswordRequestDto(
    val userId: String = "",
    val email: String = "",
    val role: String = "USER",
    val password: String = ""
)

data class ForgotPasswordRequestDto(
    val email: String = "",
    val role: String = "USER"
)

data class ResetPasswordRequestDto(
    val email: String = "",
    val role: String = "USER",
    val code: String = "",
    val newPassword: String = ""
)

data class RegisterRequestDto(
    val name: String = "",
    val email: String = "",
    val password: String = "",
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
    val base64: String = "",
    val fileName: String = ""
)

data class ImageUploadResponseDto(
    val url: String
)

data class FileUploadRequestDto(
    val base64: String = "",
    val fileName: String = "",
    val contentType: String = "application/octet-stream"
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
)

data class DeviceDto(
    val id: String = "",
    val name: String = "",
    val model: String = "",
    val type: String = "Laptop",
    val technicianId: String = "admin-current",
    val technicianName: String = "Carlos M.",
    val imageUrl: String = "",
    val ram: String = "16 GB",
    val storage: String = "512 GB SSD",
    val processor: String = "Intel Core"
)

data class GuideStepDto(
    val stepNumber: Int = 1,
    val title: String = "",
    val description: String = "",
    val hasAlert: Boolean = false,
    val alertType: String = "Advertencia",
    val alertMessage: String = "",
    val requiresConfirmation: Boolean = false,
    val confirmationText: String = "",
    val imageUrl: String = "",
    val resourceUrl: String? = null
)

data class GuideDto(
    val id: String = "",
    val deviceId: String = "",
    val title: String = "",
    val category: String = "Laptop",
    val difficulty: String = "Medio",
    val estimatedTime: String = "20 min",
    val toolsList: List<String> = emptyList(),
    val precautions: String = "",
    val technicianId: String = "admin-current",
    val technicianName: String = "Carlos M.",
    val modelSpec: String = "",
    val imageUrl: String = "",
    val steps: List<GuideStepDto> = emptyList()
)

private data class VerificationCodeEntry(
    val code: String,
    val expiresAtMillis: Long
)

@RestController
@RequestMapping("/api")
@CrossOrigin(origins = ["*"])
class FixTechRestController(
    private val objectMapper: ObjectMapper,
    private val userRepository: UserRepository,
    private val deviceRepository: DeviceRepository,
    private val guideRepository: GuideRepository,
    private val guideStepRepository: GuideStepRepository,
    private val certificateRepository: CertificateRepository,
    private val imageAssetRepository: ImageAssetRepository
) {

    private val verificationCodesByEmail = ConcurrentHashMap<String, VerificationCodeEntry>()
    private val passwordResetCodesByKey = ConcurrentHashMap<String, VerificationCodeEntry>()
    private val publicBaseUrl: String = (System.getenv("PUBLIC_BASE_URL")?.trim()?.trimEnd('/')
        ?.takeIf { it.isNotBlank() }) ?: "https://fixtech-erick.onrender.com"
    private val secureRandom = SecureRandom()
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build()

    companion object {
        private const val CODE_EXPIRATION_MILLIS = 10 * 60 * 1000L // 10 minutos
        private const val ASSET_KIND_IMAGE = "IMAGE"
        private const val ASSET_KIND_FILE = "FILE"
    }

    @PostConstruct
    fun seedInitialDataIfEmpty() {
        if (userRepository.count() > 0L) {
            return
        }
        seedUsers()
        if (deviceRepository.count() == 0L) {
            seedDevices()
        }
        if (guideRepository.count() == 0L) {
            seedGuides()
        }
    }

    private fun normalizeRole(rawRole: String): String {
        return when (rawRole.trim().uppercase()) {
            "TECH", "ADMIN", "TECHNICIAN" -> "TECH"
            else -> "USER"
        }
    }

    private fun accountKey(email: String, role: String): String {
        return "${normalizeRole(role)}:${email.trim().lowercase()}"
    }

    private fun resolveUserId(email: String, role: String): String {
        val normalizedEmail = email.trim().lowercase()
        return if (role.equals("TECH", ignoreCase = true)) {
            when (normalizedEmail) {
                "carlos@fixtech.com" -> "admin-current"
                "ana@fixtech.com" -> "admin-other"
                else -> "tech_$normalizedEmail"
            }
        } else {
            "user_$normalizedEmail"
        }
    }

    private fun UserEntity.toDto(): UserDto = UserDto(
        id = id,
        fullName = fullName,
        email = email,
        role = role,
        workshopCode = workshopCode,
        profileImageUrl = normalizeStoredImageUrl(profileImageUrl)
    )

    private fun DeviceEntity.toDto(): DeviceDto = DeviceDto(
        id = id,
        name = name,
        model = model,
        type = type,
        technicianId = technicianId,
        technicianName = technicianName,
        imageUrl = normalizeStoredImageUrl(imageUrl),
        ram = ram,
        storage = storage,
        processor = processor
    )

    private fun DeviceDto.toEntity(): DeviceEntity = DeviceEntity(
        id = id,
        name = name,
        model = model,
        type = type,
        technicianId = technicianId,
        technicianName = technicianName,
        imageUrl = normalizeStoredImageUrl(imageUrl),
        ram = ram,
        storage = storage,
        processor = processor
    )

    private fun CertificateEntity.toDto(): CertificateDto = CertificateDto(
        id = id,
        technicianId = technicianId,
        title = title,
        institution = institution,
        fileName = fileName,
        fileUrl = normalizeStoredFileUrl(fileUrl),
        mimeType = mimeType
    )

    private fun GuideStepEntity.toDto(): GuideStepDto = GuideStepDto(
        stepNumber = stepNumber,
        title = title,
        description = description,
        hasAlert = hasAlert,
        alertType = alertType,
        alertMessage = alertMessage,
        requiresConfirmation = requiresConfirmation,
        confirmationText = confirmationText,
        imageUrl = normalizeStoredImageUrl(imageUrl),
        resourceUrl = resourceUrl
    )

    private fun GuideEntity.toDto(steps: List<GuideStepEntity>): GuideDto {
        val parsedTools: List<String> = try {
            objectMapper.readValue(toolsJson, object : TypeReference<List<String>>() {})
        } catch (_: Exception) {
            emptyList()
        }
        return GuideDto(
            id = id,
            deviceId = deviceId,
            title = title,
            category = category,
            difficulty = difficulty,
            estimatedTime = estimatedTime,
            toolsList = parsedTools,
            precautions = precautions,
            technicianId = technicianId,
            technicianName = technicianName,
            modelSpec = modelSpec,
            imageUrl = normalizeStoredImageUrl(imageUrl),
            steps = steps.sortedBy { it.stepNumber }.map { it.toDto() }
        )
    }

    private fun saveGuideWithSteps(guide: GuideDto): GuideDto {
        val toolsJson = try {
            objectMapper.writeValueAsString(guide.toolsList)
        } catch (_: Exception) {
            "[]"
        }
        val entity = GuideEntity(
            id = guide.id,
            deviceId = guide.deviceId,
            title = guide.title,
            category = guide.category,
            difficulty = guide.difficulty,
            estimatedTime = guide.estimatedTime,
            toolsJson = toolsJson,
            precautions = guide.precautions,
            technicianId = guide.technicianId,
            technicianName = guide.technicianName,
            modelSpec = guide.modelSpec,
            imageUrl = normalizeStoredImageUrl(guide.imageUrl)
        )
        guideRepository.save(entity)
        guideStepRepository.deleteAllByGuideId(guide.id)
        val stepEntities = guide.steps.mapIndexed { index, step ->
            val resolvedNumber = if (step.stepNumber <= 0) index + 1 else step.stepNumber
            GuideStepEntity(
                guideId = guide.id,
                stepNumber = resolvedNumber,
                title = step.title,
                description = step.description,
                hasAlert = step.hasAlert,
                alertType = step.alertType,
                alertMessage = step.alertMessage,
                requiresConfirmation = step.requiresConfirmation,
                confirmationText = step.confirmationText,
                imageUrl = normalizeStoredImageUrl(step.imageUrl),
                resourceUrl = step.resourceUrl
            )
        }
        val savedSteps = guideStepRepository.saveAll(stepEntities)
        return entity.toDto(savedSteps)
    }

    private fun seedUsers() {
        val seedAccounts = listOf(
            UserEntity(
                id = "admin-current",
                fullName = "Carlos M.",
                email = "carlos@fixtech.com",
                password = "123456",
                role = "TECH",
                workshopCode = "123456",
                profileImageUrl = ""
            ),
            UserEntity(
                id = "admin-other",
                fullName = "Ana R.",
                email = "ana@fixtech.com",
                password = "123456",
                role = "TECH",
                workshopCode = "123456",
                profileImageUrl = ""
            ),
            UserEntity(
                id = "user_usuario@fixtech.com",
                fullName = "Usuario Demo",
                email = "usuario@fixtech.com",
                password = "123456",
                role = "USER",
                workshopCode = "",
                profileImageUrl = ""
            )
        )
        userRepository.saveAll(seedAccounts)
    }

    private fun seedDevices() {
        val seedList = listOf(
            DeviceDto(
                id = "dev_1",
                name = "Lenovo LOQ",
                model = "15IRH8",
                type = "Laptop",
                technicianId = "admin-current",
                technicianName = "Carlos M.",
                imageUrl = "",
                ram = "16 GB",
                storage = "512 GB SSD",
                processor = "Intel Core i5"
            ),
            DeviceDto(
                id = "dev_2",
                name = "Corsair One",
                model = "i300",
                type = "PC",
                technicianId = "admin-current",
                technicianName = "Carlos M.",
                imageUrl = "",
                ram = "32 GB",
                storage = "1 TB SSD",
                processor = "Intel Core i9"
            ),
            DeviceDto(
                id = "dev_3",
                name = "Lenovo LOQ",
                model = "15IRH8",
                type = "Laptop",
                technicianId = "admin-other",
                technicianName = "Ana R.",
                imageUrl = "",
                ram = "16 GB",
                storage = "512 GB SSD",
                processor = "AMD Ryzen 7"
            ),
            DeviceDto(
                id = "dev_4",
                name = "Corsair One",
                model = "i300",
                type = "PC",
                technicianId = "admin-other",
                technicianName = "Ana R.",
                imageUrl = "",
                ram = "32 GB",
                storage = "1 TB SSD",
                processor = "Intel Core i7"
            )
        )
        deviceRepository.saveAll(seedList.map { it.toEntity() })
    }

    private fun seedGuides() {
        val seedList = listOf(
            GuideDto(
                id = "guide_ram",
                deviceId = "dev_1",
                title = "Mejorar RAM o SSD",
                category = "Laptop",
                difficulty = "Medio",
                estimatedTime = "25 min",
                toolsList = listOf("Destornillador Phillips #0", "Pulsera antiestática", "Púa de apertura"),
                precautions = "Actualiza la memoria RAM o unidad SSD NVMe de tu portátil de forma segura protegiendo los componentes contra descargas electrostáticas.",
                technicianId = "admin-current",
                technicianName = "Carlos M.",
                modelSpec = "Lenovo LOQ 15IRH8",
                steps = listOf(
                    GuideStepDto(
                        stepNumber = 1,
                        title = "Apaga el equipo y desconecta la batería",
                        description = "Asegúrate de apagar el equipo completamente. Luego abre la tapa trasera y jala suavemente el cable de la batería para desconectarlo.",
                        hasAlert = true,
                        alertType = "Peligro",
                        alertMessage = "No toques ninguna pieza sin antes desconectar la batería. Podrías dañar el equipo o lastimarte.",
                        requiresConfirmation = true,
                        confirmationText = "Batería desconectada"
                    ),
                    GuideStepDto(
                        stepNumber = 2,
                        title = "Ubica las ranuras de memoria",
                        description = "Busca los módulos de RAM dentro del equipo. Son piezas rectangulares con seguros a los lados. Empuja las pestañas hacia afuera para soltarlos.",
                        hasAlert = false,
                        alertType = "Advertencia",
                        alertMessage = "",
                        requiresConfirmation = false,
                        confirmationText = ""
                    ),
                    GuideStepDto(
                        stepNumber = 3,
                        title = "Instala la nueva memoria o SSD",
                        description = "Inserta el módulo nuevo inclinado 45° y luego presiónalo hasta escuchar un clic. Asegúrate de que quede bien fijo antes de cerrar el equipo.",
                        hasAlert = true,
                        alertType = "Advertencia",
                        alertMessage = "Manipula la memoria tomándola por los bordes. No toques los contactos dorados con los dedos.",
                        requiresConfirmation = false,
                        confirmationText = ""
                    )
                )
            ),
            GuideDto(
                id = "guide_battery",
                deviceId = "dev_3",
                title = "Cambiar Batería",
                category = "Laptop",
                difficulty = "Bajo",
                estimatedTime = "20 min",
                toolsList = listOf("Destornillador Phillips #0", "Púa de apertura"),
                precautions = "Reemplazo paso a paso de batería interna desgastada para restaurar la autonomía de tu laptop.",
                technicianId = "admin-other",
                technicianName = "Ana R.",
                modelSpec = "Lenovo LOQ 15IRH8",
                steps = listOf(
                    GuideStepDto(
                        stepNumber = 1,
                        title = "Retira los tornillos de la tapa",
                        description = "Voltea el equipo y quita los tornillos de la tapa inferior con el destornillador. Guárdalos en un lugar seguro para no perderlos.",
                        hasAlert = true,
                        alertType = "Peligro",
                        alertMessage = "Verifica que el equipo esté totalmente apagado y sin el cargador conectado antes de abrir la tapa.",
                        requiresConfirmation = true,
                        confirmationText = "Equipo apagado y desconectado"
                    ),
                    GuideStepDto(
                        stepNumber = 2,
                        title = "Abre la tapa con la púa",
                        description = "Desliza la púa por el borde del equipo para separar la tapa. Ve despacio para no quebrar los ganchos de plástico.",
                        hasAlert = true,
                        alertType = "Información",
                        alertMessage = "Si sientes mucha resistencia en algún punto, revisa que no falte quitar algún tornillo antes de forzar.",
                        requiresConfirmation = false,
                        confirmationText = ""
                    ),
                    GuideStepDto(
                        stepNumber = 3,
                        title = "Cambia la batería",
                        description = "Desconecta el cable de la batería vieja y sácala. Coloca la batería nueva, conecta el cable y vuelve a cerrar la tapa.",
                        hasAlert = false,
                        alertType = "Advertencia",
                        alertMessage = "",
                        requiresConfirmation = false,
                        confirmationText = ""
                    )
                )
            ),
            GuideDto(
                id = "guide_cleaning",
                deviceId = "dev_2",
                title = "Limpieza Profunda",
                category = "PC",
                difficulty = "Alto",
                estimatedTime = "45 min",
                toolsList = listOf("Destornillador Phillips #0", "Pasta térmica", "Alcohol isopropílico", "Compresor de aire"),
                precautions = "Eliminación de polvo acumulado en ventiladores y cambio de pasta térmica en el procesador.",
                technicianId = "admin-current",
                technicianName = "Carlos M.",
                modelSpec = "Corsair One i300",
                steps = listOf(
                    GuideStepDto(
                        stepNumber = 1,
                        title = "Abre el equipo y desconecta la energía",
                        description = "Quita los tornillos, abre la tapa y desconecta la energía antes de tocar cualquier pieza interna.",
                        hasAlert = true,
                        alertType = "Peligro",
                        alertMessage = "No uses el compresor cerca de los ojos y mantén el equipo sobre una superficie firme.",
                        requiresConfirmation = true,
                        confirmationText = "Energía desconectada"
                    ),
                    GuideStepDto(
                        stepNumber = 2,
                        title = "Sopla el polvo del ventilador",
                        description = "Con el compresor de aire, sopla el ventilador y los conductos de ventilación en ráfagas cortas. Aleja el polvo del equipo.",
                        hasAlert = false,
                        alertType = "Advertencia",
                        alertMessage = "",
                        requiresConfirmation = false,
                        confirmationText = ""
                    ),
                    GuideStepDto(
                        stepNumber = 3,
                        title = "Cambia la pasta térmica",
                        description = "Con un hisopo con alcohol, limpia la pasta vieja del procesador. Aplica una pequeña gota de pasta nueva en el centro y vuelve a colocar el disipador.",
                        hasAlert = true,
                        alertType = "Advertencia",
                        alertMessage = "No apliques demasiada pasta. Una gota del tamaño de un grano de arroz es suficiente.",
                        requiresConfirmation = false,
                        confirmationText = ""
                    )
                )
            ),
            GuideDto(
                id = "guide_gpu",
                deviceId = "dev_4",
                title = "Revisión de GPU y Ventiladores",
                category = "PC",
                difficulty = "Medio",
                estimatedTime = "30 min",
                toolsList = listOf("Destornillador Phillips #0", "Compresor de aire", "Pulsera antiestática"),
                precautions = "Inspección de tarjeta gráfica, limpieza de ventiladores con aire comprimido y verificación del slot PCIe.",
                technicianId = "admin-other",
                technicianName = "Ana R.",
                modelSpec = "Corsair One i300",
                steps = listOf(
                    GuideStepDto(
                        stepNumber = 1,
                        title = "Retira la tapa lateral del gabinete",
                        description = "Desatornilla los dos tornillos de la tapa lateral y deslízala hacia atrás para abrirla. Coloca el gabinete sobre una superficie estable.",
                        hasAlert = true,
                        alertType = "Advertencia",
                        alertMessage = "Antes de abrir el gabinete, asegúrate de haber desconectado el cable de corriente completamente.",
                        requiresConfirmation = true,
                        confirmationText = "Cable desconectado"
                    ),
                    GuideStepDto(
                        stepNumber = 2,
                        title = "Limpia los ventiladores con aire comprimido",
                        description = "Sostén las aspas del ventilador con un dedo para que no giren. Sopla en ráfagas cortas para expulsar el polvo acumulado sin dañar los rodamientos.",
                        hasAlert = false,
                        alertType = "Información",
                        alertMessage = "",
                        requiresConfirmation = false,
                        confirmationText = ""
                    ),
                    GuideStepDto(
                        stepNumber = 3,
                        title = "Verifica que la GPU esté bien encajada",
                        description = "Empuja suavemente la tarjeta gráfica hacia abajo hasta escuchar el clic del seguro del slot PCIe. Reconecta los cables de alimentación de la GPU.",
                        hasAlert = true,
                        alertType = "Información",
                        alertMessage = "Si la GPU no hace clic al encajar, no la fuerces. Revisa que el slot esté libre de obstrucciones.",
                        requiresConfirmation = false,
                        confirmationText = ""
                    )
                )
            )
        )
        seedList.forEach { saveGuideWithSteps(it) }
    }

    // =========================================================================
    // Autenticación y códigos de verificación (6 dígitos en servidor + Resend)
    // =========================================================================

    @PostMapping("/auth/login")
    fun login(@RequestBody request: LoginRequestDto): ResponseEntity<AuthResponseDto> {
        val email = request.email.trim().lowercase()
        val password = request.password.trim()
        val normalizedRole = normalizeRole(request.role)

        if (email.isBlank() || password.isBlank()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(
                AuthResponseDto(
                    success = false,
                    message = "Ingresa tu correo electrónico y contraseña",
                    user = null
                )
            )
        }

        val accountsForEmail = userRepository.findAllByEmailIgnoreCase(email)

        if (accountsForEmail.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(
                AuthResponseDto(
                    success = false,
                    message = "No existe una cuenta registrada con ese correo electrónico",
                    user = null
                )
            )
        }

        val existingAccount = accountsForEmail.find {
            it.role.equals(normalizedRole, ignoreCase = true)
        }

        if (existingAccount == null) {
            val roleMismatchMessage = if (normalizedRole == "TECH") {
                "Esta cuenta pertenece a un usuario normal y no tiene acceso de técnico"
            } else {
                "Esta cuenta pertenece a un técnico; inicia sesión desde el acceso de técnicos"
            }
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(
                AuthResponseDto(
                    success = false,
                    message = roleMismatchMessage,
                    user = null
                )
            )
        }

        if (password != existingAccount.password) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(
                AuthResponseDto(
                    success = false,
                    message = "Correo o contraseña incorrectos",
                    user = null
                )
            )
        }

        return ResponseEntity.ok(
            AuthResponseDto(
                success = true,
                message = "Inicio de sesión exitoso",
                user = existingAccount.toDto()
            )
        )
    }

    @PostMapping("/auth/verify-password")
    fun verifyPassword(@RequestBody request: VerifyPasswordRequestDto): ResponseEntity<ApiMessageResponseDto> {
        val userId = request.userId.trim()
        val email = request.email.trim().lowercase()
        val normalizedRole = normalizeRole(request.role)
        val password = request.password.trim()

        if (password.isBlank()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(
                ApiMessageResponseDto(
                    success = false,
                    message = "Ingresa tu contraseña actual"
                )
            )
        }

        val account = when {
            userId.isNotBlank() -> userRepository.findFirstByIdIgnoreCase(userId)
                ?: if (email.isNotBlank()) {
                    userRepository.findFirstByEmailIgnoreCaseAndRoleIgnoreCase(email, normalizedRole)
                } else {
                    null
                }
            email.isNotBlank() -> userRepository.findFirstByEmailIgnoreCaseAndRoleIgnoreCase(email, normalizedRole)
            else -> null
        }

        if (account == null || account.password != password) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(
                ApiMessageResponseDto(
                    success = false,
                    message = "Contraseña incorrecta"
                )
            )
        }

        return ResponseEntity.ok(
            ApiMessageResponseDto(
                success = true,
                message = "Contraseña verificada correctamente"
            )
        )
    }

    @PostMapping("/auth/request-code")
    fun requestVerificationCode(@RequestBody request: SendCodeRequestDto): ResponseEntity<ApiMessageResponseDto> {
        val email = request.email.trim()
        if (email.isBlank() || !email.contains("@")) {
            return ResponseEntity.badRequest().body(
                ApiMessageResponseDto(
                    success = false,
                    message = "Ingresa un correo electrónico válido",
                    fallbackCode = null
                )
            )
        }

        val generatedCode = (100000 + secureRandom.nextInt(900000)).toString()
        val expiresAt = System.currentTimeMillis() + CODE_EXPIRATION_MILLIS
        verificationCodesByEmail[email.lowercase()] = VerificationCodeEntry(
            code = generatedCode,
            expiresAtMillis = expiresAt
        )

        val resendApiKey = System.getenv("RESEND_API_KEY")?.trim().orEmpty()
        if (resendApiKey.isNotEmpty()) {
            val emailSent = sendCodeViaResend(
                apiKey = resendApiKey,
                toEmail = email,
                code = generatedCode
            )
            if (emailSent) {
                return ResponseEntity.ok(
                    ApiMessageResponseDto(
                        success = true,
                        message = "Código de verificación enviado a $email",
                        fallbackCode = null
                    )
                )
            }
        }

        return ResponseEntity.ok(
            ApiMessageResponseDto(
                success = true,
                message = "Código de verificación enviado. Revisa tu notificación.",
                fallbackCode = generatedCode
            )
        )
    }

    @PostMapping("/auth/send-code")
    fun sendVerificationCodeLegacy(@RequestBody request: SendCodeRequestDto): ResponseEntity<ApiMessageResponseDto> {
        return requestVerificationCode(request)
    }

    @PostMapping("/auth/verify-code")
    fun verifyVerificationCode(@RequestBody request: VerifyCodeRequestDto): ResponseEntity<ApiMessageResponseDto> {
        val email = request.email.trim().lowercase()
        val code = request.code.trim()

        if (email.isBlank() || code.isBlank()) {
            return ResponseEntity.badRequest().body(
                ApiMessageResponseDto(
                    success = false,
                    message = "Ingresa el correo y el código de verificación de 6 dígitos"
                )
            )
        }

        val valid = isVerificationCodeValid(email, code)
        return if (valid) {
            ResponseEntity.ok(
                ApiMessageResponseDto(
                    success = true,
                    message = "Código verificado correctamente"
                )
            )
        } else {
            ResponseEntity.badRequest().body(
                ApiMessageResponseDto(
                    success = false,
                    message = "Código de verificación inválido o expirado"
                )
            )
        }
    }

    private fun isVerificationCodeValid(emailLowercase: String, code: String): Boolean {
        val entry = verificationCodesByEmail[emailLowercase] ?: return false
        if (System.currentTimeMillis() > entry.expiresAtMillis) {
            verificationCodesByEmail.remove(emailLowercase)
            return false
        }
        return entry.code == code.trim()
    }

    private fun sendCodeViaResend(apiKey: String, toEmail: String, code: String): Boolean {
        return try {
            val fromEmail = System.getenv("RESEND_FROM_EMAIL")?.trim().takeUnless { it.isNullOrBlank() }
                ?: "FixTech <onboarding@resend.dev>"
            val payload = mapOf(
                "from" to fromEmail,
                "to" to listOf(toEmail),
                "subject" to "Código de verificación FixTech",
                "html" to "<p>Tu código de verificación de técnico en <strong>FixTech</strong> es:</p>" +
                    "<h2 style=\"letter-spacing:4px;\">$code</h2>" +
                    "<p>Este código expira en 10 minutos.</p>"
            )
            val bodyJson = objectMapper.writeValueAsString(payload)
            val httpRequest = HttpRequest.newBuilder()
                .uri(URI.create("https://api.resend.com/emails"))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer $apiKey")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(bodyJson))
                .build()

            val response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString())
            response.statusCode() in 200..299
        } catch (_: Exception) {
            false
        }
    }

    @PostMapping("/auth/register")
    fun register(@RequestBody request: RegisterRequestDto): ResponseEntity<AuthResponseDto> {
        val name = request.name.trim()
        val email = request.email.trim().lowercase()
        val password = request.password.trim()
        val normalizedRole = normalizeRole(request.role)
        val verificationCode = request.verificationCode.trim()

        if (name.isBlank() || email.isBlank() || password.isBlank()) {
            return ResponseEntity.badRequest().body(
                AuthResponseDto(
                    success = false,
                    message = "Todos los campos obligatorios deben completarse",
                    user = null
                )
            )
        }

        val emailAlreadyExists = userRepository.findAllByEmailIgnoreCase(email).isNotEmpty()
        if (emailAlreadyExists) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(
                AuthResponseDto(
                    success = false,
                    message = "Ya existe una cuenta registrada con ese correo electrónico",
                    user = null
                )
            )
        }

        if (normalizedRole == "TECH") {
            if (verificationCode.isBlank()) {
                return ResponseEntity.badRequest().body(
                    AuthResponseDto(
                        success = false,
                        message = "Ingresa el código de verificación de 6 dígitos",
                        user = null
                    )
                )
            }
            if (!isVerificationCodeValid(email, verificationCode)) {
                return ResponseEntity.badRequest().body(
                    AuthResponseDto(
                        success = false,
                        message = "Código de verificación inválido o expirado",
                        user = null
                    )
                )
            }
            verificationCodesByEmail.remove(email)
        }

        val resolvedId = resolveUserId(email, normalizedRole)
        val savedEntity = userRepository.save(
            UserEntity(
                id = resolvedId,
                fullName = name,
                email = email,
                password = password,
                role = normalizedRole,
                workshopCode = if (normalizedRole == "TECH") verificationCode else "",
                profileImageUrl = ""
            )
        )

        return ResponseEntity.ok(
            AuthResponseDto(
                success = true,
                message = "Cuenta registrada correctamente",
                user = savedEntity.toDto()
            )
        )
    }

    @PostMapping("/auth/forgot-password")
    fun forgotPassword(@RequestBody request: ForgotPasswordRequestDto): ResponseEntity<ApiMessageResponseDto> {
        val email = request.email.trim().lowercase()
        val normalizedRole = normalizeRole(request.role)

        if (email.isBlank() || !email.contains("@")) {
            return ResponseEntity.badRequest().body(
                ApiMessageResponseDto(
                    success = false,
                    message = "Ingresa un correo electrónico válido",
                    fallbackCode = null
                )
            )
        }

        val existingAccount = userRepository.findFirstByEmailIgnoreCaseAndRoleIgnoreCase(email, normalizedRole)
        if (existingAccount == null) {
            val notFoundMsg = if (normalizedRole == "TECH") {
                "No existe una cuenta de técnico registrada con ese correo electrónico"
            } else {
                "No existe una cuenta de usuario registrada con ese correo electrónico"
            }
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(
                ApiMessageResponseDto(
                    success = false,
                    message = notFoundMsg,
                    fallbackCode = null
                )
            )
        }

        val key = accountKey(email, normalizedRole)
        val generatedCode = (100000 + secureRandom.nextInt(900000)).toString()
        val expiresAt = System.currentTimeMillis() + CODE_EXPIRATION_MILLIS
        passwordResetCodesByKey[key] = VerificationCodeEntry(
            code = generatedCode,
            expiresAtMillis = expiresAt
        )

        val resendApiKey = System.getenv("RESEND_API_KEY")?.trim().orEmpty()
        if (resendApiKey.isNotEmpty()) {
            val emailSent = sendPasswordResetCodeViaResend(
                apiKey = resendApiKey,
                toEmail = email,
                code = generatedCode
            )
            if (emailSent) {
                return ResponseEntity.ok(
                    ApiMessageResponseDto(
                        success = true,
                        message = "Código de recuperación enviado a $email",
                        fallbackCode = null
                    )
                )
            }
        }

        return ResponseEntity.ok(
            ApiMessageResponseDto(
                success = true,
                message = "Código de recuperación enviado. Revisa tu notificación.",
                fallbackCode = generatedCode
            )
        )
    }

    @PostMapping("/auth/reset-password")
    fun resetPassword(@RequestBody request: ResetPasswordRequestDto): ResponseEntity<ApiMessageResponseDto> {
        val email = request.email.trim().lowercase()
        val normalizedRole = normalizeRole(request.role)
        val code = request.code.trim()
        val newPassword = request.newPassword.trim()

        if (email.isBlank() || !email.contains("@")) {
            return ResponseEntity.badRequest().body(
                ApiMessageResponseDto(
                    success = false,
                    message = "Ingresa un correo electrónico válido"
                )
            )
        }

        if (code.length != 6 || !code.all { it.isDigit() }) {
            return ResponseEntity.badRequest().body(
                ApiMessageResponseDto(
                    success = false,
                    message = "Ingresa el código numérico de 6 dígitos"
                )
            )
        }

        if (newPassword.length < 4) {
            return ResponseEntity.badRequest().body(
                ApiMessageResponseDto(
                    success = false,
                    message = "La nueva contraseña debe tener al menos 4 caracteres"
                )
            )
        }

        val existingAccount = userRepository.findFirstByEmailIgnoreCaseAndRoleIgnoreCase(email, normalizedRole)
        if (existingAccount == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(
                ApiMessageResponseDto(
                    success = false,
                    message = "No existe una cuenta registrada con ese correo electrónico"
                )
            )
        }

        val key = accountKey(email, normalizedRole)
        val resetEntry = passwordResetCodesByKey[key]
        if (resetEntry == null || System.currentTimeMillis() > resetEntry.expiresAtMillis) {
            passwordResetCodesByKey.remove(key)
            return ResponseEntity.badRequest().body(
                ApiMessageResponseDto(
                    success = false,
                    message = "Código de recuperación inválido o expirado"
                )
            )
        }

        if (resetEntry.code != code) {
            return ResponseEntity.badRequest().body(
                ApiMessageResponseDto(
                    success = false,
                    message = "Código de recuperación incorrecto"
                )
            )
        }

        existingAccount.password = newPassword
        userRepository.save(existingAccount)
        passwordResetCodesByKey.remove(key)

        return ResponseEntity.ok(
            ApiMessageResponseDto(
                success = true,
                message = "Contraseña actualizada correctamente. Ya puedes iniciar sesión."
            )
        )
    }

    private fun sendPasswordResetCodeViaResend(apiKey: String, toEmail: String, code: String): Boolean {
        return try {
            val fromEmail = System.getenv("RESEND_FROM_EMAIL")?.trim().takeUnless { it.isNullOrBlank() }
                ?: "FixTech <onboarding@resend.dev>"
            val payload = mapOf(
                "from" to fromEmail,
                "to" to listOf(toEmail),
                "subject" to "Recuperación de contraseña FixTech",
                "html" to "<p>Tu código de recuperación de contraseña en <strong>FixTech</strong> es:</p>" +
                    "<h2 style=\"letter-spacing:4px;\">$code</h2>" +
                    "<p>Este código expira en 10 minutos.</p>"
            )
            val bodyJson = objectMapper.writeValueAsString(payload)
            val httpRequest = HttpRequest.newBuilder()
                .uri(URI.create("https://api.resend.com/emails"))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer $apiKey")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(bodyJson))
                .build()

            val response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString())
            response.statusCode() in 200..299
        } catch (_: Exception) {
            false
        }
    }

    // =========================================================================
    // Usuarios / Perfiles de Técnicos
    // =========================================================================

    @GetMapping("/users")
    fun getUsers(): List<UserDto> {
        return userRepository.findAll().map { it.toDto() }
    }

    @GetMapping("/users/{id}")
    fun getUserById(@PathVariable id: String): ResponseEntity<UserDto> {
        val cleanId = id.trim()
        val user = userRepository.findFirstByIdIgnoreCase(cleanId)
        return if (user != null) {
            ResponseEntity.ok(user.toDto())
        } else {
            ResponseEntity.notFound().build()
        }
    }

    @PutMapping("/users/{id}")
    fun updateUser(
        @PathVariable id: String,
        @RequestBody request: UserDto
    ): ResponseEntity<UserDto> {
        val cleanId = id.trim()
        if (cleanId.isBlank()) {
            return ResponseEntity.badRequest().build()
        }

        val normalizedPhotoUrl = normalizeStoredImageUrl(request.profileImageUrl)
        val existing = userRepository.findFirstByIdIgnoreCase(cleanId)
        val entityToSave = if (existing != null) {
            existing.fullName = request.fullName.trim().ifBlank { existing.fullName }
            existing.email = request.email.trim().lowercase().ifBlank { existing.email }
            existing.profileImageUrl = normalizedPhotoUrl.ifBlank { normalizeStoredImageUrl(existing.profileImageUrl) }
            existing
        } else {
            UserEntity(
                id = cleanId,
                fullName = request.fullName.trim(),
                email = request.email.trim().lowercase(),
                password = "",
                role = normalizeRole(request.role),
                workshopCode = request.workshopCode.trim(),
                profileImageUrl = normalizedPhotoUrl
            )
        }

        val saved = userRepository.save(entityToSave)
        return ResponseEntity.ok(saved.toDto())
    }

    @DeleteMapping("/users/{id}")
    @Transactional
    fun deleteUser(@PathVariable id: String): ResponseEntity<Void> {
        val cleanId = id.trim()
        if (cleanId.isBlank()) {
            return ResponseEntity.badRequest().build()
        }

        // 1. Eliminar usuario y códigos pendientes
        val matchedUser = userRepository.findFirstByIdIgnoreCase(cleanId)
        val resolvedId = matchedUser?.id ?: cleanId

        if (matchedUser != null) {
            if (matchedUser.email.isNotBlank()) {
                val normalizedEmail = matchedUser.email.trim().lowercase()
                verificationCodesByEmail.remove(normalizedEmail)
                passwordResetCodesByKey.remove(accountKey(normalizedEmail, matchedUser.role))
            }
            userRepository.delete(matchedUser)
        }

        // 2. Eliminar dispositivos donde technicianId == id y recopilar sus IDs
        val techDevices = deviceRepository.findAllByTechnicianIdIgnoreCase(resolvedId)
        val removedDeviceIds = techDevices.map { it.id }.toSet()
        if (techDevices.isNotEmpty()) {
            deviceRepository.deleteAll(techDevices)
        }

        // 3. Eliminar todas las guías creadas por el usuario o ligadas a sus dispositivos (y sus pasos)
        val guidesToDelete = mutableMapOf<String, GuideEntity>()
        guideRepository.findAllByTechnicianIdIgnoreCase(resolvedId).forEach { guidesToDelete[it.id] = it }
        removedDeviceIds.forEach { devId ->
            guideRepository.findAllByDeviceId(devId).forEach { guidesToDelete[it.id] = it }
        }
        guidesToDelete.values.forEach { guide ->
            guideStepRepository.deleteAllByGuideId(guide.id)
        }
        if (guidesToDelete.isNotEmpty()) {
            guideRepository.deleteAll(guidesToDelete.values)
        }

        // 4. Eliminar todos sus certificados
        certificateRepository.deleteAllByTechnicianIdIgnoreCase(resolvedId)
        if (!cleanId.equals(resolvedId, ignoreCase = true)) {
            certificateRepository.deleteAllByTechnicianIdIgnoreCase(cleanId)
        }

        return ResponseEntity.noContent().build()
    }

    // =========================================================================
    // Certificados por Técnico (GET / POST / DELETE)
    // =========================================================================

    @GetMapping("/users/{id}/certificates")
    fun getUserCertificates(@PathVariable id: String): List<CertificateDto> {
        val cleanId = id.trim()
        if (cleanId.isBlank()) return emptyList()
        return certificateRepository.findAllByTechnicianIdIgnoreCase(cleanId).map { it.toDto() }
    }

    @PostMapping("/users/{id}/certificates")
    fun addUserCertificate(
        @PathVariable id: String,
        @RequestBody certificate: CertificateDto
    ): ResponseEntity<CertificateDto> {
        val cleanTechId = id.trim()
        val cleanTitle = certificate.title.trim()
        if (cleanTechId.isBlank() || cleanTitle.isBlank()) {
            return ResponseEntity.badRequest().build()
        }

        val resolvedId = certificate.id.trim().ifBlank {
            "cert_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        }
        val resolvedFileName = certificate.fileName.trim().ifBlank { "certificado.pdf" }
        val resolvedMimeType = resolveContentType(certificate.mimeType, resolvedFileName)
        val entity = CertificateEntity(
            id = resolvedId,
            technicianId = cleanTechId,
            title = cleanTitle,
            institution = certificate.institution.trim(),
            fileName = resolvedFileName,
            fileUrl = normalizeStoredFileUrl(certificate.fileUrl),
            mimeType = resolvedMimeType
        )

        val saved = certificateRepository.save(entity)
        return ResponseEntity.ok(saved.toDto())
    }

    @DeleteMapping("/users/{id}/certificates/{certId}")
    fun deleteUserCertificate(
        @PathVariable id: String,
        @PathVariable certId: String
    ): ResponseEntity<Void> {
        if (certId.isNotBlank() && certificateRepository.existsById(certId)) {
            certificateRepository.deleteById(certId)
        }
        return ResponseEntity.noContent().build()
    }

    // =========================================================================
    // Imágenes compartidas entre dispositivos (persistidas en PostgreSQL)
    // =========================================================================

    private fun buildPublicImageUrl(imageId: String): String {
        return "$publicBaseUrl/api/images/$imageId"
    }

    private fun normalizeStoredImageUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return ""
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return trimmed
        }
        if (trimmed.startsWith("/api/images/", ignoreCase = true) || trimmed.startsWith("api/images/", ignoreCase = true)) {
            return "$publicBaseUrl/${trimmed.trimStart('/')}"
        }
        if (trimmed.startsWith("content://", ignoreCase = true) || trimmed.startsWith("file://", ignoreCase = true)) {
            return ""
        }
        return trimmed
    }

    @PostMapping("/images", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun uploadImageBase64(@RequestBody request: ImageUploadRequestDto): ResponseEntity<ImageUploadResponseDto> {
        val raw = request.base64.trim()
        if (raw.isBlank()) {
            return ResponseEntity.badRequest().build()
        }
        val cleaned = if (raw.contains(",")) raw.substringAfter(",") else raw
        val bytes = try {
            Base64.getMimeDecoder().decode(cleaned)
        } catch (_: IllegalArgumentException) {
            return ResponseEntity.badRequest().build()
        }
        if (bytes.isEmpty()) {
            return ResponseEntity.badRequest().build()
        }
        val imageId = UUID.randomUUID().toString()
        val fileName = request.fileName.trim().ifBlank { "image.jpg" }
        imageAssetRepository.save(
            ImageAssetEntity(
                id = imageId,
                kind = ASSET_KIND_IMAGE,
                base64Data = Base64.getEncoder().encodeToString(bytes),
                contentType = MediaType.IMAGE_JPEG_VALUE,
                fileName = fileName
            )
        )
        return ResponseEntity.ok(ImageUploadResponseDto(url = buildPublicImageUrl(imageId)))
    }

    @PostMapping("/images", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun uploadImageMultipart(@RequestParam("file") file: MultipartFile): ResponseEntity<ImageUploadResponseDto> {
        val bytes = file.bytes
        if (bytes.isEmpty()) {
            return ResponseEntity.badRequest().build()
        }
        val imageId = UUID.randomUUID().toString()
        val fileName = file.originalFilename?.trim()?.takeIf { it.isNotBlank() } ?: "image.jpg"
        imageAssetRepository.save(
            ImageAssetEntity(
                id = imageId,
                kind = ASSET_KIND_IMAGE,
                base64Data = Base64.getEncoder().encodeToString(bytes),
                contentType = MediaType.IMAGE_JPEG_VALUE,
                fileName = fileName
            )
        )
        return ResponseEntity.ok(ImageUploadResponseDto(url = buildPublicImageUrl(imageId)))
    }

    @GetMapping("/images/{id}")
    fun getImage(@PathVariable id: String): ResponseEntity<ByteArray> {
        val asset = imageAssetRepository.findFirstByIdAndKind(id, ASSET_KIND_IMAGE)
            ?: return ResponseEntity.notFound().build()
        val bytes = try {
            Base64.getMimeDecoder().decode(asset.base64Data)
        } catch (_: IllegalArgumentException) {
            return ResponseEntity.notFound().build()
        }
        return ResponseEntity.ok()
            .contentType(MediaType.IMAGE_JPEG)
            .contentLength(bytes.size.toLong())
            .cacheControl(CacheControl.maxAge(1, TimeUnit.DAYS).cachePublic())
            .body(bytes)
    }

    // =========================================================================
    // Archivos compartidos (PDF / Imágenes de certificados, persistidos en DB)
    // =========================================================================

    private fun buildPublicFileUrl(fileId: String): String {
        return "$publicBaseUrl/api/files/$fileId"
    }

    private fun normalizeStoredFileUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return ""
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return trimmed
        }
        if (trimmed.startsWith("/api/files/", ignoreCase = true) || trimmed.startsWith("api/files/", ignoreCase = true) ||
            trimmed.startsWith("/api/images/", ignoreCase = true) || trimmed.startsWith("api/images/", ignoreCase = true)
        ) {
            return "$publicBaseUrl/${trimmed.trimStart('/')}"
        }
        if (trimmed.startsWith("content://", ignoreCase = true) || trimmed.startsWith("file://", ignoreCase = true)) {
            return ""
        }
        return ""
    }

    private fun resolveContentType(rawContentType: String?, fileName: String?): String {
        val candidate = rawContentType?.trim().orEmpty()
        if (candidate.isNotBlank() && !candidate.equals("application/octet-stream", ignoreCase = true)) {
            try {
                return MediaType.parseMediaType(candidate).toString()
            } catch (_: Exception) {
            }
        }
        val lower = fileName?.trim()?.lowercase().orEmpty()
        return when {
            lower.endsWith(".pdf") -> MediaType.APPLICATION_PDF_VALUE
            lower.endsWith(".png") -> MediaType.IMAGE_PNG_VALUE
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> MediaType.IMAGE_JPEG_VALUE
            else -> MediaType.APPLICATION_OCTET_STREAM_VALUE
        }
    }

    @PostMapping("/files", consumes = [MediaType.APPLICATION_JSON_VALUE])
    fun uploadFileBase64(@RequestBody request: FileUploadRequestDto): ResponseEntity<FileUploadResponseDto> {
        val raw = request.base64.trim()
        if (raw.isBlank()) {
            return ResponseEntity.badRequest().build()
        }
        val cleaned = if (raw.contains(",")) raw.substringAfter(",") else raw
        val bytes = try {
            Base64.getMimeDecoder().decode(cleaned)
        } catch (_: IllegalArgumentException) {
            return ResponseEntity.badRequest().build()
        }
        if (bytes.isEmpty()) {
            return ResponseEntity.badRequest().build()
        }
        val fileName = request.fileName.trim().ifBlank { "certificado.pdf" }
        val contentType = resolveContentType(request.contentType, fileName)
        val fileId = UUID.randomUUID().toString()
        imageAssetRepository.save(
            ImageAssetEntity(
                id = fileId,
                kind = ASSET_KIND_FILE,
                base64Data = Base64.getEncoder().encodeToString(bytes),
                contentType = contentType,
                fileName = fileName
            )
        )
        return ResponseEntity.ok(
            FileUploadResponseDto(
                id = fileId,
                url = buildPublicFileUrl(fileId),
                fileName = fileName,
                contentType = contentType
            )
        )
    }

    @PostMapping("/files", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun uploadFileMultipart(
        @RequestParam("file") file: MultipartFile,
        @RequestParam("fileName", required = false) customFileName: String? = null,
        @RequestParam("contentType", required = false) customContentType: String? = null
    ): ResponseEntity<FileUploadResponseDto> {
        val bytes = file.bytes
        if (bytes.isEmpty()) {
            return ResponseEntity.badRequest().build()
        }
        val fileName = customFileName?.trim()?.takeIf { it.isNotBlank() }
            ?: file.originalFilename?.trim()?.takeIf { it.isNotBlank() }
            ?: "certificado.pdf"
        val contentType = resolveContentType(
            customContentType?.takeIf { it.isNotBlank() } ?: file.contentType,
            fileName
        )
        val fileId = UUID.randomUUID().toString()
        imageAssetRepository.save(
            ImageAssetEntity(
                id = fileId,
                kind = ASSET_KIND_FILE,
                base64Data = Base64.getEncoder().encodeToString(bytes),
                contentType = contentType,
                fileName = fileName
            )
        )
        return ResponseEntity.ok(
            FileUploadResponseDto(
                id = fileId,
                url = buildPublicFileUrl(fileId),
                fileName = fileName,
                contentType = contentType
            )
        )
    }

    @GetMapping("/files/{id}")
    fun getFile(@PathVariable id: String): ResponseEntity<ByteArray> {
        val asset = imageAssetRepository.findFirstByIdAndKind(id, ASSET_KIND_FILE)
            ?: return ResponseEntity.notFound().build()
        val bytes = try {
            Base64.getMimeDecoder().decode(asset.base64Data)
        } catch (_: IllegalArgumentException) {
            return ResponseEntity.notFound().build()
        }
        val mediaType = try {
            MediaType.parseMediaType(asset.contentType)
        } catch (_: Exception) {
            MediaType.APPLICATION_OCTET_STREAM
        }
        val safeFileName = asset.fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return ResponseEntity.ok()
            .contentType(mediaType)
            .contentLength(bytes.size.toLong())
            .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"$safeFileName\"")
            .cacheControl(CacheControl.maxAge(1, TimeUnit.DAYS).cachePublic())
            .body(bytes)
    }

    // =========================================================================
    // Dispositivos (GET / POST / PUT / DELETE)
    // =========================================================================

    @GetMapping("/devices")
    fun getDevices(): List<DeviceDto> {
        return deviceRepository.findAll().map { it.toDto() }
    }

    @PostMapping("/devices")
    fun createDevice(@RequestBody device: DeviceDto): DeviceDto {
        val resolvedId = device.id.ifBlank { "dev_${System.currentTimeMillis()}" }
        val savedDevice = device.copy(
            id = resolvedId,
            imageUrl = normalizeStoredImageUrl(device.imageUrl)
        )
        return deviceRepository.save(savedDevice.toEntity()).toDto()
    }

    @PutMapping("/devices/{id}")
    fun updateDevice(@PathVariable id: String, @RequestBody device: DeviceDto): DeviceDto {
        val resolvedId = id.ifBlank { device.id.ifBlank { "dev_${System.currentTimeMillis()}" } }
        val updatedDevice = device.copy(
            id = resolvedId,
            imageUrl = normalizeStoredImageUrl(device.imageUrl)
        )
        return deviceRepository.save(updatedDevice.toEntity()).toDto()
    }

    @DeleteMapping("/devices/{id}")
    @Transactional
    fun deleteDevice(@PathVariable id: String): ResponseEntity<Void> {
        if (deviceRepository.existsById(id)) {
            deviceRepository.deleteById(id)
        }
        val relatedGuides = guideRepository.findAllByDeviceId(id)
        relatedGuides.forEach { guide ->
            guideStepRepository.deleteAllByGuideId(guide.id)
        }
        if (relatedGuides.isNotEmpty()) {
            guideRepository.deleteAll(relatedGuides)
        }
        return ResponseEntity.noContent().build()
    }

    // =========================================================================
    // Guías (GET / POST / PUT / DELETE)
    // =========================================================================

    @GetMapping("/guides")
    fun getGuides(): List<GuideDto> {
        val allGuides = guideRepository.findAll()
        if (allGuides.isEmpty()) return emptyList()
        val stepsByGuideId = guideStepRepository.findAll().groupBy { it.guideId }
        return allGuides.map { guide ->
            guide.toDto(stepsByGuideId[guide.id].orEmpty())
        }
    }

    @PostMapping("/guides")
    @Transactional
    fun createGuide(@RequestBody guide: GuideDto): GuideDto {
        val resolvedId = guide.id.ifBlank { "guide_${System.currentTimeMillis()}" }
        val savedGuide = normalizeGuide(guide, resolvedId)
        return saveGuideWithSteps(savedGuide)
    }

    @PutMapping("/guides/{id}")
    @Transactional
    fun updateGuide(@PathVariable id: String, @RequestBody guide: GuideDto): GuideDto {
        val resolvedId = id.ifBlank { guide.id.ifBlank { "guide_${System.currentTimeMillis()}" } }
        val updatedGuide = normalizeGuide(guide, resolvedId)
        return saveGuideWithSteps(updatedGuide)
    }

    @DeleteMapping("/guides/{id}")
    @Transactional
    fun deleteGuide(@PathVariable id: String): ResponseEntity<Void> {
        guideStepRepository.deleteAllByGuideId(id)
        if (guideRepository.existsById(id)) {
            guideRepository.deleteById(id)
        }
        return ResponseEntity.noContent().build()
    }

    private fun normalizeGuide(guide: GuideDto, resolvedId: String): GuideDto {
        val normalizedSteps = guide.steps.mapIndexed { index, step ->
            val resolvedNumber = if (step.stepNumber <= 0) index + 1 else step.stepNumber
            step.copy(
                stepNumber = resolvedNumber,
                imageUrl = normalizeStoredImageUrl(step.imageUrl)
            )
        }
        return guide.copy(
            id = resolvedId,
            imageUrl = normalizeStoredImageUrl(guide.imageUrl),
            steps = normalizedSteps
        )
    }
}
