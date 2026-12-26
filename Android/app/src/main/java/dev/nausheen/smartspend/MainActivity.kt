package dev.nausheen.smartspend

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import dev.nausheen.smartspend.ui.components.LocalBottomBarInset
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nausheen.smartspend.auth.AuthScreen
import dev.nausheen.smartspend.auth.AuthViewModel
import dev.nausheen.smartspend.auth.SessionGate
import dev.nausheen.smartspend.expenses.ExpensesScreen
import dev.nausheen.smartspend.scan.ScanScreen
import dev.nausheen.smartspend.groups.GroupsScreen
import dev.nausheen.smartspend.ui.components.BrandMark
import dev.nausheen.smartspend.ui.icons.AppIcons
import dev.nausheen.smartspend.ui.theme.SmartSpendTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SmartSpendTheme {
                AppRoot()
            }
        }
    }
}

@Composable
private fun AppRoot() {
    val authViewModel: AuthViewModel = viewModel()
    val gate by authViewModel.gate.collectAsStateWithLifecycle()
    val sessionOwner = remember(authViewModel) {
        object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore get() = authViewModel.sessionViewModels
        }
    }
    // Runs after the SignedIn branch has left composition, so no screen is
    // still holding the ViewModels being cleared.
    LaunchedEffect(gate) {
        if (gate == SessionGate.SignedOut) authViewModel.clearSession()
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        when (gate) {
            SessionGate.Loading -> SplashScreen()
            SessionGate.SignedIn -> CompositionLocalProvider(LocalViewModelStoreOwner provides sessionOwner) {
                HomeScreen(
                    token = authViewModel.accessToken(),
                    onSignOut = { authViewModel.signOut() },
                )
            }
            SessionGate.SignedOut -> AuthScreen(
                vm = authViewModel,
                onAuthenticated = { /* gate flips to SignedIn */ },
            )
        }
    }
}

@Composable
private fun SplashScreen() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            BrandMark(size = 72.dp)
            Spacer(Modifier.height(16.dp))
            Text("SmartSpend", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(28.dp))
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                strokeWidth = 2.5.dp,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    Scan("Scan", AppIcons.Camera),
    Expenses("Expenses", AppIcons.Receipt),
    Groups("Groups", AppIcons.Group),
}

@Composable
private fun HomeScreen(token: String?, onSignOut: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.Scan) }
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(modifier = Modifier.fillMaxSize()) {
        // Screens fill the whole window and scroll behind the floating pill;
        // they reserve its height via LocalBottomBarInset instead of being
        // clipped above it.
        CompositionLocalProvider(LocalBottomBarInset provides 88.dp) {
            when (tab) {
                Tab.Scan -> ScanScreen(accessToken = token, onSignOut = onSignOut)
                Tab.Expenses -> ExpensesScreen(accessToken = token)
                Tab.Groups -> GroupsScreen(accessToken = token)
            }
        }

        GlassPillNav(
            selected = tab,
            onSelect = { tab = it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = navInset + 16.dp),
        )
    }
}

@Composable
private fun GlassPillNav(selected: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    val pill = RoundedCornerShape(percent = 50)
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .shadow(elevation = 12.dp, shape = pill, ambientColor = colors.onSurface, spotColor = colors.onSurface)
            .clip(pill)
            // opaque: content scrolls behind the pill, and see-through text looks messy
            .background(colors.surface)
            .border(BorderStroke(1.dp, colors.outlineVariant), pill)
            .padding(6.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tab.entries.forEach { t ->
            PillSegment(tab = t, selected = t == selected, onClick = { onSelect(t) })
        }
    }
}

@Composable
private fun PillSegment(tab: Tab, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (selected) colors.primary else Color.Transparent, label = "pillBg")
    val fg by animateColorAsState(
        if (selected) colors.onPrimary else colors.onSurfaceVariant,
        label = "pillFg",
    )
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(bg)
            .selectable(
                selected = selected,
                onClick = onClick,
                role = Role.Tab,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            )
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            tab.icon,
            contentDescription = if (selected) null else tab.label,
            tint = fg,
            modifier = Modifier.size(20.dp),
        )
        AnimatedVisibility(
            visible = selected,
            enter = fadeIn() + expandHorizontally(),
            exit = fadeOut() + shrinkHorizontally(),
        ) {
            Row {
                Spacer(Modifier.width(8.dp))
                Text(tab.label, color = fg, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
