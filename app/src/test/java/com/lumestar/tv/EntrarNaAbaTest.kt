package com.lumestar.tv

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Seta para a direita no menu entra no botão principal do destaque, mesmo com ele embaixo do menu aberto. */
class EntrarNaAbaTest : ComControle() {
    private fun noticia() { NewsState.list = listOf(News("Mercado", "Notícia de teste", "Resumo.", "http://127.0.0.1:9/n", "http://127.0.0.1:9/n.jpg")); NewsState.loaded = true }

    private fun entrou(onde: String, quando: String = "") { ate { focoEm() == onde }; assertEquals(quando, onde, focoEm()); espera(300); assertEquals("o foco ficou $quando", onde, focoEm()) }

    /** Num teste só: o Compose guarda o relógio da 1ª abertura e um segundo @Test na mesma execução fica parado. */
    @Test fun setaDoMenuEntraNoConteudo() {
        assumeTrue("rodar com -Pteste", BuildConfig.TESTE)
        destaqueNaoTrocaComOFocoNele(); inicioComNoticiaNoDestaque(); filmesEntraNoAssistir(); radioContinuaNaPrimeira(); setaLogoDepoisDeTrocarDeAbaNaoSePerde()
    }
    private fun inicioComNoticiaNoDestaque() {
        abrir("inicio") { filmes(); noticia() }
        tecla(KeyEvent.KEYCODE_DPAD_RIGHT, 16); entrou("botão ☰ Ler resumo")
    }
    private fun destaqueNaoTrocaComOFocoNele() {
        NewsState.loaded = false; abrir("inicio") { filmes() }
        ate { NewsState.loaded }; NewsState.list = emptyList(); espera(500)   // as de verdade (internet) já chegaram e não atrapalham
        tecla(KeyEvent.KEYCODE_DPAD_RIGHT, 16); entrou("botão ▶ Assistir")
        noticia(); espera(1500); assertEquals("as notícias chegaram", "botão ▶ Assistir", focoEm())
        val fim = System.nanoTime() + 11_000_000_000; ate { focoEm() != "botão ▶ Assistir" }; ate { System.nanoTime() > fim }
        assertEquals("passou a hora de trocar o destaque", "botão ▶ Assistir", focoEm())
        // fora do destaque ele volta a trocar: a notícia, que vem primeiro, aparece
        tecla(KeyEvent.KEYCODE_BACK, 1500); assertEquals("menu inicio", focoEm())
        tecla(KeyEvent.KEYCODE_DPAD_RIGHT, 16); entrou("botão ☰ Ler resumo")
    }
    private fun filmesEntraNoAssistir() {
        abrir("filmes") { filmes() }
        tecla(KeyEvent.KEYCODE_DPAD_RIGHT, 16); entrou("botão ▶ Assistir")
        // o lugar escolhido continua valendo ao ir ao menu e voltar
        tecla(KeyEvent.KEYCODE_DPAD_RIGHT, 16); entrou("botão Mais informações")
        tecla(KeyEvent.KEYCODE_BACK, 600); tecla(KeyEvent.KEYCODE_DPAD_RIGHT, 16); entrou("botão Mais informações")
    }
    private fun radioContinuaNaPrimeira() {
        abrir("radio") { }
        tecla(KeyEvent.KEYCODE_DPAD_RIGHT, 16); entrou("rádio 1")
    }
    private fun setaLogoDepoisDeTrocarDeAbaNaoSePerde() {
        abrir("lancamentos") { filmes() }
        for (pausa in listOf(0L, 16L, 48L, 150L)) {   // antes, a seta entrava na aba anterior ou não fazia nada
            tecla(KeyEvent.KEYCODE_DPAD_DOWN, pausa); tecla(KeyEvent.KEYCODE_DPAD_RIGHT, 16)
            entrou("botão ▶ Assistir", "pausa de $pausa ms")
            tecla(KeyEvent.KEYCODE_BACK, 700); ate { focoEm() == "menu filmes" }; tecla(KeyEvent.KEYCODE_DPAD_UP, 1500)
        }
    }
}
