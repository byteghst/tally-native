@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.byteghst.tally

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

sealed interface Route {
    data class ExamDetail(val id: String) : Route
    data class ExamEdit(val id: String?) : Route
    data object Configs : Route
    data class ConfigEdit(val id: String?) : Route
    data object Deadlines : Route
    data object PrayerTimes : Route
    data class DeadlineEdit(val id: String?) : Route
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
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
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
            TallyTheme { Root() }
        }
    }
}

@Composable
fun Root() {
    val cs = MaterialTheme.colorScheme
    val nav = remember { Nav() }
    CompositionLocalProvider(LocalNav provides nav) {
        Surface(Modifier.fillMaxSize(), color = cs.surface, contentColor = cs.onSurface) {
            Box(Modifier.fillMaxSize()) {
                AnimatedContent(
                    targetState = Store.signedIn,
                    transitionSpec = { fadeIn(tween(350)) togetherWith fadeOut(tween(200)) },
                    label = "auth"
                ) { signedIn ->
                    if (signedIn) Main() else AuthScreen()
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
    Box(Modifier.fillMaxSize()) {
        Shell()
        val entry = Entry(nav.stack.lastOrNull(), nav.stack.size)
        AnimatedContent(
            targetState = entry,
            transitionSpec = {
                if (targetState.depth > initialState.depth) {
                    (slideInHorizontally(tween(340, easing = FastOutSlowInEasing)) { it / 4 } + fadeIn(tween(240)))
                        .togetherWith(fadeOut(tween(160)))
                        .apply { targetContentZIndex = 1f }
                } else {
                    fadeIn(tween(160))
                        .togetherWith(slideOutHorizontally(tween(260, easing = FastOutSlowInEasing)) { it / 4 } + fadeOut(tween(220)))
                        .apply { targetContentZIndex = -1f }
                }
            },
            label = "routes"
        ) { en ->
            val r = en.route
            if (r != null) {
                Box(
                    Modifier.fillMaxSize().background(cs.surface)
                        .pointerInput(Unit) { detectTapGestures { } }
                ) {
                    when (r) {
                        is Route.ExamDetail -> ExamDetailScreen(r.id)
                        is Route.ExamEdit -> ExamEditScreen(r.id)
                        Route.Configs -> ConfigsScreen()
                        is Route.ConfigEdit -> ConfigEditScreen(r.id)
                        Route.Deadlines -> DeadlinesScreen()
                        Route.PrayerTimes -> PrayerScreen()
                        is Route.DeadlineEdit -> DeadlineEditScreen(r.id)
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
            NavigationBar {
                Tab.entries.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Icon(t.icon, contentDescription = t.label) },
                        label = { Text(t.label) }
                    )
                }
            }
        },
        floatingActionButton = {
            when (tab) {
                1 -> ExtendedFloatingActionButton(
                    text = { Text("New exam") },
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    onClick = { nav.push(Route.ExamEdit(null)) }
                )
                2 -> ExtendedFloatingActionButton(
                    text = { Text("Deadline") },
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    onClick = { nav.push(Route.DeadlineEdit(null)) }
                )
                else -> {}
            }
        }
    ) { pad ->
        Box(Modifier.padding(bottom = pad.calculateBottomPadding())) {
            AnimatedContent(
                targetState = tab,
                transitionSpec = { fadeIn(tween(220, delayMillis = 80)) togetherWith fadeOut(tween(90)) },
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
