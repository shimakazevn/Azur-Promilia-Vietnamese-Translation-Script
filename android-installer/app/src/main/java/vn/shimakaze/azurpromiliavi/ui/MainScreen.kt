package vn.shimakaze.azurpromiliavi.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import vn.shimakaze.azurpromiliavi.PatchEngine
import vn.shimakaze.azurpromiliavi.PatchEngine.ShizukuStatus
import vn.shimakaze.azurpromiliavi.PatchEngine.UiSnapshot
import vn.shimakaze.azurpromiliavi.ui.theme.GoogleSansFlexFamily
import vn.shimakaze.azurpromiliavi.ui.theme.ThemeAccent
import vn.shimakaze.azurpromiliavi.ui.theme.ThemeMode
import vn.shimakaze.azurpromiliavi.ui.theme.TulColors

data class DockNavItem(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val showDot: Boolean = false
)

/**
 * Thanh điều hướng đáy chuẩn xác Material 3 gốc Android (học tập 1:1 từ GoogleClockBottomBar của TuLinh).
 * Pill indicator co giãn mượt mà, hairline top separator và hỗ trợ WindowInsets.navigationBars edge-to-edge.
 */
@Composable
private fun DockBottomBar(
    items: List<DockNavItem>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                thickness = 0.5.dp
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .height(66.dp)
                    .selectableGroup(),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEachIndexed { i, item ->
                    val isSelected = i == selected
                    NavigationBarItem(
                        selected = isSelected,
                        onClick = { onSelect(i) },
                        icon = {
                            BadgedBox(
                                badge = {
                                    if (item.showDot) {
                                        Badge(containerColor = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                                    contentDescription = item.label,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        },
                        label = {
                            Text(
                                text = item.label,
                                fontFamily = GoogleSansFlexFamily,
                                fontSize = 10.5.sp,
                                lineHeight = 12.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                letterSpacing = 0.1.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        alwaysShowLabel = true,
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.onSurface,
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
            }
        }
    }
}

/**
 * Thanh Top Bar toàn cục (học tập GlobalActiveGroupTopBar từ TuLinh).
 */
@Composable
private fun GlobalAppTopBar(
    state: UiSnapshot,
    onStatusPillClick: () -> Unit,
    onRefreshClick: () -> Unit,
    onUpdateBannerClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val pillText: String
    val pillColor = when (state.shizukuStatus) {
        ShizukuStatus.READY_USER_SERVICE, ShizukuStatus.READY_SHELL -> {
            pillText = "Shizuku Sẵn sàng"
            TulColors.Success
        }
        ShizukuStatus.NEED_PERMISSION -> {
            pillText = "Chờ cấp quyền"
            TulColors.Warning
        }
        ShizukuStatus.CONNECTING -> {
            pillText = "Đang kết nối"
            TulColors.Warning
        }
        ShizukuStatus.NOT_RUNNING -> {
            pillText = "Chưa bật"
            TulColors.Warning
        }
        ShizukuStatus.NOT_INSTALLED, ShizukuStatus.ERROR, null -> {
            pillText = "Cần Setup"
            TulColors.Danger
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    AppBrandLogo(size = 34.dp)
                    Column {
                        Text(
                            text = "Azur Promilia Việt Hóa",
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${state.appVersionName} · Không cần Root",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    StatusPill(
                        text = pillText,
                        color = pillColor,
                        onClick = onStatusPillClick
                    )
                    IconButton(
                        onClick = onRefreshClick,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Làm mới",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = state.hasNewApk || state.hasNewPatch) {
                val bannerText = if (state.hasNewApk) {
                    "Có bản App mới ${state.remoteApkVer} (hiện tại ${state.appVersionName}) — Chạm để cập nhật"
                } else {
                    "Đã có bản Việt Hóa mới ${state.remotePatchVer} — Chạm để tải & cài ngay"
                }
                Surface(
                    onClick = onUpdateBannerClick,
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.NewReleases,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = bannerText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                thickness = 0.5.dp
            )
        }
    }
}

@Composable
fun MainScreen(
    engine: PatchEngine,
    state: UiSnapshot,
    themeMode: ThemeMode,
    amoledMode: Boolean,
    dynamicColor: Boolean,
    themeAccent: ThemeAccent,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onToggleAmoled: (Boolean) -> Unit,
    onToggleDynamicColor: (Boolean) -> Unit,
    onSelectAccent: (ThemeAccent) -> Unit,
    onPickOfflineZip: () -> Unit
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(if (state.backendReady) 1 else 0) }
    var userSwitchedTab by remember { mutableStateOf(false) }

    // Smooth auto-jump to Patch once Shizuku finishes initial connection if user hasn't navigated elsewhere
    LaunchedEffect(state.backendReady) {
        if (state.backendReady && !userSwitchedTab && selectedTab == 0) {
            selectedTab = 1
        }
    }

    var localToast by remember { mutableStateOf("") }
    val isErrorToast = remember(localToast) {
        localToast.startsWith("Lỗi", ignoreCase = true) ||
            localToast.contains("không khớp", ignoreCase = true) ||
            localToast.contains("thất bại", ignoreCase = true)
    }
    LaunchedEffect(state.toastSeq) {
        if (state.toastSeq > 0 && state.toastMessage.isNotBlank()) {
            localToast = state.toastMessage
            val isErr = state.toastMessage.startsWith("Lỗi", ignoreCase = true) ||
                state.toastMessage.contains("không khớp", ignoreCase = true) ||
                state.toastMessage.contains("thất bại", ignoreCase = true)
            delay(if (isErr) 6000 else 3200)
            localToast = ""
            engine.dismissToast()
        }
    }

    val navItems = listOf(
        DockNavItem(
            label = "Setup",
            selectedIcon = Icons.Filled.Build,
            unselectedIcon = Icons.Outlined.Build
        ),
        DockNavItem(
            label = "Patch",
            selectedIcon = Icons.Filled.Extension,
            unselectedIcon = Icons.Outlined.Extension,
            showDot = state.hasNewPatch || state.hasNewApk
        ),
        DockNavItem(
            label = "Log",
            selectedIcon = Icons.Filled.Terminal,
            unselectedIcon = Icons.Outlined.Terminal
        ),
        DockNavItem(
            label = "Setting",
            selectedIcon = Icons.Filled.Settings,
            unselectedIcon = Icons.Outlined.Settings
        )
    )

    BackHandler(enabled = selectedTab != (if (state.backendReady) 1 else 0)) {
        userSwitchedTab = true
        selectedTab = if (state.backendReady) 1 else 0
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            GlobalAppTopBar(
                state = state,
                onStatusPillClick = {
                    userSwitchedTab = true
                    selectedTab = 0
                },
                onRefreshClick = { engine.triggerManualUpdateCheck() },
                onUpdateBannerClick = { engine.startBannerAction() }
            )
        },
        bottomBar = {
            DockBottomBar(
                items = navItems,
                selected = selectedTab,
                onSelect = { idx ->
                    userSwitchedTab = true
                    selectedTab = idx
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    fadeIn(tween(150)) togetherWith fadeOut(tween(120))
                },
                label = "tab_content"
            ) { tab ->
                when (tab) {
                    0 -> SetupTab(
                        state = state,
                        onOpenShizuku = { engine.openOrInstallShizuku() },
                        onGrantShizuku = { engine.requestShizukuPermission() },
                        onRefreshCheck = { engine.triggerManualUpdateCheck() }
                    )
                    1 -> PatchTab(
                        state = state,
                        onInstallOnline = { engine.startOnlineInstall() },
                        onPickOfflineZip = onPickOfflineZip,
                        onRestore = { engine.confirmRestore() },
                        onLaunchGame = { engine.launchGame() },
                        onCheckUpdates = { engine.triggerManualUpdateCheck() },
                        onRunSelfCheck = { engine.runSelfCheckAsync() },
                        onSelectFps = { engine.setPerfFpsIdx(it) },
                        onToggleThermal = { engine.setPerfThermalUnlock(it) },
                        onApplySystemPerf = { f, t -> engine.applySystemPerfSettings(f, t) },
                        onResetSystemPerf = { engine.resetSystemPerfSettings() },
                        onToggleInGamePerf = { engine.toggleInGamePerfMod() },
                        onToggleUncensored = { engine.toggleUncensoredMod() }
                    )
                    2 -> LogTab(
                        logLines = state.logLines,
                        onCopyLog = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            if (cm != null) {
                                cm.setPrimaryClip(ClipData.newPlainText("AzurVI_Log", engine.fullLogText))
                                localToast = "Đã sao chép nhật ký"
                            }
                        },
                        onClearLog = { engine.clearLog() },
                        onReportBug = { engine.openSupportWithLog() }
                    )
                    3 -> SettingTab(
                        state = state,
                        themeMode = themeMode,
                        amoledMode = amoledMode,
                        dynamicColor = dynamicColor,
                        themeAccent = themeAccent,
                        onSelectThemeMode = onSelectThemeMode,
                        onToggleAmoled = onToggleAmoled,
                        onToggleDynamicColor = onToggleDynamicColor,
                        onSelectAccent = onSelectAccent,
                        onClearCache = { engine.clearAppCache() },
                        onCheckUpdates = { engine.triggerManualUpdateCheck() },
                        onOpenUrl = { url -> engine.openUrl(url) }
                    )
                }
            }

            FloatingToast(
                message = localToast,
                onDismiss = {
                    localToast = ""
                    engine.dismissToast()
                },
                actionLabel = if (isErrorToast) "Nhắn báo lỗi" else null,
                onAction = if (isErrorToast) {
                    {
                        localToast = ""
                        engine.dismissToast()
                        engine.openSupportWithLog()
                    }
                } else null,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            )
        }
    }

    // Material 3 AlertDialog host
    val dlg = state.activeDialog
    if (dlg != null) {
        AlertDialog(
            onDismissRequest = { engine.dismissDialog() },
            title = {
                Text(
                    text = dlg.title,
                    fontSize = 17.5.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = dlg.message,
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!dlg.negativeLabel.isNullOrBlank()) {
                        TextButton(onClick = { engine.dismissDialog() }) {
                            Text(dlg.negativeLabel)
                        }
                    }
                    if (!dlg.neutralLabel.isNullOrBlank()) {
                        TextButton(onClick = {
                            val act = dlg.onNeutral
                            engine.dismissDialog(false)
                            act?.run()
                        }) {
                            Text(dlg.neutralLabel)
                        }
                    }
                }
            },
            confirmButton = {
                if (!dlg.positiveLabel.isNullOrBlank()) {
                    Button(onClick = {
                        val act = dlg.onPositive
                        engine.dismissDialog(false)
                        act?.run()
                    }) {
                        Text(dlg.positiveLabel, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        )
    }
}
