package com.fixtech.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.fixtech.data.local.entity.CertificateEntity
import com.fixtech.data.local.entity.UserEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface UserDao {

    @Query("SELECT * FROM users WHERE id = :id LIMIT 1")
    suspend fun getUserById(id: String): UserEntity?

    @Query("SELECT * FROM users WHERE LOWER(email) = LOWER(:email) AND role = :role LIMIT 1")
    suspend fun getUserByEmailAndRole(email: String, role: String): UserEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUser(user: UserEntity)

    @Query("UPDATE users SET notificationsEnabled = :enabled WHERE id = :userId")
    suspend fun updateNotifications(userId: String, enabled: Boolean)

    @Query("UPDATE users SET avatarUri = :avatarUri WHERE id = :userId")
    suspend fun updateUserAvatar(userId: String, avatarUri: String?)

    @Query("SELECT * FROM certificates")
    fun observeAllCertificates(): Flow<List<CertificateEntity>>

    @Query("SELECT * FROM certificates WHERE technicianId = :technicianId")
    fun observeCertificatesForTech(technicianId: String): Flow<List<CertificateEntity>>

    @Query("SELECT * FROM certificates WHERE technicianId = :technicianId")
    suspend fun getCertificatesForTech(technicianId: String): List<CertificateEntity>

    @Query("SELECT COUNT(*) FROM certificates WHERE technicianId = :technicianId")
    fun observeCertificatesCountForTech(technicianId: String): Flow<Int>

    @Query("SELECT * FROM certificates WHERE id = :certificateId LIMIT 1")
    suspend fun getCertificateById(certificateId: String): CertificateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCertificate(certificate: CertificateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCertificates(certificates: List<CertificateEntity>)

    @Query("DELETE FROM certificates WHERE id = :certificateId")
    suspend fun deleteCertificateById(certificateId: String)

    @Query("SELECT COUNT(*) FROM certificates")
    suspend fun getCertificatesCount(): Int

    @Query("DELETE FROM certificates WHERE technicianId = :userId")
    suspend fun deleteCertificatesForUser(userId: String)

    @Query(
        """
        DELETE FROM guide_steps
        WHERE guideId IN (
            SELECT id FROM guides
            WHERE technicianId = :userId
               OR deviceId IN (SELECT id FROM devices WHERE technicianId = :userId)
        )
        """
    )
    suspend fun deleteGuideStepsForUser(userId: String)

    @Query(
        """
        DELETE FROM user_favorite_guides
        WHERE userId = :userId
           OR deviceId IN (SELECT id FROM devices WHERE technicianId = :userId)
           OR guideId IN (
               SELECT id FROM guides
               WHERE technicianId = :userId
                  OR deviceId IN (SELECT id FROM devices WHERE technicianId = :userId)
           )
        """
    )
    suspend fun deleteFavoriteGuidesForUser(userId: String)

    @Query(
        """
        DELETE FROM guides
        WHERE technicianId = :userId
           OR deviceId IN (SELECT id FROM devices WHERE technicianId = :userId)
        """
    )
    suspend fun deleteGuidesForUser(userId: String)

    @Query(
        """
        DELETE FROM user_favorite_devices
        WHERE userId = :userId
           OR deviceId IN (SELECT id FROM devices WHERE technicianId = :userId)
        """
    )
    suspend fun deleteFavoriteDevicesForUser(userId: String)

    @Query("DELETE FROM devices WHERE technicianId = :userId")
    suspend fun deleteDevicesForUser(userId: String)

    @Query("DELETE FROM users WHERE id = :userId")
    suspend fun deleteUserById(userId: String)

    @Transaction
    suspend fun deleteAccountCascade(userId: String) {
        deleteCertificatesForUser(userId)
        deleteGuideStepsForUser(userId)
        deleteFavoriteGuidesForUser(userId)
        deleteGuidesForUser(userId)
        deleteFavoriteDevicesForUser(userId)
        deleteDevicesForUser(userId)
        deleteUserById(userId)
    }
}
