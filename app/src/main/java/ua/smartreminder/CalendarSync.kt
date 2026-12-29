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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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

private fun values(t: Task) = ContentValues().apply {
  put(Events.TITLE, t.title); put(Events.DTSTART, t.dueAt); put(Events.DTEND, t.dueAt + 1_800_000)
}

/** Двусторонний обмен: новое и изменённое. Удаления намеренно не переносятся. */
suspend fun syncCalendar(c: Context): String = withContext(Dispatchers.IO) {
  syncLock.withLock {
    if (!granted(c)) return@withLock tr("Нет доступа к календарю")
    try {
      val cal = calendarId(c) ?: return@withLock tr("Не найден календарь для записи")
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
        "${Events.CALENDAR_ID} = $cal AND ${Events.DELETED} = 0 AND ${Events.ALL_DAY} = 0 AND ${Events.RRULE} IS NULL AND ${Events.DTSTART} BETWEEN $now AND ${now + 60L * 86_400_000}",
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

/** Кнопка в настройках. */
@Composable fun CalendarSyncButton() {
  val c = LocalContext.current; val scope = rememberCoroutineScope()
  fun run() {
    prefs(c).edit().putBoolean("sync", true).apply()
    scope.launch { Toast.makeText(c, syncCalendar(c), Toast.LENGTH_LONG).show() }
  }
  val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
    if (r.values.all { it }) run() else Toast.makeText(c, tr("Нет доступа к календарю"), Toast.LENGTH_LONG).show()
  }
  OutlinedButton({ if (granted(c)) run() else ask.launch(access) }, Modifier.fillMaxWidth()) { Text(tr("Синхронизировать календарь")) }
}
