package ua.smartreminder

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Первый запуск: разрешения, пробный сигнал, первая задача. Любой шаг можно пропустить. */
@Composable fun Onboarding(dark: Boolean, done: () -> Unit) {
  val c = LocalContext.current
  val scope = rememberCoroutineScope()
  var step by rememberSaveable { mutableIntStateOf(0) }
  var adding by rememberSaveable { mutableStateOf(false) }
  BackHandler(step > 0) { step-- }
  Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(14.dp)) {
    Text(tr("Шаг %s из 3", step + 1), color = MaterialTheme.colorScheme.onSurfaceVariant)
    when (step) {
      0 -> Permissions()
      1 -> {
        Text(tr("Проверим сигнал"), fontSize = 24.sp)
        Text(tr("Нажмите кнопку и убедитесь, что уведомление пришло и его слышно."))
        Button({ testNotification(c) }, Modifier.fillMaxWidth()) { Text(tr("Проверить сигнал")) }
        Text(tr("Не слышно? Проверьте громкость уведомлений и режим «Не беспокоить»."), fontSize = 13.sp)
        OutlinedButton({ c.startActivity(appSettings(c.packageName)) }, Modifier.fillMaxWidth()) { Text(tr("Уведомления Android")) }
      }
      else -> {
        Text(tr("Первая задача"), fontSize = 24.sp)
        Text(tr("Добавьте дело, о котором нужно напомнить."))
        Button({ adding = true }, Modifier.fillMaxWidth()) { Text(tr("Добавить")) }
      }
    }
    if (step < 2) Button({ step++ }, Modifier.fillMaxWidth()) { Text(tr("Далее")) }
    TextButton(done, Modifier.fillMaxWidth()) { Text(tr("Пропустить")) }
  }
  if (adding) AddDialog(null, 0, dark, { adding = false }) {
    // сначала сохраняем, потом закрываем онбординг, иначе корутина отменится вместе с экраном
    scope.launch { Reminders.add(c.applicationContext, it); adding = false; done() }
  }
}

private fun appSettings(pkg: String) = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg)

@Composable private fun Permissions() {
  val c = LocalContext.current
  resumes // обновить статусы после возврата из настроек Android
  var answered by remember { mutableIntStateOf(0) }
  answered
  val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
    answered++
    // после повторного отказа Android не показывает запрос, поэтому открываем настройки
    if (!granted) c.startActivity(appSettings(c.packageName))
  }
  val notify = c.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
  val exact = Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
  val battery = c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)
  @Composable fun row(name: String, ok: Boolean, fix: () -> Unit) =
    OutlinedButton(fix, Modifier.fillMaxWidth(), enabled = !ok) {
      Text(tr(name), Modifier.weight(1f)); Text(if (ok) "✓" else tr("Настроить"))
    }
  Text(tr("Чтобы напоминания приходили вовремя"), fontSize = 24.sp)
  row("Уведомления Android", notify) {
    if (Build.VERSION.SDK_INT >= 33) ask.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    else c.startActivity(appSettings(c.packageName))
  }
  row("Точное время", exact) {
    if (Build.VERSION.SDK_INT >= 31)
      c.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${c.packageName}")))
  }
  row("Работа без ограничений батареи", battery) { c.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
}
