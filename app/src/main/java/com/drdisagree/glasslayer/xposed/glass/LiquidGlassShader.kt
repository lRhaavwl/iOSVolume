package com.drdisagree.glasslayer.xposed.glass

import android.graphics.Color
import android.graphics.RuntimeShader

object LiquidGlassShader {

    private const val REFRACTION_RATIO = 0.18f
    private const val MAX_EDGE_PX = 40f
    private const val DISPERSION = 0.012f
    private const val SATURATION = 1.15f
    private const val RIM_WIDTH = 2.5f

    private const val SOURCE = """
        uniform shader image;
        uniform shader softImage;
        uniform float bodySoftness;
        uniform float2 origin;
        uniform float2 size;
        uniform float4 radii;
        uniform float refraction;
        uniform float optical;
        uniform float edge;
        uniform float dispersion;
        uniform float rim;
        uniform float rimWidth;
        uniform float overlay;
        uniform float reflection;
        uniform float shadow;
        uniform float saturation;
        uniform float4 dim;
        uniform float join;
        uniform float2 joinOrigin;
        uniform float2 joinSize;
        uniform float4 joinRadii;
        uniform float2 lightDir;

        float corner(float2 a, float r) {
            float2 q = r - a;
            float k = max(min(edge * 0.5, r), 1.0);
            float h = clamp(0.5 + 0.5 * (q.y - q.x) / k, 0.0, 1.0);
            float inside = mix(q.x, q.y, h) + k * h * (1.0 - h);
            return length(max(q, 0.0)) + min(inside, 0.0) - r;
        }

        float roundedBox(float2 p, float2 boxSize, float4 corners) {
            float2 far = boxSize - p;
            float d = corner(p, corners.x);
            d = max(d, corner(float2(far.x, p.y), corners.y));
            d = max(d, corner(far, corners.z));
            return max(d, corner(float2(p.x, far.y), corners.w));
        }

        float shape(float2 coord) {
            float d = roundedBox(coord - origin, size, radii);
            if (join > 0.5) d = min(d, roundedBox(coord - joinOrigin, joinSize, joinRadii));
            return d;
        }

        half4 main(float2 coord) {
            // iOSVolume specialization: exact capsule SDF, avoids four extra shape evaluations per pixel.
            float radius = min(size.x, size.y) * 0.5;
            float2 p = coord - origin - size * 0.5;
            float2 q = p - float2(0.0, clamp(p.y, -max(size.y * 0.5 - radius, 0.0), max(size.y * 0.5 - radius, 0.0)));
            float dist = length(q);
            float d = dist - radius;
            float2 normal = q / max(dist, 0.0001);
            // Keep the upstream rounded-box path for non-capsule/joined geometry.
            if (join > 0.5 || (optical < 0.5 && abs(radii.x - radius) > 0.5)) {
                float2 e = float2(1.0, 0.0);
                d = shape(coord);
                normal = float2(shape(coord + e.xy) - shape(coord - e.xy), shape(coord + e.yx) - shape(coord - e.yx));
                normal = normal / max(length(normal), 0.0001);
            }

            // Exact symmetric rounded-rectangle SDF for the stronger volume lens.
            // Unlike the legacy smooth corner approximation, the edge distance
            // remains stable as the capsule morphs into a wide panel.
            if (optical > 0.5 && join < 0.5) {
                float rr = min(radii.x, min(size.x, size.y) * 0.5);
                float2 b = abs(p) - (size * 0.5 - float2(rr));
                float2 outside = max(b, float2(0.0));
                float len = length(outside);
                d = len + min(max(b.x, b.y), 0.0) - rr;
                float2 s = sign(p);
                if (len > 0.001) normal = outside / len * s;
                else normal = b.x > b.y ? float2(s.x, 0.0) : float2(0.0, s.y);
            }
            float band = clamp(1.0 + d / max(edge, 1.0), 0.0, 1.0);
            float bend = mix(band * band * band, band * band * (3.0 - 2.0 * band), optical);
            float2 offset = -normal * refraction * bend;
            float rimBand = smoothstep(-rimWidth, 0.0, d);
            float light = clamp(dot(normal, lightDir), 0.0, 1.0);
            float shade = clamp(dot(normal, normalize(float2(0.5, 0.85))), 0.0, 1.0);

            if (overlay > 0.5) {
                half highlight = half(clamp(rim * rimBand * (0.18 + 0.5 * light) + reflection * bend * 0.12 * light, 0.0, 1.0));
                half darken = half(clamp(shadow * bend * 0.06 * shade, 0.0, 1.0));
                return half4(highlight, highlight, highlight, clamp(highlight + darken, 0.0, 1.0));
            }

            half4 color;
            // Broad lens magnification through the center and the original refractive rim.
            // Volume glass preserves the image scale in the center. Only the curved rim bends the source.
            float2 lens = coord - p * float2(0.16, 0.035) * (1.0 - optical) + offset;
            half4 center = image.eval(lens);
            float blur = clamp(size.x * 0.018, 1.0, 4.0);
            // Two samples instead of up to five. Retain the refractive lens,
            // with a subtle softened sample and restrained chromatic tint.
            half4 softened = center;
            if (optical < 0.5) softened = image.eval(lens + float2(blur, -blur));
            color = mix(center, softened, half(0.25 * (1.0 - optical)));
            if (optical > 0.5) {
                // The clear interior needs only one sample. Extra optical taps
                // belong exclusively to the curved edge.
                if (bend > 0.08) {
                    float2 split = normal * min(refraction * 0.035, 1.5) * bend;
                    half4 redSample = image.eval(lens - split);
                    half4 blueSample = image.eval(lens + split);
                    color.r = mix(color.r, redSample.r, half(bend * 0.48));
                    color.b = mix(color.b, blueSample.b, half(bend * 0.48));
                }
            } else {
                color.r = mix(color.r, softened.r, half(dispersion * band));
                color.b = mix(color.b, softened.b, half(dispersion * band));
            }
            // Diffused glass body, with sharper optical refraction only around the bevel.
            if (optical > 0.5 && bodySoftness > 0.001) {
                half4 body = softImage.eval(lens);
                color = mix(color, body, half(bodySoftness * (1.0 - bend)));
            }
            half luma = dot(color.rgb, half3(0.2126, 0.7152, 0.0722));
            color.rgb = clamp(mix(half3(luma), color.rgb, half(saturation)), 0.0, 1.0);
            color.rgb = mix(color.rgb, half3(dim.rgb), half(dim.a));

            half lit = half(clamp(rim * rimBand * (0.18 + 0.5 * light) + reflection * bend * 0.12 * light, 0.0, 1.0));
            half dark = half(clamp(shadow * bend * 0.06 * shade, 0.0, 1.0));
            if (optical > 0.5) {
                float bevel = smoothstep(0.04, 0.58, band) * (1.0 - smoothstep(0.74, 1.0, band));
                float grazing = pow(clamp(abs(dot(normal, lightDir)), 0.0, 1.0), 3.0);
                lit += half(reflection * bevel * (0.025 + 0.13 * grazing));
                dark += half(shadow * bevel * 0.10 * shade);
            }
            color.rgb += half3(lit);
            color.rgb -= half3(dark * color.a);
            color.a = clamp(max(color.a, lit + dark), 0.0, 1.0);
            color.rgb = clamp(color.rgb, 0.0, color.a);
            if (color.a < 0.02) return half4(0.0);
            return color;
        }
    """

    fun create(): RuntimeShader = RuntimeShader(SOURCE).apply {
        // Legacy callers keep their old behavior; optical callers bind a paired blur.
        setInputShader("softImage", android.graphics.LinearGradient(0f,0f,1f,1f,Color.BLACK,Color.BLACK,android.graphics.Shader.TileMode.CLAMP))
        setFloatUniform("bodySoftness",0f)
    }

    fun join(shader: RuntimeShader, join: GlassJoin, offset: Float, scale: Float) {
        val rect = join.rect
        if (rect.isEmpty) return
        val width = rect.width() * scale
        val height = rect.height() * scale
        val radii = join.radii
        val topLeft = radii[0].coerceAtLeast(0f) * scale
        val topRight = radii[2].coerceAtLeast(0f) * scale
        val bottomRight = radii[4].coerceAtLeast(0f) * scale
        val bottomLeft = radii[6].coerceAtLeast(0f) * scale
        val fit = fitScale(width, height, topLeft, topRight, bottomRight, bottomLeft)
        shader.setFloatUniform("join", 1f)
        shader.setFloatUniform("joinOrigin", offset + rect.left * scale, offset + rect.top * scale)
        shader.setFloatUniform("joinSize", width, height)
        shader.setFloatUniform("joinRadii", topLeft * fit, topRight * fit, bottomRight * fit, bottomLeft * fit)
    }

    fun update(
        shader: RuntimeShader,
        originX: Float,
        originY: Float,
        width: Float,
        height: Float,
        radii: FloatArray,
        tint: Int,
        style: LiquidGlassStyle,
        resolution: Float = 1f,
        lightX: Float = GlassLight.defaultX,
        lightY: Float = GlassLight.defaultY,
        optical: Float = 0f
    ) {
        shader.setFloatUniform("lightDir", lightX, lightY)
        val optics=optical.coerceIn(0f,1f)
        shader.setFloatUniform("optical",optics)
        val base = if(optics>.5f) (minOf(width,height)*.27f).coerceAtMost(29f*resolution) else (minOf(width,height)*REFRACTION_RATIO).coerceAtMost(MAX_EDGE_PX*resolution)
        shader.setFloatUniform("origin", originX, originY)
        shader.setFloatUniform("size", width, height)
        val topLeft = radii[0].coerceAtLeast(0f)
        val topRight = radii[1].coerceAtLeast(0f)
        val bottomRight = radii[2].coerceAtLeast(0f)
        val bottomLeft = radii[3].coerceAtLeast(0f)
        val fit = fitScale(width, height, topLeft, topRight, bottomRight, bottomLeft)
        shader.setFloatUniform("radii", topLeft * fit, topRight * fit, bottomRight * fit, bottomLeft * fit)
        shader.setFloatUniform("refraction", base * style.refraction)
        shader.setFloatUniform("edge", base.coerceAtLeast(1f))
        shader.setFloatUniform("dispersion", DISPERSION)
        shader.setFloatUniform("rim", style.rim)
        shader.setFloatUniform("overlay", if (style.overlay) 1f else 0f)
        shader.setFloatUniform("rimWidth", (RIM_WIDTH * resolution).coerceAtLeast(1f))
        shader.setFloatUniform("reflection", style.reflection)
        shader.setFloatUniform("shadow", style.shadow)
        shader.setFloatUniform("saturation", SATURATION)
        shader.setFloatUniform("join", 0f)
        shader.setFloatUniform(
            "dim",
            Color.red(tint) / 255f,
            Color.green(tint) / 255f,
            Color.blue(tint) / 255f,
            Color.alpha(tint) / 255f
        )
    }

    private fun fitScale(width: Float, height: Float, topLeft: Float, topRight: Float, bottomRight: Float, bottomLeft: Float): Float {
        var scale = 1f
        scale = minOf(scale, sideScale(width, topLeft + topRight))
        scale = minOf(scale, sideScale(height, topRight + bottomRight))
        scale = minOf(scale, sideScale(width, bottomRight + bottomLeft))
        scale = minOf(scale, sideScale(height, bottomLeft + topLeft))
        return scale
    }

    private fun sideScale(side: Float, sum: Float): Float = if (sum > side && sum > 0f) side / sum else 1f
}
