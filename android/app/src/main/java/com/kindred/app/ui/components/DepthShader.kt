package com.kindred.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * Turns a flat drawing into something with volume (Foli, the eggs and the buddies).
 *
 * The depth map says how close each point is to you: close parts (nose, paws, tummy) slide further than
 * the ears when it turns, and a light moves over the shape. With [effect]'s sway, the thin far parts
 * (ears, wings, tails) also flutter softly while the body stays put.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class DepthShader {
    private val shader = RuntimeShader(SOURCE)
    private var bound: Bitmap? = null

    fun effect(depth: Bitmap, width: Float, height: Float, x: Float, y: Float, time: Float = 0f, sway: Float = 0f): RenderEffect {
        if (bound !== depth) {
            shader.setInputShader("depth", BitmapShader(depth, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
            shader.setFloatUniform("depthSize", depth.width.toFloat(), depth.height.toFloat())
            bound = depth
        }
        shader.setFloatUniform("size", width, height)
        shader.setFloatUniform("turn", x, y)
        shader.setFloatUniform("sway", time, sway)
        return RenderEffect.createRuntimeShaderEffect(shader, "content")
    }

    private companion object {
        const val SOURCE = """
            uniform shader content;
            uniform shader depth;
            uniform float2 depthSize;
            uniform float2 size;
            uniform float2 turn;
            uniform float2 sway;

            float at(float2 uv) { return depth.eval(uv * depthSize).r; }

            half4 main(float2 p) {
                float2 uv = p / size;
                float d = at(uv);
                float2 shift = turn * (d - 0.22) * size.x * 0.052;
                if (sway.y > 0.0) {
                    float loose = smoothstep(0.40, 0.12, d) * smoothstep(0.96, 0.60, uv.y);
                    shift += float2(sin(sway.x * 2.1 + uv.y * 5.0 + uv.x * 3.0), 0.6 * sin(sway.x * 1.6 + uv.x * 6.0)) * loose * sway.y * size.x;
                }
                float2 q = uv - shift / size;
                half4 c = content.eval(q * size);
                if (c.a < 0.004) return c;

                float e = 0.014;
                float2 slope = float2(at(q + float2(e, 0)) - at(q - float2(e, 0)), at(q + float2(0, e)) - at(q - float2(0, e)));
                float3 n = normalize(float3(-slope * 2.6, 1.0));
                float3 light = normalize(float3(-0.42 + turn.x * 0.85, -0.62 + turn.y * 0.6, 0.80));
                float lit = dot(n, light);
                float shade = 1.0 + (lit - 0.72) * 0.34;
                float shine = pow(max(dot(reflect(-light, n), float3(0.0, 0.0, 1.0)), 0.0), 26.0) * 0.16 * smoothstep(0.35, 0.7, d);
                float rim = smoothstep(0.10, 0.55, n.x) * 0.16;

                float3 rgb = float3(c.rgb) * shade;
                rgb += (shine * float3(1.0, 0.93, 0.86) + rim * float3(1.0, 0.55, 0.62)) * c.a;
                return half4(half3(clamp(rgb, 0.0, float(c.a))), c.a);
            }
        """
    }
}
