package com.lumestar.tv

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Efeitos vivos dos temas de cena pronta, iguais aos aprovados no canvas "Temas Vivos" (quadro de 1280×720):
 * fumaça grossa do chá (Samurai), DNA girando no tubo (Doutor) e chama do lampião (Caçador).
 * As medidas estão no quadro do canvas e são levadas para a tela pelo mesmo corte da imagem
 * (preenche a tela, encostada à direita). O tempo só é lido no desenho: a animação não recompõe a tela.
 */
@Composable
fun TemaVivo(anim: Int) {
    val tempo = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(anim) {
        // até 30 quadros por segundo; para enquanto o usuário navega ou com vídeo por cima, e continua de onde parou
        while (true) {
            kotlinx.coroutines.delay(33)
            if (Ritmo.anda(android.os.SystemClock.uptimeMillis(), Thumbs.ultimaTecla, VideoOut.tocando)) { withFrameNanos { }; tempo.floatValue += .034f }
        }
    }
    val tubo = if (anim == ANIM_DNA) ImageBitmap.imageResource(R.drawable.tema_doutor_tubo) else null
    Canvas(Modifier.fillMaxSize()) {
        val t = tempo.floatValue
        val q = QuadroTema(size)
        when (anim) {
            ANIM_FUMACA -> fumaca(q, t)
            ANIM_DNA -> dna(q, t, tubo)
            ANIM_CHAMA -> chama(q, t)
        }
    }
}

/** Quadro do canvas (1280×720) dentro da imagem 1920×1080 cortada para a tela, encostada à direita. */
private class QuadroTema(s: Size) {
    val f: Float          // px da tela por px do quadro
    val ox: Float; val oy: Float
    init {
        val esc = max(s.width / 1920f, s.height / 1080f)
        f = esc * 1.5f
        ox = s.width - 1920f * esc; oy = (s.height - 1080f * esc) / 2f
    }
    fun x(v: Float) = ox + v * f
    fun y(v: Float) = oy + v * f
}

/** Interpolação por quadros-chave (como o CSS), com suavização em cada trecho. */
private fun chave(p: Float, tempos: FloatArray, valores: FloatArray, suave: (Float) -> Float): Float {
    if (p <= tempos[0]) return valores[0]
    for (i in 1 until tempos.size) if (p <= tempos[i]) {
        val u = suave((p - tempos[i - 1]) / (tempos[i] - tempos[i - 1]))
        return valores[i - 1] + (valores[i] - valores[i - 1]) * u
    }
    return valores.last()
}
private fun saida(u: Float) = 1f - (1f - u) * (1f - u)
private fun entraSai(u: Float) = u * u * (3f - 2f * u)

// ---------- Samurai: fumaça do chá (valores escolhidos no canvas) ----------
private const val FX = 959f; private const val FY = 208f          // boca da xícara
private const val F_ALT = .8f; private const val F_LARG = 1f      // esticar/encurtar
private const val F_ESP = 1.75f; private const val F_N = 22; private const val F_A = .65f; private const val F_DUR = 8f
private val T_NUVEM = floatArrayOf(0f, .35f, .65f, 1f)
private val NUVEM_Y = floatArrayOf(0f, -70f, -150f, -250f)
private val NUVEM_SX = floatArrayOf(.3f, .9f, 1.5f, 2.4f)
private val NUVEM_SY = floatArrayOf(.45f, 1.2f, 1.7f, 2.2f)
private val NUVEM_R = floatArrayOf(0f, 18f, -14f, 26f)
private val NUVEM_DX = floatArrayOf(0f, 1f, -1f, 1.6f)
private val T_OP = floatArrayOf(0f, .1f, .65f, 1f)
private val NUVEM_OP = floatArrayOf(0f, 1f, .7f, 0f)
private val nuvemCor = Brush.radialGradient(
    0f to Color.White.copy(alpha = .95f), .38f to Color(0xFFECEAEE).copy(alpha = .6f), .62f to Color(0xFFDCDCE4).copy(alpha = .2f),
    1f to Color.Transparent, center = Offset.Zero, radius = 34f)
private val fioCor = Brush.verticalGradient(0f to Color.Transparent, .45f to Color.White.copy(alpha = .85f), 1f to Color.Transparent, startY = -35f, endY = 35f)

private fun DrawScope.fumaca(q: QuadroTema, t: Float) {
    translate(q.x(FX), q.y(FY)) {
        scale(F_LARG * q.f, F_ALT * q.f, Offset.Zero) {
            for (i in 0 until F_N) {
                val p = ((t / F_DUR + i.toFloat() / F_N) % 1f)
                val dx = (if (i % 2 == 1) 1f else -1f) * (10 + (i * 5) % 16) * F_ESP
                val x0 = ((i % 5) - 2) * 4f * F_ESP
                val px = x0 + chave(p, T_NUVEM, NUVEM_DX, ::saida) * dx
                val py = 20f + chave(p, T_NUVEM, NUVEM_Y, ::saida)
                val a = F_A * chave(p, T_OP, NUVEM_OP, ::saida)
                if (a <= .01f) continue
                withTransform({
                    translate(px, py); rotate(chave(p, T_NUVEM, NUVEM_R, ::saida), Offset.Zero)
                    scale(chave(p, T_NUVEM, NUVEM_SX, ::saida) * 23f / 34f, chave(p, T_NUVEM, NUVEM_SY, ::saida) * 20f / 34f, Offset.Zero)
                }) { drawCircle(nuvemCor, 34f, Offset.Zero, alpha = a, blendMode = BlendMode.Screen) }
            }
            val d2 = F_DUR * .88f
            for (i in 0 until 6) {
                val p = ((t / d2 + i / 6f) % 1f)
                val dx = (if (i % 2 == 1) 1f else -1f) * (8 + i * 2) * F_ESP
                val px = ((i % 3) - 1) * 7f * F_ESP + chave(p, floatArrayOf(0f, .5f, 1f), floatArrayOf(0f, 1f, -1f), ::saida) * dx
                val py = 25f + chave(p, floatArrayOf(0f, .5f, 1f), floatArrayOf(0f, -110f, -230f), ::saida)
                val sy = chave(p, floatArrayOf(0f, .5f, 1f), floatArrayOf(.4f, 1.3f, 1.8f), ::saida)
                val a = chave(p, floatArrayOf(0f, .15f, 1f), floatArrayOf(0f, .75f, 0f), ::saida)
                if (a <= .01f) continue
                withTransform({ translate(px, py); scale(1f, sy, Offset.Zero) }) {
                    drawRoundRect(fioCor, Offset(-4.5f, -35f), Size(9f, 70f), androidx.compose.ui.geometry.CornerRadius(4.5f), alpha = a, blendMode = BlendMode.Screen)
                }
            }
        }
    }
}

// ---------- Doutor: DNA vivo no tubo ----------
private const val TX = 1108f; private const val TY = 100f; private const val TW = 146f; private const val TH = 240f
private const val DNA_DUR = 6f; private const val DNA_TORCAO = 1f; private const val DEGRAUS = 22
private const val PERSP = 560f
private val ciano = Color(0xFF8CE6FF); private val azul = Color(0xFF4696FF)
private val brilhoBase = Brush.radialGradient(0f to Color(0xFFD8F6FF), .35f to Color(0xFF46C8FF).copy(alpha = .9f), 1f to Color.Transparent, center = Offset.Zero, radius = 14f)

private fun DrawScope.dna(q: QuadroTema, t: Float, tubo: ImageBitmap?) {
    // o tubo pintado, bem borrado, cobre a hélice pintada; por cima, o líquido pulsando
    if (tubo != null) drawImage(tubo, dstOffset = IntOffset(q.x(TX).toInt(), q.y(TY).toInt()),
        dstSize = IntSize((TW * q.f).toInt(), (TH * q.f).toInt()))
    val pulso = .35f + .35f * (.5f - .5f * cos(t / 3f * 2f * PI.toFloat()))
    val cx = q.x(TX + TW / 2); val cy = q.y(TY + TH / 2)
    drawOval(Brush.radialGradient(0f to Color(0xFF28AAFF).copy(alpha = .35f), .6f to Color(0xFF0A3C8C).copy(alpha = .15f), 1f to Color.Transparent,
        center = Offset(cx, cy), radius = TW * .6f * q.f), Offset(q.x(TX), q.y(TY)), Size(TW * q.f, TH * q.f), alpha = pulso)
    // degraus: cada um gira em Y com um atraso; juntos formam a dupla hélice
    val meio = q.x(TX + TW / 2)
    for (i in 0 until DEGRAUS) {
        val ang = ((t / DNA_DUR + (i * DNA_TORCAO / DEGRAUS) % 1f) % 1f) * 2f * PI.toFloat()
        val y = q.y(TY + 6f + i * 10.4f + 6f)
        val c = cos(ang); val s = sin(ang)
        fun proj(x: Float): Pair<Float, Float> { val z = x * s; val k = PERSP / (PERSP - z); return Pair(meio + x * c * k * q.f, k) }
        val (xa, ka) = proj(-40f); val (xb, kb) = proj(40f)
        val frente = .55f + .45f * ((ka + kb) / 2f - .93f) / .14f
        drawLine(Brush.horizontalGradient(listOf(ciano, azul.copy(alpha = .45f), ciano), startX = xa, endX = xb),
            Offset(xa, y), Offset(xb, y), strokeWidth = 2f * q.f, alpha = clamp01(frente))
        val (b1, k1) = proj(-42f); val (b2, k2) = proj(42f)
        for ((bx, k) in listOf(b1 to k1, b2 to k2)) {
            val r = 14f * k * q.f
            withTransform({ translate(bx, y); scale(r / 14f, r / 14f, Offset.Zero) }) {
                drawCircle(brilhoBase, 14f, Offset.Zero, alpha = clamp01(.5f + .5f * (k - .93f) / .14f), blendMode = BlendMode.Screen)
            }
        }
    }
    // bolhas subindo no líquido
    for (i in 0 until 8) {
        val dur = 3.2f + (i % 4) * .7f
        val p = ((t + i * .55f) / dur) % 1f
        val a = if (p < .15f) p / .15f * .8f else .8f * (1f - (p - .15f) / .85f)
        val bx = q.x(TX + 14f + (i * 37) % 110 + 2.5f); val by = q.y(TY + TH - 2.5f - p * p * p * 220f)
        drawCircle(Color(0xFFB4EBFF), 2.5f * q.f, Offset(bx, by), alpha = clamp01(a), style = androidx.compose.ui.graphics.drawscope.Stroke(q.f))
    }
}

// ---------- Caçador: chama do lampião ----------
private val T_CHAMA = floatArrayOf(0f, .2f, .35f, .52f, .7f, .85f, 1f)
private val CHAMA_OP = floatArrayOf(.55f, .75f, .5f, .82f, .6f, .78f, .55f)
private val CHAMA_SC = floatArrayOf(1f, 1.06f, 1.08f, 1.1f, .97f, .985f, 1f)
private const val RAIO_CHAMA = 127f   // círculo de 180 px: o degradê vai até o canto (raio 90·√2)

private fun DrawScope.chama(q: QuadroTema, t: Float) {
    val p = (t / 1.7f) % 1f
    val a = chave(p, T_CHAMA, CHAMA_OP, ::entraSai); val k = chave(p, T_CHAMA, CHAMA_SC, ::entraSai)
    val c = Offset(q.x(650f), q.y(200f)); val r = RAIO_CHAMA * k * q.f
    drawCircle(Brush.radialGradient(0f to Color(0xFFFFBE5A).copy(alpha = .75f), .11f to Color(0xFFFFBE5A).copy(alpha = .75f),
        .28f to Color(0xFFFF8C28).copy(alpha = .25f), .55f to Color.Transparent, 1f to Color.Transparent, center = c, radius = r),
        min(r * .71f, 90f * k * q.f), c, alpha = a, blendMode = BlendMode.Screen)
}

private fun clamp01(v: Float) = v.coerceIn(0f, 1f)
