package dev.emassey0135.switchboard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * As the device starts, before it is first unlocked: if the chosen screen reader hasn't connected to Switchboard by
 * [FALL_BACK_MS], the Mobile Screen Reader is left to read alone ([Reader.fallBack]). Android also sends this when
 * Switchboard is installed or updated, long after the start, while setting a screen reader up can take longer; then
 * nothing is done.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_LOCKED_BOOT_COMPLETED) return
        if (SystemClock.elapsedRealtime() > STARTED_WITHIN_MS) return
        val app = context.applicationContext
        val pending = goAsync()
        Handler(Looper.getMainLooper()).postDelayed({
            try { Reader.fallBack(app) } finally { pending.finish() }
        }, FALL_BACK_MS)
    }

    private companion object {
        /** Within a broadcast's time, and long after Backtalk or SandFly normally connects. */
        const val FALL_BACK_MS = 45_000L
        /** Since the device started: well after it is unlocked, and before an update could come. */
        const val STARTED_WITHIN_MS = 10 * 60_000L
    }
}
