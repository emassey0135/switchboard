package dev.emassey0135.switchboard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings

/**
 * Keeps the screen reader the person chose ([Reader.keepChosen]): HIMS turns its Mobile Screen Reader back on when its
 * output service starts, at every start of the device and after it restarts. Watched while Switchboard runs, which it
 * does while Backtalk or SandFly has it as its display, and checked as the device starts.
 */
internal class ReaderGuard(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val observer = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) = Reader.keepChosen(context)
    }

    fun start() {
        context.contentResolver.registerContentObserver(
            Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, observer)
        Reader.keepChosen(context)
    }

    fun stop() = context.contentResolver.unregisterContentObserver(observer)
}

/**
 * As the device starts: HIMS's output service turns its screen reader on as it starts, which can be after this, so the
 * choice is checked again for a while.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext
        val pending = goAsync()
        val main = Handler(Looper.getMainLooper())
        for (delay in longArrayOf(0, 5_000, 15_000, 30_000)) main.postDelayed({ Reader.keepChosen(app) }, delay)
        main.postDelayed({ pending.finish() }, 31_000)
    }
}
