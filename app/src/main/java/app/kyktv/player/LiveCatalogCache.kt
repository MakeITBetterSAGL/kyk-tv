package app.kyktv.player

import android.content.Context
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Entity(primaryKeys = ["account", "part"])
internal data class LiveSnapshot(val account: String, val part: Int, val sealedCatalog: String)

@Dao
internal abstract class LiveSnapshotDao {
    @Query("SELECT * FROM LiveSnapshot WHERE account = :account ORDER BY part")
    abstract suspend fun find(account: String): List<LiveSnapshot>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insert(snapshots: List<LiveSnapshot>)

    @Query("DELETE FROM LiveSnapshot WHERE account = :account")
    abstract suspend fun remove(account: String)

    @Transaction
    open suspend fun save(account: String, content: String) {
        remove(account)
        // Keep individual SQLite rows small enough for older devices' CursorWindow.
        insert(content.chunked(128 * 1024).mapIndexed { index, chunk -> LiveSnapshot(account, index, chunk) })
    }
}

internal class LiveCatalogCache(private val context: Context) {
    private val credentials = CredentialStore(context)
    private val dao by lazy { FavoritesDatabase.get(context).liveCache() }
    private val gson = Gson()

    suspend fun load(account: Account): Catalog? = withContext(Dispatchers.IO) {
        val key = LibraryPreferences(context, account).accountKey
        val snapshot = dao.find(key)
        if (snapshot.isEmpty()) return@withContext null
        val payload = gson.fromJson(
            credentials.open(snapshot.joinToString("") { it.sealedCatalog }, "live/$key"), Payload::class.java
        )
        Catalog(payload.categories, payload.channels)
    }

    suspend fun save(account: Account, catalog: Catalog) = withContext(Dispatchers.IO) {
        val key = LibraryPreferences(context, account).accountKey
        val data = gson.toJson(Payload(catalog.categories, catalog.channels))
        dao.save(key, credentials.seal(data, "live/$key"))
    }

    suspend fun clear(account: Account) = withContext(Dispatchers.IO) {
        dao.remove(LibraryPreferences(context, account).accountKey)
    }

    private data class Payload(val categories: List<Category>, val channels: List<Channel>)
}
