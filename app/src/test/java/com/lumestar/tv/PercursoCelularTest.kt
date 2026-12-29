package com.lumestar.tv

import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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
import java.time.Duration

/** O mesmo teste no celular, com o dedo: Filmes desce até o fim e volta; Configurações abre e fecha todas as opções. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-port-mdpi", shadows = [SemTextura::class])
class PercursoCelularTest {
    @Test fun celularComODedo() {
        assumeTrue("rodar com -Pteste", BuildConfig.TESTE)
        ShadowChoreographer.setPaused(true); ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val c = Robolectric.buildActivity(MainActivity::class.java, Intent(RuntimeEnvironment.getApplication(), MainActivity::class.java).putExtra("sem_abertura", true).putExtra("modo", "celular"))
        c.create().start().resume().visible(); val a = c.get()
        val tela = android.graphics.Canvas(android.graphics.Bitmap.createBitmap(411, 891, android.graphics.Bitmap.Config.ARGB_8888)); var q = 0
        fun ate(s: Int, ok: () -> Boolean) { var t = 0; while (!ok() && t < s * 1000) { shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(16)); Thread.sleep(2); t += 16; if (++q % 6 == 0) a.window.decorView.draw(tela) } }
        fun filmes() = Catalog.publish((0 until 60).map { n -> Item("f$n", "Filme $n", "Filmes | Ação", MOVIE, "http://127.0.0.1:9/$n.mp4", "", 2010, "Sinopse.", "7", "", "t", setOf("filmes"), false, "") })
        ate(3) { false }; filmes(); val abertas = ArrayList<String>(); val abrir = Diagnostico.abrirPor
        Diagnostico.abrirPor = { p -> abertas.add(p); abrir?.invoke(p) }
        Diagnostico.irPara?.invoke("filmes"); ate(3) { false }
        val m = Medida(34); var volta: Percurso.Volta? = null; var fim = false
        CoroutineScope(Dispatchers.Main).launch {
            volta = Percurso(a, m) {}.celular(25, 2)
            Diagnostico.irPara?.invoke("config"); kotlinx.coroutines.delay(1500)
            Percurso(a, m) {}.configCelular(cfgList(), true); fim = true
        }
        ate(600) { fim }
        val v = checkNotNull(volta); assertTrue("Filmes: ${v.blocos} telas, fim=${v.chegouAoFim}", v.blocos >= 3 && v.chegouAoFim)
        assertTrue("terminou", fim); assertTrue("$abertas", abertas == cfgList().map { "cfg:${it.first}" })
        c.pause().stop().destroy()
    }
}
