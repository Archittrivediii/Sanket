package org.sanket.app.relay

import android.content.Context
import android.util.Log
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import org.sanket.core.mesh.FrameStore
import org.sanket.core.mesh.StoredFrame

/**
 * One message piece, exactly as it is repeated. Incidents, places and replies are all worked out
 * from these rows, so there is no second copy to fall out of step. Rows are never deleted.
 *
 * @property receivedAt this phone's time of day when it was first saved, in milliseconds
 * @property repeatedAt for this phone's own messages, when another phone was first heard repeating it
 */
@Entity(tableName = "frame")
class FrameRow(
    @PrimaryKey val key: String,
    val bytes: ByteArray,
    val own: Boolean,
    val receivedAt: Long,
    val repeatedAt: Long? = null,
)

@Dao
interface FrameDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(row: FrameRow): Long

    @Query("UPDATE frame SET bytes = :bytes WHERE `key` = :key")
    suspend fun update(key: String, bytes: ByteArray)

    @Query("UPDATE frame SET repeatedAt = :at WHERE `key` = :key AND repeatedAt IS NULL")
    suspend fun markRepeated(key: String, at: Long)

    @Query("SELECT * FROM frame WHERE receivedAt > :after ORDER BY receivedAt")
    suspend fun since(after: Long): List<FrameRow>

    @Query("SELECT * FROM frame ORDER BY receivedAt DESC")
    fun all(): Flow<List<FrameRow>>
}

@Database(entities = [FrameRow::class], version = 1, exportSchema = false)
abstract class SanketDatabase : RoomDatabase() {
    abstract fun frames(): FrameDao

    companion object {
        const val NAME = "sanket.db"

        fun open(context: Context) = Room.databaseBuilder(context, SanketDatabase::class.java, NAME).build()
    }
}

/** A full or broken disk must not stop an SOS, so failures are logged and relaying goes on from memory. */
class RoomFrameStore(private val dao: FrameDao) : FrameStore {
    override suspend fun save(key: String, bytes: ByteArray, own: Boolean) = attempt("save", Unit) {
        val isSaved = dao.insert(FrameRow(key, bytes, own, System.currentTimeMillis())) == -1L
        if (isSaved) dao.update(key, bytes)
    }

    override suspend fun load(withinMs: Long): List<StoredFrame> = attempt("load", emptyList()) {
        val now = System.currentTimeMillis()
        dao.since(now - withinMs).map { StoredFrame(it.bytes, it.own, now - it.receivedAt) }
    }

    suspend fun markRepeated(key: String) = attempt("mark", Unit) {
        dao.markRepeated(key, System.currentTimeMillis())
    }

    private inline fun <T> attempt(action: String, fallback: T, block: () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e("Sanket", "Could not $action messages", e)
        fallback
    }
}
