package com.lumestar.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/** Assistente (0.16.5): o "entender" do app acha a mesma entrada que o Studio. */
class EntenderTest {
    private fun base() { IaBase.ler(File("src/main/assets/ia_base.json").readText()) }
    private fun id(f: String) = IaBase.entender(f)?.id

    @Test fun saudacaoSemAcento() { base(); assertEquals("saudacao", id("Ola")) }
    @Test fun canalTravandoComOutrasPalavras() { base(); assertEquals("canal_travando", id("meu canal travou")) }
    @Test fun somPorPalavrasEmComum() { base(); assertEquals("sem_som", id("a TV está sem som nenhum")) }
    @Test fun vencimento() { base(); assertEquals("vencimento", id("Quando vence a minha assinatura?")) }
    @Test fun naoEntendeAssuntoDeFora() { base(); assertNull(id("receita de bolo de cenoura")) }
    @Test fun preencheVariaveis() { assertEquals("Oi, Ana!", IaBase.preencher("Oi, {nome}!", mapOf("nome" to "Ana"))) }
}
