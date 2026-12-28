package com.lumestar.tv

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * As ondas sonoras da reprodução em pixel art (pedido do Sérgio, 28/12): o mesmo efeito de antes — sobem com o grave da
 * rádio, do amarelo ao azul — desenhado em quadradinhos, a uns 14 quadros por segundo (o "salto" do pixel art, e mais leve).
 */
object OndaPixelArte {
    /** Quantos quadradinhos a coluna [i] acende para cada lado do meio (0 = só a linha do meio). */
    fun altura(i: Int, colunas: Int, t: Float, grave: Float, tocando: Boolean, meias: Int): Int {
        if (!tocando || colunas < 2) return 0
        val u = i / (colunas - 1f); val env = Math.pow(sin(Math.PI * u), .7).toFloat()
        val ruido = .5f + .5f * sin(i * 1.7f + t * 6.1f) * sin(i * .63f - t * 3.3f)
        return ((.18f + .82f * ruido * (.55f + grave * .9f)) * env * meias).roundToInt().coerceIn(0, meias)
    }
    /** Crista da onda do mar na coluna [i], em quadradinhos a partir da base. */
    fun crista(camada: Int, i: Int, colunas: Int, fase: Float, grave: Float, linhas: Int): Int {
        val amp = linhas * (.05f + camada * .022f) * (1f + grave * (3.2f - camada * .4f)); val comp = colunas / (1.1f + camada * .4f)
        return (linhas * (.4f - camada * .1f) + amp * sin((i / comp) * 6.283f + fase * (1f + camada * .35f) + camada)).roundToInt().coerceIn(1, linhas)
    }
    // poucas cores, como num jogo antigo: amarelo → laranja → rosa → roxo → azul → ciano
    val CORES = longArrayOf(0xFFFFD447, 0xFFFFB13D, 0xFFFF8A5C, 0xFFFF6F9F, 0xFFC77DFF, 0xFF8C7BFF, 0xFF5AA8FF, 0xFF57D8FF).map { Color(it) }
    fun cor(i: Int, colunas: Int) = CORES[(i * CORES.size / colunas.coerceAtLeast(1)).coerceIn(0, CORES.lastIndex)]
}

/** Relógio das ondas: conta quadros de pixel art e suaviza o grave (sobe rápido, desce macio). Parada: não gasta nada. */
@Composable
private fun relogioPixel(tocando: Boolean): Pair<androidx.compose.runtime.IntState, androidx.compose.runtime.FloatState> {
    val quadro = remember { mutableIntStateOf(0) }; val nivel = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(tocando) {
        if (!tocando) { nivel.floatValue = 0f; return@LaunchedEffect }
        while (true) { delay(70); val g = Radio.grave; val v = nivel.floatValue; nivel.floatValue = if (g > v) v + (g - v) * .7f else v * .72f; quadro.intValue++ }
    }
    return quadro to nivel
}

/** Onda da barra: quadradinhos espelhados em volta da linha do meio. */
@Composable
fun OndaPixel(tocando: Boolean, modifier: Modifier) {
    val (quadro, nivel) = relogioPixel(tocando)
    Canvas(modifier) {
        val lado = 3.dp.toPx().roundToInt().coerceAtLeast(2); val passo = lado + 1.dp.toPx().roundToInt().coerceAtLeast(1)
        val colunas = (size.width / passo).toInt(); val meias = ((size.height / passo - 1) / 2).toInt().coerceAtLeast(1)
        val x0 = ((size.width - colunas * passo) / 2).toInt(); val meio = ((size.height - lado) / 2).toInt(); val t = quadro.intValue * .07f
        for (i in 0 until colunas) {
            val n = OndaPixelArte.altura(i, colunas, t, nivel.floatValue, tocando, meias); val c = OndaPixelArte.cor(i, colunas)
            for (k in -n..n) drawRect(if (n > 0 && kotlin.math.abs(k) == n) Color.White else c, Offset((x0 + i * passo).toFloat(), (meio + k * passo).toFloat()), Size(lado.toFloat(), lado.toFloat()), alpha = if (tocando) 1f else .55f)
        }
    }
}

/** Ondas do mar da base da tela em quadradinhos: três camadas que sobem com o grave, com a crista mais clara. */
@Composable
fun MarPixel(tocando: Boolean, modifier: Modifier) {
    val (quadro, nivel) = relogioPixel(tocando)
    Canvas(modifier) {
        val lado = 6.dp.toPx().roundToInt().coerceAtLeast(3).toFloat(); val colunas = kotlin.math.ceil(size.width / lado).toInt(); val linhas = (size.height / lado).toInt().coerceAtLeast(3)
        val f = quadro.intValue * .07f; val n = nivel.floatValue
        val cores = arrayOf(Color(0xFF3D8BFF), Color(0xFF8C7BFF), Color(0xFF57D8FF))
        for (camada in 0 until 3) for (i in 0 until colunas) {
            val h = OndaPixelArte.crista(camada, i, colunas, f, n, linhas); val y = size.height - h * lado
            drawRect(cores[camada], Offset(i * lado, y), Size(lado, h * lado), alpha = if (tocando) .26f else .16f)
            drawRect(cores[camada], Offset(i * lado, y), Size(lado, lado), alpha = if (tocando) .6f else .3f)
        }
    }
}
