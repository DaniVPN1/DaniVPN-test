package dev.cluvex.zedsecure.brand

import dev.cluvex.zedsecure.platform.AppInfo
import dev.cluvex.zedsecure.platform.currentTimeMillis

/**
 * Every Dan.vpn brand constant lives here.
 *
 * [REPO_SLUG] is the public Dan.vpn repository: the in-app update checker, the announcement
 * feed and the free configs all follow it.
 */
object BrandConfig {
    const val APP_NAME = "Dan.vpn"

    /** GitHub "owner/repo" that hosts releases and announcement.json. */
    const val REPO_SLUG = "Danvpn2/Dan.vpn"

    const val REPO_URL = "https://github.com/$REPO_SLUG"
    const val RELEASES_URL = "$REPO_URL/releases"
    const val ANNOUNCEMENT_URL = "https://raw.githubusercontent.com/$REPO_SLUG/main/announcement.json"

    /** Renewal and support both go to the bot. */
    const val BOT_URL = "https://t.me/Dan_VPN2_bot"
    const val RENEW_URL = BOT_URL
    const val SUPPORT_URL = BOT_URL
    const val CHANNEL_URL = "https://t.me/V2RayConfing7"

    /**
     * Free configs group, edited from docs/configs/ (GitHub Pages admin). Never shown in the UI.
     * The file is encrypted: base64(12-byte IV || AES-256-GCM ciphertext+tag), AAD [FREE_CONFIGS_AAD].
     */
    const val FREE_CONFIGS_URL = "https://raw.githubusercontent.com/$REPO_SLUG/main/free_configs.enc"
    const val FREE_CONFIGS_AAD = "dan-free-v1"
    const val FREE_GROUP_ID = "dani-free-configs"

    /** Group name the operator's own (locked) servers are shown under. */
    const val BUILTIN_GROUP_NAME = "Dan.vpn"
    const val BUILTIN_ID_PREFIX = "builtin-"
    const val BUILTIN_SUBSCRIPTION_PREFIX = "builtin-sub-"
    const val BUILTIN_ASSETS_SUBSCRIPTION_ID = "builtin-assets"

    /**
     * Operator subscription links, added on first launch, refreshed automatically,
     * shown as the locked "Dan.vpn" group. Users cannot see, share, edit or delete them.
     */
    val BUILTIN_SUBSCRIPTIONS: List<String> = listOf()

    /** Bundled configs: app/src/main/assets/builtin/builtin_configs.txt and *.ovpn there. */
    const val BUILTIN_ASSETS_DIR = "builtin"
    const val BUILTIN_CONFIGS_FILE = "builtin/builtin_configs.txt"

    /** Panels that key on a v2rayNG token keep working (upstream sent v2rayNG/3.3.0). */
    const val V2RAYNG_COMPAT_VERSION = "3.3.0"

    val userAgent: String get() = "Dan.vpn/${AppInfo.versionName}"

    /** Warning thresholds for the subscription status line. */
    const val WARN_DAYS = 7
    const val CRITICAL_DAYS = 3
    const val WARN_DATA_FRACTION = 0.25
    const val CRITICAL_DATA_FRACTION = 0.10

    /** yyyy-MM-dd (UTC) for file names, without a platform date library. */
    fun dateStamp(millis: Long = currentTimeMillis()): String {
        val days = millis.floorDiv(86_400_000L)
        // Howard Hinnant's civil_from_days
        val z = days + 719468
        val era = z.floorDiv(146097L)
        val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        var y = yoe + era * 400
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        if (m <= 2) y += 1
        fun two(v: Long) = if (v < 10) "0$v" else "$v"
        return "$y-${two(m)}-${two(d)}"
    }
}
