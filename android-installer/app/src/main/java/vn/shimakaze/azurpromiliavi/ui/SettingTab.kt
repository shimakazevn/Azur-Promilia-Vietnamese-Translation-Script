package vn.shimakaze.azurpromiliavi.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vn.shimakaze.azurpromiliavi.PatchEngine.UiSnapshot
import vn.shimakaze.azurpromiliavi.ui.theme.ThemeAccent
import vn.shimakaze.azurpromiliavi.ui.theme.ThemeMode
import vn.shimakaze.azurpromiliavi.ui.theme.TulColors
import java.util.Locale

@Composable
fun SettingTab(
    state: UiSnapshot,
    themeMode: ThemeMode,
    amoledMode: Boolean,
    dynamicColor: Boolean,
    themeAccent: ThemeAccent,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onToggleAmoled: (Boolean) -> Unit,
    onToggleDynamicColor: (Boolean) -> Unit,
    onSelectAccent: (ThemeAccent) -> Unit,
    onClearCache: () -> Unit,
    onCheckUpdates: () -> Unit,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val systemDark = isSystemInDarkTheme()
    val isDarkEffective = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. GIAO DIEN & CHU DE (Modeled 1:1 after TuLinh SettingsTab)
        SectionCategoryHeader("Giao diện & Chủ đề")
        SettingGroupCard {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "Chế độ giao diện",
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                VSpacer(10.dp)
                ThemeSegmentedControl(
                    selectedMode = themeMode,
                    onSelectMode = onSelectThemeMode
                )
            }

            SettingDivider(startIndent = 16.dp)

            SettingItemRow(
                icon = Icons.Outlined.DarkMode,
                iconTint = if (isDarkEffective) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                title = "Nền đen OLED (AMOLED)",
                subtitle = if (isDarkEffective)
                    "Nền đen thuần tiết kiệm pin cho màn hình OLED"
                else "Chỉ khả dụng khi bật Chế độ Tối",
                trailing = {
                    Switch(
                        checked = amoledMode && isDarkEffective,
                        enabled = isDarkEffective,
                        onCheckedChange = onToggleAmoled
                    )
                }
            )

            SettingDivider()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                SettingItemRow(
                    icon = Icons.Outlined.Palette,
                    iconTint = MaterialTheme.colorScheme.primary,
                    title = "Màu theo hình nền (Dynamic Color)",
                    subtitle = "Đồng bộ bảng màu Material You từ hệ thống Android 12+",
                    trailing = {
                        Switch(
                            checked = dynamicColor,
                            onCheckedChange = onToggleDynamicColor
                        )
                    }
                )
                if (!dynamicColor) {
                    SettingDivider()
                }
            }

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !dynamicColor) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Bảng màu nhấn",
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = themeAccent.title,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    VSpacer(12.dp)
                    AccentColorSwatches(
                        selectedAccent = themeAccent,
                        onSelectAccent = onSelectAccent
                    )
                }
            }
        }

        // 2. BO NHO & CAP NHAT
        SectionCategoryHeader("Bộ nhớ & Cập nhật")
        SettingGroupCard {
            val cacheMb = state.cacheSizeBytes / (1024.0 * 1024.0)
            val cacheStr = String.format(Locale.US, "%.1f MB", cacheMb)

            SettingItemRow(
                icon = Icons.Outlined.CleaningServices,
                iconTint = MaterialTheme.colorScheme.primary,
                title = "Xóa Cache ứng dụng",
                subtitle = "Dọn file ZIP & từ điển tải tạm ($cacheStr). Giữ nguyên bản sao lưu game.",
                trailing = {
                    TextButton(
                        onClick = onClearCache,
                        enabled = !state.busy
                    ) {
                        Text(
                            text = if (state.cacheSizeBytes == 0L) "Trống" else "Dọn dẹp",
                            color = if (state.cacheSizeBytes == 0L) TulColors.Success else MaterialTheme.colorScheme.primary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            )

            SettingDivider()

            val updateSub = when {
                state.hasNewApk -> "Có bản App mới ${state.remoteApkVer} trên GitHub"
                state.hasNewPatch -> "Có bản Việt Hóa mới ${state.remotePatchVer} trên GitHub"
                state.remoteLoaded -> "GitHub: ${state.remotePatchVer} · Đã kiểm tra đồng bộ"
                state.remoteFailed -> "Chưa kết nối được GitHub"
                else -> "Kiểm tra bản dịch và APK mới nhất từ GitHub"
            }
            SettingItemRow(
                icon = Icons.Outlined.SystemUpdate,
                iconTint = if (state.hasNewApk || state.hasNewPatch) TulColors.Success else MaterialTheme.colorScheme.primary,
                title = "Kiểm tra cập nhật GitHub",
                subtitle = updateSub,
                trailing = {
                    TextButton(
                        onClick = onCheckUpdates,
                        enabled = !state.busy
                    ) {
                        Text("Kiểm tra", color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
                    }
                }
            )

            SettingDivider()

            SettingItemRow(
                icon = Icons.Outlined.Info,
                iconTint = MaterialTheme.colorScheme.primary,
                title = "Phiên bản ứng dụng",
                subtitle = "Azur Promilia Việt Hóa Mobile ${state.appVersionName} (Build ${state.appVersionCode})"
            )
        }

        // 3. ABOUT — SEIKOWO TEAM
        SectionCategoryHeader("About — Seikowo Team")
        SettingGroupCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppBrandLogo(size = 48.dp)
                HSpacer(14.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Seikowo Team",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Dự án Việt hóa Azur Promilia (PC & Android) · Cảm ơn bạn đã đồng hành cùng nhóm.",
                        fontSize = 12.5.sp,
                        lineHeight = 16.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            SettingDivider(startIndent = 16.dp)

            SettingItemRow(
                icon = Icons.Outlined.Language,
                iconTint = MaterialTheme.colorScheme.primary,
                title = "Trang chủ",
                subtitle = "seikowoteam.blogspot.com",
                onClick = { onOpenUrl("https://seikowoteam.blogspot.com/") },
                trailing = {
                    Text("›", fontSize = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            )

            SettingDivider()

            SettingItemRow(
                icon = Icons.Outlined.FavoriteBorder,
                iconTint = Color(0xFFFF375F),
                title = "Ủng hộ chúng tôi",
                subtitle = "seikowoteam.blogspot.com/p/ung-ho-chung-toi.html",
                onClick = { onOpenUrl("https://seikowoteam.blogspot.com/p/ung-ho-chung-toi.html") },
                trailing = {
                    Text("›", fontSize = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            )

            SettingDivider()

            SettingItemRow(
                icon = Icons.Outlined.Public,
                iconTint = Color(0xFF0A84FF),
                title = "Fanpage Facebook",
                subtitle = "facebook.com/Seikowo.team",
                onClick = { onOpenUrl("https://www.facebook.com/Seikowo.team") },
                trailing = {
                    Text("›", fontSize = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            )

            SettingDivider()

            SettingItemRow(
                icon = Icons.Outlined.Forum,
                iconTint = Color(0xFFBF5AF2),
                title = "Discord Cộng đồng",
                subtitle = "discord.gg/uDK97hAbYE",
                onClick = { onOpenUrl("https://discord.gg/uDK97hAbYE") },
                trailing = {
                    Text("›", fontSize = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            )

            SettingDivider()

            SettingItemRow(
                icon = Icons.Outlined.ChatBubbleOutline,
                iconTint = Color(0xFF0084FF),
                title = "Báo lỗi / Nhắn tin hỗ trợ",
                subtitle = "m.me/104012065482041 · Nhắn tin ngay nếu thấy có lỗi",
                onClick = { onOpenUrl("https://m.me/104012065482041") },
                trailing = {
                    Text("›", fontSize = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            )
        }

        VSpacer(16.dp)
    }
}
