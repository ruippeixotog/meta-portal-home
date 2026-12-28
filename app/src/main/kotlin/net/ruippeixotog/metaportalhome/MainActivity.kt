package net.ruippeixotog.metaportalhome

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.net.toUri
import java.util.concurrent.TimeUnit
import net.ruippeixotog.metaportalhome.ui.App
import okhttp3.OkHttpClient

class MainActivity : ComponentActivity() {
    private val http =
        OkHttpClient.Builder()
            .pingInterval(30, TimeUnit.SECONDS)
            .connectTimeout(10, TimeUnit.SECONDS)
            .build()

    private lateinit var home: HomeApp
    private lateinit var hearing: Hearing
    private lateinit var sight: Sight
    private val permission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            hearing.checkPermission()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        home = HomeApp(this)
        home.passOn(intent)
        hearing = Hearing(applicationContext, http)
        sight = Sight(applicationContext)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val settings = Settings(this)
        val layout = Layout(this, http, settings)
        val tokens = SecureTokens(this)
        val key = GeminiKey(tokens)
        val guard = guard(tokens)
        setContent {
            LaunchedEffect(Unit) { layout.watch() }
            val config by layout.config.collectAsState()
            val current = config
            if (current != null) {
                val engine = remember(current) { Engine(current, http, tokens, settings) }
                DisposableEffect(engine) { onDispose { engine.close() } }
                LaunchedEffect(engine) { engine.houseSource?.let { guard.watch(it.people) } }
                BackHandler {}
                App(
                    engine,
                    settings,
                    layout,
                    home,
                    hearing,
                    sight,
                    key,
                    guard,
                    { permission.launch(Manifest.permission.RECORD_AUDIO) },
                    ::browse,
                    ::dim,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        home.passOn(intent)
    }

    override fun onPause() {
        super.onPause()
        home.onPause()
        hearing.inFront.value = false
    }

    override fun onResume() {
        super.onResume()
        home.onResume()
        hearing.checkPermission()
        hearing.inFront.value = true
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        @Suppress("DEPRECATION")
        if (hasFocus)
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }

    private fun browse(url: String) = runOnUiThread {
        startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    }

    /** Sets the screen's brightness from 0 to 1, or back to the device's own when null. */
    private fun dim(level: Float?) {
        window.attributes =
            window.attributes.apply {
                screenBrightness = level ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
    }
}
