package ua.smartreminder

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*

/** Метка офлайна. Когда сеть возвращается, погода и праздники обновляются сами. */
@Composable fun NetStatus() {
  val c = LocalContext.current
  val manager = c.getSystemService(ConnectivityManager::class.java)
  var online by remember {
    mutableStateOf(manager.getNetworkCapabilities(manager.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true)
  }
  DisposableEffect(Unit) {
    val main = Handler(Looper.getMainLooper())
    val callback = object : ConnectivityManager.NetworkCallback() {
      override fun onAvailable(network: Network) { main.post { if (!online) resumes++; online = true } }
      override fun onLost(network: Network) { main.post { online = false } }
    }
    manager.registerDefaultNetworkCallback(callback)
    onDispose { manager.unregisterNetworkCallback(callback) }
  }
  if (!online) Text(tr("Офлайн-режим · всё сохранено на телефоне"), Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
}
