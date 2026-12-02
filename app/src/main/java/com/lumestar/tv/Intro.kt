package com.lumestar.tv

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.res.ResourcesCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Roteiro da abertura (tempos em segundos), sorteado uma vez com semente fixa.
 * O mesmo roteiro alimenta a imagem e o som, então os estalos batem com o plasma.
 */
class IntroPlan {
    companion object {
        const val TB = 4.7      // big bang
        const val NAME = 5.15   // as letras chegam em fragmentos, uma de cada vez (janela maior para ver letra por letra)
        const val INTERF = 6.6  // fragmentos juntos: o nome inteiro surge com a interferência
        const val BLACK = 8.6   // apagão
        const val END = 9.0     // abre o app pelo buraco de minhoca
    }

    class Star(val x: Float, val y: Float, val r: Float, val p: Float)
    class Bolt(val t: Double, val life: Double, val pts: FloatArray) // pts em unidades de R, ângulo já aplicado (x,y alternados)
    class Blob(val t: Double, val ang: Float, val vx: Float, val vy: Float, val life: Float, val violet: Boolean)
    class Spark(val vx: Float, val vy: Float, val life: Float, val col: Int, val w: Float)
    class Arc(val t: Double, val life: Double, val a: Int, val b: Int, val fa: FloatArray, val ang: Float, val len: Float, val amp: Float, val seed: Float, val hue: Float, val sound: Boolean)

    private val rnd = Random(2026)
    private fun rf(a: Float, b: Float) = a + rnd.nextFloat() * (b - a)

    val stars = List(354) { Star(rnd.nextFloat() * 1280, rnd.nextFloat() * 720, rnd.nextFloat() * 1.3f + 0.2f, rnd.nextFloat() * 6) }
    val stars2 = List(542) { Star(rnd.nextFloat() * 1280, rnd.nextFloat() * 720, rnd.nextFloat() * 1.3f + 0.2f, rnd.nextFloat() * 6) }

    val holeBolts = ArrayList<Double>()
    val bolts = ArrayList<Bolt>()
    val blobs = ArrayList<Blob>()
    val sparks: List<Spark>
    val arcs = ArrayList<Arc>()
    val tendrils = List(10) { List(6) { k -> floatArrayOf((k / 6f * 2 * PI).toFloat() + rnd.nextFloat() * 0.6f, rf(30f, 70f)) } }
    val letterSeed = List(10) { rnd.nextFloat() * 9 }

    init {
        // raios do disco do buraco negro (antes do big bang)
        var t = 0.8
        while (t < 4.5) {
            val rate = if (t > 3.6) 9.0 else 4.2
            t += -kotlin.math.ln(1 - rnd.nextDouble()) / rate
            if (t >= 4.5) break
            val a = rnd.nextDouble() * PI * 2
            val len = 0.7 + rnd.nextDouble() * 1.1
            val pts = FloatArray(18)
            for (i in 0..8) {
                val rr = 1.04 + len * i / 8
                val j = if (i == 0) 0.0 else (rnd.nextDouble() - 0.5) * 0.22
                pts[i * 2] = (cos(a) * rr - sin(a) * j).toFloat()
                pts[i * 2 + 1] = ((sin(a) * rr + cos(a) * j) * 0.75).toFloat()
            }
            bolts.add(Bolt(t, 0.16 + rnd.nextDouble() * 0.12, pts))
            if (holeBolts.isEmpty() || t - holeBolts.last() > 0.12) holeBolts.add(t)
        }
        // bolhas de plasma que escapam do disco
        t = 0.6
        while (t < 3.8) {
            t += 1.0 / 14 * (0.5 + rnd.nextDouble())
            val a = rnd.nextFloat() * 2 * PI.toFloat()
            blobs.add(Blob(t, a, cos(a) * rf(18f, 48f), sin(a) * rf(14f, 38f), rf(1.2f, 2.2f), rnd.nextBoolean()))
        }
        val cols = intArrayOf(0xFFFFFF, 0x96BEFF, 0xBEA0FF, 0xFFD696, 0x78E6FF)
        sparks = List(560) { i ->
            val a = rnd.nextDouble() * PI * 2
            val sp = rnd.nextDouble().pow(0.55) * (480 + rnd.nextDouble() * 420)
            Spark((cos(a) * sp).toFloat(), (sin(a) * sp).toFloat(), rf(1.3f, 3.5f), cols[i % cols.size], rf(0.7f, 2.9f))
        }
        // plasma que nasce das próprias letras (sem raios caindo)
        var lastSound = 0.0
        t = 6.6
        while (t < 8.55) {
            t += 1.0 / 60
            if (rnd.nextFloat() >= 0.16f) continue
            val i = rnd.nextInt(10)
            val between = rnd.nextFloat() < 0.45f && i < 9
            val snd = t - lastSound > 0.35
            if (snd) lastSound = t
            arcs.add(
                if (between) Arc(t, rf(0.45f, 0.85f).toDouble(), i, i + 1, floatArrayOf(rf(.3f, .8f), rf(.25f, .75f), rf(.2f, .7f), rf(.25f, .75f)), 0f, 0f, rf(5f, 11f), rnd.nextFloat() * 9, rf(250f, 300f), snd)
                else Arc(t, rf(0.4f, 0.8f).toDouble(), i, -1, floatArrayOf(rf(.2f, .8f), rf(.15f, .85f), 0f, 0f), rnd.nextFloat() * 2 * PI.toFloat(), rf(25f, 75f), rf(4f, 8f), rnd.nextFloat() * 9, rf(200f, 290f), snd)
            )
        }
    }
}

/** HSL (graus, 0..1, 0..1) para cor ARGB com transparência a. */
fun hsla(h: Float, s: Float, l: Float, a: Float): Int {
    val c = (1 - kotlin.math.abs(2 * l - 1)) * s
    val hp = ((h % 360f) + 360f) % 360f / 60f
    val x = c * (1 - kotlin.math.abs(hp % 2 - 1))
    val (r1, g1, b1) = when {
        hp < 1 -> Triple(c, x, 0f); hp < 2 -> Triple(x, c, 0f); hp < 3 -> Triple(0f, c, x)
        hp < 4 -> Triple(0f, x, c); hp < 5 -> Triple(x, 0f, c); else -> Triple(c, 0f, x)
    }
    val m = l - c / 2
    return argb(a, r1 + m, g1 + m, b1 + m)
}

fun argb(a: Float, r: Float, g: Float, b: Float): Int =
    ((a.coerceIn(0f, 1f) * 255).toInt() shl 24) or ((r.coerceIn(0f, 1f) * 255).toInt() shl 16) or ((g.coerceIn(0f, 1f) * 255).toInt() shl 8) or (b.coerceIn(0f, 1f) * 255).toInt()

fun rgba(rgb: Int, a: Float): Int = ((a.coerceIn(0f, 1f) * 255).toInt() shl 24) or (rgb and 0xFFFFFF)

/** Desenhos compartilhados pela abertura e pelo buraco de minhoca. */
object Space {
    val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    val add = PorterDuffXfermode(PorterDuff.Mode.ADD)
    private val path = Path()

    fun radial(c: Canvas, x: Float, y: Float, r: Float, colors: IntArray, stops: FloatArray?, additive: Boolean = false) {
        if (r <= 0.5f) return
        fill.shader = RadialGradient(x, y, r, colors, stops, Shader.TileMode.CLAMP)
        fill.xfermode = if (additive) add else null
        c.drawCircle(x, y, r, fill)
        fill.shader = null; fill.xfermode = null
    }

    /** Disco de acreção achatado (metade de trás ou da frente), como no simulador. */
    fun disk(c: Canvas, cx: Float, cy: Float, R: Float, t: Float, front: Boolean, spin: Float, s: Float) {
        c.save()
        c.translate(cx, cy)
        if (front) c.clipRect(-R * 4, 0f, R * 4, R * 4)
        c.scale(1f, 0.27f)
        val r1 = R * 3.3f; val p0 = 1.05f / 3.3f
        fun st(v: Float) = p0 + v * (1 - p0)
        fill.shader = RadialGradient(0f, 0f, r1,
            intArrayOf(0, 0, argb(.95f, 1f, .965f, .91f), argb(.85f, .784f, .686f, 1f), argb(.42f, .353f, .549f, 1f), argb(0f, .157f, .235f, .627f)),
            floatArrayOf(0f, p0 - 0.001f, st(0f), st(.16f), st(.45f), 1f), Shader.TileMode.CLAMP)
        c.drawCircle(0f, 0f, r1, fill)
        fill.shader = null
        fill.xfermode = add
        for (i in 0 until 90) {
            val rr = R * (1.25f + ((i * 37) % 100) / 100f * 1.9f)
            val a = i * 2.39f + t * (1.4f / (rr / R)) * spin
            fill.color = rgba(0xFFFAF0, .25f + ((i * 13) % 10) / 22f)
            c.drawCircle(cos(a) * rr, sin(a) * rr, (1.4f + (i % 3)) * s, fill)
        }
        fill.xfermode = null
        c.restore()
    }


    /**
     * Cor do disco: branco por dentro, lilás claro, lilás e violeta escuro por fora (luz lilás puxada pro branco).
     * [d] é o Doppler: > 1 vem na nossa direção (mais branco), < 1 se afasta (mais violeta e escuro).
     */
    private fun corDisco(f: Float, a: Float, d: Float = 1f): Int {
        // só luz branca (pedido de 20/11): branco puro perto do horizonte até cinza frio na borda
        val v = 1f - .62f * f
        val r = v; val g = v; val b = min(1f, v + .03f)
        return argb(a.coerceIn(0f, 1f), r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f))
    }

    // ---------- disco de acreção em textura: gerado uma vez, depois só gira (leve até no Fire TV) ----------
    @Volatile private var texDisco: android.graphics.Bitmap? = null
    @Volatile private var texLente: android.graphics.Bitmap? = null
    @Volatile private var texDoppler: android.graphics.Bitmap? = null
    private val pTex = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val rTex = android.graphics.RectF()
    private const val RIN_DISCO = 1.25f / 4.6f   // borda interna perto da sombra (sem faixa preta entre o disco e a esfera)

    /** Gera as texturas do disco (chamar fora da thread de desenho; ~0,1–0,3 s no aparelho mais fraco). */
    fun prepararDisco() {
        // texturas menores e desfocadas: o disco fica "modelado" (gás), não geométrico, e pesa menos para desenhar
        if (texDisco == null) texDisco = gerarDisco(256, RIN_DISCO)
        if (texLente == null) texLente = gerarDisco(256, .5f)
        if (texDoppler == null) texDoppler = gerarDoppler(128, RIN_DISCO)
    }

    /**
     * Disco visto de cima: branco por dentro, lilás e violeta por fora (as cores de sempre), com faixas em espiral
     * logarítmica. Girando, a espiral parece escoar para dentro, como a boca de um furacão.
     */
    private fun gerarDisco(n: Int, rin: Float): android.graphics.Bitmap {
        val px = IntArray(n * n)
        for (j in 0 until n) for (i in 0 until n) {
            val x = (i + .5f) / n * 2 - 1; val y = (j + .5f) / n * 2 - 1
            val r = hypot(x, y)
            if (r < rin || r >= 1f) continue
            val f = (r - rin) / (1 - rin)
            val phi = kotlin.math.atan2(y, x) + 2.6f * kotlin.math.ln(r)
            val lr = kotlin.math.ln(r)
            val tur = .5f + .5f * (.65f * sin(5 * phi + .7f) + .35f * sin(9 * phi + 13 * lr + 1.1f))
            val a = (1 - f).pow(1.1f) * (.55f + .45f * tur) * min(1f, (r - rin) / .035f) * min(1f, (1 - r) / .25f).pow(1.5f)
            px[j * n + i] = corDisco(f, a)
        }
        desfocar(px, n, 3); desfocar(px, n, 3)
        return android.graphics.Bitmap.createBitmap(px, n, n, android.graphics.Bitmap.Config.ARGB_8888)
    }

    /** Desfoque de caixa (horizontal + vertical) nos 4 canais, feito uma vez ao gerar a textura. */
    private fun desfocar(px: IntArray, n: Int, r: Int) {
        val tmp = IntArray(n * n)
        fun passo(src: IntArray, dst: IntArray, dx: Int, dy: Int) {
            for (j in 0 until n) for (i in 0 until n) {
                var a = 0; var rr = 0; var g = 0; var b = 0; var k = 0
                for (d in -r..r) {
                    val x = i + d * dx; val y = j + d * dy
                    if (x < 0 || y < 0 || x >= n || y >= n) continue
                    val p = src[y * n + x]
                    a += p ushr 24; rr += (p shr 16) and 255; g += (p shr 8) and 255; b += p and 255; k++
                }
                dst[j * n + i] = ((a / k) shl 24) or ((rr / k) shl 16) or ((g / k) shl 8) or (b / k)
            }
        }
        passo(px, tmp, 1, 0); passo(tmp, px, 0, 1)
    }

    /** Brilho extra do lado que vem na nossa direção (esquerda). Fica parado na tela enquanto o disco gira. */
    private fun gerarDoppler(n: Int, rin: Float): android.graphics.Bitmap {
        val px = IntArray(n * n)
        for (j in 0 until n) for (i in 0 until n) {
            val x = (i + .5f) / n * 2 - 1; val y = (j + .5f) / n * 2 - 1
            val r = hypot(x, y)
            if (r < rin || r >= 1f) continue
            val f = (r - rin) / (1 - rin)
            val g = max(0f, -x / r).pow(1.3f)
            val a = (1 - f).pow(1.4f) * min(1f, (r - rin) / .03f) * min(1f, (1 - r) / .3f) * g
            px[j * n + i] = argb(a, 1f, .97f, 1f)
        }
        return android.graphics.Bitmap.createBitmap(px, n, n, android.graphics.Bitmap.Config.ARGB_8888)
    }

    /** Uma camada do disco: textura de raio [ro] achatada por [ys], girada [graus], só na metade de cima ou de baixo. */
    private fun camada(c: Canvas, b: android.graphics.Bitmap?, cx: Float, cy: Float, ro: Float, ys: Float, graus: Float, cima: Boolean, a: Float) {
        if (b == null || a <= 0f) return
        c.save()
        if (cima) c.clipRect(cx - ro, cy - ro, cx + ro, cy) else c.clipRect(cx - ro, cy, cx + ro, cy + ro)
        c.translate(cx, cy); c.scale(1f, ys); if (graus != 0f) c.rotate(graus)
        rTex.set(-ro, -ro, ro, ro)
        pTex.alpha = (a.coerceIn(0f, 1f) * 255).toInt(); pTex.xfermode = add
        c.drawBitmap(b, null, rTex, pTex)
        c.restore()
    }

    /**
     * Buraco negro: sombra preta sem superfície, anel de fótons fino e nítido, halo ofuscado em volta,
     * disco de acreção achatado girando de lado (o lado esquerdo vem na nossa direção e brilha mais)
     * e a parte de trás do disco dobrada pela gravidade por cima e por baixo da sombra (lente gravitacional).
     */
    fun blackHole(c: Canvas, cx: Float, cy: Float, R: Float, t: Float, spin: Float, s: Float) {
        if (R <= 0.5f) return
        // sem as texturas prontas sobrariam só os anéis e o halo (o "desenho geométrico"): nesse caso não desenha nada
        if (texDisco == null || texLente == null) return
        val s = min(s, R / 86f)   // linhas finas acompanham o tamanho: no fim, nada de anel sobrando no meio
        val ys = .14f
        val g = -(t * 2.6f * spin) * 57.29578f                // giro rápido do disco (graus): tira a nitidez das faixas
        val gl = g * 1.4f
        // sem névoa em volta (pedido de 20/11): fundo escuro e profundo; a única luz é a dos anéis e do disco branco
        // disco de trás e as imagens dobradas pela gravidade
        camada(c, texDisco, cx, cy, R * 4.6f, ys, g, true, .42f)
        camada(c, texDoppler, cx, cy, R * 4.6f, ys, 0f, true, .32f)
        camada(c, texLente, cx, cy, R * 2.05f, .88f, gl, true, .62f)
        camada(c, texLente, cx, cy, R * 1.45f, .93f, gl, false, .62f)
        // sombra funda e nítida (sem borda ofuscada)
        fill.xfermode = null; fill.color = 0xFF000000.toInt(); c.drawCircle(cx, cy, R * 1.015f, fill)
        // anéis do horizonte de eventos: luz branca e nítida
        stroke.xfermode = add
        stroke.strokeWidth = 1.8f * s; stroke.color = argb(.95f, 1f, 1f, 1f); c.drawCircle(cx, cy, R * 1.025f, stroke)
        stroke.strokeWidth = .8f * s; stroke.color = argb(.45f, 1f, 1f, 1f); c.drawCircle(cx, cy, R * 1.065f, stroke)
        stroke.xfermode = null
        // disco da frente passando na frente da sombra
        camada(c, texDisco, cx, cy, R * 4.6f, ys, g, false, .42f)
        camada(c, texDoppler, cx, cy, R * 4.6f, ys, 0f, false, .32f)
    }

    /** Filamento de plasma ondulado entre dois pontos (vem do próprio objeto, não do céu). */
    fun plasma(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, amp: Float, t: Float, seed: Float, a: Float, w: Float, hue: Float) {
        if (a <= 0.01f) return
        val n = 26
        val dx = x2 - x1; val dy = y2 - y1
        val len = max(1f, hypot(dx, dy)); val nx = -dy / len; val ny = dx / len
        path.reset()
        for (i in 0..n) {
            val u = i.toFloat() / n
            val env = sin(PI.toFloat() * u)
            val o = env * amp * (sin(u * 7 + t * 9 + seed) * .6f + sin(u * 17 - t * 13 + seed * 2.3f) * .3f + sin(u * 31 + t * 21 + seed * .7f) * .15f)
            val x = x1 + dx * u + nx * o; val y = y1 + dy * u + ny * o
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        stroke.xfermode = add
        stroke.strokeWidth = w * 4; stroke.color = hsla(hue, .9f, .62f, a * .09f); c.drawPath(path, stroke)
        stroke.strokeWidth = w * 2; stroke.color = hsla(hue, .95f, .72f, a * .32f); c.drawPath(path, stroke)
        stroke.strokeWidth = w * .8f; stroke.color = rgba(0xFFFFFF, a * .75f); c.drawPath(path, stroke)
        stroke.xfermode = null
    }

    /** Estrelas em lotes: 5 brilhos x 2 tamanhos = 10 chamadas de desenho por quadro. */
    private val starBuf = Array(10) { FloatArray(2400) }
    private val starN = IntArray(10)
    fun stars(c: Canvas, list: List<IntroPlan.Star>, t: Float, alpha: Float, s: Float, map: (IntroPlan.Star) -> Pair<Float, Float>) {
        if (alpha <= 0.01f) return
        starN.fill(0)
        for (st in list) {
            val tw = sin(t * 1.6f + st.p); val lv = (tw * tw * 4.999f).toInt()
            val big = if (st.r > .85f) 5 else 0
            val k = lv + big
            val n = starN[k]
            if (n + 2 > starBuf[k].size) continue
            val (x, y) = map(st)
            starBuf[k][n] = x; starBuf[k][n + 1] = y; starN[k] = n + 2
        }
        val old = stroke.strokeCap
        stroke.strokeCap = Paint.Cap.SQUARE
        for (k in 0 until 10) {
            if (starN[k] == 0) continue
            stroke.strokeWidth = (if (k >= 5) 1.4f else .8f) * s
            stroke.color = rgba(0xFFFFFF, alpha * (.45f + .55f * ((k % 5) + .5f) / 5f))
            c.drawPoints(starBuf[k], 0, starN[k], stroke)
        }
        stroke.strokeCap = old
    }
}

/** Abertura antiga (desenhada em código): fica de reserva se o vídeo da abertura não puder tocar neste aparelho. */
@Composable
fun IntroCanvas(soundOn: Boolean, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val done by rememberUpdatedState(onDone)
    val plan = Tracks.plan
    LaunchedEffect(Unit) { Tracks.prepararAntiga() }
    var t by remember { mutableFloatStateOf(0f) }
    val typeface = remember { ResourcesCompat.getFont(ctx, R.font.nanum_brush) ?: Typeface.SERIF }
    val text = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { this.typeface = typeface } }

    LaunchedEffect(Unit) { withContext(Dispatchers.Default) { Space.prepararDisco() } }
    LaunchedEffect(Unit) {
        // a imagem começa na hora; o som entra assim que estiver pronto, já no ponto certo
        var playing = !soundOn
        val start = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            t = ((now - start) / 1e9).toFloat()
            if (!playing) { val pcm = Tracks.intro; if (pcm != null) { playing = true; Sfx.playLong(pcm, t) } }
            if (t >= IntroPlan.END) break
        }
        done()
    }

    Canvas(Modifier.fillMaxSize()) {
        drawIntoCanvas { cc ->
            val c = cc.nativeCanvas
            val W = size.width; val H = size.height
            val s = min(W / 1280f, H / 720f)
            val cx = W / 2; val cy = H / 2
            c.drawColor(0xFF01030B.toInt())
            drawIntro(c, plan, text, t, W, H, s, cx, cy)
        }
    }
}

private fun easeIn(x: Float) = x * x * x
private val sparkBuf = FloatArray(560 * 4)

private fun drawIntro(c: Canvas, plan: IntroPlan, text: Paint, t: Float, W: Float, H: Float, s: Float, cx: Float, cy: Float) {
    val TB = IntroPlan.TB.toFloat()
    val ox = cx - 640 * s; val oy = cy - 360 * s
    if (t >= IntroPlan.BLACK) { c.drawColor(0xFF000000.toInt()); return }
    // estrelas
    if (t < TB) {
        val sk = if (t > 3.6f) min(1f, (t - 3.6f) / 1.1f) else 0f
        val pull = easeIn(sk) * .85f
        // lente gravitacional: as estrelas atrás do buraco são empurradas para fora do anel (anel de Einstein)
        val eL = 1 - (1 - min(1f, t / 1.7f)).pow(3)
        val shrL = if (t > 3.6f) max(.015f, 1 - easeIn(min(1f, (t - 3.6f) / 1.1f))) else 1f
        val rL = 720 * .12f * s * eL * shrL
        val re2 = (rL * 1.9f) * (rL * 1.9f)
        Space.stars(c, plan.stars, t, min(1f, t / 1.2f) * (1 - sk), s) { st ->
            val x = ox + (st.x + (640 - st.x) * pull) * s; val y = oy + (st.y + (360 - st.y) * pull) * s
            val dx = x - cx; val dy = y - cy; val r = hypot(dx, dy)
            if (rL < 1f || r < 1f) Pair(x, y)
            else if (r < rL * 1.05f) Pair(-999f, -999f)                 // atrás da sombra: some
            else { val k = (r + re2 / r) / r; Pair(cx + dx * k, cy + dy * k) }
        }
    } else {
        val k = t - TB
        val ex = min(1f, 1 - (1 - min(1f, k / 1.8f)).pow(3))
        val sa = max(0f, min(1f, (k - .25f) / 1.8f))
        Space.stars(c, plan.stars2, t * 0.94f, sa, s) { st -> Pair(cx + (st.x - 640) * ex * s, cy + (st.y - 360) * ex * s) }
    }
    // buraco negro e plasma do disco
    if (t < TB) {
        val e = 1 - (1 - min(1f, t / 1.7f)).pow(3)
        val shr = if (t > 3.6f) max(.015f, 1 - easeIn(min(1f, (t - 3.6f) / 1.1f))) else 1f
        val R = 720 * .12f * s * e * shr
        val spin = 1 + (if (t > 3.6f) (t - 3.6f) * 7 else 0f)
        Space.blackHole(c, cx, cy, R, t, spin, s)
        // raios elétricos tirados a pedido (a entrada fica só com o buraco negro e o disco)
        if (false) for (b in plan.bolts) {
            val age = t - b.t.toFloat()
            if (age < 0 || age > b.life) continue
            val a = 1 - age / b.life.toFloat()
            val p = Path()
            for (i in 0..8) { val x = cx + b.pts[i * 2] * R; val y = cy + b.pts[i * 2 + 1] * R; if (i == 0) p.moveTo(x, y) else p.lineTo(x, y) }
            Space.stroke.xfermode = Space.add
            Space.stroke.strokeWidth = 5 * s; Space.stroke.color = rgba(0x9B8CFF, a * .35f); c.drawPath(p, Space.stroke)
            Space.stroke.strokeWidth = 1.6f * s; Space.stroke.color = argb(a, .84f, .89f, 1f); c.drawPath(p, Space.stroke)
            Space.stroke.xfermode = null
        }
        for (bl in plan.blobs) {
            val age = t - bl.t.toFloat()
            if (age < 0 || age > bl.life) continue
            val k = age / bl.life
            val x = cx + cos(bl.ang) * R * 1.1f + bl.vx * age * s
            val y = cy + sin(bl.ang) * R * .8f + bl.vy * age * s
            val rr = (2 + k * 5) * 3 * s
            val col = if (bl.violet) 0xB496FF else 0x6EAAFF
            Space.radial(c, x, y, rr, intArrayOf(rgba(col, .8f * (1 - k)), rgba(col, 0f)), null, true)
        }
        if (t > 3.9f) {
            val q = (t - 3.9f) / .8f
            Space.radial(c, cx, cy, (12 + q * 30) * s, intArrayOf(rgba(0xFFFFFF, min(1f, q)), rgba(0xC8B4FF, 0f)), null, true)
        }
    } else {
        val k = t - TB
        val cr = (40 + k * 300) * s
        val some = (1f - (t - (IntroPlan.NAME.toFloat() - .4f)) / .4f).coerceIn(0f, 1f)   // apaga até o nome acender
        Space.radial(c, cx, cy, cr, intArrayOf(rgba(0xFFFFFF, max(0f, .9f - k * .35f) * some), rgba(0xBEA0FF, max(0f, .55f - k * .2f) * some), rgba(0x5A8CFF, max(0f, .3f - k * .1f) * some), rgba(0x283CA0, 0f)), floatArrayOf(0f, .3f, .7f, 1f), true)
        Space.stroke.xfermode = Space.add
        for (i in 0 until 3) {
            val r = (k - i * .18f) * 820 * s
            if (r > 0 && r < 1500 * s) {
                val a = max(0f, .85f * (1 - r / (1300 * s))) * some
                Space.stroke.strokeWidth = 12f * s; Space.stroke.color = rgba(0x8FB4FF, a * .25f)
                c.drawOval(cx - r, cy - r * .92f, cx + r, cy + r * .92f, Space.stroke)
                Space.stroke.strokeWidth = (4 - i) * s; Space.stroke.color = rgba(if (i == 0) 0xE6F0FF else 0xB4A0FF, a)
                c.drawOval(cx - r, cy - r * .92f, cx + r, cy + r * .92f, Space.stroke)
            }
        }
        // faíscas do big bang: velocidade amortecida 0,982 por quadro de 60 Hz
        val n = k * 60
        val dmp = (1 - 0.982f.pow(n)) / (1 - 0.982f) / 60f
        val dmpPrev = (1 - 0.982f.pow(max(0f, n - 2))) / (1 - 0.982f) / 60f
        for (q in 0 until 4) for (ci in 0 until 5) {
            var n = 0
            for ((j, sp) in plan.sparks.withIndex()) {
                if (j % 5 != ci || k > sp.life) continue
                val aq = ((1 - k / sp.life) * 3.999f).toInt()
                if (aq != q || n + 4 > sparkBuf.size) continue
                sparkBuf[n] = cx + sp.vx * dmpPrev * s; sparkBuf[n + 1] = cy + sp.vy * dmpPrev * s
                sparkBuf[n + 2] = cx + sp.vx * dmp * s; sparkBuf[n + 3] = cy + sp.vy * dmp * s
                n += 4
            }
            if (n == 0) continue
            Space.stroke.strokeWidth = (1.2f + q * .5f) * s
            Space.stroke.color = rgba(plan.sparks[ci].col, (q + .5f) / 4f)
            c.drawLines(sparkBuf, 0, n, Space.stroke)
        }
        Space.stroke.xfermode = null
        if (k < 1.1f) { Space.fill.color = rgba(0xFFFFFF, max(0f, 1 - k * 1.3f)); c.drawRect(0f, 0f, W, H, Space.fill) }
    }
    // nome LumeStarTV
    if (t >= IntroPlan.NAME && t < IntroPlan.INTERF + .35f) Fragmentos.desenhar(c, text, t, s, cx, cy)
    if (t >= IntroPlan.INTERF - .2f) drawName(c, plan, text, t, s, cx, cy)
}

/**
 * Letras chegando em fragmentos (branco, azul, lilás, roxo e alguns vermelhos) que se tocam e se juntam formando o nome;
 * em seguida o nome inteiro surge com a interferência (drawName). Os pontos-alvo saem do próprio desenho das letras,
 * calculados uma vez por tamanho de tela; o desenho é feito em 9 chamadas (uma por cor), leve até no Fire TV.
 */
private object Fragmentos {
    private var chave = ""
    private var n = 0
    private var tx = FloatArray(0); private var ty = FloatArray(0); private var sx = FloatArray(0); private var sy = FloatArray(0)
    private var atraso = FloatArray(0); private var curva = FloatArray(0); private var cor = IntArray(0)
    private var fase = FloatArray(0); private var ciclos = FloatArray(0)
    // só azul, lilás e branco (nota do simulador em 22/11), como ondas eletromagnéticas
    private val CORES = intArrayOf(0xFFFFFF, 0xEAF2FF, 0x5AA8FF, 0x7FB7FF, 0x3D8BFF, 0xB48CFF, 0xC9B8FF)
    private var buf = Array(CORES.size) { FloatArray(0) }
    private val tinta = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.SQUARE; style = Paint.Style.STROKE }

    private fun preparar(p: Paint, W: Int, H: Int, s: Float, cx: Float, cy: Float) {
        val k = "${W}x$H"; if (k == chave) return
        val esc = .5f   // mapa das letras em meia resolução: leve de gerar
        val bw = max(1, (W * esc).toInt()); val bh = max(1, (H * esc).toInt())
        val bmp = android.graphics.Bitmap.createBitmap(bw, bh, android.graphics.Bitmap.Config.ALPHA_8)
        val cv = Canvas(bmp)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = p.typeface; textSize = 178 * s * esc; color = 0xFFFFFFFF.toInt() }
        val word = "LumeStarTV"; val ww = tp.measureText(word); val fm = tp.fontMetrics
        val x0 = cx * esc - ww / 2; val base = cy * esc - (fm.ascent + fm.descent) / 2
        cv.drawText(word, x0, base, tp)
        val rb = bmp.rowBytes; val px = ByteArray(rb * bh); bmp.copyPixelsToBuffer(java.nio.ByteBuffer.wrap(px)); bmp.recycle()
        val passo = max(2, (3.6f * s * esc).toInt())
        val xs = ArrayList<Float>(); val ys = ArrayList<Float>()
        var y = 0; while (y < bh) { var x = 0; while (x < bw) { if ((px[y * rb + x].toInt() and 0xFF) > 120) { xs.add(x / esc); ys.add(y / esc) }; x += passo }; y += passo }
        n = xs.size
        val rnd = Random(7)
        // onde cada letra começa e termina (em pixels da tela), para formar o nome letra por letra
        val limites = FloatArray(word.length + 1) { i -> (x0 + tp.measureText(word, 0, i)) / esc }
        tx = FloatArray(n) { xs[it] }; ty = FloatArray(n) { ys[it] }
        sx = FloatArray(n); sy = FloatArray(n); atraso = FloatArray(n); curva = FloatArray(n); cor = IntArray(n); fase = FloatArray(n); ciclos = FloatArray(n)
        for (i in 0 until n) {
            var letra = 0; while (letra < word.length - 1 && tx[i] >= limites[letra + 1]) letra++
            // feixe vindo de um dos lados, na altura da letra, como uma onda viajando até ela
            val lado = if (rnd.nextFloat() < .5f) -1f else 1f
            sx[i] = tx[i] + lado * (260 + rnd.nextFloat() * 380) * s; sy[i] = ty[i] + (rnd.nextFloat() - .5f) * 90 * s
            atraso[i] = letra * .085f + rnd.nextFloat() * .06f
            curva[i] = (14 + rnd.nextFloat() * 26)        // altura da onda (some ao chegar)
            fase[i] = rnd.nextFloat() * 6.2832f; ciclos[i] = 2f + rnd.nextFloat() * 1.5f
            cor[i] = rnd.nextInt(CORES.size)
        }
        buf = Array(CORES.size) { k2 -> FloatArray(cor.count { it == k2 } * 2) }
        chave = k
    }

    fun desenhar(c: Canvas, p: Paint, t: Float, s: Float, cx: Float, cy: Float) {
        preparar(p, c.width, c.height, s, cx, cy)
        if (n == 0) return
        val ini = IntroPlan.NAME.toFloat(); val dur = .52f   // voo de cada fragmento; as letras saem uma depois da outra
        val entra = min(1f, (t - ini) / .35f); val sai = if (t > IntroPlan.INTERF) max(0f, 1f - (t - IntroPlan.INTERF.toFloat()) / .35f) else 1f
        val usados = IntArray(CORES.size)
        var juntos = 0
        for (i in 0 until n) {
            val u = ((t - ini - atraso[i]) / dur).coerceIn(0f, 1f)
            val e = 1 - (1 - u).let { it * it * it }   // chega desacelerando e encaixa
            // onda: oscila de lado a lado do caminho e a altura some ao chegar
            val onda = sin(u * ciclos[i] * 6.2832f + fase[i]) * curva[i] * s * (1 - e)
            val k = cor[i]; val o = usados[k]
            buf[k][o] = sx[i] + (tx[i] - sx[i]) * e; buf[k][o + 1] = sy[i] + (ty[i] - sy[i]) * e + onda
            usados[k] = o + 2
            if (u > .92f) juntos++
        }
        // ao se tocarem, os fragmentos engrossam e se fundem
        val grossura = (2.4f + 1.2f * juntos / n) * s
        tinta.xfermode = Space.add; tinta.strokeWidth = grossura
        for (k in CORES.indices) { if (usados[k] == 0) continue; tinta.color = rgba(CORES[k], entra * sai * .9f); c.drawPoints(buf[k], 0, usados[k], tinta) }
        tinta.xfermode = null
    }
}

/** Número pseudoaleatório estável (0..1) para um quadro e uma semente: a interferência é a mesma a cada abertura. */
private fun ruido(q: Int, k: Int): Float { var x = q * 374761393 + k * 668265263; x = (x xor (x ushr 13)) * 1274126177; return ((x xor (x ushr 16)) and 0xFFFF) / 65535f }

/**
 * Nome do app surgindo de uma interferência na tela, como um sinal de TV com defeito:
 * chuvisco e linhas de varredura, o nome rasgado em faixas que se deslocam, cores separadas (vermelho/ciano/azul)
 * e piscadas; o sinal estabiliza, tem pequenas falhas de vez em quando e uma última antes do apagão.
 */
private fun drawName(c: Canvas, plan: IntroPlan, p: Paint, t: Float, s: Float, cx: Float, cy: Float) {
    val word = "LumeStarTV"
    val start = IntroPlan.INTERF.toFloat(); val black = IntroPlan.BLACK.toFloat()
    val fade = if (t > black - .18f) max(0f, (black - t) / .18f) else 1f
    val q = (t * 30).toInt()                       // a interferência muda 30 vezes por segundo, como vídeo
    val W = c.width.toFloat(); val H = c.height.toFloat()
    // força da falha: forte na entrada (0,8 s), depois estalos curtos e uma falha final
    val entrada = 1f - ((t - start) / .8f).coerceIn(0f, 1f)
    val estalo = listOf(7.45f, 7.85f, 8.15f).fold(0f) { m, a -> max(m, 1f - kotlin.math.abs(t - a) / .07f) }
    val saida = ((t - (black - .45f)) / .3f).coerceIn(0f, 1f)
    val falha = max(entrada, max(estalo.coerceAtLeast(0f) * .7f, saida))
    p.textSize = 178 * s
    p.shader = null; p.clearShadowLayer(); p.alpha = 255
    val ww = p.measureText(word); val x0 = cx - ww / 2
    val fm = p.fontMetrics; val base = cy - (fm.ascent + fm.descent) / 2
    val topo = base + fm.ascent; val alt = fm.descent - fm.ascent
    // 1) chuvisco e linhas de varredura enquanto há falha
    if (falha > .02f) {
        Space.fill.xfermode = Space.add
        val n = (260 * falha).toInt()
        for (i in 0 until n) {
            val x = ruido(q, i * 3) * W; val y = ruido(q, i * 3 + 1) * H; val w = (2 + ruido(q, i * 3 + 2) * 22) * s
            Space.fill.color = rgba(if (i % 3 == 0) 0xC8B4FF else 0xFFFFFF, (.08f + .22f * ruido(q, i + 99)) * falha * fade)
            c.drawRect(x, y, x + w, y + 1.4f * s, Space.fill)
        }
        // faixa clara que rola de cima para baixo (sinal fora de sincronia)
        val fy = ((t * 1.7f) % 1f) * H
        Space.fill.color = rgba(0xD9CCFF, .10f * falha * fade); c.drawRect(0f, fy, W, fy + 26 * s, Space.fill)
        Space.fill.xfermode = null
        Space.fill.color = rgba(0x000000, .22f * falha * fade)
        var y = 0f; while (y < H) { c.drawRect(0f, y, W, y + 1f * s, Space.fill); y += 3f * s }
    }
    // piscada: na entrada o sinal some e volta
    val pisca = if (falha > .3f && ruido(q, 7) < .22f * falha) .25f else 1f
    val alfa = fade * pisca * (.35f + .65f * (1f - entrada * .6f))
    // 2) cores separadas (deslocamento proporcional à falha)
    val sep = (2f + 16f * falha) * s
    if (falha > .02f) {
        p.xfermode = Space.add
        val canais = intArrayOf(0xFF3A6A, 0x3AFFE0, 0x5A6CFF)
        val desl = floatArrayOf(-sep, sep * .4f, sep)
        for (k in 0..2) { p.color = rgba(canais[k], .55f * falha * alfa); c.drawText(word, x0 + desl[k], base + (k - 1) * sep * .15f, p) }
        p.xfermode = null
    }
    // 3) letras 3D com pintura metálica (como verniz de carro): degradê de cromo com "horizonte" escuro no meio,
    //    profundidade para baixo/direita, faixa de brilho que passa e moldura de luz ofuscada em volta
    val metal = LinearGradient(0f, topo, 0f, topo + alt,
        intArrayOf(0xFFF6F2FF.toInt(), 0xFFC9B8FF.toInt(), 0xFF6B5BE2.toInt(), 0xFF2B2777.toInt(), 0xFF7F9DFF.toInt(), 0xFFD8E6FF.toInt(), 0xFF8E7DF0.toInt()),
        floatArrayOf(0f, .2f, .44f, .52f, .6f, .84f, 1f), Shader.TileMode.CLAMP)
    val faixas = 14
    if (falha > .05f) {
        // com falha: o nome rasgado em faixas que deslizam para os lados
        for (i in 0 until faixas) {
            val y1 = topo + alt * i / faixas; val y2 = topo + alt * (i + 1) / faixas
            val rasgo = if (ruido(q, 200 + i) < .55f) (ruido(q, 300 + i) - .5f) * 2f * 90f * s * falha else 0f
            c.save(); c.clipRect(x0 - 200 * s, y1, x0 + ww + 200 * s, y2)
            p.shader = metal; p.alpha = (alfa * 255).toInt(); c.drawText(word, x0 + rasgo, base, p); p.shader = null
            c.restore()
        }
    } else {
        // moldura ofuscada atrás do nome: luz só contornando as letras (sem reflexo no chão e sem clarão no fundo)
        p.style = Paint.Style.STROKE; p.strokeJoin = Paint.Join.ROUND
        p.xfermode = Space.add
        p.strokeWidth = 26f * s; p.color = rgba(0x7E6CFF, .16f * alfa); c.drawText(word, x0, base, p)
        p.strokeWidth = 14f * s; p.color = rgba(0xA894FF, .24f * alfa); c.drawText(word, x0, base, p)
        p.strokeWidth = 6f * s; p.color = rgba(0xE4DAFF, .32f * alfa)
        p.setShadowLayer(min(25f, 22f * s), 0f, 0f, rgba(0xB9A6FF, .9f * alfa)); c.drawText(word, x0, base, p); p.clearShadowLayer()
        p.xfermode = null; p.style = Paint.Style.FILL
        // profundidade: cópias escuras deslocadas, da mais funda para a mais perto
        val camadas = 9
        for (k in camadas downTo 1) {
            val d = k * 1.15f * s
            p.color = rgba(if (k > 3) 0x120E33 else 0x2A2270, alfa)
            c.drawText(word, x0 + d, base + d, p)
        }
        // face da letra com o verniz metálico e um contorno fino claro
        p.shader = metal; p.alpha = (alfa * 255).toInt()
        p.setShadowLayer(18f * s, 0f, 0f, rgba(0x9C8CFF, .55f * alfa))
        c.drawText(word, x0, base, p); p.clearShadowLayer(); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.2f * s; p.color = rgba(0xFFFFFF, .5f * alfa)
        c.drawText(word, x0, base, p); p.style = Paint.Style.FILL
        // faixa de brilho que atravessa as letras (reflexo da luz no verniz)
        val px = x0 - ww * .4f + ((t - start) % 2.2f) / 2.2f * ww * 1.8f
        p.shader = LinearGradient(px - 90 * s, topo, px + 90 * s, topo + alt, intArrayOf(0x00FFFFFF, 0xCCFFFFFF.toInt(), 0x00FFFFFF), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        p.xfermode = Space.add; p.alpha = (alfa * 255).toInt(); c.drawText(word, x0, base, p); p.xfermode = null; p.shader = null
    }
    p.alpha = 255
    // (sem brilho de fundo atrás do nome: a pedido, a luz fica só na moldura das letras)
}


/** Título da aba numa faixa própria no topo, centralizado e parado. Fonte normal do app (Inter), sem ícone e sem degradê
 *  (nota do simulador em 22/11: "fonte normal, mesmo tamanho, sem ícones e sem animação"). */
@Composable
fun TituloAba(st: AppState, n: Nav) {
    if (!temTitulo(n.id)) return
    androidx.compose.foundation.layout.Box(
        Modifier.fillMaxWidth().height(Medidas.faixaTitulo).background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(C.bg.copy(alpha = .92f), C.bg.copy(alpha = .6f)))),
        contentAlignment = androidx.compose.ui.Alignment.Center
    ) {
        T(n.label, 24, C.fg, androidx.compose.ui.text.font.FontWeight.SemiBold, maxLines = 1)
    }
}
