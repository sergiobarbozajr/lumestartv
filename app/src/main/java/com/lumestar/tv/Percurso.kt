package com.lumestar.tv

import android.app.Activity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.AndroidUiDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** O que o usuário escolheu testar na conversa com a assistente. */
sealed class Alvo(val nome: String) {
    object Tudo : Alvo("aplicativo completo")
    class Fluidez(val pg: String, nome: String) : Alvo(nome)
    class Reproducao(val tipo: String, nome: String) : Alvo(nome)
}
val ABAS_TESTE = listOf("inicio" to "Início", "aovivo" to "TV ao vivo", "filmes" to "Filmes", "series" to "Séries", "radio" to "Rádio", "config" to "Configurações")
val REPRODUCAO_TESTE = listOf("canal" to "Canal ao vivo", "filme" to "Filme", "serie" to "Série", "radio" to "Rádio")

/** Tempo de cada quadro durante o percurso e onde a tela parou. */
class Medida(val limite: Int) {
    private val quadros = ArrayList<Int>(); private val travadas = ArrayList<Pair<String, Int>>()
    var pior = 0; private set
    var piorOnde = ""; private set
    fun somar(onde: String, l: List<Int>) {
        quadros.addAll(l); val p = l.maxOrNull() ?: return
        if (p > pior) { pior = p; piorOnde = onde }
        if (p > TRAVADA) travadas.add(onde to p)
    }
    val pct get() = if (quadros.isEmpty()) 0.0 else 100.0 * quadros.count { it <= limite } / quadros.size
    val nTravadas get() = travadas.size
    val vazia get() = quadros.isEmpty()
    val ruim get() = !vazia && (pct < 95 || travadas.isNotEmpty())
    fun resumo() = if (quadros.isEmpty()) "nada para rolar nesta aba agora" else "%.1f%% dos quadros no tempo · quadro mais lento %d ms%s · %s".format(pct, pior,
        if (pior > limite && piorOnde.isNotBlank()) " ($piorOnde)" else "", if (travadas.isEmpty()) "nenhuma travada" else "${travadas.size} travada(s)")
    /** Os lugares onde a tela parou, do pior para o menor. */
    fun lugares(n: Int = 6) = travadas.sortedByDescending { it.second }.take(n).map { (o, ms) -> "   travou $o: $ms ms" }
    companion object { const val TRAVADA = 250 }
}

/**
 * Anda pelas abas como o usuário (pedido do Sérgio, 28/12): em Início, Filmes e Séries passa por todos os blocos, indo e
 * voltando para os lados, e depois sobe; em TV ao vivo, os blocos de cima para os lados e os canais para baixo e para cima;
 * em Configurações entra e volta de cada opção, atravessando a lista inteira entre uma e outra.
 */
class Percurso(private val act: Activity, private val m: Medida, private val passo: (String) -> Unit) {
    class Volta(val blocos: Int, val chegouAoFim: Boolean, val entrou: Boolean = true)

    // ---------------- TV: controle remoto ----------------
    /** Aperta a tecla e diz se o foco andou (espera um pouco mais quando o aparelho demora). */
    private suspend fun andou(k: Int, ms: Long): Boolean {
        val a = Sfx.passos; Diagnostico.tecla(act, k, ms); var t = 0
        while (Sfx.passos == a && t < 8) { delay(40); t++ }
        return Sfx.passos != a
    }
    /** Espera acontecer, no máximo [ms]. */
    private suspend fun espera(ms: Long, ok: () -> Boolean): Boolean { var t = 0L; while (!ok() && t < ms) { delay(30); t += 30 }; return ok() }
    private suspend fun medir(onde: String, acao: suspend () -> Unit) = m.somar(onde, Diagnostico.medirQuadros(5000, acao))

    /** Altura (no meio) do que está em foco na tela, em pixels. */
    private fun altura(): Int { val r = android.graphics.Rect(); try { compose()?.getFocusedRect(r) } catch (e: Throwable) {}; return r.centerY() }
    private val desvio = 24 * act.resources.displayMetrics.density

    /** [soBlocosDeCima]: em TV ao vivo só os botões de cima andam para os lados; nos canais é só descer e subir. */
    suspend fun tv(maxBlocos: Int, lados: Int, soBlocosDeCima: Boolean): Volta {
        var entrou = false
        medir("ao entrar na aba") { repeat(3) { if (!entrou) entrou = andou(KeyEvent.KEYCODE_DPAD_RIGHT, 500) } }
        if (!entrou) return Volta(0, false, entrou = false)
        var blocos = 0; var fim = false
        while (!fim && blocos < maxBlocos) {
            blocos++; passo("bloco $blocos")
            if (!soBlocosDeCima || !Fluidez.emCartao) medir("andando para os lados no bloco $blocos") {
                var d = 0; val linha = altura(); var saiu = false
                while (d < lados && !saiu && andou(KeyEvent.KEYCODE_DPAD_RIGHT, 200)) {
                    // no fim da fileira a seta pode saltar para o bloco de cima ou de baixo: volta para este e segue
                    val dy = altura() - linha
                    if (kotlin.math.abs(dy) > desvio) { saiu = true; andou(if (dy < 0) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP, 280) } else d++
                }
                repeat(d) { andou(KeyEvent.KEYCODE_DPAD_LEFT, 200) }
            }
            medir("descendo do bloco $blocos") { fim = !andou(KeyEvent.KEYCODE_DPAD_DOWN, 280) && !andou(KeyEvent.KEYCODE_DPAD_DOWN, 400) }
        }
        passo("voltando ao começo")
        medir("subindo de volta") { var n = 0; while (n < blocos + 4 && andou(KeyEvent.KEYCODE_DPAD_UP, 220)) n++ }
        return Volta(blocos, fim)
    }

    /** Configurações na TV. [opcoes]: ids na ordem da lista. [entrar] = false só desce e sobe (teste completo). */
    suspend fun configTv(opcoes: List<Pair<String, String>>, entrar: Boolean, linha: (String) -> Unit): Boolean {
        medir("ao abrir Configurações") { repeat(3) { if (Fluidez.opcao.isBlank()) andou(KeyEvent.KEYCODE_DPAD_RIGHT, 500) } }
        if (Fluidez.opcao.isBlank()) { linha("⚠ Não consegui entrar na lista de Configurações."); return false }
        /** Desce ou sobe até a opção [i]; falso se o foco prendeu no caminho. */
        suspend fun ate(i: Int): Boolean {
            var preso = 0
            while (true) {
                val a = opcoes.indexOfFirst { it.first == Fluidez.opcao }
                if (a == i) return true
                if (a < 0 || preso >= 3) return false
                Diagnostico.tecla(act, if (a < i) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP, 120)
                // TV lenta: espera o foco mudar até 1,2 s antes de apertar de novo (apertar cedo pulava opções)
                espera(1200) { opcoes.indexOfFirst { it.first == Fluidez.opcao } != a }
                preso = if (opcoes.indexOfFirst { it.first == Fluidez.opcao } == a) preso + 1 else 0
            }
        }
        var certo = true
        suspend fun ir(i: Int, onde: String) { medir(onde) { if (!ate(i)) { certo = false; linha("⚠ O foco prendeu em \"${nomeDe(opcoes, Fluidez.opcao)}\" $onde.") } } }
        ir(0, "ao subir até a primeira opção")
        if (!entrar) { ir(opcoes.lastIndex, "descendo a lista de Configurações"); ir(0, "subindo a lista de Configurações"); return certo }
        for ((i, o) in opcoes.withIndex()) {
            passo("${o.second} (${i + 1} de ${opcoes.size})")
            ir(i, "descendo até \"${o.second}\"")
            medir("ao entrar em \"${o.second}\" e voltar") {
                Diagnostico.tecla(act, KeyEvent.KEYCODE_DPAD_RIGHT, 250)
                if (espera(1200) { Fluidez.opcao.isBlank() }) { // entrou (opção sem nada para escolher continua na lista)
                    delay(300)
                    var n = 0; while (Fluidez.opcao.isBlank() && n < 4) { Diagnostico.tecla(act, KeyEvent.KEYCODE_DPAD_LEFT, 150); espera(800) { Fluidez.opcao.isNotBlank() }; n++ }
                    // a seta ficou presa dentro da opção: anota e volta por conta própria, para testar as que faltam
                    if (Fluidez.opcao.isBlank()) { certo = false; linha("⚠ \"${o.second}\": a seta para a esquerda não volta para a lista."); Fluidez.focarOpcao?.invoke(o.first); espera(800) { Fluidez.opcao.isNotBlank() } }
                    if (Fluidez.opcao != o.first) { certo = false; linha("⚠ Ao voltar de \"${o.second}\" o foco foi para " + (if (Fluidez.opcao.isBlank()) "fora da lista" else "\"${nomeDe(opcoes, Fluidez.opcao)}\"") + ".") }
                }
            }
            if (Fluidez.opcao.isBlank()) { linha("⚠ Parei em \"${o.second}\": não consegui voltar para a lista."); return false }
            // atravessa a lista inteira antes da próxima opção
            ir(opcoes.lastIndex, "descendo a lista depois de \"${o.second}\""); ir(0, "subindo a lista depois de \"${o.second}\"")
            if (Fluidez.opcao.isBlank()) return false
        }
        return certo
    }
    private fun nomeDe(l: List<Pair<String, String>>, id: String) = l.firstOrNull { it.first == id }?.second ?: "?"

    // ---------------- celular: dedo na tela ----------------
    private fun compose(v: View = act.window.decorView): View? = if (v is androidx.compose.ui.platform.AbstractComposeView) v.getChildAt(0) else
        (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { compose(g.getChildAt(it)) } }
    private fun toque(a: Int, t0: Long, t: Long, x: Float, y: Float) { val e = MotionEvent.obtain(t0, t, a, x, y, 0); try { act.dispatchTouchEvent(e) } catch (x: Throwable) {}; e.recycle() }
    /** Há mais conteúdo para rolar neste ponto? (encosta e cancela: não conta como toque) */
    private fun rola(horizontal: Boolean, dir: Int, x: Float, y: Float): Boolean {
        val d = act.window.decorView; val t = android.os.SystemClock.uptimeMillis()
        toque(MotionEvent.ACTION_DOWN, t, t, d.width * x, d.height * y); toque(MotionEvent.ACTION_CANCEL, t, t + 1, d.width * x, d.height * y)
        val v = compose() ?: return false
        return try { if (horizontal) v.canScrollHorizontally(dir) else v.canScrollVertically(dir) } catch (e: Throwable) { false }
    }
    private suspend fun arrastar(x0: Float, y0: Float, x1: Float, y1: Float) {
        val d = act.window.decorView; val w = d.width.toFloat(); val h = d.height.toFloat(); val t0 = android.os.SystemClock.uptimeMillis()
        toque(MotionEvent.ACTION_DOWN, t0, t0, w * x0, h * y0)
        for (i in 1..12) { delay(16); toque(MotionEvent.ACTION_MOVE, t0, t0 + i * 16L, w * (x0 + (x1 - x0) * i / 12f), h * (y0 + (y1 - y0) * i / 12f)) }
        toque(MotionEvent.ACTION_UP, t0, t0 + 13 * 16L, w * x1, h * y1); delay(550)
    }
    private suspend fun lados(y: Float, vezes: Int): Boolean {
        if (!rola(true, 1, .5f, y)) return false
        var n = 0; while (n < vezes && rola(true, 1, .5f, y)) { arrastar(.85f, y, .2f, y); n++ }
        repeat(n + 1) { if (rola(true, -1, .5f, y)) arrastar(.2f, y, .85f, y) }
        return true
    }
    suspend fun celular(maxTelas: Int, vezes: Int): Volta {
        var telas = 1; var fileiras = 0
        // 1ª tela: confere todas as alturas (os botões de cima são finos); depois, só o meio
        for (y in listOf(.12f, .17f, .22f, .27f, .32f, .4f, .5f, .6f, .7f)) medir("andando para os lados no alto da aba") { if (lados(y, vezes)) fileiras++ }
        while (telas <= maxTelas && rola(false, 1, .5f, .6f)) {
            passo("tela $telas"); medir("descendo a tela $telas") { arrastar(.5f, .75f, .5f, .35f) }
            for (y in listOf(.4f, .6f)) medir("andando para os lados na tela $telas") { if (lados(y, vezes)) fileiras++ }
            telas++
        }
        val fim = !rola(false, 1, .5f, .6f)
        passo("voltando ao começo")
        medir("subindo de volta") { var n = 0; while (n < telas + 6 && rola(false, -1, .5f, .4f)) { arrastar(.5f, .3f, .5f, .78f); n++ } }
        return Volta(telas, fim)
    }
    suspend fun configCelular(opcoes: List<Pair<String, String>>, entrar: Boolean): Boolean {
        suspend fun descer(onde: String) = medir(onde) { var n = 0; while (n < 12 && rola(false, 1, .5f, .6f)) { arrastar(.5f, .75f, .5f, .3f); n++ } }
        suspend fun subir(onde: String) = medir(onde) { var n = 0; while (n < 12 && rola(false, -1, .5f, .4f)) { arrastar(.5f, .3f, .5f, .78f); n++ } }
        if (!entrar) { descer("descendo a lista de Configurações"); subir("subindo a lista de Configurações"); return true }
        for ((i, o) in opcoes.withIndex()) {
            passo("${o.second} (${i + 1} de ${opcoes.size})")
            medir("descendo até \"${o.second}\"") { kotlinx.coroutines.withTimeoutOrNull(4000) { withContext(AndroidUiDispatcher.Main) { Diagnostico.mostrarOpcao?.invoke(i) } }; delay(200) }
            val gira = if (o.first == "tema") 1500L else 700L
            medir("ao entrar em \"${o.second}\" e voltar") { Diagnostico.abrirPor?.invoke("cfg:${o.first}"); delay(gira); Diagnostico.voltarUma?.invoke(); delay(gira) }
            descer("descendo a lista depois de \"${o.second}\""); subir("subindo a lista depois de \"${o.second}\"")
        }
        return true
    }
}
