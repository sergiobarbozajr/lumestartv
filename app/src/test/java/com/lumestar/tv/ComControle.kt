package com.lumestar.tv

import android.content.Intent
import android.view.KeyEvent
import android.view.View
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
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

/** O app de verdade aberto no computador, na tela do emulador do GitHub (640×320) e mexido pelo controle remoto. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [30], qualifiers = "w640dp-h320dp-land-mdpi", shadows = [SemTextura::class])
abstract class ComControle {
    protected var dona: View? = null
    private var aberta: org.robolectric.android.controller.ActivityController<MainActivity>? = null
    /** Fecha o app mesmo quando o teste falha: a janela que sobra recebe as teclas do teste seguinte. */
    @org.junit.After fun fechar() { aberta?.let { try { it.pause().stop().destroy() } catch (e: Exception) {} }; aberta = null; dona = null }
    @Suppress("UNCHECKED_CAST")
    protected fun janelas(): List<View> {
        val g = Class.forName("android.view.WindowManagerGlobal"); val i = g.getMethod("getInstance").invoke(null)
        return (g.getDeclaredField("mViews").apply { isAccessible = true }.get(i) as List<View>).toList()
    }
    /** O foco de janela segue a janela de cima, como no Android de verdade (o computador não faz isso sozinho). */
    protected fun foco() {
        val v = janelas().lastOrNull() ?: return
        if (v === dona || !v.isAttachedToWindow) return
        for ((x, tem) in listOf(dona to false, v to true)) if (x != null && x.isAttachedToWindow) {
            val r = View::class.java.getMethod("getViewRootImpl").invoke(x)
            r.javaClass.getMethod("windowFocusChanged", Boolean::class.java, Boolean::class.java).invoke(r, tem, false)
        }
        dona = v
    }
/**
     * Anda [ms] no relógio do aparelho simulado, dando também tempo de verdade: os delay() do app contam no relógio do
     * computador. Só avançar o simulado fazia parecer que o app não reagia.
     */
    protected fun espera(ms: Long) { var t = 0L; while (t < ms) { passo(); t += 16 } }
    private var quadros = 0; private val tela by lazy { android.graphics.Canvas(android.graphics.Bitmap.createBitmap(640, 320, android.graphics.Bitmap.Config.ARGB_8888)) }
    private fun passo() {
        foco(); shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(16)); Thread.sleep(3)
        // aqui a tela só é medida quando alguém pinta; sem isto uma aba nova fica sem conteúdo
        if (++quadros % 6 == 0) aberta?.get()?.window?.decorView?.let { if (it.width > 0) it.draw(tela) }
    }
    /** Espera acontecer (até 6 s de verdade); quem chama confere o resultado. */
    protected fun ate(aconteceu: () -> Boolean) { val fim = System.nanoTime() + 6_000_000_000; while (!aconteceu() && System.nanoTime() < fim) passo() }
    protected fun tecla(k: Int, depois: Long) {
        val t = android.os.SystemClock.uptimeMillis()
        janelas().last().dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, k, 0)); janelas().last().dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, k, 0)); espera(depois)
    }
    /** O que está escrito na tela agora (textos e nomes dos botões). */
    protected fun naTela(): List<String> {
        fun raizes(v: View): List<androidx.compose.ui.node.RootForTest> = (if (v is androidx.compose.ui.node.RootForTest) listOf(v) else emptyList()) + ((v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).flatMap { raizes(g.getChildAt(it)) } } ?: emptyList())
        return janelas().flatMap { raizes(it) }.flatMap { r -> r.semanticsOwner.getAllSemanticsNodes(false) }.flatMap { n ->
            (n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.map { it.text } ?: emptyList()) + (n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription) ?: emptyList()) }
    }
    protected fun registro() = ShadowLog.getLogsForTag("LumeStar").map { it.msg }
    protected fun focoEm() = registro().lastOrNull { it.startsWith("foco:") }?.removePrefix("foco: ") ?: ""
    /** Abre o app na aba, espera a abertura do menu terminar e pinta uma vez (a 1ª pintura mede a tela). */
    protected fun abrir(pagina: String, video: String? = null, radio: String? = null, preparar: () -> Unit): org.robolectric.android.controller.ActivityController<MainActivity> {
        fechar(); ShadowLog.clear(); ShadowChoreographer.setPaused(true); ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val ctl = Robolectric.buildActivity(MainActivity::class.java, Intent(RuntimeEnvironment.getApplication(), MainActivity::class.java).putExtra("sem_abertura", true).putExtra("modo", "tv").putExtra("pagina", pagina).putExtra("abrir", video).putExtra("radio", radio))
        aberta = ctl; ctl.create(); androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        preparar(); ctl.start().resume().visible(); dona = null; ate { focoEm() == "menu $pagina" }; espera(600); preparar(); espera(1500)
        espera(300)
        ShadowLog.clear(); return ctl
    }
    /** O estado do app aberto: o app entrega ao controle uma função que o carrega junto. */
    protected fun estado(): AppState { val f = checkNotNull(Controle.semTeclado); return f.javaClass.declaredFields.onEach { it.isAccessible = true }.firstNotNullOf { it.get(f) as? AppState } }
    /** Deixa o teste da assistente andar até entregar o relatório (no máximo [s] segundos do aparelho). */
    protected fun rodarAteOFim(s: Int) { val v = Diagnostico.versao; var t = 0; while (Diagnostico.versao == v && t < s * 1000) { espera(160); t += 160 }; org.junit.Assert.assertTrue("não terminou: ${Diagnostico.estado}", Diagnostico.versao != v) }
    protected fun filmes() = Catalog.publish((0 until 30).map { n -> Item("f$n", "Filme $n", listOf("Filmes | Animação", "Livres · Aventura", "Netflix | Ação")[n % 3], MOVIE, "http://127.0.0.1:9/$n.mp4", "", 2010, "Sinopse.", "7", "", "t", setOf("filmes"), false, "") })
}
