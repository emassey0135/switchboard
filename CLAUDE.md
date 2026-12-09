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

Still to find: whether HIMS's apps work with the Mobile Screen Reader off; how system keys (F1-F4, the task list,
global options) arrive, so that Switchboard never takes them.

## Trying it out

`ProbeService` (debug, started over adb, see its KDoc) logs each chord under `SwitchboardProbe` with the app in front,
and can take chords for 20 seconds.
