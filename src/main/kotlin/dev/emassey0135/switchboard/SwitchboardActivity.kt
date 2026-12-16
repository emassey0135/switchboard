package dev.emassey0135.switchboard

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import dev.emassey0135.braillesense.session.BrailleSenseSession
import dev.emassey0135.braillesense.ui.Action
import dev.emassey0135.braillesense.ui.BrailleSenseUi
import dev.emassey0135.braillesense.ui.Item

/**
 * Switchboard's screen, drawn on the BrailleSense SDK: the screen readers that can read Android apps (Backtalk, SandFly
 * and the BrailleSense's own Mobile Screen Reader), one of them on. Choosing one does whatever it still needs, in turn:
 * installs it (downloaded and checked, then Android's installer asks), asks it to let Switchboard be its braille
 * display the first time, turns it on, and offers its step aside script when that is new to it. Asking again, and the
 * script again, are in each one's actions (Enter-I). Its package is com.extra.han.*, so the BrailleSense leaves its keys
 * to it.
 *
 * Backtalk or SandFly can only be answered once it has Switchboard as its display: until then the keys reach it as plain
 * Android keys, and Enter presses whatever has the keyboard's focus, which needn't be what it reads. So its question
 * about using the display is answered with the Mobile Screen Reader on, and the switch is made on coming back.
 *
 * Switchboard Setup, on a computer, starts it with a screen reader to choose ([SetupRun]). Opened otherwise, it checks
 * for a newer Switchboard, and offers to install it.
 */
class SwitchboardActivity : Activity() {
    private val session by lazy { BrailleSenseSession(this, BuildConfig.VERSION_NAME) }
    private lateinit var ui: BrailleSenseUi
    private val main = Handler(Looper.getMainLooper())
    private var resumed = false
    /** Switchboard Setup's run, while it is choosing a screen reader. */
    private var run: SetupRun? = null

    /** What to do on coming back from another app's screen: a question, the installer. */
    private sealed interface Back {
        /**
         * Back from the screen reader's question about the display, answered with the Mobile Screen Reader, opened at
         * [since] (uptime) for the [tries]th time.
         */
        data class Allowed(val reader: Reader, val since: Long, val tries: Int) : Back
        /** Back from the screen reader's question about its step aside script. */
        data class Script(val reader: Reader, val hash: String) : Back
        /** The screen reader was installed while Switchboard was away. */
        data class Installed(val reader: Reader) : Back
    }
    private var back: Back? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = BrailleSenseUi.on(session)
        ui.onEmpty = ::finish
        session.created()
        ui.list("Switchboard", items = ::rows)
        if (!fromSetup(intent)) checkForUpdate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        fromSetup(intent)
    }

    /** Chooses the screen reader Switchboard Setup started it with, if it did; returns whether it did. */
    private fun fromSetup(intent: Intent): Boolean {
        run = SetupRun.from(this, intent) ?: return false
        val reader = Reader.withId(intent.getStringExtra(SetupRun.EXTRA_READER))
        if (reader == null) stop("Switchboard doesn't know that screen reader.") else choose(reader)
        return true
    }

    /** Offers a newer Switchboard, if there is one. */
    private fun checkForUpdate() = Thread({
        val release = Updates.newer(this) ?: return@Thread
        main.post {
            if (!isFinishing && run == null) ui.launch {
                if (!ui.confirm("Switchboard ${release.versionName} is available. Install it now?", default = true)) {
                    return@launch
                }
                if (!Installer.canInstall(this)) {
                    ui.announce("Allow Switchboard to install apps, then open it again")
                    return@launch start(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                }
                Installer.finished = { problem -> main.post { Installer.finished = null; problem?.let(ui::announce) } }
                Installer.install(this, Updates.download(release)) { text -> main.post { ui.announce(text) } }
            }
        }
    }, "update check").start()

    /** Says [text], and tells Switchboard Setup, if it is choosing. */
    private fun say(text: String) {
        ui.announce(text)
        run?.said(text)
    }

    /** The screen reader is chosen and ready: says so, and tells Switchboard Setup it is done. */
    private fun done(text: String) {
        ui.announce(text)
        run?.finished(text)
        run = null
    }

    /** Choosing stopped short: says why, and tells Switchboard Setup. */
    private fun stop(text: String) {
        ui.announce(text)
        run?.stopped(text)
        run = null
    }

    private fun rows(): List<Item> {
        val on = Reader.enabled(this)
        return listOf(Reader.BACKTALK, Reader.SANDFLY, Reader.HIMS).map { reader ->
            val installed = reader.installed(this)
            val detail = when {
                reader == on -> "on"
                !installed -> "not installed"
                else -> ""
            }
            val actions = if (reader.usesSwitchboard && installed) listOfNotNull(
                Action("Ask again to use the BrailleSense's braille", 'a') { allow(reader) },
                if (reader == on) Action("Install the step aside script again", 's') { offerScript(reader) } else null,
            ) else emptyList()
            Item(reader.id, reader.label, open = { choose(reader) }, actions = actions, detail = detail)
        }
    }

    /** Makes [reader] the screen reader for Android apps, doing whatever it still needs. */
    private fun choose(reader: Reader) = ui.launch {
        if (!Reader.canSwitch(this)) return@launch stop(
            "Switchboard needs a permission given from a computer before it can change the screen reader")
        if (fullSizeSix && reader.usesSwitchboard && !hasUsageAccess(this)) return@launch stop(
            "Switchboard needs usage access to tell which app is in front. Run Switchboard Setup again.")
        if (reader.installed(this)) return@launch next(reader)
        val download = reader.download() ?: return@launch stop("${reader.label} isn't installed")
        if (!Installer.canInstall(this)) {
            stop("Allow Switchboard to install apps, then choose ${reader.label} again")
            return@launch start(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
        }
        if (!ui.confirm("${reader.label} isn't installed. Download and install it? It is about ${reader.size}.")) {
            return@launch stop("${reader.label} isn't installed")
        }
        Installer.finished = { problem -> main.post { installed(reader, problem) } }
        Installer.install(this, download) { text -> main.post { say(text) } }
    }

    private fun installed(reader: Reader, problem: String?) {
        Installer.finished = null
        if (problem != null) return stop(problem)
        say("${reader.label} is installed")
        ui.refresh()
        if (resumed) next(reader) else back = Back.Installed(reader)
    }

    /** What [reader], installed, still needs: allowing the display, being turned on, its script. */
    private fun next(reader: Reader) {
        if (!reader.mayUseSwitchboard(this)) return reinstall(reader)
        if (reader.usesSwitchboard && !Reader.hasConnected(this, reader)) return allow(reader)
        if (reader == Reader.enabled(this)) Reader.remember(this, reader) else Reader.switchTo(this, reader)
        ui.refresh()
        if (reader.usesSwitchboard) whenConnected(reader) else whenMobileScreenReaderRuns { done("${reader.label} is on") }
    }

    /**
     * [reader] was installed after Switchboard, so Android hasn't given Switchboard its permission for being its braille
     * display, which it gives only as Switchboard is installed: Switchboard installs itself again, and stops as it is.
     */
    private fun reinstall(reader: Reader) {
        stop("Android lets Switchboard be ${reader.label}'s braille display only once Switchboard is installed again, " +
            "since ${reader.label} was installed after it. Switchboard installs itself again now, and closes; then " +
            "open Switchboard, and choose ${reader.label} again.")
        Installer.finished = { problem -> main.post { Installer.finished = null; problem?.let(ui::announce) } }
        main.postDelayed({ if (!isFinishing) Installer.reinstallSelf(this) }, REINSTALL_SAY_MS)
    }

    /**
     * Opens the screen reader's question about whether Switchboard may be its braille display, with the Mobile Screen
     * Reader on to answer it, and turns it on on coming back.
     */
    private fun allow(reader: Reader, tries: Int = 1) {
        if (!Reader.HIMS.installed(this)) {
            stop("Enable the Mobile Screen Reader first so it can read the permission dialog.")
            return
        }
        if (tries == 1) run?.said("${reader.label} asks whether Switchboard may be its braille display: choose Allow.")
        Reader.turnOnForNow(this, Reader.HIMS)
        whenMobileScreenReaderRuns {
            back = Back.Allowed(reader, SystemClock.uptimeMillis(), tries)
            start(reader.askToAllow())
        }
    }

    /**
     * Calls [then] once Android runs the Mobile Screen Reader, just turned on. Android doesn't start an app it has marked
     * as crashing again and again until the person opens it: if the Mobile Screen Reader isn't running after a while,
     * one of its own screens is opened, which clears that as the person opening it would, and it is turned off and on
     * again. If it still doesn't run, Switchboard says so, as nothing would read Android apps.
     */
    private fun whenMobileScreenReaderRuns(then: () -> Unit) {
        waitFor({ Reader.running(this, Reader.HIMS) }, MOBILE_SCREEN_READER_WAIT_MS) { runs ->
            if (runs) return@waitFor then()
            Log.w(TAG, "Android didn't start the Mobile Screen Reader; opening it, and turning it on again")
            say("The Mobile Screen Reader didn't start, so Switchboard starts it again")
            try {
                startActivity(Intent().setClassName(Reader.HIMS.pkg, MOBILE_SCREEN_READER_SCREEN)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) {
                Log.w(TAG, "the Mobile Screen Reader's screen didn't open", e)
            }
            Reader.restart(this, Reader.HIMS) {
                waitFor({ Reader.running(this, Reader.HIMS) }, MOBILE_SCREEN_READER_WAIT_MS) { runsNow ->
                    if (runsNow) return@waitFor then()
                    Reader.doneAsking(this)
                    stop("The Mobile Screen Reader didn't start. Restart the BrailleSense, then open Switchboard again.")
                }
            }
        }
    }

    /** Calls [result] with true as soon as [test] passes, or with false once [ms] have passed without it. */
    private fun waitFor(test: () -> Boolean, ms: Long, result: (Boolean) -> Unit) {
        val until = SystemClock.uptimeMillis() + ms
        val check = object : Runnable {
            override fun run() {
                if (isFinishing) return
                when {
                    test() -> result(true)
                    SystemClock.uptimeMillis() >= until -> result(false)
                    else -> main.postDelayed(this, POLL_MS)
                }
            }
        }
        check.run()
    }

    /** Once [reader] has had time to connect: its script if that is new to it, or what went wrong. */
    private fun whenConnected(reader: Reader) = main.postDelayed({
        if (isFinishing) return@postDelayed
        ui.refresh()
        when {
            Reader.enabled(this) != reader -> blocked(reader)
            BrailleSenseDisplay.connected != reader -> stop("${reader.label} is on, but it isn't using the " +
                "BrailleSense's braille. In its actions, choose Ask again to use the BrailleSense's braille.")
            Reader.scriptOffered(this, reader) != reader.scriptHash(this) -> offerScript(reader)
            else -> done("${reader.label} is on")
        }
    }, CONNECT_WAIT_MS)

    /**
     * Android turned [reader] off as soon as it was on: an app that wasn't installed from an app store can't be an
     * accessibility service until the person allows its restricted settings in its App info (Android 13 and later).
     * The Mobile Screen Reader is put back meanwhile, so that something reads.
     */
    private fun blocked(reader: Reader) {
        if (!Reader.HIMS.installed(this)) return stop("Android turned ${reader.label} off. Enable the Mobile Screen Reader.")
        Reader.turnOn(this, Reader.HIMS)
        ui.refresh()
        stop("Android turned ${reader.label} off, so the Mobile Screen Reader is on. In ${reader.label}'s App " +
            "info, which opens now, choose Allow restricted settings from its options, then choose ${reader.label} " +
            "here again.")
        whenMobileScreenReaderRuns {
            main.postDelayed({
                if (!isFinishing) start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${reader.pkg}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }, BLOCKED_SAY_MS)
        }
    }

    /** Opens the step aside script with the screen reader, which asks before installing it. */
    private fun offerScript(reader: Reader) {
        run?.said("${reader.label} asks whether to install its step aside script, which keeps it quiet in HIMS's " +
            "apps: choose Install.")
        back = Back.Script(reader, reader.scriptHash(this))
        start(Intent(Intent.ACTION_VIEW).setDataAndType(ScriptProvider.uri(reader), reader.scriptType)
            .setPackage(reader.pkg).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun start(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            back = null
            Reader.doneAsking(this)
            stop("That isn't possible with this version")
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        session.resumed()
        ui.refresh()
        val came = back ?: return
        back = null
        when (came) {
            is Back.Allowed -> {
                // Back too soon for anyone to have answered: the question didn't stay, as when the screen reader's
                // first start shows something else. Asked once more.
                if (SystemClock.uptimeMillis() - came.since < TOO_SOON_MS && came.tries < 2) {
                    return allow(came.reader, came.tries + 1)
                }
                Reader.doneAsking(this)
                Reader.switchTo(this, came.reader)
                ui.refresh()
                whenConnected(came.reader)
            }
            is Back.Script -> {
                Reader.offeredScript(this, came.reader, came.hash)
                done("${came.reader.label} is on")
            }
            is Back.Installed -> next(came.reader)
        }
    }

    override fun onPause() {
        resumed = false
        session.paused()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        session.windowFocus(hasFocus)
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        Installer.finished = null
        session.destroyed()
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean = session.keyEvent(event) || super.dispatchKeyEvent(event)

    private companion object {
        /** How long a newly turned on screen reader has to connect to Switchboard. */
        const val CONNECT_WAIT_MS = 3_000L
        /** Sooner than anyone could answer the question about the display. */
        const val TOO_SOON_MS = 2_000L
        /** Time to hear why Switchboard installs itself again before it does. */
        const val REINSTALL_SAY_MS = 12_000L
        /** Time to hear why App info opens before it does. */
        const val BLOCKED_SAY_MS = 6_000L
        /** How long Android has to start the Mobile Screen Reader once it is turned on; it takes about a second. */
        const val MOBILE_SCREEN_READER_WAIT_MS = 5_000L
        const val POLL_MS = 250L
        /**
         * A screen of the Mobile Screen Reader's own (TalkBack's, which it is made from), which closes by itself when
         * opened without a notification to show.
         */
        const val MOBILE_SCREEN_READER_SCREEN = "com.google.android.accessibility.talkback.NotificationActivity"
    }
}
