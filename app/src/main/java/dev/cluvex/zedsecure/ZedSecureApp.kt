package dev.cluvex.zedsecure

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.svg.SvgDecoder
import dev.cluvex.zedsecure.core.XrayController
import dev.cluvex.zedsecure.core.platform.LocaleManager
import dev.cluvex.zedsecure.data.settings.SettingsRepository
import dev.cluvex.zedsecure.di.AppContainer

class ZedSecureApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun attachBaseContext(base: Context) {
        CrashGuard.install(base)
        super.attachBaseContext(
            runCatching { LocaleManager.wrap(base, SettingsRepository.readLanguageTag(base)) }.getOrDefault(base),
        )
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        runCatching { LocaleManager.reassert(SettingsRepository.readLanguageTag(this)) }
    }

    override fun onCreate() {
        super.onCreate()
        if (CrashGuard.isCrashProcess(this)) return
        dev.cluvex.zedsecure.core.PlatformHttpGuard.install()

        container = AppContainer(this)

        runCatching { XrayController.warmUp(this) }
        runCatching {
            getSystemService(android.app.NotificationManager::class.java)
                ?.cancel(dev.cluvex.zedsecure.core.VpnNotifications.NOTIFICATION_ID)
        }
        runCatching { dev.cluvex.zedsecure.core.Ikev2Controller.reconcileAtLaunch(this) }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(SvgDecoder.Factory()) }
            .build()
}
