package com.lumestar.tv

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset

/**
 * Vigia de fluidez (regra de aprendizagem): o cartão em foco não pode se mexer na tela sem o usuário apertar nada.
 * Quando mexe (fileira refeita, bloco que aparece e empurra, animação que vai e volta), fica registrado no log
 * como "fluidez: …". O teste automático navega por Início, Filmes e Séries e falha se houver tremor.
 * Também conta quantas vezes o foco pula sozinho depois de uma tecla.
 */
object Fluidez {
    /** Posição do cartão em foco, para o fundo vivo do tema Cristal acompanhar. */
    var foco by androidx.compose.runtime.mutableStateOf<Offset?>(null)
    private var pos: Offset? = null
    private var desde = 0L
    @Volatile var tremores = 0; private set
    @Volatile var app: android.content.Context? = null

    /** Novo cartão em foco: começa a vigiar do zero. */
    fun novoFoco() { pos = null; passoDoCartao = Sfx.passos + 1 }
    private var passoDoCartao = -1
    /** O foco está num cartão (capa ou canal), e não num botão? */
    val emCartao get() = passoDoCartao == Sfx.passos
    /** Opção de Configurações em foco na lista ("" = fora da lista). */
    @Volatile var opcao = ""
    /** Configurações na TV registra aqui como devolver o foco à opção aberta (o teste usa se a seta não voltar). */
    var focarOpcao: ((String) -> Unit)? = null

    /** Posição (na tela) do cartão em foco, a cada vez que ele é posicionado. */
    fun posicao(p: Offset, pagina: String) {
        if (C.cristal) foco = p
        val agora = android.os.SystemClock.uptimeMillis()
        val antes = pos
        pos = p
        if (antes == null) { desde = agora; return }
        val dx = p.x - antes.x; val dy = p.y - antes.y
        if (kotlin.math.abs(dx) < 3f && kotlin.math.abs(dy) < 3f) return
        // logo depois de uma tecla (ou de ganhar o foco) a tela ainda está rolando até o cartão: isso é esperado
        if (agora - Thumbs.ultimaTecla < 900 || agora - desde < 900) return
        tremores++
        android.util.Log.w("LumeStar", "fluidez: cartão em foco mexeu sem tecla (${dx.toInt()}, ${dy.toInt()}) em $pagina")
        // aparelho real (TV do Sérgio): manda o tremor para análise, no máximo 3 por abertura
        if (tremores <= 3) try { Reporter.evento(app ?: return, "fluidez", "cartão em foco mexeu sem tecla (${dx.toInt()}, ${dy.toInt()}) em $pagina · ${android.os.Build.MODEL}", null) } catch (e: Throwable) {}
    }
}
