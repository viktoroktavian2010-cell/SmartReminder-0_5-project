package ua.smartreminder

import android.content.Intent
import android.media.AudioManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VolumeControl() {
  val c = LocalContext.current
  val audio = c.getSystemService(AudioManager::class.java)
  val stream = AudioManager.STREAM_NOTIFICATION
  val max = audio.getStreamMaxVolume(stream).coerceAtLeast(2)
  // resumes: перечитать значения после возврата в приложение
  var volume by remember(resumes) { mutableIntStateOf(audio.getStreamVolume(stream)) }
  val normal = audio.ringerMode == AudioManager.RINGER_MODE_NORMAL

  Text(tr("Громкость уведомлений: %s из %s", volume, max))
  Slider(
    thumb = { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.size(22.dp).background(Gold, androidx.compose.foundation.shape.CircleShape)) },
    value = volume.coerceIn(1, max).toFloat(),
    onValueChange = {
      try {
        audio.setStreamVolume(stream, it.roundToInt(), 0)
      } catch (e: SecurityException) {
        // Android запретил изменение, например из-за «Не беспокоить»
      }
      volume = audio.getStreamVolume(stream)
    },
    valueRange = 1f..max.toFloat(),
    steps = max - 2,
    enabled = normal && !audio.isVolumeFixed
  )
  if (!normal) Text(tr("Телефон в режиме вибрации или без звука"))
  TextButton({ c.startActivity(Intent(Settings.ACTION_SOUND_SETTINGS)) }) {
    Text(tr("Настройки звука Android"))
  }
}
