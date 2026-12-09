package dev.emassey0135.switchboard

/**
 * Which apps are the BrailleSense's own: they speak and show braille themselves, and take their keys as the Android key
 * events the device makes of chords no one took, so Switchboard must leave every key to them. The same names as HIMS's
 * Mobile Screen Reader leaves alone: HIMS's and Selvas's apps, and apps made for the BrailleSense (com.extra.han is the
 * BrailleSense SDK's), with a few HIMS packages that are ordinary Android apps.
 */
internal object Apps {
    private val native = listOf(
        "com.jawon", "com.selvas", "com.infraware", "com.selvashc", "com.extra.han", "com.personal.han", "com.nattiq",
        "com.siloam.mobile.", "org.actlab.han", "kr.nise.iryo", "kr.ac.kaist.aailab",
    )
    private val android = setOf("com.selvashc.han.exchange", "com.selvashc.defaultinstaller")

    fun isNative(pkg: String): Boolean =
        !pkg.startsWith("com.infrawaretech.") && pkg !in android && native.any { pkg.startsWith(it) }
}
