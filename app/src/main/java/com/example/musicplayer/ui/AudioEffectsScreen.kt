package com.example.musicplayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.musicplayer.playback.effects.AudioEffectPreset
import com.example.musicplayer.playback.effects.AudioEffectPresets
import com.example.musicplayer.settings.AudioEffectSettings

@Composable
internal fun AudioEffectsButton(activePreset: AudioEffectPreset?, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    FilledTonalButton(
        onClick = onClick,
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = if (activePreset == null) colors.surfaceContainerHigh else colors.secondaryContainer,
            contentColor = if (activePreset == null) colors.onSurfaceVariant else colors.onSecondaryContainer
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Glyph("equalizer", androidx.compose.material3.LocalContentColor.current, Modifier.size(16.dp))
            Text(
                activePreset?.let { "音效 · ${it.name}" } ?: "音效",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun AudioEffectsScreen(
    settings: AudioEffectSettings,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onSelect: (AudioEffectPreset) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().padding(contentPadding), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 600.dp).fillMaxSize().padding(horizontal = 20.dp).padding(top = 4.dp)) {
            ScreenHeader("音效", leading = { GlyphButton("back", "返回播放器", onClick = onBack) })
            Surface(
                Modifier.fillMaxWidth().padding(bottom = 12.dp),
                shape = RoundedCornerShape(16.dp),
                color = colors.surfaceContainer
            ) {
                Row(
                    Modifier.fillMaxWidth()
                        .toggleable(value = settings.enabled, role = Role.Switch, onValueChange = onEnabledChange)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("启用音效", Modifier.weight(1f), fontWeight = FontWeight.Medium)
                    Switch(checked = settings.enabled, onCheckedChange = null)
                }
            }
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f).selectableGroup(),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(AudioEffectPresets.all, key = { it.id }) { preset ->
                    val selected = settings.activePreset === preset
                    ListItem(
                        modifier = Modifier.selectable(selected, role = Role.RadioButton) { onSelect(preset) },
                        headlineContent = { Text(preset.name, fontWeight = FontWeight.Medium) },
                        supportingContent = { Text(preset.description, color = colors.onSurfaceVariant) },
                        trailingContent = { RadioButton(selected = selected, onClick = null) },
                        colors = ListItemDefaults.colors(
                            containerColor = if (selected) colors.secondaryContainer else colors.background
                        )
                    )
                    if (preset !== AudioEffectPresets.all.last()) {
                        HorizontalDivider(color = colors.outlineVariant)
                    }
                }
            }
        }
    }
}
