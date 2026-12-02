package dev.tuimpv.tuimpv.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import dev.tuimpv.tuimpv.database.converters.NetworkProtocolConverter
import dev.tuimpv.tuimpv.database.dao.NetworkConnectionDao
import dev.tuimpv.tuimpv.database.dao.PlaybackStateDao
import dev.tuimpv.tuimpv.database.dao.PlaylistDao
import dev.tuimpv.tuimpv.database.dao.RecentlyPlayedDao
import dev.tuimpv.tuimpv.database.dao.VideoMetadataDao
import dev.tuimpv.tuimpv.database.entities.PlaybackStateEntity
import dev.tuimpv.tuimpv.database.entities.PlaylistEntity
import dev.tuimpv.tuimpv.database.entities.PlaylistItemEntity
import dev.tuimpv.tuimpv.database.entities.RecentlyPlayedEntity
import dev.tuimpv.tuimpv.database.entities.VideoMetadataEntity
import dev.tuimpv.tuimpv.domain.network.NetworkConnection

@Database(
  entities = [
    PlaybackStateEntity::class,
    RecentlyPlayedEntity::class,
    VideoMetadataEntity::class,
    NetworkConnection::class,
    PlaylistEntity::class,
    PlaylistItemEntity::class,
  ],
  version = 8,
  exportSchema = true,
)
@TypeConverters(NetworkProtocolConverter::class)
abstract class TuiMpvDatabase : RoomDatabase() {
  abstract fun videoDataDao(): PlaybackStateDao

  abstract fun recentlyPlayedDao(): RecentlyPlayedDao

  abstract fun videoMetadataDao(): VideoMetadataDao

  abstract fun networkConnectionDao(): NetworkConnectionDao

  abstract fun playlistDao(): PlaylistDao
}
