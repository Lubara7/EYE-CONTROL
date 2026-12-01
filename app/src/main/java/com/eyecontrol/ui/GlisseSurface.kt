package com.eyecontrol.ui

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private data class GlassBackdrop(val base: Color, val violet: Color, val cyan: Color)
private val LocalBackdrop = staticCompositionLocalOf<GlassBackdrop> {
    error("Glass surfaces require an EyeControl backdrop")
}
private val LocalBackdropSize = staticCompositionLocalOf { mutableStateOf(Size.Zero) }

@Composable
internal fun GlisseBackdrop(dark: Boolean, content: @Composable () -> Unit) {
    val palette = if (dark) GlassBackdrop(Color(0xFF101628), Color(0xFF29305E), Color(0xFF184054))
        else GlassBackdrop(Color(0xFFF0F4FD), Color(0xFFDFD4FC), Color(0xFFC4EDF5))
    val area = remember { mutableStateOf(Size.Zero) }
    CompositionLocalProvider(LocalBackdrop provides palette, LocalBackdropSize provides area) {
        Box(
            Modifier.fillMaxSize().onGloballyPositioned {
                area.value = Size(it.size.width.toFloat(), it.size.height.toFloat())
            }.drawWithCache {
                val shader = if (Build.VERSION.SDK_INT >= 33) backdropShader(palette, size) else null
                val fallback = Brush.linearGradient(listOf(palette.violet, palette.base, palette.cyan),
                    start = Offset.Zero, end = Offset(size.width, size.height))
                onDrawBehind {
                    drawRect(shader ?: fallback)
                }
            },
        ) { content() }
    }
}

@Composable
internal fun Modifier.glisseSurface(radius: Dp, tint: Color, frost: Float = .52f): Modifier {
    val backdrop = LocalBackdrop.current
    val area = LocalBackdropSize.current
    var origin by remember { mutableStateOf(Offset.Zero) }
    return this.onGloballyPositioned {
        val position = it.positionInRoot()
        if (position != origin) origin = position
    }.drawWithCache {
        val round = CornerRadius(radius.toPx())
        val viewport = area.value
        val shader = if (Build.VERSION.SDK_INT >= 33 && !viewport.isEmpty() && !size.isEmpty()) {
            glassShader(backdrop, viewport, size, round.x, tint, frost)
        } else null
        val fallback = Brush.linearGradient(listOf(
            androidx.compose.ui.graphics.lerp(backdrop.violet, tint, frost + (1f - frost) * .35f),
            androidx.compose.ui.graphics.lerp(backdrop.base, tint, frost + (1f - frost) * .35f),
        ), start = Offset.Zero, end = Offset(size.width, size.height))
        val rim = Brush.linearGradient(
            0f to Color.White.copy(alpha = .80f),
            .40f to Color.White.copy(alpha = .12f),
            .69f to backdrop.base.copy(alpha = .45f),
            1f to Color.White.copy(alpha = .42f),
            start = Offset.Zero, end = Offset(size.width, size.height),
        )
        onDrawBehind {
            if (Build.VERSION.SDK_INT >= 33 && shader != null) {
                shader.first.setFloatUniform("origin", origin.x, origin.y)
                drawRoundRect(shader.second, cornerRadius = round)
            } else {
                drawRoundRect(fallback, cornerRadius = round)
            }
            val outline = 1.dp.toPx()
            if (size.width > outline && size.height > outline) {
                drawRoundRect(rim, topLeft = Offset(outline / 2f, outline / 2f),
                    size = Size(size.width - outline, size.height - outline),
                    cornerRadius = round, style = Stroke(outline))
            }
        }
    }
}

@RequiresApi(33)
private fun backdropShader(palette: GlassBackdrop, viewport: Size): ShaderBrush? =
    newShader(BACKDROP + "half4 main(float2 p) { return half4(field(p), 1.0); }")
        ?.apply { setBackdrop(palette, viewport) }?.let(::ShaderBrush)

@RequiresApi(33)
private fun glassShader(
    palette: GlassBackdrop, viewport: Size, plate: Size, radius: Float, tint: Color, frost: Float,
): Pair<RuntimeShader, ShaderBrush>? = newShader(BACKDROP + GLASS)?.let { shader ->
    shader.setBackdrop(palette, viewport)
    shader.setFloatUniform("plate", plate.width, plate.height)
    shader.setFloatUniform("radius", radius)
    shader.setFloatUniform("frost", frost)
    shader.setFloatUniform("tint", tint.red, tint.green, tint.blue)
    shader to ShaderBrush(shader)
}

@RequiresApi(33)
private fun newShader(source: String): RuntimeShader? = try {
    RuntimeShader(source)
} catch (error: IllegalArgumentException) {
    android.util.Log.w("EyeControl", "Glass shader could not compile", error)
    null
}

@RequiresApi(33)
private fun RuntimeShader.setBackdrop(palette: GlassBackdrop, viewport: Size) {
    setFloatUniform("viewport", viewport.width.coerceAtLeast(1f), viewport.height.coerceAtLeast(1f))
    setFloatUniform("base", palette.base.red, palette.base.green, palette.base.blue)
    setFloatUniform("violet", palette.violet.red, palette.violet.green, palette.violet.blue)
    setFloatUniform("cyan", palette.cyan.red, palette.cyan.green, palette.cyan.blue)
}

private const val BACKDROP = """
    uniform float2 viewport;
    uniform half3 base;
    uniform half3 violet;
    uniform half3 cyan;

    half3 field(float2 p) {
        float2 uv = p / viewport;
        float violetBand = 1.0 - smoothstep(0.02, 0.39, abs(uv.y - 0.22 - uv.x * 0.27));
        float cyanBand = 1.0 - smoothstep(0.04, 0.36, abs(uv.y - 0.77 + uv.x * 0.19));
        return mix(mix(base, violet, half(violetBand * 0.82)), cyan, half(cyanBand * 0.73));
    }
"""

// Rounded-bevel sampling adapted from Glisse optics.ts (Kelvin Zhang, MIT).
// https://github.com/0kzh/glisse/blob/a692109f74b993beedf9168ed447d4084237d1dd/src/internal/optics.ts
private const val GLASS = """
    uniform float2 origin;
    uniform float2 plate;
    uniform float radius;
    uniform float frost;
    uniform half3 tint;

    half4 main(float2 p) {
        float2 from = p - plate * 0.5;
        float r = min(radius, min(plate.x, plate.y) * 0.5);
        float2 q = abs(from) - plate * 0.5 + r;
        float edge = length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;

        float2 round = max(q, float2(0.0));
        float2 normal = length(round) > 0.001 ? normalize(round) * sign(from)
            : q.x > q.y ? float2(sign(from.x), 0.0) : float2(0.0, sign(from.y));
        float depth = min(r * 0.85, min(plate.x, plate.y) * 0.24);
        float x = clamp(-edge / max(depth, 0.001), 0.0, 1.0);
        float pull = depth * 1.75 * (1.0 - sqrt((2.0 - x) * x));
        float2 samplePoint = origin + plate * 0.5 + from / 1.055 - normal * pull;
        float2 spread = normal * pull * 0.22;
        half3 shifted = half3(field(samplePoint + spread).r,
            field(samplePoint).g, field(samplePoint - spread).b);
        float2 blur = float2(7.0, 5.0);
        half3 softened = (shifted * 2.0 + field(samplePoint + blur) + field(samplePoint - blur)) * 0.25;
        half3 glass = mix(softened, tint, half(frost));
        float highlight = max(dot(normal, normalize(float2(-0.74, -0.67))), 0.0);
        float rim = (1.0 - smoothstep(0.0, max(2.0, depth * 0.33), -edge)) * (0.20 + highlight * 0.80);
        return half4(mix(glass, half3(1.0), half(rim * 0.24)), 1.0);
    }
"""
