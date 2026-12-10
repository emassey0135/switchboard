package dev.emassey0135.switchboard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Switchboard's own updates, from its releases on GitHub, which GitHub Actions builds and signs with the release key.
 * Each release has a version.json beside its APK, so whether it is newer is known without downloading the APK. A
 * development build (its version name ends in -dev.N) follows the "dev" pre-release, and a release follows the latest
 * release. Only a copy signed with the release key can be updated: Android won't replace a copy signed with another
 * key, such as a build from someone's own computer.
 */
internal object Updates {
    /** The SHA-256 of the release signing certificate. */
    const val CERT = "3b916e24f8650d628eb5dd87776d9c7c16da0b081852c3ee64764f1fddd2b15c"

    private const val RELEASES = "https://github.com/emassey0135/switchboard/releases/"

    data class Release(val versionCode: Long, val versionName: String)

    private fun channel(): String =
        RELEASES + if (BuildConfig.VERSION_NAME.contains("-dev.")) "download/dev/" else "latest/download/"

    /**
     * The release newer than this copy, or null if there isn't one, this copy can't be updated, or it couldn't be
     * read. It uses the network, so not on the main thread.
     */
    fun newer(context: Context): Release? {
        if (!updatable(context)) return null
        val release = try {
            latest()
        } catch (e: IOException) {
            Log.w(TAG, "the latest release wasn't read: $e")
            null
        }
        return release?.takeIf { it.versionCode > BuildConfig.VERSION_CODE }
    }

    /** What to download to install [release]. */
    fun download(release: Release): Download = Download("Switchboard ${release.versionName}",
        BuildConfig.APPLICATION_ID, channel() + "switchboard.apk", CERT, release.versionCode,
        "The Switchboard that was downloaded isn't the new version, so it wasn't installed.", "switchboard")

    private fun latest(): Release? {
        val c = URL(channel() + "version.json").openConnection() as HttpURLConnection
        c.connectTimeout = 20_000
        c.readTimeout = 20_000
        try {
            val status = c.responseCode
            if (status == HttpURLConnection.HTTP_NOT_FOUND) return null
            if (status != HttpURLConnection.HTTP_OK) throw IOException("HTTP $status")
            val o = JSONObject(c.inputStream.use { it.readBytes() }.decodeToString())
            return Release(o.getLong("versionCode"), o.getString("versionName"))
        } catch (e: JSONException) {
            throw IOException("version.json unreadable", e)
        } finally {
            c.disconnect()
        }
    }

    private fun updatable(context: Context): Boolean = try {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        Installer.signer(info) == CERT
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }
}

/**
 * After Switchboard is updated: the chosen screen reader lost Switchboard as its display while the old copy stopped.
 * Once it has had time to connect to the new one by itself, it is turned off and on again if it hasn't
 * ([Reader.reconnect]).
 */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext
        val pending = goAsync()
        Handler(Looper.getMainLooper()).postDelayed({
            Reader.reconnect(app) { pending.finish() }
        }, RECONNECT_MS)
    }

    private companion object {
        /** Within a broadcast's time, and long after Backtalk or SandFly normally connects. */
        const val RECONNECT_MS = 20_000L
    }
}
