package com.fixtech.backend

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

@Repository
interface UserRepository : JpaRepository<UserEntity, String> {
    fun findAllByEmailIgnoreCase(email: String): List<UserEntity>
    fun findFirstByEmailIgnoreCaseAndRoleIgnoreCase(email: String, role: String): UserEntity?
    fun findFirstByIdIgnoreCase(id: String): UserEntity?
}

@Repository
interface DeviceRepository : JpaRepository<DeviceEntity, String> {
    fun findAllByTechnicianIdIgnoreCase(technicianId: String): List<DeviceEntity>
}

@Repository
interface GuideRepository : JpaRepository<GuideEntity, String> {
    fun findAllByDeviceId(deviceId: String): List<GuideEntity>
    fun findAllByTechnicianIdIgnoreCase(technicianId: String): List<GuideEntity>
}

@Repository
interface GuideStepRepository : JpaRepository<GuideStepEntity, Long> {
    fun findAllByGuideIdOrderByStepNumberAsc(guideId: String): List<GuideStepEntity>
    fun deleteAllByGuideId(guideId: String)
}

@Repository
interface CertificateRepository : JpaRepository<CertificateEntity, String> {
    fun findAllByTechnicianIdIgnoreCase(technicianId: String): List<CertificateEntity>
    fun deleteAllByTechnicianIdIgnoreCase(technicianId: String)
}

@Repository
interface ImageAssetRepository : JpaRepository<ImageAssetEntity, String> {
    fun findFirstByIdAndKind(id: String, kind: String): ImageAssetEntity?
}
