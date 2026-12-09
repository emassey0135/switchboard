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
- **What is in front**: usage stats (`appops set dev.emassey0135.switchboard GET_USAGE_STATS allow` over adb) give it.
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
- **Space with G changes the braille table** (system command 30). The user wants Backtalk or SandFly to get it, or
  their braille table kept in step with the BrailleSense's.

## Trying it out

`ProbeService` (debug, started over adb, see its KDoc) logs each chord under `SwitchboardProbe` with the app in front,
and can take chords for 20 seconds.
