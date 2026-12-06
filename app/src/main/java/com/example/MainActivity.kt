package com.example

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ai.configureAppCheck
import com.example.model.AppLanguage
import com.example.ui.MainViewModel
import com.example.ui.components.AccessibilityDisclosureDialog
import com.example.ui.screens.MonitorScreen
import com.example.ui.screens.SandboxScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.TalkBackAiTheme

const val ROUTE_MONITOR = "monitor"
const val ROUTE_SANDBOX = "sandbox"
const val ROUTE_SETTINGS = "settings"

private data class NavDestination(
  val route: String,
  val labelResVi: Int,
  val labelResEn: Int,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
  val testTag: String,
)

private val Destinations = listOf(
  NavDestination(
    route = ROUTE_MONITOR,
    labelResVi = R.string.nav_monitor_vi,
    labelResEn = R.string.nav_monitor_en,
    selectedIcon = Icons.Filled.GraphicEq,
    unselectedIcon = Icons.Outlined.GraphicEq,
    testTag = "nav_monitor_tab",
  ),
  NavDestination(
    route = ROUTE_SANDBOX,
    labelResVi = R.string.nav_sandbox_vi,
    labelResEn = R.string.nav_sandbox_en,
    selectedIcon = Icons.Filled.Science,
    unselectedIcon = Icons.Outlined.Science,
    testTag = "nav_sandbox_tab",
  ),
  NavDestination(
    route = ROUTE_SETTINGS,
    labelResVi = R.string.nav_settings_vi,
    labelResEn = R.string.nav_settings_en,
    selectedIcon = Icons.Filled.Settings,
    unselectedIcon = Icons.Outlined.Settings,
    testTag = "nav_settings_tab",
  ),
)

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    // Configure Firebase App Check with launch intent before any UI or ViewModel operations
    configureAppCheck(this, intent)

    enableEdgeToEdge()
    setContent {
      val viewModel: MainViewModel = viewModel()
      val uiState by viewModel.uiState.collectAsStateWithLifecycle()

      TalkBackAiTheme(darkTheme = uiState.config.darkTheme) {
        TalkBackConsoleApp(viewModel = viewModel)
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TalkBackConsoleApp(viewModel: MainViewModel) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val isVi = uiState.config.language == AppLanguage.VI
  val navController = rememberNavController()
  val backStackEntry by navController.currentBackStackEntryAsState()
  val currentRoute = backStackEntry?.destination?.route ?: ROUTE_MONITOR
  val snackbarHostState = remember { SnackbarHostState() }
  val coroutineScope = rememberCoroutineScope()
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current

  var showDisclosureDialog by rememberSaveable { mutableStateOf(false) }

  val vpnPermissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.StartActivityForResult(),
  ) { result ->
    if (result.resultCode == Activity.RESULT_OK) {
      viewModel.enableAdGuardDnsAfterPermission()
    }
  }

  val onToggleAdGuardDns: (Boolean) -> Unit = { enable ->
    if (!enable) {
      viewModel.disableAdGuardDns()
    } else {
      val prepareIntent = viewModel.prepareAdGuardVpnIntent()
      if (prepareIntent == null) {
        viewModel.enableAdGuardDnsAfterPermission()
      } else {
        vpnPermissionLauncher.launch(prepareIntent)
      }
    }
  }

  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        viewModel.refreshServiceStatus()
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose {
      lifecycleOwner.lifecycle.removeObserver(observer)
    }
  }

  LaunchedEffect(Unit) {
    viewModel.snackbarMessages.collect { message ->
      snackbarHostState.showSnackbar(message)
    }
  }

  val navigateToRoute: (String) -> Unit = { route ->
    navController.navigate(route) {
      popUpTo(navController.graph.findStartDestination().id) {
        saveState = true
      }
      launchSingleTop = true
      restoreState = true
    }
  }

  if (showDisclosureDialog) {
    AccessibilityDisclosureDialog(
      language = uiState.config.language,
      onConfirm = {
        showDisclosureDialog = false
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
      },
      onDismiss = { showDisclosureDialog = false },
    )
  }

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val useRail = maxWidth >= 600.dp

    Scaffold(
      modifier = Modifier.fillMaxSize(),
      contentWindowInsets = WindowInsets.safeDrawing,
      snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
      topBar = {
        TopAppBar(
          title = {
            Text(
              text = stringResource(R.string.app_name),
              style = MaterialTheme.typography.headlineSmall,
            )
          },
          colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            titleContentColor = MaterialTheme.colorScheme.onBackground,
          ),
        )
      },
      bottomBar = {
        if (!useRail) {
          NavigationBar(
            windowInsets = WindowInsets.navigationBars,
            containerColor = MaterialTheme.colorScheme.surface,
          ) {
            Destinations.forEach { dest ->
              val selected = currentRoute == dest.route
              val label = stringResource(if (isVi) dest.labelResVi else dest.labelResEn)
              NavigationBarItem(
                selected = selected,
                onClick = { navigateToRoute(dest.route) },
                icon = {
                  Icon(
                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                    contentDescription = label,
                  )
                },
                label = { Text(label) },
                modifier = Modifier.testTag(dest.testTag),
              )
            }
          }
        }
      },
    ) { innerPadding ->
      Row(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding),
      ) {
        if (useRail) {
          NavigationRail(
            containerColor = MaterialTheme.colorScheme.surface,
          ) {
            Destinations.forEach { dest ->
              val selected = currentRoute == dest.route
              val label = stringResource(if (isVi) dest.labelResVi else dest.labelResEn)
              NavigationRailItem(
                selected = selected,
                onClick = { navigateToRoute(dest.route) },
                icon = {
                  Icon(
                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                    contentDescription = label,
                  )
                },
                label = { Text(label) },
                modifier = Modifier.testTag(dest.testTag),
              )
            }
          }
        }

        Box(
          modifier = Modifier.fillMaxSize(),
          contentAlignment = Alignment.TopCenter,
        ) {
          NavHost(
            navController = navController,
            startDestination = ROUTE_MONITOR,
            modifier = Modifier
              .fillMaxSize()
              .widthIn(max = 760.dp),
          ) {
            composable(ROUTE_MONITOR) {
              MonitorScreen(
                uiState = uiState,
                onEnableServiceClick = { showDisclosureDialog = true },
                onStopSpeechClick = { viewModel.stopSpeech() },
                onClearLogsClick = { viewModel.clearLogs() },
                onOpenSandboxClick = { navigateToRoute(ROUTE_SANDBOX) },
                onStepReadingLine = { delta -> viewModel.stepReadingLine(delta) },
                onSelectReadingLine = { idx ->
                  viewModel.tapArticleLine(
                    lines = uiState.readingSession.lines,
                    index = idx,
                    sourceApp = uiState.readingSession.sourceApp,
                  )
                },
                onLongPressReadingLine = { idx ->
                  viewModel.longPressArticleChunk(
                    lines = uiState.readingSession.lines,
                    index = idx,
                    sourceApp = uiState.readingSession.sourceApp,
                  )
                },
                onToggleAdGuardDns = onToggleAdGuardDns,
                onSetAssistMode = { viewModel.setAssistMode(it) },
                onSetFloatingSidebar = { viewModel.setFloatingSidebarEnabled(it) },
                onSetTouchExploration = { viewModel.setTouchExplorationEnabled(it) },
              )
            }
            composable(ROUTE_SANDBOX) {
              SandboxScreen(
                uiState = uiState,
                onTestNodeSnapshot = { snapshot, eventType ->
                  viewModel.testNodeSnapshot(snapshot, eventType)
                },
                onTapArticleLine = { lines, idx ->
                  viewModel.tapArticleLine(lines, idx)
                },
                onLongPressArticleChunk = { lines, idx ->
                  viewModel.longPressArticleChunk(lines, idx)
                },
                onStepReadingLine = { delta ->
                  viewModel.stepReadingLine(delta)
                },
                onAnalyzeImageUri = { uri ->
                  viewModel.analyzePickedImageUri(uri)
                },
                onAnalyzeSampleDrawable = { resId ->
                  viewModel.analyzeDrawableImage(resId)
                },
                onSpeakCustomPhrase = { phrase ->
                  viewModel.speakCustomPhrase(phrase)
                },
                onTriggerDebounceTest = { phrase ->
                  viewModel.triggerDebounceTest(phrase)
                },
                onStopSpeech = { viewModel.stopSpeech() },
                onTestAdGuardDns = { viewModel.runAdGuardDnsProbe() },
              )
            }
            composable(ROUTE_SETTINGS) {
              SettingsScreen(
                uiState = uiState,
                onSaveApiKey = { viewModel.saveApiKey(it) },
                onClearApiKey = { viewModel.clearApiKey() },
                onClearCache = { viewModel.clearCache() },
                onSetLanguage = { viewModel.setLanguage(it) },
                onSetFreeAiTts = { viewModel.setFreeAiTtsEnabled(it) },
                onSetAiTtsVoice = { viewModel.setAiTtsVoice(it) },
                onSetAiTtsHighQuality = { viewModel.setAiTtsHighQuality(it) },
                onTestAiVoice = { viewModel.testVietnameseAiVoice() },
                onSetPreferCloudTts = { viewModel.setPreferCloudTts(it) },
                onSetSplitLineReading = { viewModel.setSplitLineReadingEnabled(it) },
                onSetContinuousArticleReading = { viewModel.setContinuousArticleReading(it) },
                onSetRedHighlightOverlay = { viewModel.setRedHighlightOverlayEnabled(it) },
                onSetAiImageReading = { viewModel.setAiImageReadingEnabled(it) },
                onSetDebounceMs = { viewModel.setDebounceMs(it) },
                onSetSpeechRate = { viewModel.setLocalSpeechRate(it) },
                onSetPitch = { viewModel.setLocalPitch(it) },
                onSetDarkTheme = { viewModel.setDarkTheme(it) },
                onSetAssistMode = { viewModel.setAssistMode(it) },
                onSetFloatingSidebar = { viewModel.setFloatingSidebarEnabled(it) },
                onSetTouchExploration = { viewModel.setTouchExplorationEnabled(it) },
                onSetSidebarOnRightEdge = { viewModel.setSidebarOnRightEdge(it) },
                onToggleAdGuardDns = onToggleAdGuardDns,
                onSetAdGuardDnsMode = { viewModel.setAdGuardDnsMode(it) },
                onOpenPrivateDnsSettings = {
                  val intent = Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                  }
                  runCatching { context.startActivity(intent) }
                },
                onCopyPrivateDnsHost = { host ->
                  coroutineScope.launch {
                    val msg = if (isVi) {
                      "Đã sao chép $host — dán vào Mạng & Internet > DNS Riêng tư"
                    } else {
                      "Copied $host — paste into Network & Internet > Private DNS"
                    }
                    snackbarHostState.showSnackbar(msg)
                  }
                },
              )
            }
          }
        }
      }
    }
  }
}
