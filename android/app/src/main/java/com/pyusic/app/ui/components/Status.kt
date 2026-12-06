package com.pyusic.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pyusic.app.R
import com.pyusic.app.ui.theme.Dimens
import com.pyusic.app.ui.theme.PyusicRect
import com.pyusic.app.ui.theme.pyusicShape
import com.pyusic.app.ui.theme.pyusic
import com.pyusic.app.ui.theme.pyusicText
import com.pyusic.app.ui.tui.Glyphs
import com.pyusic.app.ui.tui.TuiButton
import com.pyusic.app.ui.tui.rememberTuiIndication

/** Kind of [StatusView]: decides the glyph (`░` empty, `!` error/offline, `…` loading) and its colour. */
enum class StatusKind { Empty, Error, Offline, Loading }

/**
 * Empty / error / offline / loading message in the middle of the available space: big glyph, optional [title] (Medium),
 * [message] and an optional action button. Announced politely to TalkBack.
 * (Design 11 names the first parameter `kind` and the text `message`; unchanged. [title] is an addition.)
 */
@Composable
fun StatusView(
    kind: StatusKind,
    message: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.pyusic
    val glyph = when (kind) {
        StatusKind.Empty -> Glyphs.SKELETON.repeat(3)
        StatusKind.Error, StatusKind.Offline -> Glyphs.ERROR
        StatusKind.Loading -> Glyphs.ELLIPSIS
    }
    val tint = when (kind) {
        StatusKind.Error -> colors.error
        StatusKind.Offline -> colors.warning
        else -> colors.dim
    }
    Column(
        modifier.fillMaxWidth().padding(Dimens.Space32).semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.Space12, Alignment.CenterVertically),
    ) {
        com.pyusic.app.ui.classic.GlyphText(if (com.pyusic.app.ui.theme.isClassicStyle() && kind == StatusKind.Empty) Glyphs.QUEUE else glyph, MaterialTheme.pyusicText.glyphLarge, tint)
        if (title != null) Text(title, style = MaterialTheme.pyusicText.body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), color = MaterialTheme.colorScheme.onBackground, textAlign = TextAlign.Center)
        Text(message, style = MaterialTheme.pyusicText.body, color = colors.dim, textAlign = TextAlign.Center)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(Dimens.Space4))
            TuiButton(actionLabel, onAction)
        }
    }
}

/** Static placeholder row made of `░` blocks (no shimmer, reduced motion by design). Hidden from TalkBack except one "Loading". */
@Composable
fun SkeletonRow(modifier: Modifier = Modifier, lines: Int = 2) {
    val frame = MaterialTheme.pyusic.frame
    Row(
        modifier.fillMaxWidth().heightIn(min = Dimens.TrackRowHeight).padding(horizontal = Dimens.ScreenMargin).clearAndSetSemantics { },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(Dimens.TrackCover).border(Dimens.Border, frame, PyusicRect))
        Spacer(Modifier.width(Dimens.Space12))
        Column {
            Text(Glyphs.SKELETON.repeat(14), style = MaterialTheme.pyusicText.rowTitle, color = frame, maxLines = 1, softWrap = false)
            if (lines > 1) Text(Glyphs.SKELETON.repeat(8), style = MaterialTheme.pyusicText.rowSub, color = frame, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
fun SkeletonList(count: Int = 6) {
    val loading = stringResource(R.string.cd_loading)
    Column(Modifier.semantics { contentDescription = loading; liveRegion = LiveRegionMode.Polite }) { repeat(count) { SkeletonRow() } }
}

/** Banner kind: Warning (yellow `!`) or Info (blue `·`). */
enum class BannerKind { Warning, Info }

/** One-line banner, 40 dp, `panel` fill with a `frame` border; tap runs [onClick] (e.g. Retry). Announced politely. */
@Composable
fun Banner(text: String, modifier: Modifier = Modifier, kind: BannerKind = BannerKind.Warning, onClick: (() -> Unit)? = null) {
    val colors = MaterialTheme.pyusic
    val tint = if (kind == BannerKind.Warning) colors.warning else colors.info
    val bShape = pyusicShape(10.dp)
    var m = modifier.fillMaxWidth().height(40.dp).background(colors.panel, bShape).border(Dimens.Border, colors.frame, bShape)
    if (onClick != null) m = m.clickable(role = Role.Button, indication = rememberTuiIndication(), interactionSource = null, onClick = onClick)
    Row(
        m.padding(horizontal = Dimens.Space12).semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.Space8),
    ) {
        Text(if (kind == BannerKind.Warning) Glyphs.ERROR else Glyphs.SEPARATOR, style = MaterialTheme.pyusicText.body, color = tint, modifier = Modifier.clearAndSetSemantics { })
        Text(text, style = MaterialTheme.pyusicText.rowSub, color = tint, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** Warning banner, e.g. "Saved copy, offline" (same as `Banner(text, kind = Warning)`). */
@Composable
fun OfflineBanner(text: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) =
    Banner(text, modifier, BannerKind.Warning, onClick)
