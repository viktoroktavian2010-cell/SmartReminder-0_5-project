package ua.smartreminder
import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity data class Task(
  @PrimaryKey(autoGenerate = true) val id: Int = 0,
  val title: String, val category: Int, val dueAt: Long,
  val priority: Int = 0, val note: String = "",
  val nag: Int = 30,      // минуты, 0 = без повторных сигналов
  val repeat: Int = 0,    // 0 нет, 1 день, 2 неделя, 3 месяц
  val nextAlarm: Long = dueAt, val done: Boolean = false,
  val doneAt: Long = 0, val createdAt: Long = System.currentTimeMillis(),
  val anchor: Long = dueAt, val seriesAt: Long = dueAt,
  val lead: Int = 0    // за сколько дней напомнить
)
@Dao interface TaskDao {
  @Query("SELECT * FROM Task ORDER BY done, dueAt") fun observe(): Flow<List<Task>>
  @Query("SELECT * FROM Task") suspend fun all(): List<Task>
  @Query("SELECT * FROM Task WHERE done = 0") suspend fun active(): List<Task>
  @Query("SELECT * FROM Task WHERE id = :id") suspend fun get(id: Int): Task?
  @Upsert suspend fun save(t: Task): Long
  @Delete suspend fun delete(t: Task)
}
@Database(entities = [Task::class], version = 3, exportSchema = false)
abstract class Db : RoomDatabase() {
  abstract fun dao(): TaskDao
  companion object {
    @Volatile private var i: Db? = null
    fun dao(c: Context) = get(c).dao()
    fun get(c: Context): Db = i ?: synchronized(this) {
      i ?: Room.databaseBuilder(c.applicationContext, Db::class.java, "tasks.db").addMigrations(migration, m3).build().also { i = it }
    }
    private val m3 = object : Migration(2, 3) {
      override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("ALTER TABLE Task ADD COLUMN lead INTEGER NOT NULL DEFAULT 0")
    }
    private val migration = object : Migration(1, 2) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Task ADD COLUMN anchor INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE Task ADD COLUMN seriesAt INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE Task SET anchor = dueAt, seriesAt = dueAt")
      }
    }
  }
}
val categories = listOf("📞 Звонки", "🛒 Покупки", "📅 Встречи", "👛 Платежи", "🏠 Дом и дела", "📋 Разное")
