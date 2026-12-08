package com.trafade.browser

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Message
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.WebViewCompat
import com.trafade.browser.data.HistoryEntity
import com.trafade.browser.data.ProfileEntity
import com.trafade.browser.data.SpaceEntity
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

/** Satu tab. Hanya tab aktif yang punya WebView hidup; tab lain menyimpan state-nya. */
data class Tab(
    val id: Long,
    val url: String = TrafadeState.HOME,
    val title: String = "Tab baru",
    val spaceId: Long = 0L,
    val session: Bundle? = null
)

/**
 * State utama Trafade. Satu WebView hidup pada satu waktu (satu renderer process),
 * dan WebView-nya diikat ke Profile milik profil yang sedang aktif.
 *
 * Tab disimpan sebagai daftar: pindah tab menyimpan state WebView tab lama lalu
 * membuat WebView baru untuk tab tujuan, jadi memori tetap sama seperti satu tab.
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
    var showTabsSheet by mutableStateOf(false)
    var notice by mutableStateOf<String?>(null)
    var sessionKey by mutableStateOf(0); private set

    var tabs by mutableStateOf(listOf(Tab(id = 1L, title = "Beranda"))); private set
    var activeTabId by mutableStateOf(1L); private set

    var address by mutableStateOf(HOME); private set
    var pageTitle by mutableStateOf("Trafade"); private set
    var progress by mutableStateOf(1f); private set
    var canGoBack by mutableStateOf(false); private set
    var canGoForward by mutableStateOf(false); private set
    private val _pageError = mutableStateOf<String?>(null)
    var pageError: String?
        get() = _pageError.value
        private set(value) {
            _pageError.value = value
            // Pastikan WebView (layer hardware) tidak menutupi panel error.
            syncWebViewVisibility()
        }

    private var webView: WebView? = null
    private var pendingUrl: String? = null
    private var lastRecorded: String? = null
    private var nextTabId = 2L

    val activeTab: Tab? get() = tabs.firstOrNull { it.id == activeTabId }
    val multiProfileSupported: Boolean get() = WebViewProfiles.supportsMultiProfile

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
        history = repo.history(currentProfile?.id ?: 0)
    }

    // ---------------------------------------------------------------- Tab

    private fun updateTab(id: Long, transform: (Tab) -> Tab) {
        tabs = tabs.map { if (it.id == id) transform(it) else it }
    }

    fun selectTab(id: Long) {
        if (id == activeTabId) {
            showTabsSheet = false
            return
        }
        val tab = tabs.firstOrNull { it.id == id } ?: return
        persistSession()
        activeTabId = id
        currentSpace = if (tab.spaceId == 0L) null else spaces.firstOrNull { it.id == tab.spaceId }
        address = tab.url
        pageTitle = tab.title
        lastRecorded = null
        pageError = null
        progress = 1f
        screen = Screen.BROWSER
        showTabsSheet = false
        sessionKey++
    }

    fun newTab(url: String = HOME, spaceId: Long = 0L) {
        persistSession()
        val tab = Tab(id = nextTabId++, url = url, title = url, spaceId = spaceId)
        tabs = tabs + tab
        activeTabId = tab.id
        address = url
        pageTitle = if (url == HOME) "Beranda" else url
        canGoBack = false
        canGoForward = false
        pageError = null
        progress = 1f
        lastRecorded = null
        screen = Screen.BROWSER
        showTabsSheet = false
        sessionKey++
    }

    fun closeTab(id: Long) {
        val closingActive = id == activeTabId
        val remaining = tabs.filterNot { it.id == id }
        if (remaining.isEmpty()) {
            val fresh = Tab(id = nextTabId++, title = "Beranda")
            tabs = listOf(fresh)
            activeTabId = fresh.id
            currentSpace = null
            address = HOME
            pageTitle = "Trafade"
            canGoBack = false
            canGoForward = false
            lastRecorded = null
            pageError = null
            progress = 1f
            sessionKey++
            return
        }
        val index = tabs.indexOfFirst { it.id == id }.coerceAtLeast(0)
        tabs = remaining
        if (closingActive) {
            val next = remaining[index.coerceAtMost(remaining.size - 1)]
            activeTabId = next.id
            currentSpace = if (next.spaceId == 0L) null else spaces.firstOrNull { it.id == next.spaceId }
            address = next.url
            pageTitle = next.title
            canGoBack = false
            canGoForward = false
            lastRecorded = null
            pageError = null
            progress = 1f
            sessionKey++
        }
    }

    fun openTabsSheet() {
        showTabsSheet = true
    }

    // ---------------------------------------------------------------- WebView

    fun createWebView(context: Context): WebView {
        val profile = currentProfile
        val view = WebViewProfiles.create(context, profile?.name)
        webView = view
        configure(view, profile)

        val tab = activeTab
        val saved = tab?.session
        if (saved != null) runCatching { view.restoreState(saved) }
        if (view.url.isNullOrBlank()) {
            val target = pendingUrl ?: tab?.url ?: address
            pendingUrl = null
            runCatching { view.loadUrl(target) }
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
            // Banyak situs memakai window.open / target=_blank (login OAuth, link luar).
            // Tanpa ini klik-nya tidak melakukan apa-apa dan halaman terlihat "blank".
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            // WebView dikenali situs dari token "wv" / "Version/4.0" lalu diblokir
            // (Cloudflare, login OAuth) dan hasilnya halaman putih kosong.
            userAgentString = chromeLikeUserAgent(userAgentString)
        }
        // Claude, login OAuth, dan situs ber-CAPTCHA butuh cookie pihak ketiga.
        runCatching { CookieManager.getInstance().setAcceptThirdPartyCookies(view, true) }

        // Root cause white screen di Compose: WebView menggambar background putih
        // di luar batasnya (unbounded) dan dapat menutupi Compose yang digambar
        // sesudahnya. Buat background transparan + clip ke batas view supaya panel
        // error benar-benar terlihat saat WebView disembunyikan/dijeda.
        runCatching { view.setBackgroundColor(Color.TRANSPARENT) }
        runCatching {
            view.clipToOutline = true
            view.outlineProvider = android.view.ViewOutlineProvider.BOUNDS
        }

        view.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                if (url != null) address = url
                pageError = null
                syncButtons(view)
                // Fallback native: jika setelah beberapa detik halaman masih challenge /
                // blank (tidak bergantung JS), tampilkan panel error agar tidak putih.
                val capturedUrl = url
                view.postDelayed({
                    if (view !== webView) return@postDelayed
                    if (pageError != null) return@postDelayed
                    val currentHost = runCatching { Uri.parse(view.url ?: "").host }.getOrNull()
                    val capturedHost = runCatching { Uri.parse(capturedUrl ?: "").host }.getOrNull()
                    if (capturedHost != null && currentHost != null && currentHost != capturedHost) return@postDelayed
                    val titleLower = view.title?.lowercase() ?: ""
                    val urlLower = (view.url ?: "").lowercase()
                    if (titleLower.contains("just a moment") || titleLower.contains("attention required") ||
                        titleLower.contains("checking your browser") || urlLower.contains("__cf_chl")
                    ) {
                        pageError = httpErrorHint(403)
                    }
                }, 8000L)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (url != null) address = url
                val title = view.title?.takeIf { it.isNotBlank() }
                if (title != null) pageTitle = title
                activeTab?.let { tab ->
                    updateTab(tab.id) {
                        it.copy(
                            url = url ?: it.url,
                            title = title ?: it.title,
                            spaceId = it.spaceId
                        )
                    }
                }
                progress = 1f
                syncButtons(view)
                saveLastUrl(view)
                // Jaring pengaman: sebagian navigasi tidak memicu doUpdateVisitedHistory.
                if (url != null && url != lastRecorded) recordVisit(view, isReload = false, url = url)
                // Deteksi halaman yang secara efektif diblokir / kosong (mis. challenge
                // Cloudflare yang lolos HTTP 200, atau halaman putih tanpa konten).
                // onReceivedHttpError hanya menangkap status >=400; challenge yang gagal
                // sering berakhir 200 dengan body kosong / "Just a moment...".
                val capturedUrl = url
                // Deteksi segera dari title (tidak bergantung evaluateJavascript).
                val titleLower = view.title?.lowercase() ?: ""
                if (titleLower.contains("just a moment") || titleLower.contains("attention required") ||
                    titleLower.contains("checking your browser")
                ) {
                    if (pageError == null) pageError = httpErrorHint(403)
                }
                view.postDelayed({
                    if (view !== webView) return@postDelayed
                    val currentHost = runCatching { Uri.parse(view.url ?: "").host }.getOrNull()
                    val capturedHost = runCatching { Uri.parse(capturedUrl ?: "").host }.getOrNull()
                    if (capturedHost != null && currentHost != null && currentHost != capturedHost) return@postDelayed
                    runCatching {
                        view.evaluateJavascript(
                            "(function(){try{var t=(document.title||'').toLowerCase();var b=document.body?(document.body.innerText||''):'';var h=document.documentElement?(document.documentElement.outerHTML||''):'';var hl=h.toLowerCase();if(hl.indexOf('challenges.cloudflare.com')!==-1||hl.indexOf('challenge-platform')!==-1||hl.indexOf('cf-challenge')!==-1||hl.indexOf('turnstile')!==-1||hl.indexOf('cdn-cgi/challenge')!==-1||t.indexOf('just a moment')!==-1||t.indexOf('attention required')!==-1||b.toLowerCase().indexOf('just a moment')!==-1||b.toLowerCase().indexOf('checking your browser')!==-1||b.toLowerCase().indexOf('verify you are human')!==-1||b.toLowerCase().indexOf('enable javascript and cookies')!==-1||b.toLowerCase().indexOf('attention required')!==-1)return 'cf';var bt=b.replace(/\\s+/g,' ').trim();if(!bt||bt.length<100)return 'blank';return 'ok';}catch(e){return 'err';}})()"
                        ) { result ->
                            val r = result?.trim()?.trim('"') ?: ""
                            // Jika callback null/kosong/exception, anggap blank agar tidak putih.
                            val verdict = if (r.isEmpty() || r == "null" || r == "err") "blank" else r
                            if (verdict == "cf" || verdict == "blank") {
                                if (pageError == null) {
                                    pageError = if (verdict == "cf") httpErrorHint(403) else "Halaman terlihat kosong. Coba \"Buka di browser\"."
                                }
                            }
                        }
                    }
                }, 2500L)
                // Cadangan kedua: challenge Cloudflare kadang baru menampilkan
                // layar putih setelah beberapa detik; pastikan panel error muncul.
                view.postDelayed({
                    if (view !== webView) return@postDelayed
                    if (pageError != null) return@postDelayed
                    val currentHost = runCatching { Uri.parse(view.url ?: "").host }.getOrNull()
                    val capturedHost = runCatching { Uri.parse(capturedUrl ?: "").host }.getOrNull()
                    if (capturedHost != null && currentHost != null && currentHost != capturedHost) return@postDelayed
                    runCatching {
                        view.evaluateJavascript(
                            "(function(){try{var b=document.body?(document.body.innerText||''):'';var t=(document.title||'').toLowerCase();if(t.indexOf('just a moment')!==-1||b.toLowerCase().indexOf('just a moment')!==-1)return 'cf';var bt=b.replace(/\\s+/g,' ').trim();if(!bt||bt.length<100)return 'blank';return 'ok';}catch(e){return 'blank';}})()"
                        ) { result ->
                            val r = result?.trim()?.trim('"') ?: ""
                            if (r == "cf" || r == "blank" || r.isEmpty() || r == "null") {
                                if (pageError == null) {
                                    pageError = if (r == "cf") httpErrorHint(403) else "Halaman terlihat kosong. Coba \"Buka di browser\"."
                                }
                            }
                        }
                    }
                }, 6000L)
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                if (url != null) address = url
                recordVisit(view, isReload, url)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val scheme = uri.scheme ?: return false
                if (scheme == "http" || scheme == "https" || scheme == "file" || scheme == "about") return false
                return openExternal(uri)
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (!request.isForMainFrame) return
                pageError = friendlyError(error.errorCode, error.description?.toString())
                progress = 1f
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                errorResponse: WebResourceResponse
            ) {
                if (!request.isForMainFrame) return
                val code = errorResponse.statusCode
                if (code < 400) return
                pageError = httpErrorHint(code)
                progress = 1f
            }

            override fun onRenderProcessGone(
                view: WebView,
                detail: RenderProcessGoneDetail
            ): Boolean {
                pageError = "Mesin WebView berhenti saat membuka halaman ini. Coba muat ulang."
                webView = null
                sessionKey++
                return true
            }
        }

        view.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress = newProgress / 100f
            }

            override fun onReceivedTitle(view: WebView, title: String?) {
                if (title.isNullOrBlank()) return
                pageTitle = title
                activeTab?.let { tab -> updateTab(tab.id) { it.copy(title = title) } }
            }

            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message
            ): Boolean {
                openPopupInTab(resultMsg)
                return true
            }
        }

        attachBridge(view)
    }

    /**
     * window.open() / target=_blank tidak punya WebView tujuan sendiri di app ini.
     * WebView sementara dipakai untuk menangkap URL-nya, lalu URL itu dibuka di tab baru.
     */
    private fun openPopupInTab(resultMsg: Message) {
        val transport = resultMsg.obj as? WebView.WebViewTransport ?: return
        val probe = WebView(app)
        var captured = false

        fun capture(url: String?) {
            if (captured) return
            captured = true
            transport.webView = null
            runCatching { probe.stopLoading() }
            probe.post { runCatching { probe.destroy() } }
            openPopupUrl(url)
        }

        probe.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                capture(request.url?.toString())
                return true
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                capture(url)
            }
        }
        transport.webView = probe
        runCatching { resultMsg.sendToTarget() }
    }

    private fun openPopupUrl(url: String?) {
        val target = url?.takeIf { it.isNotBlank() && it != "about:blank" } ?: return
        val lower = target.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            newTab(target)
        } else {
            runCatching { Uri.parse(target) }.getOrNull()?.let { openExternal(it) }
        }
    }

    private fun openExternal(uri: Uri): Boolean = runCatching {
        app.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(true)

    /**
     * Jembatan opsional untuk situs terdaftar: window.Trafade.postMessage('{"type":"switchProfile","profile":"Kerja"}')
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
    fun reload() {
        pageError = null
        webView?.reload()
    }
    fun stop() = webView?.stopLoading()
    fun clearError() { pageError = null; syncWebViewVisibility() }
    /** Pastikan WebView tidak merender di atas panel error (hardware layer). */
    fun syncWebViewVisibility() {
        val view = webView ?: return
        if (pageError != null) {
            view.visibility = View.GONE
            // Hentikan rendering/JS WebView agar surface hardware-nya tidak tetap
            // menutupi Compose (View.GONE saja bisa tertinggal pada beberapa device).
            runCatching { view.onPause() }
            runCatching { view.stopLoading() }
        } else {
            view.visibility = View.VISIBLE
            runCatching { view.onResume() }
        }
    }

    /** Buka halaman yang sedang tampil di browser lain (Chrome) lewat intent VIEW. */
    fun openExternally() {
        val url = webView?.url?.takeIf { it.isNotBlank() } ?: address
        runCatching { Uri.parse(url) }.getOrNull()?.let { openExternal(it) }
    }
    fun retry() {
        pageError = null
        val view = webView
        if (view == null) sessionKey++ else view.reload()
    }

    fun submit(input: String) {
        val text = input.trim()
        if (text.isEmpty()) return
        val url = if (looksLikeUrl(text)) normalizeUrl(text) else searchUrl(text)
        address = url
        lastRecorded = null
        pageError = null
        progress = 0f
        screen = Screen.BROWSER
        activeTab?.let { tab -> updateTab(tab.id) { it.copy(url = url) } }
        webView?.loadUrl(url)
    }

    fun openHome() {
        currentSpace = null
        screen = Screen.BROWSER
        lastRecorded = null
        pageError = null
        val tab = activeTab
        if (tab != null && tab.url == HOME && !canGoBack) {
            webView?.loadUrl(HOME)
            return
        }
        newTab(HOME)
    }

    fun openSpace(space: Space?) {
        if (space == null) {
            openHome()
            return
        }
        currentSpace = space
        val profile = currentProfile
        if (profile == null) {
            newTab(space.startUrl, space.id)
            return
        }
        scope.launch {
            val saved = repo.lastUrl(space.id, profile.id)
            val url = saved?.takeIf { it.isNotBlank() } ?: space.startUrl
            newTab(url = url, spaceId = space.id)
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
        currentSpace = null
        // Tab milik profil lama tidak dibawa: tiap profil mulai dari beranda sendiri.
        val tab = Tab(id = nextTabId++, title = "Beranda")
        tabs = listOf(tab)
        activeTabId = tab.id
        address = HOME
        pageTitle = "Trafade"
        canGoBack = false
        canGoForward = false
        lastRecorded = null
        pageError = null
        progress = 1f
        sessionKey++
        scope.launch { history = repo.history(profile.id) }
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
            activeTab?.let { tab -> updateTab(tab.id) { it.copy(spaceId = space.id) } }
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
        scope.launch { history = repo.history(currentProfile?.id ?: 0) }
    }

    fun clearHistory() {
        val profile = currentProfile ?: return
        scope.launch {
            repo.clearHistory(profile.id)
            history = emptyList()
            notice = "Riwayat profil ${profile.name} dihapus"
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
                uri.getQueryParameter("url")?.let { newTab(it) }
            }
        }
    }

    // ------------------------------------------------------------- Internal

    fun persistSession() {
        val view = webView ?: return
        val tab = activeTab ?: return
        val url = view.url ?: return
        val bundle = Bundle()
        runCatching { view.saveState(bundle) }
        updateTab(tab.id) { it.copy(url = url, title = pageTitle, session = bundle) }
        if (tab.spaceId > 0) {
            val profile = currentProfile ?: return
            scope.launch { repo.saveLastUrl(tab.spaceId, profile.id, url) }
        }
    }

    private fun saveLastUrl(view: WebView) {
        val profile = currentProfile ?: return
        val url = view.url ?: return
        val spaceId = activeTab?.spaceId ?: 0L
        if (spaceId == 0L) return
        scope.launch { repo.saveLastUrl(spaceId, profile.id, url) }
    }

    private fun recordVisit(view: WebView, isReload: Boolean, url: String? = null) {
        val profile = currentProfile ?: return
        val target = url ?: view.url ?: return
        if (!isReload && target == lastRecorded) return
        if (target == HOME) return
        lastRecorded = target
        val spaceId = activeTab?.spaceId ?: 0L
        val title = view.title
        scope.launch {
            repo.recordVisit(spaceId, profile.id, target, title)
            if (screen == Screen.HISTORY) history = repo.history(profile.id)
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

    /**
     * Buang penanda WebView dari User-Agent supaya situs melihat Chrome Android biasa.
     * Token yang dibuang: "; wv)" dan "Version/4.0 ".
     */
    private fun chromeLikeUserAgent(base: String): String {
        // Buang semua penanda WebView yang membuat situs menganggap app ini in-app
        // browser. Jangan tambahkan token kustom (fingerprint tambahan).
        val cleaned = base
            .replace("; wv)", ")")
            .replace("; wv;", ";")
            .replace("; wv", "")
            .replace("(wv)", "")
            .replace("Version/4.0 ", "")
            .replace("Version/4.0", "")
            .trim()
        return if (cleaned.isEmpty()) base else cleaned
    }

    private fun httpErrorHint(code: Int): String = when (code) {
        403, 429, 503 ->
            "Situs menolak permintaan (kode $code). Biasanya karena proteksi bot (Cloudflare) yang tidak bisa dilalui browser bawaan aplikasi. Coba \"Buka di browser\"."
        else -> "Server situs menjawab dengan kode $code."
    }

    private fun friendlyError(code: Int, description: String?): String = when (code) {
        WebViewClient.ERROR_HOST_LOOKUP ->
            "Alamat situs tidak ditemukan. Periksa ejaan URL atau koneksi internet."
        WebViewClient.ERROR_CONNECT, WebViewClient.ERROR_TIMEOUT ->
            "Situs tidak merespons. Coba lagi sebentar lagi."
        WebViewClient.ERROR_FAILED_SSL_HANDSHAKE ->
            "Koneksi aman ke situs ini gagal (sertifikat SSL)."
        WebViewClient.ERROR_UNSUPPORTED_SCHEME ->
            "Jenis alamat ini tidak didukung browser."
        else -> description?.takeIf { it.isNotBlank() } ?: "Halaman gagal dimuat (kode $code)."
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
