package com.lumestar.tv

import android.view.MotionEvent
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Rolar com o dedo tem de parar os enfeites e as prévias escondidas, como a tecla do controle já fazia. */
class ToqueTest : ComControle() {
    @Test fun tocarContaComoNavegar() {
        assumeTrue("rodar com -Pteste", BuildConfig.TESTE)
        val a = abrir("filmes") { filmes() }.get(); Thumbs.ultimaTecla = 0; val t = android.os.SystemClock.uptimeMillis()
        fun toque(acao: Int, y: Float) { val m = MotionEvent.obtain(t, android.os.SystemClock.uptimeMillis(), acao, 200f, y, 0); a.dispatchTouchEvent(m); m.recycle() }
        toque(MotionEvent.ACTION_DOWN, 200f); toque(MotionEvent.ACTION_MOVE, 150f); val agora = android.os.SystemClock.uptimeMillis()
        assertTrue("o fundo tem de parar durante a rolagem", !Ritmo.anda(agora, Thumbs.ultimaTecla, false))
        toque(MotionEvent.ACTION_UP, 100f); assertTrue("e enquanto a lista ainda desliza", !Ritmo.anda(agora + 1000, Thumbs.ultimaTecla, false)); assertTrue("depois volta", Ritmo.anda(agora + 2500, Thumbs.ultimaTecla, false))
    }
}
