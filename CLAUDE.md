# Switchboard

Notes for working on Switchboard. It bridges Backtalk's and SandFly's braille display APIs to the HIMS BrailleSense 7's
own braille keyboard (`han_brailleinput`) and cells (HIMS's output service), and switches which screen reader reads
Android apps, without root. It is the BrailleSense's counterpart to Satellite's hook on the Orbit (~/orbit,
satellite-hook's `KeypadDisplay`), but different enough to have its own name: no launcher, no patching. The
BrailleSense SDK (submodule, ~/projects/braillesense-sdk) holds the device's AIDL and clients; HIMS's apps were
decompiled only as a reference (kept outside the repository, never published).

## What the device does (found on an H732B, Android 15, 2026-12-09)

- **An app in the background gets every chord.** `han_brailleinput` (HanBrailleInputService in system_server) calls
  every registered callback for each chord (`zOnResponse |= onResponse(...)`), with no permission or foreground check,
  and injects a key event only if none answered true. A press arrives as `onResponse(-1, chord, "chord meta scan")`.
  The call is a blocking one from system_server, so an answer must be quick: reading usage stats per chord took 31 ms;
  keep what is in front cached.
- **HIMS's Mobile Screen Reader (com.selvashc.screenreader, `BrailleKeyManager`) has its own callback**, so it acts on
  every chord whatever another callback answers. While Backtalk or SandFly has the keys, it must be off.
- **What is in front, and HIMS's dialogs**: HIMS's system UI service (`com.selvashc.systemui/.HanSystemUIService`,
  `com.jawon.han.systemui.IHanSystemUI`, exported with no permission and no caller check) answers both, as the Mobile
  Screen Reader asks it: transaction 1 `isShowingSystemDialog` (true in the task list), 9 `getTopActivityPackageName`.
  Both together took about 4 ms. Global options is a screen of HIMS's launcher, so the launcher is in front then. Usage
  stats also work (`appops set ... GET_USAGE_STATS allow`) but take 31 ms and miss HIMS's dialogs.
- **Injected chords skip system key matching**: `injectKey` from the shell delivers F1+F4 as a plain chord, so system
  keys can only be tried by pressing them.
- **Space-O in an Android app is the Mobile Screen Reader's "show all options"**, which opens global options; with
  Backtalk or SandFly it goes to them, and global options stays on F3 with O.
- Injecting a chord from the shell reaches callbacks like a press: `service call han_brailleinput 1 i32 <chord> i32 0
  i32 0` (Space with dot 4 is 24576).

- **HIMS's apps don't need the Mobile Screen Reader**: with it off (taken out of enabled_accessibility_services over
  adb), the launcher, file manager, Notepad and the task list all worked; Android apps (Settings) were silent. Its
  process stays up but stops acting on chords.
- **System keys**: `com.jawon.han.key.HanSystemKey` (framework.jar) has the table: 164 chords, each delivered to
  callbacks as `onResponse(command, ...)` (command != -1) instead of as a chord, 14 of them also to the app. Function
  keys alone aren't all system keys: F1 is (command 92), F3 arrives as a plain Tab and F4 as Escape, Space with F3 is
  the previous item. F1 with F4 is command 3, F2 with F3 command 5. The Mobile Screen Reader also handles some
  commands itself (`BrailleGestureProcessor`), which would do nothing with it off.
- **Who acts on what** (2026-12-09, from HIMS's system UI, Mobile Screen Reader and input service): HIMS's system UI
  (`SystemKeyManager`) acts on every system command; the Mobile Screen Reader on none (it only matches touch gestures,
  negative codes, and sticky keys, 2037). So with it off, no system command goes dead: what goes dead is its own table of
  ordinary chords in non-HIMS apps (Space-1/4 previous/next item, Space-2/5 word, Space-1-2-3/4-5-6 top/bottom, Enter
  click, Space-E and F4 back, F3 and Space-F3 next/previous even in edit fields, Space-R re-read, Space-O options,
  Backspace/Enter with letters for previous/next heading, control, list, edit field and so on, Enter-1-2-4-5 read all,
  letters for first-letter navigation outside edit fields). That table is what Switchboard should give Backtalk or
  SandFly. A system command reaches callbacks only as its number, never also as a chord; the 14 pass-to-app ones are
  injected as a key if nothing takes the command. Systemui returns false for Space with a scroll key (2015-2018).
- **HIMS's own apps get their keys as injected key events**, made only if no callback takes the chord, so Switchboard
  must never take a chord while one is in front. The Mobile Screen Reader's list of native packages: names containing
  com.jawon, com.selvashc/com.selvas, com.infraware, plus com.extra.han, com.personal.han, com.nattiq,
  com.siloam.mobile., org.actlab.han, kr.nise.iryo, kr.ac.kaist.aailab (but com.infrawaretech.*,
  com.selvashc.han.exchange and com.selvashc.defaultinstaller count as third-party). It also leaves keys alone while an
  input method's window shows (except Tab).
- **Before any callback**: key lock (Home with Center) drops keys; scroll keys alone are taken by the cell output
  service while the display has more lines to scroll, and are remapped by the scroll-button options; typing mode splits
  Space chords; F1 is Home's keycode, F2 HIMS's menu (0x7400), F3/Space-F3 Tab/Shift-Tab, F4 Escape.
- Systemui re-injects Space-R (0xBC00) after its status messages, so Switchboard sees it as a chord.
- **Dots 7 and 8 need HIMS's terminal mode**: with Eight Dot Mode off the cell service drops them from every cell,
  raw ones too, so Backtalk's cursor didn't show. `setTerminalScreenReaderCell(true)` on HIMS's output service
  (`TerminalCells`; kept out of the SDK, as it overrides the person's setting for the whole device) keeps them; HIMS's launcher turns it off in its onResume, and Switchboard turns it
  off when a HIMS app is in front.
- **HIMS's system UI sends Space-R itself** (`statusDisplay`, `injectKey(48128, 0, 48128)`) right after a system key
  that shows a message, such as Space-G; it looks exactly like a press, so Switchboard ignores Space-R within 1.5 s of
  a system key. Passed on, Backtalk took it as recent apps.
- **Before the first unlock after a start**, Android only runs apps marked direct-boot aware. Switchboard wasn't, so
  on the lock screen Backtalk had no display while HIMS had turned its Mobile Screen Reader back on: both acted on the
  keys, and a password couldn't be typed (2026-12-09). The display services and the boot receiver are direct-boot
  aware now, its settings in device-protected storage (moved there from the ordinary storage once unlocked), and
  Backtalk binds such a display before unlock. HIMS's output service and system UI are persistent system apps that run
  then too. The Mobile Screen Reader is only turned off once the chosen reader has connected; if it hasn't 45 s after
  LOCKED_BOOT_COMPLETED, the reader is turned off and the Mobile Screen Reader left alone (`Reader.fallBack`).
- **Android's restricted settings block a screen reader Switchboard installs** (Android 13+): SandFly, installed
  through Switchboard's PackageInstaller session (packageSource 0), was turned off right after being turned on
  (`appops get io.github.aaron_gh.sandfly ACCESS_RESTRICTED_SETTINGS` showed deny with a reject time); Backtalk, installed
  over adb, wasn't. The person allows it in the app's App info, "Allow restricted settings" (or over adb, `appops set
  ... ACCESS_RESTRICTED_SETTINGS allow`). Switchboard notices the reader turned off, puts the Mobile Screen Reader back,
  and opens App info. SandFly's first start also showed its tutorial over its display question, which closed at once;
  a question back within 2 s is asked again.
- **Space with G changes the braille grade** (system command 30, systemui `changeViewInputGrade`), whatever Switchboard
  does. The user wants Backtalk or SandFly to get it, or
  their braille table kept in step with the BrailleSense's.

## The BrailleSense 6 (found on a Mini, H620B, Android 12, HIMS's apps 9.0.85194, 2026-12-16)

- The full-size H632B was brought up by Tamas Geczy; the Mini is the same software with 20 cells. `isSix` is the
  SDK's `BrailleSenseModel.six` (a model starting H6); `sixCells` gives the cells, 20 on the Mini, else 32.
- Its system UI is `com.jawon.han.systemui/.HanSystemUIService`, the same descriptor, but its interface ends at 8:
  1 is `isShowingSystemDialog` as on the 7, and nothing says the app in front. Switchboard reads usage events
  instead (`ForegroundActivity`), which Setup allows (`appops set ... GET_USAGE_STATS allow`).
- The Mobile Screen Reader is `com.selvashc.screenreader`, as on the 7 (an older `com.jawon.hanscreenreader` is
  installed too, and not in use).
- Routing buttons arrive as an ordinary press, key code 352 over the first cell (352 to 371 on the Mini).
- Since 9.0.85194 its settings provider answers only the system, the shell and apps signed with HIMS's key
  (`CallerSignatureGuard`), as the 7's does from firmware 1.5. There, as on a 7 with 1.5, the SDK follows its own
  copy of the Global Options (set with Space-O, its options form): Switchboard's own screens read by it, and the
  wait before putting the reader's line back after a HIMS message is its Message Display Time. The screen readers'
  braille tables are their own either way. Left alone: it is HIMS's to open.
- `han_brailleinput`'s calls past 4 are numbered differently from the 7's; Switchboard only registers (3).

## Its parts

- Package `com.extra.han.switchboard` (Kotlin namespace `dev.emassey0135.switchboard`): the BrailleSense only leaves
  the keys to its own apps, known by that name, and the step aside scripts treat it as one.
- `BrailleSenseDisplay` (with `BacktalkDisplayService`, `SandFlyDisplayService`): keys, cells, terminal mode, Space-R.
- `Reader`: which screen reader is on, switching with WRITE_SECURE_SETTINGS (`pm grant com.extra.han.switchboard
  android.permission.WRITE_SECURE_SETTINGS`); `ReaderGuard` and `BootReceiver` turn the Mobile Screen Reader back off.
- `SwitchboardActivity`, on the SDK's screens; `Installer` (download, signer check, PackageInstaller session);
  `ScriptProvider` and `assets/braillesense-step-aside.{js,lua}`; `BootReceiver` (the fallback after a start).
- With Backtalk on and no step aside script, Backtalk spoke over HIMS's apps (double speech).
