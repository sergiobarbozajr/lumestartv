package com.lumestar.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** As ondas em pixel art seguem o som: paradas ficam numa linha, com grave sobem, e nunca saem da barra. */
class OndaPixelTest {
    private fun soma(grave: Float, tocando: Boolean = true) = (0 until 60).sumOf { i -> (0 until 20).sumOf { q -> OndaPixelArte.altura(i, 60, q * .07f, grave, tocando, 5) } }
    @Test fun paradaEhUmaLinha() = assertEquals(0, soma(1f, tocando = false))
    @Test fun graveLevantaAOnda() = assertTrue(soma(1f) > soma(0f) * 1.3)
    @Test fun nuncaPassaDaBarra() { for (i in 0 until 60) for (g in listOf(0f, .5f, 1f)) { assertTrue(OndaPixelArte.altura(i, 60, 3f, g, true, 5) in 0..5); for (c in 0..2) assertTrue(OndaPixelArte.crista(c, i, 60, 3f, g, 8) in 1..8) } }
    @Test fun coresDaPrimeiraAUltima() { assertEquals(OndaPixelArte.CORES.first(), OndaPixelArte.cor(0, 60)); assertEquals(OndaPixelArte.CORES.last(), OndaPixelArte.cor(59, 60)) }
}
