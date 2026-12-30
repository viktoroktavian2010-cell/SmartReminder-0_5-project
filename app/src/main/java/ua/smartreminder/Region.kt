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

/** Язык приложения: на нём же распознаётся и разбирается речь. */
fun appLang() = lang

/** "" означает язык системы. */
fun applyLanguage(c: Context) {
  val chosen = prefs(c).getString("lang", "")!!.ifEmpty { Resources.getSystem().configuration.locales[0].language }
  lang = if (chosen in listOf("ru", "uk")) chosen else "en"
  Locale.setDefault(Locale(lang))
  loadWords(c)
}

private var words = emptyMap<String, String>()

/** Переводы лежат в res/raw/lang_xx.txt: «русская строка=перевод». */
private fun loadWords(c: Context) {
  val id = c.resources.getIdentifier("lang_$lang", "raw", c.packageName)
  words = if (id == 0) emptyMap() else c.resources.openRawResource(id).bufferedReader().readLines()
    .filter { "=" in it }.associate { it.substringBefore("=") to it.substringAfter("=") }
}

fun tr(s: String, vararg args: Any?): String {
  // «📞 Звонки»: значок остаётся, переводится название
  val text = words[s] ?: words[s.substringAfter(" ")]?.let { s.substringBefore(" ") + " " + it } ?: s
  return if (args.isEmpty()) text else text.format(*args)
}

private fun country(c: Context) = prefs(c).getString("country", "")!!.ifEmpty {
  c.getSystemService(TelephonyManager::class.java).networkCountryIso.ifEmpty { Resources.getSystem().configuration.locales[0].country }.ifEmpty { "UA" }
}.uppercase(Locale.ROOT).let { if (it in listOf("UA", "US")) it else "UA" }

/** Праздники на этот и следующий год, с кэшем для работы без сети. */
@Composable fun holidays(): Map<LocalDate, String> {
  val c = LocalContext.current
  var map by remember { mutableStateOf(emptyMap<LocalDate, String>()) }
  val code = country(c)
  LaunchedEffect(code, resumes) {
    map = withContext(Dispatchers.IO) {
      val year = LocalDate.now().year
      (year..year + 1).flatMap { y ->
        val key = "hol_${code}_$y"
        val json = prefs(c).getString(key, null) ?: try {
          URL("https://date.nager.at/api/v3/PublicHolidays/$y/$code").readText().also { if (it.startsWith("[")) prefs(c).edit().putString(key, it).apply() }
        } catch (e: Exception) { "[]" }
        val a = try { JSONArray(json) } catch (e: Exception) { JSONArray() }
        (0 until a.length()).map { a.getJSONObject(it).let { h -> LocalDate.parse(h.getString("date")) to h.getString(if (code == "UA") "localName" else "name") } }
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
  val codes = listOf("", "UA", "US")
  var picked by remember { mutableStateOf(prefs(c).getString("country", "")!!) }
  Pick(listOf("Auto (${country(c)})", "UA", "US"), codes.indexOf(picked).coerceAtLeast(0), 2) {
    picked = codes[it]; prefs(c).edit().putString("country", picked).apply(); resumes++
  }
  Text("${ZoneId.systemDefault().id} · date.nager.at", color = MaterialTheme.colorScheme.onSurfaceVariant)
}
