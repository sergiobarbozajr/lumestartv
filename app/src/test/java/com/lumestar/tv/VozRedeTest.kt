package com.lumestar.tv

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin

/** Separar a fala num filme estéreo (3 s de fala em português feita por sintetizador). */
class VozRedeTest {
    private fun ler(n: String): FloatArray { val b = ByteBuffer.wrap(GZIPInputStream(javaClass.getResourceAsStream("/voz/$n.s16.gz")!!).readBytes()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer(); return FloatArray(b.remaining()) { b.get(it) / 32768f } }
    @After fun volta() { VozSeparada.pesada = false }

    @Test fun igualAoProgramaOriginal() {
        val x = ler("entra"); val c = ler("sai_c"); val r = VozRede(); val a = FloatArray(480); val y = FloatArray(480); var erro = 0.0; var sinal = 0.0
        for (b in 0 until x.size / 480) { System.arraycopy(x, b * 480, a, 0, 480); r.processar(a, y); for (i in 0 until 480) { val d = (y[i] - c[b * 480 + i]).toDouble(); erro += d * d; sinal += c[b * 480 + i].toDouble() * c[b * 480 + i] } }
        val db = 10 * log10(sinal / erro); assertTrue("diferença do original: $db dB", db > 50)
    }

    private val fala = ler("fala")
    /** Ruído de rua com batidas, igual dos dois lados: é o caso em que "meio e laterais" não ajuda. */
    private val fundo = FloatArray(fala.size).also { v -> val r = java.util.Random(5); var a = 0.0; for (q in v.indices) { a += (r.nextGaussian() - a) * .25; v[q] = (a * .12 * (1 + 2 * Math.exp(-(q % 24000) / 2500.0))).toFloat() } }
    private fun estereo(voz: Boolean, som: Boolean) = FloatArray(fala.size * 2) { i -> (if (voz) fala[i / 2] else 0f) + (if (som) fundo[i / 2] else 0f) }
    private fun passar(x: FloatArray, canais: Int, forca: Int, rede: Boolean = true): FloatArray { val y = x.copyOf(); val d = VozDsp(48000, canais, rede); d.ajuste = AjusteDeSom(voz = forca); var i = 0
        while (i < y.size) { val k = minOf(1024 * canais, y.size - i); d.processar(y, i, k / canais); i += k }; return y }
    /** Fala contra o resto, em dB, no canal pedido (depois do 1º meio segundo). */
    private fun falaSobreResto(y: FloatArray, canais: Int, atraso: Int, c: Int = 0): Double {
        var ab = 0.0; var bb = 0.0; val de = 24000; for (q in de until fala.size - 960) { val v = y[(q + atraso) * canais + c].toDouble(); ab += v * fala[q]; bb += fala[q].toDouble() * fala[q] }
        val g = ab / bb; var r = 0.0; for (q in de until fala.size - 960) { val d = y[(q + atraso) * canais + c] - g * fala[q]; r += d * d }; return 10 * log10(g * g * bb / r)
    }
    @Test fun estereoComFundoNoMeioAFalaSeDestaca() {
        val x = estereo(true, true); val antes = falaSobreResto(x, 2, 0)
        fun so(resto: Float): Double { val y = x.copyOf(); VozSeparada(48000, 2).processar(y, 0, fala.size, true, resto); return falaSobreResto(y, 2, 960) }
        val s = so(.4f); val f = so(.16f); println("ESTEREO antes $antes suave $s forte $f"); assertTrue("$antes → $s", s - antes >= 3); assertTrue("$antes → $f", f - antes >= 5)
    }
    private fun ligou(canais: Int, x: FloatArray): Boolean { val com = passar(x, canais, 2); val sem = passar(x, canais, 2, false); val de = com.size * 3 / 4; return (de until com.size).any { abs(com[it] - sem[it]) > .01f } }
    /** 9 s: a rede entra depois de 3 s sem nada no canal da voz, e nunca quando o centro tem fala. */
    @Test fun cincoPontoUmSoUsaARedeSeOCentroForMudo() {
        val n = fala.size; val mudo = FloatArray(n * 18) { i -> if (i % 6 < 2) fala[i / 6 % n] + fundo[i / 6 % n] else 0f }; val certo = FloatArray(n * 18) { i -> if (i % 6 == 2 && i / 6 > 4800) fala[i / 6 % n] else if (i % 6 < 2) fundo[i / 6 % n] else 0f }
        assertTrue(ligou(6, mudo)); assertTrue(!ligou(6, certo))
    }
    @Test fun semFalaOSomFicaComoEsta() {
        val x = estereo(false, true); val y = passar(x, 2, 3); fun e(z: FloatArray): Double { var s = 0.0; for (i in 96000 until z.size - 2000) s += z[i] * z[i]; return 10 * log10(s) }
        assertEquals(0.0, e(y) - e(x), 1.0)
    }
    /** Relógio de mentira: cada bloco de 10 ms "leva" o tempo dado. */
    private fun comAparelhoQueLeva(ms: Double): Boolean { var t = 0L; val v = VozSeparada(48000, 2) { t += (ms * 1e6).toLong(); t }; val x = FloatArray(48000 * 2); for (b in 0 until 3) { x.fill(.01f); v.processar(x, 0, 48000, true, .25f) }; return v.ativa }
    @Test fun aparelhoFracoVoltaAoAjusteSimples() { assertTrue("5 ms em cada 10 é demais", !comAparelhoQueLeva(5.0)); assertTrue(VozSeparada.pesada) }
    @Test fun aparelhoBomContinua() { assertTrue(comAparelhoQueLeva(1.0)); assertTrue(!VozSeparada.pesada) }
    @Test fun ligarEDesligarNaoEstala() {
        val x = FloatArray(48000 * 6) { i -> (.2 * sin(2 * PI * 440 * (i / 2) / 48000)).toFloat() }; val d = VozDsp(48000, 2); for (b in 0 until x.size / 2048) { d.ajuste = AjusteDeSom(voz = if (b / 20 % 2 == 0) 0 else 3); d.processar(x, b * 2048, 1024) }
        var maior = 0f; for (q in 1 until x.size / 2048 * 1024) maior = maxOf(maior, abs(x[q * 2] - x[q * 2 - 2])); assertTrue("salto de $maior", maior < .07f)
    }
}
