package com.kuangru52.transsync

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/**
 * 3D 液态玻璃统一渲染管线 (LiquidGlass.kt)
 *
 * 【作用与功能】：
 * 1. LIQUID_GLASS_AGSL：SDF 圆角盒凸透镜 AGSL 着色器（法线折射 + 菲涅尔镜面 + 白点/对比）；
 * 2. GlassParams.hasEffect：是否需要启用玻璃渲染的统一判定；
 * 3. Modifier.liquidGlass：全应用唯一的玻璃渲染入口，负责底图采样、着色器 uniform 绑定、
 *    高斯模糊链、以及 API 30/33 能力降级。
 *
 * 【设计要点】：
 * - 每个调用点独占一个 RuntimeShader 实例，避免多个控件共用同一份 uniform 互相覆盖；
 * - RenderEffect 按 (尺寸, 参数, 圆角) 缓存，不再每帧重建对象；
 * - 参数归零时显式把 renderEffect 置空，避免残留上一帧的光学效果。
 */

const val LIQUID_GLASS_AGSL = """
    uniform shader content;
    uniform float2 size;
    uniform float cornerRadius;
    uniform float refraction;
    uniform float refractionHeight;
    uniform float saturationBoost;
    uniform float contrast;
    uniform float whitePoint;

    float sdRoundedBox(float2 p, float2 b, float r) {
        float2 q = abs(p) - b + float2(r);
        return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
    }

    float2 getNormal(float2 p, float2 b, float r) {
        float e = 1.0;
        float d = sdRoundedBox(p, b, r);
        float dx = sdRoundedBox(p + float2(e, 0.0), b, r) - d;
        float dy = sdRoundedBox(p + float2(0.0, e), b, r) - d;
        float len = length(float2(dx, dy));
        return len > 0.0001 ? float2(dx, dy) / len : float2(0.0);
    }

    vec4 main(float2 coord) {
        float2 halfSize = size * 0.5;
        float2 p = coord - halfSize;
        float r = min(cornerRadius, min(halfSize.x, halfSize.y));

        float dist = sdRoundedBox(p, halfSize, r);
        if (dist > 0.0) {
            return vec4(0.0);
        }

        float2 norm = getNormal(p, halfSize, r);
        float edgeFactor = clamp(-dist / max(refractionHeight, 1.0), 0.0, 1.0);
        float lensFactor = sin((1.0 - edgeFactor) * 1.5707963);
        float2 disp = -norm * (lensFactor * abs(refraction));

        float dispScale = abs(refraction) / 60.0;
        float4 colR = content.eval(coord + disp * (1.0 + 0.08 * dispScale));
        float4 colG = content.eval(coord + disp);
        float4 colB = content.eval(coord + disp * (1.0 - 0.08 * dispScale));

        vec3 baseRgb = vec3(colR.r, colG.g, colB.b);
        float luma = dot(baseRgb, vec3(0.2126, 0.7152, 0.0722));
        vec3 satRgb = mix(vec3(luma), baseRgb, saturationBoost);

        // 白点平移 (White Point 曝光调升)
        vec3 whitePointRgb = satRgb + vec3(whitePoint);

        // 对比度调控 (Contrast)
        vec3 contrastRgb = (whitePointRgb - vec3(0.5)) * (1.0 + contrast) + vec3(0.5);

        // 菲涅尔边缘镜面高光
        float edgeSpecular = pow(1.0 - edgeFactor, 3.0);
        vec3 finalRgb = clamp(contrastRgb + vec3(edgeSpecular * 0.20), vec3(0.0), vec3(1.0));

        float alpha = max(colG.a, max(colR.a, colB.a));
        return vec4(finalRgb, alpha);
    }
"""

/** 是否需要启用玻璃渲染：折射、模糊、白点任一非零时才值得开图层。 */
val GlassParams.hasEffect: Boolean
    get() = refraction != 0f || blurRadius > 0f || whitePoint > 0f

/**
 * 全应用统一的液态玻璃绘制入口。
 *
 * @param params 光学参数（折射/高度/模糊/饱和/对比/白点）
 * @param shape 裁剪形状，需与控件外形一致
 * @param cornerRadius 圆角半径，会被着色器按 min(w,h)/2 自动收敛（圆形/胶囊直接传大值即可）
 * @param enabled 是否启用；为 false 时不创建图层，效果完全消失
 * @param backdropLayer 需要被采样/折射的底图层（壁纸层）
 * @param backdropOffset 底图层坐标系原点相对本控件的位置，绘制时会取负做平移
 * @param backdrop 自定义底图绘制（优先于 backdropLayer，调用方自行处理平移）
 * @param tint 底图之上的半透明着色
 * @param whiteOverlay 是否叠加白点提亮层
 * @param decoration 着色之上的额外绘制（镜面渐变等）
 */
@Composable
fun Modifier.liquidGlass(
    params: GlassParams,
    shape: Shape,
    cornerRadius: Dp,
    enabled: Boolean = params.hasEffect,
    backdropLayer: GraphicsLayer? = null,
    backdropOffset: () -> Offset = { Offset.Zero },
    backdrop: (DrawScope.() -> Unit)? = null,
    tint: Color = Color.Transparent,
    whiteOverlay: Boolean = true,
    decoration: (DrawScope.() -> Unit)? = null,
): Modifier {
    if (!enabled) return this

    val density = LocalDensity.current
    val isInspection = LocalInspectionMode.current
    var sizePx by remember { mutableStateOf(IntSize.Zero) }

    // 每个调用点独占一份 RuntimeShader，uniform 不会被别的控件串改
    val shader = remember(isInspection) {
        if (!isInspection && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                android.graphics.RuntimeShader(LIQUID_GLASS_AGSL)
            } catch (_: Exception) {
                null
            }
        } else null
    }

    val effect = remember(shader, sizePx, params, cornerRadius, density) {
        buildGlassRenderEffect(shader, params, sizePx, with(density) { cornerRadius.toPx() }, density)
    }

    val whitePointAlpha = if (whiteOverlay && params.whitePoint > 0f) {
        (params.whitePoint * 0.3f).coerceIn(0f, 0.4f)
    } else 0f

    return this
        .onSizeChanged { if (it != sizePx) sizePx = it }
        .graphicsLayer {
            clip = true
            this.shape = shape
            renderEffect = effect
        }
        .drawBehind {
            if (backdrop != null) {
                backdrop()
            } else if (backdropLayer != null) {
                val origin = backdropOffset()
                try {
                    translate(left = -origin.x, top = -origin.y) {
                        drawLayer(backdropLayer)
                    }
                } catch (_: Exception) {
                    // 底图尚未录制完成时跳过，下一帧自然恢复
                }
            }
            if (tint != Color.Transparent) {
                drawRect(color = tint)
            }
            if (whitePointAlpha > 0f) {
                drawRect(color = Color.White.copy(alpha = whitePointAlpha))
            }
            decoration?.invoke(this)
        }
}

/**
 * 组装 RenderEffect：Android 13 及以上走「着色器折射 → 高斯模糊」链，
 * Android 12 只保留模糊，更低版本返回 null（无任何光学效果）。
 */
private fun buildGlassRenderEffect(
    shader: android.graphics.RuntimeShader?,
    params: GlassParams,
    sizePx: IntSize,
    cornerRadiusPx: Float,
    density: Density,
): RenderEffect? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    if (sizePx.width <= 0 || sizePx.height <= 0) return null

    val blurPx = with(density) { params.blurRadius.dp.toPx() }
    val blurEffect = if (blurPx > 0f) {
        android.graphics.RenderEffect.createBlurEffect(
            blurPx,
            blurPx,
            android.graphics.Shader.TileMode.CLAMP,
        )
    } else null

    val needsShader = shader != null &&
        (params.refraction != 0f || params.saturationBoost != 1f || params.contrast != 0f)

    // RuntimeShader + RenderEffect#createRuntimeShaderEffect 都是 Android 13 才有的 API，
    // 少了这道判断，Android 12/12L 上会直接 NoSuchMethodError 崩溃。
    if (needsShader && (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)) {
        try {
            shader.setFloatUniform("size", sizePx.width.toFloat(), sizePx.height.toFloat())
            shader.setFloatUniform("cornerRadius", cornerRadiusPx)
            shader.setFloatUniform("refraction", with(density) { params.refraction.dp.toPx() })
            shader.setFloatUniform("refractionHeight", with(density) { params.refractionHeight.dp.toPx() })
            shader.setFloatUniform("saturationBoost", params.saturationBoost)
            shader.setFloatUniform("contrast", params.contrast)
            shader.setFloatUniform("whitePoint", params.whitePoint)

            val runtimeEffect = android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content")
            val chained = if (blurEffect != null) {
                android.graphics.RenderEffect.createChainEffect(runtimeEffect, blurEffect)
            } else {
                runtimeEffect
            }
            return chained.asComposeRenderEffect()
        } catch (_: Exception) {
            // 着色器不可用时退回纯模糊
        }
    }

    return blurEffect?.asComposeRenderEffect()
}
