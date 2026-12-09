package dev.emassey0135.switchboard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ServiceInfo
import android.os.Parcel
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import dev.emassey0135.braillesense.input.HanInputClient

/**
 * Tries out what Switchboard needs from the device: whether an app in the background gets the braille keys from
 * `han_brailleinput`, and what happens to a chord it takes while another app is in front. Started over adb:
 *
 * `adb shell am start-foreground-service -n dev.emassey0135.switchboard/.ProbeService --es mode log` logs each chord
 * with the app in front, and leaves it to the device; `--es mode take` takes each chord for [TAKE_MS], then goes back
 * to logging, so the keys can't be left doing nothing; `--es mode stop` stops. Logged under [TAG].
 */
class ProbeService : Service() {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var takeUntil = 0L
    private var input: HanInputClient? = null
    @Volatile private var systemUi: IBinder? = null
    private val systemUiConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) { systemUi = service }
        override fun onServiceDisconnected(name: ComponentName?) { systemUi = null }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val mode = intent?.getStringExtra("mode") ?: "log"
        if (mode == "stop") {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        if (input == null) {
            input = HanInputClient(this) { code, value, data -> onChord(code, value, data) }.also { it.claim() }
            Log.i(TAG, "registered for the braille keys")
            val bound = bindService(Intent().setClassName("com.selvashc.systemui", "com.selvashc.systemui.HanSystemUIService"),
                systemUiConnection, BIND_AUTO_CREATE)
            Log.i(TAG, "system UI bound: $bound")
        }
        takeUntil = if (mode == "take") SystemClock.uptimeMillis() + TAKE_MS else 0L
        Log.i(TAG, "mode $mode")
        return START_NOT_STICKY
    }

    private fun onChord(code: Int, value: Int, data: String?): Boolean {
        val take = SystemClock.uptimeMillis() < takeUntil
        val started = SystemClock.elapsedRealtimeNanos()
        val dialog = systemUiCall(1) { it.readInt() != 0 }
        val tasks = systemUiCall(7) { it.readInt() != 0 }
        val top = systemUiCall(9) { it.readString() }
        val micros = (SystemClock.elapsedRealtimeNanos() - started) / 1000
        Log.i(TAG, "chord code=$code value=0x${Integer.toHexString(value)} data=$data top=$top dialog=$dialog tasks=$tasks " +
            "(${micros}us) taken=$take")
        return take
    }

    /** One call to HIMS's system UI (`com.jawon.han.systemui.IHanSystemUI`) by its transaction number. */
    private fun <T> systemUiCall(code: Int, read: (Parcel) -> T): T? {
        val binder = systemUi ?: return null
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken("com.jawon.han.systemui.IHanSystemUI")
            binder.transact(code, data, reply, 0)
            reply.readException()
            read(reply)
        } catch (e: Exception) {
            Log.w(TAG, "system UI call $code failed", e)
            null
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    /** The app last moved to the front, from usage stats; "unknown" without the permission. */
    private fun front(): String {
        val usage = getSystemService(UsageStatsManager::class.java) ?: return "unknown"
        val now = System.currentTimeMillis()
        val events = runCatching { usage.queryEvents(now - 24 * 60 * 60_000L, now) }.getOrNull() ?: return "unknown"
        var last = "unknown"
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) last = event.packageName
        }
        return last
    }

    override fun onDestroy() {
        input?.release()
        input = null
        runCatching { unbindService(systemUiConnection) }
        Log.i(TAG, "stopped")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Probe", NotificationManager.IMPORTANCE_LOW))
        return Notification.Builder(this, CHANNEL)
            .setContentTitle("Switchboard probe")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()
    }

    private companion object {
        const val TAG = "SwitchboardProbe"
        const val CHANNEL = "probe"
        const val TAKE_MS = 20_000L
    }
}
