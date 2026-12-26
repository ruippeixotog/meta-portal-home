package net.ruippeixotog.metaportalhome.ui.widgets

import androidx.compose.runtime.Composable
import net.ruippeixotog.metaportalhome.core.sources.Entity
import net.ruippeixotog.metaportalhome.ui.LocalEngine
import net.ruippeixotog.metaportalhome.ui.Toggle
import net.ruippeixotog.metaportalhome.ui.power

/** Turns [e] on and off. It is hidden while the device can't be reached. */
@Composable
internal fun PowerToggle(source: String, e: Entity?, name: String) {
    val engine = LocalEngine.current
    if (e?.reachable == true) Toggle(e.isOn, "Switch $name") { engine.power(source, e.id, it) }
}
