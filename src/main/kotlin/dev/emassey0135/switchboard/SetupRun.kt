package dev.emassey0135.switchboard

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log

/**
 * Switchboard Setup, on a computer, choosing a screen reader through Switchboard: it starts [SwitchboardActivity] over
 * adb with the screen reader ([EXTRA_READER]) and a code for this run ([EXTRA_RUN]), and follows what Switchboard says
 * in the log under [LOG_TAG], each line starting with the code: "said: ...", then "finished: ..." or "stopped: ...".
 *
 * Only Switchboard Setup may choose for the person this way: it also writes the code to Android's global settings
 * ([SETTING]), which only adb and apps given WRITE_SECURE_SETTINGS can, and the code is taken from there once used.
 */
internal class SetupRun private constructor(private val code: String) {
    fun said(text: String) = log("said: $text")
    fun finished(text: String) = log("finished: $text")
    fun stopped(text: String) = log("stopped: $text")

    private fun log(line: String) {
        Log.i(LOG_TAG, "$code $line")
    }

    companion object {
        const val EXTRA_READER = "reader"
        const val EXTRA_RUN = "run"
        const val LOG_TAG = "SwitchboardSetup"
        const val SETTING = "switchboard_setup_run"

        /** The run [intent] starts, if Switchboard Setup started it; its code is used up. */
        fun from(context: Context, intent: Intent): SetupRun? {
            val code = intent.getStringExtra(EXTRA_RUN)?.takeIf { it.isNotEmpty() } ?: return null
            intent.removeExtra(EXTRA_RUN)
            val resolver = context.contentResolver
            if (Settings.Global.getString(resolver, SETTING) != code) {
                Log.w(TAG, "a screen reader was asked for without Switchboard Setup's code; ignored")
                return null
            }
            if (Reader.canSwitch(context)) Settings.Global.putString(resolver, SETTING, null)
            return SetupRun(code)
        }
    }
}
