package dev.emassey0135.switchboard

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.util.Log
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** An app Switchboard can download and install: Backtalk, SandFly, or a newer Switchboard. */
internal data class Download(
    val label: String,
    val pkg: String,
    val url: String,
    /** The SHA-256 of the certificate its maker signs it with. */
    val cert: String,
    /** The oldest version code to install, and what to say if the download is older. */
    val minVersion: Long,
    val tooOld: String,
    /** Its file's name, while it is downloaded. */
    val file: String,
)

/**
 * Installs an app: downloaded from its maker, checked against the key its maker signs it with, and handed to Android's
 * installer, which asks the person. Without root that is the only way, and it needs Switchboard to be allowed to install
 * apps (Android's "Install unknown apps" for it, which a computer can also allow over adb).
 */
internal object Installer {
    /** Told how an install ended: null once installed, else what went wrong, to be said. */
    @Volatile var finished: ((String?) -> Unit)? = null

    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    /** Downloads, checks and installs [app], off the main thread, saying how it goes; [finished] hears the end. */
    fun install(context: Context, app: Download, say: (String) -> Unit) {
        val appContext = context.applicationContext
        Thread({
            val problem = try {
                val apk = download(appContext, app, say)
                check(appContext, app, apk)?.let { throw Problem(it) }
                say("Installing ${app.label}.")
                commit(appContext, app.pkg, apk)
                apk.delete()
                null
            } catch (p: Problem) {
                p.message
            } catch (e: Exception) {
                Log.e(TAG, "installing ${app.label} failed", e)
                "${app.label} couldn't be installed."
            }
            if (problem != null) finished?.invoke(problem)
        }, "install").start()
    }

    /**
     * Installs Switchboard again, from its own copy, off the main thread: Android gives it the permission a screen
     * reader defines for being its braille display only as Switchboard is installed, so a screen reader installed after
     * it doesn't let it be its display until then. Android asks first, unless Switchboard installed itself. Switchboard
     * stops as it is installed; [finished] hears only a failure.
     */
    fun reinstallSelf(context: Context) {
        val appContext = context.applicationContext
        Thread({
            try {
                commit(appContext, appContext.packageName, File(appContext.applicationInfo.sourceDir))
            } catch (e: Exception) {
                Log.e(TAG, "installing Switchboard again failed", e)
                finished?.invoke("Switchboard couldn't be installed again.")
            }
        }, "reinstall").start()
    }

    private class Problem(message: String) : Exception(message)

    private fun download(context: Context, app: Download, say: (String) -> Unit): File {
        say("Downloading ${app.label}.")
        val file = File(context.cacheDir, "${app.file}.apk")
        try {
            val c = URL(app.url).openConnection() as HttpURLConnection
            c.connectTimeout = 30_000
            c.readTimeout = 60_000
            if (c.responseCode != 200) throw Exception("HTTP ${c.responseCode}")
            val length = c.contentLengthLong
            var got = 0L
            var told = 0
            c.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        got += n
                        if (length > 0) {
                            val quarter = (got * 4 / length).toInt()
                            if (quarter in 1..3 && quarter > told) {
                                told = quarter
                                say("${quarter * 25} percent")
                            }
                        }
                    }
                }
            }
            if (length >= 0 && got != length) throw Exception("got $got of $length bytes")
        } catch (e: Exception) {
            Log.e(TAG, "downloading ${app.label} failed", e)
            throw Problem("${app.label} couldn't be downloaded. Check that the BrailleSense is connected to the internet.")
        }
        return file
    }

    /** Why [apk] isn't [app]'s own, new enough; null if it is. */
    private fun check(context: Context, app: Download, apk: File): String? {
        val info = context.packageManager.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
        if (info == null || info.packageName != app.pkg || signer(info) != app.cert) {
            return "The ${app.label} that was downloaded isn't ${app.label}'s own, so it wasn't installed."
        }
        if (info.longVersionCode < app.minVersion) return app.tooOld
        return null
    }

    /** The SHA-256 of the certificate [info] is signed with, as apksigner prints it; null if there isn't one. */
    fun signer(info: PackageInfo): String? {
        val cert = info.signingInfo?.apkContentsSigners?.firstOrNull() ?: return null
        return MessageDigest.getInstance("SHA-256").digest(cert.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private fun commit(context: Context, pkg: String, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(pkg)
        // Android still asks unless Switchboard installed the copy being replaced; once it has, its updates go ahead
        // after Switchboard's own question alone.
        params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    input.copyTo(out)
                    session.fsync(out)
                }
            }
            val status = Intent(context, InstallReceiver::class.java).setPackage(context.packageName)
            val pending = PendingIntent.getBroadcast(context, id, status,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            session.commit(pending.intentSender)
        }
    }
}

/** Android's installer reporting on an install: it asks the person first, then says how it went. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val ask = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Installer.finished?.invoke(null)
            else -> {
                Log.w(TAG, "install failed: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                Installer.finished?.invoke("It wasn't installed.")
            }
        }
    }
}
