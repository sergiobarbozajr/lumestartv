package com.lumestar.tv

import okhttp3.OkHttpClient
import okhttp3.Protocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Android 10 e 11 fecham o app quando sobra uma conexão HTTP/2 repetida; nos outros nada muda. */
@RunWith(RobolectricTestRunner::class)
class RedeTest {
    private fun protocolos() = OkHttpClient.Builder().semConexaoRepetida().build().protocols
    @Test @Config(sdk = [30]) fun noAndroid11UmaConexaoPorPedido() = assertEquals(listOf(Protocol.HTTP_1_1), protocolos())
    @Test @Config(sdk = [34]) fun nosOutrosContinuaHttp2() = assertTrue(Protocol.HTTP_2 in protocolos())
    @Test @Config(sdk = [30]) fun asCapasUsamOMesmoCuidado() {
        val ctx = RuntimeEnvironment.getApplication(); prepararImagens(ctx)
        val campo = coil.Coil.imageLoader(ctx).javaClass.getDeclaredField("callFactoryLazy").apply { isAccessible = true }
        assertEquals(listOf(Protocol.HTTP_1_1), ((campo.get(coil.Coil.imageLoader(ctx)) as Lazy<*>).value as OkHttpClient).protocols)
    }
}
