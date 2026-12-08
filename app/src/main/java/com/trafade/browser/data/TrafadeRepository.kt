package com.trafade.browser.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class TrafadeRepository(private val dao: TrafadeDao) {

    private val io = Dispatchers.IO

    private val seedProfiles = listOf(
        "Pribadi" to 0xFF2F6FED.toInt(),
        "Kerja" to 0xFF0F9D58.toInt()
    )

    /** Profil contoh saat pertama kali dibuka. */
    suspend fun ensureSeed() = withContext(io) {
        if (dao.profiles().isEmpty()) {
            seedProfiles.forEach { (name, color) ->
                dao.insertProfile(ProfileEntity(name = name, color = color))
            }
        }
    }

    suspend fun profiles(): List<ProfileEntity> = withContext(io) { dao.profiles() }

    suspend fun addProfile(name: String, color: Int): ProfileEntity? = withContext(io) {
        if (dao.profileByName(name) != null) return@withContext null
        val id = dao.insertProfile(ProfileEntity(name = name, color = color))
        if (id <= 0) null else dao.profile(id)
    }

    suspend fun deleteProfile(id: Long) = withContext(io) { dao.deleteProfile(id) }

    suspend fun spaces(): List<SpaceEntity> = withContext(io) { dao.spaces() }

    suspend fun space(id: Long): SpaceEntity? = withContext(io) { dao.space(id) }

    suspend fun upsertSpace(space: SpaceEntity): SpaceEntity = withContext(io) {
        val existing = dao.spaceByOrigin(space.origin)
        if (existing != null) {
            val merged = existing.copy(
                name = space.name,
                startUrl = space.startUrl,
                iconUrl = space.iconUrl,
                themeColor = space.themeColor
            )
            dao.insertSpace(merged)
            merged
        } else {
            val id = dao.insertSpace(space)
            space.copy(id = id)
        }
    }

    suspend fun deleteSpace(id: Long) = withContext(io) { dao.deleteSpace(id) }

    suspend fun lastUrl(spaceId: Long, profileId: Long): String? = withContext(io) {
        dao.spaceProfile(spaceId, profileId)?.lastUrl
    }

    suspend fun saveLastUrl(spaceId: Long, profileId: Long, url: String) = withContext(io) {
        dao.upsertSpaceProfile(
            SpaceProfileEntity(
                spaceId = spaceId,
                profileId = profileId,
                lastUrl = url,
                lastVisitedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun recordVisit(spaceId: Long, profileId: Long, url: String, title: String?) = withContext(io) {
        dao.insertHistory(
            HistoryEntity(
                spaceId = spaceId,
                profileId = profileId,
                url = url,
                title = title
            )
        )
        dao.upsertSpaceProfile(
            SpaceProfileEntity(
                spaceId = spaceId,
                profileId = profileId,
                lastUrl = url,
                lastVisitedAt = System.currentTimeMillis()
            )
        )
        Unit
    }

    /** Riwayat satu profil, lintas situs, seperti browser biasa. */
    suspend fun history(profileId: Long, limit: Int = 300): List<HistoryEntity> =
        withContext(io) { dao.historyForProfile(profileId, limit) }

    suspend fun clearHistory(profileId: Long) = withContext(io) { dao.clearHistory(profileId) }

    suspend fun deleteHistory(id: Long) = withContext(io) { dao.deleteHistory(id) }
}
