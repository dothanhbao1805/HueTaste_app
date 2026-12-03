package com.example.huetaste.common

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.base.common.base.LsApplication
import com.base.common.util.theme.UIManager
import com.base.data.Prefs
import dagger.hilt.android.HiltAndroidApp
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

@HiltAndroidApp
class App : LsApplication(), ImageLoaderFactory {
    /** A photo gets 3 minutes in total before it counts as broken, instead of OkHttp's 10-second timeouts. */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient {
            OkHttpClient.Builder()
                .connectTimeout(0, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.SECONDS)
                .callTimeout(3, TimeUnit.MINUTES)
                .build()
        }
        .build()

    override fun onCreated() {
        UIManager.themeId = prefs.themeId.get()
        AppCompatDelegate.setDefaultNightMode(
            when (prefs.themeId.get()) {
                Prefs.NIGHT_MODE -> AppCompatDelegate.MODE_NIGHT_YES
                Prefs.LIGHT_MODE -> AppCompatDelegate.MODE_NIGHT_NO
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
        // Only a language the user picked; the base default "en" would override the app's Vietnamese.
        if (prefs.language.isSet) {
            val saved = LocaleListCompat.forLanguageTags(prefs.language.get())
            if (AppCompatDelegate.getApplicationLocales() != saved) AppCompatDelegate.setApplicationLocales(saved)
        }
    }
}
