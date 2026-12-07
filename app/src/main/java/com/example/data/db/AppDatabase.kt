package com.example.data.db

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val title: String,
    val projectType: String,
    val folderId: String? = null,
    val widthPx: Int,
    val heightPx: Int,
    val dpi: Int,
    val bgColorArgb: Long,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val isFavorite: Boolean = false,
    val isTrashed: Boolean = false,
    val trashedAt: Long? = null,
    val isEncrypted: Boolean = false,
    val passwordHint: String = "",
    val biometricEnabled: Boolean = false,
    val saltBase64: String = "",
    val bioWrappedKeyBase64: String = "",
    val bioWrappedIvBase64: String = "",
    val thumbPath: String = "",
    val blurredThumbPath: String = "",
    val dbdflPath: String = "",
    val hasDirtyRecovery: Boolean = false
)

@Entity(tableName = "custom_brushes")
data class CustomBrushEntity(
    @PrimaryKey val id: String,
    val name: String,
    val jsonPayload: String,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "color_palettes")
data class ColorPaletteEntity(
    @PrimaryKey val id: String,
    val name: String,
    val colorsJson: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders ORDER BY name ASC")
    fun observeAll(): Flow<List<FolderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(folder: FolderEntity)

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects WHERE isTrashed = 0 ORDER BY updatedAt DESC")
    fun observeActive(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE isTrashed = 1 ORDER BY trashedAt DESC")
    fun observeTrashed(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects")
    suspend fun getAllOnce(): List<ProjectEntity>

    @Query("SELECT * FROM projects WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(project: ProjectEntity)

    @Query("UPDATE projects SET folderId = NULL WHERE folderId = :folderId")
    suspend fun clearFolder(folderId: String)

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM projects WHERE isTrashed = 1 AND trashedAt IS NOT NULL AND trashedAt < :cutoffMs")
    suspend fun purgeExpiredTrash(cutoffMs: Long)
}

@Dao
interface BrushDao {
    @Query("SELECT * FROM custom_brushes ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<CustomBrushEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(brush: CustomBrushEntity)

    @Query("DELETE FROM custom_brushes WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface PaletteDao {
    @Query("SELECT * FROM color_palettes ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<ColorPaletteEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(palette: ColorPaletteEntity)

    @Query("DELETE FROM color_palettes WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Database(
    entities = [
        FolderEntity::class,
        ProjectEntity::class,
        CustomBrushEntity::class,
        ColorPaletteEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun folderDao(): FolderDao
    abstract fun projectDao(): ProjectDao
    abstract fun brushDao(): BrushDao
    abstract fun paletteDao(): PaletteDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: android.content.Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "dbdfl_design.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
