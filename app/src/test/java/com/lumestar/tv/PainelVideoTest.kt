package com.lumestar.tv

import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** Painel do vídeo (pedido de 29/12): some sozinho e volta com qualquer botão, com todas as ferramentas que já existiam. */
abstract class PainelDoVideo : ComControle() {
    protected val ferramentas = listOf("Imagem", "Tela", "Som", "Legendas", "Áudio", "Sincronia", "Favoritar", "Sair", "Voltar 10 segundos", "Avançar 10 segundos", "Volume menos", "Volume mais", "Linha do tempo")
    protected fun aparecem(sim: Boolean, quando: String, l: List<String> = ferramentas) {
        ate { l.all { f -> naTela().any { it.contains(f, true) } == sim } }; val t = naTela()
        for (f in l) assertEquals("$quando: $f na tela? $t", sim, t.any { it.contains(f, true) })
    }
}

class PainelVideoTvTest : PainelDoVideo() {
    @Test fun someSozinhoEVoltaComQualquerBotao() {
        assumeTrue("rodar com -Pteste", BuildConfig.TESTE)
        abrir("filmes", "http://127.0.0.1:9/a.mp4") { filmes() }
        for ((nome, k) in listOf("baixo" to KeyEvent.KEYCODE_DPAD_DOWN, "OK" to KeyEvent.KEYCODE_DPAD_CENTER, "direita" to KeyEvent.KEYCODE_DPAD_RIGHT, "um número" to KeyEvent.KEYCODE_5)) {
            espera(6000); aparecem(false, "parado antes de $nome")
            tecla(k, 300); aparecem(true, "depois de $nome")
        }
    }
}

class PainelVideoBarraTvTest : PainelDoVideo() {
    /** ◀ ▶ na barra só escolhem o ponto; o vídeo vai para lá ao parar de apertar (ou no OK), e Voltar desiste. */
    @Test fun escolheOMomentoPelaBarra() {
        assumeTrue("rodar com -Pteste", BuildConfig.TESTE)
        abrir("filmes", "http://127.0.0.1:9/a.mp4") { filmes() }
        espera(6000); aparecem(false, "parado")
        repeat(3) { tecla(KeyEvent.KEYCODE_DPAD_RIGHT, 100) }
        assertEquals("linha do tempo", focoEm())
        assertTrue("o ponto escolhido tem de aparecer: ${naTela()}", naTela().any { it == "0:30" })
        assertFalse("ainda está escolhendo", registro().any { it.startsWith("barra: foi para") })
        ate { registro().any { it == "barra: foi para 0:30" } }; assertTrue("${registro().takeLast(5)}", registro().any { it == "barra: foi para 0:30" })
        tecla(KeyEvent.KEYCODE_DPAD_LEFT, 100); tecla(KeyEvent.KEYCODE_BACK, 1200)
        assertEquals("Voltar desiste da escolha", 1, registro().count { it.startsWith("barra: foi para") })
        aparecem(true, "Voltar só desistiu da escolha")
    }
}

/** Celular deitado: some sozinho e volta tocando na tela; outro toque esconde. */
@Config(qualifiers = "w891dp-h411dp-land-mdpi")
class PainelVideoCelularTest : PainelDoVideo() {
    private fun toca(x: Float, y: Float) { val t = SystemClock.uptimeMillis(); val v = janelas().last()
        for (a in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) { val e = MotionEvent.obtain(t, SystemClock.uptimeMillis(), a, x, y, 0); v.dispatchTouchEvent(e); e.recycle(); espera(32) } }
    @Test fun tocarNaTelaTrazDeVolta() {
        assumeTrue("rodar com -Pteste", BuildConfig.TESTE)
        org.robolectric.shadows.ShadowChoreographer.setPaused(true); org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val i = android.content.Intent(org.robolectric.RuntimeEnvironment.getApplication(), MainActivity::class.java).putExtra("sem_abertura", true).putExtra("modo", "celular").putExtra("abrir", "http://127.0.0.1:9/a.mp4")
        val c = Robolectric.buildActivity(MainActivity::class.java, i).create(); c.start().resume().visible()
        try {
            aparecem(true, "ao abrir"); aparecem(false, "sozinho")
            toca(560f, 160f); aparecem(true, "tocou na tela"); toca(560f, 160f); aparecem(false, "tocou de novo")
        } finally { c.pause().stop().destroy() }
    }
}

class PainelVideoSerieTest : PainelDoVideo() {
    @Test fun episodiosAbremPeloPainelEOBlocoTambemSome() {
        assumeTrue("rodar com -Pteste", BuildConfig.TESTE)
        val serie = Item("s1", "Estação Norte", "Séries | Drama", SERIES, "", "", 2026, "", "", "", "t", setOf("series"), false, "")
        abrir("filmes", "http://127.0.0.1:9/a.mp4") { filmes() }
        Catalog.publish(Catalog.items + serie); Catalog.episodes["s1"] = (1..12).map { Episode("s1:e$it", 1, it, "Capítulo $it", "http://127.0.0.1:9/e$it.mp4", "") }
        val st = estado(); st.play(PlayReq("s1:e3", "Estação Norte · T1 E3", "http://127.0.0.1:9/e3.mp4", false, 0L, "Séries | Drama"))
        aparecem(true, "série aberta", ferramentas + "Episódios" + "Próximo episódio")
        // da fileira de baixo para o trilho, até Episódios
        repeat(6) { if (!focoEm().startsWith("trilho")) tecla(KeyEvent.KEYCODE_DPAD_LEFT, 150) }
        repeat(10) { if (focoEm() != "trilho Episódios") tecla(KeyEvent.KEYCODE_DPAD_UP, 150) }
        assertEquals("trilho Episódios", focoEm()); tecla(KeyEvent.KEYCODE_DPAD_CENTER, 400)
        ate { focoEm() == "episódio 3" }; assertEquals("o foco começa no que está tocando", "episódio 3", focoEm())
        espera(9500); aparecem(false, "bloco aberto e parado", ferramentas + "Capítulo 4")
        tecla(KeyEvent.KEYCODE_DPAD_UP, 300); aparecem(true, "voltou com o bloco", ferramentas + "Capítulo 4")
        tecla(KeyEvent.KEYCODE_BACK, 300); aparecem(false, "Voltar fecha o bloco", listOf("Capítulo 4")); aparecem(true, "e deixa o resto")
        assertEquals("trilho Episódios", focoEm()); tecla(KeyEvent.KEYCODE_DPAD_CENTER, 400); ate { focoEm() == "episódio 3" }
        tecla(KeyEvent.KEYCODE_DPAD_DOWN, 200); tecla(KeyEvent.KEYCODE_DPAD_CENTER, 600)
        assertEquals("s1:e4", st.player?.id)
    }
}

class PassoDaBarraTest {
    @Test fun seguraOBotaoEAndaMaisRapido() {
        val filme = 2 * 3600_000L
        assertEquals(10_000L, passoDaBarra(0, filme)); assertTrue(passoDaBarra(20, filme) > passoDaBarra(0, filme)); assertTrue(passoDaBarra(100, filme) > passoDaBarra(20, filme))
        assertEquals("vídeo curto nunca pula grande", 10_000L, passoDaBarra(100, 60_000L)); assertEquals("sem duração conhecida", 10_000L, passoDaBarra(100, 0L))
        var t = 0L; var n = 0; while (t < filme) t += passoDaBarra(n++, filme)
        assertTrue("2 h em $n repetições", n in 60..260) // cerca de 20 por segundo
    }
    @Test fun oPontoTocadoVira0MomentoDoFilme() {
        assertEquals(3600_000L, tempoNoPonto(500f, 1000f, 7200_000L)); assertEquals(0L, tempoNoPonto(-40f, 1000f, 7200_000L))
        assertEquals("no fim, para um pouco antes para não fechar o vídeo", 7199_000L, tempoNoPonto(2000f, 1000f, 7200_000L)); assertEquals(0L, tempoNoPonto(5f, 0f, 7200_000L))
    }
}

/** Celular: tocar ou arrastar na linha do tempo escolhe o momento; só ao soltar o vídeo vai para lá. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w891dp-h411dp-land-mdpi")
class BarraComODedoTest {
    @Test fun arrastaESolta() {
        val mirou = ArrayList<Long>(); val foi = ArrayList<Long>()
        val c = Robolectric.buildActivity(ComponentActivity::class.java).create()
        c.get().setContent { LinhaDoTempo(0L, 1_000_000L, -1L, false, Modifier.width(800.dp), toque = true, mirar = { mirou.add(it) }, soltar = { foi.add(it) }) }
        c.start().resume().visible(); val v = c.get().window.decorView
        fun anda() = repeat(4) { shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(16)) }
        anda(); val t0 = SystemClock.uptimeMillis()
        fun dedo(a: Int, x: Float) { val e = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), a, x, 15f, 0); v.dispatchTouchEvent(e); e.recycle(); anda() }
        dedo(MotionEvent.ACTION_DOWN, 200f); dedo(MotionEvent.ACTION_MOVE, 400f); dedo(MotionEvent.ACTION_MOVE, 600f)
        assertTrue("ainda com o dedo na tela: $foi", foi.isEmpty()); assertTrue("$mirou", mirou.size >= 3)
        dedo(MotionEvent.ACTION_UP, 600f); assertEquals(1, foi.size); assertTrue("$foi", foi[0] in 730_000L..770_000L)
        c.pause().stop().destroy()
    }
}
