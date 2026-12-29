package com.lumestar.tv

import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** O painel do vídeo tem um "Sair" à vista, e o controle chega nele. */
class SairDoVideoTest : ComControle() {
    private fun temVideo(v: View): Boolean = ((v is android.view.SurfaceView || v is android.view.TextureView) && v.width > 300) || v is ViewGroup && (0 until v.childCount).any { temVideo(v.getChildAt(it)) }
    @Test fun oControleChegaNoSairESaiDoVideo() {
        assumeTrue("rodar com -Pteste", BuildConfig.TESTE)
        val a = abrir("filmes", "http://127.0.0.1:9/a.mp4") { filmes() }.get(); assertTrue("o vídeo tem de estar aberto", temVideo(a.window.decorView))
        ate { naTela().none { it == "Sair" } }; tecla(KeyEvent.KEYCODE_DPAD_DOWN, 300) // o painel já sumiu: o botão traz de volta
        repeat(4) { if (!focoEm().startsWith("trilho")) tecla(KeyEvent.KEYCODE_DPAD_LEFT, 300) }; repeat(4) { if ("Sair" !in focoEm()) tecla(KeyEvent.KEYCODE_DPAD_DOWN, 300) }
        assertTrue("foco em: ${registro().filter { it.startsWith("foco") }.takeLast(6)}", "Sair" in focoEm())
        tecla(KeyEvent.KEYCODE_DPAD_CENTER, 1200); assertTrue("o vídeo tem de fechar", !temVideo(a.window.decorView))
    }
}
