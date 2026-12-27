package com.lumestar.tv

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Filtro de catálogo em Filmes com o controle: abrir, escolher, voltar para "Todos" e apertar Voltar.
 * Os tempos entre as teclas são sorteados, para elas caírem no meio da abertura e do fechamento da lista.
 *
 *   gradle :app:testLiteDebugUnitTest -Pteste --tests '*FiltroTest*' [-Plume.telas=400]
 */
class FiltroTest : ComControle() {
    @Test fun voltarDepoisDoFiltroNaoTiraOAppDaTela() {
        assumeTrue("rodar com -Pteste", BuildConfig.TESTE)
        val r = java.util.Random(7); var aberturas = 0; val vezes = (System.getProperty("lume.telas") ?: "20").toIntOrNull() ?: 20
        repeat(vezes) { vez ->
            val ctl = abrir("filmes") { filmes() }; val passos = ArrayList<String>()
            tecla(KeyEvent.KEYCODE_DPAD_RIGHT, 1300); repeat(3) { if (!focoEm().startsWith("chip ▾")) tecla(KeyEvent.KEYCODE_DPAD_DOWN, 900) }
            val ok = KeyEvent.KEYCODE_DPAD_CENTER; val baixo = KeyEvent.KEYCODE_DPAD_DOWN
            for (k in listOf(ok, baixo, baixo, ok, ok) + List(8) { KeyEvent.KEYCODE_DPAD_UP } + listOf(ok)) { val ms = listOf(0, 16, 32, 48, 80, 160, 300, 700)[r.nextInt(8)].toLong(); passos.add("$k+$ms"); tecla(k, ms) }
            espera(700); aberturas += registro().count { it == "filtro: aberto" }
            tecla(KeyEvent.KEYCODE_BACK, 500)
            assertFalse("vez $vez: o app saiu da tela com $passos", ctl.get().isFinishing)
        }
        assertTrue("o filtro precisa ter aberto em todas as vezes ($aberturas)", aberturas >= vezes)
        assertEquals("", CrashLog.last)
    }
}
