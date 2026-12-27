package com.lumestar.tv

import android.view.KeyEvent
import com.lumestar.tv.KeyMap.Saida
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Mapeamento do controle remoto: simples (Fire TV Stick), de Android TV, genérico sem código e dois ao mesmo tempo. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ComandosTest {
    private var agendado: Runnable? = null
    private val feitas = ArrayList<Acao>(); private val apertadas = ArrayList<Int>()
    private val FIRE = "fire" to "Amazon Fire TV Remote"; private val TV = "tv" to "TCL Remote"

    @Before fun limpo() {
        KeyMap.pararGuiado(); KeyMap.ensinar(null); KeyMap.ler(""); feitas.clear(); apertadas.clear(); agendado = null
        KeyMap.aoAcionar = { feitas.add(it); true }; KeyMap.aoApertar = { apertadas.add(it) }
    }
    private fun desce(c: Pair<String, String>, k: Int, scan: Int = 0, rep: Int = 0) = KeyMap.chegou(c.first, c.second, k, scan, true, rep, { r, _ -> agendado = r }, { if (agendado === it) agendado = null })
    private fun sobe(c: Pair<String, String>, k: Int, scan: Int = 0) = KeyMap.chegou(c.first, c.second, k, scan, false, 0, { r, _ -> agendado = r }, { if (agendado === it) agendado = null })
    private fun toque(c: Pair<String, String>, k: Int, scan: Int = 0): Saida { desce(c, k, scan); return sobe(c, k, scan) }
    private fun segura(c: Pair<String, String>, k: Int, scan: Int = 0): Saida { desce(c, k, scan); agendado?.run(); desce(c, k, scan, 1); return sobe(c, k, scan) }

    @Test fun semMapearNadaAsTeclasSeguemComoSao() {
        for (k in listOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)) assertTrue(desce(FIRE, k) === Saida.Segue)
    }
    @Test fun botoesColoridosEGuiaJaVemLigados() {
        toque(TV, KeyEvent.KEYCODE_PROG_GREEN); toque(TV, KeyEvent.KEYCODE_GUIDE); toque(TV, KeyEvent.KEYCODE_PROG_BLUE)
        assertEquals(listOf(Acao.PESQUISA, Acao.AOVIVO, Acao.RADIO), feitas)
    }
    @Test fun controleSimplesGanhaToqueLongo() {
        KeyMap.ensinar(Acao.VOZ); segura(FIRE, KeyEvent.KEYCODE_MENU)
        assertNull(KeyMap.capturando); assertEquals("segurar Menu ☰", KeyMap.teclasDe(Acao.VOZ, "fire"))
        segura(FIRE, KeyEvent.KEYCODE_MENU); assertEquals(listOf(Acao.VOZ), feitas)
        // o toque curto do mesmo botão continua sendo Menu
        val s = toque(FIRE, KeyEvent.KEYCODE_MENU); assertEquals(KeyEvent.KEYCODE_MENU, (s as Saida.Curto).tecla); assertEquals(1, feitas.size)
    }
    @Test fun cadaControleTemOSeuPerfil() {
        KeyMap.ensinar(Acao.CANAL_MAIS); toque(TV, KeyEvent.KEYCODE_MENU)
        assertEquals(KeyEvent.KEYCODE_CHANNEL_UP, (desce(TV, KeyEvent.KEYCODE_MENU) as Saida.Vira).tecla)
        assertTrue(desce(FIRE, KeyEvent.KEYCODE_MENU) === Saida.Segue)
    }
    @Test fun controleGenericoSemCodigoDoAndroid() {
        KeyMap.ensinar(Acao.OK); toque(TV, KeyEvent.KEYCODE_UNKNOWN, scan = 240)
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, (desce(TV, KeyEvent.KEYCODE_UNKNOWN, scan = 240) as Saida.Vira).tecla)
        assertTrue(desce(TV, KeyEvent.KEYCODE_UNKNOWN, scan = 241) === Saida.Segue)
    }
    @Test fun ninguemPerdeAsSetasOOkNemOVoltar() {
        for (k in KeyMap.SEGURAS - KeyEvent.KEYCODE_BACK) { KeyMap.ensinar(Acao.RADIO); toque(TV, k); assertEquals("ainda espera outra tecla", Acao.RADIO, KeyMap.capturando); assertTrue(KeyMap.perfis.isEmpty()) }
        toque(TV, KeyEvent.KEYCODE_BACK); assertNull("Voltar cancela", KeyMap.capturando)
        KeyMap.ensinar(Acao.RADIO); segura(TV, KeyEvent.KEYCODE_DPAD_RIGHT); assertTrue("segurar seta continua andando", KeyMap.perfis.isEmpty())
    }
    @Test fun guardaELeDeVolta() {
        KeyMap.ensinar(Acao.RADIO); toque(TV, KeyEvent.KEYCODE_F5); KeyMap.ensinar(Acao.VOZ); segura(FIRE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        val t = KeyMap.texto(); KeyMap.ler(""); assertTrue(KeyMap.perfis.isEmpty()); KeyMap.ler(t)
        assertEquals(Acao.RADIO, KeyMap.acao("tv", "k${KeyEvent.KEYCODE_F5}")); assertEquals(Acao.VOZ, KeyMap.acao("fire", "k${KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE}", longo = true))
        KeyMap.ler("{estragado"); assertTrue(KeyMap.perfis.isEmpty())
    }
    @Test fun aproveitaOMapaDaVersaoAntiga() {
        KeyMap.ler("", "183=23,184=90"); assertEquals(Acao.OK, KeyMap.acao("qualquer", "k183")); assertEquals(Acao.AVANCAR, KeyMap.acao("outro", "k184"))
    }
    @Test fun assistentePercorreTudoEPulaBotaoQueNaoExiste() {
        KeyMap.comecarGuiado()
        for ((i, a) in KeyMap.PASSOS.withIndex()) { assertEquals(a, KeyMap.capturando); assertEquals(i, KeyMap.passo)
            if (a.tecla in KeyMap.SEGURAS) toque(FIRE, a.tecla) else if (a == Acao.PESQUISA) segura(FIRE, KeyEvent.KEYCODE_MENU) else KeyMap.seguir() }
        assertEquals(-1, KeyMap.passo); assertNull(KeyMap.capturando); assertEquals(Acao.PESQUISA, KeyMap.acao("fire", "k${KeyEvent.KEYCODE_MENU}", longo = true))
    }
    @Test fun segurarVoltarFechaOAssistente() { KeyMap.comecarGuiado(); segura(FIRE, KeyEvent.KEYCODE_BACK); assertEquals(-1, KeyMap.passo); assertTrue(KeyMap.perfis.isEmpty()) }

    @Test fun arteDePixelInteira() {
        for (e in Espera.values()) { val q = (0 until 4).map { PixelArte.pontos(e, it).toList() }
            assertTrue(q.all { it.size == 256 && it.any { c -> c != 0 } }); assertEquals("quadros diferentes", 4, q.toSet().size) }
    }
    @Test fun enfeiteParaEnquantoNavega() { assertTrue(Ritmo.anda(1000, 100, false)); assertTrue(!Ritmo.anda(1000, 900, false)); assertTrue(!Ritmo.anda(1000, 100, true)) }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test fun ordemDasRadiosRapidaEIgualAAntiga() {
        fun e(i: Int, n: String, uf: String) = Estacao("$i", n, "http://x/$i", "", "", uf, Double.NaN, Double.NaN, "", 0, 0)
        val r = java.util.Random(3); val l = List(3000) { e(it, listOf("Rádio É ${it % 97}", "FM ${88 + it % 19}.${it % 10}", "AM ${600 + it % 900}", "𝟙𝟘𝟞 FM", "Zé")[r.nextInt(5)], listOf("SP", "RJ", "", "ÁC")[it % 4]) }
        val o = Radio.ordenar(l)
        // mesma regra de antes: com frequência primeiro (numérica), depois alfabética sem acento
        for (i in 1 until o.size) { val a = o[i - 1]; val b = o[i]; val fa = Radio.frequencia(a.nome); val fb = Radio.frequencia(b.nome)
            assertTrue(!(fa == null && fb != null)); if (fa != null && fb != null) assertTrue(fa <= fb); if (fa == null && fb == null) assertTrue(Radio.chave(a.nome) <= Radio.chave(b.nome)) }
        val t = System.nanoTime(); repeat(5) { Radio.ordenarPor(l, { it.estado }, "") }; val ms = (System.nanoTime() - t) / 5e6
        println("ordenar 3000 rádios por estado: %.1f ms".format(ms)); assertTrue("demorou $ms ms", ms < 400)
    }
}
