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
 */
internal class SystemUi(private val context: Context) {
    @Volatile private var binder: IBinder? = null
    private var bound = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) { binder = service }
        override fun onServiceDisconnected(name: ComponentName?) { binder = null }
    }

    fun bind() {
        if (bound) return
        bound = context.bindService(Intent().setClassName(PACKAGE, "$PACKAGE.HanSystemUIService"), connection,
            Context.BIND_AUTO_CREATE)
        if (!bound) Log.e(TAG, "couldn't bind HIMS's system UI")
    }

    fun unbind() {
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
    }
}
