package com.lumestar.tv

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** A trilha da abertura 2.0 (0.16.4) precisa ter som em cada momento que aparece na tela, com o estrondo final como ápice. */
class AberturaSomTest {
    private val pcm by lazy { Synth.introTrack3D() }
    private fun pico(a: Double, b: Double): Int {
        var p = 0
        for (i in (a * Synth.SR).toInt() until minOf(pcm.size, (b * Synth.SR).toInt())) p = maxOf(p, abs(pcm[i].toInt()))
        return p
    }

    @Test fun duracaoCobreOVideo() = assertTrue(pcm.size >= (Abertura3D.END * Synth.SR).toInt())
    @Test fun tempestadeNoBuracoNegro() = assertTrue(pico(0.3, 2.4) > 3000)
    @Test fun colapsoEClarao() = assertTrue(pico(Abertura3D.COLAPSO + 0.3, Abertura3D.EXPLOSAO) > 2000)
    @Test fun explosaoComRaios() = assertTrue(pico(Abertura3D.EXPLOSAO, Abertura3D.EXPLOSAO + 0.6) > 8000)
    @Test fun raiosAteAsLetras() = assertTrue(pico(Abertura3D.EXPLOSAO + 0.8, Abertura3D.LETRAS) > 1200)
    @Test fun letrasSeFormando() = assertTrue(pico(Abertura3D.LETRAS, Abertura3D.NOME) > 2000)
    @Test fun estrondoFinal() = assertTrue(pico(Abertura3D.ESTRONDO, Abertura3D.ESTRONDO + 0.6) > 15000)
    @Test fun terminaQuieto() = assertTrue(pico(Abertura3D.END + 0.33, Abertura3D.END + 0.4) < 600)
}
