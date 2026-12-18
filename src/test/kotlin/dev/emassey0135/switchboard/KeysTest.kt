package dev.emassey0135.switchboard

import dev.emassey0135.braillesense.input.Chords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeysTest {
    @Test fun dotsGoThroughAsTheyAre() {
        assertEquals(KeyAction.Braille(0x01, false), Keys.action(Chords.DOT1))
        assertEquals(KeyAction.Braille(0x08, true), Keys.action(Chords.SPACE or Chords.DOT4))
        assertEquals(KeyAction.Braille(0x1b, true), Keys.action(0xD800 or Chords.SPACE)) // Space-G: dots 1, 2, 4, 5
    }

    @Test fun backspaceAndEnterAreDotsSevenAndEight() {
        assertEquals(KeyAction.Braille(0x40, false), Keys.action(Chords.BACKSPACE))
        assertEquals(KeyAction.Braille(0x80, false), Keys.action(Chords.ENTER))
        assertEquals(KeyAction.Braille(0x9b, false), Keys.action(Chords.ENTER or 0xD800)) // Enter-G: next graphic
    }

    @Test fun spaceAloneIsTheSpaceBar() {
        assertEquals(KeyAction.Braille(0, true), Keys.action(Chords.SPACE))
    }

    @Test fun backspaceEnterGIsTheirGrade() {
        assertEquals(KeyAction.Command("TOGGLE_BRAILLE_GRADE"), Keys.action(Keys.GRADE_CHORD))
    }

    @Test fun rightScrollKeysPanAndLeftOnesMoveByItem() {
        assertEquals(KeyAction.Command("NAV_PAN_UP"), Keys.action(Chords.SCROLL_RIGHT_UP))
        assertEquals(KeyAction.Command("NAV_PAN_DOWN"), Keys.action(Chords.SCROLL_RIGHT_DOWN))
        assertEquals(KeyAction.Command("NAV_ITEM_PREVIOUS"), Keys.action(Chords.SCROLL_LEFT_UP))
        assertEquals(KeyAction.Command("NAV_ITEM_NEXT"), Keys.action(Chords.SCROLL_LEFT_DOWN))
    }

    @Test fun spaceRRedrawsAndBackspaceEnterRIsRecentApps() {
        assertEquals(KeyAction.Redraw, Keys.action(0xBC00))
        assertEquals(KeyAction.Command("GLOBAL_RECENTS"), Keys.action(0xBC00 - Chords.SPACE + Chords.BACKSPACE + Chords.ENTER))
    }

    @Test fun otherKeysAreLeftToTheDevice() {
        assertNull(Keys.action(Chords.F3))
        assertNull(Keys.action(Chords.F3 or Chords.SPACE))
        assertNull(Keys.action(Chords.F4))
        assertNull(Keys.action(Chords.CONTROL or Chords.DOT1))
        assertNull(Keys.action(0))
    }

    @Test fun miniAssumesTheFirstTwentyRoutingButtonsOfTheSix() {
        val cells = sixCells("H620B")
        assertEquals(20, cells)
        for (cell in 0..19) {
            assertEquals(KeyAction.Command("ROUTE", cell), Keys.press("${352 + cell} 0 0", cells))
        }
        assertNull(Keys.press("372 0 0", cells))
        assertNull(Keys.press("383 0 0", cells))
    }

    @Test fun physicalRoutingOnTheSix() {
        assertEquals(32, sixCells("H632B"))
        assertNull(sixCells("H732B"))
        assertNull(sixCells("unknown"))
        // A 6 not known yet routes as the full-size one does.
        assertEquals(32, sixCells("H699X"))
        for (cell in 0..31) {
            val press = "${352 + cell} 0 0"
            assertEquals(KeyAction.Command("ROUTE", cell), Keys.press(press, sixCells("H632B")))
            assertNull(Keys.press(press, null))
        }
        assertNull(Keys.press("351 0 0", 32))
        assertNull(Keys.press("384 0 0", 32))
        assertNull(Keys.press(null, 32))
    }

    @Test fun chordsOnTheSixGoToTheScreenReaderAsOnTheSeven() {
        // Space with dot 1 and dot 4 are the screen reader's previous and next line on both.
        assertEquals(KeyAction.Braille(1, true), Keys.press("19 0 12288", 32))
        assertEquals(KeyAction.Braille(8, true), Keys.press("20 0 24576", 32))
        assertEquals(KeyAction.Braille(8, true), Keys.press("20 0 24576", null))
        assertEquals(KeyAction.Braille(1, false), Keys.press("0 0 4096", 32))
    }

    @Test fun theChordIsTheThirdNumberOfAPress() {
        assertEquals(24576, Keys.chordOf("20 0 24576"))
        assertNull(Keys.chordOf(null))
        assertNull(Keys.chordOf("long"))
    }

    @Test fun hImsAppsAreTheirOwn() {
        assertTrue(Apps.isNative("com.selvashc.launcher"))
        assertTrue(Apps.isNative("com.jawon.han.notepad"))
        assertTrue(Apps.isNative("com.extra.han.lumenna"))
        assertFalse(Apps.isNative("com.android.settings"))
        assertFalse(Apps.isNative("com.selvashc.defaultinstaller"))
        assertFalse(Apps.isNative("com.infrawaretech.office"))
        assertFalse(Apps.isNative("io.github.aaron_gh.sandfly"))
    }
}
