package com.lumestar.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.node.ModifierNodeElement

/** Aba em que o elemento está desenhado (null = fora das abas: menu, diálogos, reprodutor). */
val LocalNaAba = compositionLocalOf<String?> { null }

/**
 * Lugar onde o foco estava em cada aba, para voltar a ele ao sair para o menu e entrar de novo.
 * Só guarda alvos que ainda estão na tela: quando um sai (rolou para longe, trocou de aba), é esquecido,
 * e a entrada segue o caminho normal. Assim nunca se pede foco para algo que não existe (o que travava a TV).
 */
object FocoAba {
    private val lugar = HashMap<String, FocusRequester>()
    // por onde a aba começa enquanto o usuário ainda não escolheu nada nela (botão principal do destaque, 1ª rádio)
    private val comeco = HashMap<String, FocusRequester>()
    // Quantos nós da tela estão presos a cada FocusRequester agora. O DisposableEffect só roda DEPOIS que o
    // Compose já tirou o nó da tela e recalculou o foco; nesse meio-tempo a entrada na aba recebia um alvo
    // solto e fechava o app ("FocusRequester is not initialized", TCL A400M 0.12.3). O nó avisa na hora em que sai.
    private val presos = java.util.IdentityHashMap<FocusRequester, Int>()
    fun guardar(aba: String, r: FocusRequester) { lugar[aba] = r }
    fun comecar(aba: String, r: FocusRequester) { comeco[aba] = r }
    fun esquecer(aba: String, r: FocusRequester) { if (lugar[aba] === r) lugar.remove(aba); if (comeco[aba] === r) comeco.remove(aba) }
    fun alvo(aba: String): FocusRequester? = listOf(lugar[aba], comeco[aba]).firstOrNull { it != null && (presos[it] ?: 0) > 0 }
    internal fun preso(r: FocusRequester) { presos[r] = (presos[r] ?: 0) + 1 }
    internal fun solto(r: FocusRequester) { val n = (presos[r] ?: 0) - 1; if (n > 0) presos[r] = n else presos.remove(r) }
}

/** Marca o FocusRequester como "na tela" enquanto o nó estiver preso (onAttach/onDetach acontecem na hora). */
private class PresencaFoco(val r: FocusRequester) : ModifierNodeElement<PresencaFocoNo>() {
    override fun create() = PresencaFocoNo(r)
    override fun update(node: PresencaFocoNo) {
        if (node.r === r) return
        if (node.isAttached) { FocoAba.solto(node.r); FocoAba.preso(r) }
        node.r = r
    }
    override fun equals(other: Any?) = other is PresencaFoco && other.r === r
    override fun hashCode() = System.identityHashCode(r)
}

private class PresencaFocoNo(var r: FocusRequester) : Modifier.Node() {
    override fun onAttach() { FocoAba.preso(r) }
    override fun onDetach() { FocoAba.solto(r) }
}

/**
 * Modificador para botões, chips e cartões: guarda o lugar na aba e escreve "foco: …" no log (diagnóstico).
 * [comeco]: é por aqui que a aba começa. Sem isso a seta escolhe pelo desenho da tela, e o botão principal fica embaixo do menu aberto.
 */
@Composable
fun lembrarLugar(nome: String?, req: FocusRequester? = null, comeco: Boolean = false): Modifier {
    val aba = LocalNaAba.current
    val r = req ?: remember { FocusRequester() }
    if (aba != null) DisposableEffect(aba, r, comeco) { if (comeco) FocoAba.comecar(aba, r); onDispose { FocoAba.esquecer(aba, r) } }
    return (if (req == null) Modifier.focusRequester(r) else Modifier).then(PresencaFoco(r)).onFocusChanged {
        if (it.isFocused) {
            if (aba != null) FocoAba.guardar(aba, r)
            if (nome != null) android.util.Log.i("LumeStar", "foco: $nome")
        }
    }
}

/** Abas que ganham a faixa de título (nome nascendo do buraco negro). */
fun temTitulo(id: String) = id !in setOf("streaming", "musicas", "radio", "assistente", "config", "modelos")
