package org.disasternet.app.ui.navigation

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import org.disasternet.app.ui.components.PairingConfirmationDialog
import org.disasternet.app.ui.screens.ChatThreadScreen
import org.disasternet.app.ui.screens.EmergencyMapScreen
import org.disasternet.app.ui.screens.HomeScreen
import org.disasternet.app.ui.screens.MeshNetworkScreen
import org.disasternet.app.ui.screens.MessagesListScreen
import org.disasternet.app.ui.screens.NearbyDevicesScreen
import org.disasternet.app.ui.screens.ResourceBoardScreen
import org.disasternet.app.ui.screens.SettingsScreen
import org.disasternet.app.ui.screens.SosScreen
import org.disasternet.app.ui.theme.DisasterNetTheme
import org.disasternet.app.ui.viewmodel.DisasterNetViewModel

object Routes {
    const val HOME = "home"
    const val MESSAGES = "messages"
    const val CHAT_THREAD = "chat/{threadId}"
    const val NEARBY = "nearby"
    const val MESH = "mesh"
    const val SOS = "sos"
    const val MAP = "map"
    const val RESOURCES = "resources"
    const val SETTINGS = "settings"

    fun chatThread(threadId: String): String = "chat/${Uri.encode(threadId)}"
}

@Composable
fun DisasterNetAppShell(viewModel: DisasterNetViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val hasPermissions by viewModel.hasNearbyPermissions.collectAsStateWithLifecycle()
    val feedback by viewModel.feedbackMessage.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val navController = rememberNavController()

    LaunchedEffect(feedback) {
        feedback?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearFeedback()
        }
    }

    DisasterNetTheme(emergencyMode = state.settings.emergencyMode) {
        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                NavHost(
                    navController = navController,
                    startDestination = Routes.HOME
                ) {
                    composable(Routes.HOME) {
                        HomeScreen(
                            state = state,
                            onToggleRelay = viewModel::setRelayEnabled,
                            onNavigateSos = { navController.navigate(Routes.SOS) },
                            onSendCheckIn = viewModel::sendSafeCheckIn,
                            onNavigateMessages = { navController.navigate(Routes.MESSAGES) },
                            onNavigateNearby = { navController.navigate(Routes.NEARBY) },
                            onNavigateResources = { navController.navigate(Routes.RESOURCES) },
                            onNavigateMap = { navController.navigate(Routes.MAP) },
                            onNavigateMesh = { navController.navigate(Routes.MESH) },
                            onNavigateSettings = { navController.navigate(Routes.SETTINGS) }
                        )
                    }
                    composable(Routes.MESSAGES) {
                        MessagesListScreen(
                            state = state,
                            onBack = { navController.popBackStack() },
                            onOpenThread = { threadId ->
                                navController.navigate(Routes.chatThread(threadId))
                            }
                        )
                    }
                    composable(
                        route = Routes.CHAT_THREAD,
                        arguments = listOf(navArgument("threadId") { type = NavType.StringType })
                    ) { backStackEntry ->
                        val threadId = Uri.decode(backStackEntry.arguments?.getString("threadId") ?: "")
                        ChatThreadScreen(
                            state = state,
                            threadId = threadId,
                            onBack = { navController.popBackStack() },
                            onSendBroadcast = viewModel::sendBroadcastChat,
                            onSendPrivate = viewModel::sendPrivateChat
                        )
                    }
                    composable(Routes.NEARBY) {
                        NearbyDevicesScreen(
                            state = state,
                            hasNearbyPermissions = hasPermissions,
                            onBack = { navController.popBackStack() },
                            onRefreshPermissions = { viewModel.refreshPermissions() },
                            onToggleRelay = viewModel::setRelayEnabled,
                            onRequestConnection = viewModel::requestConnection,
                            onDisconnectEndpoint = viewModel::disconnectEndpoint,
                            onVerifyPeer = viewModel::verifyPeer,
                            onToggleTrusted = viewModel::toggleTrustedContact,
                            onSetBlocked = viewModel::setPeerBlocked,
                            onOpenChat = { peerId -> navController.navigate(Routes.chatThread(peerId)) },
                            onImportUri = viewModel::importPeerUri
                        )
                    }
                    composable(Routes.MESH) {
                        MeshNetworkScreen(
                            state = state,
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable(Routes.SOS) {
                        SosScreen(
                            state = state,
                            onBack = { navController.popBackStack() },
                            onRequestLocationFix = viewModel::requestLocationFix,
                            onClearLocationFix = viewModel::clearLocationFix,
                            onSendSos = viewModel::sendSos,
                            onCancelSos = viewModel::cancelSos
                        )
                    }
                    composable(Routes.MAP) {
                        EmergencyMapScreen(
                            state = state,
                            onBack = { navController.popBackStack() },
                            onDownloadRegion = viewModel::downloadOfflineMapRegion
                        )
                    }
                    composable(Routes.RESOURCES) {
                        ResourceBoardScreen(
                            state = state,
                            onBack = { navController.popBackStack() },
                            onRequestLocationFix = viewModel::requestLocationFix,
                            onPostResource = viewModel::postResource
                        )
                    }
                    composable(Routes.SETTINGS) {
                        SettingsScreen(
                            state = state,
                            onBack = { navController.popBackStack() },
                            onSetAlias = viewModel::setAlias,
                            onSetLanguage = viewModel::setLanguage,
                            onToggleRelay = viewModel::setRelayEnabled,
                            onSetDutyCycle = viewModel::setDutyCycle,
                            onSetEmergencyMode = viewModel::setEmergencyMode,
                            onSetDefaultPrecision = viewModel::setDefaultLocationPrecision,
                            onSaveGateway = viewModel::saveGatewayConfig,
                            onSyncGatewayNow = viewModel::syncGatewayNow,
                            onPruneExpired = viewModel::pruneExpiredData,
                            onWipeMessages = viewModel::wipeMessagesAndQueue,
                            onResetIdentity = viewModel::resetCryptographicIdentity
                        )
                    }
                }

                // Always prompt user explicitly to compare authentication digits before accepting a peer.
                state.pendingPairings.firstOrNull()?.let { pairing ->
                    PairingConfirmationDialog(
                        request = pairing,
                        onAccept = { viewModel.acceptPairing(pairing.endpointId) },
                        onReject = { viewModel.rejectPairing(pairing.endpointId) }
                    )
                }
            }
        }
    }
}
