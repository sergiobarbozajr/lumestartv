package com.lumestar.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A busca livre do Rádio (tela de reprodução): nome de rádio nunca pode virar uma cidade parecida do outro lado do mundo. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BuscaRadioTest {
    private fun r(nome: String) = Estacao(nome, nome, "http://exemplo/$nome", "", "", "", 0.0, 0.0, "", 0, 0)
    private fun busca(q: String, regiao: Radio.Regiao?, noPais: List<String> = emptyList(), noMundo: List<String> = emptyList(), naRegiao: Map<String, List<String>> = emptyMap(), cc: String = "BR"): Triple<List<String>, String, String> {
        var saida: Triple<List<String>, String, String>? = null
        Radio.buscaLivre(q, cc,
            resolver = { _, f -> f(regiao) },
            porNome = { _, pais, f -> val l = if (pais.isBlank()) noMundo else noPais; f(l.map { r(it) }, if (l.isEmpty()) "Nenhuma rádio no ar com esse nome." else "") },
            lista = { rg, f -> f((naRegiao[rg.tipo] ?: emptyList()).map { r(it) }, "") }) { l, t, m -> saida = Triple(l.map { it.nome }, t, m) }
        return saida!!
    }
    private val cirebon = Radio.Regiao("cidade", "Cirebon – Indonésia", "ID", "Java", "Cirebon", 0.1, 0.1, exata = false)
    private val tupiFilipinas = Radio.Regiao("cidade", "Tupi – Filipinas", "PH", "Soccsksargen", "Tupi", 0.1, 0.1, exata = true)
    private val macae = Radio.Regiao("cidade", "Macaé, Rio de Janeiro – Brasil", "BR", "Rio de Janeiro", "Macaé", 0.1, 0.1, exata = true)

    @Test fun `nome de radio ganha de cidade parecida`() = assertEquals(listOf("CBN Rio"), busca("CBN", cirebon, noPais = listOf("CBN Rio"), naRegiao = mapOf("cidade" to listOf("Radio Cirebon"))).first)
    @Test fun `nome de radio ganha de cidade igual de outro pais`() = assertEquals(listOf("Super Tupi"), busca("Tupi", tupiFilipinas, noPais = listOf("Super Tupi")).first)
    @Test fun `sem nada no pais procura no mundo`() = assertEquals(listOf("BBC One"), busca("BBC", cirebon, noMundo = listOf("BBC One")).first)
    @Test fun `cidade sem radio mostra as do estado`() {
        val (l, t, _) = busca("Macaé", macae, naRegiao = mapOf("estado" to listOf("Mix Rio")))
        assertEquals(listOf("Mix Rio"), l); assertTrue(t, t.contains("Macaé") && t.contains("Rio de Janeiro"))
    }
    @Test fun `cidade com radio mostra as da cidade e as que tem o nome`() = assertEquals(listOf("Litoral", "Macaé FM"), busca("Macaé", macae, noPais = listOf("Macaé FM"), naRegiao = mapOf("cidade" to listOf("Litoral"))).first)
    @Test fun `nada em lugar nenhum sempre explica`() { val (l, _, m) = busca("xyzqw", null); assertTrue(l.isEmpty() && m.isNotBlank()) }
}
