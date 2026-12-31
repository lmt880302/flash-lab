package com.lo.flashlab.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase

@Dao
interface ProjectDao {
    @Insert
    suspend fun insert(project: ProjectEntity): Long

    @Query("SELECT * FROM projects ORDER BY updatedAt DESC")
    suspend fun listAll(): List<ProjectEntity>

    @Query("SELECT * FROM projects WHERE id = :id")
    suspend fun getById(id: Long): ProjectEntity?

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface PresetDao {
    @Insert
    suspend fun insert(preset: PresetEntity): Long

    @Query("SELECT * FROM presets ORDER BY updatedAt DESC")
    suspend fun listAll(): List<PresetEntity>

    @Query("DELETE FROM presets WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Database(
    entities = [ProjectEntity::class, PresetEntity::class],
    version = 1,
    exportSchema = false
)
abstract class FlashLabDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun presetDao(): PresetDao

    companion object {
        @Volatile
        private var instance: FlashLabDatabase? = null

        fun getInstance(context: Context): FlashLabDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    FlashLabDatabase::class.java,
                    "flashlab.db"
                ).build().also { instance = it }
            }
    }
}
