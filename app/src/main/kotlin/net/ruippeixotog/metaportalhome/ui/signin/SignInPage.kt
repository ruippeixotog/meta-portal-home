package net.ruippeixotog.metaportalhome.ui.signin

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup.LayoutParams
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import net.ruippeixotog.metaportalhome.LoginPage
import net.ruippeixotog.metaportalhome.R
import net.ruippeixotog.metaportalhome.ui.*

private const val FONT = "/dashboard-figtree.ttf"

/** A service's own sign-in page. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun SignInPageDetail(page: LoginPage) {
    val p = LocalPalette.current
    val zoom = LocalDensity.current.density / LocalResources.current.displayMetrics.density
    var ready by remember(page) { mutableStateOf(false) }
    var failed by remember(page) { mutableStateOf(false) }
    val shown by animateFloatAsState(if (ready && !failed) 1f else 0f, label = "page")
    Column(Modifier.width(if (page.styled) 520.dp else 640.dp)) {
        Heading("Sign in", page.name)
        Box(
            Modifier.fillMaxWidth()
                .height(if (page.styled) 300.dp else 540.dp)
                .clip(RoundedCornerShape(if (page.styled) 0.dp else 20.dp)),
            Alignment.Center,
        ) {
            AndroidView(
                { context ->
                    WebView(context).apply {
                        // Without a definite size, pages measured in vh come out empty.
                        layoutParams = LayoutParams(MATCH_PARENT, MATCH_PARENT)
                        setBackgroundColor(0)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        @Suppress("DEPRECATION")
                        if (android.os.Build.VERSION.SDK_INT >= 29 && page.styled)
                            settings.forceDark =
                                if (p.dark) WebSettings.FORCE_DARK_ON
                                else WebSettings.FORCE_DARK_OFF
                        webViewClient =
                            Client(
                                page.url,
                                if (page.styled) style(p, zoom) else null,
                                { ready = true },
                                { failed = true },
                            )
                        loadUrl(page.url)
                    }
                },
                Modifier.fillMaxSize().alpha(shown),
                onRelease = { it.destroy() },
            )
            if (failed) Words("${page.name} can’t be reached", Type.body, soft)
            else if (!ready) Words("Loading", Type.body, soft)
        }
    }
}

private class Client(
    url: String,
    private val css: String?,
    val ready: () -> Unit,
    val failed: () -> Unit,
) : WebViewClient() {
    private val home = url.toUri().authority

    /** The service's domain, such as `spotify.com`, for a web sign-in that spans several hosts. */
    private val domain = home?.takeIf { css == null }?.split('.')?.takeLast(2)?.joinToString(".")

    /** Keeps the view on the service and on the app's own return address. */
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url
        if (url.authority == home || url.host == "127.0.0.1") return false
        if (domain == null) return true
        // Frames hold checks that the service gets from others, such as a CAPTCHA.
        return request.isForMainFrame &&
            !(url.scheme == "https" && url.host.orEmpty().endsWith(".$domain"))
    }

    @SuppressLint("ResourceType") // Fonts are files too, so they open like raw resources.
    override fun shouldInterceptRequest(
        view: WebView,
        request: WebResourceRequest,
    ): WebResourceResponse? =
        if (request.url.path == FONT)
            WebResourceResponse("font/ttf", null, view.resources.openRawResource(R.font.figtree))
        else null

    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) = restyle(view)

    override fun onPageFinished(view: WebView, url: String) {
        restyle(view)
        // The form is drawn by a script after the page has loaded.
        view.postDelayed(ready, 350)
    }

    override fun onReceivedError(
        view: WebView,
        request: WebResourceRequest,
        error: WebResourceError,
    ) {
        if (request.isForMainFrame && request.url.authority == home) failed()
    }

    private fun restyle(view: WebView) {
        if (css == null) return
        view.evaluateJavascript(
            """(() => {
        if (!document.documentElement || document.getElementById('dashboard')) return;
        const s = document.createElement('style'); s.id = 'dashboard'; s.textContent = `$css`;
        document.documentElement.appendChild(s);
    })()""",
            null,
        )
    }
}

private fun Color.css() = "#%06x".format(toArgb() and 0xFFFFFF)

private fun style(p: Palette, zoom: Float) =
    """
@font-face { font-family: Figtree; src: url($FONT); font-weight: 300 900 }
html {
  color-scheme: ${if (p.dark) "dark" else "light"}; zoom: $zoom; background: transparent !important; color: ${p.ink.css()} !important;
  --primary-color: ${p.amber.css()}; --primary-text-color: ${p.ink.css()}; --secondary-text-color: ${p.soft.css()};
  --primary-background-color: transparent; --card-background-color: transparent; --error-color: ${p.bad.css()};
}
body, body * { font-family: Figtree, sans-serif !important }
body { padding: 0 !important; background: transparent !important; display: block !important }
.content, ha-authorize, ha-auth-flow, ha-authorize form { display: block; width: 100% !important; max-width: none !important; padding: 0 !important; margin: 0 !important }
body > :not(.content), canvas, .header, ha-authorize > ha-alert, ha-authorize .footer, ha-authorize h1 { display: none !important }
ha-authorize .card-content { background: none !important; border: 0 !important; box-shadow: none !important; padding: 0 !important; margin: 0 !important }
ha-auth-textfield .base { background: ${p.raised.css()} !important; border: 0 !important; border-radius: 18px !important }
ha-auth-textfield .base::before, ha-auth-textfield .base::after { display: none !important }
ha-auth-textfield input { color: ${p.ink.css()} !important; font-size: 19px !important; caret-color: ${p.amber.css()} }
ha-auth-textfield label { color: ${p.soft.css()} !important }
ha-authorize a, ha-authorize .forgot-password { color: ${p.soft.css()} !important; font-size: 15px !important }
ha-authorize form > div { width: 100% !important; max-width: none !important; box-sizing: border-box }
ha-button { width: 100% }
ha-button::part(base) { background: ${p.ink.css()} !important; color: ${p.background.css()} !important; border-radius: 28px !important; height: 56px !important; font: 600 18px Figtree }
"""
