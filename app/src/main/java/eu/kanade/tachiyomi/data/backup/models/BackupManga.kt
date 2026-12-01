package eu.kanade.tachiyomi.data.backup.models

import eu.kanade.tachiyomi.source.model.UpdateStrategy
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import mihon.core.common.extensions.JsonObjectEmptyBytes
import mihon.core.common.extensions.toJsonObject
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUserEdits

@Suppress("DEPRECATION")
@Serializable
class BackupManga(
    // in 1.x some of these values have different names
    @ProtoNumber(1) var source: Long,
    // url is called key in 1.x
    @ProtoNumber(2) var url: String,
    @ProtoNumber(3) var title: String = "",
    @ProtoNumber(4) var artist: String? = null,
    @ProtoNumber(5) var author: String? = null,
    @ProtoNumber(6) var description: String? = null,
    @ProtoNumber(7) var genre: List<String> = emptyList(),
    @ProtoNumber(8) var status: Int = 0,
    // thumbnailUrl is called cover in 1.x
    @ProtoNumber(9) var thumbnailUrl: String? = null,
    // @ProtoNumber(10) val customCover: String = "", 1.x value, not used in 0.x
    // @ProtoNumber(11) val lastUpdate: Long = 0, 1.x value, not used in 0.x
    // @ProtoNumber(12) val lastInit: Long = 0, 1.x value, not used in 0.x
    @ProtoNumber(13) var dateAdded: Long = 0,
    @ProtoNumber(14) var viewer: Int = 0, // Replaced by viewer_flags
    // @ProtoNumber(15) val flags: Int = 0, 1.x value, not used in 0.x
    @ProtoNumber(16) var chapters: List<BackupChapter> = emptyList(),
    @ProtoNumber(17) var categories: List<Long> = emptyList(),
    @ProtoNumber(18) var tracking: List<BackupTracking> = emptyList(),
    // Bump by 100 for values that are not saved/implemented in 1.x but are used in 0.x
    @ProtoNumber(100) var favorite: Boolean = true,
    @ProtoNumber(101) var chapterFlags: Int = 0,
    // @ProtoNumber(102) var brokenHistory, legacy history model with non-compliant proto number
    @ProtoNumber(103) var viewer_flags: Int? = null,
    @ProtoNumber(104) var history: List<BackupHistory> = emptyList(),
    @ProtoNumber(105) var updateStrategy: UpdateStrategy = UpdateStrategy.ALWAYS_UPDATE,
    // @ProtoNumber(106) var lastModifiedAt: Long, artifact of the abandoned sync attempt
    @ProtoNumber(107) var favoriteModifiedAt: Long? = null,
    // Mihon values start here
    @ProtoNumber(108) var excludedScanlators: List<String> = emptyList(),
    // @ProtoNumber(109) var version: Long, artifact of the abandoned sync attempt
    @ProtoNumber(110) var notes: String = "",
    @ProtoNumber(111) var initialized: Boolean = false,
    @ProtoNumber(112) var memo: ByteArray = JsonObjectEmptyBytes,
    // The reader's own metadata layer; absent in backups from before it existed
    @ProtoNumber(113) var userTitle: String? = null,
    @ProtoNumber(114) var userAuthor: String? = null,
    @ProtoNumber(115) var userArtist: String? = null,
    @ProtoNumber(116) var userDescription: String? = null,
    @ProtoNumber(117) var userGenre: List<String> = emptyList(),
    @ProtoNumber(118) var userStatus: Int? = null,
    @ProtoNumber(119) var userDismissedSuggestions: String = "",
) {
    fun getMangaImpl(): Manga {
        val edits = MangaUserEdits(
            title = this@BackupManga.userTitle,
            author = this@BackupManga.userAuthor,
            artist = this@BackupManga.userArtist,
            description = this@BackupManga.userDescription,
            genre = this@BackupManga.userGenre.takeIf { it.isNotEmpty() },
            status = this@BackupManga.userStatus?.toLong(),
            dismissedSuggestions = this@BackupManga.userDismissedSuggestions,
        )
        return Manga.create().copy(
            url = this@BackupManga.url,
            title = edits.title ?: this@BackupManga.title,
            artist = edits.artist ?: this@BackupManga.artist,
            author = edits.author ?: this@BackupManga.author,
            description = edits.description ?: this@BackupManga.description,
            genre = edits.genre ?: this@BackupManga.genre,
            status = edits.status ?: this@BackupManga.status.toLong(),
            remoteTitle = this@BackupManga.title,
            remoteArtist = this@BackupManga.artist,
            remoteAuthor = this@BackupManga.author,
            remoteDescription = this@BackupManga.description,
            remoteGenre = this@BackupManga.genre,
            remoteStatus = this@BackupManga.status.toLong(),
            userEdits = edits,
            thumbnailUrl = this@BackupManga.thumbnailUrl,
            source = this@BackupManga.source,
            // For libraries older than dateAdded, the favorite timestamp is the only record of when
            // an entry was added. It was written by a trigger in seconds, unlike dateAdded.
            favoriteAt = if (this@BackupManga.favorite) {
                this@BackupManga.dateAdded.takeIf { it != 0L }
                    ?: this@BackupManga.favoriteModifiedAt?.times(1000)
                    ?: 0L
            } else {
                null
            },
            viewerFlags = (this@BackupManga.viewer_flags ?: this@BackupManga.viewer).toLong(),
            chapterFlags = this@BackupManga.chapterFlags.toLong(),
            updateStrategy = this@BackupManga.updateStrategy,
            notes = this@BackupManga.notes,
            initialized = this@BackupManga.initialized,
            memo = this@BackupManga.memo.toJsonObject(),
        )
    }
}
