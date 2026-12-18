package com.v2ray.ang.ui.tv.updates

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.dto.CheckUpdateResult
import com.v2ray.ang.ui.tv.compose.TvDialogButton
import com.v2ray.ang.ui.tv.compose.dpadFocusOutline
import com.v2ray.ang.ui.tv.compose.dpadLogicalHorizontalNavigation
import com.v2ray.ang.ui.tv.compose.dpadOrderedFocusNavigation
import com.v2ray.ang.ui.tv.compose.dpadVerticalFocusNavigation
import com.v2ray.ang.ui.tv.compose.requestFocusWhenReady
import kotlinx.coroutines.launch

@Composable
internal fun TvReleaseNotesDialog(result: CheckUpdateResult, onDismiss: () -> Unit, onDownload: () -> Unit) {
    val notes = remember { FocusRequester() }
    val cancel = remember { FocusRequester() }
    val download = remember { FocusRequester() }
    val actions = remember { listOf(cancel, download) }
    val scroll = rememberScrollState()
    val scrollScope = rememberCoroutineScope()
    val step = with(LocalDensity.current) { 56.dp.toPx() }
    val text = result.releaseNotes?.takeIf(String::isNotBlank)
    val canFocusNotes = text != null && (scroll.canScrollBackward || scroll.canScrollForward)

    @Composable
    fun Modifier.actionNavigation(requester: FocusRequester) = dpadOrderedFocusNavigation(requester, actions)
        .dpadVerticalFocusNavigation(
            onMoveUp = { !canFocusNotes || notes.requestFocus() },
            onMoveDown = { true }
        )

    LaunchedEffect(cancel) { requestFocusWhenReady(cancel) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.padding(vertical = 24.dp),
        title = { Text(stringResource(R.string.update_new_version_found, result.latestVersion.orEmpty())) },
        text = if (text == null) null else ({
            Box(
                Modifier.fillMaxWidth()
                    .dpadLogicalHorizontalNavigation(
                        onMovePrevious = { cancel.requestFocus() },
                        onMoveNext = { download.requestFocus() }
                    )
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val distance = minOf(step, scroll.viewportSize.toFloat())
                        when (event.key) {
                            Key.DirectionUp -> if (scroll.canScrollBackward) scrollScope.launch { scroll.scrollBy(-distance) }
                            Key.DirectionDown -> {
                                if (scroll.canScrollForward) scrollScope.launch { scroll.scrollBy(distance) }
                                else cancel.requestFocus()
                            }
                            else -> return@onPreviewKeyEvent false
                        }
                        true
                    }
                    .dpadFocusOutline(notes).focusable(canFocusNotes).padding(12.dp)
            ) {
                Text(
                    text, style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.fillMaxWidth().notesScrollbar(scroll).padding(end = 8.dp)
                        .focusProperties { canFocus = false }.verticalScroll(scroll)
                )
            }
        }),
        confirmButton = {
            TvDialogButton(stringResource(R.string.update_now), onDownload,
                Modifier.actionNavigation(download), focusRequester = download)
        },
        dismissButton = {
            TvDialogButton(stringResource(R.string.action_cancel), onDismiss,
                Modifier.actionNavigation(cancel), focusRequester = cancel)
        },
        containerColor = MaterialTheme.colorScheme.surface
    )
}

@Composable
private fun Modifier.notesScrollbar(scroll: ScrollState): Modifier {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    return drawWithContent {
        drawContent()
        val range = scroll.maxValue
        if (range !in 1 until Int.MAX_VALUE || size.height <= 0f) return@drawWithContent
        val height = (size.height * (size.height / (size.height + range)))
            .coerceAtLeast(16.dp.toPx()).coerceAtMost(size.height)
        val y = (size.height - height) * (scroll.value.toFloat() / range)
        val width = 3.dp.toPx()
        val x = if (layoutDirection == LayoutDirection.Ltr) size.width - width else 0f
        drawRoundRect(color, Offset(x, y), Size(width, height), CornerRadius(width / 2))
    }
}
