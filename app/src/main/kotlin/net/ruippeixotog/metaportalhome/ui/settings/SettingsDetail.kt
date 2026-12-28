package net.ruippeixotog.metaportalhome.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ruippeixotog.metaportalhome.Layout
import net.ruippeixotog.metaportalhome.Settings
import net.ruippeixotog.metaportalhome.core.Background
import net.ruippeixotog.metaportalhome.core.Sun
import net.ruippeixotog.metaportalhome.ui.*

/**
 * The sections of the settings, in the order they are listed.
 *
 * To add one:
 * 1. Name it here.
 * 2. Write its [Summary] and its settings in this package, in a file of its own, out of [Setting]
 *    and [Group].
 * 3. List both in [SettingsDetail].
 */
enum class SettingsSection(val title: String, val icon: ImageVector) {
    APPEARANCE("Appearance", Icons.Rounded.Palette),
    ACCOUNTS("Accounts", Icons.Rounded.AccountCircle),
    ASSISTANT("Voice assistant", Icons.Rounded.Mic),
    SLEEP("Sleep", Icons.Rounded.Bedtime),
    PROTECTION("Protected mode", Icons.Rounded.Lock),
    DASHBOARD("Dashboard", Icons.Rounded.Dashboard),
}

/**
 * The sections on the left, each with its [Summary], and the chosen one on the right. The size is
 * the same for every section, and shrinks to fit when everything is enlarged.
 */
@Composable
internal fun SettingsDetail(
    first: SettingsSection,
    settings: Settings,
    layout: Layout,
    background: Background,
    sun: Sun,
    idleAfter: Int,
) {
    var section by remember { mutableStateOf(first) }
    Row(Modifier.width(960.dp).height(520.dp), Arrangement.spacedBy(36.dp)) {
        Column(Modifier.width(256.dp).verticalScroll(rememberScrollState())) {
            Words(
                "Settings",
                type(30.sp, 600),
                modifier = Modifier.padding(start = 16.dp, bottom = 22.dp),
            )
            SettingsSection.entries.forEach {
                val summary =
                    when (it) {
                        SettingsSection.APPEARANCE -> appearanceSummary(settings, background)
                        SettingsSection.ACCOUNTS -> accountsSummary()
                        SettingsSection.ASSISTANT -> assistantSummary(settings)
                        SettingsSection.SLEEP -> sleepSummary(settings, idleAfter)
                        SettingsSection.PROTECTION -> protectionSummary()
                        SettingsSection.DASHBOARD -> dashboardSummary(layout)
                    }
                SectionTab(it, summary, it == section) { section = it }
            }
        }
        Column(Modifier.weight(1f)) {
            Heading(section.title)
            key(section) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    when (section) {
                        SettingsSection.APPEARANCE -> AppearanceSettings(settings, background, sun)
                        SettingsSection.ACCOUNTS -> AccountSettings()
                        SettingsSection.ASSISTANT -> AssistantSettings(settings)
                        SettingsSection.SLEEP -> SleepSettings(settings, idleAfter)
                        SettingsSection.PROTECTION -> ProtectionSettings()
                        SettingsSection.DASHBOARD -> DashboardSettings(settings, layout)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTab(
    section: SettingsSection,
    summary: Summary,
    chosen: Boolean,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val back by animateColorAsState(if (chosen) p.raised else p.card, label = "section")
    Row(
        Modifier.fillMaxWidth()
            .semantics {
                role = Role.Tab
                selected = chosen
            }
            .press(onClick = onClick)
            .clip(RoundedCornerShape(22.dp))
            .background(back)
            .heightIn(min = 76.dp)
            .padding(horizontal = 16.dp),
        Arrangement.spacedBy(14.dp),
        Alignment.CenterVertically,
    ) {
        Icon(section.icon, null, Modifier.size(26.dp), if (chosen) p.ink else p.soft)
        Column {
            Words(section.title, Type.title)
            Words(summary.text, Type.label, if (summary.wrong) p.bad else p.soft)
        }
    }
}
