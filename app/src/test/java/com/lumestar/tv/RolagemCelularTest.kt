package com.lumestar.tv

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

/**
 * Celular (28/12): a rolagem com o dedo atrasava. Cada capa que chegava do TMDB refazia a página inteira,
 * e o Início refazia as contas do catálogo até por baixo de outra página. Um aviso que não muda nada na tela não pode refazer nada.
 */
abstract class RolagemCelular {
    private fun quadros(n: Int) = repeat(n) { shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(16)) }
    @OptIn(androidx.compose.runtime.ExperimentalComposeApi::class)
    private fun refeitas() = androidx.compose.runtime.Recomposer.runningRecomposers.value.sumOf { it.changeCount }

    protected fun avisoDeCapaNaoRefazATela(pagina: String) {
        ShadowChoreographer.setPaused(true); ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val i = Intent(RuntimeEnvironment.getApplication(), MainActivity::class.java).putExtra("sem_abertura", true).putExtra("modo", "celular").putExtra("pagina", pagina)
        val l = List(300) { Item("f$it", "Filme $it", "Filmes | G${it % 5}", MOVIE, "http://127.0.0.1:9/$it.mp4", "", 2026 - it % 9, "", "", "", "t", setOf("filmes"), false, "mp4") }
        val c = Robolectric.buildActivity(MainActivity::class.java, i).create(); c.start().resume().visible()
        quadros(100); repeat(8) { quadros(8); Thread.sleep(60) }; Catalog.publish(l); repeat(8) { quadros(8); Thread.sleep(60) }
        val antes = refeitas(); repeat(5) { Tmdb.rev++; quadros(4) }
        assertEquals("$pagina: avisos sem novidade refizeram a tela", 0L, refeitas() - antes)
        c.pause().stop().destroy()
    }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-port-xxhdpi", shadows = [SemTextura::class])
class RolagemInicioTest : RolagemCelular() { @Test fun inicio() = avisoDeCapaNaoRefazATela("inicio") }

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-port-xxhdpi", shadows = [SemTextura::class])
class RolagemFilmesTest : RolagemCelular() { @Test fun filmes() = avisoDeCapaNaoRefazATela("filmes") }

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-port-xxhdpi", shadows = [SemTextura::class])
class RolagemConfigTest : RolagemCelular() { @Test fun configuracoes() = avisoDeCapaNaoRefazATela("config") }

/** Celular de 90/120 Hz: o app pede a taxa mais alta da mesma resolução para rolar junto com o dedo. */
class TaxaTelaTest {
    private fun m(id: Int, w: Int, h: Int, hz: Float) = TaxaTela.Modo(id, w, h, hz)
    @Test fun escolheAMaisRapidaSemMudarAResolucao() {
        val sessenta = m(1, 1080, 2372, 60f)
        assertEquals(3, TaxaTela.melhor(listOf(sessenta, m(2, 1080, 2372, 90f), m(3, 1080, 2372, 120f), m(4, 720, 1580, 144f)), sessenta))
        assertEquals("só 60 Hz: não pede nada", 0, TaxaTela.melhor(listOf(sessenta), sessenta))
        assertEquals("já na mais alta: mantém o pedido, senão o sistema baixa", 3, TaxaTela.melhor(listOf(sessenta, m(3, 1080, 2372, 120f)), m(3, 1080, 2372, 120f)))
        assertTrue(TaxaTela.melhor(emptyList(), sessenta) == 0)
    }
}
