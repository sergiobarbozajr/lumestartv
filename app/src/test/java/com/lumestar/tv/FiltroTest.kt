package com.lumestar.tv

import android.content.Intent
import android.view.KeyEvent
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLog
import java.time.Duration

/**
 * Filtro de catálogo em Filmes com o controle: abrir, escolher, voltar para "Todos" e apertar Voltar.
 * Os tempos entre as teclas são sorteados, para elas caírem no meio da abertura e do fechamento da lista.
 *
 *   gradle :app:testLiteDebugUnitTest -Pteste --tests '*FiltroTest*' [-Plume.telas=400]
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "w640dp-h320dp-land-mdpi", shadows = [SemTextura::class])
class FiltroTest {
    private var dona: View? = null
    @Suppress("UNCHECKED_CAST")
    private fun janelas(): List<View> {
        val g = Class.forName("android.view.WindowManagerGlobal"); val i = g.getMethod("getInstance").invoke(null)
        return (g.getDeclaredField("mViews").apply { isAccessible = true }.get(i) as List<View>).toList()
    }
    /** O foco de janela segue a janela de cima, como no Android de verdade (o computador não faz isso sozinho). */
    private fun foco() {
        val v = janelas().lastOrNull() ?: return
        if (v === dona || !v.isAttachedToWindow) return
        for ((x, tem) in listOf(dona to false, v to true)) if (x != null && x.isAttachedToWindow) {
            val r = View::class.java.getMethod("getViewRootImpl").invoke(x)
            r.javaClass.getMethod("windowFocusChanged", Boolean::class.java, Boolean::class.java).invoke(r, tem, false)
        }
        dona = v
    }
    private fun espera(ms: Long) { var t = 0L; while (t < ms) { foco(); shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(16)); t += 16; if (t % 320 == 0L) Thread.sleep(4) } }
    private fun tecla(k: Int, depois: Long) {
        val t = android.os.SystemClock.uptimeMillis()
        janelas().last().dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, k, 0)); janelas().last().dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, k, 0)); espera(depois)
    }
    private fun registro() = ShadowLog.getLogsForTag("LumeStar").map { it.msg }
    private fun focoEm() = registro().lastOrNull { it.startsWith("foco:") }?.removePrefix("foco: ") ?: ""

    @Test fun voltarDepoisDoFiltroNaoTiraOAppDaTela() {
        assumeTrue("rodar com -Pteste", BuildConfig.TESTE)
        val r = java.util.Random(7); var aberturas = 0; val vezes = (System.getProperty("lume.telas") ?: "20").toIntOrNull() ?: 20
        ShadowChoreographer.setPaused(true); ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        fun semear() = Catalog.publish((0 until 30).map { n -> Item("f$n", "Filme $n", listOf("Filmes | Animação", "Livres · Aventura", "Netflix | Ação")[n % 3], MOVIE, "http://127.0.0.1:9/$n.mp4", "", 2010, "Sinopse.", "7", "", "t", setOf("filmes"), false, "") })
        repeat(vezes) { vez ->
            val ctl = Robolectric.buildActivity(MainActivity::class.java, Intent(RuntimeEnvironment.getApplication(), MainActivity::class.java).putExtra("sem_abertura", true).putExtra("modo", "tv").putExtra("pagina", "filmes"))
            ctl.create(); androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
            semear(); ctl.start().resume().visible(); dona = null; espera(6700); semear(); espera(2500)
            val v = ctl.get().window.decorView; v.draw(android.graphics.Canvas(android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888))); espera(800)
            ShadowLog.clear(); val passos = ArrayList<String>()
            tecla(KeyEvent.KEYCODE_DPAD_RIGHT, 1300); repeat(3) { if (!focoEm().startsWith("chip ▾")) tecla(KeyEvent.KEYCODE_DPAD_DOWN, 900) }
            val ok = KeyEvent.KEYCODE_DPAD_CENTER; val baixo = KeyEvent.KEYCODE_DPAD_DOWN
            for (k in listOf(ok, baixo, baixo, ok, ok) + List(8) { KeyEvent.KEYCODE_DPAD_UP } + listOf(ok)) { val ms = listOf(0, 16, 32, 48, 80, 160, 300, 700)[r.nextInt(8)].toLong(); passos.add("$k+$ms"); tecla(k, ms) }
            espera(700); aberturas += registro().count { it == "filtro: aberto" }
            tecla(KeyEvent.KEYCODE_BACK, 500)
            assertFalse("vez $vez: o app saiu da tela com $passos", ctl.get().isFinishing)
            ctl.pause().stop().destroy()
        }
        assertTrue("o filtro precisa ter aberto em todas as vezes ($aberturas)", aberturas >= vezes)
        assertEquals("", CrashLog.last)
    }
}
