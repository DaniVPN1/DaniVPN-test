package dev.cluvex.zedsecure.brand

import dev.cluvex.zedsecure.data.config.ConfigRepository
import dev.cluvex.zedsecure.data.net.NetworkInfoRepository
import dev.cluvex.zedsecure.data.net.PingCoordinator
import dev.cluvex.zedsecure.platform.KeyValueStore
import kotlinx.coroutines.delay

/**
 * Keeps the operator's locked "Dan.vpn" group in sync:
 *  - bundled profiles from assets/builtin (OpenVPN files + share links),
 *  - subscription links from [BrandConfig.BUILTIN_SUBSCRIPTIONS].
 * After the first sync on a fresh install it pings the group and selects the fastest server.
 */
object BuiltinServers {
    private const val KEY_AUTOPICKED = "dani_builtin_autopicked"
    private const val KEY_ASSETS_SIGNATURE = "dani_builtin_assets_sig"

    fun subscriptionIdFor(url: String): String {
        var h = 1125899906842597L
        url.trim().forEach { h = 31 * h + it.code }
        val hex = (h and Long.MAX_VALUE).toString(16)
        return BrandConfig.BUILTIN_SUBSCRIPTION_PREFIX + hex
    }

    /**
     * @param assets display name to config text, read from the app's bundled assets.
     */
    suspend fun sync(
        repository: ConfigRepository,
        store: KeyValueStore,
        assets: List<Pair<String, String>>,
        delayUrl: String = "",
    ) {
        val keep = HashSet<String>()

        assets.forEach { (_, text) ->
            runCatching {
                if (dev.cluvex.zedsecure.domain.config.OvpnConfig.looksLikeOvpn(text)) {
                    BuiltinSecrets.remember(dev.cluvex.zedsecure.domain.config.OvpnConfig.inspect(text).host)
                } else {
                    BuiltinSecrets.remember(dev.cluvex.zedsecure.domain.config.ConfigParser.parse(text.trim()).address)
                }
            }
        }
        if (assets.isNotEmpty()) {
            val id = BrandConfig.BUILTIN_ASSETS_SUBSCRIPTION_ID
            keep += id
            repository.ensureBuiltinSubscription(id, BrandConfig.BUILTIN_GROUP_NAME, "")
            val signature = assets.joinToString("\u0000") { "${it.first}\u0001${it.second}" }.hashCode().toString()
            val present = repository.profiles.value.any { it.subscriptionId == id }
            if (!present || store.getString(KEY_ASSETS_SIGNATURE) != signature) {
                runCatching { repository.replaceBuiltinProfiles(id, assets) }
                    .onSuccess { store.putString(KEY_ASSETS_SIGNATURE, signature) }
            }
        }

        val subIds = BrandConfig.BUILTIN_SUBSCRIPTIONS.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            .map { url -> subscriptionIdFor(url) to url }
        subIds.forEach { (id, url) ->
            keep += id
            repository.ensureBuiltinSubscription(id, BrandConfig.BUILTIN_GROUP_NAME, url)
        }
        repository.pruneBuiltinSubscriptions(keep)
        if (keep.isEmpty()) return

        subIds.forEach { (id, _) ->
            val sub = repository.subscriptions.value.firstOrNull { it.id == id }
            val stale = sub == null || sub.lastUpdated == 0L ||
                dev.cluvex.zedsecure.platform.currentTimeMillis() - sub.lastUpdated > 6 * 3_600_000L
            if (stale) runCatching { repository.updateSubscription(id) }
        }

        if (!store.getBoolean(KEY_AUTOPICKED, false)) {
            autoPick(repository, store, delayUrl)
        }
    }

    /** Pings the built-in servers and selects the fastest one (fresh installs only). */
    private suspend fun autoPick(repository: ConfigRepository, store: KeyValueStore, delayUrl: String) {
        val builtin = repository.profiles.value.filter { it.isBuiltinGroup }
        if (builtin.isEmpty()) return
        // Point at a built-in server right away so the first tap connects to one.
        if (repository.activeProfile() == null) repository.setActive(builtin.first().id)
        delay(1_500)
        var finished = false
        PingCoordinator.start(
            profiles = builtin,
            useRealDelay = true,
            concurrency = 6,
            delayUrl = delayUrl.ifBlank { NetworkInfoRepository.DELAY_TEST_URL },
            chainConfig = repository::chainProbeConfig,
            clearPings = { repository.clearPings(it, persist = false) },
            detectCountry = false,
            onResult = { id, ms, cc -> repository.setPing(id, ms, cc, persist = false) },
            flush = { repository.flushProfiles() },
            onFinished = {
                finished = true
                val fastest = repository.profiles.value
                    .filter { it.isBuiltinGroup && (it.lastPingMs ?: 0) > 0 }
                    .minByOrNull { it.lastPingMs ?: Int.MAX_VALUE }
                val current = repository.activeProfile()
                if (fastest != null && (current == null || current.isBuiltinGroup)) {
                    repository.setActive(fastest.id)
                }
                if (fastest != null) store.putBoolean(KEY_AUTOPICKED, true)
            },
        )
        // Wait (bounded) so callers can sequence after the first pick.
        var waited = 0
        while (!finished && waited < 90_000) {
            delay(500); waited += 500
        }
    }
}
