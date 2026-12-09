# Switchboard

Lets Backtalk or SandFly read Android apps on the HIMS BrailleSense 7, using the BrailleSense's own braille keyboard
and display, while HIMS's own apps, and other apps that speak for themselves, keep working as they do. You choose
which screen reader reads Android apps: Backtalk, SandFly, or the BrailleSense's own Mobile Screen Reader. It needs no
root.

Switchboard is an independent project. It isn't made, supported or endorsed by HIMS or Selvas Healthcare.

**It is at an early stage:** what is here so far tries out how the BrailleSense behaves; nothing to use yet.

## Building

Switchboard builds with Gradle and JDK 21: `./gradlew assembleDebug`. Its screens and its use of the BrailleSense's
keys, speech and cells are drawn on the [BrailleSense SDK](https://github.com/emassey0135/braillesense-sdk), a git
submodule: clone with `git clone --recurse-submodules`, or run `git submodule update --init` in a clone made without
it. The SDK builds liblouis with the Android NDK.

## License

Switchboard is under the [Apache License 2.0](LICENSE).
