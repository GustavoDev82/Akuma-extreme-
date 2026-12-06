package com.example.session

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R

class GameSessionService : Service() {

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP) {
      onSessionStopRequested?.invoke()
      stopForeground(STOP_FOREGROUND_REMOVE)
      stopSelf()
      return START_NOT_STICKY
    }

    val pkg = intent?.getStringExtra(EXTRA_PKG).orEmpty().ifBlank { "Jogo" }
    ensureChannel()
    val notification = buildNotification(pkg)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
    } else {
      startForeground(NOTIF_ID, notification)
    }
    return START_NOT_STICKY
  }

  private fun ensureChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      if (nm.getNotificationChannel(CHANNEL_ID) == null) {
        val channel = NotificationChannel(
          CHANNEL_ID,
          getString(R.string.session_channel_name),
          NotificationManager.IMPORTANCE_LOW,
        ).apply {
          description = getString(R.string.session_channel_desc)
        }
        nm.createNotificationChannel(channel)
      }
    }
  }

  private fun buildNotification(pkg: String): Notification {
    val openIntent = PendingIntent.getActivity(
      this,
      1,
      Intent(this, MainActivity::class.java),
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    val stopIntent = PendingIntent.getService(
      this,
      2,
      Intent(this, GameSessionService::class.java).apply { action = ACTION_STOP },
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_launcher_foreground)
      .setContentTitle(getString(R.string.session_notif_title))
      .setContentText(getString(R.string.session_notif_text, pkg))
      .setContentIntent(openIntent)
      .setOngoing(true)
      .addAction(0, getString(R.string.session_notif_stop), stopIntent)
      .build()
  }

  companion object {
    const val CHANNEL_ID = "akuma_game_session"
    const val NOTIF_ID = 4091
    const val EXTRA_PKG = "extra_pkg"
    const val ACTION_STOP = "com.example.session.STOP"

    @Volatile var onSessionStopRequested: (() -> Unit)? = null

    fun start(context: Context, pkg: String) {
      val intent = Intent(context, GameSessionService::class.java).putExtra(EXTRA_PKG, pkg)
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        context.startForegroundService(intent)
      } else {
        context.startService(intent)
      }
    }

    fun stop(context: Context) {
      context.stopService(Intent(context, GameSessionService::class.java))
    }
  }
}
