package dev.emassey0135.switchboard

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import dev.emassey0135.braillesense.session.BrailleSenseSession
import dev.emassey0135.braillesense.ui.BrailleSenseUi
import dev.emassey0135.braillesense.ui.Item

/**
 * Switchboard's screen, drawn on the BrailleSense SDK: which screen reader reads Android apps (Backtalk, SandFly, or the
 * BrailleSense's own Mobile Screen Reader), and, for Backtalk or SandFly, letting it use the BrailleSense's braille and
 * installing the step aside script. Its package is com.extra.han.*, so the BrailleSense leaves its keys to it.
 */
class SwitchboardActivity : Activity() {
    private val session by lazy { BrailleSenseSession(this, BuildConfig.VERSION_NAME) }
    private lateinit var ui: BrailleSenseUi
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = BrailleSenseUi.on(session)
        ui.onEmpty = ::finish
        session.created()
        ui.list("Switchboard", items = ::rows)
    }

    private fun rows(): List<Item> = buildList {
        val on = Reader.enabled(this@SwitchboardActivity)
        for (reader in listOf(Reader.BACKTALK, Reader.SANDFLY, Reader.HIMS)) {
            val detail = when {
                reader == on -> "on"
                !reader.installed(this@SwitchboardActivity) -> "not installed"
                else -> ""
            }
            add(Item(reader.id, reader.label, open = { choose(reader) }, detail = detail))
        }
        if (on != null && on.usesSwitchboard) {
            if (BrailleSenseDisplay.connected != on) {
                add(Item("allow", "Let ${on.label} use the BrailleSense's braille", open = { allow(on) }))
            }
            add(Item("script", "Install the step aside script in ${on.label}", open = { installScript(on) }))
        }
    }

    /** Makes [reader] the screen reader for Android apps. */
    private fun choose(reader: Reader) {
        when {
            reader == Reader.enabled(this) -> {
                Reader.remember(this, reader)
                return ui.announce("${reader.label} is on already")
            }
            !reader.installed(this) -> return ui.announce("${reader.label} isn't installed")
            !Reader.canSwitch(this) -> return ui.announce(
                "Switchboard needs a permission given from a computer before it can change the screen reader")
        }
        Reader.switchTo(this, reader)
        ui.announce("${reader.label} is on")
        ui.refresh()
        // The first time, it asks whether Switchboard may be its display; once allowed, it connects at once.
        if (reader.usesSwitchboard) {
            main.postDelayed({ if (BrailleSenseDisplay.connected != reader && !isFinishing) allow(reader) }, ALLOW_WAIT_MS)
        }
    }

    /** Opens the screen reader's question about whether Switchboard may be its braille display. */
    private fun allow(reader: Reader) = start(reader.askToAllow(), reader)

    /** Opens the step aside script with the screen reader, which asks before installing it. */
    private fun installScript(reader: Reader) = start(
        Intent(Intent.ACTION_VIEW).setDataAndType(ScriptProvider.uri(reader), reader.scriptType).setPackage(reader.pkg)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        reader)

    private fun start(intent: Intent, reader: Reader) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            ui.announce("This version of ${reader.label} can't do that")
        }
    }

    override fun onResume() {
        super.onResume()
        session.resumed()
        ui.refresh()
    }

    override fun onPause() {
        session.paused()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        session.windowFocus(hasFocus)
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        session.destroyed()
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean = session.keyEvent(event) || super.dispatchKeyEvent(event)

    private companion object {
        /** How long a newly turned on screen reader has to connect to Switchboard before it is asked to allow it. */
        const val ALLOW_WAIT_MS = 4_000L
    }
}
