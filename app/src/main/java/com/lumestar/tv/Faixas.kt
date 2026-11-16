package com.lumestar.tv

import android.graphics.Bitmap
import kotlin.math.abs

/**
 * Faixas pretas medidas em vários quadros (6 em 1,5 s).
 * A faixa de verdade é escura e parada em todos os quadros; uma cena escura muda de um quadro para outro.
 * Legenda queimada dentro da faixa (texto que acende e apaga) não interrompe a faixa, mas é guardada
 * para o corte nunca passar por cima dela.
 * O corte é sempre a mesma ampliação na altura e na largura (nunca estica a imagem), em 3 níveis.
 */
object Faixas {
    const val W = 192
    const val H = 108

    /** [v] e [h]: fração da altura e da largura ocupada pelas faixas (somando os dois lados).
     *  [margemLegenda]: distância da borda até a legenda queimada mais perto dela (fração da altura), ou null. */
    class Medida(val v: Float, val h: Float, val margemLegenda: Float?) {
        val temFaixa get() = v >= .03f || h >= .03f
    }

    /** Quanto de cada faixa cada nível tira: 1 suave (1/3), 2 médio (2/3), 3 total. */
    private val NIVEIS = floatArrayOf(0f, .34f, .67f, 1f)
    val NOMES_NIVEL = listOf("Desligado", "Nível 1 · suave", "Nível 2 · médio", "Nível 3 · total")

    /** null = não deu para medir (menos de 4 fotos, imagem toda escura ou foto preta). */
    fun medir(quadros: List<Bitmap>): Medida? {
        val qs = quadros.filter { it.width == W && it.height == H }
        if (qs.size < 4) return null
        val px = IntArray(W * H)
        val lum = qs.map { b ->
            b.getPixels(px, 0, W, 0, 0, W, H)
            IntArray(W * H) { i -> val p = px[i]; (((p shr 16) and 255) * 3 + ((p shr 8) and 255) * 6 + (p and 255)) / 10 }
        }
        return medirLum(lum)
    }

    /** O cálculo em si, sobre a luminância (0..255) de cada quadro W×H. */
    fun medirLum(fr: List<IntArray>): Medida? {
        val n = fr.size
        if (n < 4) return null
        // nível do preto deste vídeo: o mais escuro das bordas (canal de TV às vezes manda "preto" acinzentado)
        var preto = 255
        for (f in fr) {
            for (x in 0 until W) preto = minOf(preto, f[x], f[(H - 1) * W + x])
            for (y in 0 until H) preto = minOf(preto, f[y * W], f[y * W + W - 1])
        }
        val escuro = (maxOf(preto, 16) + 14).coerceAtMost(48)
        val cl = Array(n) { IntArray(H) }; val cc = Array(n) { IntArray(W) }
        val ml = Array(n) { IntArray(H) }; val mc = Array(n) { IntArray(W) }
        var claroTotal = 0L
        // Linhas e colunas são julgadas só pela parte central: o logotipo do canal (no canto, dentro da faixa)
        // não impede mais de achar a faixa — antes, um logo parado no canto fazia a faixa "não existir".
        val xa = W * 22 / 100; val xb = W - xa; val ya = H * 20 / 100; val yb = H - ya
        fr.forEachIndexed { q, f ->
            val sc = IntArray(W)
            for (y in 0 until H) {
                var s = 0
                for (x in 0 until W) {
                    val l = f[y * W + x]
                    if (l > escuro) claroTotal++
                    if (x in xa until xb) { s += l; if (l > escuro) cl[q][y]++ }
                    if (y in ya until yb) { sc[x] += l; if (l > escuro) cc[q][x]++ }
                }
                ml[q][y] = s / (xb - xa)
            }
            for (x in 0 until W) mc[q][x] = sc[x] / (yb - ya)
        }
        if (claroTotal < W.toLong() * H * n / 200) return null

        fun parada(m: Array<IntArray>, i: Int) = (0 until n).maxOf { m[it][i] } - (0 until n).minOf { m[it][i] } <= 6
        fun linhaLimpa(y: Int) = (0 until n).all { cl[it][y] <= (xb - xa) / 50 } && parada(ml, y)
        fun colLimpa(x: Int) = (0 until n).all { cc[it][x] <= (yb - ya) / 50 } && parada(mc, x)
        // texto queimado: apagado na maioria dos quadros e, quando acende, pouco da linha (letras, não cena)
        fun linhaTexto(y: Int): Boolean {
            val acesas = (0 until n).count { cl[it][y] > (xb - xa) / 50 }
            return acesas in 1..(n * 6 / 10) && (0 until n).all { cl[it][y] <= (xb - xa) * 45 / 100 }
        }

        /** Faixa a partir de uma borda: anda enquanto acha linha limpa (ou texto), mas só conta até a última limpa. */
        fun faixa(limite: Int, limpa: (Int) -> Boolean, texto: ((Int) -> Boolean)?): Pair<Int, Int?> {
            var fim = 0; var textoMaisPerto: Int? = null; var i = 0
            while (i < limite) {
                if (limpa(i)) fim = i + 1
                else if (texto != null && texto(i)) { if (textoMaisPerto == null) textoMaisPerto = i }
                else break
                i++
            }
            // texto só vale se ficou dentro da faixa (entre a borda e a última linha limpa)
            return fim to textoMaisPerto?.takeIf { it < fim }
        }
        val (top, txTop) = faixa(H * 3 / 10, { linhaLimpa(it) }, { linhaTexto(it) })
        val (bot, txBot) = faixa(H * 3 / 10, { linhaLimpa(H - 1 - it) }, { linhaTexto(H - 1 - it) })
        val (lef, _) = faixa(W * 3 / 10, { colLimpa(it) }, null)
        val (rig, _) = faixa(W * 3 / 10, { colLimpa(W - 1 - it) }, null)

        // faixas de cinema são iguais dos dois lados; se uma é bem menor (logo ou cena), usa a menor para não cortar demais
        val v = if (abs(top - bot) > 4) 2 * minOf(top, bot) else top + bot
        val h = if (abs(lef - rig) > 6) 2 * minOf(lef, rig) else lef + rig
        val margem = listOfNotNull(txTop, txBot).minOrNull()?.let { it / H.toFloat() }
        return Medida(if (v / H.toFloat() > .03f) v / H.toFloat() else 0f, if (h / W.toFloat() > .03f) h / W.toFloat() else 0f, margem)
    }

    /**
     * Ampliação igual na altura e na largura para o nível escolhido.
     * Só uma das faixas (cinema ou 4:3): tira a parte do nível dela. As duas (janela): no nível 3 tira a maior,
     * nos outros a menor, para não cortar a imagem. Nunca corta por cima de legenda queimada.
     */
    fun zoom(m: Medida, nivel: Int): Float {
        val a = NIVEIS[nivel.coerceIn(0, 3)]
        if (a == 0f || !m.temFaixa) return 1f
        val zv = 1f / (1f - a * m.v); val zh = 1f / (1f - a * m.h)
        var z = when { m.v < .01f -> zh; m.h < .01f -> zv; nivel >= 3 -> maxOf(zv, zh); else -> minOf(zv, zh) }
        // cada borda perde (1 - 1/z) / 2 da altura: fica antes da legenda, com uma folga de 1%
        m.margemLegenda?.let { mg -> val c = (mg - .01f).coerceAtLeast(0f); z = minOf(z, 1f / (1f - 2 * c)) }
        return z.coerceIn(1f, 1.6f)
    }

    /** Duas medições "iguais" (diferença de até 2% em cada direção). */
    fun perto(a: Medida, b: Medida) = abs(a.v - b.v) <= .02f && abs(a.h - b.h) <= .02f
}

/**
 * Aprendizado das faixas: quando o usuário amplia a tela na mão, o ajuste fica guardado só para aquele conteúdo
 * (não vaza para os outros vídeos) e vale de novo quando ele voltar. Também fica registrado o que o automático
 * tinha medido, para mostrar onde o cálculo errou (faixa que existia e não foi achada).
 */
object FaixasAprendidas {
    private fun chave(id: String) = "fx:" + id.hashCode()
    /** Ampliação (%) guardada para o conteúdo, ou null. */
    fun ampliar(id: String): Int? = try { PP.sp.getInt(chave(id), -1).takeIf { it >= 0 } } catch (e: Throwable) { null }
    fun guardar(id: String, v: Int, medida: Faixas.Medida?) {
        try { PP.sp.edit().putInt(chave(id), v).apply() } catch (e: Throwable) {}
        android.util.Log.i("LumeStar", "faixas: aprendido ajuste manual de $v% (automático tinha medido v=${medida?.v ?: -1f} h=${medida?.h ?: -1f})")
    }
    fun esquecer(id: String) { try { PP.sp.edit().remove(chave(id)).apply() } catch (e: Throwable) {} }
}
