package ua.smartreminder

import android.content.Context
import android.content.res.Resources
import android.telephony.TelephonyManager
import androidx.activity.ComponentActivity
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import java.net.URL
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

private var lang = "ru"

/** "" означает язык системы. */
fun applyLanguage(c: Context) {
  val chosen = prefs(c).getString("lang", "")!!.ifEmpty { Resources.getSystem().configuration.locales[0].language }
  lang = if (chosen in listOf("ru", "uk")) chosen else "en"
  Locale.setDefault(Locale(lang))
}

private val words = """
Настройки|Налаштування|Settings
Уведомления|Сповіщення|Notifications
Уведомления Android|Сповіщення Android|Android notifications
Звук|Звук|Sound
Вибрация|Вібрація|Vibration
Проверить сигнал|Перевірити сигнал|Test sound
Разрешения|Дозволи|Permissions
Точное время|Точний час|Exact alarms
Работа без ограничений батареи|Робота без обмежень батареї|Unrestricted battery
Настроить|Налаштувати|Set up
Готово|Готово|Done
Сегодня|Сьогодні|Today
Активные|Активні|Active
Истекло|Минуло|Overdue
Главная|Головна|Home
Календарь|Календар|Calendar
Звонки|Дзвінки|Calls
Покупки|Покупки|Shopping
Встречи|Зустрічі|Meetings
Платежи|Платежі|Payments
Дом и дела|Дім і справи|Home & chores
Разное|Різне|Other
Название|Назва|Title
Заметка|Нотатка|Note
Повтор|Повтор|Repeat
Нет|Ні|None
День|День|Day
Неделя|Тиждень|Week
Месяц|Місяць|Month
Обычный|Звичайний|Normal
Важный|Важливий|Important
Срочный|Терміновий|Urgent
Сохранить|Зберегти|Save
Отмена|Скасувати|Cancel
Перенести|Перенести|Reschedule
Удалить|Видалити|Delete
Новое событие|Нова подія|New event
Новая задача|Нове завдання|New task
Проверьте черновик|Перевірте чернетку|Check the draft
На этот день событий нет|На цей день подій немає|No events on this day
Колокольчики|Дзвіночки|Chimes
Мягкий колокол|М'який дзвін|Soft bell
Системный|Системний|System
Без звука|Без звуку|Silent
Регион|Регіон|Region
Пн Вт Ср Чт Пт Сб Вс|Пн Вт Ср Чт Пт Сб Нд|Mo Tu We Th Fr Sa Su
""".trim().lines().map { it.split("|") }.associateBy { it[0] }

fun tr(s: String): String {
  val i = if (lang == "uk") 1 else if (lang == "en") 2 else return s
  words[s]?.let { return it[i] }
  // «📞 Звонки»: значок остаётся, переводится название
  val rest = words[s.substringAfter(" ")] ?: return s
  return s.substringBefore(" ") + " " + rest[i]
}

private fun country(c: Context) = prefs(c).getString("country", "")!!.ifEmpty {
  c.getSystemService(TelephonyManager::class.java).networkCountryIso.ifEmpty { Resources.getSystem().configuration.locales[0].country }.ifEmpty { "UA" }
}.uppercase(Locale.ROOT)

/** Праздники на этот и следующий год, с кэшем для работы без сети. */
@Composable fun holidays(): Map<LocalDate, String> {
  val c = LocalContext.current
  var map by remember { mutableStateOf(emptyMap<LocalDate, String>()) }
  val code = country(c); val own = lang
  LaunchedEffect(code, own, resumes) {
    map = withContext(Dispatchers.IO) {
      val year = LocalDate.now().year
      (year..year + 1).flatMap { y ->
        val key = "hol_${code}_$y"
        val json = prefs(c).getString(key, null) ?: try {
          URL("https://date.nager.at/api/v3/PublicHolidays/$y/$code").readText().also { if (it.startsWith("[")) prefs(c).edit().putString(key, it).apply() }
        } catch (e: Exception) { "[]" }
        val a = try { JSONArray(json) } catch (e: Exception) { JSONArray() }
        (0 until a.length()).map { a.getJSONObject(it).let { h -> LocalDate.parse(h.getString("date")) to h.getString(if (own == "en") "name" else "localName") } }
      }.toMap()
    }
  }
  return map
}

@Composable fun RegionSettings() {
  val c = LocalContext.current
  Text(tr("Регион"), color = MaterialTheme.colorScheme.primary)
  val langs = listOf("", "ru", "uk", "en")
  Pick(listOf("Auto", "Русский", "Українська", "English"), langs.indexOf(prefs(c).getString("lang", "")), 2) {
    prefs(c).edit().putString("lang", langs[it]).apply(); (c as ComponentActivity).recreate()
  }
  val codes = listOf("", "UA", "PL", "DE", "US", "GB")
  var picked by remember { mutableStateOf(prefs(c).getString("country", "")!!) }
  Pick(listOf("Auto (${country(c)})", "UA", "PL", "DE", "US", "GB"), codes.indexOf(picked), 3) {
    picked = codes[it]; prefs(c).edit().putString("country", picked).apply(); resumes++
  }
  Text("${ZoneId.systemDefault().id} · date.nager.at", color = MaterialTheme.colorScheme.onSurfaceVariant)
}
