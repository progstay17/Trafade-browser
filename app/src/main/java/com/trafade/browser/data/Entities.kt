package com.trafade.browser.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

/** Satu profil = satu sesi WebView (cookie, localStorage, service worker sendiri). */
@Entity(tableName = "profiles")
data class ProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val color: Int,
    val createdAt: Long = System.currentTimeMillis()
)

/** Satu situs yang di-"install" jadi satu ikon di home screen. */
@Entity(tableName = "spaces", indices = [Index(value = ["origin"], unique = true)])
data class SpaceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val startUrl: String,
    val origin: String,
    val iconUrl: String? = null,
    val themeColor: Int? = null,
    val createdAt: Long = System.currentTimeMillis()
)

/** URL terakhir per (situs, profil). */
@Entity(tableName = "space_profiles", primaryKeys = ["spaceId", "profileId"])
data class SpaceProfileEntity(
    val spaceId: Long,
    val profileId: Long,
    val lastUrl: String?,
    val lastVisitedAt: Long
)

@Entity(tableName = "history", indices = [Index("spaceId", "profileId")])
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val spaceId: Long,
    val profileId: Long,
    val url: String,
    val title: String?,
    val visitedAt: Long = System.currentTimeMillis()
)

@Dao
interface TrafadeDao {

    @Query("SELECT * FROM profiles ORDER BY id")
    fun profiles(): List<ProfileEntity>

    @Query("SELECT * FROM profiles WHERE id = :id")
    fun profile(id: Long): ProfileEntity?

    @Query("SELECT * FROM profiles WHERE name = :name LIMIT 1")
    fun profileByName(name: String): ProfileEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertProfile(profile: ProfileEntity): Long

    @Query("DELETE FROM profiles WHERE id = :id")
    fun deleteProfile(id: Long)

    @Query("SELECT * FROM spaces ORDER BY createdAt")
    fun spaces(): List<SpaceEntity>

    @Query("SELECT * FROM spaces WHERE id = :id")
    fun space(id: Long): SpaceEntity?

    @Query("SELECT * FROM spaces WHERE origin = :origin LIMIT 1")
    fun spaceByOrigin(origin: String): SpaceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertSpace(space: SpaceEntity): Long

    @Query("DELETE FROM spaces WHERE id = :id")
    fun deleteSpace(id: Long)

    @Query("SELECT * FROM space_profiles WHERE spaceId = :spaceId AND profileId = :profileId")
    fun spaceProfile(spaceId: Long, profileId: Long): SpaceProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertSpaceProfile(entry: SpaceProfileEntity)

    @Insert
    fun insertHistory(entry: HistoryEntity): Long

    @Query("SELECT * FROM history WHERE profileId = :profileId ORDER BY visitedAt DESC LIMIT :limit")
    fun historyForProfile(profileId: Long, limit: Int): List<HistoryEntity>

    @Query("SELECT * FROM history ORDER BY visitedAt DESC LIMIT :limit")
    fun history(limit: Int): List<HistoryEntity>

    @Query("DELETE FROM history WHERE id = :id")
    fun deleteHistory(id: Long)

    @Query("DELETE FROM history WHERE profileId = :profileId")
    fun clearHistory(profileId: Long)
}
