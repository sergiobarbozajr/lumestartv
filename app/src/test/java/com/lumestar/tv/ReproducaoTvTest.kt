package com.lumestar.tv

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Reprodução do Rádio na TV (29/12): só o cenário e o botão Opções; os blocos aparecem quando a pessoa pede e somem com Voltar. */
class ReproducaoTvTest : ComControle() {
    private val blocos = listOf("Estações", "Favoritas", "Filtro", "Volume mais")
    private fun aparecem(sim: Boolean, quando: String) {
        ate { blocos.all { (it in naTela()) == sim } }; val t = naTela()
        for (b in blocos) if (sim) assertTrue("$quando: faltou $b", b in t) else assertFalse("$quando: $b na tela", b in t)
    }

    @Test fun blocosSoAparecemPelasOpcoes() {
        assumeTrue("rodar com -Pteste", BuildConfig.TESTE)
        abrir("radio", radio = "reproducao") { }
        aparecem(false, "ao entrar")
        tecla(KeyEvent.KEYCODE_DPAD_RIGHT, 300); ate { focoEm() == "opções do rádio" }; assertEquals("opções do rádio", focoEm())
        aparecem(false, "com o foco no botão")
        tecla(KeyEvent.KEYCODE_DPAD_CENTER, 400); aparecem(true, "depois do OK")
        // andar pelos blocos e apertar Voltar: esconde tudo, continua na reprodução e o foco volta para o botão
        tecla(KeyEvent.KEYCODE_DPAD_DOWN, 200); tecla(KeyEvent.KEYCODE_DPAD_DOWN, 200)
        tecla(KeyEvent.KEYCODE_BACK, 500); aparecem(false, "depois do Voltar")
        assertTrue("saiu da reprodução", "Opções do rádio" in naTela()); assertEquals("opções do rádio", focoEm())
        tecla(KeyEvent.KEYCODE_DPAD_CENTER, 400); aparecem(true, "abrindo de novo")
        tecla(KeyEvent.KEYCODE_DPAD_CENTER, 400); aparecem(false, "OK de novo no botão")
        tecla(KeyEvent.KEYCODE_BACK, 700); ate { "Opções do rádio" !in naTela() }; assertFalse("Voltar com tudo escondido sai da reprodução", "Opções do rádio" in naTela())
    }
}
