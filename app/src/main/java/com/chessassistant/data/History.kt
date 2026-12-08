package com.chessassistant.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "analyses")
data class AnalysisRecord(
    @PrimaryKey val fen: String,
    val depth: Int,
    val scoreCp: Int?,
    val mate: Int?,
    val san: String,
    val createdAt: Long,
)

@Dao
abstract class HistoryDao {
    @Query("SELECT * FROM analyses ORDER BY createdAt DESC")
    abstract fun observe(): Flow<List<AnalysisRecord>>

    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    abstract suspend fun insert(record: AnalysisRecord)

    @Query("DELETE FROM analyses WHERE fen NOT IN (SELECT fen FROM analyses ORDER BY createdAt DESC LIMIT 200)")
    abstract suspend fun trim()

    @Transaction
    open suspend fun save(record: AnalysisRecord) {
        insert(record)
        trim()
    }

    @Query("DELETE FROM analyses")
    abstract suspend fun clear()
}

@Database(entities = [AnalysisRecord::class], version = 1, exportSchema = false)
abstract class HistoryDatabase : RoomDatabase() {
    abstract fun history(): HistoryDao

    companion object {
        @Volatile private var instance: HistoryDatabase? = null

        fun get(context: Context): HistoryDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext, HistoryDatabase::class.java, "chess-history",
            ).build().also { instance = it }
        }
    }
}
