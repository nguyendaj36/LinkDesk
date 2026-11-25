package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.CenterAlignedTopAppBar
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
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.screens.ConnectScreen
import com.example.ui.screens.RemoteControlScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TransferScreen
import com.example.ui.theme.LinkDeskTheme
import com.example.viewmodel.LinkDeskTab
import com.example.viewmodel.LinkDeskViewModel
import kotlinx.coroutines.launch

private data class NavDestination(
    val tab: LinkDeskTab,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkDeskApp(viewModel: LinkDeskViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val phoneIp by viewModel.phoneIp.collectAsStateWithLifecycle()
    val networkInterfaces by viewModel.networkInterfaces.collectAsStateWithLifecycle()
    val isEmulatorNetwork by viewModel.isEmulatorNetwork.collectAsStateWithLifecycle()
    val serverStatus by viewModel.serverStatus.collectAsStateWithLifecycle()
    val pcConnectionState by viewModel.pcConnectionState.collectAsStateWithLifecycle()
    val isScanningLan by viewModel.isScanningLan.collectAsStateWithLifecycle()
    val discoveredPcs by viewModel.discoveredPcs.collectAsStateWithLifecycle()
    val isDiagnosing by viewModel.isDiagnosing.collectAsStateWithLifecycle()
    val connectionDiagnosis by viewModel.connectionDiagnosis.collectAsStateWithLifecycle()
    val savedPcs by viewModel.pairedPcs.collectAsStateWithLifecycle()
    val filteredTransfers by viewModel.filteredTransfers.collectAsStateWithLifecycle()
    val transferFilter by viewModel.transferFilter.collectAsStateWithLifecycle()
    val activeTransferProgress by viewModel.activeTransferProgress.collectAsStateWithLifecycle()
    val dragLocked by viewModel.dragLocked.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Back gesture returns to Connect tab when on secondary tabs
    BackHandler(enabled = selectedTab != LinkDeskTab.CONNECT) {
        viewModel.selectTab(LinkDeskTab.CONNECT)
    }

    // Zero-permission Android Photo Picker for Images & Videos (Google Play Policy compliant)
    val mediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.sendUrisToPc(uris)
    }

    // SAF OpenMultipleDocuments for any file type
    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.sendUrisToPc(uris)
    }

    // SAF OpenDocumentTree for configuring persistent custom save directory
    val saveFolderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        treeUri?.let { viewModel.onCustomSaveFolderSelected(it) }
    }

    val destinations = remember {
        listOf(
            NavDestination(LinkDeskTab.CONNECT, R.string.nav_connect, Icons.Filled.Devices, Icons.Outlined.Devices),
            NavDestination(LinkDeskTab.REMOTE, R.string.nav_remote, Icons.Filled.TouchApp, Icons.Outlined.TouchApp),
            NavDestination(LinkDeskTab.TRANSFER, R.string.nav_transfer, Icons.Filled.SwapVert, Icons.Outlined.SwapVert),
            NavDestination(LinkDeskTab.SETTINGS, R.string.nav_settings, Icons.Filled.Settings, Icons.Outlined.Settings)
        )
    }

    LinkDeskTheme(darkTheme = settings.darkTheme) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 600.dp

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                contentWindowInsets = WindowInsets.safeDrawing,
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                topBar = {
                    CenterAlignedTopAppBar(
                        title = {
                            val titleText = when (selectedTab) {
                                LinkDeskTab.CONNECT -> stringResource(R.string.app_name)
                                LinkDeskTab.REMOTE -> stringResource(R.string.nav_remote)
                                LinkDeskTab.TRANSFER -> stringResource(R.string.nav_transfer)
                                LinkDeskTab.SETTINGS -> stringResource(R.string.nav_settings)
                            }
                            Text(
                                text = titleText,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background,
                            titleContentColor = MaterialTheme.colorScheme.onBackground
                        )
                    )
                },
                bottomBar = {
                    if (!useNavigationRail) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            destinations.forEach { dest ->
                                val selected = selectedTab == dest.tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { viewModel.selectTab(dest.tab) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = stringResource(dest.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(dest.labelRes)) },
                                    modifier = Modifier.testTag("nav_${dest.tab.name.lowercase()}")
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
                        NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                            destinations.forEach { dest ->
                                val selected = selectedTab == dest.tab
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { viewModel.selectTab(dest.tab) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = stringResource(dest.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(dest.labelRes)) },
                                    modifier = Modifier.testTag("nav_rail_${dest.tab.name.lowercase()}")
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        Crossfade(targetState = selectedTab, label = "tab_crossfade") { tab ->
                            when (tab) {
                                LinkDeskTab.CONNECT -> ConnectScreen(
                                    phoneIp = phoneIp,
                                    networkInterfaces = networkInterfaces,
                                    isEmulatorNetwork = isEmulatorNetwork,
                                    defaultSubnetPrefix = viewModel.getDefaultSubnetPrefix(),
                                    portalUrl = viewModel.getPhonePortalUrl(),
                                    serverStatus = serverStatus,
                                    pcConnectionState = pcConnectionState,
                                    isScanningLan = isScanningLan,
                                    discoveredPcs = discoveredPcs,
                                    savedPcs = savedPcs,
                                    settings = settings,
                                    isDiagnosing = isDiagnosing,
                                    connectionDiagnosis = connectionDiagnosis,
                                    onRefreshIp = viewModel::refreshLocalIp,
                                    onToggleServer = viewModel::toggleLocalServer,
                                    onScanLan = viewModel::scanLanPcs,
                                    onRunDiagnosis = viewModel::runConnectionDiagnosis,
                                    onClearDiagnosis = viewModel::clearDiagnosis,
                                    onConnectDiscovered = { viewModel.connectToDiscoveredPc(it) },
                                    onConnectManual = viewModel::connectManualPc,
                                    onConnectSaved = viewModel::connectSavedPc,
                                    onDisconnectPc = viewModel::disconnectPc,
                                    onDeleteSavedPc = viewModel::deleteSavedPc,
                                    onShowMessage = { msg ->
                                        coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                                    }
                                )

                                LinkDeskTab.REMOTE -> RemoteControlScreen(
                                    pcConnectionState = pcConnectionState,
                                    dragLocked = dragLocked,
                                    onGoToConnect = { viewModel.selectTab(LinkDeskTab.CONNECT) },
                                    onTouchpadMove = viewModel::sendTouchpadMove,
                                    onMouseClick = viewModel::sendMouseClick,
                                    onToggleDragLock = viewModel::toggleMouseDragLock,
                                    onScroll = viewModel::sendScroll,
                                    onSendTypeText = viewModel::sendRemoteTypeText,
                                    onKeyPress = viewModel::sendKeyPress,
                                    onHotkey = { keys -> viewModel.sendHotkey(*keys) },
                                    onMediaAction = viewModel::sendMediaAction,
                                    onSystemAction = viewModel::sendSystemAction,
                                    onOpenUrlOnPc = viewModel::sendOpenUrlOnPc,
                                    onRequestScreenshot = viewModel::requestPcScreenshot
                                )

                                LinkDeskTab.TRANSFER -> TransferScreen(
                                    settings = settings,
                                    transferItems = filteredTransfers,
                                    selectedFilter = transferFilter,
                                    activeProgress = activeTransferProgress,
                                    onSelectFilter = viewModel::setTransferFilter,
                                    onPickMedia = {
                                        mediaPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                        )
                                    },
                                    onPickFiles = {
                                        documentPickerLauncher.launch(arrayOf("*/*"))
                                    },
                                    onPickSaveFolder = {
                                        saveFolderPickerLauncher.launch(null)
                                    },
                                    onSendText = viewModel::sendTextSnippetToPc,
                                    onDeleteTransfer = viewModel::deleteTransferItem,
                                    onShowMessage = { msg ->
                                        coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                                    }
                                )

                                LinkDeskTab.SETTINGS -> SettingsScreen(
                                    settings = settings,
                                    onPickPhoneFolder = { saveFolderPickerLauncher.launch(null) },
                                    onResetPhoneFolder = viewModel::resetDefaultSaveFolder,
                                    onOrganizeByTypeChange = viewModel::setOrganizeByType,
                                    onSyncPcSavePath = viewModel::updateAndSyncPcSavePath,
                                    onUpdateDeviceName = viewModel::updateDeviceName,
                                    onUpdateServerPort = viewModel::updateServerPort,
                                    onRequirePinChange = viewModel::setRequirePin,
                                    onRegeneratePin = viewModel::regeneratePin,
                                    onSensitivityChange = viewModel::setTouchpadSensitivity,
                                    onNaturalScrollChange = viewModel::setNaturalScrolling,
                                    onDarkThemeChange = viewModel::setDarkTheme,
                                    onClearHistory = viewModel::clearAllTransfers
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
