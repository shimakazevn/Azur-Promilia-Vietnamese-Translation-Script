package vn.shimakaze.azurpromiliavi.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vn.shimakaze.azurpromiliavi.ui.theme.TulColors

@Composable
fun LogTab(
    logLines: List<String>,
    onCopyLog: () -> Unit,
    onClearLog: () -> Unit,
    onReportBug: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }
    var onlyWarningsOrErrors by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val hasErrors = remember(logLines) {
        logLines.any { it.contains("[Lỗi]") || it.contains("[Cảnh báo]") }
    }

    val filtered = remember(logLines, searchQuery, onlyWarningsOrErrors) {
        val q = searchQuery.trim().lowercase()
        logLines.filter { line ->
            val matchFilter = !onlyWarningsOrErrors ||
                line.contains("[Lỗi]") || line.contains("[Cảnh báo]") || line.contains("lỗi", ignoreCase = true)
            val matchQuery = q.isEmpty() || line.lowercase().contains(q)
            matchFilter && matchQuery
        }
    }

    LaunchedEffect(filtered.size) {
        if (filtered.isNotEmpty() && searchQuery.isEmpty() && !onlyWarningsOrErrors) {
            listState.animateScrollToItem(filtered.size - 1)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Nhật ký xử lý",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                StatusTag(
                    text = "${filtered.size} dòng",
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCopyLog, enabled = logLines.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = "Copy Log",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onClearLog, enabled = logLines.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteSweep,
                        contentDescription = "Xóa Log",
                        tint = TulColors.Danger,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CompactSearchField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = "Tìm trong nhật ký...",
                modifier = Modifier.weight(1f)
            )
            FilterChip(
                selected = onlyWarningsOrErrors,
                onClick = { onlyWarningsOrErrors = !onlyWarningsOrErrors },
                label = { Text("Lỗi / Cảnh báo", fontSize = 12.sp) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = TulColors.DangerSoft,
                    selectedLabelColor = TulColors.Danger
                )
            )
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            if (filtered.isEmpty()) {
                CenterMessage(
                    text = if (logLines.isEmpty()) "Nhật ký trống" else "Không có dòng khớp bộ lọc",
                    subtitle = if (logLines.isEmpty())
                        "Các sự kiện Shizuku, tải gói và patch sẽ hiển thị theo thời gian thực."
                    else "Thử xóa bộ lọc để xem toàn bộ nhật ký.",
                    icon = Icons.Outlined.Terminal
                )
            } else {
                SelectionContainer {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        items(filtered) { line ->
                            val lineColor = when {
                                line.contains("[Lỗi]") -> TulColors.Danger
                                line.contains("[Cảnh báo]") -> TulColors.Warning
                                line.contains("[OK]") -> TulColors.Success
                                else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f)
                            }
                            Text(
                                text = line,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                                color = lineColor
                            )
                        }
                    }
                }
            }
        }

        val supportAccent = if (hasErrors) TulColors.Danger else Color(0xFF0084FF)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onReportBug),
            shape = RoundedCornerShape(14.dp),
            color = if (hasErrors) TulColors.DangerSoft else MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(
                0.7.dp,
                if (hasErrors) TulColors.Danger.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outlineVariant
            )
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.ChatBubbleOutline,
                    contentDescription = null,
                    tint = supportAccent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (hasErrors) "Thấy có lỗi? Nhắn tin ngay" else "Báo lỗi / Nhắn tin hỗ trợ",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "m.me/104012065482041 · Tự động chép log & mở Messenger",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                StatusTag(
                    text = if (hasErrors) "Nhắn ngay" else "Messenger",
                    color = supportAccent
                )
            }
        }
    }
}
