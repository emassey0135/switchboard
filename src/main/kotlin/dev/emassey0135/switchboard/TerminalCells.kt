package dev.emassey0135.switchboard

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import dev.emassey0135.braillesense.han.IHanOutputService

/**
 * HIMS's terminal mode for the cells, meant for the BrailleSense as another screen reader's display: without it the
 * cell service drops dots 7 and 8 from every cell while Eight Dot Mode is off, so Backtalk's and SandFly's cursor
 * wouldn't show. One switch for the whole device, which HIMS's launcher turns off whenever it comes to the front, so
 * Switchboard turns it on only while the screen reader's cells are in front. It overrides the person's setting, which
 * no ordinary app should do, so it is here and not in the BrailleSense SDK.
 */
internal class TerminalCells(private val context: Context) {
    @Volatile private var service: IHanOutputService? = null
    private var bound = false
    /** What was asked for before the service was reached. */
    @Volatile private var wanted: Boolean? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = IHanOutputService.Stub.asInterface(binder)
            wanted?.let(::set)
        }
        override fun onServiceDisconnected(name: ComponentName?) { service = null }
    }

    fun bind() {
        if (bound) return
        bound = context.bindService(
            Intent("com.jawon.han.output.ACTION_HAN_OUTPUT")
                .setClassName("com.jawon.han.accessibility", "com.jawon.han.output.HanOutputService"),
            connection, Context.BIND_AUTO_CREATE)
        if (!bound) Log.e(TAG, "couldn't bind HIMS's output service for terminal mode")
    }

    fun unbind() {
        if (!bound) return
        bound = false
        service = null
        runCatching { context.unbindService(connection) }
    }

    /** Turns terminal mode on or off. */
    fun set(on: Boolean) {
        wanted = on
        val s = service ?: return
        try {
            s.setTerminalScreenReaderCell(on)
        } catch (e: Exception) {
            Log.w(TAG, "terminal mode not set", e)
        }
    }
}
