package dev.emassey0135.switchboard

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Parcel
import android.util.Log

/**
 * HIMS's system UI (`com.selvashc.systemui.HanSystemUIService`, interface `com.jawon.han.systemui.IHanSystemUI`),
 * which knows the app in front and whether one of its own dialogs (the task list, a status message) is over it, as
 * the Mobile Screen Reader asks it. Reached by transaction number alone, as only these two are needed.
 *
 * The service can't run before the device is first unlocked after it starts, while Switchboard can, so it is bound
 * again whenever it is wanted and isn't there, until it is.
 */
internal class SystemUi(private val context: Context) {
    @Volatile private var binder: IBinder? = null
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
            context.bindService(Intent().setClassName(PACKAGE, "$PACKAGE.HanSystemUIService"), connection,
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
    fun topPackage(): String? = call(TOP_PACKAGE) { it.readString() }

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
        const val PACKAGE = "com.selvashc.systemui"
        const val DESCRIPTOR = "com.jawon.han.systemui.IHanSystemUI"
        const val SYSTEM_DIALOG = 1 // isShowingSystemDialog
        const val TOP_PACKAGE = 9 // getTopActivityPackageName
        const val RETRY_MS = 2_000L
    }
}
