package app.recalliq

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import app.recalliq.ui.offers.OffersScreen
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.recalliq.ui.ask.AskScreen
import app.recalliq.ui.item.ItemScreen
import app.recalliq.ui.library.LibraryScreen
import app.recalliq.ui.privacy.PrivacyScreen
import app.recalliq.ui.theme.ReCalliQTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val openTab = intent?.getStringExtra(OPEN_TAB)
        setContent { ReCalliQTheme { RecalliqNav(openTab) } }
    }

    companion object {
        /** A notification can open a tab, such as "offers". */
        const val OPEN_TAB = "open_tab"
    }
}

private enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    Ask("ask", "Ask", Icons.Filled.Search),
    Library("library", "Library", Icons.AutoMirrored.Filled.List),
    Offers("offers", "Offers", Icons.Filled.Star),
    Privacy("privacy", "Privacy", Icons.Filled.Lock),
}

fun itemRoute(id: String, highlight: String? = null): String =
    "item/" + Uri.encode(id) + (highlight?.let { "?highlight=" + Uri.encode(it) } ?: "")

@Composable
private fun RecalliqNav(openTab: String? = null) {
    val nav = rememberNavController()
    androidx.compose.runtime.LaunchedEffect(openTab) { Tab.entries.firstOrNull { it.route == openTab }?.let { nav.navigate(it.route) } }
    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination?.route
    Scaffold(
        bottomBar = {
            if (Tab.entries.any { it.route == current }) {
                NavigationBar {
                    Tab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = current == tab.route,
                            onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = Tab.Ask.route, modifier = Modifier.padding(padding)) {
            composable(Tab.Ask.route) { AskScreen(onOpenItem = { id, value -> nav.navigate(itemRoute(id, value)) }) }
            composable(Tab.Library.route) { LibraryScreen(onOpenItem = { nav.navigate(itemRoute(it)) }) }
            composable(Tab.Offers.route) { OffersScreen(onOpenItem = { nav.navigate(itemRoute(it)) }) }
            composable(Tab.Privacy.route) { PrivacyScreen() }
            composable(
                "item/{id}?highlight={highlight}",
                arguments = listOf(
                    navArgument("id") { type = NavType.StringType },
                    navArgument("highlight") { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) { ItemScreen(onBack = { nav.popBackStack() }) }
        }
    }
}
