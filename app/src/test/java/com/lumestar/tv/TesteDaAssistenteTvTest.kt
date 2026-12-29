package com.lumestar.tv

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Configurações na TV: entra e volta de cada opção e, entre uma e outra, atravessa a lista até o fim e volta à primeira (pedido do Sérgio, 28/12). */
class TesteDaAssistenteTvTest : ComControle() {
    @Test fun configuracoesNaOrdemPedida() {
        assumeTrue("rodar com -Pteste", BuildConfig.TESTE)
        val a = abrir("config") { filmes() }; val st = estado()
        val ids = cfgList().map { it.first }
        Diagnostico.iniciar(st, a.get(), Alvo.Fluidez("config", "Configurações"))
        rodarAteOFim(900)
        val r = Diagnostico.relatorio
        assertTrue(r, r.contains("${ids.size} opções abertas") && !r.contains("prendeu") && !r.contains("Ao voltar de") && !r.contains("Parei em"))
        // só as paradas: primeira, última e a opção da vez. Tem de ser 1ª, última, 1ª, 2ª, última, 1ª, 3ª, última…
        val foco = registro().filter { it.startsWith("foco: opção ") }.map { it.removePrefix("foco: opção ") }
        var i = 0
        for (o in ids) for (alvo in listOf(o, ids.last(), ids.first())) {
            while (i < foco.size && foco[i] != alvo) i++
            assertTrue("faltou passar por $alvo depois de abrir $o", i < foco.size)
        }
        assertEquals("assistente", st.page)
    }
}

/** Filmes na TV: todos os blocos, para os lados e até o fim; o relatório pergunta antes de enviar. */
class TesteDaAssistenteFilmesTest : ComControle() {
    @Test fun filmesInteiroEPerguntaAntesDeEnviar() {
        assumeTrue("rodar com -Pteste", BuildConfig.TESTE)
        val a = abrir("filmes") { filmes() }; val st = estado()
        Diagnostico.iniciar(st, a.get(), Alvo.Fluidez("filmes", "Filmes")); rodarAteOFim(300)
        val r = Diagnostico.relatorio
        val blocos = Regex("(\\d+) blocos").find(r)?.groupValues?.get(1)?.toInt() ?: 0
        assertTrue(r, blocos >= 3 && r.contains("(até o fim)") && !r.contains("REPRODUÇÃO"))
        ate { focoEm() == "botão Sim, enviar" }; assertEquals("a pergunta do envio tem de receber o foco", "botão Sim, enviar", focoEm())
    }
}

/** A conversa: completo ou aba → fluidez ou reprodução → qual aba. */
class RoteiroDaAssistenteTest : ComControle() {
    @Test fun conversaAteAAba() {
        assumeTrue("rodar com -Pteste", BuildConfig.TESTE)
        abrir("assistente") { filmes() }
        tecla(KeyEvent.KEYCODE_DPAD_RIGHT, 500)
        var n = 0; while (focoEm() != "botão Testar o aplicativo" && n++ < 12) tecla(KeyEvent.KEYCODE_DPAD_DOWN, 200)
        assertEquals("botão Testar o aplicativo", focoEm())
        tecla(KeyEvent.KEYCODE_DPAD_CENTER, 900); assertEquals("botão Aplicativo completo", focoEm())
        tecla(KeyEvent.KEYCODE_DPAD_DOWN, 400); assertEquals("botão Aba específica", focoEm())
        tecla(KeyEvent.KEYCODE_DPAD_CENTER, 900); assertEquals("botão Fluidez", focoEm())
        tecla(KeyEvent.KEYCODE_DPAD_CENTER, 900); assertEquals("botão Início", focoEm())
        val vistos = ArrayList<String>().apply { add(focoEm()) }
        repeat(5) { tecla(KeyEvent.KEYCODE_DPAD_DOWN, 400); vistos.add(focoEm()) }
        assertEquals(ABAS_TESTE.map { "botão ${it.second}" }, vistos)
    }
}
