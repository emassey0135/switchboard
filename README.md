# Switchboard

Lets Backtalk or SandFly read Android apps on the HIMS BrailleSense 7, using the BrailleSense's own braille keyboard
and display, while HIMS's own apps, and other apps that speak for themselves, keep working as they do. You choose
which screen reader reads Android apps: [Backtalk](https://github.com/trypsynth/backtalk),
[SandFly](https://github.com/aaron-gh/SandFly), or the BrailleSense's own Mobile Screen Reader. It needs no root.

Switchboard is an independent project. It isn't made, supported or endorsed by HIMS or Selvas Healthcare.

**It's early:** it works on the BrailleSense it has been tried on. There is no numbered release yet, but each change is
built as the [dev pre-release](https://github.com/emassey0135/switchboard/releases/tag/dev), and setting it up needs a
computer.

## What it does

- **The BrailleSense's keys and display for Backtalk or SandFly.** In Android apps, the braille keyboard is their
  braille display's keyboard: their own braille commands apply, Backspace is dot 7 and Enter dot 8, the right scroll
  keys pan, the left ones move by item, and touching a cell with a Cursor button held routes there. Their braille
  shows on the BrailleSense's display, cursor included. Backspace with Enter and G toggles their braille grade (Space
  with G is still the BrailleSense's own), Backspace with Enter and R opens Android's recent apps (F1 with F4 is still
  the BrailleSense's task list), and Space with R puts their line back on the display.
- **HIMS's own apps as they are.** In HIMS's apps, apps made for the BrailleSense, the task list and global options,
  every key and the display are left to the BrailleSense, and a step aside script keeps Backtalk or SandFly quiet
  there. The BrailleSense's system keys always work.
- **Choosing the screen reader.** Switchboard, in the Programs menu, lists the three. Choosing one does whatever it
  still needs: downloads and installs it, asks it to let Switchboard be its display (with the Mobile Screen Reader on
  to answer), turns it on, and offers its step aside script. The BrailleSense turns its Mobile Screen Reader back on as
  it starts; Switchboard turns it off again once Backtalk or SandFly is ready, including on the lock screen. If one
  never connects after a restart, the Mobile Screen Reader is left on by itself.

## The QWERTY keyboard

The BrailleSense handles its QWERTY keyboard itself, before any screen reader gets the keys, and keeps some of them:
the F keys, the Windows key (letting go of it goes to the BrailleSense's home screen, even after Windows with
another key), Alt with Tab, and Ctrl or Alt with a letter, which it turns into the braille keyboard's Enter or
Backspace with that letter. Switchboard can't change this. Every other key reaches the screen reader, so with SandFly
the keyboard works well with these settings, in SandFly settings > Keyboard shortcuts:

- **Choose a keymap**: VoiceOver keymap.
- **Choose SandFly key**: Insert, next to Delete at the right end of the top row. The VoiceOver keymap's usual Ctrl with Alt
  doesn't work.
- **Arrow key navigation**: on. Up with Right Arrow or Left Arrow then selects the next or previous reading control,
  and Up or Down Arrow adjusts it, without the Windows key that the VoiceOver keymap uses.

Shortcuts of Insert with letters, Space, Backspace and arrows work, with Shift or Ctrl too, but not Insert with Ctrl
or Alt and a letter. Backtalk's keyboard commands use Alt or Search (the Windows key) with other keys, so few of them
work; typing works as usual.

Fn with Delete puts the BrailleSense to sleep, as its power button does.

## Setting up

Until there is an installer, a computer with adb does this once, after installing Switchboard:

```sh
adb shell pm grant com.extra.han.switchboard android.permission.WRITE_SECURE_SETTINGS
adb shell appops set com.extra.han.switchboard REQUEST_INSTALL_PACKAGES allow
```

The first lets it change which screen reader is on, the second lets it install Backtalk or SandFly (Android otherwise
asks you to allow it in Settings). Android 13 and later also keep an app that wasn't installed from an app store from
being a screen reader until you allow it: if Switchboard says Android turned the screen reader off, choose Allow
restricted settings in its App info, which Switchboard opens.

To go back to the BrailleSense as it came, choose Mobile Screen Reader in Switchboard.

## Building

Switchboard builds with Gradle and JDK 21: `./gradlew assembleDebug`. Its screens and its use of the BrailleSense's
keys, speech and cells are drawn on the [BrailleSense SDK](https://github.com/emassey0135/braillesense-sdk), a git
submodule: clone with `git clone --recurse-submodules`, or run `git submodule update --init` in a clone made without
it. The SDK builds liblouis with the Android NDK. GitHub Actions builds each push, signs it with Switchboard's release
key, and publishes it as the "dev" pre-release; each version tag is published as a release.

## License

Switchboard is under the [Apache License 2.0](LICENSE).
