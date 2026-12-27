package com.lumestar.tv

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Espera em arte de pixel: desenhos de 16×16 pontos feitos para o LumeStarTV, 4 quadros cada.
 * Cada quadro é uma imagem minúscula montada uma vez e esticada sem suavizar; troca 6 vezes por segundo e só o
 * quadradinho é repintado. Por isso roda até no modo leve, onde a espera costuma ser maior.
 */
enum class Espera { RADIO, TV, ESTRELA }

object PixelArte {
    const val LADO = 16
    private val CORES = mapOf(
        'k' to 0xFF1A1F47.toInt(), 'b' to 0xFF4F9DFF.toInt(), 'l' to 0xFFB48CFF.toInt(), 'c' to 0xFF7FE3FF.toInt(),
        'w' to 0xFFF4F7FF.toInt(), 'y' to 0xFFFFD166.toInt(), 'p' to 0xFFFF7AD9.toInt(), 'd' to 0xFF2C3570.toInt())

    private val RADIO = listOf(
        "................", "............w...", "...........w....", "..........w.....", ".........w......", "..bbbbbbbbbbbb..", ".bddddddddddddb.", ".bdkkkkddccccdb.",
        ".bkwwwwkdddddddb", ".bkwllwkdyydyydb", ".bkwllwkdddddddb", ".bkwwwwkdccccddb", ".bdkkkkddddddddb", ".bddddddddddddb.", "..bbbbbbbbbbbb..", "...k........k...").map { it.take(16) }
    private val TV = listOf(
        "....w......w....", ".....w....w.....", "......w..w......", ".......ww.......", ".bbbbbbbbbbbbbb.", ".bkkkkkkkkkkdyb.", ".bkkkkkkkkkkddb.", ".bkkkkkkkkkkdpb.",
        ".bkkkkkkkkkkddb.", ".bkkkkkkkkkkdcb.", ".bkkkkkkkkkkddb.", ".bkkkkkkkkkkdcb.", ".bbbbbbbbbbbbbb.", "...bb......bb...", "..bb........bb..", "................")
    private val ESTRELA = listOf(
        "................", ".......yy.......", ".......yy.......", "......yyyy......", "......ywwy......", ".yyyyyywwyyyyyy.", "..yyywwwwwwyyy..", "...yywwwwwwyy...",
        "....ywwwwwwy....", "....yywwwwyy....", "...yyyywwyyyy...", "...yyyy..yyyy...", "..yyy......yyy..", "..y..........y..", "................", "................")

    private fun base(l: List<String>) = IntArray(LADO * LADO) { i -> CORES[l[i / LADO].getOrElse(i % LADO) { '.' }] ?: 0 }

    /** Pontos de um quadro (0 a 3), linha por linha, em ARGB. */
    fun pontos(e: Espera, quadro: Int): IntArray {
        val q = ((quadro % 4) + 4) % 4
        val p = base(when (e) { Espera.RADIO -> RADIO; Espera.TV -> TV; Espera.ESTRELA -> ESTRELA })
        fun por(x: Int, y: Int, c: Char) { if (x in 0 until LADO && y in 0 until LADO) p[y * LADO + x] = CORES.getValue(c) }
        when (e) {
            Espera.RADIO -> {   // ondas saindo da antena e o ponteiro andando no visor
                if (q >= 1) { por(13, 0, 'c'); por(14, 1, 'c') }
                if (q >= 2) { por(10, 0, 'l'); por(10, 1, 'l'); por(14, 3, 'l'); por(13, 3, 'l') }
                if (q == 3) { por(8, 0, 'p'); por(8, 1, 'p'); por(15, 4, 'p'); por(14, 4, 'p') }
                por(9 + q, 7, 'p')
            }
            Espera.TV -> {      // uma estrelinha atravessa a tela
                val x = 3 + q * 2; val y = 8 - (if (q == 1 || q == 2) 1 else 0)
                por(x, y, 'w'); por(x - 1, y, 'c'); por(x + 1, y, 'c'); por(x, y - 1, 'c'); por(x, y + 1, 'c')
                if (q > 0) por(x - 2, y + 1, 'l'); if (q > 1) por(x - 3, y + 1, 'd')
            }
            Espera.ESTRELA -> { // brilhos em volta, em roda
                val v = listOf(2 to 2, 13 to 2, 14 to 9, 1 to 9)
                val (x, y) = v[q]; por(x, y, 'w'); por(x - 1, y, 'c'); por(x + 1, y, 'c'); por(x, y - 1, 'c'); por(x, y + 1, 'c')
                val (a, b) = v[(q + 3) % 4]; por(a, b, 'l')
            }
        }
        return p
    }

    private val prontos = HashMap<Espera, List<ImageBitmap>>()
    fun quadros(e: Espera): List<ImageBitmap> = prontos.getOrPut(e) {
        (0 until 4).map { android.graphics.Bitmap.createBitmap(pontos(e, it), LADO, LADO, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap() }
    }
}

/** Só o desenho animado. */
@Composable
fun DesenhoEspera(tipo: Espera, lado: Dp = 48.dp, modifier: Modifier = Modifier) {
    val fotos = remember(tipo) { PixelArte.quadros(tipo) }
    val q = remember { mutableIntStateOf(0) }
    LaunchedEffect(tipo) { while (true) { delay(165); q.intValue++ } }
    Canvas(modifier.size(lado)) {
        // múltiplo inteiro de 16 para os pontos ficarem todos do mesmo tamanho
        val n = (size.minDimension / PixelArte.LADO).toInt().coerceAtLeast(1) * PixelArte.LADO
        drawImage(fotos[q.intValue % 4], IntOffset.Zero, IntSize(PixelArte.LADO, PixelArte.LADO),
            IntOffset(((size.width - n) / 2).toInt(), ((size.height - n) / 2).toInt()), IntSize(n, n), filterQuality = FilterQuality.None)
    }
}

/**
 * Espera com texto. Só aparece se demorar mais de [atraso] ms: carregamento rápido não pisca nada na tela.
 * O espaço fica reservado desde o começo, então nada pula quando ela aparece.
 */
@Composable
fun Carregando(tipo: Espera, texto: String, modifier: Modifier = Modifier, lado: Dp = 48.dp, tamanho: Int = 12, deitado: Boolean = false, atraso: Long = 250) {
    var ver by remember { mutableStateOf(atraso <= 0) }
    LaunchedEffect(Unit) { if (!ver) { delay(atraso); ver = true } }
    if (deitado) Row(modifier.height(lado), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (ver) { DesenhoEspera(tipo, lado); T(texto, tamanho, C.muted, FontWeight.SemiBold, maxLines = 1) }
    } else Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(lado)) { if (ver) DesenhoEspera(tipo, lado) }
        Box(Modifier.height((tamanho * 1.5f).dp)) { if (ver) T(texto, tamanho, C.muted, FontWeight.SemiBold, maxLines = 1) }
    }
}

/** Linhas vazias no lugar da lista que ainda vem: a tela já nasce com o formato final. */
@Composable
fun LinhasVazias(n: Int, altura: Dp, cor: Color = Color(0x1A8FA3E8)) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(n) { i ->
            Row(Modifier.fillMaxWidth().height(altura).clip(RoundedCornerShape(6.dp)).background(cor), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(44.dp)); Box(Modifier.width((90 + (i * 37) % 80).dp).height(8.dp).clip(RoundedCornerShape(4.dp)).background(cor))
            }
        }
    }
}
