package com.lumestar.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Contas do "Baixar em 4K". A conversão de verdade roda no emulador (tools/teste.sh). */
class QuatroTest {
    @Test fun mantemAProporcaoECabeEm4k() {
        assertEquals(3840 to 2160, Quatro.alvo(1920, 1080)); assertEquals(3840 to 1600, Quatro.alvo(1920, 800)); assertEquals(3840 to 2160, Quatro.alvo(1280, 720))
        assertEquals("4:3 não passa da altura (antes pedia 3840×2880 e o chip recusava)", 2880 to 2160, Quatro.alvo(640, 480))
        for (l in 320..1920 step 7) for (a in 240..1080 step 11) { val (x, y) = Quatro.alvo(l, a); assertTrue(x % 2 == 0 && y % 2 == 0 && x in 2..3840 && y in 2..2160); assertEquals(l.toDouble() / a, x.toDouble() / y, .02 * l / a) }
    }
    @Test fun filmeQueJaEh4kNaoEhConvertido() { assertTrue(Quatro.jaE4k(3840, 1600)); assertTrue(Quatro.jaE4k(3996, 2160)); assertTrue(!Quatro.jaE4k(1920, 1080)); assertTrue(!Quatro.jaE4k(2560, 1440)) }
    @Test fun espacoPedidoEhRazoavel() {
        val duasHoras = 7200.0; val bytes = 2_000_000_000L; val t = Quatro.taxa(bytes, duasHoras, true); assertEquals(6_000_000, t)
        assertTrue("filme de 2 GB: ${Quatro.espaco(t, duasHoras)}", Quatro.espaco(t, duasHoras) < 3 * bytes + 1_000_000_000L)
        assertEquals("nunca passa de 16 Mbps", 16_000_000, Quatro.taxa(20_000_000_000L, duasHoras, true)); assertTrue(Quatro.taxa(bytes, 0.0, true) > 0)
    }
    @Test fun previsaoDoTempo() { assertEquals("", Quatro.falta(1, 60_000)); assertEquals("faltam ~9 min", Quatro.falta(10, 60_000)); assertEquals("faltam ~3 h 0 min", Quatro.falta(25, 3_600_000)) }
}
