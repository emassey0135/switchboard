package dev.emassey0135.switchboard

import android.os.IBinder
import io.github.aaron_gh.sandfly.braille.IBrailleDisplay
import io.github.aaron_gh.sandfly.braille.IBrailleDisplayHost

/** The BrailleSense as a braille display for SandFly ([BrailleSenseDisplay]), through SandFly's API (0.8.0 and later). */
internal class SandFlyDisplayService : BrailleSenseDisplay() {
    private val display = object : IBrailleDisplay.Stub() {
        override fun onHostConnected(h: IBrailleDisplayHost) {
            hostConnected(object : Host {
                override fun start(name: String, cellCount: Int) = h.start(name, cellCount)
                override fun stop() = h.stop()
                override fun brailleKeys(dots: Int, space: Boolean) = h.brailleKeys(dots, space)
                override fun command(name: String, argument: Int) = h.command(name, argument)
            })
        }
        override fun showCells(cells: ByteArray) = this@SandFlyDisplayService.showCells(cells)
    }

    override fun display(): IBinder = display

    override val reader: Reader = Reader.SANDFLY
}
