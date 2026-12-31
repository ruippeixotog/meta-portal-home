package net.ruippeixotog.metaportalhome.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ruippeixotog.metaportalhome.Ears
import net.ruippeixotog.metaportalhome.Engine
import net.ruippeixotog.metaportalhome.GeminiKey
import net.ruippeixotog.metaportalhome.Hearing
import net.ruippeixotog.metaportalhome.HomeApp
import net.ruippeixotog.metaportalhome.Layout
import net.ruippeixotog.metaportalhome.Settings
import net.ruippeixotog.metaportalhome.Sight
import net.ruippeixotog.metaportalhome.core.Guard
import net.ruippeixotog.metaportalhome.core.PageConfig
import net.ruippeixotog.metaportalhome.core.Sun
import net.ruippeixotog.metaportalhome.core.ThemeMode
import net.ruippeixotog.metaportalhome.core.assistant.Speech
import net.ruippeixotog.metaportalhome.ui.settings.SettingsSection
import net.ruippeixotog.metaportalhome.ui.widgets.Widget

private val gap = 14.dp

/** How long the PIN pad waits for a touch before the clock returns. */
private const val PIN_PAD_WAIT = 30_000L
/** Minutes without a touch until the PIN is needed again, when the idle clock is off. */
private const val OPEN_FOR = 5

private val NOON = Sun(40.0, false)
private val MIDNIGHT = Sun(-30.0, false)

/** The sky to show: the real one, unless the layout asks for a theme that does not suit it. */
private fun sunFor(theme: ThemeMode, sun: Sun) =
    when {
        theme == ThemeMode.LIGHT && sun.dark -> NOON
        theme == ThemeMode.DARK && !sun.dark -> Sun(-4.0, false)
        else -> sun
    }

@Composable
fun App(
    engine: Engine,
    settings: Settings,
    layout: Layout,
    home: HomeApp,
    hearing: Hearing,
    sight: Sight,
    geminiKey: GeminiKey,
    guard: Guard,
    askPermission: () -> Unit,
    browse: (String) -> Unit,
    dim: (Float?) -> Unit,
) {
    val now by rememberNow()
    val config = engine.config
    val scale by settings.scale.collectAsState()
    val error by layout.error.collectAsState()
    val time = now.toLocalTime()
    val house by settings.place.collectAsState()
    // Sample data does not give away where the house is.
    val place = house.takeUnless { config.demo }
    val chosen by settings.background.collectAsState()
    val background = chosen ?: config.background
    val fixedSun by settings.fixedSun.collectAsState()
    val sun =
        fixedSun
            ?: sunFor(
                config.theme,
                place?.let { Sun.at(now.toInstant(), it) }
                    ?: if (time.hour in 8..17) NOON else MIDNIGHT,
            )
    val dark = sun.dark
    val night =
        between(time, LocalTime.parse(config.idle.nightFrom), LocalTime.parse(config.idle.nightTo))
    var detail by remember(engine) { mutableStateOf<Detail?>(null) }
    val code by engine.login.code.collectAsState()
    val page by engine.login.page.collectAsState()
    val form by engine.login.form.collectAsState()
    val scan by engine.login.scan.collectAsState()
    val login =
        form?.let { Detail.SignInForm(it.name) }
            ?: code?.let { Detail.SignInCode(it) }
            ?: page?.let { Detail.SignInPage(it) }
            ?: scan?.let { Detail.SignInScan(it) }
    // A sign-in that began in the settings ends there, where its result is shown.
    var afterSignIn by remember(engine) { mutableStateOf<Detail?>(null) }
    LaunchedEffect(login) {
        if (login != null) {
            if (detail is Detail.Settings) afterSignIn = Detail.Settings(SettingsSection.ACCOUNTS)
            detail = login
        } else {
            if (detail is Detail.SignIn) detail = afterSignIn
            afterSignIn = null
        }
    }
    var touched by remember { mutableIntStateOf(0) }
    val protection by guard.protection.collectAsState()
    val opened by guard.opened.collectAsState()
    val locked = protection.locks && !opened
    var idle by remember { mutableStateOf(locked) }
    val chosenAfter by settings.idleAfter.collectAsState()
    val idleAfter = chosenAfter ?: config.idle.after
    LaunchedEffect(locked) {
        if (locked) {
            detail = null
            engine.login.cancel()
            idle = true
        } else if (idleAfter == 0) idle = false
    }
    val inFront by hearing.inFront.collectAsState()
    val approach by settings.approach.collectAsState()
    val watching = approach && idleAfter > 0 && inFront
    LaunchedEffect(watching) { if (watching) sight.run(settings.reach) }
    val near by sight.near.collectAsState()
    // Somebody near keeps the dashboard awake, except at night.
    val attended = near && !night && !locked
    LaunchedEffect(attended) { if (attended) idle = false }
    LaunchedEffect(touched, login, idleAfter, locked, attended) {
        if (locked) {
            delay(PIN_PAD_WAIT)
            idle = true
        } else if (!attended && idleAfter > 0 && login == null) {
            delay(idleAfter * 60_000L)
            detail = null
            idle = true
        }
    }
    val talk by hearing.talk.collectAsState(null)
    val talking = talk != null
    LaunchedEffect(opened, touched, talking, idleAfter) {
        if (opened && !talking) {
            delay((idleAfter.takeIf { it > 0 } ?: OPEN_FOR) * 60_000L)
            guard.close()
        }
    }
    LaunchedEffect(idle, night, talking) {
        dim(if (!idle || !night) null else if (talking) 0.15f else 0.01f)
    }

    val entered by geminiKey.value.collectAsState()
    val key = entered ?: config.assistant.geminiKey.ifEmpty { null }
    val wake by settings.wake.collectAsState()
    val voice by settings.voice.collectAsState()
    val accent by settings.accent.collectAsState()
    val speech by
        rememberUpdatedState(
            Speech(voice ?: config.assistant.voice, accent ?: config.assistant.accent),
        )
    val allowed by hearing.allowed.collectAsState()
    val ears by hearing.ears.collectAsState()
    LaunchedEffect(engine, key, wake, allowed, inFront, locked) {
        if (key != null && allowed && inFront && !locked)
            hearing.run(
                key,
                config.assistant,
                wake,
                settings.followUps::value,
                { speech },
                engine.assistantTools::all,
            )
    }
    // Devices exposed or renamed in Home Assistant are picked up without a restart.
    LaunchedEffect(engine, key) {
        if (key != null)
            while (true) {
                engine.assistantTools.refresh()
                delay(10 * 60_000L)
            }
    }

    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalPalette provides if (dark) Dark else Light,
        LocalEngine provides engine,
        LocalSettings provides settings,
        LocalPlace provides place,
        LocalHome provides home,
        LocalGuard provides guard,
        LocalSight provides sight,
        LocalAssistant provides
            remember(hearing, geminiKey, speech, key, config) {
                AssistantControls(
                    hearing,
                    geminiKey,
                    speech,
                    { other, onSound ->
                        if (key != null) hearing.sample(key, config.assistant, other, onSound)
                    },
                    askPermission,
                )
            },
        LocalOpen provides { detail = it },
        LocalSignIn provides { key -> engine.login.start(key, open = browse) },
        LocalDensity provides Density(density.density * scale, density.fontScale),
    ) {
        val p = LocalPalette.current
        val back by animateColorAsState(p.background, tween(600), label = "background")
        Box(
            Modifier.fillMaxSize().background(back).pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        touched++
                    }
                }
            },
        ) {
            if (locked) {
                LockScreen(engine, night, idle) { idle = false }
                return@Box
            }
            Backdrop(background, sun)
            val pager = rememberPagerState { config.pages.size }
            val scope = rememberCoroutineScope()
            LaunchedEffect(idle) { if (idle) pager.scrollToPage(0) }
            Column(Modifier.fillMaxSize()) {
                HorizontalPager(
                    pager,
                    Modifier.weight(1f).fillMaxWidth(),
                    beyondViewportPageCount = 1,
                ) {
                    Page(config.pages[it])
                }
                Box(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 20.dp)) {
                    if (config.pages.size > 1)
                        Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(4.dp)) {
                            config.pages.forEachIndexed { i, page ->
                                val chosen = pager.targetPage == i
                                val color by
                                    animateColorAsState(
                                        if (chosen) p.ink else p.soft,
                                        label = "page",
                                    )
                                val under by
                                    animateColorAsState(
                                        if (chosen) p.card else Color.Transparent,
                                        label = "page back",
                                    )
                                Box(
                                    Modifier.press(depth = 0.94f) {
                                            scope.launch { pager.animateScrollToPage(i) }
                                        }
                                        .height(48.dp)
                                        .clip(CircleShape)
                                        .background(under)
                                        .padding(horizontal = 22.dp),
                                    Alignment.Center,
                                ) {
                                    Words(page.title, type(17.sp, 600), color)
                                }
                            }
                        }
                    if (error != null)
                        Words(
                            "Layout not updated: $error",
                            Type.label,
                            p.bad,
                            Modifier.align(Alignment.CenterStart).widthIn(max = 360.dp).press {
                                detail = Detail.Settings(SettingsSection.DASHBOARD)
                            },
                            2,
                        )
                    val isHome by home.active.collectAsState()
                    Row(Modifier.align(Alignment.CenterEnd), Arrangement.spacedBy(8.dp)) {
                        IconButton(
                            if (ears == Ears.READY) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                            "Talk to the assistant",
                        ) {
                            if (key == null) detail = Detail.GeminiKey
                            else if (!allowed) askPermission() else hearing.start()
                        }
                        if (isHome)
                            IconButton(
                                Icons.Rounded.Apps,
                                "Meta’s home screen",
                                onClick = home::openOriginal,
                            )
                        IconButton(Icons.Rounded.Settings, "Settings") {
                            detail = Detail.Settings()
                        }
                    }
                }
            }
            // Details name sources and entities of one layout, so they go with it.
            key(engine) {
                Sheet(
                    detail,
                    {
                        if (detail is Detail.SignIn) engine.login.cancel()
                        detail = detail?.parent
                    },
                ) {
                    DetailBody(it, settings, layout, background, sun, idleAfter)
                }
            }
            AnimatedVisibility(idle, enter = fadeIn(tween(900)), exit = fadeOut(tween(250))) {
                Idle(engine, night) { idle = false }
            }
            AssistantPanel(talk, hearing)
        }
    }
}

fun between(time: LocalTime, from: LocalTime, to: LocalTime) =
    if (from <= to) time >= from && time < to else time >= from || time < to

/** Places the widgets on the page's grid. */
@Composable
private fun Page(page: PageConfig) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = 20.dp)) {
        val column = (maxWidth - gap * (page.grid.columns - 1)) / page.grid.columns
        val row = (maxHeight - gap * (page.grid.rows - 1)) / page.grid.rows
        page.widgets.forEach { w ->
            Widget(
                w,
                Modifier.offset((column + gap) * w.at[0], (row + gap) * w.at[1])
                    .size(
                        column * w.size[0] + gap * (w.size[0] - 1),
                        row * w.size[1] + gap * (w.size[1] - 1),
                    ),
            )
        }
    }
}

@Composable
private fun Sheet(detail: Detail?, close: () -> Unit, content: @Composable (Detail) -> Unit) {
    val p = LocalPalette.current
    // Keeps the last content while it fades out.
    var last by remember { mutableStateOf<Detail?>(null) }
    LaunchedEffect(detail) { if (detail != null) last = detail }
    AnimatedVisibility(detail != null, enter = fadeIn(tween(160)), exit = fadeOut(tween(140))) {
        Box(
            Modifier.fillMaxSize()
                .background(Color.Black.copy(alpha = if (p.dark) 0.62f else 0.42f))
                .quietPress(close),
            // Leaves room for the keyboard.
            if (
                (detail ?: last).let {
                    it is Detail.SignInPage ||
                        it is Detail.SignInForm ||
                        it is Detail.GeminiKey ||
                        it is Detail.PlaceSearch ||
                        it is Detail.VideoSearch
                }
            )
                Alignment.TopCenter
            else Alignment.Center,
        ) {
            Box(
                Modifier.animateEnterExit(scaleIn(tween(200), 0.94f), scaleOut(tween(140), 0.96f))
                    .padding(24.dp)
                    .clip(Shapes.sheet)
                    .background(p.card)
                    .quietPress(),
            ) {
                Box(Modifier.padding(36.dp)) { (detail ?: last)?.let { key(it) { content(it) } } }
                IconButton(
                    Icons.Rounded.Close,
                    "Close",
                    Modifier.align(Alignment.TopEnd).padding(24.dp),
                    56.dp,
                    Look.RAISED,
                    onClick = close,
                )
            }
        }
    }
}
