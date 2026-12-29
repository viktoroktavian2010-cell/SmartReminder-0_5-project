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
  put(Events.TITLE, t.title); put(Events.DTSTART, t.dueAt); put(Events.DTEND, t.dueAt + 1_800_000)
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
      var sent = 0; var got = 0
      for (t in Db.dao(c).active().filter { it.repeat == 0 }) {
        val saved = map.getString("t${t.id}", null)?.split("|", limit = 3)
        if (saved == null) {
          if (t.dueAt <= now) continue
          val v = values(t).apply { put(Events.CALENDAR_ID, cal); put(Events.EVENT_TIMEZONE, TimeZone.getDefault().id) }
          val id = c.contentResolver.insert(Events.CONTENT_URI, v)?.lastPathSegment ?: continue
          map.edit().putString("t${t.id}", "$id|${t.dueAt}|${t.title}").apply(); sent++
        } else {
          val uri = ContentUris.withAppendedId(Events.CONTENT_URI, saved[0].toLong())
          val ev = c.contentResolver.query(uri, arrayOf(Events.DTSTART, Events.TITLE), "${Events.DELETED} = 0", null, null)
            ?.use { if (it.moveToFirst()) it.getLong(0) to (it.getString(1) ?: "") else null } ?: continue
          var start = t.dueAt; var title = t.title
          if (ev.first != saved[1].toLong() || ev.second != saved[2]) {
            start = ev.first; title = ev.second
            val alarm = if (start > now) alarmFor(start, t.lead, now) else 0L
            Reminders.add(c, t.copy(title = title, dueAt = start, anchor = start, seriesAt = start, nextAlarm = alarm)); got++
          } else if (t.dueAt != saved[1].toLong() || t.title != saved[2]) {
            c.contentResolver.update(uri, values(t), null, null); sent++
          }
          map.edit().putString("t${t.id}", "${saved[0]}|$start|$title").apply()
        }
      }
      val known = map.all.values.map { it.toString().substringBefore("|") }.toSet()
      c.contentResolver.query(Events.CONTENT_URI, arrayOf(Events._ID, Events.DTSTART, Events.TITLE),
        "${Events.CALENDAR_ID} IN (${readIds(c, cal).mapNotNull { it.toLongOrNull() }.joinToString().ifEmpty { "-1" }}) AND ${Events.DELETED} = 0 AND ${Events.ALL_DAY} = 0 AND ${Events.RRULE} IS NULL AND ${Events.DTSTART} BETWEEN $now AND ${now + 60L * 86_400_000}",
        null, null)?.use {
        while (it.moveToNext()) {
          val id = it.getString(0); if (id in known) continue
          val start = it.getLong(1)
          val task = Task(title = it.getString(2) ?: tr("Событие"), category = 5, dueAt = start, nag = 0, nextAlarm = alarmFor(start, 0, now))
          val row = Db.dao(c).save(task).toInt()
          Reminders.add(c, task.copy(id = row))
          map.edit().putString("t$row", "$id|$start|${task.title}").apply(); got++
        }
      }
      tr("Синхронизировано: в календарь %s, из календаря %s", sent, got)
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
  OutlinedButton({ if (allowed) run() else ask.launch(access) }, Modifier.fillMaxWidth()) {
    Text(tr(if (allowed) "Синхронизировать сейчас" else "Подключить календарь"))
  }
  Text(status.ifEmpty { prefs(c).getString("syncStatus", null) ?: tr("Ещё не синхронизировано") }, fontSize = 12.sp,
    color = MaterialTheme.colorScheme.onSurfaceVariant)
}
