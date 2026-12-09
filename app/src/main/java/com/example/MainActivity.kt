package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ai.configureAppCheck
import com.example.ui.LensCleanViewModel
import com.example.ui.screens.AdvisorScreen
import com.example.ui.screens.ScannerScreen
import com.example.ui.screens.TrainerScreen
import com.example.ui.theme.LensCleanTheme

const val ROUTE_TRAINER = "trainer"
const val ROUTE_SCANNER = "scanner"
const val ROUTE_ADVISOR = "advisor"

private data class NavDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val TopLevelDestinations = listOf(
    NavDestination(
        route = ROUTE_TRAINER,
        label = "Eğit",
        selectedIcon = Icons.Filled.AutoAwesome,
        unselectedIcon = Icons.Outlined.AutoAwesome,
        testTag = "nav_trainer"
    ),
    NavDestination(
        route = ROUTE_SCANNER,
        label = "Tara & Sil",
        selectedIcon = Icons.Filled.DocumentScanner,
        unselectedIcon = Icons.Outlined.DocumentScanner,
        testTag = "nav_scanner"
    ),
    NavDestination(
        route = ROUTE_ADVISOR,
        label = "Bulut & AI",
        selectedIcon = Icons.Filled.CloudQueue,
        unselectedIcon = Icons.Outlined.CloudQueue,
        testTag = "nav_advisor"
    )
)

class MainActivity : ComponentActivity() {
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        configureAppCheck(this, intent, refreshExisting = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure App Check with launch intent before any UI or Firebase operations
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            LensCleanTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    LensCleanApp()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LensCleanApp(
    viewModel: LensCleanViewModel = viewModel()
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_TRAINER

    val profiles by viewModel.profiles.collectAsStateWithLifecycle()
    val scanRecords by viewModel.scanRecords.collectAsStateWithLifecycle()
    val trainerState by viewModel.trainerState.collectAsStateWithLifecycle()
    val scannerState by viewModel.scannerState.collectAsStateWithLifecycle()
    val advisorState by viewModel.advisorState.collectAsStateWithLifecycle()
    val advisorQuery by viewModel.advisorQuery.collectAsStateWithLifecycle()

    val navigateTo: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = "LensClean",
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            },
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar {
                        TopLevelDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag(dest.testTag)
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
                if (useNavigationRail) {
                    NavigationRail(
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        TopLevelDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = ROUTE_TRAINER,
                    modifier = Modifier.weight(1f)
                ) {
                    composable(ROUTE_TRAINER) {
                        TrainerScreen(
                            state = trainerState,
                            profiles = profiles,
                            activeProfileId = scannerState.selectedProfileId,
                            onNameChange = viewModel::updateDraftName,
                            onNotesChange = viewModel::updateDraftNotes,
                            onSamplesPicked = viewModel::setDraftSampleUris,
                            onRemoveSample = viewModel::removeDraftSample,
                            onTrainProfile = viewModel::trainAndSaveProfile,
                            onSelectForScan = { profile ->
                                viewModel.selectScanProfile(profile)
                                navigateTo(ROUTE_SCANNER)
                            },
                            onDeleteProfile = viewModel::deleteProfile
                        )
                    }

                    composable(ROUTE_SCANNER) {
                        ScannerScreen(
                            state = scannerState,
                            profiles = profiles,
                            onSelectProfile = viewModel::selectScanProfile,
                            onThresholdChange = viewModel::updateScanThreshold,
                            onMediaPicked = viewModel::scanPickedMedia,
                            onToggleSelectDelete = viewModel::toggleItemDeleteSelection,
                            onVerifyItemAi = viewModel::verifyItemWithGeminiNeon,
                            onBatchVerifyAi = viewModel::verifyTopMatchesWithGeminiNeon,
                            onRequestDeleteSelected = viewModel::requestDeleteSelectedMedia,
                            onSystemDeleteResult = viewModel::onSystemDeleteResult,
                            onClearResults = viewModel::clearScanResults
                        )
                    }

                    composable(ROUTE_ADVISOR) {
                        AdvisorScreen(
                            profiles = profiles,
                            scanRecords = scanRecords,
                            query = advisorQuery,
                            advisorState = advisorState,
                            onQueryChange = viewModel::updateAdvisorQuery,
                            onAskAdvisor = viewModel::askArchitectureAdvisor
                        )
                    }
                }
            }
        }
    }
}
