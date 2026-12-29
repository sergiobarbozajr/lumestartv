package com.lumestar.tv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PedeTesteTest {
    @Test fun entendePedidoDeTeste() { for (f in listOf("Testar o aplicativo", "faz um teste de fluidez", "testa os filmes", "quero um diagnóstico", "teste a aba séries")) assertTrue(f, Entender.pedeTeste(f)) }
    @Test fun naoRoubaAsOutrasPerguntas() { for (f in listOf("testa minha internet", "o canal está travando", "está sem som", "quando vence")) assertFalse(f, Entender.pedeTeste(f)) }
}
