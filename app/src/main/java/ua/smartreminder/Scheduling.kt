package ua.smartreminder
import android.app.*
import android.content.*
import androidx.room.withTransaction
import java.time.ZoneId
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*

fun pending(c: Context, t: Task, action: String): PendingIntent = PendingIntent.getBroadcast(
  c, t.id, Intent(c, AlarmReceiver::class.java).setAction(action).putExtra("id", t.id).putExtra("series", t.seriesAt),
  PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

/** Все изменения идут по очереди и читают свежую запись из базы. */
object Reminders {
  private val lock = Mutex()
  private fun schedule(c: Context, t: Task) {
    val am = c.getSystemService(AlarmManager::class.java)
    val p = pending(c, t, "fire")
    am.cancel(p)
    if (t.done || t.nextAlarm == 0L) return
    val at = maxOf(t.nextAlarm, System.currentTimeMillis() + 1000)
    if (android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms())
      am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
    else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
  }
  private fun soft(c: Context) = c.getSharedPreferences("soft", Context.MODE_PRIVATE)
  private fun reset(c: Context, id: Int) = soft(c).edit().remove("n$id").apply()
  private fun clear(c: Context, id: Int) = c.getSystemService(NotificationManager::class.java).cancel(id)
  private suspend fun put(c: Context, t: Task) {
    val id = Db.dao(c).save(t).toInt().let { if (t.id == 0) it else t.id }
    schedule(c, t.copy(id = id))
  }
  private suspend fun change(c: Context, id: Int, block: suspend (Task) -> Unit) =
    lock.withLock { Db.dao(c).get(id)?.let { block(it) }; Unit }

  suspend fun add(c: Context, t: Task) = lock.withLock { reset(c, t.id); put(c, t) }
  /** Ручное изменение. Без смены времени расписание берётся из свежей записи в базе. */
  suspend fun edit(c: Context, t: Task, moved: Boolean) = change(c, t.id) { old ->
    if (old.done) return@change
    if (moved) { reset(c, t.id); clear(c, t.id); put(c, t) }
    else put(c, old.copy(title = t.title, category = t.category, priority = t.priority, note = t.note))
  }
  /** Реакция на сигнал: мягкие повторы отменяются, задача остаётся невыполненной. */
  suspend fun stop(c: Context, id: Int) = change(c, id) { t ->
    clear(c, id)
    if (soft(c).contains("n$id")) { reset(c, id); put(c, t.copy(nextAlarm = 0)) }
  }
  /** Добавляет задачи из копии, не трогая имеющиеся. Повторный импорт того же файла не создаёт дублей. */
  suspend fun import(c: Context, tasks: List<Task>): Int = lock.withLock {
    val now = System.currentTimeMillis()
    fun key(t: Task) = listOf(t.createdAt, t.title, t.seriesAt, t.done)
    val added = Db.get(c).withTransaction {
      val known = Db.dao(c).all().map(::key).toMutableSet()
      // прошедшие сигналы выключаем, чтобы после импорта они не зазвучали все сразу
      tasks.filter { known.add(key(it)) }.map { t ->
        val task = t.copy(id = 0, nextAlarm = if (t.nextAlarm > now) t.nextAlarm else 0)
        task.copy(id = Db.dao(c).save(task).toInt())
      }
    }
    added.forEach { schedule(c, it) }
    added.size
  }
  suspend fun restoreAll(c: Context) = lock.withLock { Db.dao(c).active().forEach { schedule(c, it) }; Adaptive.plan(c) }

  suspend fun done(c: Context, id: Int, series: Long) = change(c, id) { t ->
    if (t.done || t.seriesAt != series) return@change   // повторное нажатие
    Adaptive.log(c, "done")
    val now = System.currentTimeMillis()
    reset(c, id); clear(c, id)
    if (t.repeat == 0) put(c, t.copy(done = true, doneAt = now, nextAlarm = 0))
    else {
      val next = nextOccurrence(t.anchor, maxOf(t.seriesAt, now), t.repeat, ZoneId.systemDefault())
      Db.get(c).withTransaction {
        Db.dao(c).save(t.copy(id = 0, repeat = 0, done = true, doneAt = now, nextAlarm = 0))
        Db.dao(c).save(t.copy(dueAt = next, seriesAt = next, nextAlarm = next))
      }
      schedule(c, t.copy(dueAt = next, seriesAt = next, nextAlarm = next))
    }
  }
  /** Переносит только текущее срабатывание: anchor и seriesAt не меняются. */
  suspend fun snooze(c: Context, id: Int, to: Long) = change(c, id) { t ->
    if (!t.done) { Adaptive.log(c, "snooze"); reset(c, id); clear(c, id); put(c, t.copy(dueAt = to, nextAlarm = alarmFor(to, t.lead, System.currentTimeMillis()))) }
  }
  /** «Через 30 мин» из уведомления: дата события не меняется. */
  suspend fun later(c: Context, id: Int) = change(c, id) { t ->
    if (!t.done) {
      val to = System.currentTimeMillis() + 30 * 60_000
      Adaptive.log(c, "later")
      reset(c, id); clear(c, id); put(c, t.copy(dueAt = if (t.lead > 0) t.dueAt else to, nextAlarm = to))
    }
  }
  suspend fun restore(c: Context, id: Int) = change(c, id) { t ->
    if (t.done) put(c, t.copy(done = false, doneAt = 0, nextAlarm = if (t.dueAt > System.currentTimeMillis()) alarmFor(t.dueAt, t.lead, System.currentTimeMillis()) else 0))
  }
  suspend fun delete(c: Context, id: Int) = change(c, id) { t ->
    reset(c, id); clear(c, id); schedule(c, t.copy(done = true)); Db.dao(c).delete(t)
  }
  suspend fun fire(c: Context, id: Int, show: (Task, Int) -> Unit) = change(c, id) { t ->
    val now = System.currentTimeMillis()
    if (!t.done && isDue(t.nextAlarm, now)) {
      val n = soft(c).getInt("n$id", 0)
      show(t, n)
      val next = softNext(now, n)
      if (next == 0L) reset(c, id) else soft(c).edit().putInt("n$id", n + 1).apply()
      put(c, t.copy(nextAlarm = next))
    }
  }
}
fun BroadcastReceiver.async(block: suspend () -> Unit) {
  val r = goAsync()
  CoroutineScope(Dispatchers.IO).launch { try { block() } finally { r.finish() } }
}
class SystemReceiver : BroadcastReceiver() {
  override fun onReceive(c: Context, i: Intent) = async { Reminders.restoreAll(c) }
}
