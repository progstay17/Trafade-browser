package com.trafade.browser.pwa

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Cache ikon situs di memori supaya daftar "Situs tersimpan" menampilkan ikon
 * asli dari manifest, bukan hanya huruf pertama.
 */
object SiteIcons {

    private val cache = HashMap<String, Bitmap?>()

    suspend fun load(url: String?): Bitmap? {
        if (url.isNullOrBlank()) return null
        cache[url]?.let { return it }
        val bitmap = withContext(Dispatchers.IO) {
            ManifestFetcher.downloadIcon(url)?.let { ShortcutInstaller.downsample(it) }
        }
        cache[url] = bitmap
        return bitmap
    }
}
