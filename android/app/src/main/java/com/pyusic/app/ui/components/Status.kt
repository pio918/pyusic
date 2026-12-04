package com.pyusic.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.pyusic.app.ui.theme.Dimens

/** Empty / error / offline message with an optional action. */
@Composable
fun StatusView(icon: ImageVector, message: String, modifier: Modifier = Modifier, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Column(
        modifier.fillMaxWidth().padding(Dimens.Space32).semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.Space16, Alignment.CenterVertically),
    ) {
        Icon(icon, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (actionLabel != null && onAction != null) FilledTonalButton(onClick = onAction) { Text(actionLabel) }
    }
}

/** Static placeholder row (no shimmer: reduced motion by design). */
@Composable
fun SkeletonRow(modifier: Modifier = Modifier) {
    val block = MaterialTheme.colorScheme.surfaceVariant
    Row(
        modifier.fillMaxWidth().heightIn(min = Dimens.TrackRowHeight).padding(horizontal = Dimens.ScreenMargin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(Dimens.TrackCover).background(block, MaterialTheme.shapes.extraSmall))
        Spacer(Modifier.width(Dimens.Space12))
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.Space8)) {
            Box(Modifier.fillMaxWidth(0.7f).height(14.dp).background(block, RoundedCornerShape(4.dp)))
            Box(Modifier.fillMaxWidth(0.4f).height(10.dp).background(block, RoundedCornerShape(4.dp)))
        }
    }
}

@Composable
fun SkeletonList(count: Int = 6) {
    Column { repeat(count) { SkeletonRow() } }
}

/** Thin banner, e.g. "Copia salvata, offline". */
@Composable
fun OfflineBanner(text: String) {
    Row(
        Modifier.fillMaxWidth().height(40.dp).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = Dimens.ScreenMargin),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.Space8),
    ) {
        Icon(Icons.Filled.CloudOff, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
