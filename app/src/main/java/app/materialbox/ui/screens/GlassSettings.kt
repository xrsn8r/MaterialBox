package app.materialbox.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private val groups = listOf(
    listOf(SettingsCategory.ACCOUNTS to Color(0xFF3E82F7), SettingsCategory.ADDONS to Color(0xFF8E5BE8)),
    listOf(SettingsCategory.APPEARANCE to Color(0xFF32ADE6), SettingsCategory.HOME to Color(0xFFF28C28), SettingsCategory.SUGGESTIONS to Color(0xFFD9489B)),
    listOf(SettingsCategory.PLAYBACK to Color(0xFFE5484D), SettingsCategory.SUBTITLES to Color(0xFF2FA866)),
    listOf(SettingsCategory.ADVANCED to Color(0xFF77777D), SettingsCategory.ABOUT to Color(0xFF5E6AD2)),
)

/** Settings in the Liquid glass style: a few rounded groups, each line with its own small coloured icon. */
@Composable
internal fun GlassCategories(now: Map<SettingsCategory, String>, onOpen: (SettingsCategory) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
    groups.forEach { group ->
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            group.forEachIndexed { i, (cat, colour) ->
                if (i > 0) HorizontalDivider(Modifier.padding(start = 62.dp, end = 16.dp), 0.6.dp, MaterialTheme.colorScheme.outlineVariant)
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(cat) }.heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(32.dp).background(colour, RoundedCornerShape(9.dp)), Alignment.Center) { Icon(cat.icon, null, Modifier.size(20.dp), tint = Color.White) }
                    Column(Modifier.weight(1f)) {
                        Text(cat.title, style = MaterialTheme.typography.titleMedium)
                        Text(now[cat] ?: cat.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
                }
            }
        }
    }
}
