package com.example.huetaste.common

import android.app.LocaleManager
import android.os.Build
import android.os.LocaleList
import android.os.SystemClock
import android.util.Log
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.base.common.base.LsApplication
import com.base.common.util.theme.UIManager
import com.base.data.Prefs
import com.example.huetaste.common.extension.appLanguageCode
import dagger.hilt.android.HiltAndroidApp
import okhttp3.Call
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.io.IOException
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

@HiltAndroidApp
class App : LsApplication(), ImageLoaderFactory {
    /**
     * A photo that stalls counts as broken after 15 seconds without data (60 in total), so the gallery can fall back to
     * its thumbnail and the cards show the placeholder, instead of a shimmer that can last minutes.
     */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient {
            val dispatcher = Dispatcher()
            OkHttpClient.Builder()
                .dispatcher(dispatcher)
                // A phone on a network whose IPv6 route is dead waits a whole connect timeout per IPv6 address before
                // the IPv4 one is tried; trying IPv4 first avoids that. IPv6 stays as a fallback.
                .dns(object : Dns {
                    override fun lookup(hostname: String): List<InetAddress> =
                        Dns.SYSTEM.lookup(hostname).sortedBy { it is Inet6Address }
                })
                // Temporary, with the logs below: where the time goes (DNS, connect, TLS, server).
                .eventListenerFactory { call -> NetworkTimingLog(call.request().url.host) }
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .callTimeout(60, TimeUnit.SECONDS)
                // Temporary, with the HueImage logs of the gallery: shows whether a photo ever reached the network.
                .addInterceptor { chain ->
                    val url = chain.request().url
                    val startedAt = SystemClock.elapsedRealtime()
                    Log.d("HueImage", "net →  running=${dispatcher.runningCallsCount()} queued=${dispatcher.queuedCallsCount()} $url")
                    try {
                        chain.proceed(chain.request()).also {
                            Log.d("HueImage", "net ←  ${it.code} ${it.header("Content-Type")} headers after ${SystemClock.elapsedRealtime() - startedAt}ms $url")
                        }
                    } catch (e: IOException) {
                        Log.e("HueImage", "net ✗  after ${SystemClock.elapsedRealtime() - startedAt}ms $url", e)
                        throw e
                    }
                }
                .build()
        }
        .build()

    /** Temporary: one line per network step of a photo request, with the time since the request started. */
    private class NetworkTimingLog(private val host: String) : EventListener() {
        private val startedAt = SystemClock.elapsedRealtime()
        private fun log(step: String) {
            Log.d("HueImage", "net ${SystemClock.elapsedRealtime() - startedAt}ms $step $host")
        }

        override fun dnsStart(call: Call, domainName: String) = log("dns start")
        override fun dnsEnd(call: Call, domainName: String, inetAddressList: List<InetAddress>) =
            log("dns end ${inetAddressList.map { it.hostAddress }}")
        override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) =
            log("connect start ${inetSocketAddress.address.hostAddress}")
        override fun secureConnectStart(call: Call) = log("tls start")
        override fun connectEnd(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy, protocol: Protocol?) =
            log("connect end $protocol")
        override fun connectFailed(
            call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy, protocol: Protocol?, ioe: IOException,
        ) = log("connect FAILED ${inetSocketAddress.address.hostAddress} $ioe")
        override fun responseHeadersStart(call: Call) = log("response start")
        override fun callFailed(call: Call, ioe: IOException) = log("call FAILED $ioe")
    }

    override fun onCreated() {
        UIManager.themeId = prefs.themeId.get()
        AppCompatDelegate.setDefaultNightMode(
            when (prefs.themeId.get()) {
                Prefs.NIGHT_MODE -> AppCompatDelegate.MODE_NIGHT_YES
                Prefs.LIGHT_MODE -> AppCompatDelegate.MODE_NIGHT_NO
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
        val language = prefs.appLanguageCode()
        if (prefs.language.isSet && prefs.language.get() != language) prefs.language.set(language)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val manager = getSystemService(LocaleManager::class.java)
            val locales = LocaleList.forLanguageTags(language)
            if (manager != null && manager.applicationLocales != locales) manager.applicationLocales = locales
        } else {
            val locales = LocaleListCompat.forLanguageTags(language)
            if (AppCompatDelegate.getApplicationLocales() != locales) AppCompatDelegate.setApplicationLocales(locales)
        }
    }
}
