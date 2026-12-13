// v21: picture and video adjustments (light, colour, curves, vignette, grain, sharpen), shared by the
// editor preview, the photo export (CPU) and the video export (GPU). One set of numbers for all three.
package com.Passkalchannel

import android.graphics.Bitmap
import android.graphics.Color
import android.opengl.GLES20
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Tone curves: 0 = all channels, 1 = red, 2 = green, 3 = blue. Each is a list of (x, y) points in 0..1. */
class Curves {
    val pts: Array<MutableList<FloatArray>> = Array(4) { mutableListOf(floatArrayOf(0f, 0f), floatArrayOf(1f, 1f)) }

    fun identity(): Boolean = pts.all { l -> l.all { abs(it[0] - it[1]) < 0.002f } }

    /** v35: all four curves back to straight lines. */
    fun reset() {
        for (i in 0..3) {
            pts[i].clear()
            pts[i].add(floatArrayOf(0f, 0f))
            pts[i].add(floatArrayOf(1f, 1f))
        }
    }

    fun copy(): Curves = Curves().also { c -> for (i in 0..3) { c.pts[i].clear(); pts[i].forEach { c.pts[i].add(floatArrayOf(it[0], it[1])) } } }

    /** Monotone cubic through the points (Fritsch-Carlson), so the curve never overshoots. */
    fun eval(ch: Int, x: Float): Float {
        val p = pts[ch].sortedBy { it[0] }
        if (p.size < 2) return x
        if (x <= p[0][0]) return p[0][1].coerceIn(0f, 1f)
        if (x >= p.last()[0]) return p.last()[1].coerceIn(0f, 1f)
        val n = p.size
        val d = FloatArray(n - 1) { i -> (p[i + 1][1] - p[i][1]) / max(1e-4f, p[i + 1][0] - p[i][0]) }
        val m = FloatArray(n)
        m[0] = d[0]
        m[n - 1] = d[n - 2]
        for (i in 1 until n - 1) m[i] = if (d[i - 1] * d[i] <= 0f) 0f else (d[i - 1] + d[i]) / 2f
        for (i in 0 until n - 1) {
            if (abs(d[i]) < 1e-6f) { m[i] = 0f; m[i + 1] = 0f; continue }
            val a = m[i] / d[i]
            val b = m[i + 1] / d[i]
            val s = a * a + b * b
            if (s > 9f) {
                val t = 3f / sqrt(s)
                m[i] = t * a * d[i]
                m[i + 1] = t * b * d[i]
            }
        }
        var k = 0
        while (k < n - 2 && x > p[k + 1][0]) k++
        val h = max(1e-4f, p[k + 1][0] - p[k][0])
        val t = (x - p[k][0]) / h
        val t2 = t * t
        val t3 = t2 * t
        val y = (2 * t3 - 3 * t2 + 1) * p[k][1] + (t3 - 2 * t2 + t) * h * m[k] + (-2 * t3 + 3 * t2) * p[k + 1][1] + (t3 - t2) * h * m[k + 1]
        return y.coerceIn(0f, 1f)
    }

    /** 256 x 1 RGBA table: each colour goes through its own curve after the "all" curve. */
    fun lut(): ByteArray {
        val out = ByteArray(256 * 4)
        for (i in 0 until 256) {
            val all = eval(0, i / 255f)
            out[i * 4] = (eval(1, all) * 255f + 0.5f).toInt().toByte()
            out[i * 4 + 1] = (eval(2, all) * 255f + 0.5f).toInt().toByte()
            out[i * 4 + 2] = (eval(3, all) * 255f + 0.5f).toInt().toByte()
            out[i * 4 + 3] = 255.toByte()
        }
        return out
    }

    fun toJson(): JSONArray = JSONArray().also { a -> pts.forEach { l -> a.put(JSONArray().also { j -> l.forEach { j.put(it[0].toDouble()).put(it[1].toDouble()) } }) } }

    companion object {
        fun from(a: JSONArray?): Curves {
            val c = Curves()
            if (a == null) return c
            for (i in 0 until min(4, a.length())) {
                val j = a.optJSONArray(i) ?: continue
                val l = mutableListOf<FloatArray>()
                var k = 0
                while (k + 1 < j.length() && l.size < 8) {
                    l.add(floatArrayOf(j.optDouble(k).toFloat().coerceIn(0f, 1f), j.optDouble(k + 1).toFloat().coerceIn(0f, 1f)))
                    k += 2
                }
                if (l.size >= 2) { c.pts[i].clear(); c.pts[i].addAll(l) }
            }
            return c
        }
    }
}

/** Every adjustment slider. 0 means "untouched" for all of them. */
class FxState(
    var enhance: Float = 0f,
    var exposure: Float = 0f,
    var contrast: Float = 0f,
    var saturation: Float = 0f,
    var warmth: Float = 0f,
    var fade: Float = 0f,
    var highlights: Float = 0f,
    var shadows: Float = 0f,
    var vignette: Float = 0f,
    var grain: Float = 0f,
    var sharpen: Float = 0f,
    var tintShadow: Int = 0,
    var tintHighlight: Int = 0,
    var curves: Curves = Curves(),
) {
    fun plain(): Boolean = enhance == 0f && exposure == 0f && contrast == 0f && saturation == 0f && warmth == 0f && fade == 0f &&
        highlights == 0f && shadows == 0f && vignette == 0f && grain == 0f && sharpen == 0f && tintShadow == 0 && tintHighlight == 0 && curves.identity()

    fun copy(): FxState = FxState(enhance, exposure, contrast, saturation, warmth, fade, highlights, shadows, vignette, grain, sharpen, tintShadow, tintHighlight, curves.copy())

    fun toJson(): JSONObject = JSONObject().put("en", enhance.toDouble()).put("ex", exposure.toDouble()).put("co", contrast.toDouble())
        .put("sa", saturation.toDouble()).put("wa", warmth.toDouble()).put("fa", fade.toDouble()).put("hi", highlights.toDouble())
        .put("sh", shadows.toDouble()).put("vi", vignette.toDouble()).put("gr", grain.toDouble()).put("sp", sharpen.toDouble())
        .put("ts", tintShadow).put("th", tintHighlight).put("cu", curves.toJson())

    companion object {
        private fun f(o: JSONObject, k: String, lo: Float) = o.optDouble(k, 0.0).toFloat().coerceIn(lo, 1f)

        fun from(o: JSONObject?): FxState {
            if (o == null) return FxState()
            return FxState(f(o, "en", 0f), f(o, "ex", -1f), f(o, "co", -1f), f(o, "sa", -1f), f(o, "wa", -1f), f(o, "fa", 0f),
                f(o, "hi", -1f), f(o, "sh", -1f), f(o, "vi", 0f), f(o, "gr", 0f), f(o, "sp", 0f), o.optInt("ts"), o.optInt("th"), Curves.from(o.optJSONArray("cu")))
        }
    }
}

/** The final numbers fed to the shader (and to the CPU version), from the sliders plus the older video sliders. */
class FxUniforms(fx: FxState, bright: Float = 0f, contrastMul: Float = 1f, satMul: Float = 1f) {
    val b = bright + fx.exposure * 0.25f
    val c = contrastMul * (1f + fx.contrast * 0.5f) * (1f + 0.15f * fx.enhance)
    val s = satMul * (1f + fx.saturation) * (1f + 0.25f * fx.enhance)
    val warm = fx.warmth
    val fade = fx.fade
    val hi = fx.highlights
    val sh = fx.shadows + 0.25f * fx.enhance
    val vig = fx.vignette
    val grain = fx.grain
    val sharp = fx.sharpen
    val tintS = fx.tintShadow
    val tintH = fx.tintHighlight
    val curves = !fx.curves.identity()
}

object FxShader {
    const val VERTEX = "uniform mat4 uST;attribute vec4 aPos;attribute vec4 aTex;varying vec2 vTex;varying vec2 vUv;" +
        "void main(){gl_Position=aPos;vTex=(uST*aTex).xy;vUv=vec2(aPos.x*0.5+0.5,aPos.y*0.5+0.5);}"

    private const val BODY = "uniform sampler2D uLut;uniform float uB;uniform float uC;uniform float uS;uniform float uWarm;uniform float uFade;" +
        "uniform float uHi;uniform float uSh;uniform float uVig;uniform float uGrain;uniform float uSharp;uniform float uTime;uniform float uCurve;" +
        "uniform vec2 uTexel;uniform vec4 uTintS;uniform vec4 uTintH;" +
        "float lum(vec3 c){return dot(c,vec3(0.299,0.587,0.114));}" +
        "float rnd(vec2 p){return fract(sin(dot(p,vec2(12.9898,78.233))+uTime)*43758.5453);}" +
        "void main(){vec3 c=PICK(vTex);" +
        "if(uSharp>0.0){vec3 n=PICK(vTex+vec2(uTexel.x,0.0))+PICK(vTex-vec2(uTexel.x,0.0))+PICK(vTex+vec2(0.0,uTexel.y))+PICK(vTex-vec2(0.0,uTexel.y));c=c+(c*4.0-n)*uSharp*0.5;}" +
        "c=c+uB;c=(c-0.5)*uC+0.5;float l=lum(c);" +
        "c=c+uSh*(1.0-smoothstep(0.0,0.55,l))*0.3;c=c+uHi*smoothstep(0.45,1.0,l)*0.3;" +
        "c=mix(vec3(lum(c)),c,uS);c.r=c.r+uWarm*0.08;c.b=c.b-uWarm*0.08;l=lum(c);" +
        "c=mix(c,c*uTintS.rgb*1.6,uTintS.a*(1.0-l)*0.6);c=mix(c,c*uTintH.rgb*1.3,uTintH.a*l*0.6);" +
        "c=c*(1.0-uFade*0.3)+uFade*0.12;c=clamp(c,0.0,1.0);" +
        "if(uCurve>0.5){c=vec3(texture2D(uLut,vec2(c.r,0.5)).r,texture2D(uLut,vec2(c.g,0.5)).g,texture2D(uLut,vec2(c.b,0.5)).b);}" +
        "float d=distance(vUv,vec2(0.5));c=c*(1.0-uVig*smoothstep(0.3,0.85,d)*0.85);" +
        "c=c+(rnd(vUv*517.0)-0.5)*uGrain*0.16;gl_FragColor=vec4(clamp(c,0.0,1.0),1.0);}"

    const val FRAG_OES = "#extension GL_OES_EGL_image_external : require\nprecision mediump float;varying vec2 vTex;varying vec2 vUv;" +
        "uniform samplerExternalOES sTex;\n#define PICK(p) texture2D(sTex,p).rgb\n" + BODY

    const val FRAG_2D = "precision mediump float;varying vec2 vTex;varying vec2 vUv;uniform sampler2D sTex;\n#define PICK(p) texture2D(sTex,p).rgb\n" + BODY

    /** Makes the 256x1 curve table texture; returns its id (0 when curves are untouched). */
    fun lutTexture(fx: FxState): Int {
        if (fx.curves.identity()) return 0
        val t = IntArray(1)
        GLES20.glGenTextures(1, t, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        val buf = java.nio.ByteBuffer.allocateDirect(256 * 4).put(fx.curves.lut())
        buf.position(0)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 256, 1, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        return t[0]
    }

    private fun tint(c: Int): FloatArray = if (c == 0) floatArrayOf(1f, 1f, 1f, 0f) else floatArrayOf(Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f, 1f)

    /** Sets every uniform of [program]. The picture is on unit 0, the curve table on unit 1. */
    fun bind(program: Int, u: FxUniforms, lutTex: Int, texelW: Float, texelH: Float, time: Float) {
        fun loc(n: String) = GLES20.glGetUniformLocation(program, n)
        GLES20.glUniform1i(loc("sTex"), 0)
        GLES20.glUniform1f(loc("uB"), u.b)
        GLES20.glUniform1f(loc("uC"), u.c)
        GLES20.glUniform1f(loc("uS"), u.s)
        GLES20.glUniform1f(loc("uWarm"), u.warm)
        GLES20.glUniform1f(loc("uFade"), u.fade)
        GLES20.glUniform1f(loc("uHi"), u.hi)
        GLES20.glUniform1f(loc("uSh"), u.sh)
        GLES20.glUniform1f(loc("uVig"), u.vig)
        GLES20.glUniform1f(loc("uGrain"), u.grain)
        GLES20.glUniform1f(loc("uSharp"), u.sharp)
        GLES20.glUniform1f(loc("uTime"), time)
        GLES20.glUniform2f(loc("uTexel"), texelW, texelH)
        val ts = tint(u.tintS)
        val th = tint(u.tintH)
        GLES20.glUniform4f(loc("uTintS"), ts[0], ts[1], ts[2], ts[3])
        GLES20.glUniform4f(loc("uTintH"), th[0], th[1], th[2], th[3])
        GLES20.glUniform1f(loc("uCurve"), if (lutTex != 0) 1f else 0f)
        // The curve table always sits on unit 1. Left on its default (unit 0) it shares the unit with the video's
        // external texture, two sampler types on one unit: the draw is rejected and the picture comes out black.
        GLES20.glUniform1i(loc("uLut"), 1)
        if (lutTex != 0) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTex)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        }
    }
}

/** The same maths on the CPU, for photos (and the still preview). Works on a mutable ARGB_8888 copy. */
object FxCpu {
    fun apply(src: Bitmap, fx: FxState): Bitmap {
        if (fx.plain()) return src
        val u = FxUniforms(fx)
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val lut = if (u.curves) fx.curves.lut() else null
        val out = IntArray(w * h)
        val ts = if (u.tintS == 0) null else floatArrayOf(Color.red(u.tintS) / 255f, Color.green(u.tintS) / 255f, Color.blue(u.tintS) / 255f)
        val th = if (u.tintH == 0) null else floatArrayOf(Color.red(u.tintH) / 255f, Color.green(u.tintH) / 255f, Color.blue(u.tintH) / 255f)
        val rnd = java.util.Random(7)
        fun ch(p: Int, s: Int) = ((p shr s) and 0xff) / 255f
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val p = px[i]
            var r = ch(p, 16)
            var g = ch(p, 8)
            var b = ch(p, 0)
            if (u.sharp > 0f && x > 0 && y > 0 && x < w - 1 && y < h - 1) {
                val n0 = px[i - 1]
                val n1 = px[i + 1]
                val n2 = px[i - w]
                val n3 = px[i + w]
                r += (r * 4f - ch(n0, 16) - ch(n1, 16) - ch(n2, 16) - ch(n3, 16)) * u.sharp * 0.5f
                g += (g * 4f - ch(n0, 8) - ch(n1, 8) - ch(n2, 8) - ch(n3, 8)) * u.sharp * 0.5f
                b += (b * 4f - ch(n0, 0) - ch(n1, 0) - ch(n2, 0) - ch(n3, 0)) * u.sharp * 0.5f
            }
            r = (r + u.b - 0.5f) * u.c + 0.5f
            g = (g + u.b - 0.5f) * u.c + 0.5f
            b = (b + u.b - 0.5f) * u.c + 0.5f
            var l = 0.299f * r + 0.587f * g + 0.114f * b
            val shl = u.sh * (1f - smooth(0f, 0.55f, l)) * 0.3f + u.hi * smooth(0.45f, 1f, l) * 0.3f
            r += shl; g += shl; b += shl
            l = 0.299f * r + 0.587f * g + 0.114f * b
            r = l + (r - l) * u.s
            g = l + (g - l) * u.s
            b = l + (b - l) * u.s
            r += u.warm * 0.08f
            b -= u.warm * 0.08f
            l = 0.299f * r + 0.587f * g + 0.114f * b
            if (ts != null) { val k = (1f - l) * 0.6f; r += (r * ts[0] * 1.6f - r) * k; g += (g * ts[1] * 1.6f - g) * k; b += (b * ts[2] * 1.6f - b) * k }
            if (th != null) { val k = l * 0.6f; r += (r * th[0] * 1.3f - r) * k; g += (g * th[1] * 1.3f - g) * k; b += (b * th[2] * 1.3f - b) * k }
            r = r * (1f - u.fade * 0.3f) + u.fade * 0.12f
            g = g * (1f - u.fade * 0.3f) + u.fade * 0.12f
            b = b * (1f - u.fade * 0.3f) + u.fade * 0.12f
            var ri = (r.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            var gi = (g.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            var bi = (b.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            if (lut != null) {
                ri = lut[ri * 4].toInt() and 0xff
                gi = lut[gi * 4 + 1].toInt() and 0xff
                bi = lut[bi * 4 + 2].toInt() and 0xff
            }
            var k = 1f
            if (u.vig > 0f) {
                val dx = x.toFloat() / w - 0.5f
                val dy = y.toFloat() / h - 0.5f
                k = 1f - u.vig * smooth(0.3f, 0.85f, sqrt(dx * dx + dy * dy)) * 0.85f
            }
            val gn = if (u.grain > 0f) (rnd.nextFloat() - 0.5f) * u.grain * 0.16f * 255f else 0f
            ri = (ri * k + gn).toInt().coerceIn(0, 255)
            gi = (gi * k + gn).toInt().coerceIn(0, 255)
            bi = (bi * k + gn).toInt().coerceIn(0, 255)
            out[i] = (p and 0xff000000.toInt()) or (ri shl 16) or (gi shl 8) or bi
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { setPixels(out, 0, w, 0, 0, w, h) }
    }

    private fun smooth(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
