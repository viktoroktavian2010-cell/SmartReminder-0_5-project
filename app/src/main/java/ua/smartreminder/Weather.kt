package ua.smartreminder

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDateTime
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class Hour(val time: LocalDateTime, val temp: Int, val rain: Int, val code: Int)
data class Forecast(val now: Int, val hours: List<Hour>)

private fun get(url: String): JSONObject {
  val con = URL(url).openConnection().apply { connectTimeout = 8000; readTimeout = 8000 }
  return JSONObject(con.getInputStream().bufferedReader().use { it.readText() })
}

private fun fetch(lat: String, lon: String): JSONObject = get("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m" +
    "&hourly=temperature_2m,precipitation_probability,weather_code&timezone=auto&forecast_days=2")

private fun parse(j: JSONObject, saved: Boolean): Forecast {
  val current = j.getJSONObject("current")
  // из кэша показываем часы начиная с текущего, а не с момента загрузки
  val start = (if (saved) LocalDateTime.now() else LocalDateTime.parse(current.getString("time"))).withMinute(0).withSecond(0).withNano(0)
  val h = j.getJSONObject("hourly")
  val hours = (0 until h.getJSONArray("time").length()).map {
    Hour(LocalDateTime.parse(h.getJSONArray("time").getString(it)), h.getJSONArray("temperature_2m").getDouble(it).roundToInt(),
      h.getJSONArray("precipitation_probability").optInt(it), h.getJSONArray("weather_code").optInt(it))
  }.filter { !it.time.isBefore(start) }.take(24)
  return Forecast(current.getDouble("temperature_2m").roundToInt(), hours)
}

private fun sky(code: Int) = when (code) {
  0 -> tr("Ясно"); 1, 2 -> tr("Переменная облачность"); 3 -> tr("Пасмурно"); 45, 48 -> tr("Туман")
  in 51..67, in 80..82 -> tr("Дождь"); in 71..77, 85, 86 -> tr("Снег"); in 95..99 -> tr("Гроза"); else -> ""
}

@Composable fun WeatherButton() {
  val c = LocalContext.current; val scope = rememberCoroutineScope()
  var city by remember { mutableStateOf(prefs(c).getString("city", "Одесса")!!) }
  var forecast by remember { mutableStateOf<Forecast?>(null) }
  var error by remember { mutableStateOf<String?>(null) }
  var open by remember { mutableStateOf(false) }
  var query by remember { mutableStateOf("") }
  var reload by remember { mutableIntStateOf(0) }
  var updated by remember { mutableStateOf<String?>(null) }
  LaunchedEffect(city, resumes, reload) {
    val lat = prefs(c).getString("lat", "46.48")!!; val lon = prefs(c).getString("lon", "30.73")!!
    val key = "weather_${lat}_$lon"
    fun showSaved() {
      val json = prefs(c).getString(key, null) ?: return
      forecast = parse(JSONObject(json), true)
      updated = prefs(c).getString(key + "_time", null)
    }
    showSaved()
    // повторы с удвоением паузы: 0, 5, 10, 20, 40 секунд
    for (pause in listOf(0L, 5L, 10L, 20L, 40L)) {
      kotlinx.coroutines.delay(pause * 1000)
      try {
        val j = withContext(Dispatchers.IO) { fetch(lat, lon) }
        forecast = parse(j, false)
        updated = java.text.SimpleDateFormat("d MMM, HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
        prefs(c).edit().putString(key, j.toString()).putString(key + "_time", updated).apply()
        error = null
        break
      } catch (e: kotlinx.coroutines.CancellationException) { throw e
      } catch (e: Exception) { error = tr("Не удалось обновить погоду. Проверьте интернет.") }
    }
  }
  Box(Modifier.size(42.dp).glass(true, 21.dp).clickable(onClickLabel = tr("Прогноз погоды")) { open = true; reload++ }, Alignment.Center) {
    Text(forecast?.let { "${it.now}°" } ?: "…", color = MaterialTheme.colorScheme.primary, fontSize = 14.sp)
  }
  if (open) Dialog({ open = false }, DialogProperties(usePlatformDefaultWidth = false)) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
      Column(Modifier.background(appBackground()).safeDrawingPadding().padding(16.dp), Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(tr("%s, по часам", tr(city)), Modifier.weight(1f), MaterialTheme.colorScheme.primary, fontSize = 20.sp)
          TextButton({ open = false }) { Text(tr("Закрыть")) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
          OutlinedTextField(query, { query = it }, Modifier.weight(1f), label = { Text(tr("Другой город")) }, singleLine = true)
          TextButton({ scope.launch {
            try {
              val found = withContext(Dispatchers.IO) {
                get("https://geocoding-api.open-meteo.com/v1/search?count=1&language=${java.util.Locale.getDefault().language}&name=" + URLEncoder.encode(query.trim(), "UTF-8"))
              }.optJSONArray("results")?.getJSONObject(0)
              if (found == null) error = tr("Город не найден") else {
                val name = found.getString("name")
                prefs(c).edit().putString("city", name).putString("lat", found.getString("latitude")).putString("lon", found.getString("longitude")).apply()
                forecast = null; city = name; query = ""; reload++
              }
            } catch (e: Exception) { error = tr("Нет связи, попробуйте ещё раз") }
          } }, enabled = query.isNotBlank()) { Text(tr("Найти")) }
        }
        updated?.let { Text(tr("Обновлено: %s", it), fontSize = 12.sp) }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          items(forecast?.hours ?: emptyList()) { h ->
            Row(Modifier.fillMaxWidth().glass().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
              Text("%02d:00".format(h.time.hour), Modifier.width(62.dp))
              Column(Modifier.weight(1f)) {
                Text(sky(h.code))
                Text(tr("Осадки %s%%", h.rain), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
              }
              Text("${h.temp}°", color = MaterialTheme.colorScheme.primary, fontSize = 20.sp)
            }
          }
        }
        Text(tr("Данные: Open-Meteo.com"), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
      }
    }
  }
}
