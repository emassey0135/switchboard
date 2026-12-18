package dev.emassey0135.switchboard

/**
 * Usage events can arrive after a query covering their timestamp. Read again from the last
 * transition, including ties, even after an empty query. Never carry an app across a reboot.
 */
internal class ForegroundActivity {
    var current: String? = null
        private set
    private var screen: String? = null
    private var transition = 0L
    private var lastClock = 0L

    fun since(now: Long, uptime: Long): Long {
        val boot = now - uptime
        if (now < lastClock || transition < boot) {
            transition = boot
            current = null
            screen = null
        }
        lastClock = now
        return transition
    }

    fun resumed(time: Long, pkg: String, name: String?) {
        transition = time
        // Settings temporarily hosts Home while Android unlocks the user's storage.
        current = if (pkg == "com.android.settings" && name == "com.android.settings.FallbackHome") null else pkg
        screen = name
    }

    fun paused(time: Long, pkg: String, name: String?) {
        if (pkg == current && name == screen) {
            transition = time
            current = null
            screen = null
        }
    }
}
