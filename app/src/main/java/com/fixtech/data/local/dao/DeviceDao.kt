package com.fixtech.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.fixtech.data.local.entity.DeviceEntity
import com.fixtech.data.local.entity.DeviceWithBookmarkRow
import com.fixtech.data.local.entity.UserFavoriteDeviceEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DeviceDao {

    @Query(
        """
        SELECT d.*,
               CASE WHEN ufd.deviceId IS NOT NULL THEN 1 ELSE 0 END AS isBookmarked,
               (SELECT COUNT(*) FROM guides g WHERE g.deviceId = d.id) AS guidesCount
        FROM devices d
        LEFT JOIN user_favorite_devices ufd
               ON d.id = ufd.deviceId AND ufd.userId = :currentUserId
        """
    )
    fun observeExploreDevices(currentUserId: String): Flow<List<DeviceWithBookmarkRow>>

    @Query(
        """
        SELECT d.*,
               1 AS isBookmarked,
               (SELECT COUNT(*) FROM guides g WHERE g.deviceId = d.id) AS guidesCount
        FROM devices d
        INNER JOIN user_favorite_devices ufd
                ON d.id = ufd.deviceId
        WHERE ufd.userId = :currentUserId
        ORDER BY ufd.savedAt DESC
        """
    )
    fun observeMySavedDevices(currentUserId: String): Flow<List<DeviceWithBookmarkRow>>

    @Query(
        """
        SELECT COUNT(*)
        FROM user_favorite_devices ufd
        INNER JOIN devices d ON ufd.deviceId = d.id
        WHERE ufd.userId = :currentUserId
        """
    )
    fun observeSavedDevicesCount(currentUserId: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM devices WHERE technicianId = :technicianId")
    fun observeTechDevicesCount(technicianId: String): Flow<Int>

    @Query(
        """
        SELECT EXISTS(
            SELECT 1 FROM devices
            WHERE technicianId = :technicianId
              AND LOWER(TRIM(model)) = LOWER(TRIM(:model))
              AND LOWER(TRIM(type)) = LOWER(TRIM(:type))
              AND (:excludeDeviceId IS NULL OR id != :excludeDeviceId)
        )
        """
    )
    suspend fun existsDuplicateDevice(
        technicianId: String,
        model: String,
        type: String,
        excludeDeviceId: String? = null
    ): Boolean

    @Query(
        """
        SELECT EXISTS(
            SELECT 1 FROM user_favorite_devices
            WHERE userId = :userId AND deviceId = :deviceId
        )
        """
    )
    suspend fun isDeviceBookmarked(userId: String, deviceId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFavoriteDevice(favorite: UserFavoriteDeviceEntity)

    @Query("DELETE FROM user_favorite_devices WHERE userId = :userId AND deviceId = :deviceId")
    suspend fun deleteFavoriteDevice(userId: String, deviceId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDevice(device: DeviceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDevices(devices: List<DeviceEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDevicesIgnore(devices: List<DeviceEntity>)

    @Query("SELECT id FROM devices")
    suspend fun getAllDeviceIds(): List<String>

    @Query("DELETE FROM guide_steps WHERE guideId IN (SELECT id FROM guides WHERE deviceId = :deviceId)")
    suspend fun deleteStepsForDevice(deviceId: String)

    @Query("DELETE FROM user_favorite_guides WHERE deviceId = :deviceId OR guideId IN (SELECT id FROM guides WHERE deviceId = :deviceId)")
    suspend fun deleteFavoriteGuidesForDevice(deviceId: String)

    @Query("DELETE FROM guides WHERE deviceId = :deviceId")
    suspend fun deleteGuidesForDevice(deviceId: String)

    @Query("DELETE FROM user_favorite_devices WHERE deviceId = :deviceId")
    suspend fun deleteBookmarksForDevice(deviceId: String)

    @Query("DELETE FROM devices WHERE id = :deviceId")
    suspend fun deleteDeviceById(deviceId: String)

    @Query("DELETE FROM devices WHERE id NOT IN (:remoteIds)")
    suspend fun deleteDevicesNotIn(remoteIds: List<String>)

    @Query("DELETE FROM devices")
    suspend fun deleteAllDevices()

    @Query("DELETE FROM user_favorite_devices WHERE deviceId NOT IN (SELECT id FROM devices)")
    suspend fun deleteOrphanedFavoriteDevices()

    @Query("DELETE FROM guide_steps WHERE guideId IN (SELECT id FROM guides WHERE deviceId NOT IN (SELECT id FROM devices))")
    suspend fun deleteOrphanedStepsForMissingDevices()

    @Query("DELETE FROM user_favorite_guides WHERE deviceId NOT IN (SELECT id FROM devices)")
    suspend fun deleteOrphanedFavoriteGuidesForMissingDevices()

    @Query("DELETE FROM guides WHERE deviceId NOT IN (SELECT id FROM devices)")
    suspend fun deleteOrphanedGuidesForMissingDevices()

    @Transaction
    suspend fun reconcileWithRemote(remoteDevices: List<DeviceEntity>) {
        if (remoteDevices.isEmpty()) {
            deleteAllDevices()
        } else {
            val remoteIds = remoteDevices.map { it.id }
            deleteDevicesNotIn(remoteIds)
            insertDevices(remoteDevices)
        }
        deleteOrphanedFavoriteDevices()
        deleteOrphanedStepsForMissingDevices()
        deleteOrphanedFavoriteGuidesForMissingDevices()
        deleteOrphanedGuidesForMissingDevices()
    }

    @Transaction
    suspend fun deleteDeviceCascade(deviceId: String) {
        deleteStepsForDevice(deviceId)
        deleteFavoriteGuidesForDevice(deviceId)
        deleteGuidesForDevice(deviceId)
        deleteBookmarksForDevice(deviceId)
        deleteDeviceById(deviceId)
    }

    @Query("SELECT COUNT(*) FROM devices")
    suspend fun getDevicesCount(): Int
}
