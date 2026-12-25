/*
 * Copyright (C) 2025 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.launcher3.icons

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageItemInfo
import android.content.res.Resources.NotFoundException
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.util.Log
import com.android.launcher3.LauncherModel
import com.android.launcher3.R
import com.android.launcher3.dagger.ApplicationContext
import com.android.launcher3.dagger.LauncherAppSingleton
import com.android.launcher3.graphics.ShapeDelegate.Circle
import com.android.launcher3.graphics.ThemeManager
import com.android.launcher3.icons.cache.CachingLogic
import com.android.launcher3.icons.cache.LauncherActivityCachingLogic
import com.android.launcher3.util.ComponentKey
import com.android.launcher3.util.DaggerSingletonTracker
import com.android.launcher3.util.Executors.MODEL_EXECUTOR
import com.android.launcher3.util.PluginManagerWrapper
import com.android.systemui.plugins.IconProcessorPlugin
import com.android.systemui.plugins.PluginLifecycleManager
import com.android.systemui.plugins.PluginListener
import javax.inject.Inject
import javax.inject.Provider

/** Extension of LauncherIconProvider with system APIs and plugin support */
private const val TAG = "LauncherIconProviderImpl"

@LauncherAppSingleton
class LauncherIconProviderImpl
@Inject
constructor(
    @ApplicationContext ctx: Context,
    themeManager: ThemeManager,
    private val modelProvider: Provider<LauncherModel>,
    private val iconChangeTracker: IconChangeTracker,
    private val iconCacheProvider: Provider<IconCache>,
    pluginManagerWrapper: PluginManagerWrapper,
    lifecycle: DaggerSingletonTracker,
) : LauncherIconProvider(ctx, themeManager), PluginListener<IconProcessorPlugin> {

    init {
        pluginManagerWrapper.addPluginListener(this, IconProcessorPlugin::class.java)
        lifecycle.addCloseable { pluginManagerWrapper.removePluginListener(this) }
    }

    private var processor: IconProcessorPlugin? = null

    override fun getApplicationInfoHash(appInfo: ApplicationInfo) =
        mSystemState.withAdditionalValues(
            (appInfo.sourceDir?.hashCode() ?: 0).toString(),
            appInfo.longVersionCode.toString(),
            // HiruOS: invalidate cached Google icons replaced by launcher mapping
            if (hiruGoogleIconRes(appInfo.packageName) != 0) "hiru-google-icon-v3" else "",
        )

    // HiruOS: IA icons for Google phone/contacts/messages via launcher mapping.
    // The prebuilt Google APKs are untouched (signature preserved); only the
    // icon the launcher draws is replaced.
    private fun hiruGoogleIconRes(packageName: String?): Int =
        when (packageName) {
            "com.google.android.dialer" -> R.mipmap.hiru_google_phone
            "com.google.android.contacts" -> R.mipmap.hiru_google_contacts
            "com.google.android.apps.messaging" -> R.mipmap.hiru_google_messages
            "com.google.android.apps.bard" -> R.mipmap.hiru_google_gemini
            "com.google.android.inputmethod.latin" -> R.mipmap.hiru_google_gboard
            "com.google.android.apps.maps" -> R.mipmap.hiru_google_maps
            "com.google.android.apps.photos" -> R.mipmap.hiru_google_photos_google
            "com.google.android.googlequicksearchbox" -> R.mipmap.hiru_google_google_search
            "com.google.android.apps.weather" -> R.mipmap.hiru_google_weather
            "com.google.android.apps.youtube.music" -> R.mipmap.hiru_google_youtube_music
            "com.google.android.youtube" -> R.mipmap.hiru_google_youtube
            "com.google.android.gm" -> R.mipmap.hiru_google_gmail
            "com.google.android.apps.docs" -> R.mipmap.hiru_google_drive
            "com.google.android.apps.docs.editors.docs" -> R.mipmap.hiru_google_docs
            "com.google.android.apps.docs.editors.sheets" -> R.mipmap.hiru_google_sheets
            "com.google.android.apps.docs.editors.slides" -> R.mipmap.hiru_google_slides
            "com.google.android.keep" -> R.mipmap.hiru_google_keep
            "com.google.android.apps.tachyon" -> R.mipmap.hiru_google_meet
            "com.android.vending" -> R.mipmap.hiru_google_playstore
            "com.google.android.play.games" -> R.mipmap.hiru_google_playgames
            "com.google.android.apps.books" -> R.mipmap.hiru_google_books
            "com.android.chrome" -> R.mipmap.hiru_google_chrome
            "com.google.android.apps.wellbeing" -> R.mipmap.hiru_google_wellbeing
            "com.google.android.apps.safetyhub" -> R.mipmap.hiru_google_safetyhub
            "com.google.android.marvin.talkback" -> R.mipmap.hiru_google_talkback
            "com.google.android.accessibility.switchaccess" -> R.mipmap.hiru_google_switchaccess
            "com.google.android.apps.accessibility.voiceaccess" -> R.mipmap.hiru_google_voiceaccess
            "com.google.android.accessibility.soundamplifier" -> R.mipmap.hiru_google_soundamplifier
            "com.google.audio.hearing.visualization.accessibility.scribe" -> R.mipmap.hiru_google_scribe
            "com.google.android.markup" -> R.mipmap.hiru_google_markup
            "com.google.android.apps.wallpaper" -> R.mipmap.hiru_google_wallpaperpicker_google
            "com.google.android.soundpicker" -> R.mipmap.hiru_google_soundpicker_google
            "com.google.android.projection.gearhead" -> R.mipmap.hiru_google_androidauto
            "com.google.android.apps.pixel.familyspace" -> R.mipmap.hiru_google_familyspace
            "com.google.android.apps.work.clouddpc" -> R.mipmap.hiru_google_devicepolicy
            "com.google.android.tts" -> R.mipmap.hiru_google_tts
            "com.google.android.tag" -> R.mipmap.hiru_google_tag_google
            "com.google.android.storagemanager" -> R.mipmap.hiru_google_storagemanager_google
            "com.google.android.setupwizard" -> R.mipmap.hiru_google_setupwizard_google
            "com.google.android.pixel.setupwizard" -> R.mipmap.hiru_google_setupwizard_google
            "com.google.android.packageinstaller" -> R.mipmap.hiru_google_packageinstaller_google
            "com.google.android.settings.intelligence" -> R.mipmap.hiru_google_settings_google
            "com.google.android.avatarpicker" -> R.mipmap.hiru_google_avatarpicker_google
            "com.android.emergency" -> R.mipmap.hiru_google_emergency_google
            "com.google.android.apps.privacy.wildlife" -> R.mipmap.hiru_google_vpn_google
            "com.google.android.apps.restore" -> R.mipmap.hiru_google_restore_google
            "com.google.android.feedback" -> R.mipmap.hiru_google_feedback_google
            "com.google.ar.core" -> R.mipmap.hiru_google_arcore
            "com.google.android.webview" -> R.mipmap.hiru_google_webview_google
            "com.google.android.apps.ai.icons" -> R.mipmap.hiru_google_aiicons
            "com.google.android.apps.pixel.customizationbundle" -> R.mipmap.hiru_google_customizationbundle
            "com.google.android.apps.customization.pixel" -> R.mipmap.hiru_google_pixelthemes
            "com.google.pixel.livewallpaper" -> R.mipmap.hiru_google_livewallpaper_google
            "com.google.android.apps.magicportrait" -> R.mipmap.hiru_google_magicportrait
            "com.google.android.apps.aiwallpapers" -> R.mipmap.hiru_google_wallpaperai
            "com.google.android.apps.emojiwallpaper" -> R.mipmap.hiru_google_emojiwallpaper
            "com.google.android.apps.pulse" -> R.mipmap.hiru_google_pulse
            "com.google.android.apps.pixel.relationships" -> R.mipmap.hiru_google_relationships
            "com.google.android.apps.turbo" -> R.mipmap.hiru_google_turbo
            "com.google.android.flipendo" -> R.mipmap.hiru_google_flipendo
            "com.google.android.odad" -> R.mipmap.hiru_google_odad
            "com.google.android.verifier" -> R.mipmap.hiru_google_verifier
            "com.google.android.gsf" -> R.mipmap.hiru_google_gsf
            "com.google.android.gms" -> R.mipmap.hiru_google_gmscore
            "com.google.ambient.streaming" -> R.mipmap.hiru_google_talkback
            "com.google.android.crossdeviceaccessservice" -> R.mipmap.hiru_google_talkback
            "com.google.android.apps.pixel.dcservice" -> R.mipmap.hiru_google_talkback
            "com.google.android.mosey" -> R.mipmap.hiru_google_arcore
            "com.google.android.apps.wallpaper.pixel" -> R.mipmap.hiru_google_wallpaperpicker_google
            "com.google.android.wallpaper.effects" -> R.mipmap.hiru_google_wallpaperai
            "com.google.android.apps.setupwizard.searchselector" -> R.mipmap.hiru_google_google_search
            "com.google.android.configupdater" -> R.mipmap.hiru_google_settings_google
            "com.google.android.partnersetup" -> R.mipmap.hiru_google_setupwizard_google
            "com.google.android.carrierlocation" -> R.mipmap.hiru_google_maps
            "com.google.android.apps.carrier.log" -> R.mipmap.hiru_google_pulse
            "com.google.android.as.oss" -> R.mipmap.hiru_google_gemini
            "com.google.android.pcs" -> R.mipmap.hiru_google_gmscore
            "com.google.mainline.adservices" -> R.mipmap.hiru_google_odad
            "com.google.mainline.telemetry" -> R.mipmap.hiru_google_pulse
            "com.google.android.gms.supervision" -> R.mipmap.hiru_google_familyspace
            "com.google.android.gms.location.history" -> R.mipmap.hiru_google_maps
            "com.google.android.turboadapter" -> R.mipmap.hiru_google_turbo
            "com.google.android.printservice.recommendation" -> R.mipmap.hiru_google_docs
            else -> 0
        }

    override fun loadPackageIcon(
        info: PackageItemInfo,
        appInfo: ApplicationInfo,
        density: Int,
    ): Drawable? {
        val hiruIconRes = hiruGoogleIconRes(appInfo.packageName)
        if (hiruIconRes != 0) {
            try {
                return mContext.getDrawable(hiruIconRes)
            } catch (_: Exception) {}
        }
        fun Drawable.preprocess(resId: Int) =
            processor?.preprocessDrawable(this, resId, appInfo) ?: this

        try {
            val resources = mContext.packageManager.getResourcesForApplication(appInfo)
            // Try to load the package item icon first
            if (info !== appInfo && info.icon != 0) {
                try {
                    val icon = resources.getDrawableForDensity(info.icon, density, null)
                    if (icon != null) return icon.preprocess(info.icon)
                } catch (_: NotFoundException) {}
            }
            // Load the fallback app icon
            if (appInfo.icon != 0) {
                // Tries to load the round icon res, if the app defines it as an adaptive icon
                if (mThemeManager.iconShape is Circle) {
                    if (appInfo.roundIconRes != 0 && appInfo.roundIconRes != appInfo.icon) {
                        try {
                            val d =
                                resources.getDrawableForDensity(appInfo.roundIconRes, density, null)
                            if (d is AdaptiveIconDrawable) return d.preprocess(appInfo.roundIconRes)
                        } catch (_: NotFoundException) {}
                    }
                }

                try {
                    return resources
                        .getDrawableForDensity(appInfo.icon, density, null)
                        ?.preprocess(appInfo.icon)
                } catch (_: NotFoundException) {}
            }
        } catch (_: Exception) {}
        return null
    }

    override fun onPluginLoaded(
        plugin: IconProcessorPlugin,
        pluginContext: Context,
        manager: PluginLifecycleManager<IconProcessorPlugin>,
    ) {
        plugin.setIconChangeNotifier { pkg, userHandle ->
            iconChangeTracker.notifyIconChanged(pkg, userHandle)
        }
        processor = plugin
        Log.d(TAG, "Plugin connected $plugin")
        MODEL_EXECUTOR.execute {
            iconCacheProvider.get().clearMemoryCache()
            modelProvider.get().reloadIfActive("LauncherIconPlugin-load")
        }
    }

    override fun onPluginUnloaded(
        plugin: IconProcessorPlugin,
        manager: PluginLifecycleManager<IconProcessorPlugin>,
    ) {
        processor = null
        Log.d(TAG, "Plugin disconnected")
    }

    override fun notifyIconLoaded(icon: BitmapInfo, key: ComponentKey, logic: CachingLogic<*>) {
        if (logic == LauncherActivityCachingLogic)
            processor?.notifyAppIconLoaded(key.componentName, key.user, icon.flags)
    }
}
