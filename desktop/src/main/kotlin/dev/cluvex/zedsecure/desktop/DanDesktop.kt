package dev.cluvex.zedsecure.desktop

import dev.cluvex.zedsecure.brand.BrandConfig
import dev.cluvex.zedsecure.core.LogBus
import dev.cluvex.zedsecure.core.VpnManager
import dev.cluvex.zedsecure.data.config.ConfigRepository
import dev.cluvex.zedsecure.desktop.platform.DesktopKeyValueStore
import dev.cluvex.zedsecure.desktop.platform.DesktopSettings
import dev.cluvex.zedsecure.domain.model.AppLanguage
import dev.cluvex.zedsecure.domain.model.ConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Dan.vpn desktop wiring, same as the Android app: announcements + sponsors stores and the
 * encrypted free configs group (free_configs.enc), synced at start and after each connection.
 */
internal object DanDesktop {
    fun wire(configRepository: ConfigRepository, desktopSettings: DesktopSettings, background: CoroutineScope) {
        dev.cluvex.zedsecure.brand.DaniHub.repository = configRepository
        runCatching { dev.cluvex.zedsecure.brand.DaniAnnouncements.store = DesktopKeyValueStore("dani_brand") }
        runCatching { dev.cluvex.zedsecure.brand.DaniSponsors.store = DesktopKeyValueStore("dani_sponsors") }
        runCatching { dev.cluvex.zedsecure.brand.DaniForcedJoin.store = DesktopKeyValueStore("dani_forced_join") }
        runCatching { dev.cluvex.zedsecure.brand.DaniUpdateNotices.store = DesktopKeyValueStore("dani_updates") }
        System.getenv("DANI_ANNOUNCE_URL")?.takeIf { it.startsWith("https://") }?.let { dev.cluvex.zedsecure.brand.DaniAnnouncements.url = it }

        configRepository.freeConfigsKey = { freeConfigsKey() }
        System.getenv("DANI_FREE_URL")?.takeIf { it.startsWith("https://") }?.let { configRepository.freeConfigsUrl = it }

        background.launch {
            runCatching {
                desktopSettings.settings
                    .map { freeGroupNameFor(it.language) }
                    .distinctUntilChanged()
                    .collect { name ->
                        configRepository.freeGroupName = name
                        if (configRepository.subscriptions.value.any { it.id == BrandConfig.FREE_GROUP_ID }) {
                            configRepository.renameSubscription(BrandConfig.FREE_GROUP_ID, name)
                        }
                    }
            }
        }
        background.launch {
            delay(3_000)
            val added = runCatching { configRepository.syncFreeConfigs(force = true) }.getOrDefault(-1)
            val free = configRepository.profiles.value.count { it.subscriptionId == BrandConfig.FREE_GROUP_ID }
            val line = "I/Dan.vpn free configs sync: added=$added group=$free " +
                "sponsors=${dev.cluvex.zedsecure.brand.DaniSponsors.all.value.size} " +
                "active=${dev.cluvex.zedsecure.brand.DaniSponsors.active().size} " +
                "forcedJoin=${dev.cluvex.zedsecure.brand.DaniForcedJoin.config.value.enabled} " +
                "pending=${dev.cluvex.zedsecure.brand.DaniForcedJoin.pending().size}"
            LogBus.append(line)
            println(line)
        }
        background.launch {
            var counted = -1
            VpnManager.status.collect { s ->
                if (s.state == ConnectionState.Connected && s.sessionId != counted) {
                    counted = s.sessionId
                    background.launch {
                        delay(8_000)
                        runCatching { configRepository.syncFreeConfigs() }
                    }
                }
            }
        }
    }

    /** key = share1 XOR reversed(share2); the shares are baked in at build time by CI. */
    private fun freeConfigsKey(): ByteArray? {
        val a = DANI_FK1.takeIf { it.isNotEmpty() } ?: return null
        val b = DANI_FK2.takeIf { it.isNotEmpty() } ?: return null
        val s1 = runCatching { java.util.Base64.getDecoder().decode(a) }.getOrNull() ?: return null
        val s2 = runCatching { java.util.Base64.getDecoder().decode(b) }.getOrNull()?.reversedArray() ?: return null
        if (s1.size != 32 || s2.size != 32) return null
        val k = ByteArray(32) { (s1[it].toInt() xor s2[it].toInt()).toByte() }
        s1.fill(0); s2.fill(0)
        return k
    }

    private fun freeGroupNameFor(language: AppLanguage): String {
        val tag = language.tag ?: java.util.Locale.getDefault().language
        return when (tag) {
            "ru" -> "Бесплатные конфиги"
            "en", "es", "zh" -> "Free configs"
            else -> "کانفیگ‌های رایگان"
        }
    }
}
