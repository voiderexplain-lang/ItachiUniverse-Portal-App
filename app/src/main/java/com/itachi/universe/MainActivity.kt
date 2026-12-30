package com.itachi.universe

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : AppCompatActivity() {

    private lateinit var rootContainer: FrameLayout
    private lateinit var contentContainer: FrameLayout
    private lateinit var webView: WebView
    private lateinit var fullscreenContainer: FrameLayout
    private lateinit var splashOverlay: LinearLayout
    private lateinit var offlineOverlay: LinearLayout
    private lateinit var retryButton: Button

    private lateinit var nativeBridge: NativeBridge
    private val mainHandler = Handler(Looper.getMainLooper())

    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    private var splashDismissed = false
    private var mainFrameFailed = false
    private var lastBackPressMs = 0L

    private val splashTimeoutRunnable = Runnable { hideSplashOverlay() }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = filePathCallback ?: return@registerForActivityResult
        filePathCallback = null
        val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        callback.onReceiveValue(uris)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        if (BuildConfig.SECURE_SCREEN_DEFAULT) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }

        rootContainer = findViewById(R.id.rootContainer)
        contentContainer = findViewById(R.id.contentContainer)
        webView = findViewById(R.id.webView)
        fullscreenContainer = findViewById(R.id.fullscreenContainer)
        splashOverlay = findViewById(R.id.splashOverlay)
        offlineOverlay = findViewById(R.id.offlineOverlay)
        retryButton = findViewById(R.id.retryButton)

        configureSystemBars()
        applyEdgeToEdgeInsets()
        configureWebView()
        setupBackNavigation()

        retryButton.setOnClickListener {
            mainFrameFailed = false
            offlineOverlay.visibility = View.GONE
            webView.visibility = View.VISIBLE
            loadPortalUrl()
        }

        // Safety fallback so splash always dismisses even on slow networks
        mainHandler.postDelayed(splashTimeoutRunnable, 3500L)
        loadPortalUrl()
    }

    private fun configureSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT

        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.isAppearanceLightStatusBars = true
        controller.isAppearanceLightNavigationBars = true
    }

    private fun applyEdgeToEdgeInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(contentContainer) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.allowFileAccess = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        settings.setSupportZoom(false)
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.textZoom = 100
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.cacheMode = WebSettings.LOAD_DEFAULT

        // Strip "; wv" from User-Agent and append native app identifier
        val cleanUa = settings.userAgentString
            .replace("; wv", "")
            .replace("wv)", ")")
            .trim()
        settings.userAgentString = "$cleanUa ItachiUniverseApp/2.0"

        // Zero website feel: no scrollbars, no overscroll glow
        webView.isVerticalScrollBarEnabled = false
        webView.isHorizontalScrollBarEnabled = false
        webView.overScrollMode = View.OVER_SCROLL_NEVER
        webView.setBackgroundColor(Color.parseColor("#FAF7F7"))

        // Enable first-party and third-party cookies
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        // Attach window.ItachiNative JS bridge
        nativeBridge = NativeBridge(this) { webView.settings.userAgentString }
        webView.addJavascriptInterface(nativeBridge, "ItachiNative")

        // Route all WebView downloads through native DownloadManager
        webView.setDownloadListener { url, _, contentDisposition, mimeType, _ ->
            val guessed = URLUtil.guessFileName(url, contentDisposition, mimeType)
            nativeBridge.downloadFile(url, guessed)
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase().orEmpty()
                if (scheme == "http" || scheme == "https") {
                    val urlStr = uri.toString()
                    if (urlStr.startsWith("https://t.me/") ||
                        urlStr.startsWith("http://t.me/") ||
                        urlStr.startsWith("https://wa.me/") ||
                        urlStr.startsWith("https://api.whatsapp.com/")
                    ) {
                        nativeBridge.openExternalUrl(urlStr)
                        return true
                    }
                    return false
                }
                // Handle tg://, whatsapp://, mailto:, tel:, intent:// etc.
                nativeBridge.openExternalUrl(uri.toString())
                return true
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                CookieManager.getInstance().flush()
                if (!mainFrameFailed) {
                    injectNativeFeelCss(view)
                    hideSplashOverlay()
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    mainFrameFailed = true
                    hideSplashOverlay()
                    webView.visibility = View.GONE
                    offlineOverlay.visibility = View.VISIBLE
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun getDefaultVideoPoster(): Bitmap {
                return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null) return
                if (customView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                customView = view
                customViewCallback = callback

                fullscreenContainer.removeAllViews()
                fullscreenContainer.addView(
                    view,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                fullscreenContainer.visibility = View.VISIBLE
                contentContainer.visibility = View.GONE

                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                setFullscreenSystemBars(true)
            }

            override fun onHideCustomView() {
                exitFullscreenVideo()
            }

            override fun onShowFileChooser(
                webView: WebView?,
                callback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                filePathCallback?.onReceiveValue(null)
                filePathCallback = callback
                return try {
                    val intent = fileChooserParams?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                    }
                    fileChooserLauncher.launch(intent)
                    true
                } catch (_: ActivityNotFoundException) {
                    filePathCallback = null
                    Toast.makeText(this@MainActivity, "No file picker available", Toast.LENGTH_SHORT).show()
                    false
                }
            }
        }
    }

    private fun loadPortalUrl() {
        mainFrameFailed = false
        val headers = mapOf(
            "X-Itachi-App" to "native-android",
            "X-Itachi-Secret" to BuildConfig.APP_HEADER_SECRET,
            "X-Itachi-Device-Id" to DeviceId.get(this)
        )
        webView.loadUrl(BuildConfig.WEB_APP_URL, headers)
    }

    private fun injectNativeFeelCss(view: WebView?) {
        val js = """
            (function() {
              if (document.getElementById('itachi-native-feel-css')) return;
              var style = document.createElement('style');
              style.id = 'itachi-native-feel-css';
              style.textContent = '* { -webkit-tap-highlight-color: transparent !important; -webkit-touch-callout: none !important; -webkit-user-select: none; user-select: none; } input, textarea, [contenteditable="true"] { -webkit-user-select: text !important; user-select: text !important; }';
              (document.head || document.documentElement).appendChild(style);
            })();
        """.trimIndent()
        view?.evaluateJavascript(js, null)
    }

    private fun hideSplashOverlay() {
        if (splashDismissed) return
        splashDismissed = true
        mainHandler.removeCallbacks(splashTimeoutRunnable)
        splashOverlay.animate()
            .alpha(0f)
            .setDuration(260L)
            .withEndAction { splashOverlay.visibility = View.GONE }
            .start()
    }

    private fun exitFullscreenVideo() {
        val view = customView ?: return
        fullscreenContainer.removeView(view)
        fullscreenContainer.visibility = View.GONE
        contentContainer.visibility = View.VISIBLE

        customView = null
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null

        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        setFullscreenSystemBars(false)
    }

    private fun setFullscreenSystemBars(hide: Boolean) {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        if (hide) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
            controller.isAppearanceLightStatusBars = true
            controller.isAppearanceLightNavigationBars = true
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Priority 1: Exit fullscreen video if active
                if (customView != null) {
                    exitFullscreenVideo()
                    return
                }

                // If offline screen is visible, handle double-back to exit
                if (offlineOverlay.visibility == View.VISIBLE) {
                    handleDoubleBackExit()
                    return
                }

                // Priority 2: Let web SPA handle back via window.__itachiNativeBack()
                webView.evaluateJavascript(
                    "(function(){ if (typeof window.__itachiNativeBack === 'function') { return window.__itachiNativeBack() ? 'handled' : 'exit'; } return 'fallback'; })();"
                ) { raw ->
                    val state = raw?.trim()?.trim('"') ?: "fallback"
                    when (state) {
                        "handled" -> return@evaluateJavascript
                        "exit" -> handleDoubleBackExit()
                        else -> {
                            if (webView.canGoBack()) {
                                webView.goBack()
                            } else {
                                handleDoubleBackExit()
                            }
                        }
                    }
                }
            }
        })
    }

    private fun handleDoubleBackExit() {
        val now = System.currentTimeMillis()
        if (now - lastBackPressMs < 2000L) {
            finish()
        } else {
            lastBackPressMs = now
            Toast.makeText(this, "Press back again to exit", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    override fun onPause() {
        webView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(splashTimeoutRunnable)
        filePathCallback?.onReceiveValue(null)
        filePathCallback = null
        webView.destroy()
        super.onDestroy()
    }
}
