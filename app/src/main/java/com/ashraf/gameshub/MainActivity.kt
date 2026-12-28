package com.ashraf.gameshub

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewAssetLoader

class MainActivity : ComponentActivity() {
    private var webView: WebView? = null
    private lateinit var root: FrameLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { WindowCompat.setDecorFitsSystemWindows(window, false) }
        runCatching {
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
        }
        runCatching { hideSystemBars() }
        runCatching { WebView.setWebContentsDebuggingEnabled(true) }

        root = FrameLayout(this)
        root.setBackgroundColor(BG)
        setContentView(root)

        mountWebView()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val wv = webView
                if (wv == null) {
                    finish()
                    return
                }
                val called = runCatching {
                    wv.evaluateJavascript("(window.__hubBack ? window.__hubBack() : false)") { result ->
                        if (result != "true") {
                            isEnabled = false
                            onBackPressedDispatcher.onBackPressed()
                        }
                    }
                }
                if (called.isFailure) {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun mountWebView() {
        val wv = createWebViewWithRetry()
        if (wv == null) {
            showFallback()
            return
        }
        webView = wv
        root.removeAllViews()
        root.addView(
            wv,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
    }

    /**
     * On some Samsung devices on Android 16 creating a WebView throws
     * Resources$NotFoundException ("failed to redirect ResourcesImpl") on the
     * first attempt and succeeds on a retry. Retry a few times, and never let
     * a WebView failure take the app down.
     */
    private fun createWebViewWithRetry(): WebView? {
        var lastError: Throwable? = null
        for (attempt in 1..6) {
            try {
                return buildWebView()
            } catch (t: Throwable) {
                lastError = t
                Log.e(TAG, "WebView startup failed (attempt $attempt)", t)
                try {
                    Thread.sleep(150L)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
        }
        Log.e(TAG, "WebView could not start after retries", lastError)
        return null
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildWebView(): WebView {
        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
        val wv = WebView(this)
        try {
            wv.setBackgroundColor(BG)
            wv.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                setSupportZoom(false)
                builtInZoomControls = false
                displayZoomControls = false
                textZoom = 100
                mediaPlaybackRequiresUserGesture = false
                cacheMode = WebSettings.LOAD_DEFAULT
            }
            wv.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest
                ): WebResourceResponse? {
                    return assetLoader.shouldInterceptRequest(request.url)
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest
                ): Boolean {
                    return true
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?
                ): Boolean {
                    Log.e(TAG, "WebView renderer gone, recreating")
                    val dead = view ?: return true
                    if (webView === dead) webView = null
                    runCatching { (dead.parent as? ViewGroup)?.removeView(dead) }
                    runCatching { dead.destroy() }
                    root.post { mountWebView() }
                    return true
                }
            }
            wv.loadUrl("https://appassets.androidplatform.net/assets/index.html")
            return wv
        } catch (t: Throwable) {
            runCatching { wv.destroy() }
            throw t
        }
    }

    private fun showFallback() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            setBackgroundColor(BG)
        }
        val msg = TextView(this).apply {
            text = "مش قادر أشغّل الألعاب دلوقتي.\nجرّب تحديث Android System WebView من متجر Play أو اضغط «حاول تاني»."
            setTextColor(0xFFE9EDEF.toInt())
            textSize = 16f
            gravity = Gravity.CENTER
        }
        val retry = Button(this).apply {
            text = "حاول تاني"
            setOnClickListener {
                root.removeAllViews()
                mountWebView()
            }
        }
        box.addView(msg)
        box.addView(retry)
        root.removeAllViews()
        root.addView(
            box,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
    }

    private fun hideSystemBars() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) runCatching { hideSystemBars() }
    }

    override fun onResume() {
        super.onResume()
        runCatching { webView?.onResume() }
    }

    override fun onPause() {
        runCatching { webView?.onPause() }
        super.onPause()
    }

    override fun onDestroy() {
        val wv = webView
        webView = null
        if (wv != null) {
            runCatching { (wv.parent as? ViewGroup)?.removeView(wv) }
            runCatching { wv.destroy() }
        }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "GamesHub"
        private val BG = 0xFF0B141A.toInt()
    }
}
