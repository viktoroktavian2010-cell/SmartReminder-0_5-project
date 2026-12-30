package ua.smartreminder

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Резервная копия задач в JSON. Настройки, будильник и связи с календарём сюда не входят. */
fun encodeBackup(tasks: List<Task>): String = JSONObject().put("version", 1).put("tasks", JSONArray(tasks.map { t ->
  JSONObject().put("title", t.title).put("category", t.category).put("dueAt", t.dueAt).put("priority", t.priority)
    .put("note", t.note).put("nag", t.nag).put("repeat", t.repeat).put("nextAlarm", t.nextAlarm).put("done", t.done)
    .put("doneAt", t.doneAt).put("createdAt", t.createdAt).put("anchor", t.anchor).put("seriesAt", t.seriesAt).put("lead", t.lead)
})).toString()

/** Бросает исключение на чужом или повреждённом файле: тогда не импортируется ничего. */
fun decodeBackup(text: String): List<Task> {
  val root = JSONObject(text)
  require(root.getInt("version") == 1)
  val list = root.getJSONArray("tasks")
  return List(list.length()) { i ->
    val o = list.getJSONObject(i)
    Task(title = o.getString("title"), category = o.getInt("category"), dueAt = o.getLong("dueAt"),
      priority = o.getInt("priority"), note = o.getString("note"), nag = o.getInt("nag"), repeat = o.getInt("repeat"),
      nextAlarm = o.getLong("nextAlarm"), done = o.getBoolean("done"), doneAt = o.getLong("doneAt"),
      createdAt = o.getLong("createdAt"), anchor = o.getLong("anchor"), seriesAt = o.getLong("seriesAt"), lead = o.getInt("lead"))
      .also { require(it.title.isNotBlank() && it.category in categories.indices && it.priority in 0..2 && it.repeat in 0..3) }
  }
}

@Composable fun BackupSettings() {
  val c = LocalContext.current.applicationContext
  val scope = rememberCoroutineScope()
  fun toast(text: String) = Toast.makeText(c, text, Toast.LENGTH_LONG).show()
  fun export(uri: Uri) = scope.launch {
    try {
      val count = withContext(Dispatchers.IO) {
        val tasks = Db.dao(c).all()
        // "wt" обрезает старое содержимое, если выбран существующий файл
        c.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(encodeBackup(tasks).toByteArray()) }
        tasks.size
      }
      toast(tr("Сохранено задач: %s", count))
    } catch (e: Exception) { toast(tr("Не удалось сохранить файл")) }
  }
  fun import(uri: Uri) = scope.launch {
    try {
      val count = withContext(Dispatchers.IO) {
        val text = c.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
        Reminders.import(c, decodeBackup(text))
      }
      toast(tr("Добавлено задач: %s", count))
    } catch (e: Exception) { toast(tr("Не удалось прочитать файл")) }
  }
  val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(::export) }
  val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(::import) }
  Text(tr("Резервная копия"), color = MaterialTheme.colorScheme.primary)
  OutlinedButton({ save.launch("smart-reminder-${LocalDate.now()}.json") }, Modifier.fillMaxWidth()) { Text(tr("Экспорт задач")) }
  // часть файловых приложений не знает тип json, поэтому выбор не ограничен
  OutlinedButton({ open.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth()) { Text(tr("Импорт задач")) }
}
