package dev.cluvex.zedsecure.di

import android.content.Context
import dev.cluvex.zedsecure.BuildConfig
import dev.cluvex.zedsecure.core.CoreProbe
import dev.cluvex.zedsecure.core.LogcatTail
import dev.cluvex.zedsecure.core.VpnManager
import dev.cluvex.zedsecure.core.XrayController
import dev.cluvex.zedsecure.data.assets.GeoAssetsRepository
import dev.cluvex.zedsecure.data.config.ConfigRepository
import dev.cluvex.zedsecure.data.settings.SettingsRepository
import dev.cluvex.zedsecure.domain.model.ConnectionState
import dev.cluvex.zedsecure.platform.AndroidKeyValueStore
import dev.cluvex.zedsecure.platform.AppInfo
import dev.cluvex.zedsecure.platform.DeviceIdentity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import libv2ray.Libv2ray

class AppContainer(context: Context) {
    val settingsRepository: SettingsRepository = SettingsRepository(context)
    val configRepository: ConfigRepository = ConfigRepository(AndroidKeyValueStore(context, "zed_configs"))

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
        dev.cluvex.zedsecure.brand.DaniHub.repository = configRepository
        runCatching { dev.cluvex.zedsecure.brand.DaniAnnouncements.store = AndroidKeyValueStore(context, "dani_brand") }
        runCatching { dev.cluvex.zedsecure.brand.DaniSponsors.store = AndroidKeyValueStore(context, "dani_brand") }
        runCatching { dev.cluvex.zedsecure.brand.DaniForcedJoin.store = AndroidKeyValueStore(context, "dani_brand") }
        runCatching { dev.cluvex.zedsecure.brand.DaniUpdateNotices.store = AndroidKeyValueStore(context, "dani_brand") }
        BuildConfig.DANI_ANNOUNCE_URL.takeIf { it.startsWith("https://") }?.let { dev.cluvex.zedsecure.brand.DaniAnnouncements.url = it }
        dev.cluvex.zedsecure.core.SshHostKeys.attach(AndroidKeyValueStore(context, "zed_ssh_keys"))

        AppInfo.versionName = BuildConfig.VERSION_NAME
        AppInfo.versionCode = BuildConfig.VERSION_CODE

        DeviceIdentity.id = runCatching {
            android.provider.Settings.Secure.getString(
                context.contentResolver,
                android.provider.Settings.Secure.ANDROID_ID,
            )
        }.getOrNull().orEmpty()

        dev.cluvex.zedsecure.data.net.AndroidMtuProbe.install(context)

        val connectivity = context.getSystemService(android.net.ConnectivityManager::class.java)
        VpnManager.deviceVpnProbe = { connectivity != null && anyVpnNetwork(connectivity) }
        CoreProbe.measureDelay = { url -> XrayController.measureDelay(url) }
        CoreProbe.measureDelayDetailed = { url -> XrayController.measureDelayDetailed(url) }
        CoreProbe.coreCarries = { XrayController.isRunning }
        CoreProbe.measureOutboundDelay = { cfg, url ->
            runCatching { Libv2ray.measureOutboundDelay(cfg, url) }.getOrDefault(-1L)
        }
        dev.cluvex.zedsecure.data.net.PingService.probeOptions = {
            dev.cluvex.zedsecure.domain.config.XrayJsonBuilder.BuildOptions(useSystemCa = settingsRepository.settings.value.useSystemCa)
        }

        dev.cluvex.zedsecure.core.AutoSelect.readStatus = {
            runCatching { Libv2ray.autoSelectStatus() }.getOrNull()
        }
        dev.cluvex.zedsecure.core.AutoSelect.pinMember = { group, member ->
            runCatching { Libv2ray.autoSelectPin(group, member) }.getOrDefault(false)
        }
        dev.cluvex.zedsecure.core.AutoSelect.networkChanged = {
            runCatching { Libv2ray.autoSelectNetworkChanged() }
        }
        dev.cluvex.zedsecure.core.AutoSelect.supportsPinning = true
        dev.cluvex.zedsecure.core.ConnectionFeed.reader = { after ->
            runCatching { Libv2ray.recentConnections(after) }.getOrNull()
        }
        dev.cluvex.zedsecure.core.ConnectionFeed.source = { active ->
            dev.cluvex.zedsecure.core.SingBoxEngine.watchConnections(active)
        }
        TrafficAccountant(configRepository, scope)

        LogcatTail.register(scope)

        runCatching {
            val region = runCatching {
                val telephony = context.getSystemService(Context.TELEPHONY_SERVICE) as? android.telephony.TelephonyManager
                listOfNotNull(
                    telephony?.simCountryIso,
                    telephony?.networkCountryIso,
                    android.content.res.Resources.getSystem().configuration.locales[0]?.country,
                ).map { it.trim().uppercase() }.firstOrNull { it.length == 2 }
            }.getOrNull()
            dev.cluvex.zedsecure.domain.config.RoutingMigration
                .seedIfFresh(settingsRepository.settings.value, region)
                ?.let { seeded -> settingsRepository.update { seeded } }
            dev.cluvex.zedsecure.domain.config.RoutingMigration
                .matchGeoSource(settingsRepository.settings.value, region)
                ?.let { matched -> settingsRepository.update { matched } }
        }

        scope.launch {
            runCatching {
                GeoAssetsRepository(context).seedBundled(context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime)
            }
            dev.cluvex.zedsecure.data.assets.GeoAutoFetch.start(scope, GeoAssetsRepository(context), settingsRepository.settings)
        }

        scope.launch {
            combine(settingsRepository.settings, configRepository.subscriptions) { s, subs -> s to subs }
                .distinctUntilChangedBy { (s, subs) ->
                    Triple(
                        s.autoUpdateSubscriptions,
                        dev.cluvex.zedsecure.domain.config.SubscriptionSchedule
                            .periodHours(subs, s.subscriptionUpdateIntervalHours),
                        subs.any { it.enabled },
                    )
                }
                .collect { (s, subs) ->
                    runCatching {
                        dev.cluvex.zedsecure.core.SubscriptionUpdateScheduler.sync(context, s, subs)
                    }
                }
        }

        // Dan.vpn: the operator's locked "Dan.vpn" group (bundled + BrandConfig subscriptions).
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val builtin = try {
                    dev.cluvex.zedsecure.core.BuiltinAssets.load(context)
                } catch (t: Throwable) {
                    android.util.Log.w("Dan.vpn", "built-in servers unavailable", t)
                    null
                } ?: return@runCatching
                dev.cluvex.zedsecure.brand.BuiltinServers.sync(
                    repository = configRepository,
                    store = AndroidKeyValueStore(context, "dani_brand"),
                    assets = builtin,
                    delayUrl = settingsRepository.settings.value.delayTestUrl,
                )
            }
        }

        // Dan.vpn: the operator's free configs group (free_configs.enc, encrypted), synced on launch.
        configRepository.freeConfigsKey = { dev.cluvex.zedsecure.core.FreeConfigsKey.key() }
        dev.cluvex.zedsecure.BuildConfig.DANI_FREE_URL.takeIf { it.startsWith("https://") }?.let { configRepository.freeConfigsUrl = it }
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                settingsRepository.settings
                    .map { s -> freeGroupNameFor(s.language) }
                    .distinctUntilChanged()
                    .collect { name ->
                        configRepository.freeGroupName = name
                        if (configRepository.subscriptions.value.any { it.id == dev.cluvex.zedsecure.brand.BrandConfig.FREE_GROUP_ID }) {
                            configRepository.renameSubscription(dev.cluvex.zedsecure.brand.BrandConfig.FREE_GROUP_ID, name)
                        }
                    }
            }
        }
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            kotlinx.coroutines.delay(3_000)
            val added = runCatching { configRepository.syncFreeConfigs(force = true) }.getOrDefault(-1)
            val free = configRepository.profiles.value.filter { it.subscriptionId == dev.cluvex.zedsecure.brand.BrandConfig.FREE_GROUP_ID }
            android.util.Log.i(
                "Dan.vpn",
                "free configs sync: added=$added group=${free.size} sponsors=${dev.cluvex.zedsecure.brand.DaniSponsors.all.value.size} active=${dev.cluvex.zedsecure.brand.DaniSponsors.active().size} forcedJoin=${dev.cluvex.zedsecure.brand.DaniForcedJoin.config.value.enabled} required=${dev.cluvex.zedsecure.brand.DaniForcedJoin.required().size} pending=${dev.cluvex.zedsecure.brand.DaniForcedJoin.pending().size}",
            )
        }

        scope.launch {
            kotlinx.coroutines.delay(SUBSCRIPTION_FIRST_CHECK_MS)
            while (true) {
                runCatching {
                    dev.cluvex.zedsecure.data.config.SubscriptionAutoUpdate
                        .runDue(configRepository, settingsRepository.settings.value)
                }
                kotlinx.coroutines.delay(SUBSCRIPTION_CHECK_MS)
            }
        }

        scope.launch {
            var counted = -1
            VpnManager.status.collect { s ->
                if (s.state == ConnectionState.Connected && s.sessionId != counted) {
                    counted = s.sessionId
                    settingsRepository.update { it.copy(successfulConnections = it.successfulConnections + 1) }
                    scope.launch {
                        kotlinx.coroutines.delay(SUBSCRIPTION_AFTER_CONNECT_MS)
                        runCatching { configRepository.syncFreeConfigs() }
                        runCatching {
                            dev.cluvex.zedsecure.data.config.SubscriptionAutoUpdate
                                .runDue(configRepository, settingsRepository.settings.value)
                        }
                    }
                }
            }
        }
    }

    private companion object {
        const val SUBSCRIPTION_CHECK_MS = 15 * 60_000L
        const val SUBSCRIPTION_FIRST_CHECK_MS = 20_000L
        const val SUBSCRIPTION_AFTER_CONNECT_MS = 8_000L
    }
}

@Suppress("DEPRECATION")
private fun anyVpnNetwork(connectivity: android.net.ConnectivityManager): Boolean =
    connectivity.allNetworks.any { network ->
        connectivity.getNetworkCapabilities(network)
            ?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true
    }

private class TrafficAccountant(
    private val repository: ConfigRepository,
    scope: CoroutineScope,
) {
    init {
        scope.launch {
            var session = -1
            var lastDown = 0L
            var lastUp = 0L
            var activeId: String? = null

            VpnManager.status.collect { s ->
                when (s.state) {
                    ConnectionState.Connected -> {
                        if (s.sessionId != session) {
                            session = s.sessionId
                            lastDown = 0
                            lastUp = 0
                            activeId = repository.activeId.value
                        }

                        val autoMember = dev.cluvex.zedsecure.core.AutoSelect.session.value
                            ?.takeIf { it.profileId == activeId }?.selectedProfileId
                        val id = autoMember ?: activeId ?: return@collect
                        val dDown = (s.totalDownload - lastDown).coerceAtLeast(0)
                        val dUp = (s.totalUpload - lastUp).coerceAtLeast(0)
                        if (dDown > 0 || dUp > 0) {
                            repository.addUsage(id, dDown, dUp, persist = false)
                            lastDown = s.totalDownload
                            lastUp = s.totalUpload
                        }
                    }
                    ConnectionState.Idle, ConnectionState.Error -> {
                        activeId?.let { repository.addUsage(it, 0, 0, persist = true) }
                        activeId = null
                        session = -1
                        lastDown = 0
                        lastUp = 0
                    }
                    else -> Unit
                }
            }
        }
    }
}

private fun freeGroupNameFor(language: dev.cluvex.zedsecure.domain.model.AppLanguage): String {
    val tag = language.tag ?: java.util.Locale.getDefault().language
    return when (tag) {
        "ru" -> "Бесплатные конфиги"
        "en", "es", "zh" -> "Free configs"
        else -> "کانفیگ‌های رایگان"
    }
}
