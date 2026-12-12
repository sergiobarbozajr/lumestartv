package com.lumestar.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Servidores de reserva (0.16.4): troca só por falha de rede e guarda o que funcionou como principal. */
class ReservaTest {
    private fun conta() = Account("Teste", "http://principal:80", "u", "p", reservas = listOf("http://reserva1:80", "http://reserva2:80"))

    @Test fun usaAReservaQuandoOPrincipalNaoResponde() {
        val a = conta(); val tentados = ArrayList<String>()
        val r = Xtream.comReserva(a) { tentados.add(a.url); if (a.url.contains("principal")) throw java.net.UnknownHostException("x"); "ok" }
        assertEquals("ok", r)
        assertEquals(listOf("http://principal:80", "http://reserva1:80"), tentados)
        assertEquals("http://reserva1:80", a.url)
        assertEquals(listOf("http://principal:80", "http://reserva2:80"), a.reservas)
    }

    @Test fun senhaErradaNaoTrocaDeServidor() {
        val a = conta(); var n = 0
        try { Xtream.comReserva(a) { n++; throw java.io.IOException("usuário ou senha não aceitos") } } catch (e: java.io.IOException) {}
        assertEquals(1, n); assertEquals("http://principal:80", a.url)
    }

    @Test fun todosFalhandoVoltaAoPrincipal() {
        val a = conta(); var n = 0
        val erro = try { Xtream.comReserva(a) { n++; throw java.net.ConnectException("recusou") }; null } catch (e: Throwable) { e }
        assertEquals(3, n); assertTrue(erro is java.net.ConnectException); assertEquals("http://principal:80", a.url)
    }

    @Test fun erro5xxTambemTrocaDeServidor() {
        val a = conta()
        val r = Xtream.comReserva(a) { if (a.url.contains("principal")) throw java.io.IOException("HTTP 502"); a.url }
        assertEquals("http://reserva1:80", r)
    }
}
