package com.pyusic.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pyusic.app.R
import com.pyusic.app.ui.theme.Dimens
import androidx.compose.ui.draw.clip
import com.pyusic.app.ui.theme.PyusicRect
import com.pyusic.app.ui.theme.pyusicShape
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.Glyphs
import com.pyusic.app.ui.tui.TuiButton
import com.pyusic.app.ui.tui.TuiGlyphButton

/**
 * Bottom sheet drawn in the SAME window as the app (no ModalBottomSheet/Dialog, so the snackbar stays visible).
 * Place it as the LAST child of the full-screen root `Box`, so scrim and sheet cover everything below.
 *
 * - [visible] false: nothing is composed (animations: slide 200 ms + scrim, off with reduced motion).
 * - Closes with [onDismiss]: system Back, tap on the scrim, swipe down on the title, the `×` button.
 * - Look: scrim 60%, `panel` fill, top border 2 dp `accent`, side borders 1 dp, sharp corners, max 75% of the height,
 *   `imePadding()` (it rises above the keyboard) and navigation bar padding.
 * - [content] sits in a Column below the title. With [scrollable] (default) the column scrolls when it is too tall;
 *   pass `scrollable = false` if the content has its own LazyColumn (it then gets a bounded height).
 */
@Composable
fun PyusicSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    scrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val reduce = rememberReduceMotion()
    val colors = MaterialTheme.pyusic
    val dismiss = rememberUpdatedState(onDismiss)
    BackHandler(visible) { dismiss.value() }
    Box(modifier.fillMaxSize()) {
        AnimatedVisibility(visible, enter = fadeIn(tween(if (reduce) 0 else 100)), exit = fadeOut(tween(if (reduce) 0 else 100))) {
            Box(
                Modifier.fillMaxSize().background(colors.scrim)
                    .clickable(indication = null, interactionSource = null, onClick = { dismiss.value() })
                    .clearAndSetSemantics { },
            )
        }
        AnimatedVisibility(
            visible,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = if (reduce) fadeIn(tween(0)) else slideInVertically(tween(200)) { it },
            exit = if (reduce) fadeOut(tween(0)) else slideOutVertically(tween(200)) { it },
        ) {
            BoxWithConstraints {
                val maxH = maxHeight * 0.75f
                val sheetShape = if (com.pyusic.app.ui.theme.isSoftStyle()) androidx.compose.foundation.shape.RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp) else PyusicRect
                Column(
                    Modifier.fillMaxWidth().heightIn(max = maxH)
                        .clip(sheetShape)
                        .background(colors.panel, sheetShape)
                        .drawBehind {
                            val top = Dimens.FocusBorder.toPx()
                            val side = Dimens.Border.toPx()
                            drawRect(colors.accent, Offset.Zero, androidx.compose.ui.geometry.Size(size.width, top))
                            drawRect(colors.frame, Offset(0f, 0f), androidx.compose.ui.geometry.Size(side, size.height))
                            drawRect(colors.frame, Offset(size.width - side, 0f), androidx.compose.ui.geometry.Size(side, size.height))
                        }
                        .clickable(indication = null, interactionSource = null, onClick = {})   // taps on the sheet do not reach the scrim
                        .navigationBarsPadding()
                        .imePadding(),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = Dimens.Space16)
                            .pointerInput(Unit) {
                                var dy = 0f
                                detectVerticalDragGestures(
                                    onDragStart = { dy = 0f },
                                    onDragEnd = { if (dy > 48.dp.toPx()) dismiss.value() },
                                ) { _, d -> dy += d }
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            title, style = MaterialTheme.pyusicText.rowTitle.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
                            color = colors.accent, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).semantics { heading() },
                        )
                        TuiGlyphButton(Glyphs.CLEAR, stringResource(R.string.cd_close), onClick = { dismiss.value() })
                    }
                    Column(
                        Modifier.weight(1f, fill = false).fillMaxWidth().padding(horizontal = Dimens.Space16)
                            .let { if (scrollable) it.verticalScroll(rememberScrollState()) else it }
                            .padding(bottom = Dimens.Space12),
                        content = content,
                    )
                }
            }
        }
    }
}

/**
 * In-window confirmation dialog: scrim + centred panel 296 dp wide with a 2 dp `accent` border, [title], [message],
 * `[ Cancel ] [ Confirm ]` (both 48 dp). Back and the scrim cancel. Place it last in the root `Box`, like [PyusicSheet].
 */
@Composable
fun TuiDialog(
    visible: Boolean,
    title: String,
    message: String,
    confirmLabel: String,
    cancelLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.pyusic
    val dismiss = rememberUpdatedState(onDismiss)
    BackHandler(visible) { dismiss.value() }
    if (!visible) return
    Box(
        modifier.fillMaxSize().background(colors.scrim)
            .clickable(indication = null, interactionSource = null, onClick = { dismiss.value() }),
        contentAlignment = Alignment.Center,
    ) {
        val dlgShape = pyusicShape(16.dp)
        Column(
            Modifier.fillMaxWidth(0.92f).widthIn(max = 296.dp)
                .background(colors.panel, dlgShape)
                .border(Dimens.FocusBorder, colors.accent, dlgShape)
                .clickable(indication = null, interactionSource = null, onClick = {})
                .padding(Dimens.Space16),
            verticalArrangement = Arrangement.spacedBy(Dimens.Space12),
        ) {
            Text(title, style = MaterialTheme.pyusicText.rowTitle.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), color = colors.accent, modifier = Modifier.semantics { heading() })
            Text(message, style = MaterialTheme.pyusicText.body, color = MaterialTheme.colorScheme.onBackground)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.Space12, Alignment.End)) {
                TuiButton(cancelLabel, onClick = { dismiss.value() })
                TuiButton(confirmLabel, onClick = onConfirm, primary = true)
            }
        }
    }
}
