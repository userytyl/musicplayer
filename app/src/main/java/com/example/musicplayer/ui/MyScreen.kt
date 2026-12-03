package com.example.musicplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.musicplayer.metadata.MetadataGap
import com.example.musicplayer.metadata.MetadataGapSummary
import com.example.musicplayer.settings.Appearance
import com.example.musicplayer.settings.PlayerSettings

@Composable
internal fun MyScreen(
    settings: PlayerSettings,
    songs: Int,
    playlists: Int,
    favorites: Int,
    batchStatus: String?,
    fillingImports: Boolean,
    missingMetadata: Result<MetadataGapSummary>?,
    modifier: Modifier,
    onSettings: (PlayerSettings) -> Unit,
    onFavorites: () -> Unit,
    onImport: () -> Unit,
    onFill: () -> Unit
) {
    var selectTheme by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val metadataSummary = missingMetadata?.getOrNull()
    val gaps = metadataSummary?.gaps.orEmpty()
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(17.dp)
    ) {
        item { Text("我的", fontSize = 32.sp, fontWeight = FontWeight.Bold) }
        item {
            Surface(shape = RoundedCornerShape(28.dp)) {
                Column(
                    Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF0C362B), Color(0xFF20664D))))
                        .padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(11.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(48.dp).background(Color(0xFFBDF4D8), CircleShape), contentAlignment = Alignment.Center) {
                            Glyph("music", Color(0xFF19543D), Modifier.size(24.dp))
                        }
                        Text("我的音乐", color = Color(0xFFF0FFF6), fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    }
                    HorizontalDivider(color = Color(0xFF4D826D))
                    Row(Modifier.fillMaxWidth()) {
                        ProfileStat(songs, "已导入", Modifier.weight(1f), onImport)
                        ProfileStat(playlists, "歌单", Modifier.weight(1f))
                        ProfileStat(favorites, "我喜欢", Modifier.weight(1f), onFavorites)
                    }
                }
            }
        }
        item {
            SettingsSection("个性化") {
                SettingsRow("外观主题", settings.appearance.label, onClick = { selectTheme = true })
            }
        }
        item {
            SettingsSection("歌词与封面") {
                SettingsRow("自动补齐歌词", "导入后或播放时查找缺失的歌词") {
                    Switch(settings.autoLyrics, { onSettings(settings.copy(autoLyrics = it)) })
                }
                SettingsDivider()
                SettingsRow("自动补齐封面", "导入后或播放时为缺失封面选一张") {
                    Switch(settings.autoArtwork, { onSettings(settings.copy(autoArtwork = it)) })
                }
                SettingsDivider()
                SettingsRow(
                    "批量补齐",
                    batchStatus ?: when {
                        fillingImports -> "正在自动补齐导入的歌曲…"
                        songs > 0 -> "在线查找已导入歌曲缺少的歌词和封面"
                        else -> "导入歌曲后可批量查找"
                    },
                    onClick = onFill.takeIf { batchStatus == null && songs > 0 }
                ) {
                    if (batchStatus != null || fillingImports) CircularProgressIndicator(Modifier.size(19.dp), strokeWidth = 2.dp)
                    else if (songs > 0) Glyph("forward", colors.onSurfaceVariant, Modifier.size(18.dp))
                }
            }
        }
        item {
            SettingsSection("曲库管理") {
                SettingsRow("导入歌曲", "将音频复制到应用私有存储", onClick = onImport)
            }
        }
        item(key = "metadata-gaps") {
            Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("待补齐", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                val summary = when {
                    songs == 0 -> "导入歌曲后显示缺失的封面和歌词"
                    missingMetadata == null -> "正在检查已导入歌曲…"
                    metadataSummary == null -> "暂时无法检查封面和歌词"
                    gaps.isEmpty() -> "已导入歌曲的封面和歌词都已齐全"
                    else -> "缺封面 ${metadataSummary.missingArtwork} 首 · 缺歌词 ${metadataSummary.missingLyrics} 首"
                }
                Text(summary, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        items(gaps, key = { "metadata-gap:${it.track.id}" }) { gap ->
            MissingMetadataRow(gap)
        }
    }
    if (selectTheme) {
        AlertDialog(
            onDismissRequest = { selectTheme = false },
            title = { Text("外观主题") },
            text = {
                Column {
                    Appearance.entries.forEach { mode ->
                        val choose = {
                            onSettings(settings.copy(appearance = mode))
                            selectTheme = false
                        }
                        Row(
                            Modifier.fillMaxWidth().clickable(role = Role.RadioButton, onClick = choose).heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(mode == settings.appearance, null)
                            Text(mode.label, Modifier.padding(start = 12.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { selectTheme = false }) { Text("取消") } }
        )
    }
}

@Composable
private fun MissingMetadataRow(gap: MetadataGap) {
    val colors = MaterialTheme.colorScheme
    val detail = when {
        gap.artwork && gap.lyrics -> "缺封面 · 缺歌词"
        gap.artwork -> "缺封面"
        else -> "缺歌词"
    }
    Surface(shape = RoundedCornerShape(16.dp), color = colors.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(gap.track.title, style = MaterialTheme.typography.titleSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(gap.track.artist, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(detail, style = MaterialTheme.typography.labelMedium, color = colors.primary)
        }
    }
}

@Composable
private fun ProfileStat(number: Int, label: String, modifier: Modifier, onClick: (() -> Unit)? = null) {
    val action = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)
    Column(
        modifier.then(action).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(number.toString(), color = Color(0xFFF5FFF9), fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
        Text(label, color = Color(0xFFC0E6D2), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(title, Modifier.padding(start = 4.dp), fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
        Surface(shape = RoundedCornerShape(19.dp), color = MaterialTheme.colorScheme.surface) {
            Column(content = content)
        }
    }
}

@Composable
private fun SettingsDivider() =
    HorizontalDivider(Modifier.padding(horizontal = 15.dp), color = MaterialTheme.colorScheme.outlineVariant)

@Composable
private fun SettingsRow(
    title: String, subtitle: String, onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    val action = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)
    Row(
        Modifier.fillMaxWidth().then(action).padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (trailing != null) trailing()
        else if (onClick != null) Glyph("forward", MaterialTheme.colorScheme.onSurfaceVariant, Modifier.size(18.dp))
    }
}

@Composable
internal fun ImportDialog(onDismiss: () -> Unit, onFiles: () -> Unit, onFolder: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导入音乐") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                SettingsRow("选择歌曲", "从下载目录或其他位置多选并复制音频", onClick = onFiles)
                SettingsDivider()
                SettingsRow("选择音乐文件夹", "复制音频并识别同目录的 LRC 和封面", onClick = onFolder)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
