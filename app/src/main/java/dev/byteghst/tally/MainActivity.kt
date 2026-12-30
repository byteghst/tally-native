@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.byteghst.tally

import android.os.Bundle
import android.view.animation.AccelerateDecelerateInterpolator
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

sealed interface Route {
    data class ExamDetail(val id: String) : Route
    data class ExamEdit(val id: String?) : Route
    data object Configs : Route
    data class ConfigEdit(val id: String?) : Route
    /** [focus] (overdue, today, soon or done) opens the list already filtered to that group. */
    data class Deadlines(val focus: String? = null) : Route
    data object PrayerTimes : Route
    data object About : Route
    data class Quote(val id: String?) : Route
    data class SettingsPage(val section: SettingsSection) : Route
    data object QuoteArchive : Route
    /** [date] (yyyy-mm-dd) pre-fills the due date of a new deadline, e.g. from the calendar. */
    data class DeadlineEdit(val id: String?, val date: String? = null) : Route
}

class Nav {
    val stack = mutableStateListOf<Route>()
    fun push(r: Route) {
        if (stack.lastOrNull() != r) stack.add(r)
    }

    fun pop() {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
    }
}

val LocalNav = staticCompositionLocalOf<Nav> { error("Nav missing") }

private data class Entry(val route: Route?, val depth: Int)

enum class Tab(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Filled.Home),
    Exams("Exams", Icons.AutoMirrored.Filled.List),
    Calendar("Calendar", Icons.Filled.DateRange),
    Insights("Insights", Icons.Filled.Star),
    Settings("Settings", Icons.Filled.Settings)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Splash: the black screen with the animated mark, then a short scale-up and fade into the app.
        val splash = installSplashScreen()
        splash.setOnExitAnimationListener { provider ->
            val view = provider.view
            val motion = animationsEnabled(this)
            // Let the logo finish its settle (at most 450 ms), but never hold the app back longer than that.
            val wait = if (motion) {
                (provider.iconAnimationStartMillis + provider.iconAnimationDurationMillis - System.currentTimeMillis()).coerceIn(0L, 450L)
            } else {
                0L
            }
            val dur = if (motion) 260L else 0L
            provider.iconView.animate().setStartDelay(wait).setDuration(dur)
                .setInterpolator(AccelerateDecelerateInterpolator())
                .scaleX(1.12f).scaleY(1.12f).alpha(0f).start()
            view.animate().setStartDelay(wait).setDuration(dur)
                .setInterpolator(AccelerateDecelerateInterpolator())
                .alpha(0f)
                .withEndAction { provider.remove() }
                .start()
        }
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            Quotes.handleIntent(intent)
            Updater.handleIntent(intent)
        }
        handleAuthIntent(intent)
        setContent {
            val dark = isDark()
            DisposableEffect(dark) {
                val transparent = android.graphics.Color.TRANSPARENT
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(transparent, transparent) { dark },
                    navigationBarStyle = SystemBarStyle.auto(transparent, transparent) { dark }
                )
                onDispose { }
            }
            TallyTheme { RoundedPress { Root() } }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        Quotes.handleIntent(intent)
        Updater.handleIntent(intent)
        handleAuthIntent(intent)
    }

    private fun handleAuthIntent(intent: android.content.Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme == "dev.byteghst.tally" && uri.host in listOf("auth", "reset")) {
            Store.scope.launch { Store.handleAuthCallback(uri) }
        }
    }

    override fun onResume() {
        super.onResume()
        Updater.resumed()
    }
}

@Composable
fun Root() {
    val cs = MaterialTheme.colorScheme
    val nav = remember { Nav() }
    val motion = rememberAnimationsEnabled()
    val intro = remember { androidx.compose.animation.core.Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(Unit) { if (motion) intro.animateTo(1f, tween(380, easing = FastOutSlowInEasing)) }
    CompositionLocalProvider(LocalNav provides nav) {
        Surface(
            Modifier.fillMaxSize().graphicsLayer {
                alpha = intro.value
                val k = 0.985f + 0.015f * intro.value
                scaleX = k
                scaleY = k
            },
            color = cs.surface, contentColor = cs.onSurface
        ) {
            Box(Modifier.fillMaxSize()) {
                AnimatedContent(
                    targetState = Store.signedIn,
                    transitionSpec = { fadeIn(tween(350)) togetherWith fadeOut(tween(200)) },
                    label = "auth"
                ) { signedIn ->
                    when {
                        signedIn -> Main()
                        Store.passwordResetMode -> ResetPasswordScreen()
                        else -> AuthScreen()
                    }
                }
                ToastHost(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 92.dp))
            }
        }
    }
}

@Composable
private fun Main() {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    BackHandler(enabled = nav.stack.isNotEmpty()) { nav.pop() }
    AskNotificationPermission()
    UpdateDialog()
    LaunchedEffect(Quotes.openRequest) {
        val id = Quotes.openRequest ?: return@LaunchedEffect
        Quotes.openRequest = null
        nav.stack.clear()
        nav.push(Route.Quote(id.ifEmpty { null }))
    }
    Box(Modifier.fillMaxSize()) {
        Shell()
        val entry = Entry(nav.stack.lastOrNull(), nav.stack.size)
        AnimatedContent(
            targetState = entry,
            transitionSpec = {
                // Shared axis (X): the new screen slides in a short way and fades in; the old one fades out.
                if (targetState.route is Route.Quote && targetState.depth > initialState.depth) {
                    // The quote page unfolds by itself from the Home card.
                    (EnterTransition.None togetherWith ExitTransition.None)
                        .apply { targetContentZIndex = 1f }
                } else if (targetState.depth > initialState.depth) {
                    (slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { (it * 0.14f).toInt() } + fadeIn(tween(240, delayMillis = 40)))
                        .togetherWith(fadeOut(tween(120)))
                        .apply { targetContentZIndex = 1f }
                } else {
                    fadeIn(tween(200))
                        .togetherWith(slideOutHorizontally(tween(260, easing = FastOutSlowInEasing)) { (it * 0.14f).toInt() } + fadeOut(tween(200)))
                        .apply { targetContentZIndex = -1f }
                }
            },
            label = "routes"
        ) { en ->
            val r = en.route
            if (r != null) {
                Box(
                    Modifier.fillMaxSize().background(if (r is Route.Quote) androidx.compose.ui.graphics.Color.Transparent else cs.surface)
                        .pointerInput(Unit) { detectTapGestures { } }
                ) {
                    when (r) {
                        is Route.ExamDetail -> ExamDetailScreen(r.id)
                        is Route.ExamEdit -> ExamEditScreen(r.id)
                        Route.Configs -> ConfigsScreen()
                        is Route.ConfigEdit -> ConfigEditScreen(r.id)
                        is Route.Deadlines -> DeadlinesScreen(r.focus)
                        Route.PrayerTimes -> PrayerScreen()
                        is Route.DeadlineEdit -> DeadlineEditScreen(r.id, r.date)
                        Route.About -> AboutScreen()
                        is Route.SettingsPage -> SettingsSectionScreen(r.section)
                        is Route.Quote -> QuoteScreen(r.id)
                        Route.QuoteArchive -> QuoteArchiveScreen()
                    }
                }
            }
        }
    }
}

@Composable
private fun Shell() {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    var tab by rememberSaveable { mutableStateOf(0) }
    Scaffold(
        containerColor = cs.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            NavigationBar(containerColor = cs.surfaceContainer, tonalElevation = 0.dp) {
                Tab.entries.forEachIndexed { i, t ->
                    val on = tab == i
                    val pop by animateFloatAsState(if (on) 1.14f else 1f, Motion.fastSpatial(), label = "tabPop")
                    NavigationBarItem(
                        selected = on,
                        onClick = { tab = i },
                        icon = {
                            Icon(
                                t.icon, contentDescription = null,
                                modifier = Modifier.graphicsLayer {
                                    scaleX = pop
                                    scaleY = pop
                                }
                            )
                        },
                        label = { Text(t.label, maxLines = 1) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = cs.onPrimaryContainer,
                            selectedTextColor = cs.primary,
                            indicatorColor = cs.primaryContainer
                        )
                    )
                }
            }
        },
        floatingActionButton = {
            AnimatedContent(
                targetState = if (tab == 1 || tab == 2) tab else 0,
                transitionSpec = {
                    (scaleIn(Motion.spatial(), initialScale = 0.7f) + fadeIn(tween(160)))
                        .togetherWith(scaleOut(tween(120), targetScale = 0.7f) + fadeOut(tween(100)))
                },
                label = "fab"
            ) { t ->
                when (t) {
                    1 -> ExtendedFloatingActionButton(
                        text = { Text("New exam") },
                        icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                        onClick = { nav.push(Route.ExamEdit(null)) },
                        containerColor = cs.primary,
                        contentColor = cs.onPrimary
                    )
                    2 -> ExtendedFloatingActionButton(
                        text = { Text("Deadline") },
                        icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                        onClick = { nav.push(Route.DeadlineEdit(null)) },
                        containerColor = cs.primary,
                        contentColor = cs.onPrimary
                    )
                    else -> Spacer(Modifier.size(0.dp))
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(bottom = pad.calculateBottomPadding())) {
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    // Fade through: the old tab leaves quickly, the new one fades and scales in.
                    (fadeIn(tween(220, delayMillis = 90)) + scaleIn(tween(220, delayMillis = 90), initialScale = 0.96f))
                        .togetherWith(fadeOut(tween(90)))
                },
                label = "tab"
            ) { t ->
                when (t) {
                    0 -> HomeScreen()
                    1 -> ExamsScreen()
                    2 -> CalendarScreen()
                    3 -> InsightsScreen()
                    else -> SettingsHub()
                }
            }
        }
    }
}
