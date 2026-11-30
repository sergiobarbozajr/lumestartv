package com.lumestar.tv

import android.content.Context

/**
 * Fase 1 — contrato do Stream (YouTube dentro do app). A navegação chama só [Stream.abrir]; quem responde é o
 * [StreamEntryPoint] do nível compilado (src/lite ou src/full → função streamEntryPoint()). O lite nunca enxerga
 * nada do full: o full pode usar o código daqui, o contrário não existe.
 */
enum class Motor { EMBED, EXTERNO }

interface StreamEntryPoint {
    val nome: String
    /** Qual motor este aparelho aguenta, pela capacidade (nunca pelo modelo do aparelho). */
    fun motor(c: Context): Motor
    /** true = abriu na tela própria; false = quem chamou segue para o app do YouTube/navegador (como sempre foi). */
    fun abrir(c: Context, url: String): Boolean
}

/** Básico (lite, e por enquanto também o full): tela própria pelo WebView com a troca para o yout-ube.
 *  WebView antigo demais (< 80) não toca o embed direito → vai para o app do YouTube, sem gambiarra. */
open class StreamBasico : StreamEntryPoint {
    override val nome = "básico"
    override fun motor(c: Context) = if (Gate.embed) Motor.EMBED else Motor.EXTERNO
    override fun abrir(c: Context, url: String) = motor(c) == Motor.EMBED && YoutubeTela.abrir(c, url)
}

object Stream {
    val ponto: StreamEntryPoint by lazy { streamEntryPoint() }
    fun abrir(c: Context, url: String) = ponto.abrir(c, url)
}

/**
 * Gate de capacidade + flags remotas. Nenhuma tela pergunta "que aparelho é"; pergunta "esta capacidade existe".
 * As capacidades vêm de [Capacidades]; as flags vêm do painel (recursos da conta) e ficam guardadas para usar sem internet.
 */
object Gate {
    /** Versão completa compilada (Android 8+ e 64 bits). */
    val completo get() = BuildConfig.TIER_FULL
    /** WebView novo o bastante para o embed/yout-ube (0 = não deu para saber → tenta). */
    val embed get() = Capacidades.webviewMaior.let { it == 0 || it >= 80 }
    /** Regra de anúncio (entra na Fase 3): ligada por padrão no full, desligada no lite; o painel manda em cada nível. */
    var anuncios = completo
        private set

    fun aplicarFlags(c: Context, r: org.json.JSONObject) {
        anuncios = r.optBoolean(if (completo) "anuncios_full" else "anuncios_lite", completo)
        c.getSharedPreferences("gate", Context.MODE_PRIVATE).edit().putBoolean("anuncios", anuncios).apply()
    }
    fun init(c: Context) { anuncios = c.getSharedPreferences("gate", Context.MODE_PRIVATE).getBoolean("anuncios", completo) }
}
