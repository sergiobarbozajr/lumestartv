package com.lumestar.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Matriz de endereços do YouTube → yout-ube (roteiro da 0.13.2). */
class LinkRewriterTest {
    private fun r(u: String) = LinkRewriter.reescrever(u)

    @Test fun watch() = assertEquals("https://www.yout-ube.com/watch?v=a12345", r("https://www.youtube.com/watch?v=a12345").reescrito)
    @Test fun celularComTempo() = assertEquals("https://www.yout-ube.com/watch?v=abc123&t=90s", r("https://m.youtube.com/watch?v=abc123&t=90s").reescrito)
    @Test fun semWww() = assertEquals("https://www.yout-ube.com/watch?v=abc123&list=PL1&index=2", r("http://youtube.com/watch?v=abc123&list=PL1&index=2").reescrito)
    @Test fun curto() = assertEquals("https://www.yout-ube.com/watch?v=abc123&si=x", r("https://youtu.be/abc123?si=x").reescrito)
    @Test fun shorts() = assertEquals("https://www.yout-ube.com/shorts/abc123", r("https://www.youtube.com/shorts/abc123").reescrito)
    @Test fun playlist() = assertEquals("https://www.yout-ube.com/playlist?list=PL1", r("https://www.youtube.com/playlist?list=PL1").reescrito)
    @Test fun fragmento() = assertEquals("https://www.yout-ube.com/watch?v=abc123#t=10", r("https://www.youtube.com/watch?v=abc123#t=10").reescrito)
    @Test fun idempotente() { val uma = r("https://www.youtube.com/watch?v=abc123").reescrito; val duas = r(uma); assertFalse(duas.aplicado); assertEquals(uma, duas.reescrito) }
    @Test fun jaYoutUbe() = assertFalse(r("https://yout-ube.com/watch?v=abc123").aplicado)
    @Test fun music() = assertFalse(r("https://music.youtube.com/watch?v=abc123").aplicado)
    @Test fun nocookie() = assertFalse(r("https://www.youtube-nocookie.com/embed/abc123").aplicado)
    @Test fun feed() = assertFalse(r("https://www.youtube.com/feed/subscriptions").aplicado)
    @Test fun inicio() = assertFalse(r("https://m.youtube.com/").aplicado)
    @Test fun busca() = assertFalse(r("https://www.youtube.com/results?search_query=trailer").aplicado)
    @Test fun watchSemVideo() = assertFalse(r("https://www.youtube.com/watch?list=PL1").aplicado)
    @Test fun lixo() = assertFalse(r("não é endereço").aplicado)
    @Test fun aplicado() = assertTrue(r("https://www.youtube.com/watch?v=abc123").aplicado)
}
