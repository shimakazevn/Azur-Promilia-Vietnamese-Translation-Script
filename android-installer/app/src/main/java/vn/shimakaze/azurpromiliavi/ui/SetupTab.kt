package vn.shimakaze.azurpromiliavi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vn.shimakaze.azurpromiliavi.PatchEngine
import vn.shimakaze.azurpromiliavi.PatchEngine.ShizukuStatus
import vn.shimakaze.azurpromiliavi.PatchEngine.UiSnapshot
import vn.shimakaze.azurpromiliavi.ui.theme.TulColors
import java.util.Locale

private data class GuideStep(val title: String, val detail: String)
private data class DeviceGuide(val tabTitle: String, val headline: String, val steps: List<GuideStep>)

private val DEVICE_GUIDES = listOf(
    DeviceGuide(
        tabTitle = "Không Root",
        headline = "Android 11+ (Pixel, Samsung OneUI, Nothing, ASUS...)",
        steps = listOf(
            GuideStep("Cài & mở Shizuku", "Tải Shizuku từ Google Play hoặc GitHub chính chủ."),
            GuideStep("Bật Tùy chọn nhà phát triển", "Cài đặt -> Giới thiệu điện thoại -> Chạm 7 lần vào Số bản dựng."),
            GuideStep("Ghép đôi Gỡ lỗi không dây", "Bật Gỡ lỗi không dây (Wireless Debugging) -> mở Shizuku -> Ghép đôi -> nhập mã 6 số -> Bắt đầu."),
            GuideStep("Cấp quyền cho App", "Quay lại mục Cấp quyền ở trên và chọn Cho phép mọi lúc.")
        )
    ),
    DeviceGuide(
        tabTitle = "Xiaomi / POCO",
        headline = "MIUI / HyperOS (Cần bật thêm 2 mục trong Tùy chọn nhà phát triển)",
        steps = listOf(
            GuideStep("Bật Gỡ lỗi USB (Cài đặt bảo mật)", "Vào Tùy chọn nhà phát triển -> bật Gỡ lỗi USB (Cài đặt bảo mật) để cho phép đọc/ghi Android/data."),
            GuideStep("Tắt giám sát quyền", "Nếu ROM chặn UserService, bật Tắt giám sát quyền (Disable permission monitoring)."),
            GuideStep("Tiết kiệm pin: Không hạn chế", "Cấp quyền chạy nền & chọn Không hạn chế pin cho ứng dụng Shizuku."),
            GuideStep("Cơ chế Shell dự phòng", "Tool tự chuyển sang Shizuku Shell sau 3 giây nếu HyperOS chặn binder UserService.")
        )
    ),
    DeviceGuide(
        tabTitle = "OPPO / Vivo",
        headline = "ColorOS / Realme UI / FuntouchOS / Infinix XOS",
        steps = listOf(
            GuideStep("Tắt theo dõi quyền (Quan trọng)", "Vào cuối Tùy chọn nhà phát triển -> bật Tắt theo dõi quyền (Disable permission monitoring)."),
            GuideStep("Ghép đôi qua Wi-Fi", "Mở Shizuku -> Gỡ lỗi không dây -> Nhập mã 6 số ở khung thông báo nổi."),
            GuideStep("Cố định tiến trình Shizuku", "Khóa ứng dụng Shizuku trong trình đa nhiệm hoặc đặt pin Không hạn chế."),
            GuideStep("Cài game bản gốc", "Mở Azur Promilia tải xong 100% tài nguyên lần đầu và đóng hẳn trước khi patch.")
        )
    ),
    DeviceGuide(
        tabTitle = "Đã Root",
        headline = "Magisk / KernelSU / APatch",
        steps = listOf(
            GuideStep("Khởi động qua Root", "Mở ứng dụng Shizuku -> chọn 'Khởi động cho thiết bị đã Root'."),
            GuideStep("Cấp quyền root", "Xác nhận hộp thoại cấp quyền Superuser cho Shizuku."),
            GuideStep("Sẵn sàng 1 chạm", "Quay lại tool bấm Cấp quyền để đọc/ghi trực tiếp vào dữ liệu game.")
        )
    ),
    DeviceGuide(
        tabTitle = "Update Game",
        headline = "Giữ nguyên chữ ký APK & Việt hóa Động khi game cập nhật",
        steps = listOf(
            GuideStep("An toàn chữ ký APK", "App chỉ patch dữ liệu ngôn ngữ trong Android/data, không sửa file APK nên không mất chữ ký gốc."),
            GuideStep("Chế độ Việt hóa Động", "Khi game vừa ra phiên bản mới và gói tĩnh chưa kịp phát hành, app sẽ tự đề xuất chế độ Việt hóa Động."),
            GuideStep("Bảo toàn CRC32 & Backup", "Chế độ Động giữ nguyên CRC32 nguyên bản của game và tự động sao lưu trước khi ghi.")
        )
    )
)

@Composable
fun SetupTab(
    state: UiSnapshot,
    onOpenShizuku: () -> Unit,
    onGrantShizuku: () -> Unit,
    onRefreshCheck: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedGuideIdx by remember { mutableIntStateOf(0) }

    val shizukuKpiValue: String
    val shizukuKpiSub: String
    val shizukuColor = when (state.shizukuStatus) {
        ShizukuStatus.READY_USER_SERVICE -> {
            shizukuKpiValue = "Sẵn sàng"
            shizukuKpiSub = "UserService UID 2000"
            TulColors.Success
        }
        ShizukuStatus.READY_SHELL -> {
            shizukuKpiValue = "Sẵn sàng"
            shizukuKpiSub = "Shell UID ${state.shizukuUid.ifBlank { "2000" }}"
            TulColors.Success
        }
        ShizukuStatus.NEED_PERMISSION -> {
            shizukuKpiValue = "Chờ cấp quyền"
            shizukuKpiSub = "Shizuku đang chạy"
            TulColors.Warning
        }
        ShizukuStatus.CONNECTING -> {
            shizukuKpiValue = "Đang kết nối"
            shizukuKpiSub = "Thử UserService / Shell"
            TulColors.Warning
        }
        ShizukuStatus.NOT_RUNNING -> {
            shizukuKpiValue = "Chưa bật"
            shizukuKpiSub = "Mở Shizuku để kích hoạt"
            TulColors.Warning
        }
        ShizukuStatus.NOT_INSTALLED -> {
            shizukuKpiValue = "Chưa cài"
            shizukuKpiSub = "Cần cài ứng dụng Shizuku"
            TulColors.Danger
        }
        ShizukuStatus.ERROR, null -> {
            shizukuKpiValue = "Lỗi kết nối"
            shizukuKpiSub = state.connectError.take(28).ifBlank { "Kiểm tra cài đặt ROM" }
            TulColors.Danger
        }
    }

    val gameKpiValue: String
    val gameKpiSub: String
    val gameKpiColor: androidx.compose.ui.graphics.Color
    val viFraction: Float
    when {
        !state.gameInstalled -> {
            gameKpiValue = "Chưa cài game"
            gameKpiSub = PatchEngine.GAME_PKG
            gameKpiColor = TulColors.Danger
            viFraction = 0f
        }
        !state.backendReady -> {
            gameKpiValue = "Đã cài JP"
            gameKpiSub = "Cần bật Shizuku để quét"
            gameKpiColor = TulColors.Warning
            viFraction = 0f
        }
        state.probeError.isNotBlank() -> {
            gameKpiValue = "Lỗi đọc dữ liệu"
            gameKpiSub = state.probeError.take(28)
            gameKpiColor = TulColors.Danger
            viFraction = 0f
        }
        !state.gameResExists -> {
            gameKpiValue = "Thiếu .res"
            gameKpiSub = "Mở game tải tài nguyên trước"
            gameKpiColor = TulColors.Warning
            viFraction = 0f
        }
        state.dynamicActive -> {
            gameKpiValue = "Việt hóa Động"
            gameKpiSub = "Ver ${state.dynResourceVer.ifBlank { state.detectedResVersion }} · ${state.dynTranslatedRows}/${state.dynTotalRows} chuỗi"
            gameKpiColor = TulColors.Success
            viFraction = if (state.dynTotalRows > 0) state.dynTranslatedRows.toFloat() / state.dynTotalRows.toFloat() else 1f
        }
        state.totalFiles > 0 && state.viCount == state.totalFiles -> {
            gameKpiValue = "Đã Việt hóa"
            val perfNote = if (state.perfCount > 0) " · Perf ON" else ""
            gameKpiSub = "${state.viCount}/${state.totalFiles} file · Backup ${state.backupCount}/${state.totalFiles}$perfNote"
            gameKpiColor = TulColors.Success
            viFraction = 1f
        }
        state.totalFiles > 0 && state.origCount == state.totalFiles -> {
            gameKpiValue = "Bản gốc JP"
            gameKpiSub = "Ver ${state.detectedResVersion.ifBlank { "?" }} · Sẵn sàng patch"
            gameKpiColor = MaterialTheme.colorScheme.primary
            viFraction = 0f
        }
        state.mismatchCount > 0 && state.viCount == 0 -> {
            gameKpiValue = "Lệch gốc (${state.mismatchCount}/${state.totalFiles})"
            gameKpiSub = "Backup ${state.backupCount}/${state.totalFiles} · Chạm Patch để sửa/cài"
            gameKpiColor = TulColors.Warning
            viFraction = 0f
        }
        else -> {
            gameKpiValue = "Một phần (${state.viCount}/${state.totalFiles})"
            val mmNote = if (state.mismatchCount > 0) " · ${state.mismatchCount} lệch gốc" else ""
            gameKpiSub = "Backup ${state.backupCount}/${state.totalFiles}$mmNote"
            gameKpiColor = TulColors.Warning
            viFraction = if (state.totalFiles > 0) state.viCount.toFloat() / state.totalFiles.toFloat() else 0f
        }
    }

    val canGrantOrRetry = state.shizukuStatus == ShizukuStatus.NEED_PERMISSION || state.shizukuStatus == ShizukuStatus.ERROR
    val grantLabel = when (state.shizukuStatus) {
        ShizukuStatus.READY_USER_SERVICE, ShizukuStatus.READY_SHELL -> "Đã cấp"
        ShizukuStatus.ERROR -> "Thử lại"
        ShizukuStatus.CONNECTING -> "Đang nối..."
        else -> "Cấp quyền"
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. 2-column KPI status grid
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetricKpiCard(
                title = "Dịch vụ Shizuku",
                value = shizukuKpiValue,
                subtitle = shizukuKpiSub,
                valueColor = shizukuColor,
                visual = KpiVisual.Distribution(if (state.backendReady) 1f else 0.15f, shizukuColor),
                modifier = Modifier.weight(1f)
            )
            MetricKpiCard(
                title = "Trạng thái Game",
                value = gameKpiValue,
                subtitle = gameKpiSub,
                valueColor = gameKpiColor,
                visual = KpiVisual.Distribution(viFraction, gameKpiColor),
                modifier = Modifier.weight(1f)
            )
        }

        // 2. Quyền & Kết nối hệ thống
        SectionCategoryHeader("Kết nối & Hệ thống")
        SettingGroupCard {
            val shizukuDesc = when (state.shizukuStatus) {
                ShizukuStatus.NOT_INSTALLED -> "Chưa cài đặt ứng dụng Shizuku trên máy."
                ShizukuStatus.NOT_RUNNING -> "Shizuku đã cài nhưng chưa bật. Hãy mở Shizuku để kích hoạt."
                ShizukuStatus.NEED_PERMISSION -> "Shizuku đã chạy. Cần bấm Cấp quyền cho ứng dụng."
                ShizukuStatus.READY_USER_SERVICE -> "Đang hoạt động qua Shizuku UserService (UID 2000)."
                ShizukuStatus.READY_SHELL -> "Đang hoạt động qua Shell trực tiếp (UID ${state.shizukuUid})."
                ShizukuStatus.CONNECTING -> "Đang kết nối tới dịch vụ Shizuku..."
                ShizukuStatus.ERROR -> "Lỗi kết nối: ${state.connectError}"
            }
            SettingItemRow(
                icon = Icons.Outlined.AdminPanelSettings,
                iconTint = shizukuColor,
                title = "Quyền hệ thống (Shizuku)",
                subtitle = shizukuDesc,
                trailing = {
                    if (canGrantOrRetry) {
                        Button(
                            onClick = onGrantShizuku,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(grantLabel, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        StatusTag(text = grantLabel, color = shizukuColor)
                    }
                }
            )

            SettingDivider()

            SettingItemRow(
                icon = Icons.AutoMirrored.Outlined.OpenInNew,
                iconTint = MaterialTheme.colorScheme.primary,
                title = if (state.shizukuStatus == ShizukuStatus.NOT_INSTALLED) "Tải ứng dụng Shizuku" else "Mở ứng dụng Shizuku",
                subtitle = if (state.shizukuStatus == ShizukuStatus.NOT_INSTALLED)
                    "Mở Google Play hoặc GitHub để tải Shizuku"
                else "Kiểm tra trạng thái dịch vụ hoặc ghép đôi Gỡ lỗi không dây",
                onClick = onOpenShizuku,
                trailing = {
                    Text("›", fontSize = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            )

            SettingDivider()

            val gitSub = when {
                state.remoteFailed -> "Không kết nối được GitHub (vẫn có thể cài bằng file .ZIP offline)."
                !state.remoteLoaded -> "Đang kiểm tra thông tin bản mới từ GitHub..."
                else -> {
                    val sizeMb = state.remoteZipSize / (1024.0 * 1024.0)
                    val syncTag = if (!state.hasNewApk && !state.hasNewPatch && state.totalFiles > 0 && state.viCount == state.totalFiles)
                        " · Đã đồng bộ" else ""
                    String.format(
                        Locale.ROOT,
                        "Bản %s (Mobile res %s · %.1f MB)%s",
                        state.remotePatchVer, state.remoteResVer, sizeMb, syncTag
                    )
                }
            }
            SettingItemRow(
                icon = if (state.remoteFailed) Icons.Outlined.CloudOff else Icons.Outlined.CloudDone,
                iconTint = if (state.remoteFailed) TulColors.Warning else MaterialTheme.colorScheme.primary,
                title = "Kho lưu trữ GitHub",
                subtitle = gitSub,
                trailing = {
                    IconButton(onClick = onRefreshCheck) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Làm mới",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            )

            if (state.gameInstalled) {
                SettingDivider()
                SettingItemRow(
                    icon = Icons.Outlined.SportsEsports,
                    iconTint = gameKpiColor,
                    title = "Azur Promilia JP",
                    subtitle = buildString {
                        append("Resource: ${state.detectedResVersion.ifBlank { "?" }}")
                        if (state.supportedResVersion.isNotBlank()) append(" · Gói dịch: ${state.supportedResVersion}")
                        if (state.installedPatchVer.isNotBlank()) append(" · Đang cài: ${state.installedPatchVer}")
                    }
                )
            }
        }

        // 3. Hướng dẫn cài đặt theo từng dòng máy
        SectionCategoryHeader("Hướng dẫn theo dòng máy")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DEVICE_GUIDES.forEachIndexed { idx, g ->
                val selected = selectedGuideIdx == idx
                FilterChip(
                    selected = selected,
                    onClick = { selectedGuideIdx = idx },
                    label = { Text(g.tabTitle, fontSize = 12.5.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                )
            }
        }

        val currentGuide = DEVICE_GUIDES[selectedGuideIdx]
        SectionCard {
            Text(
                text = currentGuide.headline,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            VSpacer(12.dp)
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                currentGuide.steps.forEachIndexed { i, step ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = (i + 1).toString(),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        HSpacer(12.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = step.title,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            VSpacer(2.dp)
                            Text(
                                text = step.detail,
                                fontSize = 12.5.sp,
                                lineHeight = 17.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        VSpacer(12.dp)
    }
}
