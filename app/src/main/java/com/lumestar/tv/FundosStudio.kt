package com.lumestar.tv

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Fundos aprovados no LumeStar Studio (0.16.5), desenhados igual ao Studio:
 *  - "malha": cada cor é uma mancha elíptica (60% × 55% da tela) que some até 70% do raio; a última cor é a base;
 *  - "radial": círculo a partir de 50% × 40% até o canto mais distante;
 *  - estrelas por cima (as mesmas do tema Cosmo) e véu escuro para leitura quando o fundo é uma imagem.
 */
object FundoStudio {
    /** HSL do Studio (graus, 0–1, 0–1) para cor. */
    fun hsl(h: Float, s: Float, l: Float): Color {
        val a = s * minOf(l, 1 - l)
        fun f(n: Int): Float { val k = (n + h / 30f) % 12f; return l - a * maxOf(-1f, minOf(k - 3f, 9f - k, 1f)) }
        return Color(f(0).coerceIn(0f, 1f), f(8).coerceIn(0f, 1f), f(4).coerceIn(0f, 1f))
    }
    /** Tema Cósmico · fundo das abas (aprovado em 13/12). */
    val COSMICO_ABAS = Malha(listOf(hsl(74f, .70f, .30f), hsl(119f, .75f, .30f), hsl(284f, .65f, .28f), hsl(134f, .55f, .06f)), 276)
    /** Tema Neon · fundo da tela de reprodução da Rádio (aprovado em 13/12). */
    val NEON_REPRODUCAO = Malha(listOf(hsl(276f, .80f, .40f), hsl(36f, .75f, .34f), hsl(156f, .80f, .38f), hsl(276f, .50f, .06f)), 77)
    /** Configurações › Tema do app (aprovado em 13/12). */
    val APARENCIA = Malha(listOf(Color(0xFF6D3CFF), Color(0xFFFF4FD8), Color(0xFF0A0418)), 135)
    /** Rádio · tela inicial: radial roxo com estrelas (aprovado em 13/12). */
    val RADIO = listOf(0f to hsl(257f, .55f, .25f), .5f to hsl(272f, .60f, .08f), 1f to hsl(257f, .40f, .03f))
    /** Tema Cósmico · tela de reprodução: a paisagem "Mundo" escurecida em 40%. */
    const val COSMICO_REPRODUCAO_ESCURECER = .40f

    class Malha(val cores: List<Color>, val angulo: Int)
    private val POS = listOf(18f to 22f, 82f to 18f, 70f to 82f, 22f to 78f, 50f to 50f)

    /** As manchas da malha, na ordem de desenho do Studio (a primeira cor fica por cima). */
    fun manchas(m: Malha): List<Triple<Color, Float, Float>> {
        val k = (m.angulo / 72f).roundToInt()
        return m.cores.dropLast(1).mapIndexed { i, c -> val (x, y) = POS[(i + k) % POS.size]; Triple(c, x / 100f, y / 100f) }
    }
}

@Composable
fun FundoMalha(m: FundoStudio.Malha, modifier: Modifier = Modifier) {
    val base = m.cores.last()
    val manchas = remember(m) { FundoStudio.manchas(m) }
    Canvas(modifier.fillMaxSize()) {
        drawRect(base)
        val rx = size.width * .60f; val ry = size.height * .55f
        for ((c, px, py) in manchas.asReversed()) {
            val centro = Offset(size.width * px, size.height * py)
            scale(1f, ry / rx, pivot = centro) {
                drawCircle(Brush.radialGradient(0f to c, .7f to c.copy(alpha = 0f), center = centro, radius = rx), radius = rx, center = centro)
            }
        }
    }
}

@Composable
fun FundoRadialStudio(paradas: List<Pair<Float, Color>>, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxSize()) {
        val c = Offset(size.width * .5f, size.height * .4f)
        val r = sqrt(c.x * c.x + (size.height - c.y) * (size.height - c.y)).coerceAtLeast(1f)
        drawRect(Brush.radialGradient(*paradas.toTypedArray(), center = c, radius = r))
    }
}

/** Estrelas por cima do fundo (as mesmas do tema Cosmo), geradas uma vez em segundo plano. */
@Composable
fun EstrelasStudio(alpha: Float = .75f) {
    var estrelas by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(Unit) { estrelas = withContext(Dispatchers.Default) { try { Fundos.estrelas() } catch (e: Throwable) { null } } }
    estrelas?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = alpha) }
}

/** Imagem de cenário escurecida (fundo "imagem" do Studio com "Escurecer"). */
@Composable
fun FundoImagemEscura(img: Int, escurecer: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize()) {
        Image(painterResource(img), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Color(0xFF050210).copy(alpha = escurecer)))
    }
}
