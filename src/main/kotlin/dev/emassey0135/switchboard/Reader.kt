package dev.emassey0135.switchboard

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log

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
) {
    HIMS("hims", "Mobile Screen Reader", "com.selvashc.screenreader", "com.selvashc.screenreader.ScreenReaderService"),
    BACKTALK("backtalk", "Backtalk", "fyi.quin.backtalk", "com.google.android.marvin.talkback.TalkBackService",
        "braillesense-step-aside.js", "application/javascript"),
    SANDFLY("sandfly", "SandFly", "io.github.aaron_gh.sandfly", "com.google.android.marvin.talkback.TalkBackService",
        "braillesense-step-aside.lua", "text/x-lua");

    /** Whether Switchboard is its braille display: Backtalk and SandFly. */
    val usesSwitchboard: Boolean get() = this != HIMS

    /** Opens its question about whether Switchboard may be its braille display. */
    fun askToAllow(): Intent = Intent("$pkg.action.ASK_BRAILLE_DISPLAY").setPackage(pkg)
        .putExtra("$pkg.extra.PACKAGE", BuildConfig.APPLICATION_ID)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun installed(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(pkg, 0)
        true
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

    companion object {
        private const val PREFS = "switchboard"
        private const val CHOSEN = "reader"
        private const val CONNECTED = "connected_"
        private const val ASKING = "asking_since"
        private const val ASKING_MS = 5 * 60_000L

        fun withId(id: String?): Reader? = entries.firstOrNull { it.id == id }

        /** The one that is on now, by the enabled accessibility services; null if none is. */
        fun enabled(context: Context): Reader? {
            val services = enabledServices(context)
            return entries.firstOrNull { reader -> services.any { packageOf(it) == reader.pkg } }
        }

        /** The one the person chose in Switchboard; null if they never chose. */
        fun chosen(context: Context): Reader? =
            withId(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CHOSEN, null))

        /** Whether Switchboard may change which accessibility services are on (granted over adb). */
        fun canSwitch(context: Context): Boolean =
            context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

        /**
         * Turns [reader] on and the others off, and remembers it as the person's choice. Throws SecurityException
         * without the permission.
         */
        fun switchTo(context: Context, reader: Reader) {
            remember(context, reader)
            write(context, reader)
        }

        /** Whether [reader] has used Switchboard as its display: it has been allowed. */
        fun hasConnected(context: Context, reader: Reader): Boolean =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(CONNECTED + reader.id, false)

        fun connected(context: Context, reader: Reader) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(CONNECTED + reader.id, true).apply()
        }

        /**
         * Turns [reader] on for now, without remembering it as the choice: the Mobile Screen Reader, to answer Backtalk's
         * or SandFly's questions with, before Switchboard can give them the keys.
         */
        fun turnOnForNow(context: Context, reader: Reader) {
            prefs(context).edit().putLong(ASKING, System.currentTimeMillis()).apply()
            write(context, reader)
        }

        /** The question [turnOnForNow] was for has been answered: the choice is kept again. */
        fun doneAsking(context: Context) = prefs(context).edit().remove(ASKING).apply()

        /** Whether a question is being answered with another screen reader on, for at most [ASKING_MS]. */
        private fun asking(context: Context): Boolean =
            System.currentTimeMillis() - prefs(context).getLong(ASKING, 0L) < ASKING_MS

        private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        /** Remembers [reader] as the person's choice, which [keepChosen] then keeps. */
        fun remember(context: Context, reader: Reader) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(CHOSEN, reader.id).apply()
        }

        /**
         * Puts the person's choice back if something turned another screen reader on: HIMS turns its Mobile Screen
         * Reader on whenever its output service starts, as at every start of the device.
         */
        fun keepChosen(context: Context) {
            val chosen = chosen(context) ?: return
            if (asking(context)) return
            val services = enabledServices(context)
            val others = entries.filter { it != chosen }.map { it.pkg }
            val chosenOn = services.any { packageOf(it) == chosen.pkg }
            if (chosenOn && services.none { packageOf(it) in others }) return
            if (!canSwitch(context)) {
                Log.w(TAG, "can't keep ${chosen.label} on without WRITE_SECURE_SETTINGS")
                return
            }
            if (!chosen.installed(context)) return
            Log.i(TAG, "putting ${chosen.label} back as the screen reader")
            write(context, chosen)
        }

        private fun write(context: Context, reader: Reader) {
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
