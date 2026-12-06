package com.pyusic.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp

/** Sharp corners everywhere (docs/DESIGN-ANDROID.md section 4). */
internal val PyusicShapes = Shapes(
    extraSmall = RoundedCornerShape(0.dp),
    small = RoundedCornerShape(0.dp),
    medium = RoundedCornerShape(0.dp),
    large = RoundedCornerShape(0.dp),
    extraLarge = RoundedCornerShape(0.dp),
)

val PyusicRect = RectangleShape

/** Corner shape of controls and panels: sharp in the pure style, rounded in the soft one. */
@androidx.compose.runtime.Composable
fun pyusicShape(radius: androidx.compose.ui.unit.Dp = 12.dp): androidx.compose.ui.graphics.Shape {
    val soft by com.pyusic.app.AppGraph.softStyle.collectAsState()
    return if (soft) RoundedCornerShape(radius) else RectangleShape
}

@androidx.compose.runtime.Composable
fun isClassicStyle(): Boolean { val c by com.pyusic.app.AppGraph.classicStyle.collectAsState(); return c }

@androidx.compose.runtime.Composable
fun isSoftStyle(): Boolean { val soft by com.pyusic.app.AppGraph.softStyle.collectAsState(); return soft }
