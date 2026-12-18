package dev.emassey0135.switchboard

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityManager
import java.security.MessageDigest

/**
 * The screen readers that can read Android apps on the BrailleSense: HIMS's own Mobile Screen Reader, or Backtalk or
 * SandFly with the BrailleSense as their braille display through Switchboard. One is on at a time: two would both
 * speak, and both act on every chord.
 */
internal enum class Reader(
    val id: String,
    val label: String,
    val pkg: String,
    /** Its accessibility service, if the installed copy doesn't say otherwise. */
    private val service: String,
    /** The step aside script for it, in Switchboard's assets, and how the screen reader takes it; null for none. */
    val script: String? = null,
    val scriptType: String? = null,
    /** Where it is downloaded from, the SHA-256 of the key its maker signs it with, and roughly how big it is. */
    val url: String? = null,
    val cert: String? = null,
    val size: String? = null,
    /** The oldest version code that can use Switchboard as its display, through the names Switchboard uses. */
    val minVersion: Long = 0,
) {
    HIMS("hims", "Mobile Screen Reader", "com.selvashc.screenreader", "com.selvashc.screenreader.ScreenReaderService"),
    BACKTALK("backtalk", "Backtalk", "fyi.quin.backtalk", "com.google.android.marvin.talkback.TalkBackService",
        "braillesense-step-aside.js", "application/javascript",
        // Backtalk's development builds, which it updates itself from, as Satellite installs it.
        "https://github.com/trypsynth/backtalk/releases/download/dev/backtalk.apk",
        "8ddba1d5edf9b7470850b19f756e4755b6a4d99ee793d5d9b608918a91ba0eb0", "100 megabytes"),
    SANDFLY("sandfly", "SandFly", "io.github.aaron_gh.sandfly", "com.google.android.marvin.talkback.TalkBackService",
        "braillesense-step-aside.lua", "text/x-lua",
        // Its releases, rather than its development builds, which change faster than Switchboard is tried with.
        "https://github.com/aaron-gh/SandFly/releases/latest/download/sandfly.apk",
        "bd5fd3c56cabfb69fdbc851aae7ba1e955c9e971caab1a8115c61243d46f576a", "250 megabytes",
        minVersion = 100003153L); // 0.8.0, its own names for the display API

    /** Whether Switchboard is its braille display: Backtalk and SandFly. */
    val usesSwitchboard: Boolean get() = this != HIMS

    /** Where and how to download it; null for the Mobile Screen Reader, which comes with the BrailleSense. */
    fun download(): Download? {
        return Download(label, pkg, url ?: return null, cert ?: return null, minVersion,
            "This version of $label can't use the BrailleSense's braille, so it wasn't installed.", id)
    }

    /** Opens its question about whether Switchboard may be its braille display. */
    fun askToAllow(): Intent = Intent("$pkg.action.ASK_BRAILLE_DISPLAY").setPackage(pkg)
        .putExtra("$pkg.extra.PACKAGE", BuildConfig.APPLICATION_ID)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Whether Switchboard has the permission it defines for being its braille display. Android gives it only as
     * Switchboard is installed, so not if this was installed after Switchboard ([Installer.reinstallSelf]).
     */
    fun mayUseSwitchboard(context: Context): Boolean = !usesSwitchboard ||
        context.checkSelfPermission("$pkg.permission.BRAILLE_DISPLAY") == PackageManager.PERMISSION_GRANTED

    /** When the installed copy was first installed, which installing it again changes; null if it isn't installed. */
    fun firstInstalled(context: Context): Long? = try {
        context.packageManager.getPackageInfo(pkg, 0).firstInstallTime
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    fun installed(context: Context): Boolean = try {
        val app = context.packageManager.getApplicationInfo(pkg, 0)
        this != HIMS || app.enabled
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    /** Its accessibility service, as the installed copy declares it. */
    fun component(context: Context): String {
        val found = context.packageManager.queryIntentServices(
            Intent("android.accessibilityservice.AccessibilityService").setPackage(pkg), 0)
            .firstOrNull()?.serviceInfo
        return if (found != null) ComponentName(found.packageName, found.name).flattenToString() else "$pkg/$service"
    }

    /** Its step aside script's SHA-256, so that a changed one is offered again; empty for none. */
    fun scriptHash(context: Context): String {
        val bytes = context.assets.open(script ?: return "").use { it.readBytes() }
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val PREFS = "switchboard"
        private const val CHOSEN = "reader"
        /** When the installation of a screen reader that connected was first installed; "connected_" held true. */
        private const val CONNECTED = "connected_install_"
        private const val SCRIPT = "script_"
        private const val ASKING = "asking_since"
        private const val ASKING_MS = 5 * 60_000L
        private const val OFF_ON_MS = 1_500L

        fun withId(id: String?): Reader? = entries.firstOrNull { it.id == id }

        // ── What is on, and what may change it ──────────────────────────────────────────────────────────────────

        /** The one that is on now, by the enabled accessibility services; null if none is. */
        fun enabled(context: Context): Reader? {
            val services = enabledServices(context)
            return entries.firstOrNull { reader -> services.any { packageOf(it) == reader.pkg } }
        }

        /** Whether Switchboard may change which accessibility services are on (granted over adb). */
        fun canSwitch(context: Context): Boolean =
            context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

        // ── Switchboard's notes ─────────────────────────────────────────────────────────────────────────────────

        /** The one the person chose in Switchboard; null if they never chose. */
        fun chosen(context: Context): Reader? = withId(prefs(context).getString(CHOSEN, null))

        /** Remembers [reader] as the person's choice, which [keepChosen] then keeps. */
        fun remember(context: Context, reader: Reader) = prefs(context).edit().putString(CHOSEN, reader.id).apply()

        /**
         * Whether [reader], as installed now, has used Switchboard as its display: it has been allowed. Its approval is
         * kept in its own settings, which go when it is uninstalled, so the note is of the installation that connected,
         * by when it was first installed: a copy installed again is asked again.
         */
        fun hasConnected(context: Context, reader: Reader): Boolean {
            val installed = reader.firstInstalled(context) ?: return false
            return prefs(context).getLong(CONNECTED + reader.id, -1L) == installed
        }

        fun connected(context: Context, reader: Reader) {
            val installed = reader.firstInstalled(context) ?: return
            prefs(context).edit().putLong(CONNECTED + reader.id, installed).apply()
        }

        /** The step aside script last offered to [reader], by its SHA-256 ([scriptHash]). */
        fun scriptOffered(context: Context, reader: Reader): String? = prefs(context).getString(SCRIPT + reader.id, null)

        fun offeredScript(context: Context, reader: Reader, hash: String) =
            prefs(context).edit().putString(SCRIPT + reader.id, hash).apply()

        /** The question [turnOnForNow] was for has been answered: the choice is kept again. */
        fun doneAsking(context: Context) = prefs(context).edit().remove(ASKING).apply()

        /** Whether a question is being answered with another screen reader on, for at most [ASKING_MS]. */
        private fun asking(context: Context): Boolean =
            System.currentTimeMillis() - prefs(context).getLong(ASKING, 0L) < ASKING_MS

        /**
         * Switchboard's few notes, in the storage that can be read before the device is first unlocked after it
         * starts, as Switchboard runs then (the lock screen needs the keys too). Moved there from the ordinary storage
         * once the device is unlocked.
         */
        private fun prefs(context: Context): SharedPreferences {
            val device = context.createDeviceProtectedStorageContext()
            if (!moved && context.getSystemService(UserManager::class.java).isUserUnlocked) {
                device.moveSharedPreferencesFrom(context, PREFS)
                moved = true
            }
            return device.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        }

        @Volatile private var moved = false

        // ── Switching ───────────────────────────────────────────────────────────────────────────────────────────

        /**
         * Turns [reader] on and the others off, and remembers it as the person's choice. Throws SecurityException
         * without the permission.
         */
        fun switchTo(context: Context, reader: Reader) {
            remember(context, reader)
            turnOn(context, reader)
        }

        /**
         * Turns [reader] on for a question, without remembering it as the choice, and holds [keepChosen] back until
         * [doneAsking]: the Mobile Screen Reader, to answer Backtalk's or SandFly's questions with, before Switchboard
         * can give them the keys.
         */
        fun turnOnForNow(context: Context, reader: Reader) {
            prefs(context).edit().putLong(ASKING, System.currentTimeMillis()).apply()
            turnOn(context, reader)
        }

        /**
         * Puts the person's choice back if something turned another screen reader on: HIMS turns its Mobile Screen
         * Reader on whenever its output service starts, as at every start of the device. Only once the chosen screen
         * reader has the BrailleSense's keys through Switchboard, if it uses Switchboard: until then the Mobile Screen
         * Reader is all there is to unlock the device with.
         */
        fun keepChosen(context: Context) {
            val chosen = chosen(context) ?: return
            if (asking(context)) {
                Log.i(TAG, "a question is being answered; not keeping ${chosen.label}")
                return
            }
            if (chosen.usesSwitchboard && BrailleSenseDisplay.connected != chosen) {
                Log.i(TAG, "${chosen.label} isn't connected yet; leaving the screen readers as they are")
                return
            }
            val services = enabledServices(context)
            val others = entries.filter { it != chosen }.map { it.pkg }
            if (services.any { packageOf(it) == chosen.pkg } && services.none { packageOf(it) in others }) return
            if (!canSwitch(context)) {
                Log.w(TAG, "can't keep ${chosen.label} on without WRITE_SECURE_SETTINGS")
                return
            }
            if (!chosen.installed(context)) return
            Log.i(TAG, "putting ${chosen.label} back as the screen reader")
            turnOn(context, chosen)
        }

        /**
         * The chosen screen reader never connected to Switchboard after the device started: it is turned off, and the
         * Mobile Screen Reader left on alone, rather than the two both acting on every key. The choice is kept, and
         * choosing it again in Switchboard turns it back on.
         */
        fun fallBack(context: Context) {
            val chosen = chosen(context) ?: return
            Log.i(TAG, "after the start: ${chosen.label} chosen, connected: ${BrailleSenseDisplay.connected?.label}")
            if (!chosen.usesSwitchboard || BrailleSenseDisplay.connected == chosen || !canSwitch(context)) return
            if (!HIMS.installed(context)) return
            if (enabled(context) == HIMS && enabledServices(context).none { packageOf(it) == chosen.pkg }) return
            Log.w(TAG, "${chosen.label} didn't connect after the device started: leaving the Mobile Screen Reader on")
            turnOn(context, HIMS)
        }

        /**
         * After Switchboard is updated: the chosen screen reader lost Switchboard as its display when the old copy
         * stopped, and if it hasn't connected to the new one, it is turned off and on again, which connects it as at
         * the device's start. [done] is called once that is over, or straight away if nothing needed doing.
         */
        fun reconnect(context: Context, done: () -> Unit) {
            val chosen = chosen(context)
            if (chosen == null || !chosen.usesSwitchboard || BrailleSenseDisplay.connected == chosen ||
                !canSwitch(context) || enabled(context) != chosen) return done()
            Log.i(TAG, "${chosen.label} didn't connect after Switchboard was updated: turning it off and on again")
            restart(context, chosen, done)
        }

        /** Turns [reader] off, then on again, the others off; [done] is called once it is on. */
        fun restart(context: Context, reader: Reader, done: () -> Unit) {
            val readers = entries.map { it.pkg }
            Settings.Secure.putString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                enabledServices(context).filter { packageOf(it) !in readers }.joinToString(":"))
            // Apart, so that Android sees it turned off before it is turned on again.
            Handler(Looper.getMainLooper()).postDelayed({
                try { turnOn(context, reader) } finally { done() }
            }, OFF_ON_MS)
        }

        /**
         * Whether Android is running [reader]'s accessibility service, not only listing it as on: Android won't start an
         * app it has marked as crashing again and again ("process is bad") until the person opens it, or the device
         * restarts, and the setting alone doesn't show that.
         */
        fun running(context: Context, reader: Reader): Boolean =
            context.getSystemService(AccessibilityManager::class.java)
                .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                .any { it.resolveInfo?.serviceInfo?.packageName == reader.pkg }

        /** Turns [reader] on and the others off, the choice left as it is. */
        fun turnOn(context: Context, reader: Reader) {
            val resolver = context.contentResolver
            val readers = entries.map { it.pkg }
            val kept = enabledServices(context).filter { packageOf(it) !in readers }
            Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                (kept + reader.component(context)).joinToString(":"))
            Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        }

        private fun enabledServices(context: Context): List<String> =
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?.split(':')?.filter { it.isNotEmpty() } ?: emptyList()

        private fun packageOf(service: String): String = service.substringBefore('/')
    }
}
