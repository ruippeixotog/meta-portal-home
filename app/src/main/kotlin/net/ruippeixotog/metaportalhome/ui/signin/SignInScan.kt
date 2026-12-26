package net.ruippeixotog.metaportalhome.ui.signin

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import net.ruippeixotog.metaportalhome.LoginScan
import net.ruippeixotog.metaportalhome.ui.*

/** Signs in on a phone that is on the same network. */
@Composable
internal fun SignInScanDetail(scan: LoginScan) {
    val login = LocalEngine.current.login
    ScanSheet(
        "Sign in to ${scan.name}",
        "Scan this with your phone’s camera",
        scan.url,
        22.dp,
    ) {
        Words(
            "Your phone needs to be on the same Wi-Fi. This closes by itself once you’ve signed in",
            Type.body,
            soft,
            lines = 4,
        )
        Pill("Sign in here instead") { login.start(scan.key, here = true) {} }
    }
}
