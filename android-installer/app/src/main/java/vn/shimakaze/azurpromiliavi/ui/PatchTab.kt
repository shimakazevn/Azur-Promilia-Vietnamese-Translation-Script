package vn.shimakaze.azurpromiliavi.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vn.shimakaze.azurpromiliavi.PatchEngine
import vn.shimakaze.azurpromiliavi.PatchEngine.UiSnapshot
import vn.shimakaze.azurpromiliavi.ui.theme.TulColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PatchTab(
    state: UiSnapshot,
    onInstallOnline: () -> Unit,
    onPickOfflineZip: () -> Unit,
    onRestore: () -> Unit,
    onLaunchGame: () -> Unit,
    onCheckUpdates: () -> Unit,
    onRunSelfCheck: () -> Unit,
    onSelectFps: (Int) -> Unit,
    onToggleThermal: (Boolean) -> Unit,
    onApplySystemPerf: (Int, Boolean) -> Unit,
    onResetSystemPerf: () -> Unit,
    onToggleInGamePerf: () -> Unit,
    onToggleUncensored: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showFpsSheet by remember { mutableStateOf(false) }

    val patchReady = state.backendReady && !state.busy
    val staticFull = state.totalFiles > 0 && state.viCount == state.totalFiles
    val hasAnyVi = state.viCount > 0 || state.dynamicActive
    val hasDirtyMismatch = state.mismatchCount > 0
    val hasBackupAvail = state.backupCount > 0 || state.dynBackupOk
    val isPatchedCurrent = (staticFull && !state.hasNewPatch) ||
        (state.dynamicActive && !state.hasNewPatch && state.versionState != "match")
    val canOnlineInstall = patchReady && !isPatchedCurrent
    val canOfflineInstall = patchReady && !isPatchedCurrent
    val canRestore = patchReady && (hasAnyVi || hasDirtyMismatch || (state.totalFiles > 0 && state.origCount < state.totalFiles && hasBackupAvail))

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Active Download / Patch Progress Hero Card
        HeroProgressCard(
            visible = state.progressVisible,
            pct = state.progressPct,
            statusText = state.progressText
        )

        // 1. VIET HOA CENTRAL ACTION
        SectionCategoryHeader("Cài đặt Việt Hóa")

        val verTag = state.installedPatchVer.ifBlank { state.remotePatchVer }.ifBlank { state.appVersionName }
        Button(
            onClick = onInstallOnline,
            enabled = canOnlineInstall,
            shape = RoundedCornerShape(14.dp),
            border = if (isPatchedCurrent) {
                androidx.compose.foundation.BorderStroke(1.dp, TulColors.Success.copy(alpha = 0.35f))
            } else null,
            colors = if (isPatchedCurrent) {
                ButtonDefaults.buttonColors(
                    disabledContainerColor = TulColors.Success.copy(alpha = 0.14f),
                    disabledContentColor = TulColors.Success
                )
            } else {
                ButtonDefaults.buttonColors()
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
        ) {
            Icon(
                imageVector = if (isPatchedCurrent) Icons.Filled.CheckCircle else Icons.Rounded.Download,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            HSpacer(8.dp)
            val mainBtnText = when {
                isPatchedCurrent && state.dynamicActive ->
                    "Đã cài Việt hóa Động (#${state.dynResourceVer.ifBlank { state.detectedResVersion }})"
                isPatchedCurrent ->
                    "Đã cài đặt Việt Hóa ($verTag)"
                (staticFull || state.dynamicActive) && state.hasNewPatch && state.remotePatchVer.isNotBlank() ->
                    "Cập nhật Việt Hóa (${state.remotePatchVer})"
                state.dynamicActive && state.versionState == "match" ->
                    "Nâng cấp lên Việt Hóa Tĩnh"
                else -> "Tải & Cài Đặt Việt Hóa (GitHub)"
            }
            Text(mainBtnText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }

        // Secondary 2-column quick action tiles (mirroring DashboardTab Quick Shortcuts)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            QuickActionCard(
                title = "Chọn .ZIP Offline",
                subtitle = if (isPatchedCurrent) "Khôi phục gốc trước" else "Cài từ bộ nhớ",
                icon = Icons.Outlined.FolderZip,
                iconTint = MaterialTheme.colorScheme.primary,
                enabled = canOfflineInstall,
                onClick = onPickOfflineZip,
                modifier = Modifier.weight(1f)
            )
            QuickActionCard(
                title = "Mở Azur Promilia",
                subtitle = if (state.gameInstalled) "Khởi chạy game" else "Chưa cài game",
                icon = Icons.Rounded.PlayArrow,
                iconTint = TulColors.Success,
                enabled = state.gameInstalled,
                onClick = onLaunchGame,
                modifier = Modifier.weight(1f)
            )
        }

        // Grouped Patch Status, Restore & Add-ons
        SettingGroupCard {
            SettingItemRow(
                icon = Icons.Outlined.Refresh,
                iconTint = MaterialTheme.colorScheme.primary,
                title = "Đồng bộ & Kiểm tra dữ liệu",
                subtitle = if (state.remoteLoaded)
                    "GitHub: ${state.remotePatchVer} · Game Ver ${state.detectedResVersion.ifBlank { "?" }}"
                else "Kiểm tra bản dịch mới nhất và xác minh dữ liệu",
                onClick = onCheckUpdates,
                trailing = {
                    Text("Kiểm tra", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary)
                }
            )

            SettingDivider()

            SettingItemRow(
                icon = Icons.Outlined.Speed,
                iconTint = MaterialTheme.colorScheme.primary,
                title = "Chẩn đoán nhanh (Self-Check)",
                subtitle = "Kiểm tra Shizuku, dung lượng, content_build & bản sao lưu",
                onClick = onRunSelfCheck,
                trailing = {
                    Text("Chẩn đoán", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary)
                }
            )

            SettingDivider()

            SettingItemRow(
                icon = Icons.Outlined.Restore,
                iconTint = if (canRestore) TulColors.Danger else MaterialTheme.colorScheme.outline,
                title = "Khôi phục bản gốc JP",
                subtitle = when {
                    !hasAnyVi && !hasDirtyMismatch -> "Game đang ở nguyên bản tiếng Nhật"
                    hasDirtyMismatch && state.mismatchNoBackupCount > 0 && !state.dynBackupOk ->
                        "Có ${state.mismatchCount} file lệch gốc — chạm để tải lại Yostar CDN / hướng dẫn"
                    hasDirtyMismatch ->
                        "Có ${state.mismatchCount} file chưa khớp — sẵn sàng khôi phục từ backup"
                    state.backupCount > 0 || state.dynBackupOk -> "Trả toàn bộ file về nguyên bản Nhật"
                    else -> "Thiếu bản sao lưu gốc — chạm để tải lại file gốc từ Yostar CDN"
                },
                trailing = {
                    TextButton(
                        onClick = onRestore,
                        enabled = canRestore,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            "Khôi phục",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (canRestore) TulColors.Danger else MaterialTheme.colorScheme.outline
                        )
                    }
                }
            )
        }

        // 2. IN-GAME GRAPHICS UNLOCK & UNCENSORED MODS
        SectionCategoryHeader("Gói mở rộng In-Game")
        SettingGroupCard {
            val perfTitleContent: @Composable () -> Unit = {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Mở khóa Đồ họa In-Game",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (state.perfOn) {
                        StatusTag("BẬT", TulColors.Success)
                    }
                }
            }
            val perfSubtitle = when {
                !state.gameInstalled || !state.backendReady ->
                    "Mở khóa tùy chọn đồ họa PC ẩn (Render Scale 50%–170%, SSAA/FSR, GI/AO, DoF, Shadow CSM) (~24 MB)."
                state.viCount != state.totalFiles || state.totalFiles == 0 ->
                    "Cần cài đặt hoàn tất Việt hóa trước khi bật mở khóa đồ họa In-Game."
                state.perfOn ->
                    "Đã mở khóa tùy chọn ẩn (không đè cấu hình gốc). Vào Cài đặt Game -> Đồ họa -> tắt SSAA/FSR nếu không muốn giảm nét."
                else -> "Đang TẮT — gạt công tắc để tải (~24 MB) và mở khóa các mục đồ họa ẩn trong game."
            }
            SettingItemRow(
                icon = Icons.Outlined.AutoAwesome,
                iconTint = if (state.perfOn) TulColors.Success else MaterialTheme.colorScheme.primary,
                titleContent = perfTitleContent,
                subtitle = perfSubtitle,
                trailing = {
                    Switch(
                        checked = state.perfOn,
                        enabled = state.perfReady,
                        onCheckedChange = { onToggleInGamePerf() }
                    )
                }
            )

            SettingDivider()

            val uncTitleContent: @Composable () -> Unit = {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Uncensored (Gỡ mờ)",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    when {
                        state.uncensoredOn -> StatusTag("BẬT", TulColors.Success)
                        state.uncensoredPartial -> StatusTag("${state.uncensoredOnCount}/${state.uncensoredTotalCount}", TulColors.Warning)
                    }
                }
            }
            val uncSubtitle = when {
                !state.gameInstalled || !state.backendReady ->
                    "Tắt hiệu ứng làm mờ nhân vật khi zoom camera gần (~25 MB)."
                !state.uncensoredSupported ->
                    "Chưa hỗ trợ gói Uncensored cho phiên bản game này."
                state.uncensoredOn ->
                    "Đang BẬT (${state.uncensoredOnCount}/${state.uncensoredTotalCount} file). Gạt tắt để khôi phục gốc."
                state.uncensoredPartial ->
                    "Bật dở dang (${state.uncensoredOnCount}/${state.uncensoredTotalCount}). Gạt để hoàn tất."
                else ->
                    "Mặc định TẮT — gạt công tắc để tải và cài gói Uncensored (~25 MB)."
            }
            SettingItemRow(
                icon = if (state.uncensoredOn) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                iconTint = if (state.uncensoredOn) TulColors.Success else MaterialTheme.colorScheme.primary,
                titleContent = uncTitleContent,
                subtitle = uncSubtitle,
                trailing = {
                    Switch(
                        checked = state.uncensoredOn,
                        enabled = state.uncensoredReady,
                        onCheckedChange = { onToggleUncensored() }
                    )
                }
            )
        }

        // 3. SYSTEM FPS & THERMAL UNLOCK (zero external resolution scaling)
        SectionCategoryHeader("Mở khóa FPS & Nhiệt độ")
        SettingGroupCard {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                if (!state.capsLoaded) {
                    Text(
                        text = "Bật Shizuku để nhận diện mở khóa 90/120Hz & giới hạn nhiệt độ (Thermal Unlock).",
                        fontSize = 12.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = if (state.activePerfTags.isEmpty())
                            "Trạng thái hệ thống: Mặc định (giữ nguyên độ phân giải gốc)"
                        else "Đang kích hoạt:",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (state.activePerfTags.isNotEmpty()) {
                        VSpacer(6.dp)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            state.activePerfTags.forEach { tag ->
                                val tagColor = if (tag.startsWith("WM")) TulColors.Warning else TulColors.Success
                                StatusTag(text = tag, color = tagColor)
                            }
                        }
                    }
                }
            }

            SettingDivider(startIndent = 16.dp)

            SettingItemRow(
                icon = Icons.Outlined.Speed,
                iconTint = MaterialTheme.colorScheme.primary,
                title = "Giới hạn / Mở khóa FPS",
                subtitle = "Android 15+ mở khóa giới hạn 60Hz mặc định lên tới 120 FPS (không hạ độ phân giải)",
                onClick = { showFpsSheet = true },
                trailing = {
                    Text(
                        text = PatchEngine.PERF_FPS_LABELS[state.perfFpsIdx],
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            )

            SettingDivider()

            val canThermal = (!state.capsLoaded || state.capsHasThermal) && !state.busy
            SettingItemRow(
                icon = Icons.Outlined.Thermostat,
                iconTint = if (state.perfThermalUnlock) TulColors.Warning else MaterialTheme.colorScheme.onSurfaceVariant,
                title = "Mở khóa nhiệt độ (Thermal Unlock)",
                subtitle = "Gỡ giới hạn giảm xung / tụt FPS khi nóng máy trên thiết bị hỗ trợ",
                trailing = {
                    Switch(
                        checked = state.perfThermalUnlock,
                        enabled = canThermal,
                        onCheckedChange = onToggleThermal
                    )
                }
            )

            SettingDivider(startIndent = 16.dp)

            val sysReady = state.backendReady && state.gameInstalled && !state.busy
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onResetSystemPerf,
                    enabled = sysReady,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Về mặc định", fontSize = 13.sp)
                }
                Button(
                    onClick = { onApplySystemPerf(state.perfFpsIdx, state.perfThermalUnlock) },
                    enabled = sysReady,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Áp dụng", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        VSpacer(12.dp)
    }

    // BottomSheet: FPS Selection
    if (showFpsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showFpsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Giới hạn / Mở khóa FPS",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                )
                PatchEngine.PERF_FPS_LABELS.forEachIndexed { idx, label ->
                    val selected = state.perfFpsIdx == idx
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                onSelectFps(idx)
                                showFpsSheet = false
                            }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = {
                                onSelectFps(idx)
                                showFpsSheet = false
                            }
                        )
                        HSpacer(8.dp)
                        Text(
                            text = label,
                            fontSize = 14.5.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (selected) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
