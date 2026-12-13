package com.arista.vpn.ui.tv.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun Modifier.tvListRowDecoration(focused: Boolean, moving: Boolean): Modifier {
    if (!focused && !moving) return this
    val shape = RoundedCornerShape(12.dp)
    val colors = MaterialTheme.colorScheme
    return if (moving) shadow(12.dp, shape).background(colors.secondaryContainer, shape).border(4.dp, colors.secondary, shape)
    else background(colors.primaryContainer, shape).border(2.dp, colors.primary, shape)
}

@Composable
internal fun TvListRowSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier.heightIn(min = 48.dp).dpadFocusOutline(cornerRadius = 24.dp)
            .onFocusChanged { focused = it.isFocused }
            .semantics(mergeDescendants = true) { contentDescription = label }
            .toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Switch(checked, onCheckedChange = null, modifier = compactSwitch.clearAndSetSemantics {})
        if (focused) Text(label, Modifier.padding(start = 8.dp).clearAndSetSemantics {}, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

// Reserve only the visible track's width so the focused pill has even padding.
private val compactSwitch = Modifier.layout { measurable, constraints ->
    val track = measurable.measure(Constraints())
    val scale = 0.65f
    val width = constraints.constrainWidth((track.width * scale).roundToInt())
    val height = constraints.constrainHeight((track.height * scale).roundToInt())
    layout(width, height) {
        track.placeRelativeWithLayer((width - track.width) / 2, (height - track.height) / 2) {
            scaleX = scale
            scaleY = scale
        }
    }
}

/** Prefer the following row, or the preceding row if the last was removed. */
internal fun focusAfterRemoval(keys: List<String>, removed: String): String? {
    val index = keys.indexOf(removed)
    return if (index < 0) null else keys.getOrNull(index + 1) ?: keys.getOrNull(index - 1)
}
