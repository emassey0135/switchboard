package dev.emassey0135.switchboard

import android.os.IBinder
import fyi.quin.backtalk.braille.IBrailleDisplay
import fyi.quin.backtalk.braille.IBrailleDisplayHost

/** The BrailleSense as a braille display for Backtalk ([BrailleSenseDisplay]), through Backtalk's API. */
internal class BacktalkDisplayService : BrailleSenseDisplay() {
    private val display = object : IBrailleDisplay.Stub() {
        override fun onHostConnected(h: IBrailleDisplayHost) {
            hostConnected(object : Host {
                override fun start(name: String, cellCount: Int) = h.start(name, cellCount)
                override fun stop() = h.stop()
                override fun brailleKeys(dots: Int, space: Boolean) = h.brailleKeys(dots, space)
                override fun command(name: String, argument: Int) = h.command(name, argument)
            })
        }
        override fun showCells(cells: ByteArray) = this@BacktalkDisplayService.showCells(cells)
    }

    override fun display(): IBinder = display

    override val reader: Reader = Reader.BACKTALK
}
