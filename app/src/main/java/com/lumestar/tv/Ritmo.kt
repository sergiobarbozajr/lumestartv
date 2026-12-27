package com.lumestar.tv

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf

/**
 * Um relógio só para todo movimento de enfeite (fundo do Cristal, selo AO VIVO, globo, equalizador, deriva dos temas).
 *
 * Antes cada enfeite pedia 60 quadros por segundo para sempre: com o controle parado, a TV refazia e pintava a tela
 * inteira sem descanso, e sobrava pouco para a navegação. Agora todos andam juntos, [POR_SEGUNDO] vezes por segundo, e:
 *  - param enquanto o usuário navega (a TV fica livre para o foco e a rolagem) e continuam de onde pararam;
 *  - param com vídeo tocando por cima;
 *  - no modo leve não andam.
 * O valor deve ser lido só dentro do desenho (Canvas, graphicsLayer), nunca na composição.
 */
object Ritmo {
    const val POR_SEGUNDO = 15
    private const val PASSO = 1000L / POR_SEGUNDO
    /** depois de uma tecla, quanto tempo o enfeite espera */
    private const val DESCANSO = 350L

    private val tempoEstado = mutableFloatStateOf(0f)
    /** Segundos de movimento (só conta o tempo em que os enfeites andaram). */
    val tempo: State<Float> get() = tempoEstado

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var usos = 0
    private var andando = false

    /** Decide se este passo anda; separado para o teste. */
    fun anda(agora: Long, ultimaTecla: Long, video: Boolean) = !video && agora - ultimaTecla >= DESCANSO

    private val passo = object : Runnable {
        override fun run() {
            if (usos <= 0) { andando = false; return }
            if (anda(SystemClock.uptimeMillis(), Thumbs.ultimaTecla, VideoOut.tocando)) tempoEstado.floatValue += PASSO / 1000f
            main.postDelayed(this, PASSO)
        }
    }

    private fun entrar() { usos++; if (!andando && !Perf.lite) { andando = true; main.postDelayed(passo, PASSO) } }
    private fun sair() { usos-- }

    /** Liga o relógio enquanto este pedaço da tela existir (e [ativo]). Devolve o tempo, para ler dentro do desenho. */
    @Composable
    fun usar(ativo: Boolean = true): State<Float> {
        if (ativo) DisposableEffect(Unit) { entrar(); onDispose { sair() } }
        return tempo
    }

    /** Vai e volta de 0 a 1 em [periodo] segundos (ida e volta), suave nas pontas. */
    fun vaiEVem(t: Float, periodo: Float): Float = .5f - .5f * kotlin.math.cos(t / periodo * 6.2831855f)
}
