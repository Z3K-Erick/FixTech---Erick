package com.fixtech.backend

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table

@Entity
@Table(name = "users")
class UserEntity(
    @Id
    @Column(name = "id", length = 255)
    var id: String = "",

    @Column(name = "full_name", nullable = false, length = 255)
    var fullName: String = "",

    @Column(name = "email", nullable = false, length = 255)
    var email: String = "",

    @Column(name = "password", nullable = false, length = 255)
    var password: String = "",

    @Column(name = "role", nullable = false, length = 32)
    var role: String = "USER",

    @Column(name = "workshop_code", nullable = false, length = 64)
    var workshopCode: String = "",

    @Column(name = "profile_image_url", nullable = false, columnDefinition = "TEXT")
    var profileImageUrl: String = ""
)

@Entity
@Table(name = "devices")
class DeviceEntity(
    @Id
    @Column(name = "id", length = 255)
    var id: String = "",

    @Column(name = "name", nullable = false, length = 255)
    var name: String = "",

    @Column(name = "model", nullable = false, length = 255)
    var model: String = "",

    @Column(name = "type", nullable = false, length = 64)
    var type: String = "Laptop",

    @Column(name = "technician_id", nullable = false, length = 255)
    var technicianId: String = "admin-current",

    @Column(name = "technician_name", nullable = false, length = 255)
    var technicianName: String = "Carlos M.",

    @Column(name = "image_url", nullable = false, columnDefinition = "TEXT")
    var imageUrl: String = "",

    @Column(name = "ram", nullable = false, length = 128)
    var ram: String = "16 GB",

    @Column(name = "storage", nullable = false, length = 128)
    var storage: String = "512 GB SSD",

    @Column(name = "processor", nullable = false, length = 128)
    var processor: String = "Intel Core"
)

@Entity
@Table(name = "guides")
class GuideEntity(
    @Id
    @Column(name = "id", length = 255)
    var id: String = "",

    @Column(name = "device_id", nullable = false, length = 255)
    var deviceId: String = "",

    @Column(name = "title", nullable = false, length = 255)
    var title: String = "",

    @Column(name = "category", nullable = false, length = 64)
    var category: String = "Laptop",

    @Column(name = "difficulty", nullable = false, length = 64)
    var difficulty: String = "Medio",

    @Column(name = "estimated_time", nullable = false, length = 64)
    var estimatedTime: String = "20 min",

    @Column(name = "tools_json", nullable = false, columnDefinition = "TEXT")
    var toolsJson: String = "[]",

    @Column(name = "precautions", nullable = false, columnDefinition = "TEXT")
    var precautions: String = "",

    @Column(name = "technician_id", nullable = false, length = 255)
    var technicianId: String = "admin-current",

    @Column(name = "technician_name", nullable = false, length = 255)
    var technicianName: String = "Carlos M.",

    @Column(name = "model_spec", nullable = false, length = 255)
    var modelSpec: String = "",

    @Column(name = "image_url", nullable = false, columnDefinition = "TEXT")
    var imageUrl: String = ""
)

@Entity
@Table(name = "guide_steps")
class GuideStepEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,

    @Column(name = "guide_id", nullable = false, length = 255)
    var guideId: String = "",

    @Column(name = "step_number", nullable = false)
    var stepNumber: Int = 1,

    @Column(name = "title", nullable = false, columnDefinition = "TEXT")
    var title: String = "",

    @Column(name = "description", nullable = false, columnDefinition = "TEXT")
    var description: String = "",

    @Column(name = "has_alert", nullable = false)
    var hasAlert: Boolean = false,

    @Column(name = "alert_type", nullable = false, length = 64)
    var alertType: String = "Advertencia",

    @Column(name = "alert_message", nullable = false, columnDefinition = "TEXT")
    var alertMessage: String = "",

    @Column(name = "requires_confirmation", nullable = false)
    var requiresConfirmation: Boolean = false,

    @Column(name = "confirmation_text", nullable = false, columnDefinition = "TEXT")
    var confirmationText: String = "",

    @Column(name = "image_url", nullable = false, columnDefinition = "TEXT")
    var imageUrl: String = "",

    @Column(name = "resource_url", columnDefinition = "TEXT")
    var resourceUrl: String? = null
)

@Entity
@Table(name = "certificates")
class CertificateEntity(
    @Id
    @Column(name = "id", length = 255)
    var id: String = "",

    @Column(name = "technician_id", nullable = false, length = 255)
    var technicianId: String = "",

    @Column(name = "title", nullable = false, length = 255)
    var title: String = "",

    @Column(name = "institution", nullable = false, length = 255)
    var institution: String = "",

    @Column(name = "file_name", nullable = false, length = 255)
    var fileName: String = "",

    @Column(name = "file_url", nullable = false, columnDefinition = "TEXT")
    var fileUrl: String = "",

    @Column(name = "mime_type", nullable = false, length = 128)
    var mimeType: String = "application/pdf"
)

@Entity
@Table(name = "image_assets")
class ImageAssetEntity(
    @Id
    @Column(name = "id", length = 255)
    var id: String = "",

    @Column(name = "kind", nullable = false, length = 32)
    var kind: String = "IMAGE",

    @Column(name = "base64_data", nullable = false, columnDefinition = "TEXT")
    var base64Data: String = "",

    @Column(name = "content_type", nullable = false, length = 128)
    var contentType: String = "image/jpeg",

    @Column(name = "file_name", nullable = false, length = 255)
    var fileName: String = "image.jpg"
)
