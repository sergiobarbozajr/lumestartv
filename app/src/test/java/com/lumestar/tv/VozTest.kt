package com.lumestar.tv

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.sin

/** O ajuste simples, sem a rede. Mede, tom a tom, quanto a voz se destaca do fundo. Antes, "Diálogos nítidos" dava de 2 a 4 dB; menos de 3 dB quase não se nota. */
class VozTest {
    private val hz = 48000; private val n = hz * 3
    private fun som(canais: Int, f: (Int, Int) -> Double) = FloatArray(n * canais) { i -> f(i / canais, i % canais).toFloat() }
    private fun tom(q: Int, freq: Double, amp: Double) = amp * sin(2 * PI * freq * q / hz)
    /** Nível (dB) de um tom num canal, no último segundo (o começo é o ajuste entrando). */
    private fun nivel(x: FloatArray, canais: Int, c: Int, freq: Double): Double {
        var a = 0.0; var b = 0.0
        for (q in n - hz until n) { val v = x[q * canais + c]; a += v * cos(2 * PI * freq * q / hz); b += v * sin(2 * PI * freq * q / hz) }
        return 20 * log10(hypot(a, b) * 2 / hz + 1e-9)
    }
    private fun passar(x: FloatArray, canais: Int, cfg: AjusteDeSom): FloatArray { val y = x.copyOf(); val d = VozDsp(hz, canais, false); d.ajuste = cfg; var i = 0
        while (i < y.size) { val k = minOf(1024 * canais, y.size - i); d.processar(y, i, k / canais); i += k }; return y }
    private fun voz(forca: Int) = AjusteDeSom(voz = forca)

    private val estereo = som(2) { q, c -> tom(q, 2500.0, .05) + tom(q, 80.0, .15) + (if (c == 0) 1 else -1) * tom(q, 700.0, .1) }
    @Test fun estereoVozSobeEFundoDesce() {
        for ((forca, minimo) in listOf(1 to 5.0, 2 to 10.0, 3 to 15.0)) {
            val y = passar(estereo, 2, voz(forca)); fun dif(f: Double) = nivel(y, 2, 0, f) - nivel(estereo, 2, 0, f)
            assertTrue("força $forca, contra as laterais: ${dif(2500.0) - dif(700.0)}", dif(2500.0) - dif(700.0) >= minimo)
            assertTrue("força $forca, contra o grave: ${dif(2500.0) - dif(80.0)}", dif(2500.0) - dif(80.0) >= minimo)
        }
    }
    private val filme51 = som(6) { q, c -> when (c) { 2 -> tom(q, 1500.0, .05); 3 -> tom(q, 50.0, .2); else -> tom(q, 600.0 + c * 40, .1) } }
    @Test fun filme51LevantaOCanalDaVoz() {
        val y = passar(filme51, 6, voz(2)); val v = nivel(y, 6, 2, 1500.0) - nivel(filme51, 6, 2, 1500.0)
        for ((c, f) in listOf(0 to 600.0, 1 to 640.0, 3 to 50.0, 4 to 760.0)) assertTrue("canal $c", v - (nivel(y, 6, c, f) - nivel(filme51, 6, c, f)) >= 10)
    }
    /** Alguns canais mandam 5.1 "falso": a voz só nos dois da frente e o central mudo. Abaixar os outros sumiria com a voz. */
    @Test fun cincoPontoUmComCentroMudoNaoPerdeAVoz() {
        val x = som(6) { q, c -> if (c < 2) { tom(q, 2500.0, .08) + (if (c == 0) 1 else -1) * tom(q, 700.0, .08) } else 0.0 }
        val y = passar(x, 6, voz(2)); val v = nivel(y, 6, 0, 2500.0) - nivel(x, 6, 0, 2500.0)
        assertTrue("a voz tem de subir: $v", v >= 3); assertTrue(v - (nivel(y, 6, 0, 700.0) - nivel(x, 6, 0, 700.0)) >= 10)
    }
    /** Manual: o usuário diz quantos dB a voz sobe e quantos o fundo desce. */
    @Test fun manualFazOQueONumeroDiz() {
        fun m(v: Int, f: Int): Pair<Double, Double> { val y = passar(filme51, 6, AjusteDeSom(voz = VOZ_MANUAL, vozDb = v, fundoDb = f)); return nivel(y, 6, 2, 1500.0) - nivel(filme51, 6, 2, 1500.0) to nivel(y, 6, 0, 600.0) - nivel(filme51, 6, 0, 600.0) }
        for (f in listOf(0, 6, 12, 18)) assertEquals("fundo -$f dB", -f.toDouble(), m(0, f).second, .7)
        val g = listOf(0, 4, 8, 12).map { m(it, 0).first }; assertEquals(0.0, g[0], .3); assertTrue("cada passo tem de subir: $g", g.zipWithNext().all { (a, b) -> b - a >= 2 })
        assertEquals("mexer só na voz não mexe no fundo", 0.0, m(8, 0).second, .3)
    }
    @Test fun falaBaixaSobeMaisQueFalaAlta() {
        fun ganho(amp: Double): Double { val x = som(2) { q, _ -> tom(q, 1500.0, amp) }; val y = passar(x, 2, voz(2)); return nivel(y, 2, 0, 1500.0) - nivel(x, 2, 0, 1500.0) }
        val baixa = ganho(.02); val alta = ganho(.3); assertTrue("baixa $baixa alta $alta", baixa - alta >= 4)
    }
    @Test fun semFalaOFundoFicaComoEsta() {
        val x = som(6) { q, c -> if (c == 2) 0.0 else tom(q, 600.0, .1) * (if (c == 0) 1 else -1) }
        val y = passar(x, 6, voz(3)); assertEquals(0.0, nivel(y, 6, 0, 600.0) - nivel(x, 6, 0, 600.0), 1.0)
    }
    @Test fun nuncaEstoura() {
        for (c in listOf(1, 2, 6, 8)) { val x = som(c) { q, k -> (if (q / 4800 % 2 == 0) .98 else .1) * sin(2 * PI * (900 + k * 300) * q / hz) }
            for (cfg in listOf(voz(3), AjusteDeSom(graves = 10f, agudos = 10f, voz = 3))) assertTrue("$c canais", passar(x, c, cfg).all { abs(it) <= 1f && !it.isNaN() }) }
    }
    @Test fun gravesEAgudosFazemOQueDizem() {
        val x = som(2) { q, _ -> tom(q, 60.0, .02) + tom(q, 1000.0, .02) + tom(q, 12000.0, .02) }; val y = passar(x, 2, AjusteDeSom(graves = 6f, agudos = -6f))
        fun d(f: Double) = nivel(y, 2, 0, f) - nivel(x, 2, 0, f)
        assertEquals(6.0, d(60.0), 1.0); assertEquals(0.0, d(1000.0), 1.0); assertEquals(-6.0, d(12000.0), 1.0)
    }
    @Test fun trocarDeAjusteNaoEstala() {
        val x = som(2) { q, _ -> tom(q, 440.0, .2) }; val d = VozDsp(hz, 2, false)
        var maior = 0f; var ant = 0f
        for (b in 0 until n / 1024) { d.ajuste = if (b / 20 % 2 == 0) AjusteDeSom() else voz(3); d.processar(x, b * 2048, 1024) }
        for (q in 0 until n / 1024 * 1024) { val v = x[q * 2]; if (q > 0) maior = maxOf(maior, abs(v - ant)); ant = v }
        assertTrue("salto de $maior", maior < .07f)      // o próprio tom anda até 0,0115 por amostra; com +15 dB, 0,065
    }
}

@RunWith(RobolectricTestRunner::class) @Config(sdk = [30])
class SomProcessadorTest {
    private fun passar(p: SomProcessador, enc: Int, canais: Int, dados: ByteArray): ByteArray {
        p.configure(AudioFormat(48000, canais, enc)); p.flush(); val s = java.io.ByteArrayOutputStream(); var i = 0
        while (i < dados.size) { val bytes = if (enc == C.ENCODING_PCM_16BIT) 2 else 4; val k = minOf(960 * canais * bytes, dados.size - i)
            p.queueInput(ByteBuffer.allocateDirect(k).order(ByteOrder.nativeOrder()).apply { put(dados, i, k); flip() }); val o = p.output; val b = ByteArray(o.remaining()); o.get(b); s.write(b); i += k }
        return s.toByteArray()
    }
    private val ruido = ByteArray(96000).also { java.util.Random(3).nextBytes(it) }
    @Test fun desligadoOSomSaiIdentico() { for (c in listOf(1, 2, 6)) { val x = ruido.copyOf(ruido.size / (c * 2) * (c * 2)); assertArrayEquals(x, passar(SomProcessador(), C.ENCODING_PCM_16BIT, c, x)) } }
    @Test fun ligadoMudaOSomEMantemOTamanho() { val p = SomProcessador(); p.ajuste = AjusteDeSom(voz = 2); val y = passar(p, C.ENCODING_PCM_16BIT, 2, ruido); assertEquals(ruido.size, y.size); assertTrue(!y.contentEquals(ruido)); assertEquals(24000L, p.quadros) }
    @Test fun oQueCadaOpcaoLiga() {
        assertEquals(AjusteDeSom(), ajusteDeSom("off", "padrao", 2, 0, 0)); assertEquals(3, ajusteDeSom("dialogo", "padrao", 3, 0, 0).voz)
        assertEquals(2, ajusteDeSom("off", "voz", 2, 0, 0).voz); assertEquals(1, ajusteDeSom("auto", "padrao", 3, 0, 0).voz)
        assertEquals("pedir voz nos dois lugares reforça", 3, ajusteDeSom("dialogo", "voz", 2, 0, 0).voz)
    }

    @Test fun manualZeradoEhOSomOriginal() {
        assertTrue(ajusteDeSom("dialogo", "voz", VOZ_MANUAL, 0, 0, 0, 0).nada); val a = ajusteDeSom("dialogo", "voz", VOZ_MANUAL, 0, 0, 7, 5); assertEquals(AjusteDeSom(voz = VOZ_MANUAL, vozDb = 7, fundoDb = 5), a)
        assertEquals("sem Diálogos nem Voz, o manual não vale", AjusteDeSom(), ajusteDeSom("off", "padrao", VOZ_MANUAL, 0, 0, 7, 5)); assertEquals(1, ajusteDeSom("auto", "padrao", VOZ_MANUAL, 0, 0, 7, 5).voz)
    }
    private fun cap(vararg e: Int) = androidx.media3.exoplayer.audio.AudioCapabilities(intArrayOf(C.ENCODING_PCM_16BIT, *e), 8)
    @Test fun comAjusteODolbyPassaASerDecodificadoNoApp() {
        val c = capacidadesParaAjuste(cap(C.ENCODING_AC3, C.ENCODING_E_AC3)) { true }!!; assertTrue(!c.supportsEncoding(C.ENCODING_AC3) && !c.supportsEncoding(C.ENCODING_E_AC3) && c.supportsEncoding(C.ENCODING_PCM_16BIT))
    }
    @Test fun formatoQueOAparelhoNaoDecodificaContinuaDiretoParaNaoFicarMudo() {
        val c = capacidadesParaAjuste(cap(C.ENCODING_AC3, C.ENCODING_DTS)) { it == "audio/ac3" }!!; assertTrue(!c.supportsEncoding(C.ENCODING_AC3) && c.supportsEncoding(C.ENCODING_DTS))
        assertEquals(null, capacidadesParaAjuste(cap(C.ENCODING_AC3)) { false }); assertEquals(null, capacidadesParaAjuste(cap()) { true })
    }
    @Test fun soAjustePedidoTiraODolbyDireto() {
        assertTrue(ajustePedido("dialogo", "padrao", 2, 0, 0)); assertTrue(ajustePedido("off", "voz", 2, 0, 0)); assertTrue(ajustePedido("off", "padrao", 2, 2, 0))
        assertTrue(!ajustePedido("off", "padrao", 2, 0, 0)); assertTrue("Automático não tira o Dolby da soundbar", !ajustePedido("auto", "padrao", 2, 0, 0))
    }
}
