package net.ruippeixotog.metaportalhome

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import java.lang.ref.WeakReference
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Makes the dashboard the device's Home app, and gives that back. The manifest's `Home` alias is
 * what Android accepts as a Home app. It is disabled until the dashboard asks to be one, so other
 * devices never see a choice of Home apps.
 *
 * Android runs a Home app in a task of its own, which can open a second [activity]. The one on the
 * screen closes any other.
 */
class HomeApp(private val activity: ComponentActivity) {
    private enum class Request {
        NONE,
        ASKED,
        SHOWN,
    }

    private val packages = activity.packageManager
    private val alias =
        ComponentName(
            activity.packageName,
            "${MainActivity::class.java.name.substringBeforeLast('.')}.Home",
        )
    private val home =
        Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    private var request = Request.NONE
    private var askedAt = 0L
    private var passedOn: Intent? = null

    /** Whether the dashboard is the Home app now. */
    val active = MutableStateFlow(isHome())

    /** Whether Android refused without asking. */
    val blocked = MutableStateFlow(false)

    private val role =
        activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            // After "Don't ask again", Android refuses at once. The alias stays enabled, which lets
            // adb set the Home app.
            blocked.value = !isHome() && SystemClock.elapsedRealtime() - askedAt < 600
            if (blocked.value) request = Request.NONE
        }

    init {
        opened += WeakReference(activity)
    }

    /**
     * Asks to be the Home app, or stops being it. Android then opens the Home app that takes over.
     */
    fun set(on: Boolean) =
        if (on) ask()
        else {
            enable(false)
            activity.finishAndRemoveTask()
        }

    /** Opens the device's own home screen. */
    fun openOriginal() {
        val component = original() ?: return
        originalOpenedAt = SystemClock.elapsedRealtime()
        activity.startActivity(Intent(home).setComponent(component))
    }

    /**
     * Passes on a request to go home that the device's own home screen meant for itself. A Portal's
     * launcher opens with its screensaver, and then goes home to leave it, which would lead back to
     * the dashboard. Android allows this only once [activity] is on the screen, so [onResume] sends
     * it.
     */
    fun passOn(intent: Intent) {
        val component = original() ?: return
        if (
            !intent.hasCategory(Intent.CATEGORY_HOME) ||
                activity.referrer?.host != component.packageName
        )
            return
        if (SystemClock.elapsedRealtime() - originalOpenedAt > 10_000) return
        originalOpenedAt = NEVER
        passedOn = Intent(intent).setComponent(component)
    }

    fun onPause() {
        if (request == Request.ASKED) request = Request.SHOWN
    }

    fun onResume() {
        if (request == Request.SHOWN) {
            request = Request.NONE
            if (!isHome()) enable(false)
        }
        active.value = isHome()
        opened
            .mapNotNull { it.get() }
            .filter { it !== activity }
            .forEach { it.finishAndRemoveTask() }
        opened.retainAll { it.get() === activity }
        passedOn?.let {
            passedOn = null
            activity.startActivity(it)
        }
    }

    private fun ask() {
        enable(true)
        askedAt = SystemClock.elapsedRealtime()
        request = Request.ASKED
        if (Build.VERSION.SDK_INT >= 29)
            role.launch(
                activity
                    .getSystemService(RoleManager::class.java)
                    .createRequestRoleIntent(RoleManager.ROLE_HOME),
            )
        else
            runCatching { activity.startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
                .onFailure {
                    request = Request.NONE
                    enable(false)
                }
    }

    private fun original() =
        packages
            .queryIntentActivities(home, PackageManager.MATCH_DEFAULT_ONLY)
            .map { it.activityInfo }
            .firstOrNull {
                it.packageName != activity.packageName && it.packageName != "com.android.settings"
            }
            ?.let { ComponentName(it.packageName, it.name) }

    private fun enable(on: Boolean) =
        packages.setComponentEnabledSetting(
            alias,
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )

    private fun isHome() =
        packages.getComponentEnabledSetting(alias) ==
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED &&
            packages
                .resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo
                ?.packageName == activity.packageName

    private companion object {
        const val NEVER = -1_000_000L
        val opened = mutableListOf<WeakReference<ComponentActivity>>()
        var originalOpenedAt = NEVER
    }
}
