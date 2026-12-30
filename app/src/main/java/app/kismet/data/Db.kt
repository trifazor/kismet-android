package app.kismet.data

import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import app.kismet.core.Entry
import app.kismet.core.Item
import app.kismet.core.Project
import app.kismet.core.Step
import kotlinx.coroutines.flow.Flow

@Dao
interface ItemDao {
    @Transaction @Query("SELECT * FROM items") fun watch(): Flow<List<Entry>>
    @Transaction @Query("SELECT * FROM items") suspend fun all(): List<Entry>
    @Transaction @Query("SELECT * FROM items WHERE id = :id") suspend fun get(id: Long): Entry?
    @Insert suspend fun insert(item: Item): Long
    @Upsert suspend fun upsert(item: Item)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertSteps(steps: List<Step>)
    @Query("DELETE FROM steps WHERE itemId = :itemId") suspend fun clearSteps(itemId: Long)
    @Query("DELETE FROM items WHERE id = :id") suspend fun delete(id: Long)
    @Query("SELECT * FROM projects") fun watchProjects(): Flow<List<Project>>
    @Query("SELECT * FROM projects") suspend fun projects(): List<Project>
    @Insert suspend fun insertProject(project: Project): Long
    @Upsert suspend fun upsertProject(project: Project)
    @Query("DELETE FROM projects WHERE id = :id") suspend fun deleteProject(id: Long)
}

@Database(entities = [Item::class, Step::class, Project::class], version = 2, autoMigrations = [AutoMigration(1, 2)])
abstract class Db : RoomDatabase() {
    abstract fun items(): ItemDao
}
