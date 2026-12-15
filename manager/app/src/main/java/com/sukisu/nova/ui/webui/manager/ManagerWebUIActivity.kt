package com.sukisu.nova.ui.webui.manager

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebResourceRequest
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import com.sukisu.nova.BuildConfig
import com.sukisu.nova.ui.webui.WebUIState
import com.sukisu.nova.ui.webui.WebViewInterface

/**
 * Standalone file-manager WebUI. Loads assets/webui/manager.html directly from the APK assets via
 * file:///android_asset (the WebViewAssetLoader route did not render on some WebView builds).
 */
@SuppressLint("SetJavaScriptEnabled")
class ManagerWebUIActivity : ComponentActivity() {

    private lateinit var state: WebUIState
    private var pageFile: String = "disguise.html"

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        pageFile = when (intent?.getStringExtra("page")) {
            "file" -> "file_manager.html"
            "hide" -> "hide_apps.html"
            "sh" -> "sh_exec.html"
            "guard" -> "guard.html"
            "term" -> "terminal.html"
            else -> "disguise.html"
        }
        state = WebUIState().apply { modDir = "/data/adb/modules" }
        val webView = buildManagerWebView(this, state, pageFile)
        setContentView(webView)
    }

    override fun onDestroy() {
        runCatching { state.dispose(this) }
        super.onDestroy()
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun buildManagerWebView(activity: Activity, state: WebUIState, pageFile: String): WebView {
    val view = WebView(activity)
    view.setBackgroundColor(Color.parseColor("#120d1c"))
    WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)

    view.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        allowFileAccess = true
        allowFileAccessFromFileURLs = false
        allowContentAccess = true
        setSupportZoom(false)
        builtInZoomControls = false
    }

    view.webViewClient = object : WebViewClient() {
        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            if (view != null) state.onPageStarted(view)
            super.onPageStarted(view, url, favicon)
        }

        override fun shouldOverrideUrlLoading(v: WebView?, req: WebResourceRequest?): Boolean {
            val u = req?.url?.toString() ?: return false
            return !u.startsWith("file:///android_asset/")
        }
        override fun onPageFinished(v: WebView?, url: String?) {
            Log.d("GamesSUManagerWebUI", "Manager page loaded: $url")
        }
        override fun onReceivedError(
            v: WebView?, errorCode: Int, description: String?, failingUrl: String?,
        ) {
            Log.e("GamesSUManagerWebUI", "WebView error $errorCode $description @ $failingUrl")
        }
    }
    view.webChromeClient = object : WebChromeClient() {
        override fun onJsAlert(
            v: WebView?, url: String?, message: String?, result: JsResult?,
        ): Boolean {
            if (result == null) return false
            result.confirm()
            return true
        }
    }

    state.webView = view
    view.addJavascriptInterface(WebViewInterface(state), "ksu")
    view.addJavascriptInterface(ManagerWebUIInterface(state), "ksu_manager")

    Log.d("GamesSUManagerWebUI", "Loading manager page: file:///android_asset/webui/manager.html")
    val url = "file:///android_asset/webui/$pageFile"
    Log.d("GamesSUManagerWebUI", "Loading manager page: $url")
    view.loadUrl(url)
    return view
}
