package dev.emassey0135.switchboard

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import android.os.SystemClock
import android.util.Log
import dev.emassey0135.braillesense.BrailleSenseModel

/**
 * A BrailleSense 6's cells, which its routing keys count up to (352 over the first); null on any other model. The Mini
 * (H620B) has 20; the full-size H632B 32, which a 6 not known yet is taken to have too.
 */
internal fun sixCells(model: String?): Int? = when {
    !BrailleSenseModel.isSix(model) -> null
    model == "H620B" -> 20
    else -> 32
}

internal val sixCellCount: Int? get() = sixCells(Build.MODEL)
internal val isSix: Boolean get() = BrailleSenseModel.six

internal fun hasUsageAccess(context: Context): Boolean =
    context.getSystemService(AppOpsManager::class.java).checkOpNoThrow(
        AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName,
    ) == AppOpsManager.MODE_ALLOWED

/**
 * HIMS's system UI reports whether a native dialog is open on either model.
 * On the 7 it also reports which app is in front.
 *
 * The service can't run before the device is first unlocked after it starts, while Switchboard can, so it is bound
 * again whenever it is wanted and isn't there, until it is.
 */
internal class SystemUi(private val context: Context) {
    @Volatile private var binder: IBinder? = null
    private val systemPackage = if (isSix) "com.jawon.han.systemui" else "com.selvashc.systemui"
    private var bound = false
    private var triedAt = 0L

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) { binder = service }
        override fun onServiceDisconnected(name: ComponentName?) { binder = null }
    }

    @Synchronized fun bind() {
        if (bound) return
        triedAt = android.os.SystemClock.uptimeMillis()
        bound = try {
            context.bindService(Intent().setClassName(systemPackage, "$systemPackage.HanSystemUIService"), connection,
                Context.BIND_AUTO_CREATE)
        } catch (e: SecurityException) {
            false
        }
        if (bound) Log.d(TAG, "bound HIMS's system UI") else Log.w(TAG, "couldn't bind HIMS's system UI yet")
    }

    /** Binds again if the last try failed (before the device was unlocked), at most every [RETRY_MS]. */
    private fun ensureBound() {
        if (bound || android.os.SystemClock.uptimeMillis() - triedAt < RETRY_MS) return
        bind()
    }

    @Synchronized fun unbind() {
        triedAt = Long.MAX_VALUE / 2 // not again
        if (!bound) return
        bound = false
        binder = null
        runCatching { context.unbindService(connection) }
    }

    /** The package of the activity in front, or null if it can't be told. */
    fun topPackage(): String? =
        if (isSix) lastResumedPackage() else call(TOP_PACKAGE) { it.readString() }

    // The 6 has isShowingSystemDialog but no getTopActivityPackageName.
    private val activity = ForegroundActivity()

    @Synchronized private fun lastResumedPackage(): String? {
        val now = System.currentTimeMillis()
        val since = activity.since(now, SystemClock.elapsedRealtime())
        val usage = context.getSystemService(UsageStatsManager::class.java)
        val events = try {
            usage.queryEvents(since, now + 1)
        } catch (_: SecurityException) {
            null
        } ?: return null
        val event = UsageEvents.Event()
        while (events.hasNextEvent() && events.getNextEvent(event)) {
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED ->
                    activity.resumed(event.timeStamp, event.packageName, event.className)
                UsageEvents.Event.ACTIVITY_PAUSED ->
                    activity.paused(event.timeStamp, event.packageName, event.className)
            }
        }
        return activity.current
    }

    /** Whether one of HIMS's system dialogs is showing; true if it can't be told, so that keys are left alone. */
    fun dialogShowing(): Boolean = call(SYSTEM_DIALOG) { it.readInt() != 0 } ?: true

    private fun <T> call(code: Int, read: (Parcel) -> T): T? {
        ensureBound()
        val b = binder ?: return null
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESCRIPTOR)
            b.transact(code, data, reply, 0)
            reply.readException()
            read(reply)
        } catch (e: Exception) {
            Log.w(TAG, "system UI call $code failed", e)
            null
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private companion object {
        const val DESCRIPTOR = "com.jawon.han.systemui.IHanSystemUI"
        const val SYSTEM_DIALOG = 1 // isShowingSystemDialog
        const val TOP_PACKAGE = 9 // getTopActivityPackageName
        const val RETRY_MS = 2_000L
    }
}
