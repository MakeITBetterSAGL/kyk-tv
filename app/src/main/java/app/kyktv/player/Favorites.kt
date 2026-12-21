package app.kyktv.player

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(primaryKeys = ["account", "channel"])
internal data class Favorite(val account: String, val channel: Long)

@Dao
internal abstract class FavoriteDao {
    @Query("SELECT channel FROM Favorite WHERE account = :account")
    abstract fun observe(account: String): Flow<List<Long>>

    @Query("SELECT EXISTS(SELECT 1 FROM Favorite WHERE account = :account AND channel IN (:ids))")
    abstract suspend fun contains(account: String, ids: List<Long>): Boolean

    @Query("DELETE FROM Favorite WHERE account = :account AND channel IN (:ids)")
    abstract suspend fun remove(account: String, ids: List<Long>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insert(favorites: List<Favorite>)

    @Transaction
    open suspend fun toggle(account: String, ids: List<Long>) {
        if (contains(account, ids)) remove(account, ids)
        else insert(ids.map { Favorite(account, it) })
    }
}

@Entity(primaryKeys = ["account", "series"])
internal data class SeriesProgress(
    val account: String,
    val series: Long,
    val episode: Long,
    val position: Long,
    val watchedAt: Long
) {
    val finished: Boolean get() = position == COMPLETED_POSITION

    companion object { const val COMPLETED_POSITION = -1L }
}

@Dao
internal interface SeriesProgressDao {
    @Query("SELECT * FROM SeriesProgress WHERE account = :account ORDER BY watchedAt DESC")
    fun observe(account: String): Flow<List<SeriesProgress>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(progress: SeriesProgress)
}

@Entity(primaryKeys = ["account", "episode"])
internal data class OfflineEpisode(
    val account: String, val episode: Long, val series: Long, val seriesTitle: String,
    val category: String?, val title: String, val uri: String
)

@Dao
internal interface OfflineEpisodesDao {
    @Query("SELECT * FROM OfflineEpisode WHERE account = :account ORDER BY seriesTitle, episode")
    fun observe(account: String): Flow<List<OfflineEpisode>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(episode: OfflineEpisode)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun indexExisting(episode: OfflineEpisode)
    @Query("DELETE FROM OfflineEpisode WHERE account = :account AND episode = :id AND uri = :uri")
    suspend fun delete(account: String, id: Long, uri: String)
}

@Entity(primaryKeys = ["account", "id"])
internal data class OfflineMovie(val account: String, val id: Long, val uri: String)

@Dao
internal interface OfflineMoviesDao {
    @Query("SELECT * FROM OfflineMovie WHERE account = :account AND id = :id")
    fun observe(account: String, id: Long): Flow<OfflineMovie?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(movie: OfflineMovie)

    @Query("DELETE FROM OfflineMovie WHERE account = :account AND id = :id AND uri = :uri")
    suspend fun delete(account: String, id: Long, uri: String)
}

@Database(entities = [Favorite::class, LiveSnapshot::class, SeriesProgress::class, OfflineEpisode::class, OfflineMovie::class], version = 5, exportSchema = false)
internal abstract class FavoritesDatabase : RoomDatabase() {
    abstract fun favorites(): FavoriteDao
    abstract fun liveCache(): LiveSnapshotDao
    abstract fun seriesProgress(): SeriesProgressDao
    abstract fun offlineEpisodes(): OfflineEpisodesDao
    abstract fun offlineMovies(): OfflineMoviesDao

    companion object {
        @Volatile private var instance: FavoritesDatabase? = null
        private val addLiveCache = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `LiveSnapshot` (`account` TEXT NOT NULL, `part` INTEGER NOT NULL, `sealedCatalog` TEXT NOT NULL, PRIMARY KEY(`account`, `part`))")
            }
        }

        private val addSeriesProgress = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS SeriesProgress (account TEXT NOT NULL, series INTEGER NOT NULL, episode INTEGER NOT NULL, position INTEGER NOT NULL, watchedAt INTEGER NOT NULL, PRIMARY KEY(account, series))")
            }
        }

        private val addOfflineEpisodes = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS OfflineEpisode (account TEXT NOT NULL, episode INTEGER NOT NULL, series INTEGER NOT NULL, seriesTitle TEXT NOT NULL, category TEXT, title TEXT NOT NULL, uri TEXT NOT NULL, PRIMARY KEY(account, episode))")
            }
        }

        private val addOfflineMovies = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS OfflineMovie (account TEXT NOT NULL, id INTEGER NOT NULL, uri TEXT NOT NULL, PRIMARY KEY(account, id))")
            }
        }

        fun get(context: Context): FavoritesDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext, FavoritesDatabase::class.java, "favorites.db"
            ).addMigrations(addLiveCache, addSeriesProgress, addOfflineEpisodes, addOfflineMovies).build().also { instance = it }
        }
    }
}
