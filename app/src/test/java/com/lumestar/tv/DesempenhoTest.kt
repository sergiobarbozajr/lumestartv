package com.lumestar.tv

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pedido do Sérgio (28/12): telas do app leves, fluidas já com 30 quadros por segundo; abertura e vídeo com tudo
 * do aparelho, no celular conforme a versão (Lite: vídeo direto; Full: qualidade com a IA de imagem).
 */
class DesempenhoTest {
    private fun m(id: Int, hz: Float, w: Int = 1080) = TaxaTela.Modo(id, w, 2372, hz)
    private val m60 = m(1, 60f); private val m90 = m(2, 90f); private val m120 = m(3, 120f)
    @After fun limpa() { Desempenho.abertura = false; VideoOut.tocando = false }

    @Test fun enfeitePedeNoMaximo30QuadrosEParaNoToqueENaCenaPesada() {
        assertEquals(30, Ritmo.QUADROS)
        assertTrue(Ritmo.anda(10_000, 0, false)); assertFalse("dedo na tela", Ritmo.anda(10_000, 9_900, false))
        assertFalse(Desempenho.pesado)
        Desempenho.abertura = true; assertTrue("na abertura nada disputa com o vídeo", Desempenho.pesado); Desempenho.abertura = false
        VideoOut.tocando = true; assertTrue(Desempenho.pesado)
    }

    @Test fun filmeNoCelularUsaATaxaExata() {
        val t = listOf(m60, m90, m120, m(4, 144f, 720))
        assertEquals("24 quadros: 120 Hz, sem tranco", 3, TaxaTela.paraVideo(t, m60, 24f))
        assertEquals("23,976 também", 3, TaxaTela.paraVideo(t, m60, 23.976f))
        assertEquals("30 quadros: 60 Hz basta e esquenta menos", 1, TaxaTela.paraVideo(t, m120, 30f))
        assertEquals("60 quadros: 60 Hz", 1, TaxaTela.paraVideo(t, m120, 60f))
        assertEquals("25 quadros: nenhuma serve, o sistema escolhe", 0, TaxaTela.paraVideo(t, m60, 25f))
        assertEquals("sem saber os quadros do vídeo", 0, TaxaTela.paraVideo(t, m60, 0f))
    }

    @Test fun iaDeImagemNoCelularSegueAVersao() {
        assertEquals("Lite no celular: vídeo direto", "off", Desempenho.ia("auto", celular = true, completo = false))
        assertEquals("Full no celular: IA ligada", "auto", Desempenho.ia("auto", celular = true, completo = true))
        assertEquals("quem escolheu à mão continua valendo", "1080", Desempenho.ia("1080", celular = true, completo = false))
        assertEquals("TV não muda", "auto", Desempenho.ia("auto", celular = false, completo = false))
    }
}
