package com.lumestar.tv

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** A trilha da abertura (0.16.3) precisa ter som em cada momento que aparece na tela, sem estrondo antes do fim. */
class AberturaSomTest {
    private val pcm by lazy { Synth.introTrack3D() }
    private fun pico(a: Double, b: Double): Int {
        var p = 0
        for (i in (a * Synth.SR).toInt() until minOf(pcm.size, (b * Synth.SR).toInt())) p = maxOf(p, abs(pcm[i].toInt()))
        return p
    }

    @Test fun duracaoCobreOVideo() = assertTrue(pcm.size >= (Abertura3D.END * Synth.SR).toInt())
    @Test fun tempestadeNoBuracoNegro() = assertTrue(pico(0.3, 1.6) > 3000)
    @Test fun claraoSemEstrondo() = assertTrue(pico(Abertura3D.FLASH, Abertura3D.FLASH + 0.6) < pico(Abertura3D.ESTRONDO, Abertura3D.ESTRONDO + 0.5))
    @Test fun fragmentos() = assertTrue(pico(Abertura3D.FRAG + 0.2, Abertura3D.ATRAI) > 1500)
    @Test fun letrasFormadas() = assertTrue(pico(Abertura3D.FORMA, Abertura3D.FORMA + 0.5) > 3000)
    @Test fun descarga() = assertTrue(pico(Abertura3D.DESCARGA + 0.1, Abertura3D.FEIXE - 0.1) > 2000)
    @Test fun estrondoEOMaisForte() { val p = pico(Abertura3D.ESTRONDO, Abertura3D.ESTRONDO + 0.6); assertTrue(p > 15000); assertTrue(p >= pico(0.0, Abertura3D.ESTRONDO)) }
    @Test fun terminaQuieto() = assertTrue(pico(Abertura3D.END + 0.33, Abertura3D.END + 0.4) < 600)
}
