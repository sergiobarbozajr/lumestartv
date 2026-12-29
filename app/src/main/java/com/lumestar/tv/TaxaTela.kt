package com.lumestar.tv

import android.app.Activity
import android.os.Build
import android.view.Display

/**
 * Taxa de atualização da tela do celular. Alguns aparelhos (ex.: realme) deixam em 60 Hz o app que não pede mais,
 * e a lista parece vir atrás do dedo. Nas abas o app pede a taxa mais alta da mesma resolução; no vídeo e na
 * reprodução do Rádio, que ficam muito tempo abertos, devolve a escolha ao sistema para poupar bateria.
 */
object TaxaTela {
    class Modo(val id: Int, val w: Int, val h: Int, val hz: Float)

    /** Id do modo a pedir; 0 = deixar com o sistema (a tela só tem uma taxa nesta resolução). */
    fun melhor(modos: List<Modo>, atual: Modo): Int {
        val iguais = modos.filter { it.w == atual.w && it.h == atual.h }
        val alto = iguais.maxByOrNull { it.hz } ?: return 0
        return if (iguais.any { it.hz < alto.hz - 1f }) alto.id else 0
    }

    /**
     * Celular com vídeo: a menor taxa que é múltiplo exato dos quadros do vídeo (24 → 120 Hz, 30 e 60 → 60 Hz).
     * Sem tranco de cadência e sem gastar mais do que o vídeo precisa; 0 = nenhuma serve, o sistema escolhe.
     */
    fun paraVideo(modos: List<Modo>, atual: Modo, fps: Float): Int {
        if (fps <= 0f) return 0
        return modos.filter { m -> val k = m.hz / fps; val n = Math.round(k); m.w == atual.w && m.h == atual.h && m.hz >= 50f && n in 1..6 && kotlin.math.abs(k - n) < .01f }.minByOrNull { it.hz }?.id ?: 0
    }

    private fun de(m: Display.Mode) = Modo(m.modeId, m.physicalWidth, m.physicalHeight, m.refreshRate)

    @Suppress("DEPRECATION")
    fun aplicar(act: Activity, rapida: Boolean) {
        if (Build.VERSION.SDK_INT < 23) return
        try {
            val d = act.windowManager.defaultDisplay; val id = if (rapida) melhor(d.supportedModes.map { de(it) }, de(d.mode)) else 0
            if (act.window.attributes.preferredDisplayModeId != id) act.window.attributes = act.window.attributes.also { it.preferredDisplayModeId = id }
        } catch (e: Throwable) {}
    }

    @Suppress("DEPRECATION")
    fun video(act: Activity, fps: Float) {
        if (Build.VERSION.SDK_INT < 23) return
        try {
            val d = act.windowManager.defaultDisplay; val id = paraVideo(d.supportedModes.map { de(it) }, de(d.mode), fps)
            if (act.window.attributes.preferredDisplayModeId != id) act.window.attributes = act.window.attributes.also { it.preferredDisplayModeId = id }
        } catch (e: Throwable) {}
    }

    /** As taxas que a tela aceita na resolução atual, para o relatório (ex.: "60, 90, 120"). */
    @Suppress("DEPRECATION")
    fun aceitas(act: Activity): String = try {
        if (Build.VERSION.SDK_INT < 23) "" else act.windowManager.defaultDisplay.let { d -> d.supportedModes.filter { it.physicalWidth == d.mode.physicalWidth && it.physicalHeight == d.mode.physicalHeight }.map { Math.round(it.refreshRate) }.distinct().sorted().joinToString(", ") }
    } catch (e: Throwable) { "" }
}
