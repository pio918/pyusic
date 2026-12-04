package com.pyusic.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

internal val PyusicShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),   // cover thumbnails in rows, chips
    small = RoundedCornerShape(8.dp),        // text fields, snackbars
    medium = RoundedCornerShape(12.dp),      // cards, mini player, now-playing cover
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(28.dp),  // bottom sheets (top corners)
)
