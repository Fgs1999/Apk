package com.microlinux.avflab

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.microlinux.avflab.ui.DashboardScreen
import com.microlinux.avflab.ui.DiagnosticsScreen
import com.microlinux.avflab.ui.LabColors
import com.microlinux.avflab.ui.LabTheme
import com.microlinux.avflab.ui.LinuxScreen
import com.microlinux.avflab.ui.VmManagerScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LabTheme {
                LabApp()
            }
        }
    }
}

private data class LabTab(val label: String, val icon: ImageVector)

private val tabs = listOf(
    LabTab("Dashboard", Icons.Filled.Home),
    LabTab("VM", Icons.Filled.Build),
    LabTab("Linux", Icons.AutoMirrored.Filled.List),
    LabTab("Diagnóstico", Icons.Filled.Info),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LabApp(viewModel: LabViewModel = viewModel()) {
    val state = viewModel.uiState
    val clipboard = LocalClipboardManager.current
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    val copy: (String, String) -> Unit = { label, text ->
        clipboard.setText(AnnotatedString(text))
        viewModel.note("Copiado al portapapeles: $label")
    }

    Scaffold(
        containerColor = LabColors.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = LabColors.Background,
                    titleContentColor = LabColors.Text,
                ),
                title = {
                    Column {
                        Text(
                            text = "MICRODROID LINUX LAB",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp,
                        )
                        Text(
                            text = "AVF · Microdroid · ARM64 · fase 2 (sonda previa)",
                            style = MaterialTheme.typography.labelSmall,
                            color = LabColors.Muted,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = {
                        viewModel.refresh()
                    }) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Actualizar diagnóstico",
                            tint = LabColors.Cyan,
                        )
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar(containerColor = LabColors.Surface) {
                tabs.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label, fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = LabColors.Cyan,
                            selectedTextColor = LabColors.Cyan,
                            indicatorColor = LabColors.SurfaceAlt,
                            unselectedIconColor = LabColors.Muted,
                            unselectedTextColor = LabColors.Muted,
                        ),
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 10.dp)
        ) {
            when (selectedTab) {
                0 -> DashboardScreen(state = state, onRefresh = viewModel::refresh)
                1 -> VmManagerScreen(
                    state = state,
                    onPrepare = viewModel::prepareFiles,
                    onRefresh = viewModel::refresh,
                    onCopy = copy,
                    onMemChange = viewModel::setMemMib,
                    onStorageChange = viewModel::setStorageMib,
                    onAuthorizeShizuku = viewModel::authorizeShizuku,
                    onBindShizuku = viewModel::bindShizuku,
                    onStartVmShizuku = viewModel::startVmShizuku,
                    onRunProbeShizuku = viewModel::runProbeShizuku,
                    onRefreshLogsShizuku = viewModel::refreshLogsShizuku,
                    onStopVmShizuku = viewModel::stopVmShizuku,
                    onRefreshShizukuStatus = viewModel::refreshShizukuStatus,
                    onRunAutoSonda = viewModel::runAutoSonda,
                    onSetStopVmAfterProbe = viewModel::setStopVmAfterProbe,
                )
                2 -> LinuxScreen(state = state)
                else -> DiagnosticsScreen(
                    state = state,
                    onRefresh = viewModel::refresh,
                    onClearConsole = viewModel::clearConsole,
                    onCopy = copy,
                )
            }
        }
    }
}
