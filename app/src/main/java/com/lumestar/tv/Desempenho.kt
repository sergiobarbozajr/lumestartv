package com.lumestar.tv

/**
 * Onde o aparelho gasta força (pedido do Sérgio, 28/12):
 *  - telas do app: leves, fluidas já com 30 quadros por segundo. Enfeites passam pelo [Ritmo] (no máximo 30, parados no toque);
 *  - abertura e vídeo ([pesado]): tudo do aparelho para a imagem; enfeites, prévias escondidas e buscas de fundo esperam;
 *  - no celular, o vídeo segue a versão: a Lite manda o vídeo direto à tela (fluidez), a Full liga a IA de imagem (qualidade).
 */
object Desempenho {
    /** true = celular ou tablet. */
    @Volatile var celular = false
    /** true enquanto o vídeo da abertura está na tela. */
    @Volatile var abertura = false

    val pesado get() = abertura || VideoOut.tocando

    /** Modo da IA de imagem que vale: o Automático, na Lite do celular, é vídeo direto; escolha feita à mão é respeitada. */
    fun ia(escolha: String, celular: Boolean, completo: Boolean) = if (escolha == "auto" && celular && !completo) "off" else escolha
    val iaAgora get() = ia(PP.aiUp, celular, BuildConfig.TIER_FULL)

    /** Opções da IA de imagem: na Lite do celular o Automático é o vídeo direto, então existe também "Sempre ligada". */
    val opcoesIa: Map<String, String> get() = if (celular && !BuildConfig.TIER_FULL)
        linkedMapOf("auto" to "Automático (vídeo direto)", "1080" to "Sempre ligada", "off" to (AI_UP["off"] ?: "Desligada")) else AI_UP
    val opcaoIa get() = opcoesIa.keys.firstOrNull { it == PP.aiUp } ?: "auto"

    fun perfil() = "telas leves (enfeites até ${Ritmo.QUADROS} quadros/s) · vídeo: " + (if (iaAgora == "off") "direto, sem IA" else "com IA de imagem") + " · versão " + if (BuildConfig.TIER_FULL) "Full" else "Lite"
}
