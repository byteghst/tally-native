@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.byteghst.tally

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** Settings > About: the big animated logo, the version and where updates come from. */
@Composable
fun AboutScreen() {
    val nav = LocalNav.current
    val cs = MaterialTheme.colorScheme
    val uri = LocalUriHandler.current
    val u = Store.update
    ScreenFrame(title = "About", onBack = { nav.pop() }) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Space.m)
                .padding(bottom = Space.xl).navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.s)
        ) {
            Spacer(Modifier.height(Space.l))
            TallyLogo(176.dp, animated = true, contentDescription = "Tally logo")
            Spacer(Modifier.height(Space.xs))
            Text("Tally", style = MaterialTheme.typography.displaySmall, color = cs.onSurface)
            Text(
                "A manual-first exam tracker",
                style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(Space.m))
            Panel(color = cs.surfaceContainerLow) {
                AboutLine("Version", "1.0.${BuildConfig.BUILD_NUMBER}")
                TallyDivider()
                AboutLine("Build", BuildConfig.BUILD_NUMBER.toString())
                TallyDivider()
                AboutLine("Package", "dev.byteghst.tally")
                TallyDivider()
                AboutLine("Updates", if (u != null) "Build ${u.build} is available" else "Up to date")
            }
            if (u != null) ExpressiveButton("Download build ${u.build}", { uri.openUri(u.url) }, Modifier.fillMaxWidth())
            ExpressiveButton(
                if (Store.checkingUpdate) "Checking" else "Check for updates",
                { Store.checkUpdate() }, Modifier.fillMaxWidth(), kind = BtnKind.Tonal, enabled = !Store.checkingUpdate
            )
        }
    }
}

@Composable
private fun AboutLine(label: String, value: String) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 40.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        Spacer(Modifier.width(Space.m))
        Text(value, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, textAlign = TextAlign.End)
    }
}
