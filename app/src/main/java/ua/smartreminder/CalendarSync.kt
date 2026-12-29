package ua.smartreminder

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private val syncLock = Mutex()
private val access = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
private fun granted(c: Context) = access.all { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

private fun calendarId(c: Context): Long? = c.contentResolver.query(Calendars.CONTENT_URI, arrayOf(Calendars._ID),
  "${Calendars.CALENDAR_ACCESS_LEVEL} >= ${Calendars.CAL_ACCESS_CONTRIBUTOR} AND ${Calendars.VISIBLE} = 1", null,
  "${Calendars.IS_PRIMARY} DESC")?.use { if (it.moveToFirst()) it.getLong(0) else null }

class Cal(val id: Long, val name: String, val account: String, val writable: Boolean)

private fun calendars(c: Context): List<Cal> = c.contentResolver.query(Calendars.CONTENT_URI,
  arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME, Calendars.CALENDAR_ACCESS_LEVEL), null, null, null)?.use {
  buildList { while (it.moveToNext()) add(Cal(it.getLong(0), it.getString(1) ?: "?", it.getString(2) ?: "", it.getInt(3) >= Calendars.CAL_ACCESS_CONTRIBUTOR)) }
} ?: emptyList()

private fun writeId(c: Context) = prefs(c).getLong("writeCal", -1).let { if (it >= 0) it else calendarId(c) }
private fun readIds(c: Context, write: Long) = prefs(c).getStringSet("readCals", null) ?: setOf(write.toString())

private var status by mutableStateOf("")

private fun values(t: Task) = ContentValues().apply {
  put(Events.TITLE, t.title); put(Events.DTSTART, seriesStart(t))
  if (t.repeat == 0) { put(Events.DTEND, t.dueAt + 1_800_000); putNull(Events.RRULE); putNull(Events.DURATION) }
  else { putNull(Events.DTEND); put(Events.DURATION, "PT30M"); put(Events.RRULE, "FREQ=" + FREQ[t.repeat - 1]) }
  put(Events.DESCRIPTION, t.note.lines().filterNot { it.startsWith(PLACE) }.joinToString("\n"))
  put(Events.EVENT_LOCATION, t.note.lines().firstOrNull { it.startsWith(PLACE) }?.removePrefix(PLACE) ?: "")
}

private val FREQ = listOf("DAILY", "WEEKLY", "MONTHLY")
private fun seriesStart(t: Task) = if (t.repeat == 0) t.dueAt else t.anchor

/** 0 без повтора, 1..3 простой повтор, null если правило сложнее, чем умеет приложение. */
private fun repeatOf(rule: String?): Int? {
  if (rule.isNullOrBlank()) return 0
  val p = rule.removePrefix("RRULE:").split(";").filter { "=" in it }.associate { it.substringBefore("=") to it.substringAfter("=") }
  val kind = FREQ.indexOf(p["FREQ"]) + 1
  val extra = p.keys - setOf("FREQ", "INTERVAL", "WKST") - (if (kind == 2) setOf("BYDAY") else if (kind == 3) setOf("BYMONTHDAY") else emptySet())
  val single = "," !in (p["BYDAY"] ?: "") + (p["BYMONTHDAY"] ?: "") && p["BYMONTHDAY"]?.startsWith("-") != true
  return if (kind > 0 && extra.isEmpty() && single && (p["INTERVAL"] ?: "1") == "1") kind else null
}

private fun upcoming(start: Long, repeat: Int, now: Long) =
  if (repeat > 0 && start <= now) nextOccurrence(start, now, repeat, java.time.ZoneId.systemDefault()) else start

private class Conflict(val task: Task, val eventId: Long, val ev: Ev, val repeat: Int)
private var conflicts by mutableStateOf(listOf<Conflict>())

private fun link(map: android.content.SharedPreferences, id: Int, event: Long, start: Long, title: String, text: String, repeat: Int, calendar: Long) =
  map.edit().putString("t$id", "$event|$start|$title").putString("n$id", text).putInt("p$id", repeat).putLong("c$id", calendar).apply()

/** Место хранится в заметке отдельной строкой. */
private const val PLACE = "📍 "
private fun note(description: String?, place: String?) =
  listOfNotNull(description?.takeIf { it.isNotBlank() }, place?.takeIf { it.isNotBlank() }?.let { PLACE + it }).joinToString("\n")

private class Ev(val start: Long, val title: String, val note: String, val calendar: Long, val deleted: Boolean, val rule: String?)

private fun event(c: Context, id: Long): Ev? {
  val cursor = c.contentResolver.query(ContentUris.withAppendedId(Events.CONTENT_URI, id),
    arrayOf(Events.DTSTART, Events.TITLE, Events.DESCRIPTION, Events.EVENT_LOCATION, Events.CALENDAR_ID, Events.DELETED, Events.RRULE), null, null, null)
    ?: error("calendar unavailable") // сбой чтения не считается удалением
  return cursor.use { if (it.moveToFirst()) Ev(it.getLong(0), it.getString(1) ?: "", note(it.getString(2), it.getString(3)), it.getLong(4), it.getInt(5) != 0, it.getString(6)) else null }
}

/** Двусторонний обмен: новое и изменённое. Удаления намеренно не переносятся. */
suspend fun syncCalendar(c: Context): String {
  status = tr("Идёт обмен…")
  val result = exchange(c)
  val time = java.text.SimpleDateFormat("d MMM, HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
  status = "$time · $result"
  prefs(c).edit().putString("syncStatus", status).apply()
  return result
}

private suspend fun exchange(c: Context): String = withContext(Dispatchers.IO) {
  syncLock.withLock {
    if (!granted(c)) return@withLock tr("Нет доступа к календарю")
    try {
      val cal = writeId(c) ?: return@withLock tr("Не найден календарь для записи")
      val map = c.getSharedPreferences("sync", Context.MODE_PRIVATE)
      val now = System.currentTimeMillis()
      var sent = 0; var got = 0; var removed = 0
      fun forget(id: Int) = map.edit().remove("t$id").remove("n$id").remove("p$id").remove("c$id").apply()
      var complex = 0
      val found = mutableListOf<Conflict>()
      val existing = calendars(c).map { it.id }.toSet()
      val vanished = mutableListOf<Int>()

      // связанные пары: изменения и удаления
      for (key in map.all.keys.filter { it.startsWith("t") }) {
        val taskId = key.drop(1).toInt()
        val saved = map.getString(key, null)?.split("|", limit = 3) ?: continue
        val eventId = saved[0].toLong()
        val uri = ContentUris.withAppendedId(Events.CONTENT_URI, eventId)
        val t = Db.dao(c).get(taskId)
        val ev = event(c, eventId)
        if (t == null) { // удалено в приложении
          if (ev != null && !ev.deleted) {
            if (!ev.rule.isNullOrBlank()) { // серию завершаем с этого момента, прошлое остаётся
              val until = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(java.time.ZoneOffset.UTC).format(java.time.Instant.ofEpochMilli(now))
              val end = ContentValues().apply { put(Events.RRULE, ev.rule.split(";").filterNot { it.startsWith("UNTIL") || it.startsWith("COUNT") }.joinToString(";") + ";UNTIL=" + until) }
              c.contentResolver.update(uri, end, null, null); removed++
            } else if (ev.start > now) { c.contentResolver.delete(uri, null, null); removed++ }
          }
          forget(taskId); continue
        }
        if (t.done) continue
        if (ev == null || ev.deleted) {
          if (map.getLong("c$taskId", -1) in existing) vanished += taskId
          continue
        }
        val repeat = repeatOf(ev.rule)
        if (repeat == null) { complex++; continue }
        val savedStart = saved[1].toLong()
        val savedRepeat = map.getInt("p$taskId", t.repeat)
        val base = map.getString("n$taskId", null) ?: if (ev.note.isBlank()) "" else t.note
        val inCalendar = ev.start != savedStart || ev.title != saved[2] || ev.note != base || repeat != savedRepeat
        val inApp = seriesStart(t) != savedStart || t.title != saved[2] || t.note != base || t.repeat != savedRepeat
        val differ = ev.start != seriesStart(t) || ev.title != t.title || ev.note != t.note || repeat != t.repeat
        if (inCalendar && inApp && differ) { found += Conflict(t, eventId, ev, repeat); continue }
        var task: Task = t
        if (inCalendar && differ) {
          task = t.copy(title = ev.title, note = ev.note, repeat = repeat)
          if (ev.start != seriesStart(t) || repeat != t.repeat) {
            val due = upcoming(ev.start, repeat, now)
            task = task.copy(dueAt = due, anchor = ev.start, seriesAt = due, nextAlarm = if (due > now) alarmFor(due, t.lead, now) else 0L)
          }
          Reminders.add(c, task); got++
        } else if (inApp && differ) { c.contentResolver.update(uri, values(t), null, null); sent++ }
        link(map, taskId, eventId, seriesStart(task), task.title, task.note, task.repeat, ev.calendar)
      }
      conflicts = found
      // защита: если пропало сразу много, это похоже на сбой аккаунта
      val suspicious = vanished.size > 3
      if (!suspicious) vanished.forEach { Reminders.delete(c, it); forget(it); removed++ }

      // новые задачи из приложения
      for (t in Db.dao(c).active()) {
        if ((t.repeat == 0 && t.dueAt <= now) || map.contains("t${t.id}")) continue
        val v = values(t).apply { put(Events.CALENDAR_ID, cal); put(Events.EVENT_TIMEZONE, TimeZone.getDefault().id) }
        val id = c.contentResolver.insert(Events.CONTENT_URI, v)?.lastPathSegment?.toLong() ?: continue
        link(map, t.id, id, seriesStart(t), t.title, t.note, t.repeat, cal); sent++
      }
      val known = map.all.filterKeys { it.startsWith("t") }.values.map { it.toString().substringBefore("|") }.toSet()
      c.contentResolver.query(Events.CONTENT_URI, arrayOf(Events._ID, Events.DTSTART, Events.TITLE, Events.DESCRIPTION, Events.EVENT_LOCATION, Events.CALENDAR_ID, Events.RRULE),
        "${Events.CALENDAR_ID} IN (${readIds(c, cal).mapNotNull { it.toLongOrNull() }.joinToString().ifEmpty { "-1" }}) AND ${Events.DELETED} = 0 AND ${Events.ALL_DAY} = 0 AND ${Events.ORIGINAL_ID} IS NULL AND (${Events.RRULE} IS NOT NULL OR ${Events.DTSTART} BETWEEN $now AND ${now + 60L * 86_400_000})",
        null, null)?.use {
        while (it.moveToNext()) {
          val id = it.getString(0); if (id in known) continue
          val start = it.getLong(1)
          val repeat = repeatOf(it.getString(6))
          if (repeat == null) { complex++; continue }
          val due = upcoming(start, repeat, now)
          val task = Task(title = it.getString(2) ?: tr("Событие"), category = 5, dueAt = due, note = note(it.getString(3), it.getString(4)), nag = 0, repeat = repeat, anchor = start, seriesAt = due, nextAlarm = alarmFor(due, 0, now))
          val row = Db.dao(c).save(task).toInt()
          Reminders.add(c, task.copy(id = row))
          link(map, row, id.toLong(), start, task.title, task.note, repeat, it.getLong(5)); got++
        }
      }
      tr("Синхронизировано: в календарь %s, из календаря %s, удалено %s", sent, got, removed) +
        (if (suspicious) ". " + tr("Пропало много событий, удаление пропущено") else "") +
        (if (complex > 0) ". " + tr("Пропущено сложных повторов: %s", complex) else "") +
        (if (found.isNotEmpty()) ". " + tr("Конфликтов: %s", found.size) else "")
    } catch (e: Exception) { tr("Ошибка синхронизации: %s", e.message) }
  }
}

/** Раздел календаря в настройках: выбор, запуск и статус. */
@Composable fun CalendarSyncButton() {
  val c = LocalContext.current; val scope = rememberCoroutineScope()
  var allowed by remember { mutableStateOf(granted(c)) }
  fun run() {
    prefs(c).edit().putBoolean("sync", true).apply()
    scope.launch { syncCalendar(c) }
  }
  val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
    allowed = r.values.all { it }
    if (allowed) run() else Toast.makeText(c, tr("Нет доступа к календарю"), Toast.LENGTH_LONG).show()
  }
  Text(tr("Календарь"), color = MaterialTheme.colorScheme.primary)
  if (allowed) {
    val list = remember { calendars(c) }
    var write by remember { mutableStateOf(writeId(c) ?: -1L) }
    var read by remember { mutableStateOf(readIds(c, write).toSet()) }
    Text(tr("Календарь для записи"))
    list.filter { it.writable }.forEach { cal ->
      Row(Modifier.fillMaxWidth().clickable { write = cal.id; prefs(c).edit().putLong("writeCal", cal.id).apply() }, verticalAlignment = Alignment.CenterVertically) {
        RadioButton(write == cal.id, null, Modifier.padding(8.dp))
        Text("${cal.name}\n${cal.account}", fontSize = 13.sp)
      }
    }
    Text(tr("Читать события из"))
    list.forEach { cal ->
      val key = cal.id.toString()
      Row(Modifier.fillMaxWidth().clickable {
        read = if (key in read) read - key else read + key
        prefs(c).edit().putStringSet("readCals", read).apply()
      }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(key in read, null, Modifier.padding(8.dp))
        Text("${cal.name}\n${cal.account}", fontSize = 13.sp)
      }
    }
  }
  val map = c.getSharedPreferences("sync", Context.MODE_PRIVATE)
  val time = java.text.SimpleDateFormat("d MMM yyyy, HH:mm", java.util.Locale.getDefault())
  conflicts.forEach { k ->
    Text(tr("Конфликт: «%s»", k.task.title), color = MaterialTheme.colorScheme.error)
    Text(tr("Приложение: %s", k.task.title + ", " + time.format(java.util.Date(seriesStart(k.task)))), fontSize = 13.sp)
    Text(tr("Календарь: %s", k.ev.title + ", " + time.format(java.util.Date(k.ev.start))), fontSize = 13.sp)
    // выбор записывает «проигравшую» версию как прежнюю, и синхронизация переносит другую
    TextButton({ link(map, k.task.id, k.eventId, k.ev.start, k.ev.title, k.ev.note, k.repeat, k.ev.calendar); run() }) { Text(tr("Оставить из приложения")) }
    TextButton({ link(map, k.task.id, k.eventId, seriesStart(k.task), k.task.title, k.task.note, k.task.repeat, k.ev.calendar); run() }) { Text(tr("Взять из календаря")) }
  }
  OutlinedButton({ if (allowed) run() else ask.launch(access) }, Modifier.fillMaxWidth()) {
    Text(tr(if (allowed) "Синхронизировать сейчас" else "Подключить календарь"))
  }
  Text(status.ifEmpty { prefs(c).getString("syncStatus", null) ?: tr("Ещё не синхронизировано") }, fontSize = 12.sp,
    color = MaterialTheme.colorScheme.onSurfaceVariant)
}
