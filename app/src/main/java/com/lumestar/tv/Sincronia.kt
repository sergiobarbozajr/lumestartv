package com.lumestar.tv

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject

/**
 * Sincronização entre aparelhos da mesma conta: ♥ Minha lista, Visto e Continuar assistindo (posição exata).
 * Passa só pelo painel LumeStar (/api/sync, guardado no D1 da conta). Cada mudança tem hora; vence a mais nova.
 * Roda ao abrir o app, a cada 5 min com o app aberto e 20 s depois de uma mudança.
 */
object Sincronia {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var sp: android.content.SharedPreferences
    var ligada by mutableStateOf(true); private set
    /** Hora da última sincronização certa (0 = nunca) e o aviso do último erro. */
    var ultima by mutableStateOf(0L); private set
    var aviso by mutableStateOf(""); private set
    @Volatile private var rodando = false

    private val ciclo = object : Runnable { override fun run() { agora(); main.postDelayed(this, 5 * 60_000L) } }
    private val depoisDeMudar = Runnable { agora() }

    fun init(c: Context) {
        sp = c.getSharedPreferences("lumestar-sync", Context.MODE_PRIVATE)
        ligada = sp.getBoolean("ligada", true); ultima = sp.getLong("ultima", 0)
        main.removeCallbacks(ciclo); main.postDelayed(ciclo, 8_000)
    }

    fun ligar(on: Boolean) { ligada = on; if (::sp.isInitialized) sp.edit().putBoolean("ligada", on).apply(); if (on) agora() }

    /** Chamado pelo [Store] a cada mudança: manda 20 s depois (junta várias mudanças numa só ida). */
    fun mudou() { main.removeCallbacks(depoisDeMudar); main.postDelayed(depoisDeMudar, 20_000) }

    /** Sincroniza agora (em segundo plano). */
    fun agora(fim: (() -> Unit)? = null) {
        if (!ligada || !::sp.isInitialized || !Conta.logado || rodando || BuildConfig.TESTE) { fim?.invoke(); return }
        rodando = true
        val envio = JSONObject(Store.diario.toString())
        Thread {
            try {
                val (cod, j) = Conta.postPainel("/api/sync", JSONObject().put("token", Conta.tokenSessao).put("diario", envio))
                main.post {
                    if (cod in 200..299 && j.optBoolean("ok")) {
                        j.optJSONObject("diario")?.let { Store.aplicarDiario(it) }
                        ultima = System.currentTimeMillis(); aviso = ""; sp.edit().putLong("ultima", ultima).apply()
                    } else aviso = j.optString("erro").ifBlank { "O painel não aceitou ($cod)." }
                    rodando = false; fim?.invoke()
                }
            } catch (e: Throwable) {
                main.post { aviso = "Sem conexão com o painel agora."; rodando = false; fim?.invoke() }
            }
        }.start()
    }

    /** "há 2 min", "agora", "nunca" — para a tela de Configurações. */
    fun quando(): String {
        if (ultima == 0L) return "ainda não sincronizou"
        val m = (System.currentTimeMillis() - ultima) / 60_000
        return when { m < 1 -> "agora"; m < 60 -> "há $m min"; m < 1440 -> "há ${m / 60} h"; else -> "há ${m / 1440} dia(s)" }
    }
}
