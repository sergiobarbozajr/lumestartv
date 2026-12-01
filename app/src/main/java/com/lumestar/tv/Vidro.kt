package com.lumestar.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min

/**
 * Vidro fosco (glassmorphism) dos temas com [Pal.vidro]. O desfoque de verdade por trás de um painel (RenderEffect)
 * só existe no Android 12+; aqui o fundo do tema, que é uma imagem parada, é desfocado UMA vez numa cópia pequena e
 * cada painel desenha o pedaço dela que fica atrás dele. Funciona em qualquer aparelho e quase não custa nada.
 * Limite conhecido: o pedaço é recalculado quando o painel é redesenhado, então só vai em superfícies grandes e
 * paradas (menu, painéis, janelas), não em cartões que rolam.
 */
object Vidro {
    var desfocado by mutableStateOf<ImageBitmap?>(null)
        private set
    private var de = 0

    /** Tema pede vidro e o aparelho não está no modo leve (aí os painéis ficam só translúcidos). */
    val ativo get() = C.pal.vidro && !Perf.lite

    fun preparar(c: Context) {
        val img = C.pal.img
        if (!C.pal.vidro || img == 0) { desfocado = null; de = 0; return }
        if (img == de) return
        de = img
        val app = c.applicationContext
        Thread {
            val b = try {
                BitmapFactory.decodeResource(app.resources, img, BitmapFactory.Options().apply { inSampleSize = 8 })
            } catch (e: Throwable) { null }
            if (b != null && img == de) desfocado = desfocar(b, 4).asImageBitmap()
        }.start()
    }

    /** Desfoque de caixa em 3 passadas (vira quase gaussiano) numa imagem pequena (~240×135). */
    internal fun desfocar(src: Bitmap, r: Int): Bitmap {
        val w = src.width; val h = src.height
        var px = IntArray(w * h).also { src.getPixels(it, 0, w, 0, 0, w, h) }
        var tmp = IntArray(w * h)
        repeat(3) {
            passada(px, tmp, w, h, r, true); passada(tmp, px, w, h, r, false)
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun passada(a: IntArray, b: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val linhas = if (horizontal) h else w; val tam = if (horizontal) w else h
        for (l in 0 until linhas) {
            var sr = 0; var sg = 0; var sb = 0
            fun at(i: Int): Int { val k = i.coerceIn(0, tam - 1); return if (horizontal) a[l * w + k] else a[k * w + l] }
            for (i in -r..r) { val p = at(i); sr += (p shr 16) and 255; sg += (p shr 8) and 255; sb += p and 255 }
            val n = 2 * r + 1
            for (i in 0 until tam) {
                val o = if (horizontal) l * w + i else i * w + l
                b[o] = (0xFF shl 24) or ((sr / n) shl 16) or ((sg / n) shl 8) or (sb / n)
                val sai = at(i - r); val entra = at(i + r + 1)
                sr += ((entra shr 16) and 255) - ((sai shr 16) and 255)
                sg += ((entra shr 8) and 255) - ((sai shr 8) and 255)
                sb += (entra and 255) - (sai and 255)
            }
        }
    }
}

/** Painel de vidro fosco; sem tema de vidro (ou no modo leve), vira o painel liso de sempre, com [tom] e [borda] iguais aos de antes. */
fun Modifier.vidro(shape: Shape = RoundedCornerShape(16.dp), tom: Color = C.panel, borda: Color? = C.line, alfa: () -> Float = { 1f }): Modifier =
    vidro(shape, tom, borda?.let { SolidColor(it) }, alfa)

fun Modifier.vidro(shape: Shape, tom: Color = C.panel, borda: Brush?, alfa: () -> Float = { 1f }): Modifier = composed {
    if (!Vidro.ativo) {
        val liso = this.background(tom, shape)
        return@composed if (borda != null) liso.border(1.dp, borda, shape) else liso
    }
    val pos = remember { FloatArray(4) }   // x, y do painel e largura, altura da tela (px)
    val fundo = Vidro.desfocado
    this.onGloballyPositioned { c ->
        val p = c.positionInRoot(); val r = c.findRootCoordinates().size
        pos[0] = p.x; pos[1] = p.y; pos[2] = r.width.toFloat(); pos[3] = r.height.toFloat()
    }.drawWithCache {
        val contorno = shape.createOutline(size, layoutDirection, this)
        val caminho = Path().apply { addOutline(contorno) }
        val reflexo = Brush.verticalGradient(listOf(Color.White.copy(alpha = .07f), Color.Transparent), endY = min(size.height, 40.dp.toPx()))
        val linha = 1.dp.toPx()
        onDrawWithContent {
            val a = alfa()
            if (a > 0f) clipPath(caminho) {
                if (fundo != null && pos[2] > 0f) {
                    // mesma conta do fundo do tema: imagem cobrindo a tela, encostada à direita
                    val esc = max(pos[2] / fundo.width, pos[3] / fundo.height)
                    val ox = pos[2] - fundo.width * esc; val oy = (pos[3] - fundo.height * esc) / 2f
                    val sw = (size.width / esc).toInt().coerceIn(1, fundo.width)
                    val sh = (size.height / esc).toInt().coerceIn(1, fundo.height)
                    val sx = ((pos[0] - ox) / esc).toInt().coerceIn(0, fundo.width - sw)
                    val sy = ((pos[1] - oy) / esc).toInt().coerceIn(0, fundo.height - sh)
                    drawImage(fundo, IntOffset(sx, sy), IntSize(sw, sh), dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                        alpha = .9f * a, filterQuality = FilterQuality.Low)
                }
                drawRect(C.panel, alpha = a)   // no vidro a cor é sempre a do tema (translúcida)
                drawRect(reflexo, size = Size(size.width, min(size.height, 40.dp.toPx())), alpha = a)
            }
            drawContent()
            if (borda != null && a > 0f) drawOutline(contorno, borda, alpha = a, style = Stroke(linha))
        }
    }
}
