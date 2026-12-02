package com.lumestar.tv

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** A trilha da abertura em vídeo precisa ter som em cada momento que aparece na tela (0.16.1). */
class AberturaSomTest {
    private val pcm by lazy { Synth.introTrack3D() }
    private fun pico(a: Double, b: Double): Int {
        var p = 0
        for (i in (a * Synth.SR).toInt() until minOf(pcm.size, (b * Synth.SR).toInt())) p = maxOf(p, abs(pcm[i].toInt()))
        return p
    }

    @Test fun duracaoCobreOVideo() = assertTrue(pcm.size >= (Abertura3D.END * Synth.SR).toInt())
    @Test fun buracoNegro() = assertTrue(pico(0.5, 4.0) > 1500)
    @Test fun bigBang() { val p = pico(Abertura3D.BANG, Abertura3D.BANG + 0.6); assertTrue(p > 12000); assertTrue(p > pico(1.0, 3.0)) }
    @Test fun nomeSeFormando() = assertTrue(pico(Abertura3D.NOME, Abertura3D.LUZ_FIM) > 1500)
    @Test fun interferencia() = assertTrue(pico(Abertura3D.INTERF, Abertura3D.APAGA) > 1500)
    @Test fun raioCosmico() = assertTrue(pico(Abertura3D.RAIO + 0.2, Abertura3D.RAIO + Abertura3D.RAIO_LEN) > 1500)
    @Test fun bolhas() = assertTrue(pico(Abertura3D.DESFAZ, Abertura3D.DESFAZ + 1.0) > 800)
    @Test fun terminaQuieto() = assertTrue(pico(Abertura3D.END - 0.05, Abertura3D.END + 0.3) < 2500)
}
