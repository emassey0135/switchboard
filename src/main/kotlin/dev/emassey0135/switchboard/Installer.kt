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

/**
 * Installs Backtalk or SandFly: downloaded from its maker, checked against the key its maker signs it with, and handed
 * to Android's installer, which asks the person. Without root that is the only way, and it needs Switchboard to be
 * allowed to install apps (Android's "Install unknown apps" for it, which a computer can also allow over adb).
 */
internal object Installer {
    /** Told how an install ended: null once installed, else what went wrong, to be said. */
    @Volatile var finished: ((String?) -> Unit)? = null

    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    /** Downloads, checks and installs [reader], off the main thread, saying how it goes; [finished] hears the end. */
    fun install(context: Context, reader: Reader, say: (String) -> Unit) {
        val app = context.applicationContext
        Thread({
            val problem = try {
                val apk = download(app, reader, say)
                check(app, reader, apk)?.let { throw Problem(it) }
                say("Installing ${reader.label}.")
                commit(app, reader, apk)
                null
            } catch (p: Problem) {
                p.message
            } catch (e: Exception) {
                Log.e(TAG, "installing ${reader.label} failed", e)
                "${reader.label} couldn't be installed."
            }
            if (problem != null) finished?.invoke(problem)
        }, "install").start()
    }

    private class Problem(message: String) : Exception(message)

    private fun download(context: Context, reader: Reader, say: (String) -> Unit): File {
        val url = reader.url ?: throw Problem("Switchboard can't install ${reader.label}.")
        say("Downloading ${reader.label}.")
        val file = File(context.cacheDir, "${reader.id}.apk")
        try {
            val c = URL(url).openConnection() as HttpURLConnection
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
            Log.e(TAG, "downloading ${reader.label} failed", e)
            throw Problem("${reader.label} couldn't be downloaded. Check that the BrailleSense is connected to the internet.")
        }
        return file
    }

    /** Why [apk] isn't [reader]'s own, new enough for Switchboard; null if it is. */
    private fun check(context: Context, reader: Reader, apk: File): String? {
        val info = context.packageManager.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
        if (info == null || info.packageName != reader.pkg || signer(info) != reader.cert) {
            return "The ${reader.label} that was downloaded isn't ${reader.label}'s own, so it wasn't installed."
        }
        if (info.longVersionCode < reader.minVersion) {
            return "This version of ${reader.label} can't use the BrailleSense's braille, so it wasn't installed."
        }
        return null
    }

    private fun signer(info: PackageInfo): String? {
        val cert = info.signingInfo?.apkContentsSigners?.firstOrNull() ?: return null
        return MessageDigest.getInstance("SHA-256").digest(cert.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private fun commit(context: Context, reader: Reader, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(reader.pkg)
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
        apk.delete()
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
