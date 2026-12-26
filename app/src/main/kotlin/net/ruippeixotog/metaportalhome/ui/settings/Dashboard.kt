package net.ruippeixotog.metaportalhome.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import net.ruippeixotog.metaportalhome.Layout
import net.ruippeixotog.metaportalhome.Settings
import net.ruippeixotog.metaportalhome.ui.*

@Composable
internal fun dashboardSummary(layout: Layout): Summary {
    val error by layout.error.collectAsState()
    val isHome by LocalHome.current.active.collectAsState()
    return when {
        error != null -> Summary("Layout not updated", true)
        isHome -> Summary("Opens at startup")
        else -> Summary("Opens as an app")
    }
}

@Composable
internal fun DashboardSettings(settings: Settings, layout: Layout) {
    val p = LocalPalette.current
    val home = LocalHome.current
    val focus = LocalFocusManager.current
    val isHome by home.active.collectAsState()
    val blocked by home.blocked.collectAsState()
    val url by settings.layoutUrl.collectAsState()
    val error by layout.error.collectAsState()
    Setting(
        "Home app",
        if (blocked && !isHome)
            "Android was told not to ask again. The guide shows how to turn this on over USB"
        else "Opens when the Portal starts, and in place of its home screen",
    ) {
        Toggle(isHome, "Home app", home::set)
    }
    Group("Layout address", "Leave empty to use the file sent over USB") {
        val text = rememberTextFieldState(url)
        val save = {
            settings.setLayoutUrl(text.text.toString())
            focus.clearFocus()
        }
        Column {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Field(text, KeyboardType.Uri, Modifier.weight(1f), "https://", save)
                if (text.text.trim().toString() != url) Pill("Save", chosen = true, onClick = save)
            }
            error?.let {
                Words(
                    "Layout not updated: $it",
                    Type.body,
                    p.bad,
                    Modifier.padding(top = 12.dp),
                    5,
                )
            }
        }
    }
}
