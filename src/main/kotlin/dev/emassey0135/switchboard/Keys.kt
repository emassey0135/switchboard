package dev.emassey0135.switchboard

import dev.emassey0135.braillesense.input.Chords

/** What a key on the BrailleSense does for Backtalk or SandFly. */
internal sealed interface KeyAction {
    /** Braille keys pressed together: the screen reader runs its own command for them, or types. */
    data class Braille(val dots: Int, val space: Boolean) : KeyAction

    /** One of the screen reader's braille display commands, by its name without `CMD_`. */
    data class Command(val name: String, val argument: Int = 0) : KeyAction

    /** The screen reader's line back on the display. */
    data object Redraw : KeyAction
}

/**
 * The BrailleSense's keys as a braille display's, for Backtalk or SandFly: their own braille commands apply, as on any
 * other display, so the dots go through as they are, Backspace as dot 7 and Enter as dot 8. The right scroll keys pan,
 * and the left ones move by item, as the rocker keys beside many displays' cells do with TalkBack. A key that isn't one
 * of those (a function key, Control, Alt, the cursor keys) is left to the device, which turns it into an Android key
 * (F3 is Tab, F4 Escape).
 *
 * Space with G is the BrailleSense's own grade, which its system UI changes whatever happens here, and the BrailleSense
 * has three (contracted, uncontracted and computer braille) where these two have two; so their grade has a chord of
 * its own that neither uses: Backspace with Enter and G.
 *
 * Space with R puts the screen reader's line back on the display ([KeyAction.Redraw]), as it does on the BrailleSense,
 * where HIMS's system UI also sends it itself after a message (the grade, the time) and on unlocking. Backtalk and
 * SandFly have recent apps on it, so recent apps is Backspace with Enter and R, which neither uses.
 */
internal object Keys {
    private const val DOTS_1_TO_6 = Chords.DOT1 or Chords.DOT2 or Chords.DOT3 or Chords.DOT4 or Chords.DOT5 or Chords.DOT6
    private const val BRAILLE = DOTS_1_TO_6 or Chords.DOT7 or Chords.DOT8 or Chords.SPACE
    private const val G = Chords.DOT1 or Chords.DOT2 or Chords.DOT4 or Chords.DOT5
    private const val R = Chords.DOT1 or Chords.DOT2 or Chords.DOT3 or Chords.DOT5
    /** Backspace with Enter and G: the screen reader's own braille grade. */
    const val GRADE_CHORD: Int = Chords.BACKSPACE or Chords.ENTER or G
    /** Backspace with Enter and R: Android's recent apps (the BrailleSense's own task list is F1 with F4). */
    const val RECENTS_CHORD: Int = Chords.BACKSPACE or Chords.ENTER or R
    /** Space with R: the line back on the display. */
    const val REDRAW_CHORD: Int = Chords.SPACE or R

    /** What [chord], the raw chord `han_brailleinput` reports, does; null to leave it to the device. */
    fun action(chord: Int): KeyAction? {
        if (chord == 0) return null
        when (chord) {
            GRADE_CHORD -> return KeyAction.Command("TOGGLE_BRAILLE_GRADE")
            RECENTS_CHORD -> return KeyAction.Command("GLOBAL_RECENTS")
            REDRAW_CHORD -> return KeyAction.Redraw
            Chords.SCROLL_RIGHT_UP -> return KeyAction.Command("NAV_PAN_UP")
            Chords.SCROLL_RIGHT_DOWN -> return KeyAction.Command("NAV_PAN_DOWN")
            Chords.SCROLL_LEFT_UP -> return KeyAction.Command("NAV_ITEM_PREVIOUS")
            Chords.SCROLL_LEFT_DOWN -> return KeyAction.Command("NAV_ITEM_NEXT")
        }
        if (chord and BRAILLE.inv() != 0) return null
        return KeyAction.Braille(Chords.dots(chord, eight = true), chord and Chords.SPACE != 0)
    }

    /** The 6 reports its physical routing buttons in the first field of an ordinary press. */
    fun press(data: String?, sixCells: Int?): KeyAction? {
        val chord = chordOf(data)
        if (sixCells != null) {
            val key = data?.substringBefore(' ')?.toIntOrNull() ?: return null
            if (key in 352 until 352 + sixCells) return KeyAction.Command("ROUTE", key - 352)
            when (chord) {
                Chords.SPACE or Chords.DOT1 -> return KeyAction.Command("NAV_ITEM_PREVIOUS")
                Chords.SPACE or Chords.DOT4 -> return KeyAction.Command("NAV_ITEM_NEXT")
            }
        }
        return chord?.let(::action)
    }

    /** The raw chord in a `han_brailleinput` press's text, `"keycode meta chord"`; null if it isn't one. */
    fun chordOf(data: String?): Int? = data?.split(' ')?.getOrNull(2)?.toIntOrNull()
}
