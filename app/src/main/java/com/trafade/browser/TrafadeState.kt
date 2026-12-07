package com.trafade.browser

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.WebViewCompat
import com.trafade.browser.data.HistoryEntity
import com.trafade.browser.data.ProfileEntity
import com.trafade.browser.data.SpaceEntity as Space
import com.trafade.browser.data.TrafadeDatabase
import com.trafade.browser.data.TrafadeRepository
import com.trafade.browser.pwa.ManifestFetcher
import com.trafade.browser.pwa.ShortcutInstaller
import com.trafade.browser.web.WebViewProfiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URI

enum class Screen { BROWSER, SPACES, HISTORY }

/**
 * State utama Trafade. Satu WebView hidup pada satu waktu (satu renderer process),
 * dan WebView-nya diikat ke Profile milik profil yang sedang aktif.
 */
class TrafadeState(private val app: Application) {

    private val repo = TrafadeRepository(TrafadeDatabase.get(app).dao())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var profiles by mutableStateOf<List<ProfileEntity>>(emptyList()); private set
    var spaces by mutableStateOf<List<Space>>(emptyList()); private set
    var history by mutableStateOf<List<HistoryEntity>>(emptyList()); private set

    var currentProfile by mutableStateOf<ProfileEntity?>(null); private set
    var currentSpace by mutableStateOf<Space?>(null); private set

    var screen by mutableStateOf(Screen.BROWSER); private set
    var showProfileSheet by mutableStateOf(false)
    var notice by mutableStateOf<String?>(null)
    var sessionKey by mutableStateOf(0); private set

    var address by mutableStateOf(HOME); private set
    var pageTitle by mutableStateOf("Trafade"); private set
    var progress by mutableStateOf(1f); private set
    var canGoBack by mutableStateOf(false); private set
    var canGoForward by mutableStateOf(false); private set

    private var webView: WebView? = null
    private val savedStates = mutableMapOf<String, Bundle>()
    private var pendingUrl: String? = null
    private var lastRecorded: String? = null

    val multiProfileSupported: Boolean get() = WebViewProfiles.supportsMultiProfile

    private val sessionKeyOf: String
        get() = "${currentProfile?.id ?: 0}:${currentSpace?.id ?: 0}"

    init {
        scope.launch {
            repo.ensureSeed()
            pullData()
        }
    }

    private suspend fun pullData() {
        profiles = repo.profiles()
        spaces = repo.spaces()
        if (currentProfile == null) currentProfile = profiles.firstOrNull()
        currentProfile?.let { WebViewProfiles.ensureProfile(it.name) }
        if (currentSpace == null && spaces.isNotEmpty()) currentSpace = spaces.first()
        history = repo.history(currentSpace?.id ?: 0, currentProfile?.id ?: 0)
    }

    // ---------------------------------------------------------------- WebView

    fun createWebView(context: Context): WebView {
        val profile = currentProfile
        val view = WebViewProfiles.create(context, profile?.name)
        webView = view
        configure(view, profile)
        savedStates[sessionKeyOf]?.let { bundle ->
            runCatching { view.restoreState(bundle) }
        }
        if (view.url.isNullOrBlank()) {
            val target = pendingUrl ?: address
            pendingUrl = null
            view.loadUrl(target)
        }
        return view
    }

    private fun configure(view: WebView, profile: ProfileEntity?) {
        with(view.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            userAgentString = userAgentString + " Trafade/1.0"
        }

        view.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                if (url != null) address = url
                syncButtons(view)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (url != null) address = url
                view.title?.takeIf { it.isNotBlank() }?.let { pageTitle = it }
                progress = 1f
                syncButtons(view)
                saveLastUrl(view)
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                if (url != null) address = url
                recordVisit(view, isReload)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val scheme = uri.scheme ?: return false
                if (scheme == "http" || scheme == "https" || scheme == "file") return false
                return runCatching {
                    app.startActivity(
                        Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                    true
                }.getOrDefault(true)
            }
        }

        view.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress = newProgress / 100f
            }

            override fun onReceivedTitle(view: WebView, title: String?) {
                if (!title.isNullOrBlank()) pageTitle = title
            }
        }

        attachBridge(view)
    }

    /**
     * Jembatan opsional: window.Trafade.postMessage('{"type":"switchProfile","profile":"Kerja"}')
     */
    private fun attachBridge(view: WebView) {
        if (!WebViewProfiles.supportsWebMessage) return
        runCatching {
            WebViewCompat.addWebMessageListener(
                view,
                "Trafade",
                setOf("*")
            ) { _, message, _, isMainFrame, _ ->
                if (!isMainFrame) return@addWebMessageListener
                val raw = message.data ?: return@addWebMessageListener
                runCatching {
                    val json = JSONObject(raw)
                    when (json.optString("type")) {
                        "switchProfile" -> switchProfileByName(json.optString("profile"))
                    }
                }
            }
        }
    }

    fun releaseWebView(view: WebView) {
        if (webView === view) webView = null
        runCatching {
            view.stopLoading()
            view.destroy()
        }
    }

    // ------------------------------------------------------------- Navigasi

    fun goBack() = webView?.let { if (it.canGoBack()) it.goBack() }
    fun goForward() = webView?.let { if (it.canGoForward()) it.goForward() }
    fun reload() = webView?.reload()
    fun stop() = webView?.stopLoading()

    fun submit(input: String) {
        val text = input.trim()
        if (text.isEmpty()) return
        val url = if (looksLikeUrl(text)) normalizeUrl(text) else searchUrl(text)
        address = url
        lastRecorded = null
        webView?.loadUrl(url)
    }

    fun openHome() {
        currentSpace = null
        screen = Screen.BROWSER
        address = HOME
        lastRecorded = null
        sessionKey++
    }

    fun openSpace(space: Space?) {
        persistSession()
        currentSpace = space
        screen = Screen.BROWSER
        lastRecorded = null
        address = space?.startUrl ?: HOME
        sessionKey++
        val profile = currentProfile ?: return
        if (space == null) return
        scope.launch {
            val saved = repo.lastUrl(space.id, profile.id)
            if (!saved.isNullOrBlank() && saved != space.startUrl) {
                address = saved
                webView?.loadUrl(saved)
            }
        }
    }

    // -------------------------------------------------------------- Profil

    fun openProfileSheet() {
        showProfileSheet = true
    }

    fun switchProfile(profile: ProfileEntity) {
        if (profile.id == currentProfile?.id) {
            showProfileSheet = false
            return
        }
        persistSession()
        WebViewProfiles.ensureProfile(profile.name)
        currentProfile = profile
        showProfileSheet = false
        lastRecorded = null
        sessionKey++
        scope.launch { history = repo.history(currentSpace?.id ?: 0, profile.id) }
        notice = "Profil: ${profile.name}"
    }

    fun switchProfileByName(name: String) {
        profiles.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let { switchProfile(it) }
    }

    fun addProfile(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        scope.launch {
            val palette = PALETTE
            val color = palette[profiles.size % palette.size]
            val created = repo.addProfile(trimmed, color)
            if (created == null) {
                notice = "Nama profil \"$trimmed\" sudah dipakai"
            } else {
                WebViewProfiles.ensureProfile(created.name)
                pullData()
                notice = "Profil \"${created.name}\" dibuat"
            }
        }
    }

    // ------------------------------------------------------------- Situs/PWA

    fun installCurrentSite() {
        val view = webView ?: return
        val url = view.url ?: return
        val origin = originOf(url) ?: run {
            notice = "Halaman ini tidak bisa di-install"
            return
        }
        scope.launch {
            notice = "Membaca manifest situs..."
            val manifest = withContext(Dispatchers.IO) { ManifestFetcher.fetch(origin) }
            val icon = withContext(Dispatchers.IO) {
                ManifestFetcher.downloadIcon(manifest.iconUrl)
                    ?.let { ShortcutInstaller.downsample(it) }
            }
            val space = repo.upsertSpace(
                Space(
                    name = manifest.name,
                    startUrl = manifest.startUrl,
                    origin = origin,
                    iconUrl = manifest.iconUrl,
                    themeColor = manifest.themeColor
                )
            )
            spaces = repo.spaces()
            currentSpace = space
            val pinned = ShortcutInstaller.pin(app, space, icon)
            notice = if (pinned) {
                "\"${space.name}\" dipin ke home screen"
            } else {
                "\"${space.name}\" disimpan. Launcher ini tidak mendukung pin shortcut."
            }
        }
    }

    fun uninstallSpace(space: Space) {
        scope.launch {
            ShortcutInstaller.unpin(app, space.id)
            repo.deleteSpace(space.id)
            if (currentSpace?.id == space.id) currentSpace = null
            spaces = repo.spaces()
        }
    }

    // ------------------------------------------------------------- Riwayat

    fun openHistory() {
        screen = Screen.HISTORY
        scope.launch {
            history = repo.history(currentSpace?.id ?: 0, currentProfile?.id ?: 0)
        }
    }

    fun clearHistory() {
        scope.launch {
            repo.clearHistory()
            history = emptyList()
            notice = "Riwayat dihapus"
        }
    }

    fun openSpaces() {
        screen = Screen.SPACES
        scope.launch { spaces = repo.spaces() }
    }

    fun showBrowser() {
        screen = Screen.BROWSER
    }

    // ------------------------------------------------------------ Deep link

    fun handleDeepLink(uri: Uri) {
        scope.launch {
            pullData()
            uri.getQueryParameter("profile")?.let { name ->
                profiles.firstOrNull { it.name.equals(name, ignoreCase = true) }
                    ?.takeIf { it.id != currentProfile?.id }
                    ?.let { switchProfile(it) }
            }
            val space = uri.getQueryParameter("space")?.toLongOrNull()?.let { repo.space(it) }
            if (space != null) {
                openSpace(space)
            } else {
                uri.getQueryParameter("url")?.let {
                    address = it
                    screen = Screen.BROWSER
                    sessionKey++
                    scope.launch { webView?.loadUrl(it) }
                }
            }
        }
    }

    // ------------------------------------------------------------- Internal

    fun persistSession() {
        val view = webView ?: return
        val profile = currentProfile ?: return
        val url = view.url ?: return
        val bundle = Bundle()
        runCatching { view.saveState(bundle) }
        savedStates[sessionKeyOf] = bundle
        val spaceId = currentSpace?.id ?: 0L
        scope.launch { repo.saveLastUrl(spaceId, profile.id, url) }
    }

    private fun saveLastUrl(view: WebView) {
        val profile = currentProfile ?: return
        val url = view.url ?: return
        val spaceId = currentSpace?.id ?: 0L
        scope.launch { repo.saveLastUrl(spaceId, profile.id, url) }
    }

    private fun recordVisit(view: WebView, isReload: Boolean) {
        val profile = currentProfile ?: return
        val url = view.url ?: return
        if (!isReload && url == lastRecorded) return
        lastRecorded = url
        val spaceId = currentSpace?.id ?: 0L
        val title = view.title
        scope.launch {
            repo.recordVisit(spaceId, profile.id, url, title)
            if (screen == Screen.HISTORY) {
                history = repo.history(currentSpace?.id ?: 0, profile.id)
            }
        }
    }

    private fun syncButtons(view: WebView) {
        canGoBack = view.canGoBack()
        canGoForward = view.canGoForward()
    }

    fun dispose() {
        persistSession()
        webView?.let { releaseWebView(it) }
    }

    private fun looksLikeUrl(text: String): Boolean {
        if (text.contains(' ')) return false
        if (text.startsWith("http://") || text.startsWith("https://") || text.startsWith("file://")) return true
        return text.contains('.') && !text.endsWith(".")
    }

    private fun normalizeUrl(text: String): String =
        if (text.startsWith("http://") || text.startsWith("https://") || text.startsWith("file://")) text
        else "https://$text"

    private fun searchUrl(query: String): String =
        "https://duckduckgo.com/?q=" + Uri.encode(query)

    private fun originOf(url: String): String? = runCatching {
        val uri = URI(url)
        val scheme = uri.scheme ?: return null
        val host = uri.host ?: return null
        if (scheme != "http" && scheme != "https") return null
        "$scheme://$host"
    }.getOrNull()

    companion object {
        const val HOME = "file:///android_asset/demo/index.html"
        private val PALETTE = intArrayOf(
            0xFF2F6FED.toInt(),
            0xFF0F9D58.toInt(),
            0xFFB4530A.toInt(),
            0xFF7C3AED.toInt(),
            0xFFDB2777.toInt(),
            0xFF0891B2.toInt()
        )
    }
}
