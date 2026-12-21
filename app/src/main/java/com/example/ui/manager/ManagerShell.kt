package com.example.ui.manager

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Store
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.util.CrashLogger

private enum class ManagerTab(val route: String, val label: String, val icon: ImageVector) {
    NOW("now", "الآن", Icons.Default.Groups),
    SESSIONS("sessions", "الجلسات", Icons.Default.History),
    REVIEW("review", "للمراجعة", Icons.Default.FactCheck),
    MESSAGES("messages", "الرسائل", Icons.Default.Message),
    MORE("more", "الإدارة", Icons.Default.MoreHoriz)
}

object ManagerRoutes {
    const val PEOPLE = "people"
    const val PAYROLL = "payroll"
    const val FLEET_HEALTH = "fleet_health"
    const val SETTINGS = "settings"
    const val PLACE_STATION = "place_station"
    const val AUDIT = "audit"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManagerShell(
    onSignedOut: () -> Unit,
    viewModel: ManagerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: ManagerTab.NOW.route
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(currentRoute) {
        CrashLogger.currentScreen = "manager:$currentRoute"
        if (currentRoute == ManagerTab.MORE.route) {
            viewModel.refreshLastCrash()
        }
    }

    LaunchedEffect(state.statusBanner, state.errorBanner) {
        val msg = state.errorBanner ?: state.statusBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanners()
        }
    }

    val reviewBadgeCount = state.reviewSessions.size + state.overdueMessages.size

    val moreSubRoutes = remember {
        setOf(
            ManagerRoutes.PEOPLE,
            ManagerRoutes.PAYROLL,
            ManagerRoutes.FLEET_HEALTH,
            ManagerRoutes.SETTINGS,
            ManagerRoutes.PLACE_STATION,
            ManagerRoutes.AUDIT
        )
    }
    val isInMoreSubRoute = currentRoute in moreSubRoutes

    val navigateToTab: (ManagerTab) -> Unit = { tab ->
        if (currentRoute != tab.route) {
            try {
                navController.navigate(tab.route) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            } catch (_: Exception) {
                try {
                    navController.navigate(tab.route) {
                        launchSingleTop = true
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        if (isInMoreSubRoute) {
                            IconButton(onClick = { navController.popBackStack() }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "رجوع"
                                )
                            }
                        }
                    },
                    title = {
                        Text(
                            text = when (currentRoute) {
                                ManagerTab.NOW.route -> "دوام — الآن"
                                ManagerTab.SESSIONS.route -> "سجل الجلسات"
                                ManagerTab.REVIEW.route -> "للمراجعة"
                                ManagerTab.MESSAGES.route -> "الرسائل الإلزامية"
                                ManagerTab.MORE.route -> "إدارة النظام"
                                ManagerRoutes.PEOPLE -> "الأشخاص والأكواد"
                                ManagerRoutes.PAYROLL -> "الحسابات والرواتب"
                                ManagerRoutes.FLEET_HEALTH -> "صحة الجوالات"
                                ManagerRoutes.SETTINGS -> "إعدادات الدوام"
                                ManagerRoutes.PLACE_STATION -> "المحل والمحطة"
                                ManagerRoutes.AUDIT -> "سجل التدقيق"
                                else -> "دوام"
                            }
                        )
                    },
                    actions = {
                        IconButton(onClick = { viewModel.signOut(onSignedOut) }) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "تسجيل الخروج")
                        }
                    }
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        ManagerTab.entries.forEach { tab ->
                            val selected = currentRoute == tab.route ||
                                (tab == ManagerTab.MORE && isInMoreSubRoute)
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(tab) },
                                icon = {
                                    if (tab == ManagerTab.REVIEW && reviewBadgeCount > 0) {
                                        BadgedBox(badge = { Badge { Text("$reviewBadgeCount") } }) {
                                            Icon(tab.icon, contentDescription = null)
                                        }
                                    } else {
                                        Icon(tab.icon, contentDescription = null)
                                    }
                                },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail {
                        ManagerTab.entries.forEach { tab ->
                            val selected = currentRoute == tab.route ||
                                (tab == ManagerTab.MORE && isInMoreSubRoute)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(tab) },
                                icon = {
                                    if (tab == ManagerTab.REVIEW && reviewBadgeCount > 0) {
                                        BadgedBox(badge = { Badge { Text("$reviewBadgeCount") } }) {
                                            Icon(tab.icon, contentDescription = null)
                                        }
                                    } else {
                                        Icon(tab.icon, contentDescription = null)
                                    }
                                },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    NavHost(navController = navController, startDestination = ManagerTab.NOW.route) {
                        composable(ManagerTab.NOW.route) {
                            ManagerNowScreen(
                                state = state,
                                onOpenReview = { navigateToTab(ManagerTab.REVIEW) },
                                onOpenHealth = {
                                    try {
                                        navController.navigate(ManagerRoutes.FLEET_HEALTH) {
                                            launchSingleTop = true
                                        }
                                    } catch (_: Exception) {
                                    }
                                },
                                onActivateMyPhone = { name -> viewModel.activateAttendanceOnMyPhone(name) },
                                onCheckNow = { viewModel.runPresenceCheckNow() },
                                onOpenPlaceCalibration = {
                                    try {
                                        navController.navigate(ManagerRoutes.PLACE_STATION) {
                                            launchSingleTop = true
                                        }
                                    } catch (_: Exception) {
                                    }
                                }
                            )
                        }
                        composable(ManagerTab.SESSIONS.route) {
                            ManagerSessionsScreen(state = state, viewModel = viewModel)
                        }
                        composable(ManagerTab.REVIEW.route) {
                            ManagerReviewScreen(
                                state = state,
                                viewModel = viewModel,
                                onOpenMessages = { navigateToTab(ManagerTab.MESSAGES) }
                            )
                        }
                        composable(ManagerTab.MESSAGES.route) {
                            ManagerMessagesScreen(state = state, viewModel = viewModel)
                        }
                        composable(ManagerTab.MORE.route) {
                            ManagerMoreHubScreen(
                                state = state,
                                onNavigate = { route ->
                                    try {
                                        navController.navigate(route) {
                                            launchSingleTop = true
                                        }
                                    } catch (_: Exception) {
                                    }
                                },
                                onActivateMyPhone = { name -> viewModel.activateAttendanceOnMyPhone(name) },
                                onClearLastCrash = { viewModel.clearLastCrash() }
                            )
                        }
                        composable(ManagerRoutes.PEOPLE) {
                            ManagerPeopleScreen(state = state, viewModel = viewModel)
                        }
                        composable(ManagerRoutes.PAYROLL) {
                            ManagerPayrollScreen(state = state, viewModel = viewModel)
                        }
                        composable(ManagerRoutes.FLEET_HEALTH) {
                            ManagerFleetHealthScreen(state = state)
                        }
                        composable(ManagerRoutes.SETTINGS) {
                            ManagerSettingsScreen(state = state, viewModel = viewModel)
                        }
                        composable(ManagerRoutes.PLACE_STATION) {
                            ManagerPlaceAndStationScreen(state = state, viewModel = viewModel)
                        }
                        composable(ManagerRoutes.AUDIT) {
                            ManagerAuditScreen(state = state)
                        }
                    }
                }
            }
        }
    }
}
