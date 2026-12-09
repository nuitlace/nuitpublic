package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface LensCleanDao {
    @Query("SELECT * FROM trained_profiles ORDER BY createdAtMillis DESC")
    fun observeProfiles(): Flow<List<TrainedProfileEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProfile(profile: TrainedProfileEntity): Long

    @Update
    suspend fun updateProfile(profile: TrainedProfileEntity)

    @Delete
    suspend fun deleteProfile(profile: TrainedProfileEntity)

    @Query("SELECT * FROM scan_records ORDER BY timestampMillis DESC LIMIT 20")
    fun observeScanRecords(): Flow<List<ScanRecordEntity>>

    @Insert
    suspend fun insertScanRecord(record: ScanRecordEntity)
}

@Database(
    entities = [TrainedProfileEntity::class, ScanRecordEntity::class],
    version = 1,
    exportSchema = false
)
abstract class LensCleanDatabase : RoomDatabase() {
    abstract fun dao(): LensCleanDao

    companion object {
        @Volatile
        private var INSTANCE: LensCleanDatabase? = null

        fun getInstance(context: Context): LensCleanDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LensCleanDatabase::class.java,
                    "lensclean_db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
