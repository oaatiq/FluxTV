package com.fluxtv.app.ui.easymode

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fluxtv.app.ui.components.InTextDirection
import com.fluxtv.app.ui.components.TagBadge
import com.fluxtv.app.ui.theme.FluxAccent
import com.fluxtv.app.ui.theme.FluxMuted
import com.fluxtv.app.ui.theme.FluxOnSurface
import com.fluxtv.app.ui.theme.FluxSurface
import com.fluxtv.app.ui.theme.FluxSurfaceVariant

// The category switcher and the rows of the list of categories, by touch: the live channels' list
// and the films' and series' pages share them, so that choosing a category looks and works the same.

/**
 * The category browsed ([name], with its [badge] and [count]), between the arrows to the one before
 * and the one after it in the list of all of them: a card of its own, apart from the picture's
 * Previous and Next, which change the channel. An arrow with no category on its side is greyed out:
 * the ends do not wrap around. Tapping the name opens the list of categories ([onChoose]). [modifier]:
 * the room around it, which is the caller's.
 */
@Composable
internal fun TouchCategorySwitcher(
    name: String,
    badge: String?,
    count: Int?,
    previous: String?,
    next: String?,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onChoose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(FluxSurface)
            .border(1.dp, FluxSurfaceVariant, shape)
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CategoryArrow(Icons.AutoMirrored.Filled.KeyboardArrowLeft, previous?.let { "Previous category: $it" } ?: "Previous category", previous != null, onPrevious)
        Column(
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(10.dp))
                .clickable(role = Role.Button, onClick = onChoose)
                .semantics { contentDescription = "Choose category: $name" }
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    "CATEGORY",
                    style = TextStyle(color = FluxMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                )
                Glyph(Icons.Filled.KeyboardArrowDown, FluxMuted, 16.dp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (badge != null) {
                    TagBadge(badge, fontSize = TouchSize.chipBadge)
                    Spacer(Modifier.width(6.dp))
                }
                BasicText(
                    name,
                    modifier = Modifier.weight(1f, fill = false),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = FluxOnSurface, fontSize = TouchSize.chipText, fontWeight = FontWeight.Bold)
                )
                if (count != null) {
                    Spacer(Modifier.width(6.dp))
                    BasicText(count.toString(), style = TextStyle(color = FluxMuted, fontSize = TouchSize.chipCount))
                }
            }
        }
        CategoryArrow(Icons.AutoMirrored.Filled.KeyboardArrowRight, next?.let { "Next category: $it" } ?: "Next category", next != null, onNext)
    }
}

/** An arrow of [TouchCategorySwitcher]: faint, and not to be pressed, at either end of the categories. */
@Composable
private fun CategoryArrow(icon: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.35f }
            .clip(RoundedCornerShape(12.dp))
            .background(FluxSurfaceVariant)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) { Glyph(icon, FluxAccent, 28.dp) }
}

/**
 * A category in the list of them: its [name], with its [badge], and how many it holds, when that is
 * known ([count]); the one browsed is ticked.
 */
@Composable
internal fun TouchCategoryRow(name: String, badge: String?, count: Int?, isCurrent: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = TouchSize.row)
            .clip(RoundedCornerShape(10.dp))
            .background(if (isCurrent) FluxSurfaceVariant else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = TouchSize.rowPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(32.dp), contentAlignment = Alignment.CenterStart) {
            if (isCurrent) Glyph(Icons.Filled.Check, FluxAccent, 22.dp)
        }
        if (badge != null) {
            TagBadge(badge, fontSize = TouchSize.rowBadge)
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.weight(1f)) {
            InTextDirection(name) {
                BasicText(
                    name,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        color = FluxOnSurface,
                        fontSize = TouchSize.rowName,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal
                    )
                )
            }
            if (isCurrent) {
                BasicText("Currently browsing", style = TextStyle(color = FluxAccent, fontSize = 14.sp))
            }
        }
        Spacer(Modifier.width(8.dp))
        if (count != null) {
            BasicText(count.toString(), style = TextStyle(color = FluxMuted, fontSize = TouchSize.chipCount))
        }
        Glyph(Icons.AutoMirrored.Filled.KeyboardArrowRight, FluxMuted, 24.dp)
    }
}

@Composable
private fun Glyph(icon: ImageVector, tint: Color, size: Dp) {
    Image(icon, contentDescription = null, modifier = Modifier.size(size), colorFilter = ColorFilter.tint(tint))
}
