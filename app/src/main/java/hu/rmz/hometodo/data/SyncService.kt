package hu.rmz.hometodo.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import hu.rmz.hometodo.HomeApp
import hu.rmz.hometodo.MainActivity
import hu.rmz.hometodo.R

/**
 * Háttérszinkron (R14): előtérszolgáltatás, ami nyitva tartja a szinkron szervert,
 * így a másik telefon akkor is eléri ezt, ha az alkalmazás nincs megnyitva.
 */
class SyncService : Service() {
    private val container get() = (application as HomeApp).container

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Szinkron", NotificationManager.IMPORTANCE_MIN).apply {
            description = "A telefonok közötti háttérszinkron jelzése"
            setShowBadge(false)
        })
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_sync)
            .setContentTitle("Otthoni teendők")
            .setContentText("Szinkron a helyi hálózaton")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            else startForeground(ID, n)
        } catch (e: Exception) {
            Log.w("SyncService", "Nem indítható előtérszolgáltatás", e)
            stopSelf()
            return
        }
        container.sync.start("service")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        container.sync.stop("service")
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "sync"
        private const val ID = 1

        /** Elindítja vagy leállítja a szolgáltatást a beállítások szerint. */
        fun apply(ctx: Context) {
            val c = (ctx.applicationContext as HomeApp).container
            val want = c.config.value.value.backgroundSync && c.config.household() != null
            val intent = Intent(ctx, SyncService::class.java)
            if (want) runCatching { ctx.startForegroundService(intent) }.onFailure { Log.w("SyncService", "start", it) }
            else ctx.stopService(intent)
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) SyncService.apply(context)
    }
}
