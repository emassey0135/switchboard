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
 * output service starts, at every start of the device and after it restarts. Watched while Backtalk or SandFly has
 * Switchboard as its display, which can be before the device is first unlocked.
 */
internal class ReaderGuard(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val observer = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) = Reader.keepChosen(context)
    }

    private var watching = false

    /** Starts watching, once, and keeps the choice now. */
    fun start() {
        if (!watching) {
            context.contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, observer)
            watching = true
        }
        Reader.keepChosen(context)
    }

    fun stop() {
        if (!watching) return
        watching = false
        context.contentResolver.unregisterContentObserver(observer)
    }
}

/**
 * As the device starts, before it is first unlocked: if the chosen screen reader hasn't connected to Switchboard by
 * [FALL_BACK_MS], the Mobile Screen Reader is left to read alone ([Reader.fallBack]).
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_LOCKED_BOOT_COMPLETED) return
        val app = context.applicationContext
        val pending = goAsync()
        Handler(Looper.getMainLooper()).postDelayed({
            try { Reader.fallBack(app) } finally { pending.finish() }
        }, FALL_BACK_MS)
    }

    private companion object {
        /** Within a broadcast's time, and long after Backtalk or SandFly normally connects. */
        const val FALL_BACK_MS = 45_000L
    }
}
