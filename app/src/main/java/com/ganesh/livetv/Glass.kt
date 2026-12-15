package com.ganesh.livetv

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/**
 * Liquid Glass styling (same family as the other Ganesh apps): translucent
 * gradient fill, top specular sheen, bottom bounce light and a bright rim.
 * Uses a simulated glass fill instead of a real-time backdrop blur so it
 * stays smooth on weak TV hardware.
 */

/** Process-wide TV/leanback detection (was a service+package-manager lookup
 * per glass surface — dozens per screen). TV-ness never changes at runtime. */
@Volatile private var cachedIsTvLike: Boolean? = null

private fun isTvLikeDevice(context: android.content.Context): Boolean {
    cachedIsTvLike?.let { return it }
    val uiMode = context.getSystemService(android.app.UiModeManager::class.java)
    val v = uiMode?.currentModeType == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION ||
        context.packageManager.hasSystemFeature("android.software.leanback")
    cachedIsTvLike = v
    return v
}
@Composable
fun Modifier.liquidGlass(
    shape: Shape,
    tintColor: Color? = null,
    pressed: Boolean = false,
    elevated: Boolean = false,
    borderWidth: Dp = 1.dp,
): Modifier {
    val boost = if (pressed) 0.12f else 0f
    val top = if (tintColor != null) {
        tintColor.copy(alpha = (0.60f + boost).coerceAtMost(0.92f))
    } else {
        Color.White.copy(alpha = (0.17f + boost).coerceAtMost(0.5f))
    }
    val bottom = if (tintColor != null) {
        tintColor.copy(alpha = (0.40f + boost * 0.7f).coerceAtMost(0.85f))
    } else {
        Color(0xFF131B27).copy(alpha = (0.54f + boost).coerceAtMost(0.85f))
    }
    val fill = remember(top, bottom) { Brush.linearGradient(listOf(top, bottom)) }
    val rim = remember(pressed) {
        val hi = if (pressed) 0.62f else 0.50f
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = hi),
                Color.White.copy(alpha = 0.10f),
                Color.White.copy(alpha = hi * 0.6f),
            ),
        )
    }
    // Weak TV hardware: shadows (offscreen blur per surface per frame) and the
    // gradient overlays below are measurable frame-time costs (gfxinfo showed
    // "slow issue draw commands" dominating during scroll/focus). On TV/leanback
    // keep the gradient fill + rim, drop shadow and bloom/bounce overlays.
    val context = androidx.compose.ui.platform.LocalContext.current
    val isTvLike = isTvLikeDevice(context)
    val withShadow = if (elevated && !isTvLike) {
        this.shadow(
            elevation = 16.dp,
            shape = shape,
            ambientColor = Color.Black.copy(alpha = 0.50f),
            spotColor = Color.Black.copy(alpha = 0.55f),
        )
    } else {
        this
    }
    // Size-dependent overlay brushes remembered by size: creating Brushes in
    // drawBehind allocated on every draw of every glass surface (GC churn /
    // jank while scrolling on weak TV hardware).
    var glassSize by remember { mutableStateOf(IntSize.Zero) }
    // On TV the bloom/bounce brushes are never drawn (drawBehind skips them),
    // so don't build them — and don't track size at all (onSizeChanged state
    // writes were recomposing every surface for nothing).
    val bloom = if (isTvLike) null else remember(glassSize) {
        if (glassSize == IntSize.Zero) null else Brush.radialGradient(
            colors = listOf(Color.White.copy(alpha = 0.20f), Color.Transparent),
            center = Offset(glassSize.width * 0.18f, glassSize.height * 0.04f),
            radius = (maxOf(glassSize.width, glassSize.height) * 0.78f).coerceAtLeast(1f),
        )
    }
    val bounce = if (isTvLike) null else remember(glassSize) {
        if (glassSize == IntSize.Zero) null else Brush.verticalGradient(
            colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.10f)),
            startY = glassSize.height * 0.62f,
            endY = glassSize.height.toFloat(),
        )
    }
    val base = withShadow
        .clip(shape)
        .background(fill)
        .border(borderWidth, rim, shape)
    val sized = if (isTvLike) base else base.onSizeChanged { glassSize = it }
    return sized
        .drawBehind {
            if (size.minDimension <= 0f || isTvLike) return@drawBehind
            // Specular bloom from the top-left corner.
            bloom?.let { drawRect(brush = it) }
            // Soft light bounced off the bottom edge.
            bounce?.let {
                drawRect(
                    brush = it,
                    topLeft = Offset(0f, size.height * 0.62f),
                    size = androidx.compose.ui.geometry.Size(size.width, size.height * 0.38f),
                )
            }
        }
}

/** Dark ambient backdrop with soft accent glows behind glass surfaces. */
@Composable
fun GlassAmbientBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val accent = Accent
    val bgBrush = remember {
        Brush.verticalGradient(listOf(Color(0xFF101927), Bg, Color(0xFF070A10)))
    }
    // Three full-screen glow circles are pure overdraw on weak TV GPUs
    // (and invisible behind mostly-opaque content like MultiView tiles).
    val tvLike = isTvLikeDevice(androidx.compose.ui.platform.LocalContext.current)
    Box(
        modifier = modifier.drawBehind {
            drawRect(brush = bgBrush)
            if (!tvLike) {
                drawCircle(
                    color = accent.copy(alpha = 0.16f),
                    radius = size.width * 0.55f,
                    center = Offset(size.width * 0.92f, size.height * 0.02f),
                )
                drawCircle(
                    color = Color(0xFF3D6FB5).copy(alpha = 0.14f),
                    radius = size.width * 0.45f,
                    center = Offset(size.width * 0.05f, size.height * 0.98f),
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.05f),
                    radius = size.width * 0.35f,
                    center = Offset(size.width * 0.25f, size.height * 0.12f),
                )
            }
        },
        content = content,
    )
}

@Composable
fun GlassCircleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    tintColor: Color? = null,
    elevated: Boolean = true,
    onFocusGained: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.90f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "glassCircleScale",
    )
    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .onFocusChanged { state ->
                focused = state.isFocused
                if (state.isFocused) onFocusGained?.invoke()
            }
            .liquidGlass(CircleShape, tintColor = tintColor, pressed = pressed, elevated = elevated)
            .then(if (focused) Modifier.border(2.dp, Accent, CircleShape) else Modifier)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
fun GlassPillButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tintColor: Color? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "glassPillScale",
    )
    Box(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .onFocusChanged { focused = it.isFocused }
            .liquidGlass(RoundedCornerShape(999.dp), tintColor = tintColor, pressed = pressed, elevated = true)
            .then(if (focused) Modifier.border(2.dp, Accent, RoundedCornerShape(999.dp)) else Modifier)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
        content = content,
    )
}
