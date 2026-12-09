package dev.emassey0135.switchboard

import android.app.KeyguardManager
import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.RemoteException
import android.os.SystemClock
import android.os.UserManager
import android.util.Log
import dev.emassey0135.braillesense.braille.BrailleSettings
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
 *
 * The cells are shown in HIMS's terminal mode, as for another screen reader's display, so that dots 7 and 8 (the
 * cursor, computer braille) aren't dropped in six-dot mode; it is turned off again while HIMS's apps are in front, as
 * HIMS's launcher does too, so that they look as they always do.
 */
internal abstract class BrailleSenseDisplay : Service() {
    /** The screen reader's side of the display: the calls Switchboard makes, the same in either API. */
    interface Host {
        fun start(name: String, cellCount: Int)
        fun brailleKeys(dots: Int, space: Boolean)
        fun command(name: String, argument: Int)
    }

    /** The display's binder, in the screen reader's API, which calls [hostConnected] with its host. */
    abstract fun display(): IBinder

    /** The screen reader this display is for. */
    abstract val reader: Reader

    @Volatile private var host: Host? = null
    private var input: HanInputClient? = null
    private lateinit var output: HanOutputClient
    private lateinit var terminalCells: TerminalCells
    private lateinit var systemUi: SystemUi
    private lateinit var settings: BrailleSettings
    private lateinit var guard: ReaderGuard
    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }
    private val main = Handler(Looper.getMainLooper())

    // What is on the display, guarded by this.
    /** The screen reader's line as it last sent it: to show once it reads what is in front again, and with Space-R. */
    private var line: ByteArray? = null
    /** Whether [line] came while a HIMS app was in front, and hasn't been shown. */
    private var unshown = false
    /** Whether the BrailleSense's output service has been taken, which only needs doing once. */
    private var taken = false
    /** Whether the cells are in terminal mode, which is on while the screen reader's cells are in front. */
    private var terminal = false

    /** When the last system key came, after which HIMS's system UI may send Space-R itself ([Keys.REDRAW_CHORD]). */
    @Volatile private var systemKeyAt = 0L
    /** Whether the screen reader read what was in front when last asked, to log only the changes. */
    @Volatile private var wasReading: Boolean? = null

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "${reader.label}'s display starting; device unlocked: " +
            getSystemService(UserManager::class.java).isUserUnlocked)
        systemUi = SystemUi(this).also { it.bind() }
        terminalCells = TerminalCells(this).also { it.bind() }
        settings = BrailleSettings(this)
        guard = ReaderGuard(this)
        output = HanOutputClient(this, tag = TAG).also {
            it.measured = { host?.let { h -> safely("start") { h.start(NAME, it.width) } } }
            it.connect()
        }
    }

    override fun onBind(intent: Intent?): IBinder {
        Log.d(TAG, "${reader.label} binding the display")
        return display()
    }

    override fun onDestroy() {
        Log.d(TAG, "${reader.label}'s display stopping")
        // Only if it is still this one's: a service for the screen reader switched from can stop after the one switched
        // to has connected.
        if (connected == reader) connected = null
        guard.stop()
        main.removeCallbacksAndMessages(null)
        input?.release()
        input = null
        output.disconnect()
        terminalCells.unbind()
        systemUi.unbind()
        host = null
        super.onDestroy()
    }

    /** The screen reader has connected to the display as its host. */
    fun hostConnected(h: Host) {
        Log.d(TAG, "${reader.label} connected as the display's host")
        host = h
        connected = reader
        Reader.connected(this, reader)
        // Now that the screen reader has the keys, the Mobile Screen Reader can be kept off.
        guard.start()
        if (input == null) {
            input = HanInputClient(this) { code, value, data -> onKey(code, value, data) }.also { it.claim() }
            Log.d(TAG, "registered for the braille keys")
        }
        safely("start") { h.start(NAME, output.width.takeIf { it > 0 } ?: DEFAULT_CELLS) }
    }

    /** The screen reader's cells, one byte each, bit 0 for dot 1. */
    fun showCells(cells: ByteArray) {
        val copy = cells.copyOf()
        if (readerInFront()) {
            show(copy)
        } else {
            synchronized(this) {
                line = copy
                unshown = true
            }
            notReading()
        }
    }

    @Synchronized private fun show(cells: ByteArray) {
        line = cells
        unshown = false
        if (!taken) {
            output.claim()
            taken = true
        }
        if (!terminal) {
            terminalCells.set(true)
            terminal = true
        }
        output.cells(cells, -1)
    }

    /** The screen reader reads what is in front again: what it showed meanwhile goes on the display. */
    private fun readingAgain() {
        val waiting = synchronized(this) { line.takeIf { unshown } } ?: return
        show(waiting)
    }

    /** A HIMS app (or one of its dialogs) is in front: its cells are shown as HIMS shows them. */
    @Synchronized private fun notReading() {
        if (!terminal) return
        terminalCells.set(false)
        terminal = false
    }

    /**
     * Space-R: the screen reader's line back on the display. HIMS's system UI sends it itself straight after a system
     * key that puts a message on the display, so then the line comes back once the message has had its time (the
     * person's Message Display Time).
     */
    private fun redraw() {
        val afterMessage = SystemClock.uptimeMillis() - systemKeyAt < SYSTEM_REDRAW_MS
        // HIMS's settings provider may not answer before the device is first unlocked: then the default time.
        val delay = if (afterMessage) settings.also { runCatching { it.refresh() } }.messageMillis else 0L
        main.postDelayed({
            val shown = synchronized(this) { line } ?: return@postDelayed
            if (readerInFront()) show(shown)
        }, delay)
    }

    /**
     * Whether the screen reader reads what is in front: the lock screen, or an Android app, not HIMS's own (Switchboard
     * included), with no HIMS dialog over it. The lock screen is a window over whatever activity was in front, often
     * HIMS's launcher, so it is asked about first.
     */
    private fun readerInFront(): Boolean {
        val reading = keyguard.isKeyguardLocked || run {
            val top = systemUi.topPackage()
            top != null && !Apps.isNative(top) && !systemUi.dialogShowing()
        }
        if (reading != wasReading) {
            wasReading = reading
            Log.d(TAG, if (reading) "${reader.label} reads what is in front" else "a HIMS app or dialog is in front")
        }
        return reading
    }

    /** A key from `han_brailleinput`, on a binder thread that system_server waits on: whether it was taken. */
    private fun onKey(code: Int, value: Int, data: String?): Boolean {
        val h = host ?: return false
        // A system key, which HIMS's system UI acts on.
        if (code > 0) {
            systemKeyAt = SystemClock.uptimeMillis()
            return false
        }
        val action = when (code) {
            // A cell touched with a front Cursor button held, counted from 1.
            ROUTING -> KeyAction.Command("ROUTE", value - 1)
            CHORD -> Keys.chordOf(data)?.let(Keys::action)
            else -> null
        } ?: return false
        if (!readerInFront()) {
            notReading()
            return false
        }
        readingAgain()
        when (action) {
            is KeyAction.Braille -> safely("brailleKeys") { h.brailleKeys(action.dots, action.space) }
            is KeyAction.Command -> safely(action.name) { h.command(action.name, action.argument) }
            KeyAction.Redraw -> redraw()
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

    companion object {
        /** The screen reader using the display now, if any: for Switchboard's own screen, in the same process. */
        @Volatile var connected: Reader? = null
            private set

        private const val NAME = "BrailleSense"
        /** Until the display has been measured, which happens when it is first taken. */
        private const val DEFAULT_CELLS = 40
        private const val CHORD = -1
        private const val ROUTING = -7
        /** How soon after a system key HIMS's system UI sends its own Space-R. */
        private const val SYSTEM_REDRAW_MS = 1500L
    }
}
