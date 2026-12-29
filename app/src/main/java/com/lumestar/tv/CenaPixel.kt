package com.lumestar.tv

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.Canvas as Tela
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Cenários "Noite" e "Salão clássico" em pixel art (pedido do Sérgio, 28/12), no lugar dos vídeos: primeiro o desenho,
 * depois o pixel art de 384 × 216, e o que se mexe é desenhado aqui. Não usa decodificador de vídeo e não tem laço
 * para emendar. A imagem inteira é pintada pequena e ampliada sem suavizar, então todo ponto cai na mesma grade.
 */
class CenaPixel(res: Resources, private val id: String) {
    companion object {
        const val W = 384
        const val H = 216
        fun tem(id: String) = id == "noite" || id == "salao"
        private const val CASAL_L = 80; private const val CASAL_A = 92; private const val PASSOS = 24
        private val NOTA = arrayOf("..##..", "..###.", "..#.##", "..#..#", "..#...", ".##...", "###...", "##....")
        private val CORES_NOTA = intArrayOf(0xFFFFD447.toInt(), 0xFFFF8AB0.toInt(), 0xFF7FE3FF.toInt())
        private val PETALAS = intArrayOf(0xFFFF6F91.toInt(), 0xFFFFC2D1.toInt(), 0xFFD93A5E.toInt(), 0xFFFFE1A6.toInt())
        // velas: cinco em cada lustre e uma em cada mesa (x, topo)
        private val VELAS = listOf(56, 68, 82, 96, 108, 275, 287, 301, 315, 327).map { it to 39 } + listOf(71 to 151, 314 to 151)
    }

    val imagem: Bitmap = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
    private val c = Canvas(imagem)
    private val p = Paint().apply { isAntiAlias = false; isFilterBitmap = false; isDither = false }
    private fun abrir(r: Resources, i: Int) = BitmapFactory.decodeResource(r, i, BitmapFactory.Options().apply { inScaled = false })
    private val noite = id == "noite"
    private val base = abrir(res, if (noite) R.drawable.cena_noite_sala else R.drawable.cena_salao)
    private val outra = abrir(res, if (noite) R.drawable.cena_noite_ceu else R.drawable.cena_salao2)
    private val pecas = if (noite) listOf(abrir(res, R.drawable.cena_noite_gato1), abrir(res, R.drawable.cena_noite_gato2)) else listOf(abrir(res, R.drawable.cena_salao_casal))
    private val facho = Path().apply { moveTo(175f, 15f); lineTo(209f, 15f); lineTo(287f, 162f); lineTo(97f, 162f); close() }

    private class Estrela(val x: Int, val y: Int, val fase: Float, val vel: Float, val grande: Boolean)
    private val estrelas = java.util.Random(11).let { r -> generateSequence { Estrela(r.nextInt(300) + 42, r.nextInt(70) + 3, r.nextFloat() * 6.3f, .7f + r.nextFloat() * 1.8f, r.nextInt(5) == 0) }
        // dentro da claraboia, longe da lua e da galáxia
        .filter { e -> e.x > 32 + e.y * .83f && e.x < 352 - e.y * .84f && (e.x - 203) * (e.x - 203) + (e.y - 35) * (e.y - 35) > 400 && !(e.x < 126 && e.y in 6..60) }.take(34).toList() }

    private var nivel = 0f; private var antes = Float.NaN; private var giro = 0f
    /** Em que passo da volta o casal está (0..23). */
    val passo: Int get() = giro.toInt() % PASSOS

    private fun ponto(x: Int, y: Int, l: Int, a: Int, cor: Int, alfa: Int = 255) { p.color = cor; p.alpha = alfa.coerceIn(0, 255); c.drawRect(x.toFloat(), y.toFloat(), (x + l).toFloat(), (y + a).toFloat(), p) }
    private fun luz(x: Int, y: Int, r: Int, cor: Int, alfa: Int) { p.color = cor; p.alpha = alfa.coerceIn(0, 255); c.drawCircle(x + .5f, y + .5f, r.toFloat(), p) }
    private fun foto(b: Bitmap, x: Int, y: Int) { p.color = -0x1000000; c.drawBitmap(b, x.toFloat(), y.toFloat(), p) }

    /** Pinta o instante [t] (segundos). [grave] é o som agora (0..1); [desdeTroca], os segundos desde que a estação mudou. */
    fun pintar(t: Float, grave: Float, tocando: Boolean, desdeTroca: Float) {
        val dt = if (antes.isNaN()) 0f else (t - antes).coerceIn(0f, .25f); val primeiro = antes.isNaN(); antes = t
        val g = if (tocando) grave else 0f; nivel = if (primeiro || g > nivel) g else max(g, nivel - dt * 2.4f)
        // o disco e o casal só giram com música; ao trocar de estação dão uma volta rápida
        if (tocando) giro += dt * (if (desdeTroca < 1.4f) 15f else 5f)
        if (noite) pintarNoite(t, tocando, desdeTroca) else pintarSalao(t, tocando, desdeTroca)
    }

    private fun notas(x: Int, y: Int, alto: Int, t: Float) {
        for (k in 0 until 3) {
            val u = (t * .17f + k / 3f) % 1f; val nx = x + k * 5 + (sin(u * 9f + k * 2) * 6).roundToInt(); val ny = y - (u * alto).roundToInt() - (nivel * 3).roundToInt()
            val alfa = (min(1f, min(u * 6f, (1 - u) * 2.4f)) * 235).toInt()
            for ((j, l) in NOTA.withIndex()) for ((i, s) in l.withIndex()) if (s == '#') ponto(nx + i, ny + j, 1, 1, CORES_NOTA[k], alfa)
        }
    }

    private fun pintarNoite(t: Float, tocando: Boolean, desde: Float) {
        foto(outra, 0, 0)
        for (e in estrelas) { val s = sin(t * e.vel + e.fase)
            if (s > 0f) ponto(e.x, e.y, 1, 1, 0xFFFFFFFF.toInt(), 120 + (s * 135).toInt())
            if (s > .72f && e.grande) { ponto(e.x - 1, e.y, 3, 1, 0xFFCFE0FF.toInt(), 170); ponto(e.x, e.y - 1, 1, 3, 0xFFCFE0FF.toInt(), 170) } }
        // aurora: cortina de colunas que ondula e cresce com o grave
        for (x in 222 until 356 step 2) {
            val k = min(1f, (x - 220) / 45f); val y = (70 - (x - 220) * .33f + 5 * sin(x / 16f + t * .4f) + 3 * sin(x / 7f - t * .55f)).roundToInt()
            val h = (15 + 6 * sin(x / 12f + t * .7f) + 12 * nivel).roundToInt(); val a = k * (.75f + .25f * sin(x / 5f + t * 1.1f))
            ponto(x, y - h - h / 2, 2, h / 2, 0xFF7A5CFF.toInt(), (55 * a).toInt()); ponto(x, y - h, 2, h / 2, 0xFF38D6A8.toInt(), (85 * a).toInt())
            ponto(x, y - h + h / 2, 2, h - h / 2 - 2, 0xFF5CF0BC.toInt(), (125 * a).toInt()); ponto(x, y - 2, 2, 2, 0xFFB6FFE2.toInt(), (190 * a).toInt())
        }
        // estrela cadente: uma ao trocar de estação, e de vez em quando
        val u = if (desde < 1.1f) desde / 1.1f else (t % 19f) / 1.1f
        if (u < 1f) for (i in 0 until 22) { val q = u * 1.25f - i * .018f; if (q in 0f..1f) ponto((334 - q * 98).roundToInt(), (4 + q * 40).roundToInt(), if (i < 3) 2 else 1, if (i < 3) 2 else 1, if (i < 3) -1 else 0xFFBFD8FF.toInt(), 255 - i * 11) }
        foto(base, 0, 0)
        // abajur: respira devagar e acende com o grave
        val brilho = 9 + (3 * sin(t * 1.3f)).roundToInt() + (nivel * 20).toInt(); for (r in intArrayOf(18, 29, 42)) luz(214, 115, r, 0xFFFFC56A.toInt(), brilho)
        // disco: dois reflexos e a marca do selo dando a volta
        val a0 = giro * 6.2831855f / PASSOS * 2.6f
        for (lado in 0..1) for (d in -1..1) for (r in 13..34 step 1) { val a = a0 + lado * 3.1415927f + d * .09f; val x = (112 + cos(a) * r).roundToInt(); if (x < 138) ponto(x, (144.6f + sin(a) * r * .165f).roundToInt(), 1, 1, 0xFFB9AEDC.toInt(), if (d == 0) 120 else 60) }
        ponto((112 + cos(a0) * 7).roundToInt(), (144.6f + sin(a0) * 1.5f).roundToInt(), 2, 1, 0xFF7A1C3C.toInt())
        // vapor da caneca
        for (k in 0 until 12) { val v = (k / 12f + t * .16f) % 1f; ponto((338 + sin(v * 8f + t * .5f + (k % 2) * 2) * (1 + v * 3)).roundToInt(), (147 - v * 26).roundToInt(), if (v > .3f) 2 else 1, 2, 0xFFE9E4F5.toInt(), ((1 - v) * 105).toInt()) }
        // o gato respira, mexe o rabo e, no silêncio, ronca
        val rabo = t % 7.5f; if (rabo < .3f || rabo in .6f..0.9f) foto(pecas[1], 246, 132) else if (t % 3.6f > 1.8f) foto(pecas[0], 246, 132)
        if (!tocando) for (k in 0 until 2) { val v = (t * .22f + k * .5f) % 1f; val x = 262 + (v * 9).roundToInt(); val y = 133 - (v * 20).roundToInt(); val z = if (v > .5f) 4 else 3; val alfa = ((1 - v) * 230).toInt()
            ponto(x, y, z, 1, -1, alfa); for (i in 1 until z - 1) ponto(x + z - 1 - i, y + i, 1, 1, -1, alfa); ponto(x, y + z - 1, z, 1, -1, alfa) }
        else notas(104, 132, 76, t)
    }

    private fun pintarSalao(t: Float, tocando: Boolean, desde: Float) {
        foto(if (tocando && (t * 1.5f).toInt() % 2 == 1) outra else base, 0, 0)
        for ((i, v) in VELAS.withIndex()) { val q = ((t * 7f).toInt() + i * 5) % 4; val alt = if (q == 1) 4 else 3
            luz(v.first, v.second - 2, 6, 0xFFFFC56A.toInt(), 34 + q * 6); ponto(v.first, v.second - alt, 1, alt, 0xFFFFD447.toInt()); ponto(v.first + (if (q > 1) 1 else -1), v.second - 2, 1, 2, 0xFFFF9A3D.toInt()); ponto(v.first, v.second - 1, 1, 1, -1) }
        for (x in intArrayOf(82, 301)) if (sin(t * 2.2f + x) > .55f) { ponto(x - 2, 60, 5, 1, -1, 190); ponto(x, 58, 1, 5, -1, 190) }
        // holofote: pulsa com o grave e pisca ao trocar de estação
        p.color = 0xFFFFE2A0.toInt(); p.alpha = (6 + nivel * 44 + max(0f, 1 - desde / .7f) * 90).toInt().coerceIn(0, 150); c.drawPath(facho, p)
        for (k in 0 until 16) { val v = (k * .618f + t * .035f) % 1f; val y = 24 + v * 134; val meia = 17 + v * 76; ponto((192 + sin(k * 2.4f + t * .3f) * meia * .85f).roundToInt(), y.roundToInt(), 1, 1, 0xFFFFF3CF.toInt(), (90 + 80 * sin(t * 1.7f + k)).toInt()) }
        ponto(139 + (giro.toInt() % 4), 98, 2, 1, 0xFFFFC2D1.toInt())
        val q = passo; val x = q % 8 * CASAL_L; val y = q / 8 * CASAL_A; p.color = -0x1000000
        c.drawBitmap(pecas[0], android.graphics.Rect(x, y, x + CASAL_L, y + CASAL_A), android.graphics.Rect(152, 78, 152 + CASAL_L, 78 + CASAL_A), p)
        if (tocando) notas(134, 78, 56, t)
        // pétalas: caem quando a estação muda
        if (desde < 4.2f) for (k in 0 until 64) { val r = (k * .618034f) % 1f; val vel = 52 + (k * 37 % 30); val py = desde * vel - (k * 53 % 46); if (py in 0f..205f) {
            val deita = ((t * 5).toInt() + k) % 2 == 0; ponto((r * W + sin(desde * 2.4f + k) * 7).roundToInt(), py.roundToInt(), if (deita) 3 else 2, if (deita) 1 else 2, PETALAS[k % 4], (min(1f, (4.2f - desde) * 1.6f) * 255).toInt()) } }
    }
}

/** O cenário em pixel art atrás da reprodução. Parado no modo leve; pausa com o controle, como os outros enfeites. */
@Composable
fun FundoCenaPixel(id: String, tocando: Boolean, aoMudar: Any?, modifier: Modifier = Modifier) {
    val res = LocalContext.current.resources; val cena = remember(id) { CenaPixel(res, id) }; val img = remember(id) { cena.imagem.asImageBitmap() }
    val tempo = Ritmo.usar(!Perf.lite)
    val ultima = remember { mutableStateOf(aoMudar) }; val quando = remember { mutableFloatStateOf(Float.NEGATIVE_INFINITY) }
    if (ultima.value != aoMudar) { ultima.value = aoMudar; if (!Perf.lite) quando.floatValue = tempo.value }
    Tela(modifier.fillMaxSize()) {
        val t = tempo.value; cena.pintar(t, Radio.grave, tocando && !Perf.lite, t - quando.floatValue)
        // preenche a tela cortando as sobras; em pé, a Noite mostra o abajur, a poltrona e o gato
        val e = max(size.width / CenaPixel.W, size.height / CenaPixel.H); val l = min(CenaPixel.W, (size.width / e).roundToInt().coerceAtLeast(1)); val a = min(CenaPixel.H, (size.height / e).roundToInt().coerceAtLeast(1))
        val foco = if (id == "noite" && l < CenaPixel.W / 2) 244 else CenaPixel.W / 2
        drawImage(img, IntOffset((foco - l / 2).coerceIn(0, CenaPixel.W - l), (CenaPixel.H - a) / 2), IntSize(l, a), IntOffset.Zero, IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.None)
    }
}
