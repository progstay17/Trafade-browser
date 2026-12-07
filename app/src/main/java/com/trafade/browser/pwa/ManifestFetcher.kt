package com.trafade.browser.pwa

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URI

data class SiteManifest(
    val name: String,
    val startUrl: String,
    val iconUrl: String?,
    val themeColor: Int?
)

/**
 * Ambil web app manifest seperti Chrome: baca HTML, cari <link rel="manifest">,
 * lalu parse name / icons / theme_color / start_url.
 */
object ManifestFetcher {

    private const val UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/125.0.0.0 Mobile Safari/537.36 Trafade/1.0"

    private val linkTag = Regex("""<link[^>]+>""", RegexOption.IGNORE_CASE)
    private val relManifest = Regex("""rel\s*=\s*["']?manifest["']?""", RegexOption.IGNORE_CASE)
    private val hrefAttr = Regex("""href\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

    fun fetch(origin: String): SiteManifest {
        val html = httpGet(origin) ?: return fallback(origin)
        val manifestUrl = linkTag.findAll(html)
            .firstOrNull { relManifest.containsMatchIn(it.value) }
            ?.let { hrefAttr.find(it.value)?.groupValues?.get(1) }
            ?.let { resolve(origin, it) }
            ?: return fallback(origin)

        val body = httpGet(manifestUrl) ?: return fallback(origin)
        val json = runCatching { JSONObject(body) }.getOrNull() ?: return fallback(origin)

        val name = json.optString("name")
            .ifBlank { json.optString("short_name") }
            .ifBlank { hostOf(origin) }

        val startUrl = resolve(origin, json.optString("start_url").ifBlank { "/" })
        val iconUrl = pickIcon(json, manifestUrl)
        val color = json.optString("theme_color").let { if (it.isBlank()) null else parseColor(it) }

        return SiteManifest(name = name, startUrl = startUrl, iconUrl = iconUrl, themeColor = color)
    }

    fun downloadIcon(url: String?): Bitmap? {
        if (url.isNullOrBlank()) return null
        return runCatching {
            val connection = openConnection(url)
            connection.inputStream.use { BitmapFactory.decodeStream(it) }
        }.getOrNull()
    }

    private fun fallback(origin: String): SiteManifest =
        SiteManifest(name = hostOf(origin), startUrl = origin, iconUrl = null, themeColor = null)

    private fun pickIcon(json: JSONObject, manifestUrl: String): String? {
        val icons = json.optJSONArray("icons") ?: return null
        var best: String? = null
        var bestScore = -1
        for (i in 0 until icons.length()) {
            val icon = icons.optJSONObject(i) ?: continue
            val src = icon.optString("src").ifBlank { continue }
            val sizes = icon.optString("sizes")
            val score = sizes.split('x', ' ').mapNotNull { it.toIntOrNull() }.maxOrNull() ?: 0
            if (score > bestScore) {
                bestScore = score
                best = resolve(manifestUrl, src)
            }
        }
        return best
    }

    private fun resolve(base: String, path: String): String = runCatching {
        if (path.startsWith("http://") || path.startsWith("https://")) path
        else URI(base).resolve(path).toString()
    }.getOrDefault(path)

    private fun parseColor(value: String): Int? = runCatching { Color.parseColor(value) }.getOrNull()

    private fun hostOf(origin: String): String = runCatching { URI(origin).host ?: origin }
        .getOrDefault(origin)

    private fun httpGet(url: String): String? = runCatching {
        val connection = openConnection(url)
        if (connection.responseCode !in 200..299) return null
        connection.inputStream.use { input ->
            val out = ByteArrayOutputStream()
            input.copyTo(out)
            out.toString("UTF-8")
        }
    }.getOrNull()

    private fun openConnection(url: String): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 12_000
        connection.readTimeout = 12_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", UA)
        connection.setRequestProperty("Accept", "*/*")
        connection.connect()
        return connection
    }
}
