package com.lokal.studio.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Dataset
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lokal.studio.model.StudioTab
import com.lokal.studio.ui.components.EngineStatusPill
import com.lokal.studio.ui.screens.DatasetScreen
import com.lokal.studio.ui.screens.EngineSetupScreen
import com.lokal.studio.ui.screens.QaLoopScreen
import com.lokal.studio.ui.screens.StudioScreen
import com.lokal.studio.ui.theme.StudioColors
import com.lokal.studio.viewmodel.StudioViewModel
import kotlinx.coroutines.launch

@Composable
fun LokalApp(viewModel: StudioViewModel) {
    val state by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val showMessage: (String) -> Unit = { msg ->
        scope.launch { snackbarHostState.showSnackbar(msg) }
    }

    LaunchedEffect(state.toastMessage) {
        state.toastMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearToast()
        }
    }

    val pickStudioMedia = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 8),
    ) { uris ->
        viewModel.addReferenceUris(uris)
    }

    val pickQaMedia = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 4),
    ) { uris ->
        viewModel.addQaGeneratedUris(uris)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioColors.Canvas),
    ) {
        // Galaxy Z Fold 6 unfolded inner screen is ~673dp–840dp wide; cover screen is ~340dp
        val isUnfolded = maxWidth >= 600.dp

        Scaffold(
            containerColor = StudioColors.Canvas,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StudioColors.Surface)
                        .statusBarsPadding(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text(
                                text = "LOKAL STUDIO",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = StudioColors.TextPrimary,
                            )
                            Text(
                                text = "Qwen4 Heretic · Fold 6 On-Device",
                                style = MaterialTheme.typography.labelSmall,
                                color = StudioColors.Amber,
                            )
                        }
                        EngineStatusPill(
                            status = state.serverStatus,
                            isChecking = state.isCheckingServer,
                            onRefresh = viewModel::refreshServerStatus,
                            onClick = { viewModel.selectTab(StudioTab.ENGINE) },
                        )
                    }
                    HorizontalDivider(color = StudioColors.Border)
                }
            },
            bottomBar = {
                if (!isUnfolded) {
                    NavigationBar(containerColor = StudioColors.Surface) {
                        StudioTab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = state.activeTab == tab,
                                onClick = { viewModel.selectTab(tab) },
                                icon = { Icon(tabIcon(tab), contentDescription = tab.label) },
                                label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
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
                if (isUnfolded) {
                    NavigationRail(
                        containerColor = StudioColors.Surface,
                        modifier = Modifier.fillMaxHeight(),
                    ) {
                        StudioTab.entries.forEach { tab ->
                            NavigationRailItem(
                                selected = state.activeTab == tab,
                                onClick = { viewModel.selectTab(tab) },
                                icon = { Icon(tabIcon(tab), contentDescription = tab.label) },
                                label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                    VerticalDivider(color = StudioColors.Border)
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    when (state.activeTab) {
                        StudioTab.STUDIO -> StudioScreen(
                            state = state,
                            viewModel = viewModel,
                            isExpandedFoldable = isUnfolded,
                            onPickMedia = {
                                pickStudioMedia.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
                                )
                            },
                            onShowMessage = showMessage,
                        )
                        StudioTab.QA -> QaLoopScreen(
                            state = state,
                            viewModel = viewModel,
                            isExpandedFoldable = isUnfolded,
                            onPickGeneratedMedia = {
                                pickQaMedia.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
                                )
                            },
                            onShowMessage = showMessage,
                        )
                        StudioTab.DATASET -> DatasetScreen(
                            state = state,
                            viewModel = viewModel,
                            onShowMessage = showMessage,
                        )
                        StudioTab.ENGINE -> EngineSetupScreen(
                            state = state,
                            viewModel = viewModel,
                            onShowMessage = showMessage,
                        )
                    }
                }
            }
        }
    }
}

private fun tabIcon(tab: StudioTab) = when (tab) {
    StudioTab.STUDIO -> Icons.Default.AutoAwesome
    StudioTab.QA -> Icons.Default.Compare
    StudioTab.DATASET -> Icons.Default.Dataset
    StudioTab.ENGINE -> Icons.Default.Memory
}
