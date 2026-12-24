package app.grapheneos.pdfviewer.ui

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.annotation.RequiresApi
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Liquid glass as one picture: every drop is a rounded box in a single distance field, joined by a smooth minimum, so
 * neighbours pour into each other. Inside, the edge bends the page behind it like a thick lens (with a trace of colour split),
 * the tint grows with the brightness behind each pixel (white text stays readable over a white page, a dark page shows through
 * clearly), and the rim catches a light from the top left. [STILL] draws the same shape without a page behind it, as tinted
 * glass; [PANE] gives it a tint of its own and no shadow (cards, sheets, round buttons).
 *
 * Android 13 and later. [AGSL] is the text the AI Browser uses, letter for letter: change it there first, so both apps keep one
 * glass. GlassContrastTest computes the contrast of the writing from the same numbers.
 */
@RequiresApi(33)
internal object GlassShader {
    const val MAX = 8
    /** dp around the drops that the shadow and the light reach. */
    const val REACH = 40f

    const val AGSL = """
uniform shader bg;
uniform float2 org;
uniform float u;
uniform float live;
uniform int n;
uniform float4 P[8];
uniform float4 Q[8];
uniform float D[8];
uniform float4 own;
uniform float2 L;
uniform float T;

float3 box(float2 p, float2 b, float r) {
  float2 q = abs(p) - b + r;
  float2 o = max(q, float2(0.0));
  float len = length(o);
  float2 g = len > 0.0 ? o / len : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
  return float3(min(max(q.x, q.y), 0.0) + len - r, g * float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0));
}
float3 melt(float3 a, float3 b, float k) {
  float h = max(k - abs(a.x - b.x), 0.0) / k;
  float w = a.x < b.x ? 0.5 * h : 1.0 - 0.5 * h;
  return float3(min(a.x, b.x) - h * h * k * 0.25, mix(a.yz, b.yz, w));
}
half4 main(float2 c) {
  float2 p = (c + org) / u;
  float3 m = float3(1000.0, 0.0, 0.0);
  float3 s = float3(1000.0, 0.0, 0.0);
  float sum = 0.0; float dens = 0.0; float glow = 0.0; float lite = 0.0;
  for (int i = 0; i < 8; i++) {
    if (i < n) {
      float3 e = box(p - P[i].xy, P[i].zw, Q[i].x);
      m = melt(m, e, Q[i].y);
      s = melt(s, box(p - P[i].xy - float2(0.0, 8.0), P[i].zw, Q[i].x), Q[i].y);
      float w = exp(-clamp(e.x, -34.0, 60.0) / 7.0);
      sum += w; dens += w * D[i]; glow += w * Q[i].z; lite += w * Q[i].w;
    }
  }
  float d = m.x;
  if (d > 40.0) { return half4(0.0); }
  dens /= sum; glow /= sum; lite /= sum;
  float3 rib = mix(float3(0.31, 0.76, 0.97), float3(0.63, 0.43, 0.98), 0.5 + 0.5 * sin(p.x * 0.017 + p.y * 0.012 - T * 1.6));
  float fade = smoothstep(40.0, 22.0, d);
  float shade = (mix(0.34, 0.17, lite) * exp(-max(s.x, 0.0) / 13.0) + 0.16 * exp(-max(d, 0.0) / 1.1)) * fade * step(-0.5, live);
  float halo = glow * exp(-max(d, 0.0) / 16.0) * 0.55 * fade;
  float4 o = float4(rib * halo * (1.0 - 0.5 * lite), shade + halo * 0.5 * lite);
  if (d < 1.0) {
    float2 g = m.yz / (length(m.yz) + 0.0001);
    float q = 1.0 - clamp(-d / 22.0, 0.0, 1.0);
    float f = dot(g, L);
    float4 v;
    float3 navy = float3(0.078, 0.106, 0.18);
    float3 base = mix(navy, float3(1.0), lite);
    if (live > 0.5) {
      float bend = 30.0 * pow(q, 2.4) * u;
      half4 r1 = bg.eval(c - g * bend * 1.09);
      half4 g1 = bg.eval(c - g * bend);
      half4 b1 = bg.eval(c - g * bend * 0.91);
      float3 b = float3(r1.r, g1.g, b1.b);
      float y = dot(b, float3(0.3, 0.59, 0.11));
      b = clamp(mix(float3(y), b, 1.35), 0.0, 1.0);
      float t = mix(mix(0.44, 0.78, smoothstep(0.15, 0.85, y)), mix(0.80, 0.44, y), lite);
      v = float4(mix(b, base, mix(t, max(t, 0.82), dens)), 1.0);
    } else {
      float a = mix(mix(0.78, 0.80, lite), 0.92, dens);
      v = live < -0.5 ? float4(own.rgb * own.a, own.a) : float4(base * a, a);
    }
    float hi = pow(max(f, 0.0), 2.0) + 0.6 * pow(max(-f, 0.0), 3.0);
    v.rgb *= 1.0 - exp(d / 5.0) * 0.16 * (1.0 - abs(f));
    float shine = clamp(exp(d / 1.25) * (0.16 + hi * 0.85) + exp(d / 7.0) * hi * 0.17, 0.0, 1.0);
    v = v * (1.0 - shine) + shine;
    float band = 0.5 + 0.5 * sin(p.x * 0.028 - p.y * 0.036 + T * 2.1);
    float run = clamp(glow * (0.08 + 0.2 * band) * mix(1.0, 0.7, lite) + glow * exp(d / 8.0) * 0.6, 0.0, 1.0);
    v = mix(v, float4(rib, 1.0), run);
    o = mix(o, v, smoothstep(0.7, -0.7, d * u));
  }
  return half4(o);
}
"""

    const val PANE = -1f
    const val STILL = 0f
    const val LIVE = 1f

    /** Where the light comes from when nobody touches the glass. */
    const val REST_X = -0.55f
    const val REST_Y = -0.83f

    private val pane by lazy { Program() }
    private val panePaint = Paint()

    /**
     * One pane into the px rectangle [left], [top], [right], [bottom] with corners of [radius] px and the tint [own] (ARGB).
     * [px]: pixels per dp. Main thread only: one shader object serves every pane, what it is set to is copied into the picture
     * at the moment of drawing.
     */
    fun pane(c: Canvas, left: Float, top: Float, right: Float, bottom: Float, radius: Float, own: Int, px: Float, glow: Float = 0f, time: Float = 0f) {
        val w = (right - left) / 2 / px
        val h = (bottom - top) / 2 / px
        pane.set(0, (left + right) / 2 / px, (top + bottom) / 2 / px, w, h, min(radius / px, min(w, h)), 0f, glow, 0f, 0f)
        pane.n = 1
        panePaint.shader = pane.ready(px, 0f, 0f, PANE, own, REST_X, REST_Y, time)
        c.drawRect(left, top, right, bottom, panePaint)
    }

    /** The uniforms of [AGSL]: set the bodies (dp), then [ready]. */
    class Program {
        val shader = RuntimeShader(AGSL)
        private val none = LinearGradient(0f, 0f, 1f, 0f, 0, 0, Shader.TileMode.CLAMP)
        private val p = FloatArray(MAX * 4)
        private val q = FloatArray(MAX * 4)
        private val d = FloatArray(MAX)
        var n = 0

        fun set(i: Int, x: Float, y: Float, halfW: Float, halfH: Float, radius: Float, melt: Float, glow: Float, lite: Float, dense: Float) {
            p[i * 4] = x; p[i * 4 + 1] = y; p[i * 4 + 2] = halfW; p[i * 4 + 3] = halfH
            q[i * 4] = radius; q[i * 4 + 1] = max(0.05f, melt)
            q[i * 4 + 2] = glow.coerceIn(0f, 1f); q[i * 4 + 3] = lite.coerceIn(0f, 1f)
            d[i] = dense
        }

        fun ready(px: Float, left: Float, top: Float, mode: Float, own: Int, lx: Float, ly: Float, time: Float): RuntimeShader = shader.apply {
            val m = max(0.001f, hypot(lx, ly))
            if (mode != LIVE) setInputShader("bg", none)
            setFloatUniform("org", left, top)
            setFloatUniform("u", px)
            setFloatUniform("live", mode)
            setIntUniform("n", n)
            setFloatUniform("P", p)
            setFloatUniform("Q", q)
            setFloatUniform("D", d)
            setFloatUniform(
                "own",
                (own shr 16 and 0xFF) / 255f, (own shr 8 and 0xFF) / 255f, (own and 0xFF) / 255f, (own ushr 24) / 255f
            )
            setFloatUniform("L", lx / m, ly / m)
            setFloatUniform("T", time)
        }
    }
}
