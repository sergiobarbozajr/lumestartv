package com.lumestar.tv

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

/** Letra branca sobre o vidro da tela de reprodução do Rádio, com o pedaço mais claro do cenário atrás. */
class ContrasteTest {
    private fun contraste(fundo: Color) = 1.05f / (fundo.luminance() + .05f)
    @Test fun letraBrancaApareceSobreCeuClaro() {
        val ceu = Color(0xFFF2E6C8)
        for (id in listOf("ferias", "salao", "noite")) for ((nivel, minimo) in listOf(0 to 2f, 1 to 3f, 2 to 5f)) {
            val c = contraste(vidroSobre(id, nivel, ceu)); assertTrue("$id nível $nivel: %.1f".format(c), c >= minimo)
        }
        assertTrue("o campo de busca fica mais escuro que o vidro", contraste(buscaSobre(vidroSobre("ferias", 1, ceu))) >= 4.5f)
    }
}
