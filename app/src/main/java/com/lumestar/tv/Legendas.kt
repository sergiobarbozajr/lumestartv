package com.lumestar.tv

import org.json.JSONObject

/**
 * Legendas em português do Brasil buscadas na internet (OpenSubtitles e SubDL) pelo serviço do projeto
 * no Cloudflare. As chaves ficam lá; o app só manda o código do título no TMDB (nada da lista do usuário).
 */
object Legendas {
    class Opcao(val fonte: String, val id: String, val nome: String, val idioma: String, val baixadas: Int)

    private val cache = HashMap<String, List<Opcao>>()

    /** Procura legendas do título (filme, ou série com temporada e episódio). cb roda fora da thread principal. */
    fun buscar(req: PlayReq, cb: (List<Opcao>?, String?) -> Unit) {
        val base = Reporter.legendas
        if (base.isBlank()) { cb(null, "o serviço de legendas ainda não está no ar"); return }
        val item = Catalog.byId[req.serie ?: req.id]
        Thread {
            try {
                val m = item?.let { Tmdb.meta(it) } ?: run { cb(null, "não achei este título no TMDB para procurar a legenda"); return@Thread }
                val q = "tmdb=${m.tid}&tv=${if (m.tv) 1 else 0}" + if (req.temporada > 0) "&s=${req.temporada}&e=${req.episodio}" else ""
                cache[q]?.let { cb(it, null); return@Thread }
                val txt = Net.read(Net.open("$base/legendas?$q", 20000, mapOf("X-Lume" to "lumestartv-1")))
                val j = JSONObject(txt); val a = j.optJSONArray("opcoes")
                val l = (0 until (a?.length() ?: 0)).map { i -> a!!.getJSONObject(i).let { o -> Opcao(o.optString("fonte"), o.optString("id"), o.optString("nome"), o.optString("idioma"), o.optInt("baixadas")) } }
                if (l.isNotEmpty()) cache[q] = l
                cb(l, if (l.isEmpty()) j.optString("aviso").ifBlank { "nenhuma legenda em português encontrada" } else null)
            } catch (e: Throwable) { cb(null, "não consegui falar com o serviço de legendas") }
        }.start()
    }

    /** Endereço que o reprodutor usa para baixar a legenda escolhida (já em SRT, UTF-8). */
    fun url(o: Opcao) = "${Reporter.legendas}/legenda?fonte=${o.fonte}&id=${java.net.URLEncoder.encode(o.id, "UTF-8")}&k=lumestartv-1"
}
