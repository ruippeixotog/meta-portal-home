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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import java.time.ZoneId
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ruippeixotog.metaportalhome.Ears
import net.ruippeixotog.metaportalhome.Engine
import net.ruippeixotog.metaportalhome.GeminiKey
import net.ruippeixotog.metaportalhome.Hearing
import net.ruippeixotog.metaportalhome.HomeApp
import net.ruippeixotog.metaportalhome.Layout
import net.ruippeixotog.metaportalhome.Settings
import net.ruippeixotog.metaportalhome.core.PageConfig
import net.ruippeixotog.metaportalhome.core.Sun
import net.ruippeixotog.metaportalhome.core.ThemeMode
import net.ruippeixotog.metaportalhome.core.WidgetConfig
import net.ruippeixotog.metaportalhome.core.sources.CalendarSource

private val gap = 14.dp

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
    geminiKey: GeminiKey,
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
            if (detail.isSignIn) detail = afterSignIn
            afterSignIn = null
        }
    }
    var touched by remember { mutableIntStateOf(0) }
    var idle by remember { mutableStateOf(false) }
    LaunchedEffect(touched, login, config.idle.after) {
        if (config.idle.after > 0 && login == null) {
            delay(config.idle.after * 60_000L)
            detail = null
            idle = true
        }
    }
    val talk by hearing.talk.collectAsState(null)
    val talking = talk != null
    LaunchedEffect(idle, night, talking) {
        dim(if (!idle || !night) null else if (talking) 0.15f else 0.01f)
    }

    val entered by geminiKey.value.collectAsState()
    val key = entered ?: config.assistant.geminiKey.ifEmpty { null }
    val wake by settings.wake.collectAsState()
    val allowed by hearing.allowed.collectAsState()
    val inFront by hearing.inFront.collectAsState()
    val ears by hearing.ears.collectAsState()
    LaunchedEffect(engine, key, wake, allowed, inFront) {
        if (key != null && allowed && inFront)
            hearing.run(key, config.assistant, wake, engine.assistantTools::all)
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
        LocalAssistant provides
            remember(hearing, geminiKey) { AssistantControls(hearing, geminiKey, askPermission) },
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
                        if (detail.isSignIn) engine.login.cancel()
                        detail = null
                    },
                ) {
                    DetailBody(it, settings, layout, background, sun)
                }
            }
            AnimatedVisibility(idle, enter = fadeIn(tween(900)), exit = fadeOut(tween(250))) {
                Idle(engine, night) { idle = false }
            }
            AssistantPanel(talk, hearing)
        }
    }
}

private val Detail?.isSignIn
    get() =
        this is Detail.SignInCode ||
            this is Detail.SignInScan ||
            this is Detail.SignInForm ||
            this is Detail.SignInPage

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
                    it is Detail.SignInPage || it is Detail.SignInForm || it is Detail.GeminiKey
                }
            )
                Alignment.TopCenter
            else Alignment.Center,
        ) {
            Box(
                Modifier.animateEnterExit(scaleIn(tween(200), 0.94f), scaleOut(tween(140), 0.96f))
                    .padding(24.dp)
                    .clip(RoundedCornerShape(36.dp))
                    .background(p.card)
                    .quietPress(),
            ) {
                Box(Modifier.padding(36.dp)) { (detail ?: last)?.let { key(it) { content(it) } } }
                IconButton(
                    Icons.Rounded.Close,
                    "Close",
                    Modifier.align(Alignment.TopEnd).padding(24.dp),
                    56.dp,
                    26.dp,
                    p.ink,
                    p.raised,
                    close,
                )
            }
        }
    }
}

/**
 * The clock shown when nobody is using the dashboard. It moves a little each minute to spare the
 * screen.
 */
@Composable
private fun Idle(engine: Engine, night: Boolean, wake: () -> Unit) {
    val now by rememberNow()
    val weather =
        remember(engine) {
            engine.config.widgets.filterIsInstance<WidgetConfig.Weather>().firstOrNull()
        }
    val calendar =
        remember(engine) {
            engine.config.widgets.filterIsInstance<WidgetConfig.Calendar>().firstOrNull()
                ?: engine.sourcesOf<CalendarSource>().keys.firstOrNull()?.let {
                    WidgetConfig.Calendar(listOf(0, 0), listOf(1, 1), it)
                }
        }
    val step = now.minute % 8
    val ink = if (night) Color(0xFF8C6A45) else Color(0xFFF2F0EA)
    val soft = if (night) Color(0xFF5F4A33) else Color(0xFF9DA7A8)
    CompositionLocalProvider(LocalPalette provides Dark) {
        Box(
            Modifier.fillMaxSize().background(Color.Black).quietPress(wake),
            Alignment.Center,
        ) {
            Column(
                Modifier.offset(((step % 4) * 14 - 21).dp, ((step / 2) * 12 - 18).dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Words(
                    now.toInstant().clock(),
                    type(250.sp, 400, 1f).copy(letterSpacing = (-8).sp),
                    ink,
                )
                Words(now.toInstant().show("EEEE, d MMMM"), type(34.sp), soft)
                if (!night)
                    Row(
                        Modifier.padding(top = 44.dp).heightIn(min = 64.dp),
                        Arrangement.spacedBy(44.dp),
                        Alignment.CenterVertically,
                    ) {
                        weather?.let { w ->
                            weather(w.source)?.now?.let { weather ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    WeatherArt(weather.sky, 60.dp, night = weather.night)
                                    Words(
                                        degrees(weather.temperature),
                                        type(34.sp),
                                        ink,
                                        Modifier.padding(start = 14.dp),
                                    )
                                }
                            }
                        }
                        val events = calendar?.let { calendarEvents(it) }
                        events
                            ?.firstOrNull {
                                !it.allDay &&
                                    it.start > now.toInstant() &&
                                    it.on(now.toLocalDate(), ZoneId.systemDefault())
                            }
                            ?.let {
                                Words(
                                    "${it.start.clock()}  ${it.title}",
                                    type(26.sp),
                                    ink,
                                    Modifier.widthIn(max = 560.dp),
                                )
                            }
                    }
            }
        }
    }
}
