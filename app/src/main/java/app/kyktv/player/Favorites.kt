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

@Database(entities = [Favorite::class, LiveSnapshot::class], version = 2, exportSchema = false)
internal abstract class FavoritesDatabase : RoomDatabase() {
    abstract fun favorites(): FavoriteDao
    abstract fun liveCache(): LiveSnapshotDao

    companion object {
        @Volatile private var instance: FavoritesDatabase? = null
        private val addLiveCache = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `LiveSnapshot` (`account` TEXT NOT NULL, `part` INTEGER NOT NULL, `sealedCatalog` TEXT NOT NULL, PRIMARY KEY(`account`, `part`))")
            }
        }

        fun get(context: Context): FavoritesDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext, FavoritesDatabase::class.java, "favorites.db"
            ).addMigrations(addLiveCache).build().also { instance = it }
        }
    }
}
