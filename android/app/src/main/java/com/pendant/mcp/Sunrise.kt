package com.pendant.mcp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Warm sunrise sky with a soft hill of [hill] colour rising [hillHeight] from the bottom edge. */
fun Modifier.sunrise(top: Color, bottom: Color, hill: Color, hillHeight: Dp): Modifier = drawBehind {
    drawRect(Brush.verticalGradient(listOf(top, bottom)))
    val hillTop = size.height - hillHeight.toPx()
    drawOval(hill, topLeft = Offset(-size.width * 0.35f, hillTop), size = Size(size.width * 1.7f, size.height * 1.4f))
}

/** Pendant MCP's own motif: a round pendant with a camera lens, hanging on a cord. */
@Composable
fun PendantArt(modifier: Modifier = Modifier.size(150.dp, 112.dp)) {
    val c = pc
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val r = minOf(w * 0.3f, h * 0.36f)
        val cx = w / 2
        val cy = h - r - 2.dp.toPx()
        val bail = Offset(cx, cy - r - 5.dp.toPx())
        val cordColor = c.ink.copy(alpha = 0.5f)
        val stroke = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round)
        val cord = Path().apply {
            moveTo(w * 0.12f, 0f); quadraticTo(cx - r * 0.4f, bail.y * 0.75f, bail.x, bail.y - 4.dp.toPx())
            moveTo(w * 0.88f, 0f); quadraticTo(cx + r * 0.4f, bail.y * 0.75f, bail.x, bail.y - 4.dp.toPx())
        }
        drawPath(cord, cordColor, style = stroke)
        drawCircle(cordColor, radius = 5.dp.toPx(), center = bail, style = stroke)
        // body with a soft highlight, then the lens
        drawCircle(
            Brush.radialGradient(listOf(lerp(c.pendant, Color.White, 0.35f), c.pendant), center = Offset(cx - r * 0.35f, cy - r * 0.35f), radius = r * 1.5f),
            radius = r, center = Offset(cx, cy),
        )
        drawCircle(Color.White.copy(alpha = 0.22f), radius = r * 0.46f, center = Offset(cx, cy))
        drawCircle(Color(0xFF2B2926).copy(alpha = 0.8f), radius = r * 0.27f, center = Offset(cx, cy))
        drawCircle(Color.White.copy(alpha = 0.85f), radius = r * 0.08f, center = Offset(cx - r * 0.09f, cy - r * 0.09f))
    }
}
