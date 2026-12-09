package dev.emassey0135.switchboard

import android.content.Context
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
