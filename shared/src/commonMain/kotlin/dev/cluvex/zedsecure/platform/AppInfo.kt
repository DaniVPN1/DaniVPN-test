package dev.cluvex.zedsecure.platform

import kotlin.concurrent.Volatile
import kotlin.random.Random

object AppInfo {
    @Volatile
    var versionName: String = "3.0.9"

    /** Build number (Android versionCode); a release with the same name but a higher code is newer. */
    @Volatile
    var versionCode: Int = 0

    val userAgent: String get() = "Dan.vpn/$versionName"
}

object DeviceIdentity {
    @Volatile
    var id: String = ""
}

internal fun newId(): String = buildString {
    val hex = "0123456789abcdef"
    repeat(32) { append(hex[Random.nextInt(16)]) }
}
