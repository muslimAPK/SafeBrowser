package com.safebrowser.app

import android.app.Activity
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.*
import android.widget.*
import java.io.ByteArrayInputStream

private const val HOME = "https://www.google.com/?safe=active"

class MainActivity : Activity() {
    private lateinit var blocklist: Set<String>
    private lateinit var blockedPage: String
    private lateinit var address: EditText
    private lateinit var tabBar: LinearLayout
    private lateinit var content: FrameLayout
    private val tabs = mutableListOf<WebView>()
    private var current = 0
    private val web get() = tabs[current]

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        blocklist = assets.open("blocklist.txt").bufferedReader().useLines { lines ->
            lines.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toHashSet()
        }
        check(blocklist.isNotEmpty()) // بدون قائمة لا يعمل المتصفح
        blockedPage = assets.open("blocked.html").bufferedReader().readText()

        // طلبات Service Worker لا تمر على WebViewClient
        ServiceWorkerController.getInstance().setServiceWorkerClient(object : ServiceWorkerClient() {
            override fun shouldInterceptRequest(request: WebResourceRequest) =
                if (blocked(request.url)) response("") else null
        })

        address = EditText(this).apply {
            hint = "Search or URL"
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_GO
            setOnEditorActionListener { _, _, _ -> go(text.toString()); true }
        }
        tabBar = LinearLayout(this)
        content = FrameLayout(this)
        val bar = LinearLayout(this).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            addView(button("←") { if (web.canGoBack()) web.goBack() }, 130, -2)
            addView(button("→") { if (web.canGoForward()) web.goForward() }, 130, -2)
            addView(address, LinearLayout.LayoutParams(0, -2, 1f))
            addView(button("⟳") { web.reload() }, 130, -2)
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(HorizontalScrollView(context).apply { addView(tabBar) })
            addView(bar)
            addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        })
        newTab()
    }

    private fun button(label: String, action: () -> Unit) =
        Button(this).apply { text = label; isAllCaps = false; setOnClickListener { action() } }

    private fun blocked(uri: Uri) = uri.host?.let { Filter.isBlocked(it, blocklist) } == true

    private fun response(html: String) =
        WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(html.toByteArray()))

    private fun page(uri: Uri) = blockedPage.replace("%HOST%", TextUtils.htmlEncode(uri.host ?: ""))

    // يرجع الرابط المعدل، أو null إن لم يلزم تغيير
    private fun safeSearch(uri: Uri): String? {
        if (!uri.isHierarchical) return null
        val host = uri.host?.lowercase() ?: return null
        val path = uri.path ?: ""
        val (key, value) = when {
            Regex("(^|.*\\.)google\\.[a-z]{2,3}(\\.[a-z]{2})?").matches(host) &&
                Regex("/(search|images|imghp).*").matches(path) -> "safe" to "active"
            host == "bing.com" || host.endsWith(".bing.com") -> "adlt" to "strict"
            host == "duckduckgo.com" || host.endsWith(".duckduckgo.com") -> "kp" to "1"
            host.endsWith("search.yahoo.com") -> "vm" to "r"
            else -> return null
        }
        if (uri.getQueryParameters(key) == listOf(value)) return null
        val b = uri.buildUpon().clearQuery()
        uri.queryParameterNames.filter { it != key }.forEach { name ->
            uri.getQueryParameters(name).forEach { b.appendQueryParameter(name, it) }
        }
        return b.appendQueryParameter(key, value).build().toString()
    }

    private val client = object : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
            if (blocked(request.url)) response(if (request.isForMainFrame) page(request.url) else "") else null

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val uri = request.url
            // لا نفتح تطبيقات خارجية (intent: وغيرها)
            if (uri.scheme != "http" && uri.scheme != "https") return true
            if (blocked(uri)) {
                if (request.isForMainFrame) view.loadDataWithBaseURL(null, page(uri), "text/html", "utf-8", null)
                return true
            }
            if (!request.isForMainFrame) return false
            val safe = safeSearch(uri) ?: return false
            view.loadUrl(safe)
            return true
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            safeSearch(Uri.parse(url))?.let { view.loadUrl(it); return }
            if (view === web) address.setText(url.takeIf { it.startsWith("http") } ?: "")
        }

        override fun onPageFinished(view: WebView, url: String) = drawTabs()
    }

    private fun newTab() {
        val view = WebView(this)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
        }
        view.webViewClient = client
        tabs.add(view)
        content.addView(view)
        show(tabs.lastIndex)
        view.loadUrl(HOME)
    }

    private fun show(index: Int) {
        current = index
        tabs.forEachIndexed { i, v -> v.visibility = if (i == index) View.VISIBLE else View.GONE }
        address.setText(web.url?.takeIf { it.startsWith("http") } ?: "")
        drawTabs()
    }

    private fun closeTab() {
        val view = tabs.removeAt(current)
        content.removeView(view)
        view.destroy()
        if (tabs.isEmpty()) newTab() else show(tabs.lastIndex)
    }

    private fun drawTabs() {
        tabBar.removeAllViews()
        tabs.forEachIndexed { i, v ->
            val title = v.title?.take(14)?.ifBlank { null } ?: "تبويب"
            tabBar.addView(button(if (i == current) "● $title" else title) { show(i) })
        }
        tabBar.addView(button("+") { newTab() })
        tabBar.addView(button("×") { closeTab() })
    }

    private fun go(input: String) {
        val t = input.trim()
        if (t.isEmpty()) return
        val url = when {
            t.startsWith("http://") || t.startsWith("https://") -> t
            Regex("[^\\s/]+\\.[^\\s/]{2,}(/\\S*)?").matches(t) -> "https://$t"
            else -> "https://www.google.com/search?safe=active&q=" + Uri.encode(t)
        }
        val uri = Uri.parse(url)
        if (blocked(uri)) web.loadDataWithBaseURL(null, page(uri), "text/html", "utf-8", null)
        else web.loadUrl(safeSearch(uri) ?: url)
        web.requestFocus()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else @Suppress("DEPRECATION") super.onBackPressed()
    }
}
