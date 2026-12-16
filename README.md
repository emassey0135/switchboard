# Switchboard

Lets Backtalk or SandFly read Android apps on the full-size HIMS BrailleSense 6 and the BrailleSense 7, using the
BrailleSense's own braille keyboard and display, while HIMS's own apps, and other apps that speak for themselves, keep working as they do. You choose
which screen reader reads Android apps: [Backtalk](https://github.com/trypsynth/backtalk),
[SandFly](https://github.com/aaron-gh/SandFly), or the BrailleSense's own Mobile Screen Reader. It needs no root.

Switchboard is an independent project. It isn't made, supported or endorsed by HIMS or Selvas Healthcare.

You set it up once, from a Mac, Windows or Linux computer, with Switchboard Setup.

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

## BrailleSense 6

The H632B needs Android 12 and the Mobile Screen Reader package `com.selvashc.screenreader`.
On this model, Switchboard Setup grants usage access so Switchboard can tell which app is in front.
It reads Android activity events locally and keeps the last foreground package in memory. The 7
gets this information from HIMS's system UI and needs no usage access.

Use the physical button above a cell to route the cursor. Space with dot 1 or dot 4 moves to the
previous or next item. For typing, use a Backtalk build that includes
[the hardware braille keyboard fix](https://github.com/trypsynth/backtalk/pull/516).

HIMS's update 9.0.85194 locks the 6's settings to apps signed with HIMS's key, so on a 6 that has it, Backtalk
and SandFly's braille table doesn't follow the one chosen in Global Options.

### BrailleSense 6 Mini (H620B)

The Mini uses the same Android 12 packages and settings as the H632B. Its 20 routing buttons send the same codes as
the first 20 on the full-size model. Tried on a Mini: the display measures 20 cells, the routing buttons send
352 to 371, and Switchboard hands the keys and display to HIMS's apps and back.

## The QWERTY keyboard

The BrailleSense handles its QWERTY keyboard itself, before any screen reader gets the keys, and keeps some of them:
the F keys, the Windows key (letting go of it goes to the BrailleSense's home screen, even after Windows with
another key), Alt with Tab, and Ctrl or Alt with a letter, which it turns into the braille keyboard's Enter or
Backspace with that letter. Switchboard can't change this. Every other key reaches the screen reader, so with SandFly
the keyboard works well with these settings, in SandFly settings > Keyboard shortcuts:

- **Choose a keymap**: VoiceOver keymap.
- **Choose SandFly key**: Insert, next to Delete at the right end of the top row. The VoiceOver keymap's usual Ctrl
  with Alt doesn't work.
- **Arrow key navigation**: on. Up with Right Arrow or Left Arrow then selects the next or previous reading control,
  and Up or Down Arrow adjusts it, without the Windows key that the VoiceOver keymap uses.

Shortcuts of Insert with letters, Space, Backspace and arrows work, with Shift or Ctrl too, but not Insert with Ctrl
or Alt and a letter. Backtalk's keyboard commands use Alt or Search (the Windows key) with other keys, so few of them
work; typing works as usual.

Fn with Delete puts the BrailleSense to sleep, as its power button does.

## Setting up

You need a supported BrailleSense, a Mac, Windows or Linux computer connected to the internet, and a USB cable that carries
data. Download Switchboard Setup for your computer:

- [Mac](https://github.com/emassey0135/switchboard/releases/latest/download/switchboard-setup-macos.dmg)
  (Apple silicon and Intel)
- [Windows (x86_64)](https://github.com/emassey0135/switchboard/releases/latest/download/switchboard-setup-windows-x64.exe)
  (most PCs), or
  [Windows on ARM64](https://github.com/emassey0135/switchboard/releases/latest/download/switchboard-setup-windows-arm64.exe)
- [Linux (x86_64)](https://github.com/emassey0135/switchboard/releases/latest/download/switchboard-setup-linux-x86_64)
  (most PCs), or
  [Linux on ARM64](https://github.com/emassey0135/switchboard/releases/latest/download/switchboard-setup-linux-aarch64)

Switchboard Setup isn't signed yet, so your computer may warn you the first time you open it. On a Mac, copy it to
Applications, and if macOS says it can't check it, choose Open Anyway beside it in System Settings, Privacy and
Security. On Windows, choose More info, then Run anyway; it needs Microsoft's WebView2, which Windows 11 has. On Linux,
let it run with `chmod +x switchboard-setup-linux-*`; it needs WebKitGTK 4.1 (`webkit2gtk-4.1` on Arch Linux,
`libwebkit2gtk-4.1-0` on Debian and Ubuntu, `webkit2gtk4.1` on Fedora), and on ARM, your distribution's adb. It is made
to be used with a screen reader, and says setup's progress as it goes.

1. **Turn on USB debugging on the BrailleSense,** once: in Settings, choose Android System Settings, at the bottom.
   Open About tablet, and press Enter on Build number seven times. Then, under System, open Developer options, and turn
   on USB debugging. The Mobile Screen Reader reads all of these.
2. **Connect the BrailleSense** to the computer, and open Switchboard Setup. It finds the BrailleSense by itself. When
   the BrailleSense asks whether to allow USB debugging from this computer, choose Allow. On Linux, if it says the
   computer isn't allowed to use the BrailleSense yet, choose the button to allow it; on Windows, if it says Windows
   needs a driver, choose the button to install it.
3. **Choose the screen readers to install,** Backtalk, SandFly or both, and which reads Android apps: one of them, or
   the Mobile Screen Reader. You can switch later in Switchboard, in the Programs menu.
4. **Choose Set up Switchboard,** and keep the BrailleSense connected and unlocked until setup says it is complete.

Switchboard Setup downloads Switchboard and the screen readers on the computer, so the BrailleSense needn't be online,
and installs them; installed from a computer, they also don't need Android's "Allow restricted settings". It gives
Switchboard the two permissions only a computer can give: changing which screen reader is on, and installing apps. Then
Switchboard finishes on the BrailleSense, as when you choose a screen reader in it: Backtalk or SandFly asks whether
Switchboard may be its braille display, which the Mobile Screen Reader reads (choose **Allow**), and then whether to
install its step aside script (choose **Install**).

**Updates:** Switchboard checks for a newer version each time you open it, and asks whether to install it. Backtalk and
SandFly update themselves. Running Switchboard Setup again also updates Switchboard, and the screen readers you choose.

**Removing Switchboard:** Switchboard Setup's Remove Switchboard turns the Mobile Screen Reader back on and removes
Switchboard; Backtalk and SandFly stay installed. To keep Switchboard but go back to the BrailleSense's own screen
reader, choose Mobile Screen Reader in Switchboard.

## Building

Switchboard builds with Gradle and JDK 21: `./gradlew assembleDebug`. Its screens and its use of the BrailleSense's
keys, speech and cells are drawn on the [BrailleSense SDK](https://github.com/emassey0135/braillesense-sdk), a git
submodule: clone with `git clone --recurse-submodules`, or run `git submodule update --init` in a clone made without
it. The SDK builds liblouis with the Android NDK.

Switchboard Setup, in `setup`, is a [Tauri](https://tauri.app) app: its window is in `setup/ui`, and the work is done in
Rust, in `setup/src-tauri`. With Rust, and on Linux WebKitGTK 4.1's development package, install Tauri's command-line
tool with `cargo install tauri-cli --version "^2"`, then run `cargo tauri dev` in `setup` to try it, or `cargo tauri
build` to build it.

GitHub Actions builds each push: Switchboard, signed with its release key, and Switchboard Setup for each system. It
publishes them as the "dev" pre-release, and each version tag as a release.

## License

Switchboard is under the [Apache License 2.0](LICENSE).
