package com.lumestar.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged

/** Aba em que o elemento está desenhado (null = fora das abas: menu, diálogos, reprodutor). */
val LocalNaAba = compositionLocalOf<String?> { null }

/**
 * Lugar onde o foco estava em cada aba, para voltar a ele ao sair para o menu e entrar de novo.
 * Só guarda alvos que ainda estão na tela: quando um sai (rolou para longe, trocou de aba), é esquecido,
 * e a entrada segue o caminho normal. Assim nunca se pede foco para algo que não existe (o que travava a TV).
 */
object FocoAba {
    private val lugar = HashMap<String, FocusRequester>()
    fun guardar(aba: String, r: FocusRequester) { lugar[aba] = r }
    fun esquecer(aba: String, r: FocusRequester) { if (lugar[aba] === r) lugar.remove(aba) }
    fun alvo(aba: String): FocusRequester? = lugar[aba]
}

/** Modificador para botões, chips e cartões: guarda o lugar na aba e escreve "foco: …" no log (diagnóstico). */
@Composable
fun lembrarLugar(nome: String?, req: FocusRequester? = null): Modifier {
    val aba = LocalNaAba.current
    val r = req ?: remember { FocusRequester() }
    if (aba != null) DisposableEffect(aba, r) { onDispose { FocoAba.esquecer(aba, r) } }
    return (if (req == null) Modifier.focusRequester(r) else Modifier).onFocusChanged {
        if (it.isFocused) {
            if (aba != null) FocoAba.guardar(aba, r)
            if (nome != null) android.util.Log.i("LumeStar", "foco: $nome")
        }
    }
}

/** Abas que ganham a faixa de título (nome nascendo do buraco negro). */
fun temTitulo(id: String) = id !in setOf("streaming", "musicas", "radio", "assistente", "config", "modelos")
