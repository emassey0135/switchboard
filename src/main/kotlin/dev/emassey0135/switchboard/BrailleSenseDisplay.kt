package dev.emassey0135.switchboard

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.RemoteException
import android.util.Log
import dev.emassey0135.braillesense.input.HanInputClient
import dev.emassey0135.braillesense.output.HanOutputClient

internal const val TAG = "Switchboard"

/**
 * The BrailleSense's own braille keyboard and cells as a braille display for Backtalk or SandFly, through their
 * braille display APIs, which are the same but for their names: each has a small service of its own
 * ([BacktalkDisplayService], [SandFlyDisplayService]) that hands its host to this as a [Host].
 *
 * The screen reader binds the service once the user has allowed Switchboard as a display there. From then on,
 * Switchboard hears every chord through `han_brailleinput`, as every app registered there does, and takes the ones it
 * gives the screen reader, so that the device makes no key of them: only while an Android app that the screen reader
 * reads is in front, with none of HIMS's dialogs over it. In HIMS's own apps, and apps made for the BrailleSense, every
 * key is left to them ([Apps]). The BrailleSense's system keys reach apps as numbered commands, which HIMS's system UI
 * acts on, so they are never taken here.
 *
 * The screen reader's cells go to the BrailleSense's display only while it reads the app in front; otherwise they are
 * kept, to show once it does again. The display is never given back as an app of the BrailleSense's own would give it
 * back on leaving, since that also stops HIMS's speech, which would cut off the app being switched to: what HIMS's apps
 * show simply replaces Switchboard's cells, and Switchboard stops writing while they are in front.
 */
internal abstract class BrailleSenseDisplay : Service() {
    /** The screen reader's side of the display: the same four calls in either API. */
    interface Host {
        fun start(name: String, cellCount: Int)
        fun stop()
        fun brailleKeys(dots: Int, space: Boolean)
        fun command(name: String, argument: Int)
    }

    @Volatile private var host: Host? = null
    private lateinit var systemUi: SystemUi
    private lateinit var output: HanOutputClient
    private var input: HanInputClient? = null
    /** Whether the BrailleSense's output service has been taken, which only needs doing once. */
    private var taken = false
    /** Cells that came while the screen reader didn't read the app in front, to show once it does. */
    private var waiting: ByteArray? = null

    /** The display's binder, in the screen reader's API, which calls [hostConnected] with its host. */
    abstract fun display(): IBinder

    override fun onCreate() {
        super.onCreate()
        systemUi = SystemUi(this).also { it.bind() }
        output = HanOutputClient(this, trace = BuildConfig.DEBUG, tag = TAG).also {
            it.measured = { host?.let { h -> safely("start") { h.start(NAME, it.width) } } }
            it.connect()
        }
    }

    override fun onBind(intent: Intent?): IBinder = display()

    override fun onDestroy() {
        input?.release()
        input = null
        output.disconnect()
        systemUi.unbind()
        host = null
        super.onDestroy()
    }

    /** The screen reader has connected to the display as its host. */
    fun hostConnected(h: Host) {
        host = h
        if (input == null) {
            input = HanInputClient(this) { code, value, data -> onKey(code, value, data) }.also { it.claim() }
        }
        safely("start") { h.start(NAME, output.width.takeIf { it > 0 } ?: DEFAULT_CELLS) }
    }

    /** The screen reader's cells, one byte each, bit 0 for dot 1. */
    fun showCells(cells: ByteArray) {
        if (readerInFront()) show(cells) else synchronized(this) { waiting = cells.copyOf() }
    }

    @Synchronized private fun show(cells: ByteArray) {
        waiting = null
        if (!taken) {
            output.claim()
            taken = true
        }
        output.cells(cells, -1)
    }

    /** The screen reader reads the app in front again: what it showed meanwhile goes on the display. */
    private fun readingAgain() {
        synchronized(this) { waiting }?.let(::show)
    }

    /** Whether the screen reader reads what is in front: an Android app, not HIMS's own, with no HIMS dialog over it. */
    private fun readerInFront(): Boolean {
        val top = systemUi.topPackage() ?: return false
        return !Apps.isNative(top) && top != packageName && !systemUi.dialogShowing()
    }

    /** A key from `han_brailleinput`, on a binder thread that system_server waits on: whether it was taken. */
    private fun onKey(code: Int, value: Int, data: String?): Boolean {
        val h = host ?: return false
        // Routing: a cell touched with a front Cursor button held, counted from 1.
        if (code == ROUTING) {
            if (!readerInFront()) return false
            readingAgain()
            safely("route") { h.command("ROUTE", value - 1) }
            return true
        }
        if (code != CHORD) return false
        val action = Keys.chordOf(data)?.let(Keys::action) ?: return false
        if (!readerInFront()) return false
        readingAgain()
        when (action) {
            is KeyAction.Braille -> safely("brailleKeys") { h.brailleKeys(action.dots, action.space) }
            is KeyAction.Command -> safely(action.name) { h.command(action.name, action.argument) }
        }
        return true
    }

    private inline fun safely(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: RemoteException) {
            Log.e(TAG, "$what failed", e)
        }
    }

    private companion object {
        const val NAME = "BrailleSense"
        /** Until the display has been measured, which happens when it is first taken. */
        const val DEFAULT_CELLS = 40
        const val CHORD = -1
        const val ROUTING = -7
    }
}
