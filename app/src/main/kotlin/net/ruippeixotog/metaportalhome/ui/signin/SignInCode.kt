package net.ruippeixotog.metaportalhome.ui.signin

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ruippeixotog.metaportalhome.core.DeviceCode
import net.ruippeixotog.metaportalhome.ui.*

/** Signs in on a phone, by entering a code there. */
@Composable
internal fun SignInCodeDetail(code: DeviceCode) {
    val address = code.url.removePrefix("https://").removePrefix("www.")
    ScanSheet(
        "Sign in to Google",
        "On your phone, scan this or go to $address, then enter the code",
        code.url,
        10.dp,
    ) {
        Words(code.code, type(46.sp, 600))
        Words("This closes by itself once you’ve signed in", Type.body, soft, lines = 2)
    }
}
