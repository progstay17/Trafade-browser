package com.trafade.browser.web

import android.content.Context
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Satu-satunya tempat yang menyentuh API multi-profile androidx.webkit.
 *
 * Isolasi cookie / localStorage / IndexedDB / service worker datang dari Profile,
 * bukan dari CookieManager manual. Kalau WebView di perangkat belum mendukung
 * MULTI_PROFILE, semua panggilan di sini jadi no-op dan app jatuh ke mode satu profil.
 */
object WebViewProfiles {

    val supportsMultiProfile: Boolean by lazy {
        runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }
            .getOrDefault(false)
    }

    val supportsWebMessage: Boolean by lazy {
        runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) }
            .getOrDefault(false)
    }

    /** Pastikan Profile dengan nama ini sudah ada di ProfileStore. */
    fun ensureProfile(name: String): Boolean {
        if (!supportsMultiProfile) return false
        return runCatching {
            ProfileStore.getInstance().getOrCreateProfile(name)
            true
        }.getOrDefault(false)
    }

    /**
     * WebView baru yang terikat ke profil tertentu. setProfile harus dipanggil sebelum
     * WebView memuat konten apa pun, makanya WebView-nya dibuat lalu langsung diikat
     * sebelum loadUrl(). Kalau profil tidak bisa dipasang, WebView tetap jalan di
     * profil default (mode satu profil).
     */
    fun create(context: Context, profileName: String?): WebView {
        val view = WebView(context)
        if (profileName != null && supportsMultiProfile) {
            runCatching {
                ProfileStore.getInstance().getOrCreateProfile(profileName)
                WebViewCompat.setProfile(view, profileName)
            }
        }
        return view
    }

    /** Hapus profile beserta seluruh data browsing-nya. */
    fun deleteProfile(name: String) {
        if (!supportsMultiProfile) return
        runCatching { ProfileStore.getInstance().deleteProfile(name) }
    }
}
